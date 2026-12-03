package ru.circuitforge.ui.projects

import javafx.collections.FXCollections
import javafx.collections.ObservableList
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.layout.*
import javafx.stage.Modality
import javafx.stage.Stage
import ru.circuitforge.i18n.I18n

/**
 * Диалог настроек приложения.
 * Позволяет настроить рабочую область, язык и пути к библиотекам KiCAD.
 */
class SettingsDialog {
    data class SettingsResult(
        val workspace: String?,
        val locale: I18n.LocaleType,
        val kicadLibraryPaths: List<String>,
        val newProjectName: String? = null,
    )

    companion object {
        /**
         * Показывает модальное окно настроек и возвращает результат.
         * @param parentWindow родительское окно для модальности (nullable)
         * @param initialWorkspace начальный путь рабочей области
         * @param initialLocale начальный язык
         * @param initialKicadPaths начальные пути к библиотекам KiCAD
         * @return SettingsResult при OK, null при Cancel
         */
        fun showAndEdit(
            parentWindow: javafx.stage.Window?,
            initialWorkspace: String?,
            initialLocale: I18n.LocaleType,
            initialKicadPaths: List<String>,
        ): SettingsResult? {
            val stage =
                Stage().apply {
                    parentWindow?.let { initOwner(it) }
                    initModality(Modality.WINDOW_MODAL)
                }

            // Поля настроек
            val workspaceField =
                TextField(initialWorkspace ?: "").apply {
                    isEditable = false
                    maxWidth = Double.MAX_VALUE
                }
            val chooseWorkspaceBtn =
                Button(I18n.tr("settings.workspace.choose") ?: "Choose...")

            val localeComboBox =
                ComboBox<I18n.LocaleType>().apply {
                    items.setAll(I18n.LocaleType.values().toList())
                    value = initialLocale
                    minWidth = 150.0
                }

            val kicadPathsList: ObservableList<String> = FXCollections.observableArrayList(initialKicadPaths)
            val kicadPathsListView =
                ListView(kicadPathsList).apply {
                    prefHeight = 150.0
                    minWidth = 300.0
                }
            val addKicadPathText = I18n.tr("settings.kicad.add") ?: "Add"
            val removeKicadPathText = I18n.tr("settings.kicad.remove") ?: "Remove"
            val addKicadPathBtn = Button(addKicadPathText)
            val removeKicadPathBtn = Button(removeKicadPathText)

            // Поля создания проекта
            val newProjectNameField =
                TextField().apply {
                    minWidth = 200.0
                }
            val createProjectText = "Create"
            val createProjectBtn = Button(createProjectText)

            // Обработчики
            var result: SettingsResult? = null

            chooseWorkspaceBtn.setOnAction {
                val chooser = javafx.stage.DirectoryChooser()
                chooser.title = I18n.tr("settings.workspace.choose")
                val selectedDir = chooser.showDialog(stage)
                if (selectedDir != null) {
                    workspaceField.text = selectedDir.absolutePath
                }
            }

            addKicadPathBtn.setOnAction {
                val chooser = javafx.stage.DirectoryChooser()
                chooser.title = I18n.tr("settings.kicad.add")
                chooser.initialDirectory = java.io.File(System.getProperty("user.home"))
                val selectedDir = chooser.showDialog(stage)
                if (selectedDir != null) {
                    val path = selectedDir.absolutePath
                    if (!kicadPathsList.contains(path)) {
                        kicadPathsList.add(path)
                    }
                }
            }

            removeKicadPathBtn.setOnAction {
                val selected = kicadPathsListView.selectionModel.selectedItem
                if (selected != null) {
                    kicadPathsList.remove(selected)
                }
            }

            createProjectBtn.setOnAction {
                val projectName = newProjectNameField.text.trim()
                if (projectName.isNotBlank()) {
                    // Помечаем что нужно создать проект с таким именем
                    // Реальное создание произойдёт в MainApp после закрытия диалога
                    newProjectNameField.text = projectName
                }
            }

            // Кнопки OK/Cancel
            val okButton =
                Button(I18n.tr("settings.ok") ?: "OK")
                    .apply {
                        isDefaultButton = true
                    }
            val cancelButton =
                Button(I18n.tr("settings.cancel") ?: "Cancel")
                    .apply {
                        isCancelButton = true
                    }

            okButton.setOnAction {
                val projectName = newProjectNameField.text.trim().takeIf { it.isNotBlank() }
                result =
                    SettingsResult(
                        workspace = workspaceField.text.ifBlank { null },
                        locale = localeComboBox.value ?: I18n.LocaleType.EN,
                        kicadLibraryPaths = kicadPathsList.toList(),
                        newProjectName = projectName,
                    )
                stage.close()
            }

            cancelButton.setOnAction {
                stage.close()
            }

            // Сборка UI
            val buttonBar =
                HBox(10.0, okButton, cancelButton).apply {
                    alignment = Pos.CENTER_RIGHT
                    padding = Insets(10.0)
                }

            val kicadPathButtons =
                HBox(10.0, addKicadPathBtn, removeKicadPathBtn).apply {
                    alignment = Pos.CENTER_LEFT
                }

            val kicadSection =
                VBox(
                    10.0,
                    Label(I18n.tr("settings.kicad.libraries") ?: "KiCAD Library Paths:"),
                    kicadPathsListView,
                    kicadPathButtons,
                ).apply {
                    padding = Insets(5.0)
                    style = "-fx-background-color: white; -fx-border-color: #ccc; -fx-border-width: 1; -fx-border-radius: 3;"
                }

            val localeSection =
                HBox(
                    10.0,
                    Label(I18n.tr("settings.language") ?: "Language:"),
                    localeComboBox,
                ).apply {
                    alignment = Pos.CENTER_LEFT
                    padding = Insets(5.0)
                }

            val workspaceSection =
                VBox(
                    10.0,
                    Label(I18n.tr("settings.workspace") ?: "Workspace Directory:"),
                    HBox(10.0, workspaceField, chooseWorkspaceBtn).apply {
                        HBox.setHgrow(workspaceField, Priority.ALWAYS)
                    },
                ).apply {
                    padding = Insets(5.0)
                    style = "-fx-background-color: white; -fx-border-color: #ccc; -fx-border-width: 1; -fx-border-radius: 3;"
                }

            val newProjectSection =
                VBox(
                    10.0,
                    Label(I18n.tr("settings.new_project") ?: "New Project:"),
                    HBox(10.0, newProjectNameField, createProjectBtn).apply {
                        alignment = Pos.CENTER_LEFT
                        HBox.setHgrow(newProjectNameField, Priority.ALWAYS)
                    },
                ).apply {
                    padding = Insets(5.0)
                    style = "-fx-background-color: white; -fx-border-color: #ccc; -fx-border-width: 1; -fx-border-radius: 3;"
                }

            val content =
                VBox(
                    15.0,
                    workspaceSection,
                    localeSection,
                    newProjectSection,
                    kicadSection,
                ).apply {
                    padding = Insets(15.0)
                    style = "-fx-background-color: #fafafa;"
                }

            val root =
                VBox(0.0, content, buttonBar).apply {
                    style = "-fx-background-color: white;"
                }

            val scene = Scene(root, 450.0, 400.0)
            stage.scene = scene
            stage.title = I18n.tr("settings.title") ?: "Settings"
            stage.showAndWait()

            return result
        }
    }
}
