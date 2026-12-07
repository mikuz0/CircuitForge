package ru.circuitforge.app

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Обнаружение стандартных путей KiCAD на разных ОС и версиях.
 */
object KiCADPathDetector {
    private val logger = LoggerFactory.getLogger(KiCADPathDetector::class.java)

    /** Стандартные пути KiCAD для разных ОС. */
    private val STANDARD_PATHS =
        listOf(
            // Linux — системные библиотеки
            "/usr/share/kicad/footprints",
            "/usr/share/kicad/symbols",
            "/usr/share/kicad/3dmodels",
            // Windows — стандартные пути
            "C:\\Program Files\\KiCad\\10.0\\share\\kicad\\footprints",
            "C:\\Program Files\\KiCad\\10.0\\share\\kicad\\symbols",
            "C:\\Program Files\\KiCad\\10.0\\share\\kicad\\3dmodels",
            // macOS
            "/Applications/KiCad/KiCad 10.0.app/Contents/Resources/share/kicad/footprints",
        )

    /**
     * Определяет установленные версии KiCAD и возвращает список стандартных путей.
     */
    fun detectStandardPaths(): List<String> {
        val paths = mutableListOf<String>()
        paths.addAll(STANDARD_PATHS)

        val os = System.getProperty("os.name").lowercase()

        when {
            os.contains("linux") -> paths.addAll(detectLinuxPaths())
            os.contains("win") -> paths.addAll(detectWindowsPaths())
            os.contains("mac") -> paths.addAll(detectMacPaths())
        }

        // Фильтруем только существующие директории
        return paths.filter { path ->
            Files.exists(Path.of(path)) && Files.isDirectory(Path.of(path))
        }
    }

    private fun detectLinuxPaths(): List<String> {
        val paths = mutableListOf<String>()
        val home = System.getProperty("user.home")

        // Пользовательские библиотеки для каждой версии
        for (version in 9..11) {
            paths.add("$home/.local/share/kicad/$version/footprints")
            paths.add("$home/.local/share/kicad/$version/symbols")
            paths.add("$home/.local/share/kicad/$version/3dmodels")
            paths.add("$home/.local/share/kicad/$version")
        }

        // Старый путь для KiCAD 6-8
        paths.add("$home/.kicad_sym")
        paths.add("$home/.kicad_wks")

        return paths
    }

    private fun detectWindowsPaths(): List<String> {
        val paths = mutableListOf<String>()
        val programFiles = System.getenv("ProgramFiles") ?: "C:\\Program Files"

        for (version in 9..11) {
            val base = "$programFiles\\KiCad\\$version"
            paths.add("$base\\share\\kicad\\footprints")
            paths.add("$base\\share\\kicad\\symbols")
            paths.add("$base\\share\\kicad\\3dmodels")
        }

        return paths
    }

    private fun detectMacPaths(): List<String> {
        val paths = mutableListOf<String>()

        for (version in 9..11) {
            val kicadApp = "/Applications/KiCad/KiCad $version.app"
            paths.add("$kicadApp/Contents/Resources/share/kicad/footprints")
            paths.add("$kicadApp/Contents/Resources/share/kicad/symbols")
        }

        return paths
    }

    /**
     * Проверяет, является ли путь стандартным (из detectStandardPaths).
     */
    fun isStandardPath(path: String): Boolean {
        return path in detectStandardPaths()
    }
}
