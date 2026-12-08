package ru.circuitforge.app

import javafx.application.Application
import javafx.stage.DirectoryChooser
import javafx.stage.Stage
import org.slf4j.LoggerFactory
import ru.circuitforge.i18n.I18n
import ru.circuitforge.ui.components.ComponentsWindow
import ru.circuitforge.ui.editor.BomWindow
import ru.circuitforge.ui.footprint.FootprintWindow
import ru.circuitforge.ui.nets.NetWindow
import ru.circuitforge.ui.projects.ProjectsController
import ru.circuitforge.project.ExportResult
import ru.circuitforge.project.KiCadExportRepository
import ru.circuitforge.project.ProjectFileTree
import ru.circuitforge.project.ProjectPaths
import ru.circuitforge.project.ProjectRepository
import ru.circuitforge.ui.projects.KiCadExportDialog
import ru.circuitforge.ui.projects.ProjectSelectionDialog
import ru.circuitforge.ui.projects.ProjectsView
import ru.circuitforge.ui.schematic.SchematicWindow
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors

/**
 * Главное приложение CircuitForge — Менеджер проектов.
 * Автоматически открывает последний проект при старте.
 * Вся логика работы с проектами перенесена в меню.
 */
class MainApp : Application() {
    private val logger = LoggerFactory.getLogger(MainApp::class.java)
    private lateinit var view: ProjectsView
    private lateinit var controller: ProjectsController

    // Храним ссылки на окна модулей, чтобы GC не собрал их
    private val moduleWindows = mutableListOf<Stage>()
    private val executor =
        Executors.newFixedThreadPool(2) { r ->
            Thread(r, "project-io").apply { isDaemon = true }
        }

    // Текущий открытый проект
    private var currentProjectPath: Path? = null

    override fun start(primaryStage: Stage) {
        logger.info("CircuitForge starting")

        AppPaths.initConfigDir()

        // Загружаем язык из настроек
        val settings = SettingsStore.load()
        I18n.load(settings.getLocale())
        logger.info("Locale loaded: ${I18n.getCurrentLocale().displayName}")

        // Создаём view и контроллер
        view = ProjectsView()
        view.setupTreeCellFactory()
        controller = ProjectsController(view)

        // Подписываемся на события кнопок модулей
        view.onBomClick = { openModule("bom") }
        view.onNetsClick = { openModule("nets") }
        view.onComponentsClick = { openModule("components") }
        view.onSchematicClick = { openModule("schematic") }
        view.onFootprintClick = { openModule("footprint") }
        view.onKiCadExportClick = { exportToKiCad() }

        // Загружаем недавние проекты из настроек
        val recentProjects = controller.getRecentProjects()
        view.setupRecentProjects(recentProjects) { path ->
            openProjectFromPath(path, primaryStage)
        }

        // Callback для открытия проекта из меню Файл
        view.onOpenProject = {
            val settings = SettingsStore.load()
            val workspacePath = settings.workspace?.let { Path.of(it) }
            if (workspacePath == null || !Files.exists(workspacePath)) {
                // Workspace не установлен — показать выбор workspace
                showChooseWorkspaceDialog(primaryStage)
            } else {
                // Workspace установлен — показать список проектов
                val projects = ProjectRepository.scan(workspacePath)
                if (projects.isEmpty()) {
                    view.setStatus(I18n.tr("projects.status.no.projects.in.workspace"), true)
                } else {
                    val selected = ProjectSelectionDialog.showAndSelect(primaryStage, workspacePath)
                    selected?.let {
                        openProjectWithTree(it.projectPath)
                    }
                }
            }
        }

        // Callback для закрытия приложения
        view.onCloseApplication = {
            primaryStage.close()
        }

        // Подписываемся на применение настроек
        view.onSettingsApplied = { result ->
            controller.applySettings(result)
            // Если нужно создать новый проект
            result.newProjectName?.let { projectName ->
                val workspace = result.workspace ?: settings.workspace
                workspace?.let { wsPath ->
                    controller.createNewProject(projectName, Path.of(wsPath))
                } ?: run {
                    view.setStatus(I18n.tr("projects.status.workspace.not.found"), true)
                }
            }
        }

        view.setController(controller)

        // АВТО-ОТКРЫТИЕ последнего проекта
        controller.getLastProject()?.let { lastProjectPath ->
            val path = Path.of(lastProjectPath)
            if (Files.exists(path)) {
                openProjectWithTree(path)
                logger.info("Auto-opened last project: $lastProjectPath")
            } else {
                logger.warn("Last project does not exist: $lastProjectPath")
            }
        } ?: run {
            // Если нет последнего проекта, но есть workspace — сканируем
            if (settings.workspace != null) {
                val workspacePath = Path.of(settings.workspace!!)
                if (Files.exists(workspacePath)) {
                    // Просто сканируем и показываем проекты в дереве
                    view.currentProjectPath = workspacePath
                    val tree = ProjectFileTree.buildTree(workspacePath)
                    view.setFileTree(tree)
                    logger.info("Auto-loaded workspace: $workspacePath")
                }
            }
        }

        val scene = view.buildScene()

        primaryStage.title = I18n.tr("app.title")
        primaryStage.scene = scene
        primaryStage.minWidth = 700.0
        primaryStage.minHeight = 500.0
        primaryStage.show()

        logger.info("CircuitForge started successfully")
    }

    /** Показывает диалог выбора рабочей области. */
    private fun showChooseWorkspaceDialog(stage: Stage) {
        val chooser = DirectoryChooser()
        chooser.title = I18n.tr("menu.file.open")
        chooser.initialDirectory = java.io.File(System.getProperty("user.home"))

        val selectedDir = chooser.showDialog(stage)
        if (selectedDir != null) {
            val selectedPath = selectedDir.toPath()
            if (Files.exists(selectedPath) && Files.isDirectory(selectedPath)) {
                openProjectWithTree(selectedPath)
            } else {
                view.setStatus(I18n.tr("projects.status.workspace.not.found", selectedPath), true)
            }
        }
    }

    /** Открывает проект по пути (из меню Недавние проекты). */
    private fun openProjectFromPath(
        path: String,
        stage: Stage,
    ) {
        val projectPath = Path.of(path)
        if (Files.exists(projectPath)) {
            openProjectWithTree(projectPath)
            logger.info("Opened project from recent: $path")
        } else {
            logger.warn("Recent project path does not exist: $path")
            view.setStatus(I18n.tr("projects.status.workspace.not.found", projectPath), true)
        }
    }

    /** Закрывает текущий проект и очищает UI. */
    private fun closeProjectForTree() {
        currentProjectPath = null
        view.currentProjectPath = null
        view.setFileTreeEmpty()
        view.clearEditor()
    }

    /** Открывает проект и загружает дерево файлов. */
    private fun openProjectWithTree(projectPath: Path) {
        // Закрываем текущий проект если открыт
        closeProjectForTree()

        // Сохраняем как последний проект
        controller.openProject(projectPath)
        currentProjectPath = projectPath

        // Устанавливаем текущий проект в view для активации кнопок
        view.currentProjectPath = projectPath

        // Загружаем дерево файлов
        val tree = ProjectFileTree.buildTree(projectPath)
        view.setFileTree(tree)

        // Пытаемся открыть project.cfproj в редакторе
        val projectFile = projectPath.resolve("${projectPath.fileName}.cfproj")
        if (Files.exists(projectFile)) {
            view.openFile(projectFile)
        } else {
            view.setStatus("Project opened: ${projectPath.fileName}")
        }
    }

    /** Открывает модуль для текущего проекта как новое окно. */
    private fun openModule(moduleName: String) {
        val projectPath = currentProjectPath
        if (projectPath == null) {
            view.setStatus(I18n.tr("projects.select.first"), true)
            return
        }

        logger.info("Launching module '$moduleName' for project at $projectPath")

        // Создаём новое окно модуля в том же JavaFX приложении
        var moduleStage: Stage = Stage()
        when (moduleName) {
            "bom" -> {
                val bomWindow = BomWindow()
                bomWindow.openProject(projectPath)
                moduleStage = bomWindow.getStage()
            }
            "nets" -> {
                val netWindow = NetWindow()
                netWindow.openProject(projectPath)
                moduleStage = netWindow.getStage()
            }
            "components" -> {
                val compWindow = ComponentsWindow()
                compWindow.openProject(projectPath)
                moduleStage = compWindow.getStage()
            }
            "schematic" -> {
                val schematicWindow = SchematicWindow()
                schematicWindow.openProject(projectPath)
                moduleStage = schematicWindow.getStage()
            }
            "footprint" -> {
                val footprintWindow = FootprintWindow()
                footprintWindow.openProject(projectPath)
                moduleStage = footprintWindow.getStage()
            }
        }
        moduleStage.title = "${projectPath.fileName} — $moduleName"

        // Сохраняем ссылку на окно, чтобы GC не собрал его
        moduleWindows.add(moduleStage)

        moduleStage.show()
    }

    /** Экспортирует текущий проект в KiCAD формат. */
    private fun exportToKiCad() {
        val projectPath =
            currentProjectPath ?: run {
                view.setStatus(I18n.tr("projects.select.first"), true)
                return
            }

        // Показать диалог выбора файлов
        val options = KiCadExportDialog.showAndChoose(parentWindow = null) ?: return

        // Валидация: хотя бы один файл должен быть выбран
        if (!options.exportPro && !options.exportPcb && !options.exportNet) {
            view.setStatus(I18n.tr("kicad.export.no.files.selected"), true)
            return
        }

        val task =
            object : javafx.concurrent.Task<ExportResult>() {
                override fun call(): ExportResult {
                    val project = ProjectRepository.load(projectPath.resolve("project.cfproj"))
                    val paths = ProjectPaths(projectPath, project.machineName)
                    return KiCadExportRepository.export(paths, project.name, options)
                }

                override fun succeeded() {
                    val result = value
                    val exportedFiles = listOfNotNull(result.proPath, result.pcbPath, result.netPath).size
                    view.setStatus(
                        "KiCAD export: $exportedFiles files (${result.componentCount} components)",
                    )
                    if (result.warnings.isNotEmpty()) {
                        logger.warn("KiCAD export warnings: ${result.warnings.joinToString("; ")}")
                    }
                    // Открыть .net если выбран и существует
                    if (options.exportNet && result.netPath != null) {
                        view.openFile(result.netPath)
                    }
                }

                override fun failed() {
                    view.setStatus("KiCAD export failed: ${exception?.message}", true)
                    logger.error("KiCAD export failed", exception)
                }
            }

        executor.submit(task)
    }

    override fun stop() {
        logger.info("CircuitForge shutting down")
        // Принудительно сохраняем настройки при закрытии
        SettingsStore.save(SettingsStore.load())
    }
}

/**
 * Top-level main() for the CircuitForge application.
 */
fun main() {
    Application.launch(MainApp::class.java)
}
