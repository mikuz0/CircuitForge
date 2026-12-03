package ru.circuitforge.ui.footprint

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Метаданные, извлечённые из KiCAD footprint файла.
 */
data class FootprintItem(
    val fileName: String, // e.g., "Resistor_SMD:R_0805"
    val packageName: String, // e.g., "R_0805"
    val description: String, // from DESCRIPTION line
    val reference: String, // from FPTEXT ref
    val value: String, // from FPTEXT value
    val footprintPath: Path, // full path to .kicad_mod file
    val widthMm: Double = 0.0, // computed from bounding box
    val heightMm: Double = 0.0, // computed from bounding box
)

/**
 * Парсер KiCAD .kicad_mod footprint файлов.
 * Извлекает метаданные и размеры корпуса.
 * Поддерживает форматы KiCAD 6-9 и KiCAD 10+.
 */
class FootprintParser {
    private val logger = LoggerFactory.getLogger(FootprintParser::class.java)

    /**
     * Парсит один .kicad_mod файл и возвращает FootprintItem.
     */
    fun parse(path: Path): FootprintItem? {
        return try {
            val content = Files.readString(path)

            // Извлекаем имя footprint из первой строки: (footprint "Name" ...)
            val nameMatch = Regex("""\(footprint\s+"([^"]+)""").find(content)
            val fileName = nameMatch?.groupValues?.get(1) ?: path.fileName.toString().removeSuffix(".kicad_mod")
            val packageName = fileName

            // Извлекаем DESCRIPTION (KiCAD 6-9) или descr (KiCAD 10+)
            val descMatch = Regex("""(?:DESCRIPTION|descr)\s+"([^"]+)""").find(content)
            val description = descMatch?.groupValues?.get(1) ?: packageName

            // Извлекаем reference и value
            // KiCAD 10+: fp_text reference "A**" (at ...)
            // KiCAD 6-9: FPTEXT ref A** (at ...)
            val refMatch = Regex("""(?:fp_text\s+reference|FPTEXT\s+ref)\s+"?([^"\s)]+)""").find(content)
            val reference = refMatch?.groupValues?.get(1) ?: ""

            val valMatch = Regex("""(?:fp_text\s+value|FPTEXT\s+value)\s+"?([^"\s)]+)""").find(content)
            val value = valMatch?.groupValues?.get(1) ?: ""

            // Вычисляем bounding box из позиций пинов и drawing-элементов
            val bbox = computeBoundingBox(content)

            FootprintItem(
                fileName = fileName,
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

        // Извлекаем позиции пинов: pad "name" type ... (at x y)
        // KiCAD 10+: pad "3V3" thru_hole oval (at 35.56 -2.54)
        // KiCAD 6-9: PAD 1 oval (at 10 20)
        val padRegex = Regex("""(?:pad|PAD)\s+"?[\w]*"?\s+\S+\s+\S*\s+\(at\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""")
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
