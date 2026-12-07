package ru.circuitforge.ui.projects

import javafx.concurrent.Worker
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.layout.*
import javafx.scene.web.WebEngine
import javafx.scene.web.WebView
import org.slf4j.LoggerFactory
import ru.circuitforge.i18n.I18n
import ru.circuitforge.project.ProjectFileInfo
import java.nio.file.Files
import java.nio.file.Path
import java.nio.charset.StandardCharsets

/**
 * Представление Менеджера проектов.
 * Упрощённый интерфейс: только меню, кнопки модулей, дерево файлов и редактор.
 */
class ProjectsView {
    private val logger = LoggerFactory.getLogger(ProjectsView::class.java)

    // Статус/ошибки
    private val statusLabel = Label()

    // TreeView для файлов проекта
    private val fileTree =
        TreeView<ProjectFileInfo>().apply {
            prefWidth = 350.0
            minWidth = 250.0
        }

    /** Настраивает cellFactory для TreeView. */
    fun setupTreeCellFactory() {
        fileTree.cellFactory =
            javafx.util.Callback<TreeView<ProjectFileInfo>, TreeCell<ProjectFileInfo>> {
                object : TreeCell<ProjectFileInfo>() {
                    override fun updateItem(
                        item: ProjectFileInfo?,
                        empty: Boolean,
                    ) {
                        super.updateItem(item, empty)
                        text = if (empty || item == null) null else item.name
                        graphic = null
                    }
                }
            }
    }

    // WebView для CodeMirror редактора
    private val webView =
        WebView().apply {
            prefWidth = 800.0
            minWidth = 400.0
            maxHeight = Double.MAX_VALUE // снять ограничение высоты
        }
    private val webEngine: WebEngine = webView.engine
    private var currentFilePath: Path? = null
    private var isWebViewReady: Boolean = false

    init {
        initWebView()
    }

    // SplitPane для разделения экрана
    private val splitPane = SplitPane()

    // Текущий открытый проект
    var currentProjectPath: Path? = null
        set(value) {
            field = value
            // Активируем кнопки модулей если проект открыт
            setModuleButtonsEnabled(value != null)
        }

    // Кнопки модулей
    private val bomBtn = Button()
    private val netsBtn = Button()
    private val componentsBtn = Button()
    private val schematicBtn = Button()
    private val footprintBtn = Button()
    private val kicadExportBtn = Button()

    // Callback-свойства
    var onBomClick: (() -> Unit)? = null
    var onNetsClick: (() -> Unit)? = null
    var onComponentsClick: (() -> Unit)? = null
    var onSchematicClick: (() -> Unit)? = null
    var onFootprintClick: (() -> Unit)? = null
    var onKiCadExportClick: (() -> Unit)? = null
    var onSettingsApplied: ((SettingsDialog.SettingsResult) -> Unit)? = null
    var onRecentProjectClick: ((String) -> Unit)? = null

    // Меню
    private val menuBar = MenuBar()
    private val recentProjectsMenu = Menu()

    private val root =
        VBox(0.0).apply {
            padding = Insets(0.0)
            alignment = Pos.TOP_LEFT
            style = "-fx-background-color: #fafafa;"

            // MenuBar вверху
            menuBar.apply {
                menus.setAll(
                    Menu(I18n.tr("menu.file")).apply {
                        items.setAll(
                            MenuItem(I18n.tr("menu.file.open")).apply {
                                setOnAction { onOpenProject?.invoke() }
                            },
                            SeparatorMenuItem(),
                            recentProjectsMenu.apply {
                                text = I18n.tr("menu.file.recent")
                            },
                            SeparatorMenuItem(),
                            MenuItem(I18n.tr("menu.file.exit")).apply {
                                setOnAction { onCloseApplication?.invoke() }
                            },
                        )
                    },
                    Menu(I18n.tr("menu.settings")).apply {
                        items.setAll(
                            MenuItem(I18n.tr("menu.settings.open")).apply {
                                setOnAction { showSettingsDialog() }
                            },
                        )
                    },
                )
            }

            // Статус
            statusLabel.apply {
                style = "-fx-text-fill: red; -fx-font-size: 12; -fx-padding: 5 10 5 10;"
            }

            // Кнопки модулей
            val moduleButtons =
                HBox(10.0, bomBtn, netsBtn, componentsBtn, schematicBtn, footprintBtn, kicadExportBtn).apply {
                    alignment = Pos.CENTER_LEFT
                    padding = Insets(5.0)
                    style = "-fx-background-color: #f0f0f0; -fx-padding: 5;"
                }
            setModuleButtonsEnabled(false)

            // SplitPane: TreeView + WebView (30/70 split)
            val treeScroll =
                ScrollPane(fileTree).apply {
                    minWidth = 200.0
                    setFitToHeight(true) // растягивать контент по высоте
                    setFitToWidth(true) // растягивать контент по ширине
                    VBox.setVgrow(this, Priority.ALWAYS)
                }
            fileTree.setMaxHeight(Double.MAX_VALUE) // снять ограничение высоты TreeView
            splitPane.items.setAll(treeScroll, webView)
            splitPane.setDividerPositions(0.3)
            SplitPane.setResizableWithParent(treeScroll, true)
            SplitPane.setResizableWithParent(webView, true)

            // Растягиваем SplitPane на всё свободное место VBox
            VBox.setVgrow(splitPane, Priority.ALWAYS)

            children.setAll(menuBar, statusLabel, moduleButtons, splitPane)
        }

    /** Callback для открытия проекта из меню. */
    var onOpenProject: (() -> Unit)? = null

    /** Callback для закрытия приложения. */
    var onCloseApplication: (() -> Unit)? = null

    /** Показывает диалог настроек. */
    private fun showSettingsDialog() {
        val settings = ru.circuitforge.app.SettingsStore.load()
        val result =
            SettingsDialog.showAndEdit(
                parentWindow = null,
                initialWorkspace = settings.workspace,
                initialLocale = settings.getLocale(),
                initialKicadPaths = settings.kicadLibraryPaths,
            )
        result?.let { onSettingsApplied?.invoke(it) }
    }

    /** Устанавливает список недавних проектов. */
    fun setupRecentProjects(
        paths: List<String>,
        onRecentProjectClick: (String) -> Unit,
    ) {
        recentProjectsMenu.items.clear()
        paths.forEach { path ->
            // Отображаем имя проекта (fileName), а не полный путь
            val displayName = Path.of(path).fileName.toString()
            val menuItem = MenuItem(displayName)
            menuItem.setOnAction { onRecentProjectClick(path) }
            recentProjectsMenu.items.add(menuItem)
        }
    }

    /** Строит сцену. */
    fun buildScene(): Scene {
        updateLabels()
        return Scene(root, 1100.0, 700.0)
    }

    /** Перестраивает сцену с новыми переводами. */
    fun rebuildScene() {
        updateLabels()
    }

    /** Обновляет все тексты на текущий язык. */
    private fun updateLabels() {
        bomBtn.text = I18n.tr("projects.btn.bom")
        netsBtn.text = I18n.tr("projects.btn.nets")
        componentsBtn.text = I18n.tr("projects.btn.components")
        schematicBtn.text = I18n.tr("projects.btn.schematic")
        footprintBtn.text = I18n.tr("projects.btn.footprint")
        kicadExportBtn.text = I18n.tr("projects.btn.kicad")
    }

    /** Устанавливает контроллер и подписывает кнопки. */
    fun setController(controller: ProjectsController) {
        bomBtn.setOnAction { onBomClick?.invoke() }
        netsBtn.setOnAction { onNetsClick?.invoke() }
        componentsBtn.setOnAction { onComponentsClick?.invoke() }
        schematicBtn.setOnAction { onSchematicClick?.invoke() }
        footprintBtn.setOnAction { onFootprintClick?.invoke() }
        kicadExportBtn.setOnAction { onKiCadExportClick?.invoke() }

        // При клике на файл в дереве — открыть в редакторе
        fileTree.selectionModel.selectedItemProperty().addListener { _, _, selected ->
            selected?.value?.path?.let { path ->
                if (Files.isRegularFile(path)) {
                    openFile(path)
                }
            }
        }
    }

    /** Устанавливает дерево файлов проекта. */
    fun setFileTree(tree: TreeView<ProjectFileInfo>) {
        fileTree.root = tree.root
        fileTree.selectionModel.clearSelection()
    }

    /** Возвращает список проектов из workspace (для ProjectSelectionDialog). */
    fun projectList(): List<ru.circuitforge.project.ProjectInfo> {
        val workspace = currentProjectPath
        return if (workspace != null && java.nio.file.Files.isDirectory(workspace)) {
            ru.circuitforge.project.ProjectRepository.scan(workspace)
        } else {
            emptyList()
        }
    }

    /** Очищает дерево файлов при закрытии проекта. */
    fun setFileTreeEmpty() {
        fileTree.root = null
        fileTree.selectionModel.clearSelection()
    }

    /** Очищает текстовый редактор. */
    fun clearEditor() {
        currentFilePath = null
        if (isWebViewReady) {
            webEngine.executeScript("setCode('')")
        }
    }

    /** Открывает файл в CodeMirror редакторе. */
    fun openFile(path: Path) {
        try {
            val content = Files.readString(path, StandardCharsets.UTF_8)
            currentFilePath = path

            // Определяем режим подсветки синтаксиса
            val mode =
                when {
                    path.toString().endsWith(".json") -> "application/json"
                    path.toString().endsWith(".cfproj") -> "application/json"
                    path.toString().endsWith(".cfcomp") -> "application/json"
                    path.toString().endsWith(".svg") -> "xml"
                    path.toString().endsWith(".xml") -> "xml"
                    else -> "text"
                }

            // Загружаем контент в редактор через Base64
            if (!isWebViewReady) {
                logger.warn("WebView not ready, cannot open file: $path")
                return
            }
            val base64 =
                java.util.Base64.getEncoder()
                    .encodeToString(content.toByteArray(StandardCharsets.UTF_8))
            webEngine.executeScript("setCode(atobUTF8('$base64'))")
            webEngine.executeScript("setMode('$mode')")

            logger.info("Opened file: $path")
        } catch (e: Exception) {
            logger.error("Failed to open file: $path", e)
            statusLabel.text = "Failed to open file: ${e.message}"
            statusLabel.style = "-fx-text-fill: red; -fx-font-size: 12; -fx-padding: 5 10 5 10;"
        }
    }

    /** Сохраняет текущий файл. */
    fun saveCurrentFile(): Boolean {
        val path = currentFilePath ?: return false
        try {
            val content = webEngine.executeScript("getCode()") as String
            Files.writeString(path, content, StandardCharsets.UTF_8)
            logger.info("Saved file: $path")
            return true
        } catch (e: Exception) {
            logger.error("Failed to save file: $path", e)
            statusLabel.text = "Failed to save: ${e.message}"
            statusLabel.style = "-fx-text-fill: red; -fx-font-size: 12; -fx-padding: 5 10 5 10;"
            return false
        }
    }

    /** Форматирует код в редакторе. */
    fun formatCurrentFile() {
        webEngine.executeScript("formatCode()")
    }

    /** Инициализирует WebView с CodeMirror. */
    private fun initWebView() {
        // Загружаем HTML страницу CodeMirror из ресурсов
        val htmlUrl = javaClass.getResource("/codemirror/codemirror.html")?.toExternalForm()
        if (htmlUrl != null) {
            webEngine.load(htmlUrl)
        } else {
            logger.error("Could not find codemirror.html in resources")
            webEngine.loadContent("<html><body>CodeMirror not found</body></html>")
        }

        // Настраиваем обработчик сообщений от JavaScript
        webEngine.setJavaScriptEnabled(true)
        webEngine.userAgent = "CircuitForge"
        // MessageHandler requires import from javafx.scene.web

        // Слушаем состояние загрузки для инициализации
        webEngine.loadWorker.stateProperty().addListener { _, _, newState ->
            if (newState == Worker.State.SUCCEEDED) {
                isWebViewReady = true
                logger.info("CodeMirror HTML loaded successfully")
            }
        }
    }

    /** Устанавливает текст статуса (ошибки). */
    fun setStatus(
        text: String,
        isError: Boolean = false,
    ) {
        statusLabel.text = text
        statusLabel.style =
            if (isError) {
                "-fx-text-fill: red; -fx-font-size: 12; -fx-padding: 5 10 5 10;"
            } else {
                "-fx-text-fill: green; -fx-font-size: 12; -fx-padding: 5 10 5 10;"
            }
    }

    /** Включает/выключает кнопки модулей. */
    fun setModuleButtonsEnabled(enabled: Boolean) {
        bomBtn.isDisable = !enabled
        netsBtn.isDisable = !enabled
        componentsBtn.isDisable = !enabled
        schematicBtn.isDisable = !enabled
        footprintBtn.isDisable = !enabled
        kicadExportBtn.isDisable = !enabled
    }
}
