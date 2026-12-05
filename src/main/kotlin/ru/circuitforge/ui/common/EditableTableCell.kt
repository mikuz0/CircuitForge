package ru.circuitforge.ui.common

import javafx.scene.control.TableCell
import javafx.scene.control.TableColumn
import javafx.scene.control.TextField
import javafx.util.Callback

/**
 * Создаёт cell factory для редактируемых текстовых колонок TableView.
 * Коммит происходит при Enter или потере фокуса.
 */
fun <T> TableColumn<T, String>.setupEditableCell() {
    this.cellFactory =
        Callback { _ ->
            object : TableCell<T, String>() {
                private val textField = TextField()

                init {
                    textField.setOnAction { commitEdit(textField.text) }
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
}
