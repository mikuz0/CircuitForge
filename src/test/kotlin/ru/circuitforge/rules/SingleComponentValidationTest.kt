package ru.circuitforge.rules

import org.junit.jupiter.api.Test
import ru.circuitforge.project.Component
import java.nio.file.Files

class SingleComponentValidationTest {
    @Test
    fun `validate capacitor C2 cfcomp`() {
        val path = java.nio.file.Paths.get("/home/mikuz/soft/IdeaProjects/CircuitForge/Documents/components/capacitor-C2.cfcomp")
        if (!Files.exists(path)) {
            println("SKIP: capacitor-C2.cfcomp not found")
            return
        }
        val content = Files.readString(path)

        val json =
            kotlinx.serialization.json.Json {
                ignoreUnknownKeys = true
                prettyPrint = true
            }

        val component = json.decodeFromString(Component.serializer(), content)

        println("\n=== Загруженный компонент ===")
        println("class: '${component.componentClass}'")
        println("name: '${component.name}'")
        println("refDes: '${component.refDes}'")
        println()

        println("=== mainProperties (${component.mainProperties.size}) ===")
        component.mainProperties.forEach { p ->
            println("  key='${p.key}' value='${p.value}' unit='${p.unit}'")
        }
        println()

        println("=== extraProperties (${component.extraProperties.size}) ===")
        component.extraProperties.forEach { p ->
            println("  key='${p.key}' value='${p.value}' unit='${p.unit}'")
        }
        println()

        val rules =
            RuleRepository.loadRulesForProject(
                java.nio.file.Paths.get("/home/mikuz/soft/IdeaProjects/CircuitForge/Documents"),
            )

        println("=== Правила ===")
        println("common properties: ${rules.common.properties.keys}")
        println("class rules: ${rules.classRules.keys}")
        println()

        val result = ComponentValidator.validate(component, rules)

        println("=== РЕЗУЛЬТАТ ВАЛИДАЦИИ ===")
        println("isValid: ${result.isValid}")
        println("issues: ${result.issues.size}")
        println()

        result.issues.forEachIndexed { i, issue ->
            val icon = if (issue.severity == Severity.ERROR) "❌" else "⚠️"
            println("${i + 1}. $icon [${issue.severity}] ${issue.section}:${issue.propertyKey}")
            println("   ${issue.message}")
            println()
        }

        // Не фейлим тест — это демо
        assert(true)
    }
}
