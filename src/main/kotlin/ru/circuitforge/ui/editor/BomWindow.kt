package ru.circuitforge.ui.editor

import javafx.collections.FXCollections
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.layout.*
import javafx.stage.Stage
import org.slf4j.LoggerFactory
import ru.circuitforge.i18n.I18n
import ru.circuitforge.project.*
import ru.circuitforge.ui.common.ProjectAware
import ru.circuitforge.ui.common.UiUtils
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Полноценное окно редактора ПЭ3 (BOM).
 */
class BomWindow : ProjectAware {
    private val logger = LoggerFactory.getLogger(BomWindow::class.java)
    private val stage = Stage()
    private val executor =
        Executors.newFixedThreadPool(2) { r ->
            Thread(r, "bom-io").apply { isDaemon = true }
        }

    private var projectPaths: ProjectPaths? = null

    private val bomRows = FXCollections.observableArrayList<BomRow>()

    private val tableView = TableView<BomRow>()
    private val addButton = Button(I18n.tr("bom.btn.add") ?: "Добавить элемент")
    private val duplicateButton = Button(I18n.tr("bom.btn.duplicate") ?: "Дублировать")
    private val deleteButton = Button(I18n.tr("bom.btn.delete") ?: "Удалить")
    private val saveButton = Button(I18n.tr("bom.btn.save") ?: "Сохранить")
    private val revertButton = Button(I18n.tr("bom.btn.revert") ?: "Отменить")
    private val syncButton = Button(I18n.tr("bom.btn.sync") ?: "Синхронизировать")
    private val closeButton = Button(I18n.tr("bom.btn.close") ?: "Закрыть")
    private val statusLabel = Label("")

    init {
        stage.title = I18n.tr("bom.window.title") ?: "BOM Editor (ПЭ3)"
        setupTableView()
        setupToolbar()
        stage.scene = Scene(createRoot(), 1000.0, 650.0)
    }

    private fun createRoot(): BorderPane {
        val root = BorderPane()
        root.top = createToolbar()
        root.center = tableView
        root.bottom =
            HBox(10.0, saveButton, revertButton, statusLabel).apply {
                alignment = Pos.CENTER_LEFT
                padding = Insets(8.0)
                style = "-fx-background-color: #fafafa; -fx-border-color: #ddd; -fx-border-width: 1 0 0 0;"
            }
        return root
    }

    private fun createToolbar(): HBox {
        return HBox(10.0, addButton, duplicateButton, deleteButton, syncButton, closeButton).apply {
            alignment = Pos.CENTER_LEFT
            padding = Insets(8.0)
            style = "-fx-background-color: #f5f5f5; -fx-border-color: #ddd; -fx-border-width: 0 0 1 0;"
        }
    }

    private fun setupToolbar() {
        addButton.setOnAction { showAddItemDialog() }
        duplicateButton.setOnAction { duplicateRow() }
        deleteButton.setOnAction { deleteRow() }
        syncButton.setOnAction { syncBom() }
        saveButton.setOnAction { saveBom() }
        revertButton.setOnAction { revertChanges() }
        closeButton.setOnAction { stage.close() }
    }

    private fun setupTableView() {
        tableView.isEditable = true

        // Колонка # (readonly)
        val numberCol = TableColumn<BomRow, String>("#")
        numberCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.number.toString()) }
        numberCol.isEditable = false
        numberCol.prefWidth = 50.0

        // Колонка RefDes (редактируемая — сохраняется в компонент)
        val refDesCol = TableColumn<BomRow, String>("Поз. обозначение")
        refDesCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.refDes) }
        refDesCol.prefWidth = 150.0
        refDesCol.cellFactory =
            javafx.util.Callback { _ ->
                object : TableCell<BomRow, String>() {
                    private val textField = TextField()

                    init {
                        textField.setOnAction {
                            commitEdit(textField.text)
                        }
                        textField.focusedProperty().addListener { _, _, isFocused ->
                            if (!isFocused) commitEdit(textField.text)
                        }
                    }

                    override fun startEdit() {
                        super.startEdit()
                        textField.text = item ?: ""
                        graphic = textField
                        text = null
                        textField.requestFocus()
                        textField.selectAll()
                    }

                    override fun cancelEdit() {
                        super.cancelEdit()
                        text = item
                        graphic = null
                    }

                    override fun updateItem(
                        item: String?,
                        empty: Boolean,
                    ) {
                        super.updateItem(item, empty)
                        if (empty || item == null) {
                            text = null
                            graphic = null
                        } else if (isEditing) {
                            textField.text = item
                            graphic = textField
                            text = null
                        } else {
                            text = item
                            graphic = null
                        }
                    }
                }
            }
        refDesCol.setOnEditCommit { event ->
            val row = event.rowValue
            val newRefDes = event.newValue?.trim() ?: ""
            if (newRefDes.isNotBlank() && newRefDes != row.refDes) {
                updateRefDesInComponent(row, newRefDes)
            }
        }

        val componentCol = TableColumn<BomRow, String>("Компонент")
        componentCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.componentName) }
        componentCol.isEditable = false
        componentCol.prefWidth = 200.0

        // Колонка Description (readonly)
        val descriptionCol = TableColumn<BomRow, String>("Описание")
        descriptionCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.description) }
        descriptionCol.isEditable = false
        descriptionCol.prefWidth = 200.0

        // Колонка Comment (редактируемая)
        val commentCol = TableColumn<BomRow, String>("Комментарий")
        commentCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.comment) }
        commentCol.prefWidth = 300.0
        commentCol.cellFactory =
            javafx.util.Callback { _ ->
                object : TableCell<BomRow, String>() {
                    private val textField = TextField()

                    init {
                        textField.setOnAction {
                            commitEdit(textField.text)
                        }
                        textField.focusedProperty().addListener { _, _, isFocused ->
                            if (!isFocused) commitEdit(textField.text)
                        }
                    }

                    override fun startEdit() {
                        super.startEdit()
                        textField.text = item ?: ""
                        graphic = textField
                        text = null
                        textField.requestFocus()
                        textField.selectAll()
                    }

                    override fun cancelEdit() {
                        super.cancelEdit()
                        text = item
                        graphic = null
                    }

                    override fun updateItem(
                        item: String?,
                        empty: Boolean,
                    ) {
                        super.updateItem(item, empty)
                        if (empty || item == null) {
                            text = null
                            graphic = null
                        } else if (isEditing) {
                            textField.text = item
                            graphic = textField
                            text = null
                        } else {
                            text = item
                            graphic = null
                        }
                    }
                }
            }
        commentCol.setOnEditCommit { event ->
            val row = event.rowValue
            val newComment = event.newValue?.trim() ?: ""
            val index = bomRows.indexOf(row)
            if (index >= 0) {
                bomRows[index] = row.copy(comment = newComment)
                markDirty()
            }
        }

        tableView.columns.setAll(numberCol, refDesCol, componentCol, descriptionCol, commentCol)
        tableView.items = bomRows
    }

    /**
     * Обновляет refDes в компоненте и строке таблицы.
     */
    private fun updateRefDesInComponent(
        row: BomRow,
        newRefDes: String,
    ) {
        projectPaths?.let { paths ->
            try {
                val compPath =
                    ComponentRepository.findComponentPathById(paths.projectDir, row.componentId)
                        ?: run {
                            logger.warn("Component file not found by id: ${row.componentId}")
                            return@let
                        }
                val comp = ComponentRepository.load(compPath)
                val updatedComp = comp.copy(refDes = newRefDes)
                ComponentRepository.save(compPath, updatedComp)
                // Обновляем строку в таблице
                val index = bomRows.indexOf(row)
                if (index >= 0) {
                    bomRows[index] = row.copy(refDes = newRefDes)
                }
                markDirty()
            } catch (e: Exception) {
                logger.error("Failed to update component refDes", e)
                UiUtils.errorAlert("Ошибка", "Не удалось обновить refDes: ${e.message}")
            }
        }
    }

    private fun showAddItemDialog() {
        val paths = projectPaths ?: return
        val summaries = ComponentRepository.listComponents(paths.projectDir)
        if (summaries.isEmpty()) {
            UiUtils.errorAlert(
                I18n.tr("common.alert.error") ?: "Ошибка",
                I18n.tr("bom.dialog.add.no.components") ?: "В проекте нет компонентов. Создайте их в редакторе компонентов.",
            )
            return
        }

        AddBomItemDialog(stage, paths.projectDir) { selectedComponent ->
            val newRow =
                BomRow(
                    bomnetId = UUID.randomUUID().toString(),
                    number = 0,
                    refDes = selectedComponent.refDes,
                    componentId = selectedComponent.componentId,
                    componentSlug = selectedComponent.componentSlug,
                    componentName = selectedComponent.componentName,
                    description = selectedComponent.description,
                    comment = selectedComponent.comment,
                    refPrefix = selectedComponent.refPrefix,
                )
            bomRows.add(newRow)
            markDirty()
            logger.info("Added BOM item: ${selectedComponent.refDes} (${selectedComponent.componentName})")
        }.show()
    }

    private fun duplicateRow() {
        val selected = tableView.selectionModel.selectedItem ?: return

        val dup =
            selected.copy(
                bomnetId = UUID.randomUUID().toString(),
                number = 0,
            )
        bomRows.add(dup)
        markDirty()
    }

    private fun syncBom() {
        val paths = projectPaths ?: return
        val task =
            object : javafx.concurrent.Task<Unit>() {
                override fun call() {
                    projectPaths?.let { paths ->
                        val componentsMap = mutableMapOf<String, Component>()
                        bomRows.forEach { row ->
                            try {
                                val comp = ComponentRepository.loadComponentById(paths.projectDir, row.componentId)
                                if (comp != null) {
                                    componentsMap[row.componentId] = comp
                                }
                            } catch (e: Exception) {
                                logger.warn("Failed to load component for row ${row.refDes}", e)
                            }
                        }

                        val updatedRows =
                            bomRows.map { row ->
                                val comp = componentsMap[row.componentId]
                                if (comp != null) {
                                    val description = comp.description
                                    val comment = comp.mainProperties.joinToString(", ") { "${it.key}: ${it.value}" }
                                    row.copy(description = description, comment = comment)
                                } else {
                                    row
                                }
                            }

                        javafx.application.Platform.runLater {
                            bomRows.setAll(updatedRows)
                            markDirty()
                            logger.info("BOM synchronized: ${updatedRows.size} items")
                        }
                    }
                }
            }
        task.setOnSucceeded {
            statusLabel.text = "Синхронизировано"
            statusLabel.style = "-fx-text-fill: green;"
        }
        task.setOnFailed {
            UiUtils.errorAlert("Ошибка", task.exception?.message ?: "Unknown error")
            logger.error("Failed to sync BOM", task.exception)
        }
        executor.submit(task)
    }

    private fun deleteRow() {
        val selected = tableView.selectionModel.selectedItem ?: return
        if (!UiUtils.confirmAlert("Удалить?", null, "Удалить строку '${selected.refDes}'?")) return
        bomRows.remove(selected)
        markDirty()
    }

    private fun saveBom() {
        // Перенумерация #
        val numberedRows = bomRows.mapIndexed { index, row -> row.copy(number = index + 1) }

        val task =
            object : javafx.concurrent.Task<Unit>() {
                override fun call() {
                    projectPaths?.let { paths ->
                        val items =
                            numberedRows.map { row ->
                                BomItem(
                                    bomnetId = row.bomnetId,
                                    number = row.number,
                                    componentId = row.componentId,
                                    componentSlug = row.componentSlug,
                                    description = row.description,
                                    comment = row.comment,
                                    kicadFootprint = row.kicadFootprint,
                                )
                            }
                        BomRepository.save(paths, BomDocument(schemaVersion = 1, items = items))
                    }
                }
            }
        task.setOnSucceeded {
            statusLabel.text = "Сохранено"
            logger.info("BOM saved")
        }
        task.setOnFailed {
            UiUtils.errorAlert("Ошибка", task.exception?.message ?: "Unknown error")
            logger.error("Failed to save BOM", task.exception)
        }
        executor.submit(task)
    }

    private fun revertChanges() {
        projectPaths?.let { paths ->
            val rows = BomRepository.loadRows(paths)
            bomRows.setAll(rows)
            statusLabel.text = "Отменено"
        }
    }

    private fun markDirty() {
        statusLabel.text = "Не сохранено"
        statusLabel.style = "-fx-text-fill: orange;"
    }

    override fun showWindow() = stage.show()

    override fun openProject(projectPath: Path) {
        try {
            val project = ProjectRepository.load(projectPath.resolve("project.cfproj"))
            val paths = ProjectPaths(projectPath, project.machineName)
            this.projectPaths = paths
            stage.title = "CircuitForge — BOM — $projectPath"

            val rows = BomRepository.loadRows(paths)
            bomRows.setAll(rows)
            statusLabel.text = "Загружено: ${rows.size} элементов"
            logger.info("BOM opened: $projectPath, ${rows.size} items")
        } catch (e: Exception) {
            logger.error("Failed to open project at $projectPath", e)
            UiUtils.errorAlert(I18n.tr("common.alert.error"), "Не удалось открыть проект: ${e.message}")
        }
    }

    override fun getStage(): Stage = stage
}
