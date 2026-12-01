package ru.circuitforge.rules

import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import ru.circuitforge.project.Component
import ru.circuitforge.project.Property
import java.nio.file.Files
import java.nio.file.Path

/**
 * Утилита миграции существующих .cfcomp файлов в соответствие с новыми правилами.
 *
 * Дополняет файлы недостающими свойствами из merged-правила:
 * - description и unit берутся из merged
 * - value берётся из первого литерала absentValues, подходящего по onlyForTypes
 *
 * Идемпотентна: повторный запуск не меняет уже мигрированные файлы.
 */
object ComponentMigrationTool {
    private val logger = LoggerFactory.getLogger(ComponentMigrationTool::class.java)
    private val json =
        Json {
            ignoreUnknownKeys = true
            prettyPrint = true
        }

    /**
     * Результат dry-run — список изменений, которые будут применены.
     */
    data class MigrationChange(
        val componentSlug: String,
        val addedProperties: List<String>,
        val missingDescriptions: List<String>,
    )

    /**
     * Dry-run: показывает что будет изменено без применения.
     */
    fun dryRun(projectDir: Path): List<MigrationChange> {
        val rules = RuleRepository.loadRulesForProject(projectDir)
        val componentsDir = projectDir.resolve("components")
        if (!Files.exists(componentsDir)) {
            logger.warn("Components directory not found: $componentsDir")
            return emptyList()
        }

        val changes = mutableListOf<MigrationChange>()
        Files.list(componentsDir).use { stream ->
            stream.filter { it.fileName.toString().endsWith(".cfcomp") }
                .forEach { path ->
                    try {
                        val content = Files.readString(path)
                        val component = json.decodeFromString(Component.serializer(), content)
                        val slug = path.fileName.toString().removeSuffix(".cfcomp")
                        val change = computeChanges(component, rules, slug)
                        if (change.addedProperties.isNotEmpty() || change.missingDescriptions.isNotEmpty()) {
                            changes.add(change)
                        }
                    } catch (e: Exception) {
                        logger.warn("Failed to parse ${path.fileName}: ${e.message}")
                    }
                }
        }
        return changes
    }

    /**
     * Применить миграцию: дополнить файлы недостающими свойствами.
     */
    fun migrate(projectDir: Path) {
        val rules = RuleRepository.loadRulesForProject(projectDir)
        val componentsDir = projectDir.resolve("components")
        if (!Files.exists(componentsDir)) {
            logger.warn("Components directory not found: $componentsDir")
            return
        }

        val changes = dryRun(projectDir)
        logger.info("Migration: ${changes.size} files need changes")

        changes.forEach { change ->
            val path = componentsDir.resolve("${change.componentSlug}.cfcomp")
            try {
                val content = Files.readString(path)
                val component = json.decodeFromString(Component.serializer(), content)
                val migrated = applyChanges(component, rules)
                val newContent = json.encodeToString(Component.serializer(), migrated)
                Files.writeString(path, newContent)
                logger.info("Migrated: ${change.componentSlug} — added ${change.addedProperties.size} properties")
            } catch (e: Exception) {
                logger.error("Failed to migrate ${change.componentSlug}: ${e.message}")
            }
        }
    }

    private fun computeChanges(
        component: Component,
        rules: RulesBundle,
        slug: String,
    ): MigrationChange {
        val classRule =
            rules.getClassRule(component.componentClass)
                ?: return MigrationChange(slug, emptyList(), emptyList())

        val resolvedCommon = RuleRepository.resolveCommonForClass(rules.common, classRule)
        val merged = buildMerged(classRule, resolvedCommon)

        val fileMainKeys = component.mainProperties.map { it.key }.toSet()
        val fileExtraKeys = component.extraProperties.map { it.key }.toSet()

        val addedProperties = mutableListOf<String>()
        val missingDescriptions = mutableListOf<String>()

        // Check main properties
        merged.filter { it.value.section == "mainProperties" }.forEach { (key, propRule) ->
            val fileProp = component.mainProperties.find { it.key == key }
            if (fileProp == null) {
                // Property missing — needs to be added
                addedProperties.add(key)
            } else {
                // Check description
                if (fileProp.description.isBlank() && propRule.description.isNotEmpty()) {
                    missingDescriptions.add(key)
                }
            }
        }

        // Check extra properties
        merged.filter { it.value.section == "extraProperties" }.forEach { (key, propRule) ->
            val fileProp = component.extraProperties.find { it.key == key }
            if (fileProp == null) {
                addedProperties.add(key)
            } else {
                if (fileProp.description.isBlank() && propRule.description.isNotEmpty()) {
                    missingDescriptions.add(key)
                }
            }
        }

        return MigrationChange(slug, addedProperties, missingDescriptions)
    }

    private fun applyChanges(
        component: Component,
        rules: RulesBundle,
    ): Component {
        val classRule =
            rules.getClassRule(component.componentClass)
                ?: return component

        val resolvedCommon = RuleRepository.resolveCommonForClass(rules.common, classRule)
        val merged = buildMerged(classRule, resolvedCommon)

        val absentLiteral = resolvedCommon.absentValues.literals.firstOrNull()?.literal ?: "нет данных"

        var updatedMain = component.mainProperties.toMutableList()
        var updatedExtra = component.extraProperties.toMutableList()

        // Add missing main properties
        merged.filter { it.value.section == "mainProperties" }.forEach { (key, propRule) ->
            if (updatedMain.none { it.key == key }) {
                updatedMain.add(
                    Property(
                        key = key,
                        description = propRule.description,
                        value = absentLiteral,
                        unit = propRule.unit,
                    ),
                )
            }
        }

        // Add missing extra properties
        merged.filter { it.value.section == "extraProperties" }.forEach { (key, propRule) ->
            if (updatedExtra.none { it.key == key }) {
                updatedExtra.add(
                    Property(
                        key = key,
                        description = propRule.description,
                        value = absentLiteral,
                        unit = propRule.unit,
                    ),
                )
            }
        }

        // Fix descriptions where missing
        updatedMain =
            updatedMain.map { prop ->
                if (prop.description.isBlank()) {
                    val rule = merged[prop.key]
                    if (rule != null && rule.description.isNotEmpty()) {
                        prop.copy(description = rule.description)
                    } else {
                        prop
                    }
                } else {
                    prop
                }
            }.toMutableList()

        // Fix descriptions where missing
        updatedExtra =
            updatedExtra.map { prop ->
                if (prop.description.isBlank()) {
                    val rule = merged[prop.key]
                    if (rule != null && rule.description.isNotEmpty()) {
                        prop.copy(description = rule.description)
                    } else {
                        prop
                    }
                } else {
                    prop
                }
            }.toMutableList()

        return component.copy(
            mainProperties = updatedMain,
            extraProperties = updatedExtra,
        )
    }

    private fun buildMerged(
        classRule: ClassRule,
        resolvedCommon: ResolvedCommon,
    ): Map<String, CommonPropertyRule> {
        val merged = mutableMapOf<String, CommonPropertyRule>()

        // Add common properties
        resolvedCommon.properties.forEach { (key, prop) ->
            merged[key] = prop
        }

        // Override with main properties
        classRule.mainProperties.forEach { prop ->
            merged[prop.key] =
                CommonPropertyRule(
                    section = "mainProperties",
                    type = prop.type,
                    unit = prop.unit,
                    applicability = Applicability.APPLICABLE,
                    mandatory = prop.mandatory,
                    description = prop.description,
                )
        }

        // Override with extra properties
        classRule.extraProperties.forEach { prop ->
            merged[prop.key] =
                CommonPropertyRule(
                    section = "extraProperties",
                    type = prop.type,
                    unit = prop.unit,
                    applicability = Applicability.APPLICABLE,
                    mandatory = prop.mandatory,
                    description = prop.description,
                )
        }

        return merged
    }
}
