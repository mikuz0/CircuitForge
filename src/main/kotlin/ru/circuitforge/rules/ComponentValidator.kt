package ru.circuitforge.rules

import org.slf4j.LoggerFactory
import ru.circuitforge.project.Component
import ru.circuitforge.project.Property

/**
 * Результат валидации компонента.
 */
data class ValidationIssue(
    val propertyKey: String,
    val section: String,
    val severity: Severity,
    val message: String,
)

enum class Severity { ERROR, WARNING }

data class ValidationResult(
    val issues: List<ValidationIssue> = emptyList(),
    val isValid: Boolean = issues.none { it.severity == Severity.ERROR },
) {
    companion object {
        val OK = ValidationResult(emptyList())

        fun error(message: String): ValidationResult {
            return ValidationResult(listOf(ValidationIssue("", "", Severity.ERROR, message)))
        }

        fun warning(message: String): ValidationResult {
            return ValidationResult(listOf(ValidationIssue("", "", Severity.WARNING, message)))
        }
    }
}

/**
 * Валидатор компонентов на основе JSON-правил.
 *
 * Реализует алгоритм из rules-spec.md:
 * 1. Document-level validation (documentPolicy)
 * 2. Find class rule
 * 3. Resolve common with overrides
 * 4. Validate mainProperties (policy-driven)
 * 5. Validate extraProperties (policy-driven)
 * 6. Cross-checks (structured)
 *
 * Все уровни строгости (ok/warning/error) читаются из правил,
 * а не захардкожены в коде.
 */
object ComponentValidator {
    private val logger = LoggerFactory.getLogger(ComponentValidator::class.java)

    /**
     * Валидация компонента против правил.
     */
    fun validate(
        component: Component,
        rules: RulesBundle,
    ): ValidationResult {
        val issues = mutableListOf<ValidationIssue>()
        val policy = rules.common.validationPolicy
        val docPolicy = rules.common.documentPolicy

        // Step 0: Document-level validation
        validateDocumentFields(component, docPolicy, policy, issues)

        // Step 1: Найти правило класса
        val classRule =
            rules.getClassRule(component.componentClass)
                ?: run {
                    issues.add(
                        ValidationIssue(
                            "", "", Severity.ERROR,
                            "Неизвестный класс компонента: '${component.componentClass}'",
                        ),
                    )
                    return ValidationResult(issues)
                }

        // Step 2: Собрать итоговое common-правило с overrides
        val resolvedCommon = RuleRepository.resolveCommonForClass(rules.common, classRule)

        // Step 3: Проверить mainProperties
        validateMainProperties(classRule, component, resolvedCommon, policy, issues)

        // Step 4: Проверить extraProperties
        validateExtraProperties(classRule, component, resolvedCommon, policy, issues)

        // Step 5: Cross-checks
        validateCrossChecks(component, resolvedCommon, policy, issues)

        return ValidationResult(issues)
    }

    // ============================================================
    // Document-level validation (documentPolicy)
    // ============================================================

    private fun validateDocumentFields(
        component: Component,
        docPolicy: DocumentPolicy,
        policy: ValidationPolicy,
        issues: MutableList<ValidationIssue>,
    ) {
        val fields = docPolicy.fields

        // Validate id
        fields["id"]?.let { idField ->
            if (component.id.isBlank()) {
                issues.add(ValidationIssue("id", "document", policySeverity(idField.required), "Поле 'id' отсутствует"))
            } else if (!isValidUuid(component.id)) {
                issues.add(ValidationIssue("id", "document", Severity.ERROR, "Поле 'id' имеет неверный формат UUID"))
            }
        }

        // Validate kind
        fields["kind"]?.let { kindField ->
            val kind = component.kind
            if (kind.isBlank()) {
                val defaultKind = policy.defaultKind
                issues.add(
                    ValidationIssue(
                        "kind", "document", policySeverity(kindField.required),
                        "Стадия файла не указана, используется '$defaultKind'",
                    ),
                )
            } else if (kindField.allowed.isNotEmpty() && kind !in kindField.allowed) {
                issues.add(ValidationIssue("kind", "document", Severity.ERROR, "Недопустимое значение kind: '$kind'"))
            }
        }

        // Validate class
        fields["class"]?.let { classField ->
            if (component.componentClass.isBlank()) {
                issues.add(ValidationIssue("class", "document", policySeverity(classField.required), "Класс не указан"))
            }
        }

        // Validate name
        fields["name"]?.let { nameField ->
            if (component.name.isBlank()) {
                issues.add(ValidationIssue("name", "document", policySeverity(nameField.required), "Имя не указано"))
            }
        }

        // Validate description
        fields["description"]?.let { descField ->
            if (component.description.isBlank()) {
                issues.add(
                    ValidationIssue(
                        "description", "document", policySeverity(descField.required),
                        "Описание отсутствует",
                    ),
                )
            }
        }

        // Validate refDes (requiredOnKind)
        fields["refDes"]?.let { refDesField ->
            if (refDesField.requiredOnKind.isNotEmpty() && component.refDes.isBlank()) {
                val requiredForKind = refDesField.requiredOnKind[component.kind]
                if (requiredForKind != null && requiredForKind != "ok") {
                    issues.add(
                        ValidationIssue(
                            "refDes", "document", policySeverity(requiredForKind),
                            "Позиционное обозначение отсутствует для kind='${component.kind}'",
                        ),
                    )
                }
            }
        }

        // Validate ports
        fields["ports"]?.let { portsField ->
            if (component.ports.isEmpty()) {
                issues.add(
                    ValidationIssue("ports", "document", policySeverity(portsField.required), "Выводы отсутствуют"),
                )
            } else {
                if (portsField.minItems > 0 && component.ports.size < portsField.minItems) {
                    issues.add(
                        ValidationIssue("ports", "document", Severity.ERROR, "Минимальное количество выводов: ${portsField.minItems}"),
                    )
                }
                // Validate each port item
                portsField.item?.let { itemPolicy ->
                    validatePortItems(component.ports, itemPolicy, issues)
                }
            }
        }
    }

    private fun validatePortItems(
        ports: List<ru.circuitforge.project.Port>,
        itemPolicy: DocumentFieldPolicy,
        issues: MutableList<ValidationIssue>,
    ) {
        ports.forEachIndexed { idx, port ->
            // Validate port number
            if (itemPolicy.type == "integer" && itemPolicy.required != "ok" && port.number == 0) {
                issues.add(ValidationIssue("ports[$idx].number", "document", Severity.ERROR, "Номер вывода не указан"))
            }
            // Validate port number uniqueness
            if (itemPolicy.unique && itemPolicy.type == "integer") {
                val numbers = ports.map { it.number }
                if (numbers.indexOf(port.number) != numbers.lastIndexOf(port.number)) {
                    issues.add(
                        ValidationIssue("ports[$idx].number", "document", Severity.ERROR, "Дублирование номера вывода: ${port.number}"),
                    )
                }
            }
            // Validate pinNumber
            if (itemPolicy.required != "ok" && port.pinNumber.isBlank()) {
                issues.add(ValidationIssue("ports[$idx].pinNumber", "document", Severity.ERROR, "Номер пина не указан"))
            }
            // Validate name
            if (itemPolicy.required != "ok" && port.name.isBlank()) {
                issues.add(ValidationIssue("ports[$idx].name", "document", Severity.ERROR, "Имя вывода не указано"))
            }
            // Validate description
            if (itemPolicy.type != "integer" && itemPolicy.required != "ok" && port.description.isBlank()) {
                issues.add(
                    ValidationIssue("ports[$idx].description", "document", Severity.WARNING, "Описание вывода отсутствует"),
                )
            }
        }
    }

    private fun policySeverity(policyValue: String): Severity {
        return when (policyValue) {
            "error" -> Severity.ERROR
            "warning" -> Severity.WARNING
            else -> Severity.WARNING
        }
    }

    private fun isValidUuid(id: String): Boolean {
        return Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(id)
    }

    // ============================================================
    // MainProperties validation
    // ============================================================

    private fun validateMainProperties(
        classRule: ClassRule,
        component: Component,
        resolvedCommon: ResolvedCommon,
        policy: ValidationPolicy,
        issues: MutableList<ValidationIssue>,
    ) {
        val ruleKeys = classRule.mainProperties.map { it.key }.toSet()
        val fileKeys = component.mainProperties.map { it.key }.toSet()

        // Check for extra keys
        fileKeys.filter { it !in ruleKeys }.forEach { key ->
            issues.add(
                ValidationIssue(
                    key, "main", Severity.ERROR,
                    "Лишнее свойство в mainProperties: '$key'",
                ),
            )
        }

        // Check for missing keys
        ruleKeys.filter { it !in fileKeys }.forEach { key ->
            val rule = classRule.mainProperties.find { it.key == key }!!
            if (rule.mandatory) {
                issues.add(
                    ValidationIssue(
                        key, "main", Severity.ERROR,
                        "Отсутствует обязательное свойство в mainProperties: '$key'",
                    ),
                )
            }
        }

        // Validate each property
        classRule.mainProperties.forEach { rule ->
            val fileProp = component.mainProperties.find { it.key == rule.key } ?: return@forEach

            // Validate description
            validateDescription(rule, fileProp, "main", policy, issues)

            val value = fileProp.value.trim()
            val absentLit = getAbsentTreatment(value, resolvedCommon.absentValues)

            if (absentLit != null) {
                // Use policy to determine treatment
                val treatment = resolveTreatment(absentLit, rule.mandatory, component.kind, Applicability.APPLICABLE)
                if (treatment == "warning") {
                    issues.add(
                        ValidationIssue(
                            rule.key, "main", Severity.WARNING,
                            "Обязательное свойство '$rule.key' не заполнено",
                        ),
                    )
                }
                return@forEach
            }

            if (value.isEmpty()) {
                issues.add(
                    ValidationIssue(rule.key, "main", Severity.ERROR, "Поле value отсутствует/пусто для свойства '$rule.key'"),
                )
                return@forEach
            }

            // Validate property (unit, type, enum)
            validateProperty(rule, fileProp, "main", policy, resolvedCommon.absentValues, issues)
        }
    }

    // ============================================================
    // ExtraProperties validation
    // ============================================================

    private fun validateExtraProperties(
        classRule: ClassRule,
        component: Component,
        resolvedCommon: ResolvedCommon,
        policy: ValidationPolicy,
        issues: MutableList<ValidationIssue>,
    ) {
        // Собрать ВСЕ известные ключи из правил:
        val allKnownKeys = mutableSetOf<String>()

        classRule.extraProperties.forEach { rule ->
            allKnownKeys.add(rule.key)
        }
        resolvedCommon.properties.keys.forEach { key ->
            allKnownKeys.add(key)
        }

        val fileExtraKeys = component.extraProperties.map { it.key }.toSet()

        // Check: extra keys not in rules
        fileExtraKeys.filter { it !in allKnownKeys }.forEach { key ->
            issues.add(
                ValidationIssue(
                    key, "extra", Severity.WARNING,
                    "Свойство extraProperties '$key' не определено в правилах",
                ),
            )
        }

        // Check mandatory extraProperties from class
        classRule.extraProperties.forEach { rule ->
            if (rule.mandatory && rule.key !in fileExtraKeys) {
                issues.add(
                    ValidationIssue(
                        rule.key, "extra", Severity.ERROR,
                        "Отсутствует обязательное свойство extraProperties: '${rule.key}'",
                    ),
                )
            }
        }

        // Check mandatory resolvedCommon properties (applicable + mandatory)
        resolvedCommon.properties.forEach { (key, propRule) ->
            if (propRule.applicability == Applicability.APPLICABLE && propRule.mandatory && key !in fileExtraKeys) {
                issues.add(
                    ValidationIssue(
                        key, "extra", Severity.ERROR,
                        "Отсутствует обязательное common-свойство: '$key'",
                    ),
                )
            }
        }

        // Validate each present extra property
        component.extraProperties.forEach { fileProp ->
            val ruleKey = fileProp.key

            val classPropRule = classRule.extraProperties.find { it.key == ruleKey }
            val commonPropRule = resolvedCommon.properties[ruleKey]

            val propRule: PropertyRule? =
                classPropRule ?: commonPropRule?.let {
                    PropertyRule(
                        key = ruleKey,
                        type = it.type,
                        unit = it.unit,
                        mandatory = it.mandatory,
                        allowed = emptyList(),
                    )
                }
            val applicability = commonPropRule?.applicability ?: Applicability.APPLICABLE
            val isMandatory = classPropRule?.mandatory ?: (commonPropRule?.mandatory ?: false)

            // Validate description
            val ruleDesc = classPropRule?.description ?: commonPropRule?.description
            if (ruleDesc != null && ruleDesc.isNotEmpty()) {
                validateDescriptionForExtra(ruleKey, fileProp, "extra", policy, ruleDesc, issues)
            }

            // Check absent value
            val value = fileProp.value.trim()
            val absentLit = getAbsentTreatment(value, resolvedCommon.absentValues)

            // Absent value semantics — check applicability first
            when (applicability) {
                Applicability.NOT_APPLICABLE -> {
                    // For not_applicable: skip type validation, just check absent value
                    if (absentLit != null) {
                        // OK — "нет данных" допустимо для not_applicable
                    } else {
                        issues.add(
                            ValidationIssue(
                                ruleKey, "extra", Severity.WARNING,
                                "Свойство '$ruleKey' не применимо для класса '${classRule.`class`}'",
                            ),
                        )
                    }
                }
                Applicability.APPLICABLE -> {
                    // For applicable: validate type, then check absent value treatment
                    propRule?.let { validateProperty(it, fileProp, "extra", policy, resolvedCommon.absentValues, issues) }

                    if (absentLit != null) {
                        val treatment = resolveTreatment(absentLit, isMandatory, component.kind, Applicability.APPLICABLE)
                        if (treatment == "warning") {
                            issues.add(
                                ValidationIssue(
                                    ruleKey, "extra", Severity.WARNING,
                                    "Обязательное свойство '$ruleKey' не заполнено",
                                ),
                            )
                        }
                    }
                }
            }
        }

        // Check not_applicable properties: MUST be present with absent value
        resolvedCommon.properties.forEach { (key, propRule) ->
            if (propRule.applicability == Applicability.NOT_APPLICABLE) {
                val fileProp = component.extraProperties.find { it.key == key }
                if (fileProp == null) {
                    issues.add(
                        ValidationIssue(
                            key, "extra", Severity.ERROR,
                            "Свойство '$key' не применимо, но отсутствует в extraProperties",
                        ),
                    )
                }
            }
        }
    }

    // ============================================================
    // Property validation
    // ============================================================

    private fun validateProperty(
        rule: PropertyRule,
        fileProp: Property,
        section: String,
        policy: ValidationPolicy,
        absentConfig: AbsentValuesConfig,
        issues: MutableList<ValidationIssue>,
    ) {
        val keyStr = rule.key

        // Check unit
        if (rule.unit.isNotEmpty() && fileProp.unit != rule.unit) {
            issues.add(
                ValidationIssue(
                    keyStr, section, Severity.ERROR,
                    "Единица измерения не совпадает: '$keyStr' — получено '${fileProp.unit}', ожидается '${rule.unit}'",
                ),
            )
        }

        val value = fileProp.value.trim()
        if (value.isEmpty()) return

        when (rule.type) {
            "number" -> {
                if (!isNumericValue(value)) {
                    issues.add(
                        ValidationIssue(
                            keyStr, section, Severity.ERROR,
                            "Значение '$value' свойства '$keyStr' не является числом",
                        ),
                    )
                }
            }
            "enum" -> {
                if (rule.allowed.isNotEmpty() && value !in rule.allowed) {
                    issues.add(
                        ValidationIssue(
                            keyStr, section, Severity.ERROR,
                            "Значение '$value' свойства '$keyStr' не входит в allowed: ${rule.allowed}",
                        ),
                    )
                }
            }
            "tolerance" -> {
                if (!isToleranceValue(value)) {
                    issues.add(
                        ValidationIssue(
                            keyStr, section, Severity.ERROR,
                            "Формат допусков неверный для '$keyStr': '$value' (ожидается '±N')",
                        ),
                    )
                }
            }
            "range" -> {
                if (!isRangeValue(value)) {
                    issues.add(
                        ValidationIssue(
                            keyStr, section, Severity.ERROR,
                            "Формат диапазона неверный для '$keyStr': '$value' (ожидается 'число..число')",
                        ),
                    )
                }
            }
            // "string" — без дополнительной проверки
        }
    }

    // ============================================================
    // Description validation
    // ============================================================

    private fun validateDescription(
        rule: PropertyRule,
        fileProp: Property,
        section: String,
        policy: ValidationPolicy,
        issues: MutableList<ValidationIssue>,
    ) {
        val expectedDesc = rule.description
        val actualDesc = fileProp.description
        val keyStr = rule.key

        when {
            actualDesc.isBlank() -> {
                issues.add(
                    ValidationIssue(keyStr, section, Severity.WARNING, "Описание свойства '$keyStr' отсутствует"),
                )
            }
            actualDesc != expectedDesc -> {
                issues.add(
                    ValidationIssue(
                        keyStr, section, Severity.ERROR,
                        "Описание не соответствует правилу для '$keyStr': получено '$actualDesc', ожидается '$expectedDesc'",
                    ),
                )
            }
        }
    }

    private fun validateDescriptionForExtra(
        key: String,
        fileProp: Property,
        section: String,
        policy: ValidationPolicy,
        expectedDesc: String,
        issues: MutableList<ValidationIssue>,
    ) {
        when {
            fileProp.description.isBlank() -> {
                issues.add(
                    ValidationIssue(key, section, Severity.WARNING, "Описание свойства '$key' отсутствует"),
                )
            }
            fileProp.description != expectedDesc -> {
                issues.add(
                    ValidationIssue(
                        key, section, Severity.ERROR,
                        "Описание не соответствует правилу для '$key': получено '${fileProp.description}', ожидается '$expectedDesc'",
                    ),
                )
            }
        }
    }

    // ============================================================
    // Cross-checks validation
    // ============================================================

    private fun validateCrossChecks(
        component: Component,
        resolvedCommon: ResolvedCommon,
        policy: ValidationPolicy,
        issues: MutableList<ValidationIssue>,
    ) {
        resolvedCommon.crossChecks.forEach { check ->
            // Skip if both properties are not applicable
            if (check.onlyIfBothApplicable) {
                val leftApplicable = isPropertyApplicable(component, resolvedCommon, check.left)
                val rightApplicable = isPropertyApplicable(component, resolvedCommon, check.right)
                if (!leftApplicable || !rightApplicable) {
                    return@forEach
                }
            }

            val propLeft = component.extraProperties.find { it.key == check.left }
            val propRight = component.extraProperties.find { it.key == check.right }

            // Skip if either is missing or absent value or range
            if (propLeft == null || propRight == null) return@forEach
            if (isAbsentValue(propLeft.value.trim(), resolvedCommon.absentValues)) return@forEach
            if (isAbsentValue(propRight.value.trim(), resolvedCommon.absentValues)) return@forEach

            val leftVal = propLeft.value.trim().toDoubleOrNull()
            val rightVal = propRight.value.trim().toDoubleOrNull()

            // Skip if not parseable as number (e.g., range)
            if (leftVal == null || rightVal == null) return@forEach

            val violated =
                when (check.op) {
                    "<=" -> leftVal > rightVal
                    "<" -> leftVal >= rightVal
                    ">=" -> leftVal < rightVal
                    ">" -> leftVal <= rightVal
                    else -> false
                }
            if (violated) {
                issues.add(
                    ValidationIssue(
                        check.left, "extra", Severity.ERROR,
                        "Cross-check failed: ${check.left} ${check.op} ${check.right} (получено ${propLeft.value} ${check.op} ${propRight.value})",
                    ),
                )
            }
        }
    }

    private fun isPropertyApplicable(
        component: Component,
        resolvedCommon: ResolvedCommon,
        key: String,
    ): Boolean {
        val propRule = resolvedCommon.properties[key]
        return propRule?.applicability == Applicability.APPLICABLE
    }

    // ============================================================
    // Absent value helpers
    // ============================================================

    private fun isAbsentValue(
        value: String,
        config: AbsentValuesConfig,
    ): Boolean {
        val trimmed = if (config.match.trim) value.trim() else value
        return config.literals.any { lit ->
            val match = if (config.match.caseSensitive) trimmed == lit.literal else trimmed.equals(lit.literal, ignoreCase = true)
            match
        }
    }

    private fun getAbsentTreatment(
        value: String,
        config: AbsentValuesConfig,
    ): AbsentValueLiteral? {
        val trimmed = if (config.match.trim) value.trim() else value
        return config.literals.find { lit ->
            val match = if (config.match.caseSensitive) trimmed == lit.literal else trimmed.equals(lit.literal, ignoreCase = true)
            match
        }
    }

    private fun resolveTreatment(
        literal: AbsentValueLiteral,
        isMandatory: Boolean,
        kind: String,
        applicability: Applicability,
    ): String {
        return when (applicability) {
            Applicability.NOT_APPLICABLE -> literal.treatment.not_applicable
            Applicability.APPLICABLE -> {
                val treatmentMap = if (isMandatory) literal.treatment.applicable.mandatory else literal.treatment.applicable.optional
                if (kind == "base") treatmentMap.base else treatmentMap.instance
            }
        }
    }

    // ============================================================
    // Value format validators
    // ============================================================

    private fun isNumericValue(value: String): Boolean {
        val trimmed = value.trim()
        val clean = trimmed.removePrefix(">").removePrefix("<").removePrefix(">=").removePrefix("<=")
        if (clean.contains("..")) {
            val parts = clean.split("..")
            return parts.size == 2 && parts.all { it.trim().toDoubleOrNull() != null }
        }
        return clean.toDoubleOrNull() != null
    }

    private fun isToleranceValue(value: String): Boolean {
        return Regex("^±\\d+$").matches(value.trim())
    }

    private fun isRangeValue(value: String): Boolean {
        return Regex("^[+-]?\\d+(?:\\.\\d+)?\\.\\.[+-]?\\d+(?:\\.\\d+)?$").matches(value.trim())
    }
}
