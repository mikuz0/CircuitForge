package ru.circuitforge.ui.components

import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.layout.*
import javafx.stage.Modality
import javafx.stage.Stage
import ru.circuitforge.i18n.I18n
import ru.circuitforge.project.Port
import ru.circuitforge.project.Property
import ru.circuitforge.rules.Applicability
import ru.circuitforge.rules.ClassRule
import ru.circuitforge.rules.ResolvedCommon
import ru.circuitforge.rules.RuleRepository
import ru.circuitforge.rules.RulesBundle
import ru.circuitforge.ui.common.UiUtils

/**
 * Диалог создания нового компонента на основе правил проекта.
 * Показывает список классов компонентов, позволяет выбрать класс
 * и автоматически заполняет форму портами и свойствами из правил.
 */
class NewComponentFromRuleDialog {
    data class SelectionResult(
        val componentClass: String,
        val displayName: String,
        val refPrefix: String,
        val ports: List<Port>,
        val mainProperties: List<Property>,
        val extraProperties: List<Property>,
    )

    companion object {
        /**
         * Показывает модальное окно выбора класса компонента и возвращает результат.
         * @param parentWindow родительское окно для модальности
         * @param rulesBundle набор правил проекта
         * @return SelectionResult при выборе, null при отмене
         */
        fun showAndSelect(
            parentWindow: javafx.stage.Window?,
            rulesBundle: RulesBundle,
        ): SelectionResult? {
            if (rulesBundle.classRules.isEmpty()) {
                UiUtils.infoAlert(
                    I18n.tr("new.from.rule.title"),
                    I18n.tr("new.from.rule.no.rules"),
                    I18n.tr("new.from.rule.no.rules"),
                )
                return null
            }

            val stage = Stage()

            stage.apply {
                parentWindow?.let { initOwner(it) }
                initModality(Modality.WINDOW_MODAL)
            }

            // ComboBox для выбора класса
            val classComboBox = ComboBox<String>()

            classComboBox.apply {
                items.setAll(rulesBundle.classRules.keys.sorted())
                value = null // Required: must select
            }

            // Поля предпросмотра
            val displayNameLabel = Label()
            val refPrefixLabel = Label()
            val portsLabel = Label()
            val mainPropsLabel = Label()
            val extraPropsLabel = Label()

            // Обновление предпросмотра при выборе класса
            classComboBox.setOnAction {
                val selectedClass = classComboBox.value
                if (selectedClass != null) {
                    val classRule = rulesBundle.classRules[selectedClass]
                    if (classRule != null) {
                        updatePreview(
                            classRule,
                            rulesBundle.common,
                            displayNameLabel,
                            refPrefixLabel,
                            portsLabel,
                            mainPropsLabel,
                            extraPropsLabel,
                        )
                    }
                }
            }

            var result: SelectionResult? = null

            // Кнопки
            val createButton = Button(I18n.tr("new.from.rule.button.create"))

            createButton.apply {
                isDefaultButton = true
                isDisable = true // Required: must select a class
            }
            val cancelButton = Button(I18n.tr("new.from.rule.button.cancel"))

            cancelButton.apply {
                isCancelButton = true
            }

            classComboBox.selectionModel.selectedItemProperty().addListener { _, _, new ->
                createButton.isDisable = new == null || new.isBlank()
            }

            createButton.setOnAction {
                val selectedClass = classComboBox.value ?: return@setOnAction
                val classRule = rulesBundle.classRules[selectedClass] ?: return@setOnAction

                // Генерируем порты из portsTemplate
                val ports = generatePortsFromClassRule(classRule)

                // Генерируем mainProperties
                val mainProperties = generateMainPropertiesFromClassRule(classRule)

                // Генерируем extraProperties
                val resolvedCommon = RuleRepository.resolveCommonForClass(rulesBundle.common, classRule)
                val extraProperties = generateExtraPropertiesFromClassRule(classRule, resolvedCommon)

                result =
                    SelectionResult(
                        componentClass = selectedClass,
                        displayName = classRule.displayName,
                        refPrefix = classRule.refPrefix,
                        ports = ports,
                        mainProperties = mainProperties,
                        extraProperties = extraProperties,
                    )
                stage.close()
            }

            cancelButton.setOnAction {
                stage.close()
            }

            // UI
            val previewGrid = GridPane()

            previewGrid.apply {
                hgap = 10.0
                vgap = 8.0
                padding = Insets(10.0)
            }

            val nameLabel = Label(I18n.tr("new.from.rule.displayName"))
            val prefixLabel = Label(I18n.tr("new.from.rule.refPrefix"))
            val portsTitleLabel = Label(I18n.tr("new.from.rule.ports"))
            val mainPropsTitleLabel = Label(I18n.tr("new.from.rule.mainProps"))
            val extraPropsTitleLabel = Label(I18n.tr("new.from.rule.extraProps"))

            previewGrid.children.setAll(
                nameLabel, displayNameLabel,
                prefixLabel, refPrefixLabel,
                portsTitleLabel, portsLabel,
                mainPropsTitleLabel, mainPropsLabel,
                extraPropsTitleLabel, extraPropsLabel,
            )

            GridPane.setConstraints(nameLabel, 0, 0)
            GridPane.setConstraints(displayNameLabel, 1, 0)
            GridPane.setConstraints(prefixLabel, 0, 1)
            GridPane.setConstraints(refPrefixLabel, 1, 1)
            GridPane.setConstraints(portsTitleLabel, 0, 2)
            GridPane.setConstraints(portsLabel, 1, 2)
            GridPane.setConstraints(mainPropsTitleLabel, 0, 3)
            GridPane.setConstraints(mainPropsLabel, 1, 3)
            GridPane.setConstraints(extraPropsTitleLabel, 0, 4)
            GridPane.setConstraints(extraPropsLabel, 1, 4)

            val classSelection =
                VBox(
                    10.0,
                    Label(I18n.tr("new.from.rule.select.class")),
                    classComboBox,
                )

            classSelection.apply {
                padding = Insets(10.0)
                minWidth = 250.0
            }

            val previewSection =
                VBox(
                    10.0,
                    Label(I18n.tr("components.label.properties")),
                    previewGrid,
                )

            previewSection.apply {
                padding = Insets(10.0)
                minWidth = 400.0
            }

            val content = HBox(20.0, classSelection, previewSection)

            content.apply {
                padding = Insets(10.0)
            }

            val buttonBar = HBox(10.0, createButton, cancelButton)

            buttonBar.apply {
                alignment = Pos.CENTER_RIGHT
                padding = Insets(10.0)
            }

            val root = VBox(0.0, content, buttonBar)

            root.apply {
                style = "-fx-background-color: white;"
            }

            val scene = Scene(root, 700.0, 350.0)
            stage.scene = scene
            stage.title = I18n.tr("new.from.rule.title")
            stage.showAndWait()

            return result
        }

        /**
         * Обновляет поля предпросмотра данными из правила класса.
         */
        private fun updatePreview(
            classRule: ClassRule,
            common: ru.circuitforge.rules.RuleSchema,
            displayNameLabel: Label,
            refPrefixLabel: Label,
            portsLabel: Label,
            mainPropsLabel: Label,
            extraPropsLabel: Label,
        ) {
            displayNameLabel.text = classRule.displayName
            refPrefixLabel.text = classRule.refPrefix

            // Ports preview
            val portsPreview =
                if (classRule.portsTemplate.isNotEmpty()) {
                    classRule.portsTemplate.joinToString(", ") { "${it.name} (${it.description})" }
                } else {
                    I18n.tr("new.from.rule.no.ports")
                }
            portsLabel.text = portsPreview

            // Main properties preview
            val mainPropsPreview = classRule.mainProperties.joinToString(", ") { it.key }
            mainPropsLabel.text = mainPropsPreview.ifBlank { "—" }

            // Extra properties preview
            val resolvedCommon = RuleRepository.resolveCommonForClass(common, classRule)
            val extraProps =
                classRule.extraProperties.map { it.key } +
                    resolvedCommon.properties.filter { it.value.applicability == Applicability.APPLICABLE }.keys
            val extraPropsPreview = extraProps.joinToString(", ")
            extraPropsLabel.text = extraPropsPreview.ifBlank { "—" }
        }

        /**
         * Генерирует порты из portsTemplate правила класса.
         */
        private fun generatePortsFromClassRule(classRule: ClassRule): List<Port> {
            if (classRule.portsTemplate.isEmpty()) {
                // Fallback: создаем один порт
                return listOf(Port(number = 1, pinNumber = "1", name = "Pin1", description = ""))
            }

            return classRule.portsTemplate.mapIndexed { index, template ->
                Port(
                    number = index + 1,
                    pinNumber = "${index + 1}",
                    name = template.name,
                    description = template.description,
                )
            }
        }

        /**
         * Генерирует mainProperties из правила класса.
         */
        private fun generateMainPropertiesFromClassRule(classRule: ClassRule): List<Property> {
            return classRule.mainProperties.map { rule ->
                Property(
                    key = rule.key,
                    description = rule.description,
                    value = "",
                    unit = rule.unit,
                )
            }
        }

        /**
         * Генерирует extraProperties из правила класса и common-правил.
         */
        private fun generateExtraPropertiesFromClassRule(
            classRule: ClassRule,
            resolvedCommon: ResolvedCommon,
        ): List<Property> {
            val properties = mutableListOf<Property>()

            // Добавляем extraProperties из правила класса
            classRule.extraProperties.forEach { rule ->
                properties.add(
                    Property(
                        key = rule.key,
                        description = rule.description,
                        value = "",
                        unit = rule.unit,
                    ),
                )
            }

            // Добавляем applicable common-свойства
            resolvedCommon.properties.forEach { (key, propRule) ->
                if (propRule.applicability == Applicability.APPLICABLE) {
                    properties.add(
                        Property(
                            key = key,
                            description = propRule.description,
                            value = "",
                            unit = propRule.unit,
                        ),
                    )
                }
            }

            return properties
        }
    }
}
