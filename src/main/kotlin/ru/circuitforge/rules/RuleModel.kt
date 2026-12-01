package ru.circuitforge.rules

import kotlinx.serialization.*
import kotlinx.serialization.descriptors.*
import kotlinx.serialization.encoding.*
import kotlinx.serialization.json.*

/**
 * Ошибки загрузки правил.
 */
sealed class RuleLoadError {
    data class UnknownKey(val file: String, val key: String) : RuleLoadError()

    data class MissingField(val file: String, val field: String, val reason: String) : RuleLoadError()

    data class InvalidCrossCheck(val file: String, val index: Int, val reason: String) : RuleLoadError()

    data class DuplicateKey(val file: String, val key: String) : RuleLoadError()

    data class EnumWithoutAllowed(val file: String, val key: String) : RuleLoadError()

    data class AllowedForNonEnum(val file: String, val key: String) : RuleLoadError()

    data class NotApplicableInCommon(val file: String, val key: String) : RuleLoadError()

    data class OverrideUnknownProperty(val file: String, val classRule: String, val key: String) : RuleLoadError()

    data class SchemaVersionMismatch(val file: String, val expected: Int, val actual: Int) : RuleLoadError()

    data class ClassMismatch(val file: String, val fileName: String, val classValue: String) : RuleLoadError()
}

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
    val absentValues: AbsentValuesConfig = AbsentValuesConfig(),
    val validationPolicy: ValidationPolicy = ValidationPolicy(),
    val documentPolicy: DocumentPolicy = DocumentPolicy(),
    val crossChecks: List<CrossCheckRuleOrString> = emptyList(),
)

/**
 * Кросс-чек: либо структурированный объект {left, op, right}, либо legacy-строка.
 */
@Serializable(CrossCheckRuleOrStringSerializer::class)
sealed class CrossCheckRuleOrString {
    data class Structured(val rule: CrossCheckRule) : CrossCheckRuleOrString()

    data class Legacy(val text: String) : CrossCheckRuleOrString()

    fun toCrossCheckRule(): CrossCheckRule? =
        when (this) {
            is Structured -> rule
            is Legacy -> null
        }
}

object CrossCheckRuleOrStringSerializer : KSerializer<CrossCheckRuleOrString> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("CrossCheckRuleOrString", PrimitiveKind.STRING)

    override fun serialize(
        encoder: Encoder,
        value: CrossCheckRuleOrString,
    ) {
        when (value) {
            is CrossCheckRuleOrString.Structured -> {
                val json = Json { ignoreUnknownKeys = true }
                encoder.encodeString(json.encodeToString(CrossCheckRule.serializer(), value.rule))
            }
            is CrossCheckRuleOrString.Legacy -> encoder.encodeString(value.text)
        }
    }

    override fun deserialize(decoder: Decoder): CrossCheckRuleOrString {
        val jsonDecoder =
            decoder as? JsonDecoder
                ?: throw SerializationException("CrossCheckRuleOrString can only be decoded by JsonDecoder")
        val element = jsonDecoder.decodeJsonElement()
        return when (element) {
            is JsonObject -> {
                try {
                    val json = Json { ignoreUnknownKeys = true }
                    val rule = json.decodeFromString(CrossCheckRule.serializer(), element.toString())
                    CrossCheckRuleOrString.Structured(rule)
                } catch (e: Exception) {
                    CrossCheckRuleOrString.Legacy(element.toString())
                }
            }
            is JsonPrimitive -> CrossCheckRuleOrString.Legacy(element.content)
            else -> CrossCheckRuleOrString.Legacy(element.toString())
        }
    }
}

/**
 * Структурированное кросс-чек правило.
 */
@Serializable
data class CrossCheckRule(
    val left: String,
    val op: String,
    val right: String,
    val onlyIfBothApplicable: Boolean = false,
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
 * Конфигурация плейсхолдеров (absentValues).
 */
@Serializable
data class AbsentValuesConfig(
    val match: AbsentValuesMatch = AbsentValuesMatch(),
    val missingField: String = "error",
    val emptyString: String = "error",
    val literals: List<AbsentValueLiteral> = emptyList(),
)

/**
 * Настройки сопоставления литералов.
 */
@Serializable
data class AbsentValuesMatch(
    val trim: Boolean = true,
    val caseSensitive: Boolean = true,
)

/**
 * Один литерал плейсхолдера (например, "нет данных").
 */
@Serializable
data class AbsentValueLiteral(
    val literal: String,
    val meaning: String = "",
    val onlyForTypes: List<String> = emptyList(),
    val treatment: TreatmentPolicy = TreatmentPolicy(),
)

/**
 * Политика обработки для литерала.
 */
@Serializable
data class TreatmentPolicy(
    val applicable: ApplicableTreatment = ApplicableTreatment(),
    val not_applicable: String = "ok",
)

/**
 * Обработка для applicable-свойств.
 */
@Serializable
data class ApplicableTreatment(
    val mandatory: KindSeverity = KindSeverity(),
    val optional: KindSeverity = KindSeverity(),
)

/**
 * Уровень строгости в зависимости от стадии (base/instance).
 */
@Serializable
data class KindSeverity(
    val base: String = "ok",
    val instance: String = "warning",
)

/**
 * Политика валидации (validationPolicy).
 */
@Serializable
data class ValidationPolicy(
    val missingKind: String = "warning",
    val defaultKind: String = "instance",
    val description: DescriptionPolicy = DescriptionPolicy(),
    val unit: UnitPolicy = UnitPolicy(),
    val value: ValuePolicy = ValuePolicy(),
    val onError: String = "blockSave",
    val onWarning: String = "pass",
)

/**
 * Политика для поля description.
 */
@Serializable
data class DescriptionPolicy(
    val required: String = "warning",
    val empty: String = "error",
    val mismatch: String = "error",
)

/**
 * Политика для поля unit.
 */
@Serializable
data class UnitPolicy(
    val required: String = "error",
    val mismatch: String = "error",
)

/**
 * Политика для поля value.
 */
@Serializable
data class ValuePolicy(
    val parseError: String = "error",
    val notInAllowed: String = "error",
)

/**
 * Политика валидации полей документа (documentPolicy).
 */
@Serializable
data class DocumentPolicy(
    val fields: Map<String, DocumentFieldPolicy> = emptyMap(),
)

/**
 * Политика для одного поля документа.
 */
@Serializable
data class DocumentFieldPolicy(
    val type: String = "string",
    val required: String = "warning",
    val allowed: List<String> = emptyList(),
    val unique: Boolean = false,
    val default: String = "",
    val matchClassRule: String = "",
    val requiredOnKind: Map<String, String> = emptyMap(),
    val minItems: Int = 0,
    val item: DocumentFieldPolicy? = null,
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
    val portsTemplate: List<PortTemplate> = emptyList(),
)

/**
 * Шаблон вывода для генерации.
 */
@Serializable
data class PortTemplate(
    val name: String = "",
    val description: String = "",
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
    val crossChecks: List<CrossCheckRule>,
    val valueRules: ValueRules,
    val absentValues: AbsentValuesConfig,
    val validationPolicy: ValidationPolicy,
    val documentPolicy: DocumentPolicy,
)
