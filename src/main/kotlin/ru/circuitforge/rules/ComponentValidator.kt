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
 * Реализует алгоритм из rules/Алгоритм валидации.txt.
 */
object ComponentValidator {
    private val logger = LoggerFactory.getLogger(ComponentValidator::class.java)
    private const val ABSENT_VALUE = "нет данных"

    /**
     * Валидация компонента против правил.
     * Алгоритм:
     * 1. Взять class из компонента. Не найден → ошибка «неизвестный класс».
     * 2. Собрать итоговое правило: common.properties + overrides класса.
     * 3. Проверить mainProperties двусторонне.
     * 4. Проверить extraProperties: файл ↔ applicable-свойства из правила.
     * 5. Для каждого свойства: unit, value type, enum.
     * 6. Проверить маркеры «нет данных».
     * 7. Прогнать crossChecks.
     * 8. Derived не проверять.
     */
    fun validate(
        component: Component,
        rules: RulesBundle,
    ): ValidationResult {
        val issues = mutableListOf<ValidationIssue>()

        // 1. Найти правило класса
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

        // 2. Собрать итоговое common-правило с overrides
        val resolvedCommon = RuleRepository.resolveCommonForClass(rules.common, classRule)

        // 3. Проверить mainProperties
        validateMainProperties(classRule, component, resolvedCommon, issues)

        // 4. Проверить extraProperties
        validateExtraProperties(classRule, component, resolvedCommon, issues)

        // 5. Cross-checks
        validateCrossChecks(component, resolvedCommon, issues)

        return ValidationResult(issues)
    }

    /**
     * Проверка mainProperties:
     *   - количество и key должны совпадать с правилом
     *   - для каждого свойства: unit совпадает, value парсится по type, enum ∈ allowed
     *   - «нет данных» допустимо; если mandatory → WARNING (не ERROR)
     */
    private fun validateMainProperties(
        classRule: ClassRule,
        component: Component,
        resolvedCommon: ResolvedCommon,
        issues: MutableList<ValidationIssue>,
    ) {
        val ruleKeys = classRule.mainProperties.map { it.key }.toSet()
        val fileKeys = component.mainProperties.map { it.key }.toSet()

        // Двусторонняя проверка: лишние и отсутствующие
        fileKeys.filter { it !in ruleKeys }.forEach { key ->
            issues.add(
                ValidationIssue(
                    key, "main", Severity.ERROR,
                    "Лишнее свойство в mainProperties: '$key'",
                ),
            )
        }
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

        // Проверка каждого свойства
        classRule.mainProperties.forEach { rule ->
            val fileProp =
                component.mainProperties.find { it.key == rule.key }
                    ?: return@forEach // уже проверено выше

            val value = fileProp.value.trim()
            if (value.isEmpty() || value == ABSENT_VALUE) {
                // «нет данных» допустимо; если mandatory → WARNING (не ERROR)
                if (rule.mandatory) {
                    issues.add(
                        ValidationIssue(
                            rule.key, "main", Severity.WARNING,
                            "Обязательное свойство '$rule.key' не заполнено",
                        ),
                    )
                }
                return@forEach
            }

            validateProperty(rule, fileProp, "main", issues)
        }
    }

    /**
     * Проверка extraProperties:
     *   - applicableKeys = все свойства из resolvedCommon (любой applicability) + classRule.extraProperties
     *   - для not_applicable — поле ОБЯЗАНО присутствовать со значением "нет данных"
     *     любое другое значение → WARNING
     *   - для applicable — "нет данных" допустимо (реальный пропуск);
     *     если mandatory и "нет данных" → WARNING о незаполненном обязательном свойстве
     *   - для applicable + mandatory — отсутствующее ключевое слово → ERROR
     */
    private fun validateExtraProperties(
        classRule: ClassRule,
        component: Component,
        resolvedCommon: ResolvedCommon,
        issues: MutableList<ValidationIssue>,
    ) {
        // Собрать ВСЕ известные ключи из правил:
        // 1. extraProperties самого класса
        // 2. Все свойства из resolvedCommon (независимо от applicability)
        val allKnownKeys = mutableSetOf<String>()

        classRule.extraProperties.forEach { rule ->
            allKnownKeys.add(rule.key)
        }

        resolvedCommon.properties.keys.forEach { key ->
            allKnownKeys.add(key)
        }

        val fileExtraKeys = component.extraProperties.map { it.key }.toSet()

        // Проверка: лишние свойства в extraProperties (не из набора всех known-ключей)
        fileExtraKeys.filter { it !in allKnownKeys }.forEach { key ->
            issues.add(
                ValidationIssue(
                    key, "extra", Severity.WARNING,
                    "Свойство extraProperties '$key' не определено в правилах",
                ),
            )
        }

        // Проверка обязательных свойств classRule.extraProperties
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

        // Проверка обязательных resolvedCommon свойств (applicable + mandatory)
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

        // Проверка каждого присутствующего extra-свойства
        component.extraProperties.forEach { fileProp ->
            val ruleKey = fileProp.key

            // Ищем правило: сначала в class extraProperties, затем в resolved common
            val classPropRule = classRule.extraProperties.find { it.key == ruleKey }
            val commonPropRule = resolvedCommon.properties[ruleKey]

            // Для common-свойств создаём PropertyRule из CommonPropertyRule для единой проверки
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

            // Проверка unit, type, enum, tolerance, range
            propRule?.let { validateProperty(it, fileProp, "extra", issues) }

            // Семантика "нет данных" по applicability
            when (applicability) {
                Applicability.NOT_APPLICABLE -> {
                    if (fileProp.value != ABSENT_VALUE) {
                        issues.add(
                            ValidationIssue(
                                ruleKey, "extra", Severity.WARNING,
                                "Свойство '$ruleKey' не применимо для класса '${classRule.`class`}'",
                            ),
                        )
                    }
                }
                Applicability.APPLICABLE -> {
                    // "нет данных" допустимо (реальный пропуск), но если mandatory → предупреждение
                    if (fileProp.value == ABSENT_VALUE && isMandatory) {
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

        // Проверка not_applicable свойств: ОБЯЗАНЫ присутствовать со значением "нет данных"
        resolvedCommon.properties.forEach { (key, propRule) ->
            if (propRule.applicability == Applicability.NOT_APPLICABLE) {
                val fileProp = component.extraProperties.find { it.key == key }
                if (fileProp == null) {
                    issues.add(
                        ValidationIssue(
                            key, "extra", Severity.ERROR,
                            "Свойство '$key' не применимо, но отсутствует в extraProperties (обязано присутствовать со значением '$ABSENT_VALUE')",
                        ),
                    )
                }
            }
        }
    }

    /**
     * Проверка свойства: unit, type parsing, enum.
     * Для секции "extra" проверка mandatory + "нет данных" выполняется отдельно в validateExtraProperties.
     */
    private fun validateProperty(
        rule: PropertyRule,
        fileProp: Property,
        section: String,
        issues: MutableList<ValidationIssue>,
    ) {
        // Проверка unit
        if (rule.unit.isNotEmpty() && fileProp.unit != rule.unit) {
            issues.add(
                ValidationIssue(
                    rule.key, section, Severity.ERROR,
                    "Единица измерения не совпадает: '$rule.key' — получено '${fileProp.unit}', ожидается '${rule.unit}'",
                ),
            )
        }

        // Проверка типа значения
        val value = fileProp.value.trim()
        if (value.isEmpty() || value == ABSENT_VALUE) {
            // Для main — обработка «нет данных» делается в validateMainProperties
            // Для extra — обработка «нет данных» делается в validateExtraProperties
            return
        }

        when (rule.type) {
            "number" -> {
                if (!isNumericValue(value)) {
                    issues.add(
                        ValidationIssue(
                            rule.key, section, Severity.ERROR,
                            "Значение '$value' свойства '$rule.key' не является числом",
                        ),
                    )
                }
            }
            "enum" -> {
                if (rule.allowed.isNotEmpty() && value !in rule.allowed) {
                    issues.add(
                        ValidationIssue(
                            rule.key, section, Severity.ERROR,
                            "Значение '$value' свойства '$rule.key' не входит в allowed: ${rule.allowed}",
                        ),
                    )
                }
            }
            "tolerance" -> {
                if (!isToleranceValue(value)) {
                    issues.add(
                        ValidationIssue(
                            rule.key, section, Severity.ERROR,
                            "Формат допусков неверный для '$rule.key': '$value' (ожидается '±N')",
                        ),
                    )
                }
            }
            "range" -> {
                if (!isRangeValue(value)) {
                    issues.add(
                        ValidationIssue(
                            rule.key, section, Severity.ERROR,
                            "Формат диапазона неверный для '$rule.key': '$value' (ожидается 'число..число')",
                        ),
                    )
                }
            }
            // "string" — без дополнительной проверки
        }
    }

    /**
     * Проверка маркера «нет данных».
     */
    private fun checkAbsentMarker(
        rule: CommonPropertyRule,
        fileProp: Property,
        section: String,
        issues: MutableList<ValidationIssue>,
    ) {
        val value = fileProp.value.trim()
        if (value == ABSENT_VALUE) {
            if (rule.applicability == Applicability.NOT_APPLICABLE) {
                // OK — "нет данных" допустимо для not_applicable
            } else {
                // "нет данных" допустимо для applicable (реальный пропуск)
            }
        }
    }

    /**
     * Cross-checks: числовые сравнения из common.
     */
    private fun validateCrossChecks(
        component: Component,
        resolvedCommon: ResolvedCommon,
        issues: MutableList<ValidationIssue>,
    ) {
        resolvedCommon.crossChecks.forEach { check ->
            when {
                check.contains("T_A_min") && check.contains("<=") && check.contains("T_A_max") -> {
                    validateCrossCheckNumeric(
                        component, "T_A_min", "T_A_max", "T_A_min <= T_A_max", issues,
                    )
                }
                check.contains("T_j_min") && check.contains("<=") && check.contains("T_j_max") -> {
                    validateCrossCheckNumeric(
                        component, "T_j_min", "T_j_max", "T_j_min <= T_j_max", issues,
                    )
                }
                check.contains("T_stg_min") && check.contains("<=") && check.contains("T_stg_max") -> {
                    validateCrossCheckNumeric(
                        component, "T_stg_min", "T_stg_max", "T_stg_min <= T_stg_max", issues,
                    )
                }
            }
        }
    }

    private fun validateCrossCheckNumeric(
        component: Component,
        keyMin: String,
        keyMax: String,
        checkName: String,
        issues: MutableList<ValidationIssue>,
    ) {
        val propMin = component.extraProperties.find { it.key == keyMin }
        val propMax = component.extraProperties.find { it.key == keyMax }

        // Если хотя бы одно не числовое — пропускаем
        if (propMin == null || propMax == null) return
        if (propMin.value.trim() == ABSENT_VALUE || propMax.value.trim() == ABSENT_VALUE) return

        val minVal = propMin.value.trim().toDoubleOrNull()
        val maxVal = propMax.value.trim().toDoubleOrNull()

        if (minVal != null && maxVal != null && minVal > maxVal) {
            issues.add(
                ValidationIssue(
                    keyMin, "extra", Severity.ERROR,
                    "Cross-check failed: $checkName (получено ${propMin.value} > ${propMax.value})",
                ),
            )
        }
    }

    /**
     * Проверка: является ли строка числовым значением.
     * Допускается: "10", "-40", "+85", "1.5", "10.5", "3.3", "1.7..3.6" (range), ">300"
     */
    private fun isNumericValue(value: String): Boolean {
        val trimmed = value.trim()
        // Убираем префиксы/суффиксы вроде ">" или "<"
        val clean = trimmed.removePrefix(">").removePrefix("<").removePrefix(">=").removePrefix("<=")
        // Range: "1.7..3.6"
        if (clean.contains("..")) {
            val parts = clean.split("..")
            return parts.size == 2 && parts.all { it.trim().toDoubleOrNull() != null }
        }
        return clean.toDoubleOrNull() != null
    }

    /**
     * Формат допусков: "±N" (например, "±1", "±10").
     */
    private fun isToleranceValue(value: String): Boolean {
        return Regex("^±\\d+$").matches(value.trim())
    }

    /**
     * Формат диапазона: "число..число" (две точки).
     */
    private fun isRangeValue(value: String): Boolean {
        return Regex("^[+-]?\\d+(?:\\.\\d+)?\\.\\.[+-]?\\d+(?:\\.\\d+)?\$").matches(value.trim())
    }
}
