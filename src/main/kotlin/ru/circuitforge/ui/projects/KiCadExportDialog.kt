package ru.circuitforge.ui.projects

import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Scene
import javafx.scene.control.Button
import javafx.scene.control.CheckBox
import javafx.scene.layout.HBox
import javafx.scene.layout.Priority
import javafx.scene.layout.VBox
import javafx.stage.Modality
import javafx.stage.Stage
import ru.circuitforge.i18n.I18n

/**
 * Диалог экспорта в KiCAD с выбором файлов.
 * Позволяет пользователю выбрать, какие файлы генерировать.
 */
class KiCadExportDialog {
    data class ExportOptions(
        val exportPro: Boolean,
        val exportPcb: Boolean,
        val exportNet: Boolean,
    )

    companion object {
        /**
         * Показывает модальное окно выбора файлов для экспорта в KiCAD.
         * @param parentWindow родительское окно для модальности
         * @return ExportOptions при выборе, null при отмене
         */
        fun showAndChoose(parentWindow: javafx.stage.Window?): ExportOptions? {
            val stage = Stage()

            stage.apply {
                parentWindow?.let { initOwner(it) }
                initModality(Modality.WINDOW_MODAL)
            }

            // Чекбоксы для выбора файлов
            val checkPro = CheckBox(I18n.tr("kicad.export.file.pro"))

            checkPro.isSelected = true

            val checkPcb = CheckBox(I18n.tr("kicad.export.file.pcb"))

            checkPcb.isSelected = true

            val checkNet = CheckBox(I18n.tr("kicad.export.file.net"))

            checkNet.isSelected = true

            var result: ExportOptions? = null

            // Кнопки
            val exportButton = Button(I18n.tr("kicad.export.button.export"))

            exportButton.isDefaultButton = true

            val cancelButton = Button(I18n.tr("kicad.export.button.cancel"))

            cancelButton.isCancelButton = true

            exportButton.setOnAction {
                result =
                    ExportOptions(
                        exportPro = checkPro.isSelected,
                        exportPcb = checkPcb.isSelected,
                        exportNet = checkNet.isSelected,
                    )
                stage.close()
            }

            cancelButton.setOnAction {
                stage.close()
            }

            // UI
            val buttonBar =
                HBox(
                    10.0,
                    exportButton,
                    cancelButton,
                )

            buttonBar.alignment = Pos.CENTER_RIGHT
            buttonBar.padding = Insets(10.0)

            val checkboxes =
                VBox(
                    10.0,
                    checkPro,
                    checkPcb,
                    checkNet,
                )

            checkboxes.padding = Insets(15.0)
            checkboxes.style = "-fx-background-color: white;"
            VBox.setVgrow(checkPro, Priority.ALWAYS)
            VBox.setVgrow(checkPcb, Priority.ALWAYS)
            VBox.setVgrow(checkNet, Priority.ALWAYS)

            val content =
                VBox(
                    10.0,
                    checkboxes,
                )

            content.padding = Insets(15.0)
            content.style = "-fx-background-color: white;"

            val root =
                VBox(
                    0.0,
                    content,
                    buttonBar,
                )

            root.style = "-fx-background-color: white;"

            val scene = Scene(root, 450.0, 250.0)
            stage.scene = scene
            stage.title = I18n.tr("kicad.export.title")
            stage.showAndWait()

            return result
        }
    }
}
