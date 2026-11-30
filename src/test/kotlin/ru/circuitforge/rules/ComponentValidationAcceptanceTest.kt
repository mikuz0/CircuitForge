package ru.circuitforge.rules

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import ru.circuitforge.project.Component
import ru.circuitforge.project.Property
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Приёмочные тесты валидации компонентов.
 *
 * Сценарии:
 * 1. Эталонный Capacitor — без предупреждений.
 * 2. Испорченный Capacitor:
 *    (а) лишний ключ в extraProperties → WARNING
 *    (б) T_A_max = "нет данных" → WARNING (mandatory, applicable)
 *    (в) dielectric = "x7r" (неверный регистр) → ERROR
 * 3. Resistor: T_j_min/T_j_max = not_applicable, должны быть "нет данных".
 * 4. Inductor: T_j_min/T_j_max = not_applicable, должны быть "нет данных".
 * 5. MCU: T_j_min/T_j_max применимы и обязательны.
 */
class ComponentValidationAcceptanceTest {
    private val json =
        kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
        }

    // ======================== 1. Эталонный Capacitor ========================

    @Test
    fun `capacitor reference validates without warnings`() {
        val path = Paths.get("Documents/components/capacitor-C2.cfcomp")
        val content = Files.readString(path)
        val component = json.decodeFromString(Component.serializer(), content)

        val rules =
            RuleRepository.loadRulesForProject(
                Paths.get("Documents"),
            )

        val result = ComponentValidator.validate(component, rules)

        // Должно быть 0 проблем вообще
        assertTrue(result.isValid, "Эталонный конденсатор должен валидироваться без ошибок")
        assertTrue(result.issues.isEmpty(), "Эталонный конденсатор должен валидироваться без предупреждений, но получено: ${result.issues.map { it.message }}")
    }

    // ======================== 2. Испорченный Capacitor ========================

    @Test
    fun `capacitor corrupted — extra key in extraProperties`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildCapacitor {
                extraProperties =
                    listOf(
                        Property("tolerance", "", "±10", "%"),
                        Property("T_A_min", "", "-55", "°C"),
                        Property("T_A_max", "", "+125", "°C"),
                        Property("T_j_min", "", "нет данных", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+125", "°C"),
                        // лишний ключ
                        Property("unknown_extra_key", "", "boom", ""),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val extraWarning =
            result.issues.find {
                it.propertyKey == "unknown_extra_key" && it.severity == Severity.WARNING
            }
        assertNotNull(extraWarning, "Лишний ключ в extraProperties должен дать WARNING")
        assertTrue(extraWarning!!.message.contains("не определено в правилах"))
    }

    @Test
    fun `capacitor corrupted — "нет данных" на обязательное applicable T_A_max`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildCapacitor {
                extraProperties =
                    listOf(
                        Property("tolerance", "", "±10", "%"),
                        Property("T_A_min", "", "-55", "°C"),
                        // должно быть число
                        Property("T_A_max", "", "нет данных", "°C"),
                        Property("T_j_min", "", "нет данных", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+125", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val warning =
            result.issues.find {
                it.propertyKey == "T_A_max" && it.severity == Severity.WARNING
            }
        assertNotNull(warning, "T_A_max = «нет данных» на mandatory applicable свойстве → WARNING")
        assertTrue(warning!!.message.contains("не заполнено"))
    }

    @Test
    fun `capacitor corrupted — dielectric "x7r" (case sensitive enum)`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildCapacitor {
                mainProperties =
                    listOf(
                        Property("capacitance", "", "4.7", "мкФ"),
                        Property("voltage", "", "10", "В"),
                        Property("package", "", "0603", ""),
                        // должно быть "X7R"
                        Property("dielectric", "", "x7r", ""),
                    )
                extraProperties =
                    listOf(
                        Property("tolerance", "", "±10", "%"),
                        Property("T_A_min", "", "-55", "°C"),
                        Property("T_A_max", "", "+125", "°C"),
                        Property("T_j_min", "", "нет данных", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+125", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val error =
            result.issues.find {
                it.propertyKey == "dielectric" && it.severity == Severity.ERROR
            }
        assertNotNull(error, "dielectric = «x7r» не входит в allowed (регистр значим) → ERROR")
        assertTrue(error!!.message.contains("не входит в allowed") || error.message.contains("x7r"))
    }

    @Test
    fun `capacitor corrupted — all three issues together`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildCapacitor {
                mainProperties =
                    listOf(
                        Property("capacitance", "", "4.7", "мкФ"),
                        Property("voltage", "", "10", "В"),
                        Property("package", "", "0603", ""),
                        // (в) case mismatch
                        Property("dielectric", "", "x7r", ""),
                    )
                extraProperties =
                    listOf(
                        Property("tolerance", "", "±10", "%"),
                        Property("T_A_min", "", "-55", "°C"),
                        // (б) mandatory + "нет данных"
                        Property("T_A_max", "", "нет данных", "°C"),
                        Property("T_j_min", "", "нет данных", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+125", "°C"),
                        // (а) лишний ключ
                        Property("bogus_key", "", "123", ""),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val extraWarning = result.issues.find { it.propertyKey == "bogus_key" && it.severity == Severity.WARNING }
        val tAMaxWarning = result.issues.find { it.propertyKey == "T_A_max" && it.severity == Severity.WARNING }
        val dielectricError = result.issues.find { it.propertyKey == "dielectric" && it.severity == Severity.ERROR }

        assertNotNull(extraWarning, "(а) лишний ключ → WARNING")
        assertNotNull(tAMaxWarning, "(б) T_A_max = «нет данных» → WARNING")
        assertNotNull(dielectricError, "(в) dielectric = «x7r» → ERROR")
    }

    // ======================== 3. Resistor ========================

    @Test
    fun `resistor — T_j not applicable, must be "нет данных"`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val classRule = rules.getClassRule("Resistor")
        assertNotNull(classRule, "Правило Resistor должно существовать")

        // Проверяем, что T_j_min/T_j_max стали not_applicable
        val resolved = RuleRepository.resolveCommonForClass(rules.common, classRule!!)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_max"]?.applicability)

        val component =
            buildResistor {
                mainProperties =
                    listOf(
                        Property("resistance", "", "10000", "Ом"),
                        Property("power", "", "0.25", "Вт"),
                        Property("package", "", "0603", ""),
                    )
                extraProperties =
                    listOf(
                        Property("tolerance", "", "±5", "%"),
                        Property("TCR", "", "100", "ppm/°C"),
                        Property("T_A_min", "", "-40", "°C"),
                        Property("T_A_max", "", "+85", "°C"),
                        Property("T_j_min", "", "нет данных", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+150", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)
        assertTrue(result.isValid, "Resistor с T_j = «нет данных» должен валидироваться без проблем")
    }

    @Test
    fun `resistor — T_j not applicable, wrong value gives warning`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildResistor {
                mainProperties =
                    listOf(
                        Property("resistance", "", "10000", "Ом"),
                        Property("power", "", "0.25", "Вт"),
                        Property("package", "", "0603", ""),
                    )
                extraProperties =
                    listOf(
                        Property("tolerance", "", "±5", "%"),
                        Property("TCR", "", "100", "ppm/°C"),
                        Property("T_A_min", "", "-40", "°C"),
                        Property("T_A_max", "", "+85", "°C"),
                        // не "нет данных"
                        Property("T_j_min", "", "25", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+150", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val warning =
            result.issues.find {
                it.propertyKey == "T_j_min" && it.severity == Severity.WARNING
            }
        assertNotNull(warning, "T_j_min ≠ «нет данных» для not_applicable → WARNING")
        assertTrue(warning!!.message.contains("не применимо"))
    }

    // ======================== 4. Inductor ========================

    @Test
    fun `inductor — T_j not applicable, must be "нет данных"`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val classRule = rules.getClassRule("Inductor")
        assertNotNull(classRule, "Правило Inductor должно существовать")

        val resolved = RuleRepository.resolveCommonForClass(rules.common, classRule!!)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_max"]?.applicability)

        val component =
            buildInductor {
                mainProperties =
                    listOf(
                        Property("inductance", "", "10", "мкГн"),
                        Property("current_rated", "", "2.0", "А"),
                        Property("package", "", "0805", ""),
                    )
                extraProperties =
                    listOf(
                        Property("dcr", "", "0.1", "Ом"),
                        Property("srf", "", "100", "МГц"),
                        Property("T_A_min", "", "-40", "°C"),
                        Property("T_A_max", "", "+85", "°C"),
                        Property("T_j_min", "", "нет данных", "°C"),
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+125", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)
        assertTrue(result.isValid, "Inductor с T_j = «нет данных» должен валидироваться без проблем")
        assertTrue(result.issues.isEmpty(), "Inductor без предупреждений, но получено: ${result.issues.map { it.message }}")
    }

    // ======================== 5. MCU ========================

    @Test
    fun `mcu — T_j applicable and mandatory`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val classRule = rules.getClassRule("MCU")
        assertNotNull(classRule, "Правило MCU должно существовать")

        // MCU не переопределяет T_j_min → applicable
        // MCU переопределяет T_j_max → mandatory: true (из common)
        val resolved = RuleRepository.resolveCommonForClass(rules.common, classRule!!)
        assertEquals(Applicability.APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.APPLICABLE, resolved.properties["T_j_max"]?.applicability)
        assertTrue(resolved.properties["T_j_max"]?.mandatory == true)

        val component =
            buildMCU {
                mainProperties =
                    listOf(
                        Property("core", "", "Cortex-M4", ""),
                        Property("frequency", "", "168", "МГц"),
                        Property("flash_size", "", "1024", "КБ"),
                        Property("ram_size", "", "256", "КБ"),
                        Property("package", "", "LQFP100", ""),
                    )
                extraProperties =
                    listOf(
                        Property("supply_voltage", "", "1.7..3.6", "В"),
                        Property("producer", "", "STMicroelectronics", ""),
                        Property("T_A_min", "", "-40", "°C"),
                        Property("T_A_max", "", "+85", "°C"),
                        Property("T_j_min", "", "-40", "°C"),
                        Property("T_j_max", "", "+125", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+150", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)
        assertTrue(result.isValid, "MCU с заполненными T_j должен валидироваться без проблем")
        assertTrue(result.issues.isEmpty(), "MCU без предупреждений, но получено: ${result.issues.map { it.message }}")
    }

    @Test
    fun `mcu — T_j_max missing on mandatory gives warning`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildMCU {
                mainProperties =
                    listOf(
                        Property("core", "", "Cortex-M4", ""),
                        Property("frequency", "", "168", "МГц"),
                        Property("flash_size", "", "1024", "КБ"),
                        Property("ram_size", "", "256", "КБ"),
                        Property("package", "", "LQFP100", ""),
                    )
                extraProperties =
                    listOf(
                        Property("supply_voltage", "", "1.7..3.6", "В"),
                        Property("producer", "", "STMicroelectronics", ""),
                        Property("T_A_min", "", "-40", "°C"),
                        Property("T_A_max", "", "+85", "°C"),
                        Property("T_j_min", "", "-40", "°C"),
                        // applicable + mandatory → warning
                        Property("T_j_max", "", "нет данных", "°C"),
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+150", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val warning =
            result.issues.find {
                it.propertyKey == "T_j_max" && it.severity == Severity.WARNING
            }
        assertNotNull(warning, "T_j_max = «нет данных» на mandatory applicable → WARNING")
        assertTrue(warning!!.message.contains("не заполнено"))
    }

    @Test
    fun `mcu — T_j_max absent gives error`() {
        val rules = RuleRepository.loadRulesForProject(Paths.get("Documents"))
        val component =
            buildMCU {
                mainProperties =
                    listOf(
                        Property("core", "", "Cortex-M4", ""),
                        Property("frequency", "", "168", "МГц"),
                        Property("flash_size", "", "1024", "КБ"),
                        Property("ram_size", "", "256", "КБ"),
                        Property("package", "", "LQFP100", ""),
                    )
                extraProperties =
                    listOf(
                        Property("supply_voltage", "", "1.7..3.6", "В"),
                        Property("producer", "", "STMicroelectronics", ""),
                        Property("T_A_min", "", "-40", "°C"),
                        Property("T_A_max", "", "+85", "°C"),
                        Property("T_j_min", "", "-40", "°C"),
                        // T_j_max отсутствует полностью (applicable + mandatory)
                        Property("T_stg_min", "", "-55", "°C"),
                        Property("T_stg_max", "", "+150", "°C"),
                    )
            }

        val result = ComponentValidator.validate(component, rules)

        val error =
            result.issues.find {
                it.propertyKey == "T_j_max" && it.severity == Severity.ERROR
            }
        assertNotNull(error, "T_j_max отсутствует на applicable mandatory → ERROR, issues: ${result.issues.map { it.message }}")
        assertTrue(error!!.message.contains("Отсутствует обязательное"))
    }

    // ======================== Helpers ========================

    /**
     * Контекстный builder для создания компонента класса Capacitor.
     */
    private fun buildCapacitor(block: ComponentBuilder.() -> Unit): Component {
        val b = ComponentBuilder("Capacitor")
        b.block()
        return b.build()
    }

    private fun buildResistor(block: ComponentBuilder.() -> Unit): Component {
        val b = ComponentBuilder("Resistor")
        b.block()
        return b.build()
    }

    private fun buildInductor(block: ComponentBuilder.() -> Unit): Component {
        val b = ComponentBuilder("Inductor")
        b.block()
        return b.build()
    }

    private fun buildMCU(block: ComponentBuilder.() -> Unit): Component {
        val b = ComponentBuilder("MCU")
        b.block()
        return b.build()
    }

    /**
     * Простой builder для компонентов.
     */
    private class ComponentBuilder(val componentClass: String) {
        var mainProperties: List<Property> = emptyList()
        var extraProperties: List<Property> = emptyList()

        fun build(): Component =
            Component(
                componentClass = componentClass,
                name = componentClass,
                description = "test",
                refPrefix =
                    when (componentClass) {
                        "Capacitor" -> "C"
                        "Resistor" -> "R"
                        "Inductor" -> "L"
                        "MCU" -> "DD"
                        else -> "?"
                    },
                mainProperties = mainProperties,
                extraProperties = extraProperties,
            )
    }
}
