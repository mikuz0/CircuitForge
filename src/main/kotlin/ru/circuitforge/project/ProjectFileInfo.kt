package ru.circuitforge.project

import java.nio.file.Path

/**
 * Информация о файле/папке проекта для отображения в дереве.
 */
data class ProjectFileInfo(
    val path: Path?,
    val name: String,
    val fileType: FileType,
)

/** Тип файла для определения иконки и поведения. */
enum class FileType {
    DIRECTORY,
    PROJECT,
    JSON,
    CFCOMP,
    FILE,
}
