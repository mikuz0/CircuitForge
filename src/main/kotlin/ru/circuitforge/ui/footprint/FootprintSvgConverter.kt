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
        private const val PADDING = 4.0
        private const val SVG_NS = "http://www.w3.org/2000/svg"
    }

    /**
     * Конвертирует .kicad_mod файл в SVG-строку.
     */
    fun convertToSvg(path: java.nio.file.Path): String {
        val content = Files.readString(path)
        val rawElements = parseDrawingElements(content)

        if (rawElements.isEmpty()) {
            // Пустой footprint — вернуть минимальную SVG
            return buildMinimalSvg()
        }

        // Вычисляем bounding box в мм
        val bbox = computeBoundingBoxMM(rawElements)

        // Сдвиг для нормализации (minX, minY → 0, 0)
        val offsetX = -bbox.minX
        val offsetY = -bbox.minY

        // Масштабированные и сдвинутые элементы
        val elements = rawElements.map { it.normalize(offsetX, offsetY) }

        // Вычисляем bounding box после нормализации (в пикселях)
        val svgBbox = computeSvgBoundingBox(elements)
        val svgWidth = (svgBbox.width + PADDING * 2).toInt().coerceAtLeast(50)
        val svgHeight = (svgBbox.height + PADDING * 2).toInt().coerceAtLeast(50)

        val svg = StringBuilder()
        svg.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        svg.appendLine(
            """<svg xmlns="$SVG_NS" width="$svgWidth" height="$svgHeight" viewBox="0 0 $svgWidth $svgHeight">""",
        )

        elements.forEach { svg.append(it.toSvg()) }
        svg.append("</svg>")
        return svg.toString()
    }

    private fun buildMinimalSvg(): String {
        return """<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="$SVG_NS" width="100" height="100" viewBox="0 0 100 100">
  <rect x="25" y="25" width="50" height="50" fill="none" stroke="#999" stroke-width="1" stroke-dasharray="4"/>
</svg>"""
    }

    private fun parseDrawingElements(content: String): List<DrawElement> {
        val elements = mutableListOf<DrawElement>()

        // PAD: PAD <num> <type> <shape> (at x y) (size w h) (layers ...)
        // KiCAD 10+: pad "name" type shape (at x y) (size w h) (layers ...)
        val padRegex10 =
            Regex(
                """pad\s+"?[\w]*"?\s+\S+\s+(\w+)\s+\(at\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(size\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(layers\s+[^)]*\)""",
            )
        padRegex10.findAll(content).forEach { m ->
            val shape = m.groupValues[1].lowercase()
            elements.add(
                PadElement(
                    shape = shape,
                    x = m.groupValues[2].toDouble(),
                    y = m.groupValues[3].toDouble(),
                    w = m.groupValues[4].toDouble(),
                    h = m.groupValues[5].toDouble(),
                ),
            )
        }

        // KiCAD 6-9: PAD <num> <type> <shape> (at x y) (size w h) (layers ...)
        val padRegex69 =
            Regex(
                """PAD\s+\d+\s+\S+\s+(\w+)\s+\(at\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(size\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+""" +
                    """\(layers\s+[^)]*\)""",
            )
        padRegex69.findAll(content).forEach { m ->
            val shape = m.groupValues[1].lowercase()
            elements.add(
                PadElement(
                    shape = shape,
                    x = m.groupValues[2].toDouble(),
                    y = m.groupValues[3].toDouble(),
                    w = m.groupValues[4].toDouble(),
                    h = m.groupValues[5].toDouble(),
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
                    sx = m.groupValues[1].toDouble(), sy = m.groupValues[2].toDouble(),
                    ex = m.groupValues[3].toDouble(), ey = m.groupValues[4].toDouble(),
                    mx = m.groupValues[5].toDouble(), my = m.groupValues[6].toDouble(),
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
                    cx = m.groupValues[1].toDouble(), cy = m.groupValues[2].toDouble(),
                    ex = m.groupValues[3].toDouble(), ey = m.groupValues[4].toDouble(),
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
                    x1 = m.groupValues[1].toDouble(), y1 = m.groupValues[2].toDouble(),
                    x2 = m.groupValues[3].toDouble(), y2 = m.groupValues[4].toDouble(),
                ),
            )
        }

        // fp_line: (start x y) (end x y) — KiCAD 10+
        val fpLineRegex =
            Regex(
                """\(fp_line\s+\(start\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+\(end\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""",
            )
        fpLineRegex.findAll(content).forEach { m ->
            elements.add(
                LineElement(
                    x1 = m.groupValues[1].toDouble(), y1 = m.groupValues[2].toDouble(),
                    x2 = m.groupValues[3].toDouble(), y2 = m.groupValues[4].toDouble(),
                ),
            )
        }

        // fp_arc: (start x y) (end x y) (mid x y) — KiCAD 10+
        val fpArcRegex =
            Regex(
                """\(fp_arc\s+\(start\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+\(end\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+\(mid\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""",
            )
        fpArcRegex.findAll(content).forEach { m ->
            elements.add(
                ArcElement(
                    sx = m.groupValues[1].toDouble(), sy = m.groupValues[2].toDouble(),
                    ex = m.groupValues[3].toDouble(), ey = m.groupValues[4].toDouble(),
                    mx = m.groupValues[5].toDouble(), my = m.groupValues[6].toDouble(),
                ),
            )
        }

        // fp_circle: (center x y) (end x y) — KiCAD 10+
        val fpCircleRegex =
            Regex(
                """\(fp_circle\s+\(center\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)\s+\(end\s+(-?\d+\.?\d*)\s+(-?\d+\.?\d*)\)""",
            )
        fpCircleRegex.findAll(content).forEach { m ->
            elements.add(
                CircleElement(
                    cx = m.groupValues[1].toDouble(), cy = m.groupValues[2].toDouble(),
                    ex = m.groupValues[3].toDouble(), ey = m.groupValues[4].toDouble(),
                ),
            )
        }

        // FPTEXT ref/val: FPTEXT ref|val text (show effects...) — KiCAD 6-9
        val textRegex69 = Regex("""FPTEXT\s+(ref|val)\s+([^\s\(]+)""")
        textRegex69.findAll(content).forEach { m ->
            elements.add(TextElement(m.groupValues[1], m.groupValues[2]))
        }

        // fp_text reference|value "text" — KiCAD 10+
        val textRegex10 = Regex("""fp_text\s+(reference|value)\s+"([^"]+)"""")
        textRegex10.findAll(content).forEach { m ->
            val type = if (m.groupValues[1] == "reference") "ref" else "val"
            elements.add(TextElement(type, m.groupValues[2]))
        }

        return elements
    }

    private fun computeBoundingBoxMM(elements: List<DrawElement>): DrawBoundingBox {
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
            DrawBoundingBox(0.0, 0.0, 0.0, 0.0)
        } else {
            DrawBoundingBox(minX, minY, maxX - minX, maxY - minY)
        }
    }

    private fun computeSvgBoundingBox(elements: List<NormalizedElement>): SvgBoundingBox {
        var minX = Double.MAX_VALUE
        var minY = Double.MAX_VALUE
        var maxX = -Double.MAX_VALUE
        var maxY = -Double.MAX_VALUE

        elements.forEach { elem ->
            when (elem) {
                is NormalizedPadRectElement, is NormalizedPadRoundRectElement, is NormalizedPadOvalElement -> {
                    val x = (elem as? NormalizedPadRectElement)?.x ?: (elem as? NormalizedPadRoundRectElement)?.x ?: (elem as? NormalizedPadOvalElement)?.x ?: 0.0
                    val y = (elem as? NormalizedPadRectElement)?.y ?: (elem as? NormalizedPadRoundRectElement)?.y ?: (elem as? NormalizedPadOvalElement)?.y ?: 0.0
                    val wPx = (elem as? NormalizedPadRectElement)?.wPx ?: (elem as? NormalizedPadRoundRectElement)?.wPx ?: (elem as? NormalizedPadOvalElement)?.wPx ?: 0.0
                    val hPx = (elem as? NormalizedPadRectElement)?.hPx ?: (elem as? NormalizedPadRoundRectElement)?.hPx ?: (elem as? NormalizedPadOvalElement)?.hPx ?: 0.0
                    minX = minOf(minX, x)
                    minY = minOf(minY, y)
                    maxX = maxOf(maxX, x + wPx)
                    maxY = maxOf(maxY, y + hPx)
                }
                is NormalizedPadCircleElement -> {
                    minX = minOf(minX, elem.cx - elem.rPx)
                    minY = minOf(minY, elem.cy - elem.rPx)
                    maxX = maxOf(maxX, elem.cx + elem.rPx)
                    maxY = maxOf(maxY, elem.cy + elem.rPx)
                }
                is NormalizedLineElement -> {
                    minX = minOf(minOf(minX, elem.x1Px, elem.x2Px), 0.0)
                    minY = minOf(minOf(minY, elem.y1Px, elem.y2Px), 0.0)
                    maxX = maxOf(maxOf(maxX, elem.x1Px, elem.x2Px), 0.0)
                    maxY = maxOf(maxOf(maxY, elem.y1Px, elem.y2Px), 0.0)
                }
                is NormalizedCircleElement -> {
                    minX = minOf(minX, elem.cxPx - elem.rPx)
                    minY = minOf(minY, elem.cyPx - elem.rPx)
                    maxX = maxOf(maxX, elem.cxPx + elem.rPx)
                    maxY = maxOf(maxY, elem.cyPx + elem.rPx)
                }
                is NormalizedArcElement -> {
                    listOf(elem.sxPx, elem.exPx, elem.mxPx).zip(
                        listOf(elem.syPx, elem.eyPx, elem.myPx),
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
            SvgBoundingBox(0.0, 0.0, 100.0, 100.0)
        } else {
            SvgBoundingBox(minX, minY, maxX - minX, maxY - minY)
        }
    }

    // --- Draw elements (raw, in mm) ---

    private sealed interface DrawElement {
        fun normalize(
            offsetX: Double,
            offsetY: Double,
        ): NormalizedElement
    }

    private data class PadElement(
        val shape: String,
        val x: Double,
        val y: Double,
        val w: Double,
        val h: Double,
    ) : DrawElement {
        override fun normalize(
            offsetX: Double,
            offsetY: Double,
        ): NormalizedElement {
            val cx = (x + offsetX) * MM_TO_PX
            val cy = (y + offsetY) * MM_TO_PX
            val wPx = w * MM_TO_PX
            val hPx = h * MM_TO_PX
            return when (shape) {
                "roundrect", "rounded" -> NormalizedPadRoundRectElement(cx, cy, wPx, hPx)
                "oval" -> NormalizedPadOvalElement(cx, cy, wPx, hPx)
                "circle" -> NormalizedPadCircleElement(cx, cy, (wPx + hPx) / 4)
                else -> NormalizedPadRectElement(cx, cy, wPx, hPx)
            }
        }
    }

    private data class LineElement(
        val x1: Double,
        val y1: Double,
        val x2: Double,
        val y2: Double,
    ) : DrawElement {
        override fun normalize(
            offsetX: Double,
            offsetY: Double,
        ): NormalizedElement {
            return NormalizedLineElement(
                x1Px = (x1 + offsetX) * MM_TO_PX,
                y1Px = (y1 + offsetY) * MM_TO_PX,
                x2Px = (x2 + offsetX) * MM_TO_PX,
                y2Px = (y2 + offsetY) * MM_TO_PX,
            )
        }
    }

    private data class CircleElement(
        val cx: Double,
        val cy: Double,
        val ex: Double,
        val ey: Double,
    ) : DrawElement {
        val r: Double
            get() = Math.hypot(ex - cx, ey - cy)

        override fun normalize(
            offsetX: Double,
            offsetY: Double,
        ): NormalizedElement {
            return NormalizedCircleElement(
                cxPx = (cx + offsetX) * MM_TO_PX,
                cyPx = (cy + offsetY) * MM_TO_PX,
                rPx = r * MM_TO_PX,
            )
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
        override fun normalize(
            offsetX: Double,
            offsetY: Double,
        ): NormalizedElement {
            // Вычисляем радиус дуги по трём точкам
            val r = computeArcRadius(sx, sy, mx, my, ex, ey)
            return NormalizedArcElement(
                sxPx = (sx + offsetX) * MM_TO_PX,
                syPx = (sy + offsetY) * MM_TO_PX,
                exPx = (ex + offsetX) * MM_TO_PX,
                eyPx = (ey + offsetY) * MM_TO_PX,
                mxPx = (mx + offsetX) * MM_TO_PX,
                myPx = (my + offsetY) * MM_TO_PX,
                rPx = r * MM_TO_PX,
            )
        }

        private fun computeArcRadius(
            x1: Double,
            y1: Double,
            x2: Double,
            y2: Double,
            x3: Double,
            y3: Double,
        ): Double {
            val d = 2.0 * (x1 * (y2 - y3) + x2 * (y3 - y1) + x3 * (y1 - y2))
            if (Math.abs(d) < 1e-10) return Math.hypot(x2 - x1, y2 - y1) / 2.0
            val ux = ((x1 * x1 + y1 * y1) * (y2 - y3) + (x2 * x2 + y2 * y2) * (y3 - y1) + (x3 * x3 + y3 * y3) * (y1 - y2)) / d
            val uy = ((x1 * x1 + y1 * y1) * (x3 - x2) + (x2 * x2 + y2 * y2) * (x1 - x3) + (x3 * x3 + y3 * y3) * (x2 - x1)) / d
            return Math.hypot(x1 - ux, y1 - uy)
        }
    }

    private data class TextElement(
        val type: String,
        val text: String,
    ) : DrawElement {
        override fun normalize(
            offsetX: Double,
            offsetY: Double,
        ): NormalizedElement {
            return NormalizedTextElement(type, text)
        }
    }

    // --- Normalized elements (in px, origin at top-left) ---

    private sealed interface NormalizedElement {
        fun toSvg(): String
    }

    private data class NormalizedPadRectElement(
        val x: Double,
        val y: Double,
        val wPx: Double,
        val hPx: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            return "  <rect x=\"${x.toInt()}\" y=\"${y.toInt()}\" width=\"${wPx.toInt()}\" height=\"${hPx.toInt()}\" " +
                "fill=\"#cccccc\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class NormalizedPadRoundRectElement(
        val x: Double,
        val y: Double,
        val wPx: Double,
        val hPx: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            val rx = minOf(wPx, hPx) * 0.15
            return "  <rect x=\"${x.toInt()}\" y=\"${y.toInt()}\" width=\"${wPx.toInt()}\" height=\"${hPx.toInt()}\" " +
                "rx=\"$rx\" ry=\"$rx\" fill=\"#cccccc\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class NormalizedPadOvalElement(
        val x: Double,
        val y: Double,
        val wPx: Double,
        val hPx: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            return "  <ellipse cx=\"${(x + wPx / 2).toInt()}\" cy=\"${(y + hPx / 2).toInt()}\" " +
                "rx=\"${(wPx / 2).toInt()}\" ry=\"${(hPx / 2).toInt()}\" " +
                "fill=\"#cccccc\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class NormalizedPadCircleElement(
        val cx: Double,
        val cy: Double,
        val rPx: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            return "  <circle cx=\"${cx.toInt()}\" cy=\"${cy.toInt()}\" r=\"${rPx.toInt()}\" " +
                "fill=\"#cccccc\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class NormalizedLineElement(
        val x1Px: Double,
        val y1Px: Double,
        val x2Px: Double,
        val y2Px: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            return "  <line x1=\"${x1Px.toInt()}\" y1=\"${y1Px.toInt()}\" " +
                "x2=\"${x2Px.toInt()}\" y2=\"${y2Px.toInt()}\" " +
                "stroke=\"black\" stroke-width=\"1\" stroke-linecap=\"round\"/>\n"
        }
    }

    private data class NormalizedCircleElement(
        val cxPx: Double,
        val cyPx: Double,
        val rPx: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            return "  <circle cx=\"${cxPx.toInt()}\" cy=\"${cyPx.toInt()}\" r=\"${rPx.toInt()}\" " +
                "fill=\"none\" stroke=\"black\" stroke-width=\"1\"/>\n"
        }
    }

    private data class NormalizedArcElement(
        val sxPx: Double,
        val syPx: Double,
        val exPx: Double,
        val eyPx: Double,
        val mxPx: Double,
        val myPx: Double,
        val rPx: Double,
    ) : NormalizedElement {
        override fun toSvg(): String {
            // SVG arc: A rx ry x-axis-rotation large-arc-flag sweep-flag x y
            // Вычисляем флаг large-arc и sweep по позиции mid-точки
            val dx = exPx - sxPx
            val dy = eyPx - syPx
            val dist = Math.hypot(dx, dy)
            val largeArc = if (dist > 2 * rPx * 0.9) 1 else 0
            val sweep = if (myPx < (syPx + eyPx) / 2) 1 else 0
            return "  <path d=\"M ${sxPx.toInt()} ${syPx.toInt()} " +
                "A ${rPx.toInt()} ${rPx.toInt()} 0 $largeArc $sweep ${exPx.toInt()} ${eyPx.toInt()}\" " +
                "fill=\"none\" stroke=\"black\" stroke-width=\"1\" stroke-linecap=\"round\"/>\n"
        }
    }

    private data class NormalizedTextElement(
        val type: String,
        val text: String,
    ) : NormalizedElement {
        override fun toSvg(): String {
            val color = if (type == "ref") "green" else "blue"
            return "  <text x=\"0\" y=\"0\" font-size=\"10\" fill=\"$color\">$text</text>\n"
        }
    }

    private data class DrawBoundingBox(
        val minX: Double,
        val minY: Double,
        val width: Double,
        val height: Double,
    )

    private data class SvgBoundingBox(
        val minX: Double,
        val minY: Double,
        val width: Double,
        val height: Double,
    )
}
