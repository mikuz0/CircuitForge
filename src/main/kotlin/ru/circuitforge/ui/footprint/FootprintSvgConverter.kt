package ru.circuitforge.ui.footprint

import org.slf4j.LoggerFactory
import java.nio.file.Files

/**
 * Конвертирует KiCAD .kicad_mod drawing-элементы в SVG-строку.
 * Результат передаётся в SvgParser (JSVG) для рендеринга в JavaFX.
 *
 * Координаты KiCAD (мм, центр в начале) → SVG (px, верх-левый угол).
 * Масштаб: 1mm = 3.78px (96 DPI).
 */
class FootprintSvgConverter {
    private val logger = LoggerFactory.getLogger(FootprintSvgConverter::class.java)

    companion object {
        private const val MM_TO_PX = 3.78
        private const val PADDING = 20.0
        private const val SVG_NS = "http://www.w3.org/2000/svg"
    }

    /**
     * Конвертирует .kicad_mod файл в SVG-строку.
     */
    fun convertToSvg(path: java.nio.file.Path): String {
        val content = Files.readString(path)
        val elements = parseDrawingElements(content)
        val bbox = computeSvgBoundingBox(elements)
        val svgWidth = (bbox.width + PADDING * 2).toInt().coerceAtLeast(50)
        val svgHeight = (bbox.height + PADDING * 2).toInt().coerceAtLeast(50)

        val svg = StringBuilder()
        svg.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        svg.appendLine(
            """<svg xmlns="$SVG_NS" width="$svgWidth" height="$svgHeight""" +
                """ viewBox="${bbox.minX - PADDING} ${bbox.minY - PADDING} $svgWidth $svgHeight">""",
        )

        elements.forEach { svg.append(it.toSvg()) }
        svg.append("</svg>")
        return svg.toString()
    }

    private fun parseDrawingElements(content: String): List<DrawElement> {
        val elements = mutableListOf<DrawElement>()

        // PAD: PAD <num> <type> <shape> (at x y) (size w h) (layers ...)
        val padRegex =
            Regex(
                """PAD\s+(\d+)\s+\S+\s+\S+\s+\(at\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(size\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(layers\s+([^)]+)\)""",
            )
        padRegex.findAll(content).forEach { m ->
            elements.add(
                PadElement(
                    m.groupValues[1],
                    m.groupValues[2].toDouble(),
                    m.groupValues[3].toDouble(),
                    m.groupValues[4].toDouble(),
                    m.groupValues[5].toDouble(),
                    m.groupValues[6],
                ),
            )
        }

        // FPARC: (start x y) (end x y) (mid x y)
        val arcRegex =
            Regex(
                """FPARC\s+\(start\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(end\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(mid\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""",
            )
        arcRegex.findAll(content).forEach { m ->
            elements.add(
                ArcElement(
                    m.groupValues[1].toDouble(), m.groupValues[2].toDouble(),
                    m.groupValues[3].toDouble(), m.groupValues[4].toDouble(),
                    m.groupValues[5].toDouble(), m.groupValues[6].toDouble(),
                ),
            )
        }

        // FCIRCLE: (center x y) (end x y)
        val circleRegex =
            Regex(
                """FCIRCLE\s+\(center\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(end\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""",
            )
        circleRegex.findAll(content).forEach { m ->
            elements.add(
                CircleElement(
                    m.groupValues[1].toDouble(), m.groupValues[2].toDouble(),
                    m.groupValues[3].toDouble(), m.groupValues[4].toDouble(),
                ),
            )
        }

        // FLINE: (start x y) (end x y)
        val lineRegex =
            Regex(
                """FLINE\s+\(start\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(end\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""",
            )
        lineRegex.findAll(content).forEach { m ->
            elements.add(
                LineElement(
                    m.groupValues[1].toDouble(), m.groupValues[2].toDouble(),
                    m.groupValues[3].toDouble(), m.groupValues[4].toDouble(),
                ),
            )
        }

        // FPTEXT ref/val: FPTEXT ref|val text (show effects...)
        val textRegex = Regex("""FPTEXT\s+(ref|val)\s+([^\s\(]+)""")
        textRegex.findAll(content).forEach { m ->
            elements.add(TextElement(m.groupValues[1], m.groupValues[2]))
        }

        return elements
    }

    private fun computeSvgBoundingBox(elements: List<DrawElement>): BoundingBox {
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE

        elements.forEach { elem ->
            when (elem) {
                is PadElement -> {
                    minX = minOf(minX, elem.x - elem.w / 2)
                    minY = minOf(minY, elem.y - elem.h / 2)
                    maxX = maxOf(maxX, elem.x + elem.w / 2)
                    maxY = maxOf(maxY, elem.y + elem.h / 2)
                }
                is LineElement -> {
                    minX = minOf(minOf(minX, elem.x1, elem.x2), 0.0)
                    minY = minOf(minOf(minY, elem.y1, elem.y2), 0.0)
                    maxX = maxOf(maxOf(maxX, elem.x1, elem.x2), 0.0)
                    maxY = maxOf(maxOf(maxY, elem.y1, elem.y2), 0.0)
                }
                is CircleElement -> {
                    val r = Math.hypot(elem.ex - elem.cx, elem.ey - elem.cy)
                    minX = minOf(minX, elem.cx - r)
                    minY = minOf(minY, elem.cy - r)
                    maxX = maxOf(maxX, elem.cx + r)
                    maxY = maxOf(maxY, elem.cy + r)
                }
                is ArcElement -> {
                    listOf(elem.sx, elem.ex, elem.mx).zip(
                        listOf(elem.sy, elem.ey, elem.my),
                    ).forEach { (ax, ay) ->
                        minX = minOf(minX, ax)
                        minY = minOf(minY, ay)
                        maxX = maxOf(maxX, ax)
                        maxY = maxOf(maxY, ay)
                    }
                }
                else -> {}
            }
        }

        return if (minX == Double.MAX_VALUE) {
            BoundingBox(0.0, 0.0, 100.0, 100.0)
        } else {
            BoundingBox(minX, minY, maxX - minX, maxY - minY)
        }
    }

    // --- Draw elements ---

    private sealed interface DrawElement {
        fun toSvg(): String
    }

    private data class PadElement(
        val number: String,
        val x: Double,
        val y: Double,
        val w: Double,
        val h: Double,
        val layers: String,
    ) : DrawElement {
        override fun toSvg(): String {
            val wPx = (w * MM_TO_PX).toInt()
            val hPx = (h * MM_TO_PX).toInt()
            return "  <rect x=\"${-wPx / 2}\" y=\"${-hPx / 2}\" width=\"$wPx\" height=\"$hPx\" " +
                "fill=\"#cccccc\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class LineElement(
        val x1: Double,
        val y1: Double,
        val x2: Double,
        val y2: Double,
    ) : DrawElement {
        override fun toSvg(): String {
            return "  <line x1=\"${(x1 * MM_TO_PX).toInt()}\" y1=\"${(y1 * MM_TO_PX).toInt()}\" " +
                "x2=\"${(x2 * MM_TO_PX).toInt()}\" y2=\"${(y2 * MM_TO_PX).toInt()}\" " +
                "stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class CircleElement(
        val cx: Double,
        val cy: Double,
        val ex: Double,
        val ey: Double,
    ) : DrawElement {
        override fun toSvg(): String {
            val r = Math.hypot(ex - cx, ey - cy)
            return "  <circle cx=\"${(cx * MM_TO_PX).toInt()}\" cy=\"${(cy * MM_TO_PX).toInt()}\" " +
                "r=\"${(r * MM_TO_PX).toInt()}\" fill=\"none\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class ArcElement(
        val sx: Double,
        val sy: Double,
        val ex: Double,
        val ey: Double,
        val mx: Double,
        val my: Double,
    ) : DrawElement {
        override fun toSvg(): String {
            val r = Math.hypot(ex - sx, ey - sy) / 2
            return "  <path d=\"M ${(sx * MM_TO_PX).toInt()} ${(sy * MM_TO_PX).toInt()} " +
                "A ${r.toInt()} ${r.toInt()} 0 0 1 ${(ex * MM_TO_PX).toInt()} ${(ey * MM_TO_PX).toInt()}\" " +
                "fill=\"none\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class TextElement(
        val type: String,
        val text: String,
    ) : DrawElement {
        override fun toSvg(): String {
            val color = if (type == "ref") "green" else "blue"
            return "  <text x=\"0\" y=\"0\" font-size=\"10\" fill=\"$color\">$text</text>\n"
        }
    }

    private data class BoundingBox(
        val minX: Double,
        val minY: Double,
        val width: Double,
        val height: Double,
    )
}
