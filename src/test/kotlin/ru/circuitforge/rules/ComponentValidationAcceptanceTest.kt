package ru.circuitforge.rules

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import ru.circuitforge.project.Component
import ru.circuitforge.project.Port
import ru.circuitforge.project.Property
import java.nio.file.Paths

/**
 * Приёмочные тесты валидации компонентов.
 *
 * Тестовые правила загружаются из src/test/resources/rules/ — изолированы от диска.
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
    private fun loadTestRules(): RulesBundle {
        val rulesDir = Paths.get("src/test/resources/rules")
        return RuleRepository.loadRulesForProject(rulesDir)
    }

    private fun buildCapacitor(
        kind: String = "instance",
        refDes: String = "C2",
        mainProps: List<Property> = emptyList(),
        extraProps: List<Property> = emptyList(),
    ): Component =
        Component(
            componentClass = "Capacitor",
            name = "Capacitor",
            description = "test",
            refPrefix = "C",
            refDes = refDes,
            kind = kind,
            ports = listOf(Port(1, "1", "Pin1", "Terminal 1"), Port(2, "2", "Pin2", "Terminal 2")),
            mainProperties = mainProps,
            extraProperties = extraProps,
        )

    private fun buildResistor(
        kind: String = "instance",
        refDes: String = "R7",
        mainProps: List<Property> = emptyList(),
        extraProps: List<Property> = emptyList(),
    ): Component =
        Component(
            componentClass = "Resistor",
            name = "Resistor",
            description = "test",
            refPrefix = "R",
            refDes = refDes,
            kind = kind,
            ports = listOf(Port(1, "1", "Pin1", "Terminal 1"), Port(2, "2", "Pin2", "Terminal 2")),
            mainProperties = mainProps,
            extraProperties = extraProps,
        )

    private fun buildInductor(
        kind: String = "instance",
        refDes: String = "L1",
        mainProps: List<Property> = emptyList(),
        extraProps: List<Property> = emptyList(),
    ): Component =
        Component(
            componentClass = "Inductor",
            name = "Inductor",
            description = "test",
            refPrefix = "L",
            refDes = refDes,
            kind = kind,
            ports = listOf(Port(1, "1", "Pin1", "Terminal 1"), Port(2, "2", "Pin2", "Terminal 2")),
            mainProperties = mainProps,
            extraProperties = extraProps,
        )

    private fun buildMCU(
        kind: String = "instance",
        refDes: String = "U1",
        mainProps: List<Property> = emptyList(),
        extraProps: List<Property> = emptyList(),
    ): Component =
        Component(
            componentClass = "MCU",
            name = "MCU",
            description = "test",
            refPrefix = "DD",
            refDes = refDes,
            kind = kind,
            ports = listOf(Port(1, "1", "Pin1", "Terminal 1"), Port(2, "2", "Pin2", "Terminal 2")),
            mainProperties = mainProps,
            extraProperties = extraProps,
        )

    // ======================== 1. Эталонный Capacitor ========================

    @Test
    fun `capacitor reference validates without warnings`() {
        val rules = loadTestRules()
        val component =
            buildCapacitor(
                mainProps =
                    listOf(
                        Property("capacitance", "Номинальная ёмкость (допускаются пФ, нФ — единица указывается в unit)", "4.7", "мкФ"),
                        Property("voltage", "Номинальное (предельное) напряжение", "10", "В"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                        Property("dielectric", "Тип диэлектрика", "X7R", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск ёмкости", "±10", "%"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-55", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+125", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+125", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        assertTrue(result.isValid, "Эталонный конденсатор должен валидироваться без ошибок")
        assertTrue(result.issues.isEmpty(), "Эталонный конденсатор должен валидироваться без предупреждений, но получено: ${result.issues.map { it.message }}")
    }

    // ======================== 2. Испорченный Capacitor ========================

    @Test
    fun `capacitor corrupted — extra key in extraProperties`() {
        val rules = loadTestRules()
        val component =
            buildCapacitor(
                mainProps =
                    listOf(
                        Property("capacitance", "Номинальная ёмкость (допускаются пФ, нФ — единица указывается в unit)", "4.7", "мкФ"),
                        Property("voltage", "Номинальное (предельное) напряжение", "10", "В"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                        Property("dielectric", "Тип диэлектрика", "X7R", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск ёмкости", "±10", "%"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-55", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+125", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+125", "°C"),
                        Property("unknown_extra_key", "", "boom", ""),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        val extraWarning = result.issues.find { it.propertyKey == "unknown_extra_key" && it.severity == Severity.WARNING }
        assertNotNull(extraWarning, "Лишний ключ в extraProperties должен дать WARNING")
        assertTrue(extraWarning!!.message.contains("не определено в правилах"))
    }

    @Test
    fun `capacitor corrupted — "нет данных" на обязательное applicable T_A_max`() {
        val rules = loadTestRules()
        val component =
            buildCapacitor(
                mainProps =
                    listOf(
                        Property("capacitance", "Номинальная ёмкость (допускаются пФ, нФ — единица указывается в unit)", "4.7", "мкФ"),
                        Property("voltage", "Номинальное (предельное) напряжение", "10", "В"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                        Property("dielectric", "Тип диэлектрика", "X7R", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск ёмкости", "±10", "%"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-55", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "нет данных", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+125", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        val warning = result.issues.find { it.propertyKey == "T_A_max" && it.severity == Severity.WARNING }
        assertNotNull(warning, "T_A_max = «нет данных» на mandatory applicable свойстве → WARNING")
        assertTrue(warning!!.message.contains("не заполнено"))
    }

    @Test
    fun `capacitor corrupted — dielectric "x7r" (case sensitive enum)`() {
        val rules = loadTestRules()
        val component =
            buildCapacitor(
                mainProps =
                    listOf(
                        Property("capacitance", "Номинальная ёмкость (допускаются пФ, нФ — единица указывается в unit)", "4.7", "мкФ"),
                        Property("voltage", "Номинальное (предельное) напряжение", "10", "В"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                        Property("dielectric", "Тип диэлектрика", "x7r", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск ёмкости", "±10", "%"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-55", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+125", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+125", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        val error = result.issues.find { it.propertyKey == "dielectric" && it.severity == Severity.ERROR }
        assertNotNull(error, "dielectric = «x7r» не входит в allowed (регистр значим) → ERROR")
        assertTrue(error!!.message.contains("не входит в allowed") || error.message.contains("x7r"))
    }

    @Test
    fun `capacitor corrupted — all three issues together`() {
        val rules = loadTestRules()
        val component =
            buildCapacitor(
                mainProps =
                    listOf(
                        Property("capacitance", "Номинальная ёмкость (допускаются пФ, нФ — единица указывается в unit)", "4.7", "мкФ"),
                        Property("voltage", "Номинальное (предельное) напряжение", "10", "В"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                        Property("dielectric", "Тип диэлектрика", "x7r", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск ёмкости", "±10", "%"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-55", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "нет данных", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+125", "°C"),
                        Property("bogus_key", "", "123", ""),
                    ),
            )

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
        val rules = loadTestRules()
        val classRule = rules.getClassRule("Resistor")
        assertNotNull(classRule, "Правило Resistor должно существовать")

        val resolved = RuleRepository.resolveCommonForClass(rules.common, classRule!!)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_max"]?.applicability)

        val component =
            buildResistor(
                mainProps =
                    listOf(
                        Property("resistance", "Номинальное сопротивление (допускаются кОм, МОм — единица указывается в unit)", "10000", "Ом"),
                        Property("power", "Номинальная рассеиваемая мощность", "0.25", "Вт"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск сопротивления", "±5", "%"),
                        Property("TCR", "Температурный коэффициент сопротивления", "100", "ppm/°C"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-40", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+85", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+150", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        assertTrue(result.isValid, "Resistor с T_j = «нет данных» должен валидироваться без ошибок")
    }

    @Test
    fun `resistor — T_j not applicable, wrong value gives warning`() {
        val rules = loadTestRules()
        val component =
            buildResistor(
                mainProps =
                    listOf(
                        Property("resistance", "Номинальное сопротивление (допускаются кОм, МОм — единица указывается в unit)", "10000", "Ом"),
                        Property("power", "Номинальная рассеиваемая мощность", "0.25", "Вт"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                    ),
                extraProps =
                    listOf(
                        Property("tolerance", "Допуск сопротивления", "±5", "%"),
                        Property("TCR", "Температурный коэффициент сопротивления", "100", "ppm/°C"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-40", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+85", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "25", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+150", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        val warning = result.issues.find { it.propertyKey == "T_j_min" && it.severity == Severity.WARNING }
        assertNotNull(warning, "T_j_min ≠ «нет данных» для not_applicable → WARNING")
        assertTrue(warning!!.message.contains("не применимо"))
    }

    // ======================== 4. Inductor ========================

    @Test
    fun `inductor — T_j not applicable, must be "нет данных"`() {
        val rules = loadTestRules()
        val classRule = rules.getClassRule("Inductor")
        assertNotNull(classRule, "Правило Inductor должно существовать")

        val resolved = RuleRepository.resolveCommonForClass(rules.common, classRule!!)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_max"]?.applicability)

        val component =
            buildInductor(
                mainProps =
                    listOf(
                        Property("inductance", "Номинальная индуктивность (допускаются нГн, мГн — единица указывается в unit)", "10", "мкГн"),
                        Property("current_rated", "Номинальный ток", "2.0", "А"),
                        Property("package", "Типоразмер корпуса", "0603", ""),
                    ),
                extraProps =
                    listOf(
                        Property("dcr", "Сопротивление обмотки постоянному току", "0.1", "Ом"),
                        Property("srf", "Частота собственного резонанса", "100", "МГц"),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-40", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+85", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+125", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        if (!result.isValid) {
            println("DEBUG inductor issues: ${result.issues.map { "[${it.severity}] ${it.propertyKey}: ${it.message}" }}")
        }
        assertTrue(result.isValid, "Inductor с T_j = «нет данных» должен валидироваться без ошибок")
    }

    // ======================== 5. MCU ========================

    @Test
    fun `mcu — T_j applicable and mandatory`() {
        val rules = loadTestRules()
        val classRule = rules.getClassRule("MCU")
        assertNotNull(classRule, "Правило MCU должно существовать")

        val resolved = RuleRepository.resolveCommonForClass(rules.common, classRule!!)
        assertEquals(Applicability.APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.APPLICABLE, resolved.properties["T_j_max"]?.applicability)
        assertTrue(resolved.properties["T_j_max"]?.mandatory == true)

        val component =
            buildMCU(
                mainProps =
                    listOf(
                        Property("core", "Процессорное ядро", "Cortex-M4", ""),
                        Property("frequency", "Тактовая частота", "168", "МГц"),
                        Property("flash_size", "Объём flash-памяти", "1024", "КБ"),
                        Property("ram_size", "Объём ОЗУ", "256", "КБ"),
                        Property("package", "Типоразмер корпуса", "LQFP100", ""),
                    ),
                extraProps =
                    listOf(
                        Property("supply_voltage", "Диапазон напряжения питания", "1.7..3.6", "В"),
                        Property("producer", "Производитель", "STMicroelectronics", ""),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-40", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+85", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "-40", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "+125", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+150", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        assertTrue(result.isValid, "MCU с заполненными T_j должен валидироваться без ошибок")
    }

    @Test
    fun `mcu — T_j_max missing on mandatory gives warning`() {
        val rules = loadTestRules()
        val component =
            buildMCU(
                mainProps =
                    listOf(
                        Property("core", "Процессорное ядро", "Cortex-M4", ""),
                        Property("frequency", "Тактовая частота", "168", "МГц"),
                        Property("flash_size", "Объём flash-памяти", "1024", "КБ"),
                        Property("ram_size", "Объём ОЗУ", "256", "КБ"),
                        Property("package", "Типоразмер корпуса", "LQFP100", ""),
                    ),
                extraProps =
                    listOf(
                        Property("supply_voltage", "Диапазон напряжения питания", "1.7..3.6", "В"),
                        Property("producer", "Производитель", "STMicroelectronics", ""),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-40", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+85", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "-40", "°C"),
                        Property("T_j_max", "Максимальная температура p-n перехода", "нет данных", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+150", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        val warning = result.issues.find { it.propertyKey == "T_j_max" && it.severity == Severity.WARNING }
        assertNotNull(warning, "T_j_max = «нет данных» на mandatory applicable → WARNING")
        assertTrue(warning!!.message.contains("не заполнено"))
    }

    @Test
    fun `mcu — T_j_max absent gives error`() {
        val rules = loadTestRules()
        val component =
            buildMCU(
                mainProps =
                    listOf(
                        Property("core", "Процессорное ядро", "Cortex-M4", ""),
                        Property("frequency", "Тактовая частота", "168", "МГц"),
                        Property("flash_size", "Объём flash-памяти", "1024", "КБ"),
                        Property("ram_size", "Объём ОЗУ", "256", "КБ"),
                        Property("package", "Типоразмер корпуса", "LQFP100", ""),
                    ),
                extraProps =
                    listOf(
                        Property("supply_voltage", "Диапазон напряжения питания", "1.7..3.6", "В"),
                        Property("producer", "Производитель", "STMicroelectronics", ""),
                        Property("T_A_min", "Минимальная рабочая температура окружающей среды", "-40", "°C"),
                        Property("T_A_max", "Максимальная рабочая температура окружающей среды", "+85", "°C"),
                        Property("T_j_min", "Минимальная температура p-n перехода", "-40", "°C"),
                        Property("T_stg_min", "Минимальная температура хранения", "-55", "°C"),
                        Property("T_stg_max", "Максимальная температура хранения", "+150", "°C"),
                    ),
            )

        val result = ComponentValidator.validate(component, rules)
        val error = result.issues.find { it.propertyKey == "T_j_max" && it.severity == Severity.ERROR }
        assertNotNull(error, "T_j_max отсутствует на applicable mandatory → ERROR")
        assertTrue(error!!.message.contains("Отсутствует обязательное"))
    }
}
