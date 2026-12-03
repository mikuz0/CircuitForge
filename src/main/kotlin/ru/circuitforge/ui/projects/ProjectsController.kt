package ru.circuitforge.ui.projects

import javafx.concurrent.Task
import org.slf4j.LoggerFactory
import ru.circuitforge.app.Settings
import ru.circuitforge.app.SettingsStore
import ru.circuitforge.i18n.I18n
import ru.circuitforge.project.ProjectRepository
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors

/**
 * Контроллер Менеджера проектов.
 * Выполняет I/O операции в фоновых потоках через Task.
 */
class ProjectsController(private val view: ProjectsView) {
    private val logger = LoggerFactory.getLogger(ProjectsController::class.java)
    private val executor =
        Executors.newFixedThreadPool(2) { r ->
            Thread(r, "project-io").apply { isDaemon = true }
        }

    /** Создаёт новый проект с указанным именем в указанном workspace. */
    fun createNewProject(
        name: String,
        workspacePath: Path,
    ) {
        if (name.isBlank()) {
            view.setStatus(I18n.tr("projects.status.name.blank"), true)
            return
        }

        if (!Files.exists(workspacePath)) {
            view.setStatus(I18n.tr("projects.status.workspace.not.found", workspacePath), true)
            return
        }

        val task =
            object : Task<Unit>() {
                override fun call() {
                    ProjectRepository.create(name, workspacePath)
                }
            }

        task.setOnSucceeded {
            view.setStatus(I18n.tr("projects.status.created", name))
        }

        task.setOnFailed {
            val errorMsg = task.exception?.message ?: ""
            view.setStatus(I18n.tr("projects.status.create.failed", errorMsg), true)
            logger.error("Failed to create project '$name'", task.exception)
        }

        executor.submit(task)
    }

    /** Добавляет проект в список недавних. */
    fun addRecentProject(path: String) {
        val settings = SettingsStore.load()
        // Удаляем дубликаты и добавляем в начало списка (последний добавленный — первый в меню)
        val recent = (settings.recentProjects - path).let { (it + path).distinct().take(5) }
        SettingsStore.save(settings.copy(recentProjects = recent))
    }

    /** Возвращает список недавних проектов. */
    fun getRecentProjects(): List<String> = SettingsStore.load().recentProjects

    /** Возвращает путь к последнему открытому проекту. */
    fun getLastProject(): String? = SettingsStore.load().lastProject

    /** Открывает проект и запоминает его как последний. */
    fun openProject(projectPath: Path) {
        val settings = SettingsStore.load()

        // Обновляем lastProject и recentProjects в одной операции
        val recentPath = projectPath.toString()
        val filteredRecent = settings.recentProjects - recentPath
        val newRecent = (filteredRecent + recentPath).distinct().take(5)
        var newSettings =
            Settings(
                workspace = settings.workspace,
                locale = settings.locale,
                lastProject = recentPath,
                recentProjects = newRecent,
                kicadLibraryPaths = settings.kicadLibraryPaths,
            )

        // Сохраняем workspace если не сохранён
        val workspace = projectPath.parent
        if (Files.exists(workspace) && settings.workspace == null) {
            newSettings = newSettings.copy(workspace = workspace.toString())
        }

        SettingsStore.save(newSettings)
        logger.info("Project opened and saved: $recentPath, recentProjects: $newRecent")
    }

    /** Применяет настройки из диалога. */
    fun applySettings(result: SettingsDialog.SettingsResult) {
        val settings = SettingsStore.load()
        val newSettings =
            settings.copy(
                workspace = result.workspace,
                locale = result.locale.name,
                kicadLibraryPaths = result.kicadLibraryPaths,
            )
        SettingsStore.save(newSettings)

        // Если изменился язык — перезагружаем
        if (result.locale != settings.getLocale()) {
            I18n.load(result.locale)
            view.rebuildScene()
        }

        view.setStatus(I18n.tr("projects.status.settings.saved"))
    }
}
