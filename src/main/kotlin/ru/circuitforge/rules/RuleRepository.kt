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

        return RulesBundle(common, classRules)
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

        return ResolvedCommon(resolved, commonRule.crossChecks, commonRule.valueRules)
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
}
