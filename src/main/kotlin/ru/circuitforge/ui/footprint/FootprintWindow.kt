package ru.circuitforge.ui.footprint

import javafx.beans.property.SimpleObjectProperty
import javafx.collections.FXCollections
import javafx.concurrent.Service
import javafx.concurrent.Task
import javafx.concurrent.Worker.State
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
import ru.circuitforge.ui.schematic.symbols.SvgParser
import java.util.concurrent.Executors

/**
 * Окно назначения KiCAD footprint компонентам из BOM.
 *
 * Layout: 3 колонки — список footprint, SVG-превью, таблица BOM.
 */
class FootprintWindow : ProjectAware {
    private val logger = LoggerFactory.getLogger(FootprintWindow::class.java)
    private val stage = Stage()
    private val executor =
        Executors.newFixedThreadPool(2) { r ->
            Thread(r, "footprint-io").apply { isDaemon = true }
        }

    private var projectPaths: ProjectPaths? = null

    // Данные
    private val allFootprints = FXCollections.observableArrayList<FootprintItem>()
    private val filteredFootprints = FXCollections.observableArrayList<FootprintItem>()
    private val bomRows = FXCollections.observableArrayList<BomRow>()

    // UI — верхняя панель
    private val searchField = TextField()
    private val refreshButton = Button(I18n.tr("footprint.btn.refresh") ?: "Refresh")
    private val closeButton = Button(I18n.tr("footprint.btn.close") ?: "Close")
    private val statusLabel = Label("")

    // UI — левая колонка: список footprint
    private val footprintTable = TableView<FootprintItem>()

    // UI — центральная колонка: SVG-превью
    private val previewPane =
        Pane().apply {
            children.add(Label(I18n.tr("footprint.preview.placeholder") ?: "Select a footprint to preview"))
        }
    private val svgParser = SvgParser()
    private val previewScrollPane =
        ScrollPane(previewPane).apply {
            prefWidth = 400.0
            minWidth = 300.0
        }

    // UI — правая колонка: таблица BOM
    private val bomTable = TableView<BomRow>()

    // UI — нижняя панель
    private val saveButton = Button(I18n.tr("footprint.btn.save") ?: "Save Assignment")
    private val revertButton = Button(I18n.tr("footprint.btn.revert") ?: "Revert")

    // SVG converter
    private val svgConverter = FootprintSvgConverter()

    // Property для хранения текущего выбранного footprint (для async preview)
    private val currentFootprint = SimpleObjectProperty<FootprintItem?>(null)

    // Service для async SVG preview
    private val svgPreviewService =
        object : Service<Pane>() {
            override fun createTask(): Task<Pane> {
                return object : Task<Pane>() {
                    override fun call(): Pane {
                        val item = currentFootprint.value ?: return Pane()
                        val svgString = svgConverter.convertToSvg(item.footprintPath)
                        return svgParser.parse(svgString, 500.0, 400.0)
                    }
                }
            }
        }

    init {
        stage.title = I18n.tr("footprint.window.title")
        setupFootprintTable()
        setupBomTable()
        setupToolbar()
        stage.scene = Scene(createRoot(), 1200.0, 700.0)
    }

    private fun createRoot(): BorderPane {
        val root = BorderPane()
        root.top = createToolbar()
        root.center = createCenter()
        root.bottom = createBottom()
        return root
    }

    private fun createToolbar(): HBox {
        searchField.promptText = I18n.tr("footprint.search.prompt") ?: "Search footprints..."
        searchField.prefWidth = 400.0
        searchField.textProperty().addListener { _, _, _ -> filterFootprints() }

        return HBox(10.0, searchField, refreshButton, closeButton).apply {
            alignment = Pos.CENTER_LEFT
            padding = Insets(8.0)
            style = "-fx-background-color: #f5f5f5; -fx-border-color: #ddd; -fx-border-width: 0 0 1 0;"
        }
    }

    private fun createCenter(): SplitPane {
        // Левая: список footprint
        val leftPanel =
            VBox(10.0, Label(I18n.tr("footprint.label.footprints")), footprintTable).apply {
                VBox.setVgrow(footprintTable, Priority.ALWAYS)
                padding = Insets(10.0)
                minWidth = 300.0
            }

        // Центр: SVG-превью
        val centerPanel =
            VBox(10.0, Label(I18n.tr("footprint.label.preview")), previewScrollPane).apply {
                VBox.setVgrow(previewScrollPane, Priority.ALWAYS)
                padding = Insets(10.0)
                minWidth = 350.0
            }

        // Правая: таблица BOM
        val rightPanel =
            VBox(10.0, Label(I18n.tr("footprint.label.bom_items")), bomTable).apply {
                VBox.setVgrow(bomTable, Priority.ALWAYS)
                padding = Insets(10.0)
                minWidth = 300.0
            }

        return SplitPane(leftPanel, centerPanel, rightPanel).apply {
            setDividerPositions(0.3, 0.65)
        }
    }

    private fun createBottom(): HBox {
        return HBox(10.0, saveButton, revertButton, statusLabel).apply {
            alignment = Pos.CENTER_LEFT
            padding = Insets(8.0)
            style = "-fx-background-color: #fafafa; -fx-border-color: #ddd; -fx-border-width: 1 0 0 0;"
        }
    }

    private fun setupToolbar() {
        refreshButton.setOnAction { loadFootprints() }
        closeButton.setOnAction { stage.close() }
        saveButton.setOnAction { saveAssignment() }
        revertButton.setOnAction { revertChanges() }
    }

    private fun setupFootprintTable() {
        val nameCol = TableColumn<FootprintItem, String>(I18n.tr("footprint.col.name"))
        nameCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.fileName) }
        nameCol.prefWidth = 150.0

        val packageCol = TableColumn<FootprintItem, String>(I18n.tr("footprint.col.package"))
        packageCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.packageName) }
        packageCol.prefWidth = 120.0

        val descCol = TableColumn<FootprintItem, String>(I18n.tr("footprint.col.description"))
        descCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.description) }
        descCol.prefWidth = 200.0

        footprintTable.columns.setAll(nameCol, packageCol, descCol)
        footprintTable.items = filteredFootprints
        footprintTable.selectionModel.selectedItemProperty().addListener { _, _, selected ->
            currentFootprint.set(selected)
            svgPreviewService.reset()
            if (svgPreviewService.state != State.RUNNING) {
                javafx.application.Platform.runLater { svgPreviewService.start() }
            }
        }

        svgPreviewService.stateProperty().addListener { _, _, newState ->
            when (newState) {
                State.SUCCEEDED -> {
                    val result = svgPreviewService.value
                    javafx.application.Platform.runLater {
                        if (result != null && result.children.isNotEmpty()) {
                            previewPane.children.setAll(result.children)
                        } else {
                            previewPane.children.setAll(
                                Label(I18n.tr("footprint.preview.empty") ?: "No preview available"),
                            )
                        }
                    }
                }
                State.FAILED -> {
                    javafx.application.Platform.runLater {
                        logger.error("SVG preview failed", svgPreviewService.exception)
                        previewPane.children.setAll(
                            Label(I18n.tr("footprint.preview.error") ?: "Preview error"),
                        )
                    }
                }
                else -> {}
            }
        }
    }

    private fun setupBomTable() {
        val numberCol = TableColumn<BomRow, String>(I18n.tr("footprint.col.number"))
        numberCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.number.toString()) }
        numberCol.prefWidth = 40.0

        val refDesCol = TableColumn<BomRow, String>(I18n.tr("footprint.col.refdes"))
        refDesCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.refDes) }
        refDesCol.prefWidth = 100.0

        val componentCol = TableColumn<BomRow, String>(I18n.tr("footprint.col.component"))
        componentCol.setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.componentName) }
        componentCol.prefWidth = 200.0

        val packageCol = TableColumn<BomRow, String>(I18n.tr("footprint.col.package"))
        packageCol.setCellValueFactory {
            javafx.beans.property.SimpleStringProperty(it.value.packageValue.ifEmpty { "—" })
        }
        packageCol.prefWidth = 120.0

        val footprintCol = TableColumn<BomRow, String>(I18n.tr("footprint.col.footprint"))
        footprintCol.setCellValueFactory {
            javafx.beans.property.SimpleStringProperty(it.value.kicadFootprint ?: "—")
        }
        footprintCol.prefWidth = 200.0

        bomTable.columns.setAll(numberCol, refDesCol, componentCol, packageCol, footprintCol)
        bomTable.items = bomRows
    }

    // --- Actions ---

    private fun loadFootprints() {
        statusLabel.text = "Scanning..."
        statusLabel.style = "-fx-text-fill: orange;"

        val task =
            object : javafx.concurrent.Task<List<FootprintItem>>() {
                override fun call(): List<FootprintItem> {
                    val settings = ru.circuitforge.app.SettingsStore.load()
                    return FootprintLibrary.scanAll(settings.kicadLibraryPaths)
                }

                override fun succeeded() {
                    allFootprints.setAll(value)
                    filterFootprints()
                    statusLabel.text = "Found: ${value.size} footprints"
                    statusLabel.style = "-fx-text-fill: green;"
                }

                override fun failed() {
                    statusLabel.text = "Scan failed: ${exception?.message}"
                    statusLabel.style = "-fx-text-fill: red;"
                    logger.error("Failed to scan footprints", exception)
                }
            }
        executor.submit(task)
    }

    private fun filterFootprints() {
        val text = searchField.text
        filteredFootprints.setAll(FootprintLibrary.filterFootprints(allFootprints, text))
    }

    private fun previewFootprint(item: FootprintItem) {
        try {
            val svgString = svgConverter.convertToSvg(item.footprintPath)
            val pane = svgParser.parse(svgString, 500.0, 400.0)
            previewPane.children.setAll(pane)
        } catch (e: Exception) {
            logger.error("Failed to preview footprint: ${e.message}", e)
            previewPane.children.clear()
        }
    }

    private fun saveAssignment() {
        val selectedFootprint = footprintTable.selectionModel.selectedItem
        val selectedBomRow = bomTable.selectionModel.selectedItem

        if (selectedFootprint == null || selectedBomRow == null) {
            statusLabel.text = "Select a footprint and a BOM row"
            statusLabel.style = "-fx-text-fill: orange;"
            return
        }

        val kp = selectedFootprint.kicadFootprint
        if (kp.isNullOrEmpty()) {
            statusLabel.text = "Footprint has no library association"
            statusLabel.style = "-fx-text-fill: orange;"
            return
        }

        val selectedBomnetId = selectedBomRow.bomnetId

        val task =
            object : javafx.concurrent.Task<Unit>() {
                override fun call() {
                    projectPaths?.let { paths ->
                        val bomDoc = BomRepository.load(paths)
                        val updatedItems =
                            bomDoc.items.map { item ->
                                if (item.bomnetId == selectedBomnetId) {
                                    item.copy(kicadFootprint = kp)
                                } else {
                                    item
                                }
                            }
                        BomRepository.save(paths, bomDoc.copy(items = updatedItems))
                    }
                }

                override fun succeeded() {
                    // Обновляем строку в таблице
                    val index = bomRows.indexOf(selectedBomRow)
                    if (index >= 0) {
                        bomRows[index] =
                            selectedBomRow.copy(
                                kicadFootprint = kp,
                            )
                    }
                    statusLabel.text = "Footprint assigned: ${selectedFootprint.packageName}"
                    statusLabel.style = "-fx-text-fill: green;"
                    logger.info("Footprint assigned: ${selectedBomRow.refDes} -> ${selectedFootprint.packageName}")
                }

                override fun failed() {
                    statusLabel.text = "Save failed: ${exception?.message}"
                    statusLabel.style = "-fx-text-fill: red;"
                    logger.error("Failed to save footprint assignment", exception)
                }
            }
        executor.submit(task)
    }

    private fun revertChanges() {
        projectPaths?.let { paths ->
            val rows = BomRepository.loadRows(paths)
            bomRows.setAll(rows)
            statusLabel.text = "Reverted"
            logger.info("Footprint assignments reverted")
        }
    }

    // --- ProjectAware ---

    override fun showWindow() = stage.show()

    override fun openProject(projectPath: java.nio.file.Path) {
        try {
            val project = ProjectRepository.load(projectPath.resolve("project.cfproj"))
            val paths = ProjectPaths(projectPath, project.machineName)
            this.projectPaths = paths
            stage.title = "CircuitForge — Footprint — ${projectPath.fileName}"

            // Загружаем BOM
            val rows = BomRepository.loadRows(paths)
            bomRows.setAll(rows)

            // Автоматически сканируем footprint-библиотеки
            loadFootprints()

            statusLabel.text = "Project loaded: ${rows.size} BOM items"
            logger.info("Footprint window opened: $projectPath, ${rows.size} BOM items")
        } catch (e: Exception) {
            logger.error("Failed to open project at $projectPath", e)
            UiUtils.errorAlert(I18n.tr("common.alert.error"), "Failed to open project: ${e.message}")
        }
    }

    override fun getStage(): Stage = stage
}
