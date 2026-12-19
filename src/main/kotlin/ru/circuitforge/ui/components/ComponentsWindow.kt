package ru.circuitforge.ui.components

import javafx.collections.FXCollections
import javafx.collections.ObservableList
import javafx.collections.transformation.SortedList
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.layout.BorderPane
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.Callback
import org.slf4j.LoggerFactory
import ru.circuitforge.i18n.I18n
import ru.circuitforge.project.*
import ru.circuitforge.rules.ComponentValidator
import ru.circuitforge.rules.RuleRepository
import ru.circuitforge.rules.ValidationResult
import ru.circuitforge.rules.Severity
import ru.circuitforge.ui.common.ProjectAware
import ru.circuitforge.ui.common.UiUtils
import ru.circuitforge.ui.common.setupEditableCell
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors

private const val CFCOMP_EXT = ".cfcomp"

class ComponentsWindow : ProjectAware {
    private val logger = LoggerFactory.getLogger(ComponentsWindow::class.java)
    private val stage = Stage()
    private val executor =
        Executors.newFixedThreadPool(2) { r ->
            Thread(r, "components-io").apply { isDaemon = true }
        }
    private var projectPaths: ProjectPaths? = null
    private var rulesBundle: ru.circuitforge.rules.RulesBundle? = null

    private val componentList = FXCollections.observableArrayList<ComponentSummary>()
    private val portList = FXCollections.observableArrayList<Port>()
    private val mainPropertyList = FXCollections.observableArrayList<Property>()
    private val extraPropertyList = FXCollections.observableArrayList<Property>()

    private val componentTable = TableView<ComponentSummary>()
    private val portTable = TableView<Port>()
    private val mainPropertyTable = TableView<Property>()
    private val extraPropertyTable = TableView<Property>()

    // Map section ("main"/"extra") -> Map of propertyKey -> Severity
    private val validationMarkers = mutableMapOf<String, MutableMap<String, Severity>>()

    // Validation status label in filePanel
    private val validationStatusLabel =
        Label().apply {
            isVisible = false
            style = "-fx-font-size: 15px; -fx-font-weight: bold; -fx-padding: 10 0 0 0;"
        }

    // Поля формы компонента
    private val componentClassLabel = Label()
    private val componentNameField = TextField()
    private val componentDescField = TextField()
    private val refPrefixField = TextField()
    private val refDesField = TextField()
    private val kindComboBox =
        ComboBox<String>().apply {
            items.setAll("base", "instance")
            value = "base"
        }

    // Поля файла компонента
    private val fileNameLabel = Label()
    private val fileNameField = TextField()
    private val renameButton = Button(I18n.tr("components.btn.rename.file") ?: "Переименовать")

    // Кнопки компонентов
    private val componentNewFromRuleButton = Button(I18n.tr("components.btn.new.from.rule"))
    private val componentSaveButton = Button(I18n.tr("components.btn.save"))
    private val componentDeleteButton = Button(I18n.tr("components.btn.delete"))
    private val componentRevertButton = Button(I18n.tr("components.btn.revert"))
    private val componentDuplicateButton = Button(I18n.tr("components.btn.duplicate"))

    // Кнопки порта
    private val portAddButton = Button(I18n.tr("components.btn.add.port"))
    private val portDeleteButton = Button(I18n.tr("components.btn.delete.port"))

    // Кнопки основных свойств
    private val mainPropAddButton = Button(I18n.tr("components.btn.add.property"))
    private val mainPropDeleteButton = Button(I18n.tr("components.btn.delete.property"))

    // Кнопки дополнительных свойств
    private val extraPropAddButton = Button(I18n.tr("components.btn.add.property"))
    private val extraPropDeleteButton = Button(I18n.tr("components.btn.delete.property"))

    private var editingComponentSlug: String? = null
    private var isDirty = false

    // Сохраняем ссылку на TabPane, чтобы не создавать дважды
    private lateinit var tabPane: TabPane

    init {
        stage.title = I18n.tr("components.window.title")
        setupComponentTable()
        setupPortTable()
        setupPropertyTable(mainPropertyTable, mainPropertyList, "main")
        setupPropertyTable(extraPropertyTable, extraPropertyList, "extra")
        setupEventHandlers()
        stage.scene = Scene(createRoot(), 1100.0, 750.0)
    }

    /**
     * Извлекает числовой суффикс из имени для естественной сортировки.
     * "Capacitor-1uf" -> (1, "capacitor-uf")
     * "Capacitor" -> (0, "capacitor")
     */
    private fun extractNumber(name: String): Pair<Int, String> {
        val lower = name.lowercase()
        // Ищем число в конце или после дефиса
        val regex = Regex("^([a-z0-9\\-_]*)(\\d+)(.*)$")
        val match = regex.find(lower)
        return if (match != null) {
            val num = match.groupValues[2].toInt()
            val rest = match.groupValues[1] + match.groupValues[3]
            Pair(num, rest)
        } else {
            Pair(0, lower)
        }
    }

    private fun createRoot(): BorderPane {
        val root = BorderPane()
        val leftPanel =
            VBox(10.0, Label(I18n.tr("components.label.components")), componentTable).apply {
                VBox.setVgrow(componentTable, Priority.ALWAYS)
                padding = Insets(10.0)
                minWidth = 350.0
                style = "-fx-background-color: white; -fx-border-color: #ddd; -fx-border-width: 0 1 0 0;"
            }
        tabPane = createTabPane()
        val rightPanel =
            VBox(10.0, createComponentFormPanel(), tabPane).apply {
                padding = Insets(10.0)
                VBox.setVgrow(tabPane, Priority.ALWAYS)
            }
        root.center =
            HBox(0.0, leftPanel, rightPanel).apply {
                HBox.setHgrow(rightPanel, Priority.ALWAYS)
            }
        return root
    }

    private fun createTabPane(): TabPane {
        val portsTab =
            Tab(I18n.tr("components.tab.ports")).apply {
                content =
                    VBox(
                        10.0,
                        Label(I18n.tr("components.label.port.properties")),
                        portTable.apply {
                            prefHeight = 200.0
                            minHeight = 100.0
                        },
                        createPortFormPanel(),
                    ).apply {
                        VBox.setVgrow(portTable, Priority.ALWAYS)
                        padding = Insets(5.0)
                    }
            }

        val mainPropsTab =
            Tab(I18n.tr("components.tab.main.properties")).apply {
                content =
                    createPropertyTabContent(
                        mainPropertyTable.apply {
                            prefHeight = 200.0
                            minHeight = 100.0
                        },
                        mainPropertyList,
                        mainPropAddButton, mainPropDeleteButton,
                    )
            }

        val extraPropsTab =
            Tab(I18n.tr("components.tab.extra.properties")).apply {
                content =
                    createPropertyTabContent(
                        extraPropertyTable.apply {
                            prefHeight = 200.0
                            minHeight = 100.0
                        },
                        extraPropertyList,
                        extraPropAddButton, extraPropDeleteButton,
                    )
            }

        val tp = TabPane(portsTab, mainPropsTab, extraPropsTab)
        tp.tabClosingPolicyProperty().set(TabPane.TabClosingPolicy.UNAVAILABLE)
        return tp
    }

    private fun createPropertyTabContent(
        table: TableView<Property>,
        list: ObservableList<Property>,
        addButton: Button,
        deleteButton: Button,
    ): VBox {
        val buttonBar = HBox(10.0, addButton, deleteButton).apply { alignment = Pos.CENTER_LEFT }
        return VBox(
            10.0, Label(I18n.tr("components.label.properties")),
            table,
            buttonBar,
        ).apply {
            VBox.setVgrow(table, Priority.ALWAYS)
            padding = Insets(5.0)
        }
    }

    private fun createComponentFormPanel(): HBox {
        val grid = GridPane()
        grid.hgap = 10.0
        grid.vgap = 8.0
        grid.padding = Insets(10.0)
        val classLabel = Label(I18n.tr("components.label.class"))
        val kindLabel = Label(I18n.tr("components.label.kind") ?: "Стадия")
        val nameLabel = Label(I18n.tr("components.label.name"))
        val descLabel = Label(I18n.tr("components.label.description"))
        val refPrefixLabel = Label(I18n.tr("components.label.ref.prefix"))
        val refDesLabel = Label(I18n.tr("components.label.ref.des"))
        GridPane.setConstraints(classLabel, 0, 0)
        GridPane.setConstraints(componentClassLabel, 1, 0)
        GridPane.setConstraints(kindLabel, 0, 1)
        GridPane.setConstraints(kindComboBox, 1, 1)
        GridPane.setConstraints(nameLabel, 0, 2)
        GridPane.setConstraints(componentNameField, 1, 2)
        GridPane.setConstraints(descLabel, 0, 3)
        GridPane.setConstraints(componentDescField, 1, 3)
        GridPane.setConstraints(refPrefixLabel, 0, 4)
        GridPane.setConstraints(refPrefixField, 1, 4)
        GridPane.setConstraints(refDesLabel, 0, 5)
        GridPane.setConstraints(refDesField, 1, 5)
        grid.children.setAll(classLabel, componentClassLabel, kindLabel, kindComboBox, nameLabel, componentNameField, descLabel, componentDescField, refPrefixLabel, refPrefixField, refDesLabel, refDesField)
        val buttonBar =
            HBox(10.0, componentNewFromRuleButton, componentSaveButton, componentDuplicateButton, componentDeleteButton, componentRevertButton).apply {
                alignment = Pos.CENTER_LEFT
            }
        val formPanel =
            VBox(10.0, Label(I18n.tr("components.label.properties")), grid, buttonBar).apply {
                padding = Insets(10.0)
                minWidth = 300.0
            }

        // Правая панель с информацией о файле
        val filePanel =
            VBox(
                10.0,
                Label(I18n.tr("components.label.file") ?: "Файл компонента:"),
                fileNameLabel,
                fileNameField,
                renameButton,
                validationStatusLabel,
            ).apply {
                padding = Insets(10.0)
                minWidth = 250.0
            }

        return HBox(20.0, formPanel, filePanel).apply {
            padding = Insets(10.0)
            alignment = Pos.TOP_LEFT
        }
    }

    private fun createPortFormPanel(): VBox {
        val buttonBar = HBox(10.0, portAddButton, portDeleteButton).apply { alignment = Pos.CENTER_LEFT }
        return VBox(10.0, Label(I18n.tr("components.label.port.properties")), buttonBar).apply { padding = Insets(5.0) }
    }

    private fun setupComponentTable() {
        val nameCol =
            TableColumn<ComponentSummary, String>(I18n.tr("components.col.name")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.name) }
                prefWidth = 120.0
            }
        val descCol =
            TableColumn<ComponentSummary, String>(I18n.tr("components.col.description")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.description) }
                prefWidth = 100.0
            }
        val refPrefixCol =
            TableColumn<ComponentSummary, String>(I18n.tr("components.col.ref.prefix")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.refPrefix) }
                prefWidth = 70.0
            }
        val portsCol =
            TableColumn<ComponentSummary, String>(I18n.tr("components.col.ports")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.portsCount.toString()) }
                prefWidth = 50.0
            }
        val mainPropsCol =
            TableColumn<ComponentSummary, String>(I18n.tr("components.col.main.properties")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.mainPropertiesCount.toString()) }
                prefWidth = 70.0
            }
        val extraPropsCol =
            TableColumn<ComponentSummary, String>(I18n.tr("components.col.extra.properties")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.extraPropertiesCount.toString()) }
                prefWidth = 70.0
            }
        componentTable.columns.setAll(nameCol, descCol, refPrefixCol, portsCol, mainPropsCol, extraPropsCol)
        val sortedList =
            SortedList(componentList, { a, b ->
                val nameA = a.name.lowercase()
                val nameB = b.name.lowercase()
                // Извлекаем числовые суффиксы для естественной сортировки
                val (numA, restA) = extractNumber(nameA)
                val (numB, restB) = extractNumber(nameB)
                val restCompare = restA.compareTo(restB, ignoreCase = true)
                if (restCompare != 0) restCompare else numA.compareTo(numB)
            })
        sortedList.comparatorProperty().bind(componentTable.comparatorProperty())
        componentTable.items = sortedList
        componentTable.selectionModel.selectedItemProperty().addListener { _, _, new -> if (new != null) loadComponentIntoForm(new) }
    }

    private fun setupPortTable() {
        portTable.isEditable = true
        val numberCol =
            TableColumn<Port, String>(I18n.tr("components.col.number")).apply {
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.number.toString()) }
                prefWidth = 50.0
                isEditable = false
            }
        val pinCol =
            TableColumn<Port, String>(I18n.tr("components.col.pin")).apply {
                isEditable = true
                prefWidth = 100.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.pinNumber) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val port = event.rowValue
                    val newPin = event.newValue?.trim() ?: ""
                    if (newPin.isBlank()) {
                        UiUtils.errorAlert(I18n.tr("common.alert.error"), "Номер пина не может быть пустым")
                        portTable.refresh()
                        return@setOnEditCommit
                    }
                    val idx = portList.indexOf(port)
                    if (idx >= 0) {
                        portList[idx] = port.copy(pinNumber = newPin)
                        markDirty()
                    }
                }
            }
        val nameCol =
            TableColumn<Port, String>(I18n.tr("components.col.port.name")).apply {
                isEditable = true
                prefWidth = 150.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.name) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val port = event.rowValue
                    val newName = event.newValue?.trim() ?: ""
                    val idx = portList.indexOf(port)
                    if (idx >= 0) {
                        portList[idx] = port.copy(name = newName)
                        markDirty()
                    }
                }
            }
        val descCol =
            TableColumn<Port, String>(I18n.tr("components.col.port.description")).apply {
                isEditable = true
                prefWidth = 200.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.description) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val port = event.rowValue
                    val newDesc = event.newValue?.trim() ?: ""
                    val idx = portList.indexOf(port)
                    if (idx >= 0) {
                        portList[idx] = port.copy(description = newDesc)
                        markDirty()
                    }
                }
            }
        portTable.columns.setAll(numberCol, pinCol, nameCol, descCol)
        portTable.items = portList
    }

    private fun setupPropertyTable(
        table: TableView<Property>,
        list: ObservableList<Property>,
        section: String,
    ) {
        table.isEditable = true
        // Warning indicator column (first column, narrow, non-editable)
        val warningCol =
            TableColumn<Property, String>("⚠").apply {
                isResizable = false
                prefWidth = 25.0
                minWidth = 25.0
                maxWidth = 25.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty("") }
                @Suppress("UNCHECKED_CAST")
                cellFactory =
                    javafx.util.Callback<TableColumn<Property, String>, TableCell<Property, String>> {
                            _: TableColumn<Property, String> ->
                        object : TableCell<Property, String>() {
                            override fun updateItem(
                                item: String?,
                                empty: Boolean,
                            ) {
                                super.updateItem(item, empty)
                                text = null
                                style = ""
                                if (empty || item == null) return
                                val rowIndex = indexProperty().value
                                val prop = table.items[rowIndex]
                                if (prop != null) {
                                    val severity =
                                        when (section) {
                                            "main" -> validationMarkers["main"]?.get(prop.key)
                                            "extra" -> validationMarkers["extra"]?.get(prop.key)
                                            else -> null
                                        }
                                    severity?.let { sev ->
                                        if (sev == Severity.ERROR) {
                                            // ERROR: red background with ✖
                                            text = "✖"
                                            style = "-fx-background-color: #f8d7da; -fx-text-fill: #842029;"
                                        } else {
                                            // WARNING: yellow background with ⚠
                                            text = "⚠"
                                            style = "-fx-background-color: #fff3cd; -fx-text-fill: #856404;"
                                        }
                                    }
                                }
                            }
                        }
                    }
            }
        val keyCol =
            TableColumn<Property, String>(I18n.tr("components.label.property.key")).apply {
                isEditable = true
                prefWidth = 150.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.key) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val prop = event.rowValue
                    val newKey = event.newValue?.trim() ?: ""
                    if (newKey.isBlank()) {
                        UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.property.key.blank"))
                        table.refresh()
                        return@setOnEditCommit
                    }
                    val idx = list.indexOf(prop)
                    if (idx >= 0) {
                        val dupIdx = list.indexOfFirst { p -> p.key == newKey && p !== prop }
                        if (dupIdx >= 0) {
                            UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.property.key.duplicate", newKey))
                            table.refresh()
                            return@setOnEditCommit
                        }
                        list[idx] = prop.copy(key = newKey)
                        markDirty()
                    }
                }
            }
        val descCol =
            TableColumn<Property, String>(I18n.tr("components.label.property.description")).apply {
                isEditable = true
                prefWidth = 200.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.description) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val prop = event.rowValue
                    val newDesc = event.newValue?.trim() ?: ""
                    val idx = list.indexOf(prop)
                    if (idx >= 0) {
                        list[idx] = prop.copy(description = newDesc)
                        markDirty()
                    }
                }
            }
        val valueCol =
            TableColumn<Property, String>(I18n.tr("components.label.property.value")).apply {
                isEditable = true
                prefWidth = 200.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.value) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val prop = event.rowValue
                    val newValue = event.newValue?.trim() ?: ""
                    val idx = list.indexOf(prop)
                    if (idx >= 0) {
                        list[idx] = prop.copy(value = newValue)
                        markDirty()
                    }
                }
            }
        val unitCol =
            TableColumn<Property, String>(I18n.tr("components.label.property.unit")).apply {
                isEditable = true
                prefWidth = 100.0
                setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.unit) }
                setupEditableCell()
                setOnEditCommit { event ->
                    val prop = event.rowValue
                    val newUnit = event.newValue?.trim() ?: ""
                    val idx = list.indexOf(prop)
                    if (idx >= 0) {
                        list[idx] = prop.copy(unit = newUnit)
                        markDirty()
                    }
                }
            }
        table.columns.setAll(warningCol, keyCol, descCol, valueCol, unitCol)
        table.items = list
    }

    private fun setupEventHandlers() {
        componentNewFromRuleButton.setOnAction { newComponentFromRule() }
        componentSaveButton.setOnAction { saveComponent() }
        componentDuplicateButton.setOnAction { duplicateComponent() }
        componentDeleteButton.setOnAction { deleteComponent() }
        componentRevertButton.setOnAction { revertComponent() }
        renameButton.setOnAction { renameComponentFile() }
        portAddButton.setOnAction { addPortRow() }
        portDeleteButton.setOnAction { deletePort() }
        mainPropAddButton.setOnAction { addMainPropertyRow() }
        mainPropDeleteButton.setOnAction { deleteMainProperty() }
        extraPropAddButton.setOnAction { addExtraPropertyRow() }
        extraPropDeleteButton.setOnAction { deleteExtraProperty() }
        listOf(
            componentNameField.textProperty(), componentDescField.textProperty(),
            refPrefixField.textProperty(), refDesField.textProperty(),
            kindComboBox.valueProperty(),
        ).forEach { it.addListener { _, _, _ -> markDirty() } }
    }

    private fun validateRefPrefix(prefix: String): Boolean {
        if (prefix.isBlank()) {
            UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.ref.prefix.blank"))
            return false
        }
        if (!Regex("^[A-Z0-9_]+$").matches(prefix)) {
            UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.ref.prefix.pattern"))
            return false
        }
        return true
    }

    private fun saveComponent() {
        val name = componentNameField.text.trim()
        val description = componentDescField.text.trim()
        val refPrefix = refPrefixField.text.trim().uppercase()
        val refDes = refDesField.text.trim()
        val model3d: String? = null
        if (name.isBlank()) {
            UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.name.blank"))
            return
        }
        if (!validateRefPrefix(refPrefix)) return
        val originalSlug = editingComponentSlug
        val task =
            object : javafx.concurrent.Task<Pair<String, Boolean>>() {
                override fun call(): Pair<String, Boolean> {
                    // Валидация перед сохранением
                    val tempComponent =
                        Component(
                            componentClass = componentClassLabel.text.takeIf { it.isNotBlank() && it != "—" } ?: "",
                            name = name,
                            description = description,
                            refPrefix = refPrefix,
                            refDes = refDes,
                            kind = kindComboBox.value ?: "base",
                            ports = portList.toList(),
                            mainProperties = mainPropertyList.toList(),
                            extraProperties = extraPropertyList.toList(),
                        )

                    rulesBundle?.let { bundle ->
                        val result = ComponentValidator.validate(tempComponent, bundle)
                        if (!result.isValid) {
                            // Возвращаем ошибку в FX thread
                            javafx.application.Platform.runLater {
                                showValidationErrors(result)
                            }
                            return Pair("", false)
                        }
                    }

                    var isUsedInBom = false
                    var newSlug = originalSlug
                    val componentClassValue = componentClassLabel.text.takeIf { it.isNotBlank() && it != "\u2014" } ?: ""
                    projectPaths?.let { paths ->
                        val dir = paths.projectDir
                        val bomDoc = BomRepository.load(paths)
                        isUsedInBom = bomDoc.items.any { it.componentSlug == originalSlug }
                        val kindValue = kindComboBox.value ?: "base"
                        if (originalSlug != null) {
                            newSlug = ComponentRepository.saveComponent(dir, originalSlug, name, description, refPrefix, refDes, componentClassValue, kindValue, portList.toList(), mainPropertyList.toList(), extraPropertyList.toList())
                        } else {
                            newSlug = ComponentRepository.createComponent(dir, name, description, refPrefix, refDes, componentClassValue, kindValue, portList.toList(), mainPropertyList.toList(), extraPropertyList.toList())
                        }
                    }
                    return Pair(newSlug ?: "", isUsedInBom)
                }

                override fun succeeded() {
                    val (slug, usedInBom) = value
                    editingComponentSlug = slug
                    projectPaths?.let { paths -> componentList.setAll(ComponentRepository.listComponents(paths.projectDir)) }
                    clearComponentForm()
                    portList.clear()
                    mainPropertyList.clear()
                    extraPropertyList.clear()
                    clearWarningMarkers()
                    if (usedInBom) {
                        val alert = Alert(Alert.AlertType.WARNING)
                        alert.title = "Внимание"
                        alert.headerText = "Компонент используется в BOM"
                        alert.contentText = "Изменения сохранены.\nПожалуйста, проверьте перечень элементов (ПЭ3) и обновите связи, если префикс или имя компонента изменились."
                        alert.showAndWait()
                    }
                    logger.info("Component saved successfully")
                }

                override fun failed() {
                    UiUtils.errorAlert(I18n.tr("components.alert.save.failed"), exception?.message ?: I18n.tr("common.alert.unknown.error"))
                    logger.error("Failed to save component", exception)
                }
            }
        executor.submit(task)
    }

    private fun duplicateComponent() {
        val slug = editingComponentSlug ?: return
        val task =
            object : javafx.concurrent.Task<String>() {
                override fun call(): String {
                    val paths = projectPaths ?: return ""
                    return ComponentRepository.duplicateComponent(paths.projectDir, slug)
                }
            }
        task.setOnSucceeded {
            val newSlug = task.value
            if (newSlug.isNotBlank()) {
                projectPaths?.let { paths -> componentList.setAll(ComponentRepository.listComponents(paths.projectDir)) }
                val copy = componentList.find { it.slug == newSlug }
                if (copy != null) componentTable.selectionModel.select(copy)
                logger.info("Component duplicated: $slug -> $newSlug")
            }
        }
        task.setOnFailed {
            UiUtils.errorAlert(I18n.tr("components.alert.duplicate.failed"), task.exception?.message ?: I18n.tr("common.alert.unknown.error"))
            logger.error("Failed to duplicate component", task.exception)
        }
        executor.submit(task)
    }

    private fun deleteComponent() {
        val selected = componentTable.selectionModel.selectedItem ?: return
        if (!UiUtils.confirmAlert(I18n.tr("common.alert.confirm"), I18n.tr("components.alert.delete.confirm"), I18n.tr("components.alert.delete.confirm.text", selected.name))) return
        val task =
            object : javafx.concurrent.Task<Unit>() {
                override fun call() {
                    projectPaths?.let { paths -> ComponentRepository.deleteComponent(paths.projectDir, selected.slug) }
                }
            }
        task.setOnSucceeded {
            componentList.remove(selected)
            portList.clear()
            mainPropertyList.clear()
            extraPropertyList.clear()
            clearComponentForm()
            clearWarningMarkers()
            logger.info("Component deleted: ${selected.name}")
        }
        task.setOnFailed {
            UiUtils.errorAlert(I18n.tr("components.alert.delete.failed"), task.exception?.message ?: I18n.tr("common.alert.unknown.error"))
            logger.error("Failed to delete component", task.exception)
        }
        executor.submit(task)
    }

    private fun revertComponent() {
        val selected = componentTable.selectionModel.selectedItem ?: return
        loadComponentIntoForm(selected)
        logger.info("Component reverted: ${selected.name}")
    }

    private fun renameComponentFile() {
        val oldSlug = editingComponentSlug ?: return
        val newName = fileNameField.text.trim()
        if (newName.isBlank()) {
            UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.file.name.blank"))
            return
        }
        val newSlug = newName.removeSuffix(CFCOMP_EXT)
        if (newSlug.isBlank()) {
            UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.file.name.invalid"))
            return
        }
        val task =
            object : javafx.concurrent.Task<Boolean>() {
                override fun call(): Boolean {
                    return projectPaths?.let { paths ->
                        ComponentRepository.renameComponent(paths.projectDir, oldSlug, newSlug)
                    } ?: false
                }

                override fun succeeded() {
                    if (value == true) {
                        editingComponentSlug = newSlug
                        fileNameLabel.text = "$newSlug$CFCOMP_EXT"
                        fileNameField.text = newSlug
                        projectPaths?.let { paths -> componentList.setAll(ComponentRepository.listComponents(paths.projectDir)) }
                        logger.info("Component file renamed: $oldSlug -> $newSlug")
                    } else {
                        UiUtils.errorAlert(I18n.tr("common.alert.error"), I18n.tr("components.alert.rename.failed"))
                    }
                }

                override fun failed() {
                    UiUtils.errorAlert(I18n.tr("common.alert.error"), exception?.message ?: I18n.tr("common.alert.unknown.error"))
                    logger.error("Failed to rename component file", exception)
                }
            }
        executor.submit(task)
    }

    private fun clearComponentForm() {
        componentClassLabel.text = ""
        componentNameField.clear()
        componentDescField.clear()
        refPrefixField.clear()
        refDesField.clear()
        fileNameLabel.text = ""
        fileNameField.clear()
        editingComponentSlug = null
        isDirty = false
    }

    /**
     * Открывает диалог создания компонента на основе правил проекта.
     */
    private fun newComponentFromRule() {
        val rules =
            rulesBundle ?: run {
                UiUtils.errorAlert(
                    I18n.tr("common.alert.error"),
                    I18n.tr("new.from.rule.no.rules"),
                )
                return
            }

        val result = NewComponentFromRuleDialog.showAndSelect(stage, rules)
        result?.let { populateFormFromRule(it) }
    }

    /**
     * Заполняет форму данными из правил компонента.
     */
    private fun populateFormFromRule(result: NewComponentFromRuleDialog.SelectionResult) {
        componentClassLabel.text = result.componentClass
        componentNameField.text = result.componentClass
        componentDescField.text = ""
        refPrefixField.text = result.refPrefix
        refDesField.clear()
        fileNameField.clear()
        fileNameLabel.text = ""
        editingComponentSlug = null

        portList.setAll(result.ports)
        mainPropertyList.setAll(result.mainProperties)
        extraPropertyList.setAll(result.extraProperties)

        isDirty = true
        clearWarningMarkers()
    }

    private fun loadComponentIntoForm(summary: ComponentSummary) {
        editingComponentSlug = summary.slug
        componentClassLabel.text = summary.componentClass.ifBlank { "—" }
        componentNameField.text = summary.name
        componentDescField.text = summary.description
        refPrefixField.text = summary.refPrefix
        refDesField.text = summary.refDes
        fileNameLabel.text = "${summary.slug}$CFCOMP_EXT"
        fileNameField.text = summary.slug
        projectPaths?.let { paths ->
            val compPath = paths.componentsDir.resolve("${summary.slug}$CFCOMP_EXT")
            logger.info("Loading component: ${summary.slug} from $compPath")
            if (Files.exists(compPath)) {
                try {
                    // Clear old warning markers before loading new component
                    clearWarningMarkers()

                    val component = ComponentRepository.load(compPath)
                    portList.setAll(component.ports)
                    mainPropertyList.setAll(component.mainProperties)
                    extraPropertyList.setAll(component.extraProperties)
                    if (component.kind.isNotBlank()) {
                        kindComboBox.value = component.kind
                    }
                    isDirty = false
                    logger.info("Component loaded, ports: ${component.ports.size}, mainProps: ${component.mainProperties.size}, extraProps: ${component.extraProperties.size}")

                    // Валидация загруженного компонента
                    rulesBundle?.let { bundle ->
                        val result = ComponentValidator.validate(component, bundle)
                        if (result.issues.isNotEmpty()) {
                            showValidationWarnings(result)
                        }
                    }
                } catch (e: Exception) {
                    logger.error("Failed to load component from $compPath", e)
                    portList.clear()
                    mainPropertyList.clear()
                    extraPropertyList.clear()
                }
            } else {
                logger.warn("Component file not found: $compPath")
                portList.clear()
                mainPropertyList.clear()
                extraPropertyList.clear()
            }
        }
    }

    private fun addPortRow() {
        val nextNumber = portList.maxOfOrNull { it.number } ?: 0
        portList.add(Port(number = nextNumber + 1, pinNumber = "${nextNumber + 1}", name = "", description = ""))
        markDirty()
    }

    private fun deletePort() {
        val selected = portTable.selectionModel.selectedItem ?: return
        portList.remove(selected)
        markDirty()
    }

    private fun addMainPropertyRow() {
        val index = mainPropertyList.size + 1
        mainPropertyList.add(Property(key = "key$index", description = "", value = "", unit = ""))
        markDirty()
    }

    private fun deleteMainProperty() {
        val selected = mainPropertyTable.selectionModel.selectedItem ?: return
        mainPropertyList.remove(selected)
        markDirty()
    }

    private fun addExtraPropertyRow() {
        val index = extraPropertyList.size + 1
        extraPropertyList.add(Property(key = "key$index", description = "", value = "", unit = ""))
        markDirty()
    }

    private fun deleteExtraProperty() {
        val selected = extraPropertyTable.selectionModel.selectedItem ?: return
        extraPropertyList.remove(selected)
        markDirty()
    }

    private fun markDirty() {
        isDirty = true
    }

    /**
     * Очищает все визуальные маркеры предупреждений.
     * Вызывается при загрузке нового компонента или очистке формы.
     */
    private fun clearWarningMarkers() {
        validationMarkers.clear()
        mainPropertyTable.refresh()
        extraPropertyTable.refresh()
        updateValidationStatus()
    }

    /**
     * Показывает визуальные маркеры предупреждений в таблицах свойств.
     * НЕ блокирует работу — только подсвечивает строки с ⚠ (warning) или 🔴 (error).
     * ERROR-уровень также показывает popup и блокирует сохранение.
     */
    private fun showValidationWarnings(result: ValidationResult) {
        val warningIssues = result.issues.filter { it.severity == Severity.WARNING }
        val errorIssues = result.issues.filter { it.severity == Severity.ERROR }

        // Process warnings
        warningIssues.forEach { issue ->
            val section = issue.section
            val key = issue.propertyKey
            if (section in validationMarkers) {
                validationMarkers[section]!![key] = Severity.WARNING
            } else {
                validationMarkers[section] = mutableMapOf(key to Severity.WARNING)
            }
        }

        // Process errors
        errorIssues.forEach { issue ->
            val section = issue.section
            val key = issue.propertyKey
            if (section in validationMarkers) {
                validationMarkers[section]!![key] = Severity.ERROR
            } else {
                validationMarkers[section] = mutableMapOf(key to Severity.ERROR)
            }
        }

        // Refresh tables to show markers
        mainPropertyTable.refresh()
        extraPropertyTable.refresh()

        // Update status bar in filePanel
        updateValidationStatus()
    }

    private fun showValidationErrors(result: ValidationResult) {
        val errorIssues = result.issues.filter { it.severity == Severity.ERROR }
        val msg = errorIssues.joinToString("\n") { "- ${it.message}" }
        UiUtils.errorAlert(I18n.tr("common.alert.error"), "Компонент не проходит валидацию:\n$msg")
    }

    /**
     * Обновляет визуальный индикатор статуса валидации в filePanel.
     * Показывает количество предупреждений и ошибок.
     */
    private fun updateValidationStatus() {
        val warningCount =
            validationMarkers.values
                .flatMap { it.values }
                .count { it == Severity.WARNING }
        val errorCount =
            validationMarkers.values
                .flatMap { it.values }
                .count { it == Severity.ERROR }

        if (warningCount == 0 && errorCount == 0) {
            validationStatusLabel.isVisible = false
            validationStatusLabel.text = ""
        } else {
            validationStatusLabel.isVisible = true
            val parts = mutableListOf<String>()
            if (errorCount > 0) {
                parts.add("✖ $errorCount")
            }
            if (warningCount > 0) {
                parts.add("\u26A0 $warningCount")
            }
            val countText = parts.joinToString("  ")
            validationStatusLabel.text = "\u26A1 Валидация: $countText"
            validationStatusLabel.style = "-fx-font-size: 15px; -fx-font-weight: bold; -fx-padding: 10 0 0 0;"

            if (errorCount > 0) {
                validationStatusLabel.style += " -fx-text-fill: #842029;"
            } else {
                validationStatusLabel.style += " -fx-text-fill: #856404;"
            }
        }
    }

    override fun showWindow() = stage.show()

    override fun openProject(projectPath: Path) {
        try {
            val project = ProjectRepository.load(projectPath.resolve("project.cfproj"))
            val paths = ProjectPaths(projectPath, project.machineName)
            this.projectPaths = paths

            // Загружаем правила для проекта
            rulesBundle = RuleRepository.loadRulesForProject(projectPath)

            val componentsDir = paths.componentsDir
            if (Files.exists(componentsDir)) {
                componentList.setAll(ComponentRepository.listComponents(projectPath))
                logger.info("Components loaded: ${componentList.size}")
            }
        } catch (e: Exception) {
            logger.error("Failed to open project at $projectPath", e)
            UiUtils.errorAlert(I18n.tr("common.alert.error"), "Не удалось открыть проект: ${e.message}")
        }
    }

    override fun getStage(): Stage = stage
}
