package ru.circuitforge.rules

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName

/**
 * Модель данных для правил валидации компонентов.
 * Парсится из JSON-файлов в resources/rules/ и project/rules/.
 * Глобальная схема правил (common.json).
 * Содержит общие свойства (температуры), правила значений и cross-checks.
 */
@Serializable
data class RuleSchema(
    val schemaVersion: Int = 1,
    val name: String = "common",
    val description: String = "",
    val properties: Map<String, CommonPropertyRule> = emptyMap(),
    val valueRules: ValueRules = ValueRules(),
    val crossChecks: List<String> = emptyList(),
)

/**
 * Правило для общего свойства (например, T_A_min, T_A_max).
 */
@Serializable
data class CommonPropertyRule(
    val section: String = "extraProperties",
    val type: String = "number",
    val unit: String = "",
    val applicability: Applicability = Applicability.APPLICABLE,
    val mandatory: Boolean = false,
    val description: String = "",
)

/**
 * Правила форматирования значений.
 */
@Serializable
data class ValueRules(
    val number: String = "",
    val range: String = "",
    val tolerance: String = "",
    val enum: String = "",
    val absent: String = "",
    val not_applicable: String = "",
)

/**
 * Правило для конкретного класса компонента (Resistor.json, Capacitor.json и т.д.).
 */
@Serializable
data class ClassRule(
    val schemaVersion: Int = 1,
    @SerialName("class")
    val `class`: String = "",
    val displayName: String = "",
    val refPrefix: String = "",
    val mainProperties: List<PropertyRule> = emptyList(),
    val extraProperties: List<PropertyRule> = emptyList(),
    val overrides: Map<String, OverrideRule> = emptyMap(),
    val derived: Map<String, DerivedRule> = emptyMap(),
)

/**
 * Правило для свойства класса (main или extra).
 */
@Serializable
data class PropertyRule(
    val key: String,
    val type: String,
    val unit: String = "",
    val mandatory: Boolean = false,
    val description: String = "",
    val allowed: List<String> = emptyList(),
)

/**
 * Переопределение common-свойства для конкретного класса.
 * Поверхностное слияние: каждое не-null поле перекрывает соответствующее поле CommonPropertyRule.
 */
@Serializable
data class OverrideRule(
    val section: String? = null,
    val type: String? = null,
    val unit: String? = null,
    val applicability: Applicability = Applicability.APPLICABLE,
    val mandatory: Boolean? = null,
    val description: String? = null,
    val allowed: List<String>? = null,
)

/**
 * Вычисляемое (derived) свойство.
 */
@Serializable
data class DerivedRule(
    val formula: String,
    val unit: String = "",
    val description: String = "",
)

/**
 * Применимость свойства.
 */
@Serializable
enum class Applicability {
    @SerialName("applicable")
    APPLICABLE,

    @SerialName("not_applicable")
    NOT_APPLICABLE,

    ;

    companion object {
        fun fromString(value: String): Applicability {
            return when (value.lowercase()) {
                "not_applicable" -> NOT_APPLICABLE
                else -> APPLICABLE
            }
        }
    }
}

/**
 * Бандл правил: common + набор class rules.
 */
data class RulesBundle(
    val common: RuleSchema,
    val classRules: Map<String, ClassRule>,
) {
    fun getClassRule(className: String): ClassRule? = classRules[className]
}

/**
 * Итоговое (resolved) правило для класса — common с применёнными overrides.
 */
data class ResolvedCommon(
    val properties: Map<String, CommonPropertyRule>,
    val crossChecks: List<String>,
    val valueRules: ValueRules,
)
