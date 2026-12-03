package ru.circuitforge.ui.projects

import javafx.collections.FXCollections
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.layout.*
import javafx.stage.Modality
import javafx.stage.Stage
import ru.circuitforge.i18n.I18n
import ru.circuitforge.project.ProjectInfo
import ru.circuitforge.project.ProjectRepository
import java.nio.file.Path

/**
 * Диалог выбора проекта из списка.
 * Показывается при выборе Файл → Открыть проект.
 * Сканирует workspace и показывает список проектов.
 */
class ProjectSelectionDialog {
    data class SelectionResult(
        val projectPath: Path,
        val projectName: String,
    )

    companion object {
        /**
         * Показывает модальное окно со списком проектов из workspace и возвращает выбранный.
         * @param parentWindow родительское окно для модальности
         * @param workspacePath путь к workspace для сканирования
         * @return SelectionResult при выборе, null при отмене
         */
        fun showAndSelect(
            parentWindow: javafx.stage.Window?,
            workspacePath: Path,
        ): SelectionResult? {
            // Сканируем workspace на наличие проектов
            val projects =
                try {
                    ProjectRepository.scan(workspacePath)
                } catch (e: Exception) {
                    return null
                }

            if (projects.isEmpty()) {
                return null
            }

            val stage =
                Stage().apply {
                    parentWindow?.let { initOwner(it) }
                    initModality(Modality.WINDOW_MODAL)
                }

            val openButtonText = I18n.tr("project.selection.open")
            val cancelButtonText = I18n.tr("project.selection.cancel")

            // TableView с проектами
            val nameCol =
                TableColumn<ProjectInfo, String>(I18n.tr("project.selection.name")).apply {
                    setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.name) }
                    prefWidth = 200.0
                }
            val pathCol =
                TableColumn<ProjectInfo, String>(I18n.tr("project.selection.path")).apply {
                    setCellValueFactory { javafx.beans.property.SimpleStringProperty(it.value.path.toString()) }
                    prefWidth = 300.0
                }

            // Кнопки
            val openButton =
                Button(openButtonText)
                    .apply {
                        isDefaultButton = true
                        isDisable = true
                    }
            val cancelButton =
                Button(cancelButtonText)
                    .apply {
                        isCancelButton = true
                    }

            val projectTable =
                TableView<ProjectInfo>().apply {
                    columns.setAll(nameCol, pathCol)
                    items.setAll(FXCollections.observableArrayList(projects))
                    selectionModel.selectedItemProperty().addListener { _, _, new ->
                        openButton.isDisable = new == null
                    }
                    prefHeight = 250.0
                }

            var result: SelectionResult? = null

            openButton.setOnAction {
                val selected = projectTable.selectionModel.selectedItem
                if (selected != null) {
                    result =
                        SelectionResult(
                            projectPath = selected.path,
                            projectName = selected.name,
                        )
                    stage.close()
                }
            }

            cancelButton.setOnAction {
                stage.close()
            }

            // UI
            val buttonBar =
                HBox(10.0, openButton, cancelButton)
                    .apply {
                        alignment = Pos.CENTER_RIGHT
                        padding = Insets(10.0)
                    }

            val content =
                VBox(10.0, projectTable)
                    .apply {
                        padding = Insets(15.0)
                        style = "-fx-background-color: white;"
                    }

            val root =
                VBox(0.0, content, buttonBar)
                    .apply {
                        style = "-fx-background-color: white;"
                    }

            val scene = Scene(root, 550.0, 350.0)
            stage.scene = scene
            stage.title = I18n.tr("project.selection.title")
            stage.showAndWait()

            return result
        }
    }
}
