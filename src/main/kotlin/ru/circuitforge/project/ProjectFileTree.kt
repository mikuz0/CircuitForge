package ru.circuitforge.project

import javafx.scene.control.TreeItem
import javafx.scene.control.TreeView
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Утилита для сканирования директории проекта и построения TreeView.
 */
object ProjectFileTree {
    private val logger = LoggerFactory.getLogger(ProjectFileTree::class.java)

    /**
     * Сканирует директорию проекта и строит TreeView с файлами.
     */
    fun buildTree(projectDir: Path): TreeView<ProjectFileInfo> {
        val root = TreeItem(ProjectFileInfo(projectDir, projectDir.fileName.toString(), FileType.DIRECTORY))
        root.isExpanded = true
        scanDirectory(projectDir, root)
        return TreeView(root)
    }

    private fun scanDirectory(
        dir: Path,
        parentTreeItem: TreeItem<ProjectFileInfo>,
    ) {
        try {
            if (!Files.isDirectory(dir)) return

            Files.list(dir).use { stream ->
                stream
                    .filter { path ->
                        val name = path.fileName.toString()
                        name != "." && name != ".." && !name.startsWith(".")
                    }
                    .sorted { a, b -> a.fileName.toString().compareTo(b.fileName.toString(), ignoreCase = true) }
                    .forEach { path ->
                        val fileType =
                            when {
                                Files.isDirectory(path) -> FileType.DIRECTORY
                                path.toString().endsWith(".cfproj") -> FileType.PROJECT
                                path.toString().endsWith(".json") -> FileType.JSON
                                path.toString().endsWith(".cfcomp") -> FileType.CFCOMP
                                else -> FileType.FILE
                            }

                        val treeItem = TreeItem(ProjectFileInfo(path, path.fileName.toString(), fileType))
                        parentTreeItem.children.add(treeItem)

                        // Рекурсивно сканируем директории
                        if (Files.isDirectory(path)) {
                            treeItem.isExpanded = true
                            scanDirectory(path, treeItem)
                        }
                    }
            }
        } catch (e: Exception) {
            logger.error("Failed to scan directory: $dir", e)
        }
    }
}
