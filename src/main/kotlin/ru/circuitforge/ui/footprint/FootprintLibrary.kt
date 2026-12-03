package ru.circuitforge.ui.footprint

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Управляет сканированием KiCAD footprint-библиотек и кэшированием результатов.
 * Читает пути библиотек из Settings (SettingsStore.kicadLibraryPaths).
 *
 * Сканирует все .pretty директории в указанных путях и возвращает список FootprintItem.
 */
class FootprintLibrary {
    companion object {
        private val logger = LoggerFactory.getLogger(FootprintLibrary::class.java)

        /**
         * Сканирует все указанные пути KiCAD библиотек и возвращает все footprints.
         */
        fun scanAll(libraryPaths: List<String>): List<FootprintItem> {
            val allItems = mutableListOf<FootprintItem>()
            libraryPaths.forEach { pathStr ->
                val path = Path.of(pathStr)
                if (!Files.exists(path) || !Files.isDirectory(path)) {
                    logger.warn("KiCAD library path does not exist or is not a directory: $pathStr")
                    return@forEach
                }

                // Если путь заканчивается на .pretty — сканировать напрямую
                if (path.toString().endsWith(".pretty")) {
                    val items = FootprintParser().scanDirectory(path)
                    allItems.addAll(items)
                } else {
                    // Иначе рекурсивно найти все .pretty директории
                    try {
                        Files.walk(path).use { stream ->
                            stream
                                .filter { it.toString().endsWith(".pretty") }
                                .filter { Files.isDirectory(it) }
                                .sorted()
                                .forEach { prettyDir ->
                                    val items = FootprintParser().scanDirectory(prettyDir)
                                    allItems.addAll(items)
                                }
                        }
                    } catch (e: Exception) {
                        logger.error("Failed to scan library path: $pathStr", e)
                    }
                }
            }
            return allItems
        }

        /**
         * Фильтрует footprints по поисковому тексту (совпадение по name, description, package).
         */
        fun filterFootprints(
            footprints: List<FootprintItem>,
            searchText: String,
        ): List<FootprintItem> {
            if (searchText.isBlank()) return footprints
            val lower = searchText.lowercase()
            return footprints.filter { item ->
                item.fileName.lowercase().contains(lower) ||
                    item.description.lowercase().contains(lower) ||
                    item.packageName.lowercase().contains(lower)
            }
        }
    }
}
