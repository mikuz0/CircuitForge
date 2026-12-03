package ru.circuitforge.ui.footprint

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Метаданные, извлечённые из KiCAD footprint файла.
 */
data class FootprintItem(
    val fileName: String,          // e.g., "Resistor_SMD:R_0805"
    val packageName: String,       // e.g., "R_0805"
    val description: String,       // from DESCRIPTION line
    val reference: String,         // from FPTEXT ref
    val value: String,             // from FPTEXT value
    val footprintPath: Path,       // full path to .kicad_mod file
    val widthMm: Double = 0.0,     // computed from bounding box
    val heightMm: Double = 0.0,    // computed from bounding box
)

/**
 * Парсер KiCAD .kicad_mod footprint файлов.
 * Извлекает метаданные и размеры корпуса.
 */
class FootprintParser {
    private val logger = LoggerFactory.getLogger(FootprintParser::class.java)

    /**
     * Парсит один .kicad_mod файл и возвращает FootprintItem.
     */
    fun parse(path: Path): FootprintItem? {
        return try {
            val content = Files.readString(path)
            // Извлекаем PACKAGE атрибут
            val packageMatch = Regex("""PROPERTY\s+"Footprint"\s+"([^"]+)""").find(content)
            val packageName = packageMatch?.groupValues?.get(1)
                ?: path.fileName.toString().removeSuffix(".kicad_mod")

            // Извлекаем DESCRIPTION
            val descMatch = Regex("""DESCRIPTION\s+"([^"]+)""").find(content)
            val description = descMatch?.groupValues?.get(1) ?: packageName

            // Извлекаем reference и value
            val refMatch = Regex("""FPTEXT\s+ref\s+(\S+)""").find(content)
            val reference = refMatch?.groupValues?.get(1) ?: ""

            val valMatch = Regex("""FPTEXT\s+value\s+(\S+)""").find(content)
            val value = valMatch?.groupValues?.get(1) ?: ""

            // Вычисляем bounding box из позиций пинов и drawing-элементов
            val bbox = computeBoundingBox(content)

            FootprintItem(
                fileName = path.fileName.toString().removeSuffix(".kicad_mod"),
                packageName = packageName,
                description = description,
                reference = reference,
                value = value,
                footprintPath = path,
                widthMm = bbox.width,
                heightMm = bbox.height,
            )
        } catch (e: Exception) {
            logger.warn("Failed to parse footprint: $path — ${e.message}")
            null
        }
    }

    /**
     * Сканирует .pretty директорию и возвращает все распарсенные footprints.
     */
    fun scanDirectory(dir: Path): List<FootprintItem> {
        val items = mutableListOf<FootprintItem>()
        try {
            if (!Files.exists(dir) || !Files.isDirectory(dir)) {
                logger.warn("Directory does not exist or is not a directory: $dir")
                return items
            }

            Files.list(dir).use { stream ->
                stream
                    .filter { it.toString().endsWith(".kicad_mod") }
                    .sorted()
                    .forEach { path ->
                        parse(path)?.let { items.add(it) }
                    }
            }
        } catch (e: Exception) {
            logger.error("Failed to scan directory: $dir", e)
        }
        return items
    }

    /**
     * Вычисляет bounding box из позиций пинов и drawing-элементов.
     * Координаты KiCAD — в миллиметрах.
     */
    private fun computeBoundingBox(content: String): BoundingBox {
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE

        // Извлекаем позиции пинов: PAD <num> ... (at x y)
        val padRegex = Regex("""PAD\s+\d+\s+\S+\s+\S+\s+\(at\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""")
        padRegex.findAll(content).forEach { match ->
            val x = match.groupValues[1].toDouble()
            val y = match.groupValues[2].toDouble()
            minX = minOf(minX, x)
            minY = minOf(minY, y)
            maxX = maxOf(maxX, x)
            maxY = maxOf(maxY, y)
        }

        // Извлекаем координаты drawing-элементов (линии, круги, дуги)
        val coordRegex = Regex("""\((?:start|end|center|mid)\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""")
        coordRegex.findAll(content).forEach { match ->
            val x = match.groupValues[1].toDouble()
            val y = match.groupValues[2].toDouble()
            minX = minOf(minX, x)
            minY = minOf(minY, y)
            maxX = maxOf(maxX, x)
            maxY = maxOf(maxY, y)
        }

        return if (minX == Double.MAX_VALUE) {
            BoundingBox(0.0, 0.0, 0.0, 0.0)
        } else {
            BoundingBox(minX, minY, maxX - minX, maxY - minY)
        }
    }

    private data class BoundingBox(
        val minX: Double,
        val minY: Double,
        val width: Double,
        val height: Double,
    )
}
