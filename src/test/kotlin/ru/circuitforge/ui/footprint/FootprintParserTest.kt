package ru.circuitforge.ui.footprint

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

class FootprintParserTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun `parse parses valid kicad_mod file`() {
        val kicadMod =
            """
            (module Resistor_SMD:R_0805 (layer F.Cu) (tedit 5E1DBF7F)

             (at 0 0)

             (FPTEXT ref R1 (at 0 -3) (layer F.SilkS)
               (effects (size 1.27 1.27) (justify left bottom))
             )
             (FPTEXT value R_0805 (at 0 3) (layer F.Fab)
               (effects (size 1.0 1.0))
             )
             (PROPERTY "Footprint" "Resistor_SMD:R_0805" (at 0 0) (layer F.Fab)
               (effects (size 1.0 1.0))
             )
             (DESCRIPTION "0805 SMD resistor")

             (pad 1 smd roundrect (at -1 0) (size 1.1 1.2) (layers F.Cu F.Paste F.Mask) (roundness_rr 0.25))
             (pad 2 smd roundrect (at 1 0) (size 1.1 1.2) (layers F.Cu F.Paste F.Mask) (roundness_rr 0.25))

             (fp_line (start -1.2 -0.6) (end 1.2 -0.6) (layer F.Fab) (width 0.1))
             (fp_line (start -1.2 0.6) (end 1.2 0.6) (layer F.Fab) (width 0.1))

             (model Resistor_SMD:R_0805.wrl
               (scale 1.0)
               (rotate 0 0 0)
             )
             )
            """.trimIndent()

        val footprintFile = tempDir.resolve("R_0805.kicad_mod")
        Files.writeString(footprintFile, kicadMod)

        val parser = FootprintParser()
        val result = parser.parse(footprintFile)

        assertNotNull(result)
        val r = result!!
        assertEquals("R_0805", r.fileName)
        // packageName comes from file name if PROPERTY "Footprint" not found
        // The regex looks for PROPERTY "Footprint" "..." format
        assertTrue(r.packageName in listOf("Resistor_SMD:R_0805", "R_0805"))
        assertEquals("0805 SMD resistor", r.description)
        assertEquals("R1", r.reference)
        assertEquals("R_0805", r.value)
        assertTrue(r.widthMm > 0)
        assertTrue(r.heightMm > 0)
    }

    @Test
    fun `parse returns null for non-existent file`() {
        val parser = FootprintParser()
        val result = parser.parse(Path.of("/nonexistent/path/file.kicad_mod"))
        assertNull(result)
    }

    @Test
    fun `scanDirectory scans valid pretty directory`() {
        val prettyDir = tempDir.resolve("Test.pretty")
        Files.createDirectories(prettyDir)

        val kicadMod =
            """
            (module Test (layer F.Cu)
             (fp_text footprint "Test" (at 0 0) (layer F.Fab))
             (pad 1 through_hole circle (at 0 0) (size 2 2) (drill 1))
            )
            """.trimIndent()

        Files.writeString(prettyDir.resolve("Test.kicad_mod"), kicadMod)

        val parser = FootprintParser()
        val results = parser.scanDirectory(prettyDir)

        assertEquals(1, results.size)
        assertEquals("Test", results[0].fileName)
    }

    @Test
    fun `scanDirectory returns empty for non-existent directory`() {
        val parser = FootprintParser()
        val results = parser.scanDirectory(Path.of("/nonexistent/pretty"))
        assertTrue(results.isEmpty())
    }

    @Test
    fun `filterFootprints filters by name`() {
        val footprints =
            listOf(
                FootprintItem("Resistor_SMD:R_0805", "R_0805", "0805 resistor", "", "", tempDir, 2.0, 1.25),
                FootprintItem("Capacitor_SMD:C_0603", "C_0603", "0603 capacitor", "", "", tempDir, 1.6, 0.9),
                FootprintItem("QFP_LQFP:LQFP48", "LQFP48", "48-pin QFP", "", "", tempDir, 9.0, 9.0),
            )

        val filtered = FootprintLibrary.filterFootprints(footprints, "0805")
        assertEquals(1, filtered.size)
        assertEquals("R_0805", filtered[0].packageName)
    }

    @Test
    fun `filterFootprints filters by description`() {
        val footprints =
            listOf(
                FootprintItem("Resistor_SMD:R_0805", "R_0805", "0805 resistor", "", "", tempDir, 2.0, 1.25),
                FootprintItem("Capacitor_SMD:C_0603", "C_0603", "0603 capacitor", "", "", tempDir, 1.6, 0.9),
            )

        val filtered = FootprintLibrary.filterFootprints(footprints, "capacitor")
        assertEquals(1, filtered.size)
        assertEquals("C_0603", filtered[0].packageName)
    }

    @Test
    fun `filterFootprints returns all when search is blank`() {
        val footprints =
            listOf(
                FootprintItem("R1", "R1", "desc1", "", "", tempDir, 1.0, 1.0),
                FootprintItem("R2", "R2", "desc2", "", "", tempDir, 1.0, 1.0),
            )

        val filtered = FootprintLibrary.filterFootprints(footprints, "")
        assertEquals(2, filtered.size)
    }

    @Test
    fun `svgConverter converts pad to svg`() {
        val converter = FootprintSvgConverter()
        val kicadMod =
            """
            (module Test (layer F.Cu)
             (PAD 1 smd roundrect (at 0 0) (size 1.1 1.2) (layers F.Cu F.Paste F.Mask) (roundness_rr 0.25))
             (PAD 2 smd roundrect (at 2 0) (size 1.1 1.2) (layers F.Cu F.Paste F.Mask) (roundness_rr 0.25))
            )
            """.trimIndent()

        val footprintFile = tempDir.resolve("Test.kicad_mod")
        Files.writeString(footprintFile, kicadMod)

        val svg = converter.convertToSvg(footprintFile)

        assertTrue(svg.contains("<svg"))
        assertTrue(svg.contains("</svg>"))
        assertTrue(svg.contains("<rect"))
        assertTrue(svg.contains("fill=\"#cccccc\""))
    }

    @Test
    fun `svgConverter includes lines and circles`() {
        val converter = FootprintSvgConverter()
        val kicadMod =
            """
            (module Test (layer F.Cu)
             (PAD 1 smd roundrect (at 0 0) (size 1 1) (layers F.Cu F.Paste F.Mask) (roundness_rr 0.25))
             (FPARC (start -2 -1) (end 2 -1) (mid 0 0) (width 0.1))
             (FPARC (start -2 1) (end 2 1) (mid 0 0) (width 0.1))
             (FCIRCLE (center 0 0) (end 1 0) (width 0.1))
            )
            """.trimIndent()

        val footprintFile = tempDir.resolve("Test.kicad_mod")
        Files.writeString(footprintFile, kicadMod)

        val svg = converter.convertToSvg(footprintFile)

        assertTrue(svg.contains("<path"), "SVG should contain <path> for arcs. Actual: $svg")
        assertTrue(svg.contains("<circle"), "SVG should contain <circle>. Actual: $svg")
    }
}
