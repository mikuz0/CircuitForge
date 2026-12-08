package ru.circuitforge.project

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Результат экспорта в KiCAD.
 */
data class ExportResult(
    val pcbPath: Path?,
    val proPath: Path?,
    val netPath: Path?,
    val warnings: List<String>,
    val componentCount: Int,
)

/**
 * Модуль KiCAD для экспорта.
 */
data class KiCadModule(
    val refDes: String,
    val footprint: String,
    val x: Double,
    val y: Double,
    val rotation: Double,
    val value: String,
    val description: String,
    val tags: String,
    val padCount: Int,
    val padType: String,
    // "smd" или "through_hole"
    val ports: List<Port>,
)

/**
 * Репозиторий для экспорта проекта в формат KiCAD.
 * Генерирует .kicad_pro (JSON) и .kicad_pcb (текстовый формат KiCAD 10).
 */
object KiCadExportRepository {
    private const val layerIdxFcu = 0
    private const val layerIdxBcu = 31

    private val logger = LoggerFactory.getLogger(KiCadExportRepository::class.java)

    /**
     * Экспортирует проект в KiCAD формат.
     *
     * @param paths пути к файлам проекта
     * @param projectName имя проекта (для .kicad_pro)
     * @param options выбор файлов для экспорта
     * @result результат экспорта с путями и предупреждениями
     */
    fun export(
        paths: ProjectPaths,
        projectName: String,
        options: ru.circuitforge.ui.projects.KiCadExportDialog.ExportOptions,
    ): ExportResult {
        val exportsDir = paths.exportsDir
        Files.createDirectories(exportsDir)

        // Загружаем все данные проекта
        val bomDoc = BomRepository.load(paths)
        val netDoc = NetRepository.load(paths)
        val schematicDoc = SchematicRepository.load(paths)

        // Строим маппинг componentId -> Component
        val componentById = mutableMapOf<String, Component>()
        bomDoc.items.forEach { item ->
            ComponentRepository.loadComponentById(paths.projectDir, item.componentId)
                ?.also { componentById[item.componentId] = it }
        }

        // Строим маппинг bomnetId -> SchematicNode для координат
        val placementByBomnetId = schematicDoc.nodes.associate { it.bomnetId to it }

        // Предупреждения и собранные модули
        val warnings = mutableListOf<String>()
        val exportedModules = mutableListOf<KiCadModule>()

        // Обрабатываем каждый BOM-элемент
        bomDoc.items.forEach { item ->
            if (item.kicadFootprint.isNullOrEmpty()) {
                warnings.add(
                    "BOM item #${item.number} (${item.componentId}) has no KiCAD footprint assigned",
                )
                return@forEach
            }

            val comp = componentById[item.componentId] ?: return@forEach
            val placement = placementByBomnetId[item.bomnetId]

            // Конвертируем координаты из schematic units в мм (делим на 10)
            val (x, y, rotation) =
                placement?.let {
                    Triple(it.x / 10.0, it.y / 10.0, it.rotation)
                } ?: Triple(0.0, 0.0, 0.0)

            // Количество пинов из портов компонента
            val padCount = comp.ports.size

            // Тип пинов: SMD для <=2 пинов, through-hole для >2
            val padType = if (padCount <= 2) "smd" else "through_hole"

            // Значение из свойств компонента
            val value =
                comp.mainProperties.firstOrNull { it.key == "package" }?.value
                    ?: comp.mainProperties.firstOrNull { it.key == "value" }?.value
                    ?: comp.description

            // Референс: refDes или "UNK" если пустой
            val refDes = comp.refDes.takeIf { it.isNotBlank() } ?: "UNK"

            exportedModules.add(
                KiCadModule(
                    refDes = refDes,
                    footprint = item.kicadFootprint,
                    x = x,
                    y = y,
                    rotation = rotation,
                    value = value,
                    description = comp.name,
                    tags = comp.componentClass,
                    padCount = padCount,
                    padType = padType,
                    ports = comp.ports,
                ),
            )
        }

        // Генерируем .kicad_pro
        val proPath =
            if (options.exportPro) {
                val path = exportsDir.resolve("$projectName.kicad_pro")

                writeKiCadPro(path, projectName, netDoc)
                path
            } else {
                null
            }

        // Генерируем .kicad_pcb
        val pcbPath =
            if (options.exportPcb) {
                val path = exportsDir.resolve("$projectName.kicad_pcb")

                writeKiCadPcb(path, projectName, netDoc, exportedModules)
                path
            } else {
                null
            }

        // Генерируем .net (KiCAD netlist)
        val netPath =
            if (options.exportNet) {
                KiCadNetlistGenerator.generate(
                    paths,
                    projectName,
                    paths.projectDir.toString(),
                )
            } else {
                null
            }

        logger.info(
            "KiCAD export: ${exportedModules.size} modules, ${warnings.size} warnings -> $exportsDir",
        )
        return ExportResult(pcbPath, proPath, netPath, warnings, exportedModules.size)
    }

    /**
     * Генерирует .kicad_pro файл (JSON формат).
     */
    private fun writeKiCadPro(
        path: Path,
        projectName: String,
        netDoc: NetDocument,
    ) {
        val json =
            Json {
                prettyPrint = true
                ignoreUnknownKeys = true
            }
        val proData =
            buildJsonObject {
                put("title", projectName)
                put("general", buildJsonObject { put("legacy_gerbers", false) })
                put("board_types", JsonArray(emptyList()))
                put(
                    "design_settings",
                    buildJsonObject {
                        put(
                            "defaults",
                            buildJsonObject {
                                put("trace_width", "0.8")
                                put(
                                    "pcb_text_styles",
                                    buildJsonObject {
                                        put(
                                            "reference",
                                            buildJsonObject {
                                                put("layer", "F.SilkS")
                                                put(
                                                    "size",
                                                    buildJsonObject {
                                                        put("w", "0.4")
                                                        put("h", "0.5")
                                                    },
                                                )
                                            },
                                        )
                                        put(
                                            "value",
                                            buildJsonObject {
                                                put("layer", "F.Fab")
                                                put(
                                                    "size",
                                                    buildJsonObject {
                                                        put("w", "0.4")
                                                        put("h", "0.5")
                                                    },
                                                )
                                            },
                                        )
                                    },
                                )
                            },
                        )
                        put(
                            "layers",
                            buildJsonArray {
                                add(
                                    buildJsonObject {
                                        put("num", 0)
                                        put("type", "standard")
                                        put("name", "F.Cu")
                                    },
                                )
                                add(
                                    buildJsonObject {
                                        put("num", 31)
                                        put("type", "standard")
                                        put("name", "B.Cu")
                                    },
                                )
                            },
                        )
                    },
                )
                put(
                    "net_class_settings",
                    buildJsonObject {
                        put(
                            "classes",
                            JsonArray(
                                listOf(
                                    buildJsonObject {
                                        put("name", "default")
                                        put(
                                            "constraints",
                                            buildJsonObject {
                                                put(
                                                    "gap",
                                                    buildJsonObject { put("min", "0.16") },
                                                )
                                                put(
                                                    "width",
                                                    buildJsonObject { put("min", "0.2") },
                                                )
                                            },
                                        )
                                    },
                                ),
                            ),
                        )
                    },
                )
            }
        Files.writeString(path, json.encodeToString(proData))
    }

    /**
     * Генерирует .kicad_pcb файл (текстовый формат KiCAD 10).
     * Включает модули (компоненты), сети, outline и зоны.
     */
    private fun writeKiCadPcb(
        path: Path,
        projectName: String,
        netDoc: NetDocument,
        modules: List<KiCadModule>,
    ) {
        val writer = path.toFile().bufferedWriter()
        try {
            writer.write("(kicad_pcb\n")
            writer.write("    (version 20241021)\n")
            writer.write("    (generator \"circuitforge\")\n\n")

            // General
            writer.write("    (general\n")
            writer.write("        (thickness 1.6)\n")
            writer.write("        (legacy_teardrops no)\n")
            writer.write("    )\n")
            writer.write("    (paper \"A4\")\n\n")

            // Layers - KiCAD 10 format (все стандартные слои 0-31)
            writer.write("    (layers\n")
            writer.write("        (0 \"F.Cu\" signal)\n")
            writer.write("        (1 \"F.Adhes\" user \"F.Adhesive\")\n")
            writer.write("        (2 \"B.Adhes\" user \"B.Adhesive\")\n")
            writer.write("        (3 \"F.Paste\" user)\n")
            writer.write("        (4 \"B.Paste\" user)\n")
            writer.write("        (5 \"F.SilkS\" user \"F.Silkscreen\")\n")
            writer.write("        (6 \"B.SilkS\" user \"B.Silkscreen\")\n")
            writer.write("        (7 \"F.Mask\" user)\n")
            writer.write("        (8 \"B.Mask\" user)\n")
            writer.write("        (9 \"Dwgs.User\" user \"User.Drawings\")\n")
            writer.write("        (10 \"Cmts.User\" user \"User.Comments\")\n")
            writer.write("        (11 \"Eco1.User\" user \"User.Eco1\")\n")
            writer.write("        (12 \"Eco2.User\" user \"User.Eco2\")\n")
            writer.write("        (13 \"Edge.Cuts\" user)\n")
            writer.write("        (14 \"Margin\" user)\n")
            writer.write("        (15 \"F.CrtYd\" user \"F.Courtyard\")\n")
            writer.write("        (16 \"B.CrtYd\" user \"B.Courtyard\")\n")
            writer.write("        (17 \"F.Fab\" user)\n")
            writer.write("        (18 \"B.Fab\" user)\n")
            writer.write("        (19 \"User.1\" user)\n")
            writer.write("        (20 \"User.2\" user)\n")
            writer.write("        (21 \"User.3\" user)\n")
            writer.write("        (22 \"User.4\" user)\n")
            writer.write("        (23 \"User.5\" user)\n")
            writer.write("        (24 \"User.6\" user)\n")
            writer.write("        (25 \"User.7\" user)\n")
            writer.write("        (26 \"User.8\" user)\n")
            writer.write("        (27 \"User.9\" user)\n")
            writer.write("        (28 \"Dwgs.User\" user \"User.Drawings\")\n")
            writer.write("        (29 \"Cmts.User\" user \"User.Comments\")\n")
            writer.write("        (30 \"User.10\" user)\n")
            writer.write("        (31 \"B.Cu\" signal)\n")
            writer.write("    )\n\n")

            // Setup
            writer.write("    (setup\n")
            writer.write("        (pad_to_mask_clearance 0)\n")
            writer.write("        (solder_mask_min_width 0.25)\n")
            writer.write("        (layer_range (0 31))\n")
            writer.write("    )\n\n")

            // Nets - KiCAD 10 PCB format (только net code + name)
            writer.write("    (nets\n")
            writer.write("        (net 0 \"\")\n")
            netDoc.nets.withIndex().forEach { (i, net) ->
                val netCode = i + 1
                writer.write("        (net $netCode \"${escapeKiCadString(net.name)}\")\n")
            }
            writer.write("    )\n\n")

            // Board outline - gr_line entries
            writer.write("    (graphic lines\n")
            writer.write("        (gr_line (start 0 0) (end 210 0) (layer \"Edge.Cuts\") (width 0.15))\n")
            writer.write("        (gr_line (start 210 0) (end 210 297) (layer \"Edge.Cuts\") (width 0.15))\n")
            writer.write("        (gr_line (start 210 297) (end 0 297) (layer \"Edge.Cuts\") (width 0.15))\n")
            writer.write("        (gr_line (start 0 297) (end 0 0) (layer \"Edge.Cuts\") (width 0.15))\n")
            writer.write("    )\n\n")

            // Modules (компоненты)
            modules.forEach { module ->
                writeKiCadModule(writer, module)
            }

            // Zones (copper pours) - только если есть модули
            if (modules.isNotEmpty()) {
                for (layerName in listOf("F.Cu", "B.Cu")) {
                    writer.write("    (zone layer $layerName (net 0) (net_class \"Default\") (always_refill)\n")
                    writer.write("        (hatch edge 0.3\n")
                    writer.write("            (connect_pads (clearance 0.5))\n")
                    writer.write("            (fill (mode sg) (thermal_gap 0.5) (thermal_bridge_width 0.3))\n")
                    writer.write("        )\n")
                    writer.write("        (polygon\n")
                    writer.write("            (pts\n")
                    writer.write("                (xy 0 0)\n")
                    writer.write("                (xy 210 0)\n")
                    writer.write("                (xy 210 297)\n")
                    writer.write("                (xy 0 297)\n")
                    writer.write("            )\n")
                    writer.write("        )\n")
                    writer.write("    )\n\n")
                }
            }

            writer.write(")\n")
        } finally {
            writer.close()
        }
    }

    /**
     * Генерирует один модуль (компонент) в формате KiCAD.
     */
    private fun writeKiCadModule(
        writer: java.io.BufferedWriter,
        module: KiCadModule,
    ) {
        val refDes = escapeKiCadString(module.refDes)
        val footprint = escapeKiCadString(module.footprint)
        val value = escapeKiCadString(module.value)
        val x = module.x.toInt()
        val y = module.y.toInt()
        val rot = module.rotation.toInt()

        writer.write("    (module \"$footprint\" (layer \"F.Cu\") (at $x $y) (tedit 60000000)\n")
        writer.write("        (fp_text reference \"$refDes\" (at 0 0) (layer \"F.SilkS\")\n")
        writer.write("            (effects (font (size 1 1) (thickness 0.15)))\n")
        writer.write("        )\n")
        writer.write("        (fp_text value \"$value\" (at 0 2) (layer \"F.Fab\")\n")
        writer.write("            (effects (font (size 1 1) (thickness 0.15)))\n")
        writer.write("        )\n")

        // Pads - создаём по количеству портов
        module.ports.forEachIndexed { index, port ->
            val pinNum = port.pinNumber.takeIf { it.isNotBlank() } ?: (index + 1).toString()
            // Позиции пинов генерируются на основе footprint, здесь указываем только номер и тип
            writer.write("        (pad \"$pinNum\" ${module.padType} rect (at 0 0) (size 1 1)\n")
            writer.write("            (layers \"F.Cu\" \"F.Paste\" \"F.Mask\")\n")
            writer.write("        )\n")
        }

        writer.write("    )\n\n")
    }

    // writeKiCadModule removed — modules are created via Load Netlist in KiCAD

    /**
     * Экранирует специальные символы для KiCAD строковых литералов.
     */
    private fun escapeKiCadString(s: String): String {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
    }
}
