package ru.circuitforge.rules

import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

object RuleRepository {
    private val logger = LoggerFactory.getLogger(RuleRepository::class.java)
    private val json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

    private const val RULES_DIR = "rules"
    private const val COMMON_FILE_NAME = "common"

    fun loadGlobalRules(): RulesBundle {
        return loadRulesFromResources("/rules")
    }

    fun loadProjectRules(projectDir: Path): RulesBundle {
        val rulesDir = projectDir.resolve(RULES_DIR)
        if (!Files.exists(rulesDir)) {
            logger.debug("No project rules directory: $rulesDir")
            return RulesBundle(RuleSchema(), emptyMap())
        }
        return loadRulesFromDirectory(rulesDir)
    }

    private fun loadRulesFromDirectory(rulesDir: Path): RulesBundle {
        var common = RuleSchema()
        val classRules = mutableMapOf<String, ClassRule>()

        try {
            Files.list(rulesDir).use { stream ->
                stream.sorted()
                    .filter { it.fileName.toString().endsWith(".json") }
                    .forEach { filePath ->
                        try {
                            val content = Files.readString(filePath)
                            val fileName = filePath.fileName.toString().removeSuffix(".json")

                            if (fileName == COMMON_FILE_NAME) {
                                common = json.decodeFromString(RuleSchema.serializer(), content)
                            } else {
                                val classRule = json.decodeFromString(ClassRule.serializer(), content)
                                classRules[classRule.`class`] = classRule
                            }
                        } catch (e: Exception) {
                            logger.warn("Failed to parse rules file: $filePath", e)
                        }
                    }
            }
        } catch (e: Exception) {
            logger.warn("Failed to scan rules directory: $rulesDir", e)
        }

        val bundle = RulesBundle(common, classRules)
        val loadErrors = validateRulesBundle(bundle, rulesDir.toString())

        var hasFatal = false
        loadErrors.forEach { error ->
            when (error) {
                is RuleLoadError.NotApplicableInCommon,
                is RuleLoadError.OverrideUnknownProperty,
                is RuleLoadError.SchemaVersionMismatch,
                is RuleLoadError.ClassMismatch,
                -> {
                    logger.error("FATAL rule load error: $error")
                    hasFatal = true
                }
                is RuleLoadError.EnumWithoutAllowed,
                is RuleLoadError.AllowedForNonEnum,
                is RuleLoadError.DuplicateKey,
                -> {
                    logger.warn("Rule validation error: $error")
                    hasFatal = true
                }
                else -> {
                    logger.warn("Rule validation warning: $error")
                }
            }
        }

        if (hasFatal) {
            logger.error("Rules bundle has fatal errors — validation will be degraded")
        }

        return bundle
    }

    private fun loadRulesFromResources(resourcePath: String): RulesBundle {
        var common = RuleSchema()
        val classRules = mutableMapOf<String, ClassRule>()

        val url = javaClass.getResource(resourcePath)
        if (url == null) {
            logger.warn("Rules resource directory not found: $resourcePath")
            return RulesBundle(common, emptyMap())
        }

        try {
            val rulesDir = Path.of(url.toURI())
            if (Files.exists(rulesDir)) {
                return loadRulesFromDirectory(rulesDir)
            }
        } catch (e: Exception) {
            logger.warn("Failed to load rules from resources: $resourcePath", e)
        }

        return RulesBundle(common, emptyMap())
    }

    fun mergeRules(
        global: RulesBundle,
        project: RulesBundle,
    ): RulesBundle {
        val mergedCommon =
            if (project.common.properties.isNotEmpty() || project.common.crossChecks.isNotEmpty()) {
                project.common
            } else {
                global.common
            }

        val mergedClassRules = global.classRules.toMutableMap()
        mergedClassRules.putAll(project.classRules)

        return RulesBundle(mergedCommon, mergedClassRules)
    }

    fun loadRulesForProject(projectDir: Path): RulesBundle {
        val global = loadGlobalRules()
        val project = loadProjectRules(projectDir)
        return mergeRules(global, project)
    }

    fun resolveCommonForClass(
        commonRule: RuleSchema,
        classRule: ClassRule,
    ): ResolvedCommon {
        val resolved = commonRule.properties.toMutableMap()

        classRule.overrides.forEach { (key, overrideRule) ->
            val existing = resolved[key]
            if (existing != null) {
                resolved[key] = existing.mergeWith(overrideRule)
            } else {
                logger.debug("Override for unknown common property: $key")
            }
        }

        val resolvedCrossChecks = commonRule.crossChecks.mapNotNull { it.toCrossCheckRule() }

        return ResolvedCommon(
            properties = resolved,
            crossChecks = resolvedCrossChecks,
            valueRules = commonRule.valueRules,
            absentValues = commonRule.absentValues,
            validationPolicy = commonRule.validationPolicy,
            documentPolicy = commonRule.documentPolicy,
        )
    }

    /**
     * Поле-за-полем накладывают override на common-свойство.
     * Не-null поля override перекрывают соответствующие поля common;
     * null-поля остаются от common.
     */
    private fun CommonPropertyRule.mergeWith(override: OverrideRule): CommonPropertyRule {
        return this.copy(
            section = override.section ?: this.section,
            type = override.type ?: this.type,
            unit = override.unit ?: this.unit,
            applicability = override.applicability,
            mandatory = override.mandatory ?: this.mandatory,
            description = override.description ?: this.description,
        )
    }

    // ============================================================
    // Само-валидация правил при загрузке
    // ============================================================

    /**
     * Валидирует загруженный бандл правил. Возвращает список ошибок.
     * Вызывается после парсинга, перед возвратом бандла.
     */
    fun validateRulesBundle(
        bundle: RulesBundle,
        source: String = "rules",
    ): List<RuleLoadError> {
        val errors = mutableListOf<RuleLoadError>()

        errors += validateCommon(bundle.common, "common.json")

        bundle.classRules.forEach { (name, classRule) ->
            errors += validateClassRule(classRule, name, bundle.common, source)
        }

        // Validate schemaVersion consistency
        val version = bundle.common.schemaVersion
        bundle.classRules.forEach { (name, classRule) ->
            if (classRule.schemaVersion != version) {
                errors +=
                    RuleLoadError.SchemaVersionMismatch(
                        "$source/$name.json",
                        version,
                        classRule.schemaVersion,
                    )
            }
        }

        return errors
    }

    private fun validateCommon(
        common: RuleSchema,
        fileName: String,
    ): List<RuleLoadError> {
        val errors = mutableListOf<RuleLoadError>()

        // Check not_applicable in common properties
        common.properties.forEach { (key, prop) ->
            if (prop.applicability == Applicability.NOT_APPLICABLE) {
                errors += RuleLoadError.NotApplicableInCommon(fileName, key)
            }
        }

        // Validate crossChecks
        common.crossChecks.forEachIndexed { idx, cc ->
            cc.toCrossCheckRule()?.let { rule ->
                if (rule.op !in listOf("<=", "<", ">=", ">")) {
                    errors += RuleLoadError.InvalidCrossCheck(fileName, idx, "unknown operator '${rule.op}'")
                }
            }
            // Legacy strings are logged but not errors (backward compat)
        }

        // Validate absentValues literals
        common.absentValues.literals.forEach { lit ->
            if (lit.literal.isBlank()) {
                errors += RuleLoadError.MissingField(fileName, "absentValues.literals.literal", "empty literal")
            }
        }

        // Validate documentPolicy
        common.documentPolicy.fields.forEach { (fieldName, fieldPolicy) ->
            if (fieldPolicy.required != "ok" && fieldPolicy.requiredOnKind.isNotEmpty()) {
                // Check that requiredOnKind values are valid
                fieldPolicy.requiredOnKind.forEach { (kind, severity) ->
                    if (severity !in listOf("ok", "warning", "error")) {
                        errors +=
                            RuleLoadError.MissingField(
                                fileName,
                                "documentPolicy.fields.$fieldName.requiredOnKind.$kind",
                                "invalid severity '$severity'",
                            )
                    }
                }
            }
            if (fieldPolicy.default.isNotBlank() && fieldPolicy.allowed.isNotEmpty()) {
                if (fieldPolicy.default !in fieldPolicy.allowed) {
                    errors +=
                        RuleLoadError.MissingField(
                            fileName,
                            "documentPolicy.fields.$fieldName.default",
                            "value '${fieldPolicy.default}' not in allowed: ${fieldPolicy.allowed}",
                        )
                }
            }
        }

        return errors
    }

    private fun validateClassRule(
        classRule: ClassRule,
        fileName: String,
        common: RuleSchema,
        source: String,
    ): List<RuleLoadError> {
        val errors = mutableListOf<RuleLoadError>()

        // Check file name matches class
        val expectedFileName = "${classRule.`class`}.json"
        if (fileName != expectedFileName) {
            errors += RuleLoadError.ClassMismatch(source, fileName, classRule.`class`)
        }

        // Check unique keys in mainProperties
        val mainKeys = classRule.mainProperties.map { it.key }
        val mainDupes = mainKeys.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        mainDupes.forEach { key ->
            errors += RuleLoadError.DuplicateKey(fileName, key)
        }

        // Check unique keys in extraProperties
        val extraKeys = classRule.extraProperties.map { it.key }
        val extraDupes = extraKeys.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
        extraDupes.forEach { key ->
            errors += RuleLoadError.DuplicateKey(fileName, key)
        }

        // Check no overlap between main and extra
        val overlap = mainKeys.toSet().intersect(extraKeys.toSet())
        overlap.forEach { key ->
            errors += RuleLoadError.DuplicateKey(fileName, key)
        }

        // Validate each property rule
        classRule.mainProperties.forEach { prop ->
            validatePropertyRule(prop, "mainProperties", fileName, errors)
        }
        classRule.extraProperties.forEach { prop ->
            validatePropertyRule(prop, "extraProperties", fileName, errors)
        }

        // Validate overrides exist in common
        classRule.overrides.forEach { (key, overrideRule) ->
            if (key !in common.properties) {
                errors += RuleLoadError.OverrideUnknownProperty(source, classRule.`class`, key)
            }
        }

        // Validate portsTemplate if present
        if (classRule.portsTemplate.isNotEmpty()) {
            if (classRule.portsTemplate.isEmpty()) {
                errors += RuleLoadError.MissingField(fileName, "portsTemplate", "must not be empty")
            }
            val names = classRule.portsTemplate.map { it.name }
            val nameDupes = names.groupingBy { it }.eachCount().filter { it.value > 1 }.keys
            nameDupes.forEach { name ->
                errors += RuleLoadError.DuplicateKey(fileName, name)
            }
        }

        return errors
    }

    private fun validatePropertyRule(
        prop: PropertyRule,
        section: String,
        fileName: String,
        errors: MutableList<RuleLoadError>,
    ) {
        if (prop.type == "enum" && prop.allowed.isEmpty()) {
            errors += RuleLoadError.EnumWithoutAllowed(fileName, prop.key)
        }
        if (prop.type != "enum" && prop.allowed.isNotEmpty()) {
            errors += RuleLoadError.AllowedForNonEnum(fileName, prop.key)
        }
    }
}
