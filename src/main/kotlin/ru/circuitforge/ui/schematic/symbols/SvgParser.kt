package ru.circuitforge.ui.schematic.symbols

import com.github.weisj.jsvg.SVGDocument
import com.github.weisj.jsvg.parser.LoaderContext
import com.github.weisj.jsvg.parser.SVGLoader
import com.github.weisj.jsvg.ui.jfx.FXSVGCanvas
import javafx.scene.control.ScrollPane
import javafx.scene.layout.Pane
import org.slf4j.LoggerFactory
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

/**
 * Парсер SVG-файлов в JavaFX Node с использованием JSVG + FXSVGCanvas.
 * Поддерживает полный спектр SVG-элементов.
 */
class SvgParser {
    private val logger = LoggerFactory.getLogger(SvgParser::class.java)
    private val svgLoader = SVGLoader()

    companion object {
        private const val MIN_PREVIEW_SIZE = 150.0
        private const val MAX_PREVIEW_SIZE = 500.0
    }

    /**
     * Парсит SVG-строку в JavaFX Pane с FXSVGCanvas внутри.
     */
    fun parse(
        svgString: String,
        width: Double = 100.0,
        height: Double = 100.0,
    ): Pane {
        return try {
            val svgDocument = loadSvgDocument(svgString)
            val canvas = createFxSvgCanvas(svgDocument)

            // Получаем размеры SVG из viewBox
            val vb = svgDocument.viewBox()
            val svgWidth = vb.width.toDouble()
            val svgHeight = vb.height.toDouble()

            // Доступная область для масштабирования
            val availableWidth = width.coerceIn(MIN_PREVIEW_SIZE, MAX_PREVIEW_SIZE)
            val availableHeight = height.coerceIn(MIN_PREVIEW_SIZE, MAX_PREVIEW_SIZE)

            // Вычисляем scale с сохранением пропорций
            val scaleX = availableWidth / svgWidth.coerceAtLeast(1.0)
            val scaleY = availableHeight / svgHeight.coerceAtLeast(1.0)
            val scale = minOf(scaleX, scaleY)

            // Масштабируем если слишком маленький
            val scaledWidth = svgWidth * scale
            val scaledHeight = svgHeight * scale

            canvas.prefWidth = scaledWidth
            canvas.prefHeight = scaledHeight
            canvas.minWidth = scaledWidth
            canvas.minHeight = scaledHeight
            canvas.maxWidth = scaledWidth
            canvas.maxHeight = scaledHeight

            // Оборачиваем в ScrollPane для возможности прокрутки
            val scrollPane =
                ScrollPane(canvas).apply {
                    hbarPolicy = ScrollPane.ScrollBarPolicy.AS_NEEDED
                    vbarPolicy = ScrollPane.ScrollBarPolicy.AS_NEEDED
                }

            return Pane().apply {
                userData = Pair(svgDocument, svgString) // Document + original string
                children.add(scrollPane)
                prefWidth = width
                prefHeight = height
            }
        } catch (e: Exception) {
            logger.warn("Failed to parse SVG: ${e.message}")
            logger.debug("SVG content (first 500 chars): ${svgString.take(500)}")
            Pane().apply {
                prefWidth = width
                prefHeight = height
            }
        }
    }

    /**
     * Загружает SVGDocument из строки.
     */
    fun loadSvgDocument(svgString: String): SVGDocument {
        return try {
            val inputStream = ByteArrayInputStream(svgString.toByteArray(StandardCharsets.UTF_8))
            svgLoader.load(inputStream, null, LoaderContext.createDefault())
                ?: throw IllegalStateException("Failed to load SVGDocument")
        } catch (e: Exception) {
            logger.warn("Failed to load SVG from string: ${e.message}")
            throw IllegalStateException("Cannot load SVGDocument", e)
        }
    }

    /**
     * Создаёт FXSVGCanvas для SVGDocument.
     */
    fun createFxSvgCanvas(document: SVGDocument): FXSVGCanvas {
        return FXSVGCanvas().apply {
            renderBackend = FXSVGCanvas.RenderBackend.JavaFX
            this.document = document
        }
    }

    /**
     * Получает SVGDocument и оригинальную строку из Pane.
     */
    fun getSvgData(pane: Pane): Pair<SVGDocument, String>? {
        val data = pane.userData as? Pair<SVGDocument, String> ?: return null
        return data
    }

    /**
     * Создаёт пустой FXSVGCanvas с указанными размерами.
     */
    fun createEmptyCanvas(
        width: Double = 100.0,
        height: Double = 100.0,
    ): FXSVGCanvas {
        return FXSVGCanvas().apply {
            renderBackend = FXSVGCanvas.RenderBackend.JavaFX
            prefWidth = width
            prefHeight = height
        }
    }

    /**
     * Клонирует SVGDocument через оригинальную строку.
     */
    fun cloneSvgDocument(
        originalDoc: SVGDocument,
        originalString: String,
    ): SVGDocument {
        return try {
            loadSvgDocument(originalString)
        } catch (e: Exception) {
            logger.warn("Failed to clone SVGDocument: ${e.message}", e)
            throw IllegalStateException("Cannot clone SVGDocument", e)
        }
    }

    /**
     * Сериализует SVGDocument в строку (из кэша).
     */
    fun serializeSvgDocument(
        document: SVGDocument,
        cachedString: String,
    ): String {
        return cachedString
    }

    /**
     * Создаёт пустой SVGDocument с указанными размерами.
     */
    fun createEmptySVGDocument(
        width: Float,
        height: Float,
    ): SVGDocument {
        // Создаём минимальную SVG-строку и загружаем её
        val minimalSvg = """<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="$width" height="$height" viewBox="0 0 $width $height">
</svg>"""
        return loadSvgDocument(minimalSvg)
    }
}
