package ru.circuitforge.rules

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.nio.file.Files

class RuleRepositoryTest {
    @Test
    fun `loadGlobalRules returns non-empty bundle`() {
        val bundle = RuleRepository.loadGlobalRules()
        assertNotNull(bundle)
        // Должны быть общие свойства
        assertTrue(bundle.common.properties.isNotEmpty(), "common должен содержать свойства")
        // Должны быть правила классов
        assertTrue(bundle.classRules.isNotEmpty(), "должны быть загружены правила классов")
    }

    @Test
    fun `loadProjectRules returns empty bundle when no rules directory`() {
        val tempDir = Files.createTempDirectory("rule-test")
        try {
            val bundle = RuleRepository.loadProjectRules(tempDir)
            assertNotNull(bundle)
            assertTrue(bundle.common.properties.isEmpty(), "project common должен быть пустым")
            assertTrue(bundle.classRules.isEmpty(), "project class rules должен быть пустым")
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `project rules override global`() {
        val tempDir = Files.createTempDirectory("rule-test")
        try {
            val rulesDir = tempDir.resolve("rules")
            Files.createDirectories(rulesDir)

            // Создаём project override для Resistor
            val resistorOverride = """{
  "schemaVersion": 1,
  "class": "Resistor",
  "displayName": "Резистор (project)",
  "refPrefix": "R",
  "mainProperties": [
    { "key": "resistance", "type": "number", "unit": "Ом", "mandatory": true, "description": "Override" },
    { "key": "power", "type": "number", "unit": "Вт", "mandatory": true, "description": "Override" },
    { "key": "package", "type": "string", "unit": "", "mandatory": true, "description": "Override" }
  ],
  "extraProperties": [
    { "key": "tolerance", "type": "tolerance", "unit": "%", "mandatory": false, "description": "Override" },
    { "key": "TCR", "type": "number", "unit": "ppm/°C", "mandatory": false, "description": "Override" }
  ],
  "overrides": {
    "T_j_min": { "applicability": "not_applicable" },
    "T_j_max": { "applicability": "not_applicable" }
  }
}"""
            Files.writeString(rulesDir.resolve("Resistor.json"), resistorOverride)

            val global = RuleRepository.loadGlobalRules()
            val project = RuleRepository.loadProjectRules(tempDir)
            val merged = RuleRepository.mergeRules(global, project)

            // Project Resistor должен переопределить global
            val resistor = merged.classRules["Resistor"]
            assertNotNull(resistor)
            assertEquals("Резистор (project)", resistor!!.displayName)
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `mergeRules combines global and project class rules`() {
        val tempDir = Files.createTempDirectory("rule-test")
        try {
            val rulesDir = tempDir.resolve("rules")
            Files.createDirectories(rulesDir)

            // Project добавляет новый класс
            val switchRule = """{
  "schemaVersion": 1,
  "class": "Switch",
  "displayName": "Switch (project)",
  "refPrefix": "SW",
  "mainProperties": [
    { "key": "type", "type": "string", "unit": "", "mandatory": true }
  ],
  "extraProperties": [],
  "overrides": {}
}"""
            Files.writeString(rulesDir.resolve("Switch.json"), switchRule)

            val global = RuleRepository.loadGlobalRules()
            val project = RuleRepository.loadProjectRules(tempDir)
            val merged = RuleRepository.mergeRules(global, project)

            // Global классы должны остаться
            assertTrue(merged.classRules.containsKey("Resistor"))
            assertTrue(merged.classRules.containsKey("Capacitor"))
            // Project класс должен добавиться
            assertTrue(merged.classRules.containsKey("Switch"))
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `resolveCommonForClass applies overrides`() {
        val common =
            RuleSchema(
                properties =
                    mapOf(
                        "T_A_min" to CommonPropertyRule(type = "number", applicability = Applicability.APPLICABLE, mandatory = false),
                        "T_A_max" to CommonPropertyRule(type = "number", applicability = Applicability.APPLICABLE, mandatory = true),
                        "T_j_min" to CommonPropertyRule(type = "number", applicability = Applicability.APPLICABLE, mandatory = false),
                        "T_j_max" to CommonPropertyRule(type = "number", applicability = Applicability.APPLICABLE, mandatory = true),
                    ),
            )
        val classRule =
            ClassRule(
                `class` = "Resistor",
                overrides =
                    mapOf(
                        "T_j_min" to OverrideRule(applicability = Applicability.NOT_APPLICABLE),
                        "T_j_max" to OverrideRule(applicability = Applicability.NOT_APPLICABLE),
                    ),
            )

        val resolved = RuleRepository.resolveCommonForClass(common, classRule)

        // T_A_min и T_A_max должны остаться APPLICABLE
        assertEquals(Applicability.APPLICABLE, resolved.properties["T_A_min"]?.applicability)
        assertEquals(Applicability.APPLICABLE, resolved.properties["T_A_max"]?.applicability)
        // T_j_min и T_j_max должны быть NOT_APPLICABLE
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_min"]?.applicability)
        assertEquals(Applicability.NOT_APPLICABLE, resolved.properties["T_j_max"]?.applicability)
    }

    @Test
    fun `resolveCommonForClass preserves non-overridden fields`() {
        val common =
            RuleSchema(
                properties =
                    mapOf(
                        "T_j_min" to
                            CommonPropertyRule(
                                section = "extraProperties",
                                type = "number",
                                unit = "°C",
                                applicability = Applicability.APPLICABLE,
                                mandatory = false,
                                description = "Min junction temp",
                            ),
                        "T_j_max" to
                            CommonPropertyRule(
                                section = "extraProperties",
                                type = "number",
                                unit = "°C",
                                applicability = Applicability.APPLICABLE,
                                mandatory = true,
                                description = "Max junction temp",
                            ),
                    ),
            )
        val classRule =
            ClassRule(
                `class` = "Resistor",
                overrides =
                    mapOf(
                        "T_j_min" to OverrideRule(applicability = Applicability.NOT_APPLICABLE),
                        "T_j_max" to OverrideRule(applicability = Applicability.NOT_APPLICABLE),
                    ),
            )

        val resolved = RuleRepository.resolveCommonForClass(common, classRule)

        // Applicability изменилась, но остальные поля сохранились
        val tJMin = resolved.properties["T_j_min"]
        assertEquals(Applicability.NOT_APPLICABLE, tJMin?.applicability)
        assertEquals("extraProperties", tJMin?.section)
        assertEquals("number", tJMin?.type)
        assertEquals("°C", tJMin?.unit)
        assertEquals(false, tJMin?.mandatory)
        assertEquals("Min junction temp", tJMin?.description)

        val tJMax = resolved.properties["T_j_max"]
        assertEquals(Applicability.NOT_APPLICABLE, tJMax?.applicability)
        assertEquals("extraProperties", tJMax?.section)
        assertEquals("number", tJMax?.type)
        assertEquals("°C", tJMax?.unit)
        assertEquals(true, tJMax?.mandatory)
        assertEquals("Max junction temp", tJMax?.description)
    }

    @Test
    fun `resolveCommonForClass — partial override only changes specified fields`() {
        val common =
            RuleSchema(
                properties =
                    mapOf(
                        "T_j_max" to
                            CommonPropertyRule(
                                type = "number",
                                unit = "°C",
                                applicability = Applicability.APPLICABLE,
                                mandatory = true,
                                description = "Max junction temp",
                            ),
                    ),
            )
        // Override меняет только mandatory, applicability остаётся APPLICABLE (по умолчанию)
        val classRule =
            ClassRule(
                `class` = "MCU",
                overrides =
                    mapOf(
                        "T_j_max" to OverrideRule(mandatory = false),
                    ),
            )

        val resolved = RuleRepository.resolveCommonForClass(common, classRule)

        val tJMax = resolved.properties["T_j_max"]
        assertEquals(Applicability.APPLICABLE, tJMax?.applicability)
        assertEquals(false, tJMax?.mandatory)
        assertEquals("number", tJMax?.type)
        assertEquals("°C", tJMax?.unit)
    }

    @Test
    fun `getClassRule returns null for unknown class`() {
        val bundle = RuleRepository.loadGlobalRules()
        assertNull(bundle.getClassRule("NonExistentClass"))
    }
}
