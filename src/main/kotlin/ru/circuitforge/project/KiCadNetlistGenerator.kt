package ru.circuitforge.project

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Генератор KiCAD netlist в формате S-expression (.net).
 * Формат совместим с KiCAD 5-10.
 */
object KiCadNetlistGenerator {
    private val logger = LoggerFactory.getLogger(KiCadNetlistGenerator::class.java)

    /**
     * Генерирует KiCAD netlist файл.
     *
     * @param paths пути к файлам проекта
     * @param projectName имя проекта
     * @param projectNamePath путь к проекту (для design source)
     * @result путь к созданному файлу
     */
    fun generate(
        paths: ProjectPaths,
        projectName: String,
        projectNamePath: String,
    ): Path {
        val bomDoc = BomRepository.load(paths)
        val netDoc = NetRepository.load(paths)

        // Загружаем компоненты по UUID
        val componentById = mutableMapOf<String, Component>()
        bomDoc.items.forEach { item ->
            ComponentRepository.loadComponentById(paths.projectDir, item.componentId)
                ?.also { componentById[item.componentId] = it }
        }

        val outputFile = paths.exportsDir.resolve("$projectName.net")
        Files.createDirectories(outputFile.parent)
        val writer = outputFile.toFile().bufferedWriter()

        try {
            writer.write("(export (version D)\n")
            writer.write("  (design\n")
            writer.write("    (source \"$projectNamePath\")\n")
            writer.write("    (date \"\")\n")
            writer.write("    (tool \"CircuitForge\")\n")
            writer.write("  )\n\n")

            // Components
            writer.write("  (components\n")
            bomDoc.items.forEach { item ->
                val comp = componentById[item.componentId]
                if (comp != null) {
                    writeComponent(writer, item, comp)
                }
            }
            writer.write("  )\n\n")

            // Nets
            writer.write("  (nets\n")
            netDoc.nets.forEachIndexed { index, net ->
                writeNet(writer, index + 1, net)
            }
            writer.write("  )\n")
            writer.write(")\n")
        } finally {
            writer.close()
        }

        logger.info("KiCAD netlist generated: $outputFile")
        return outputFile
    }

    /**
     * Записывает один компонент в netlist.
     */
    private fun writeComponent(
        writer: java.io.BufferedWriter,
        item: BomItem,
        comp: Component,
    ) {
        val refDes = comp.refDes.takeIf { it.isNotBlank() } ?: "UNK"
        val footprint = item.kicadFootprint ?: ""

        writer.write("    (comp (ref $refDes)\n")
        writer.write("      (value \"${escapeNetString(comp.name)}\")\n")
        writer.write("      (footprint \"$footprint\")\n")
        writer.write("      (libsource (lib \"\") (part \"\") (description \"\"))\n")
        writer.write("      (sheetpath (names /) (tstamps /))\n")
        writer.write("      (tstamp \"\")\n")
        writer.write("    )\n")
    }

    /**
     * Записывает одну сеть в netlist.
     */
    private fun writeNet(
        writer: java.io.BufferedWriter,
        code: Int,
        net: Net,
    ) {
        writer.write("    (net (code $code) (name \"${escapeNetString(net.name)}\")\n")
        net.connections.forEach { conn ->
            writer.write("      (node (ref \"${escapeNetString(conn.refDes)}\") (pin \"${escapeNetString(conn.pinNumber)}\"))\n")
        }
        writer.write("    )\n")
    }

    /**
     * Экранирует строку для KiCAD netlist.
     */
    private fun escapeNetString(s: String): String {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
    }
}
