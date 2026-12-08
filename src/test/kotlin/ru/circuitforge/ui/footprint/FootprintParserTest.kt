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
        val result = parser.parse(footprintFile, tempDir)

        assertNotNull(result)
        val r = result!!
        assertEquals("R_0805", r.fileName)
        assertEquals("R_0805", r.packageName)
        assertEquals("Resistor_SMD:R_0805", r.kicadFootprint)
        assertEquals("0805 SMD resistor", r.description)
        assertEquals("R1", r.reference)
        assertEquals("R_0805", r.value)
        assertTrue(r.widthMm > 0)
        assertTrue(r.heightMm > 0)
    }

    @Test
    fun `parse parses KiCAD 10 format file`() {
        val kicadMod10 =
            """
            (footprint "Arduino_Uno_R3_Shield" (version 20211014) (generator pcbnew)
              (layer "F.Cu")
              (descr "https://docs.arduino.cc/hardware/uno-rev3")
              (attr through_hole)
              (fp_text reference "A**" (at 2.54 -54.356) (layer "B.SilkS")
                (effects (font (size 1 1) (thickness 0.15)) (justify mirror))
                (tstamp 50fc5782-4e94-4f47-b097-dfbe20aaae13)
              )
              (fp_text value "Arduino_Uno_R3_Shield" (at 27.305 -54.356) (layer "B.Fab")
                (effects (font (size 1 1) (thickness 0.15)) (justify mirror))
                (tstamp 3ee0c3aa-05b4-4e4b-af10-cc39d40cc9ab)
              )
              (fp_line (start 68.58 -3.81) (end 68.58 -38.1) (layer "B.SilkS") (width 0.15))
              (fp_line (start 0 -53.34) (end 66.04 0) (layer "B.SilkS") (width 0.15))
              (pad "" np_thru_hole circle (at 13.97 -2.54) (size 3.2 3.2) (drill 3.2) (layers *.Cu *.Mask))
              (pad "3V3" thru_hole oval (at 35.56 -2.54) (size 1.7272 1.7272) (drill 1.016) (layers *.Cu *.Mask))
              (pad "D0" thru_hole oval (at 63.5 -50.8) (size 1.7272 1.7272) (drill 1.016) (layers *.Cu *.Mask))
            )
            """.trimIndent()

        val arduinoDir = tempDir.resolve("Arduino.pretty")
        Files.createDirectories(arduinoDir)
        val footprintFile = arduinoDir.resolve("Arduino_Uno_R3_Shield.kicad_mod")
        Files.writeString(footprintFile, kicadMod10)

        val parser = FootprintParser()
        val result = parser.parse(footprintFile, arduinoDir)

        assertNotNull(result)
        val r = result!!
        assertEquals("Arduino_Uno_R3_Shield", r.fileName)
        assertEquals("Arduino_Uno_R3_Shield", r.packageName)
        assertEquals("Arduino:Arduino_Uno_R3_Shield", r.kicadFootprint)
        assertEquals("https://docs.arduino.cc/hardware/uno-rev3", r.description)
        assertEquals("A**", r.reference)
        assertEquals("Arduino_Uno_R3_Shield", r.value)
        assertTrue(r.widthMm > 0)
        assertTrue(r.heightMm > 0)
    }

    @Test
    fun `parse returns null for non-existent file`() {
        val parser = FootprintParser()
        val result = parser.parse(Path.of("/nonexistent/path/file.kicad_mod"), Path.of("/nonexistent"))
        assertNull(result)
    }

    @Test
    fun `parse returns null kicadFootprint for malformed file`() {
        val kicadMod =
            """
            (version 20240108)
            (generator pcbnew)
            (layer "F.Cu")
            (fp_text reference "R**" (at 0 0) (layer "F.SilkS"))
            (pad 1 smd roundrect (at -0.75 0) (size 0.8 0.8) (layers "F.Cu"))
            """.trimIndent()

        val footprintFile = tempDir.resolve("Unknown.kicad_mod")
        Files.writeString(footprintFile, kicadMod)

        val parser = FootprintParser()
        val result = parser.parse(footprintFile, tempDir)

        assertNotNull(result)
        val r = result!!
        assertEquals("Unknown", r.fileName)
        assertNull(r.kicadFootprint)
    }

    @Test
    fun `KiCAD 10 format extracts kicadFootprint with library from directory`() {
        val prettyDir = tempDir.resolve("Resistor_SMD.pretty")
        Files.createDirectories(prettyDir)

        val kicadMod10 =
            """
            (footprint "R_0603" (version 20240108) (generator pcbnew)
              (layer "F.Cu")
              (descr "0603 resistor")
              (fp_text reference "R**" (at 0 0) (layer "F.SilkS"))
              (fp_text value "R_0603" (at 0 0) (layer "F.Fab"))
              (pad 1 smd roundrect (at -0.75 0) (size 0.8 0.8) (layers "F.Cu" "F.Paste" "F.Mask"))
              (pad 2 smd roundrect (at 0.75 0) (size 0.8 0.8) (layers "F.Cu" "F.Paste" "F.Mask"))
            )
            """.trimIndent()

        val footprintFile = prettyDir.resolve("R_0603.kicad_mod")
        Files.writeString(footprintFile, kicadMod10)

        val parser = FootprintParser()
        val result = parser.parse(footprintFile, prettyDir)

        assertNotNull(result)
        val r = result!!
        assertEquals("R_0603", r.fileName)
        assertEquals("Resistor_SMD:R_0603", r.kicadFootprint)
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
                FootprintItem("R_0805", "R_0805", "0805 resistor", "", "", tempDir, 2.0, 1.25, "Resistor_SMD:R_0805"),
                FootprintItem("C_0603", "C_0603", "0603 capacitor", "", "", tempDir, 1.6, 0.9, "Capacitor_SMD:C_0603"),
                FootprintItem("LQFP48", "LQFP48", "48-pin QFP", "", "", tempDir, 9.0, 9.0, "QFP_LQFP:LQFP48"),
            )

        val filtered = FootprintLibrary.filterFootprints(footprints, "0805")
        assertEquals(1, filtered.size)
        assertEquals("R_0805", filtered[0].packageName)
    }

    @Test
    fun `filterFootprints filters by description`() {
        val footprints =
            listOf(
                FootprintItem("R_0805", "R_0805", "0805 resistor", "", "", tempDir, 2.0, 1.25, "Resistor_SMD:R_0805"),
                FootprintItem("C_0603", "C_0603", "0603 capacitor", "", "", tempDir, 1.6, 0.9, "Capacitor_SMD:C_0603"),
            )

        val filtered = FootprintLibrary.filterFootprints(footprints, "capacitor")
        assertEquals(1, filtered.size)
        assertEquals("C_0603", filtered[0].packageName)
    }

    @Test
    fun `filterFootprints returns all when search is blank`() {
        val footprints =
            listOf(
                FootprintItem("R1", "R1", "desc1", "", "", tempDir, 1.0, 1.0, "Lib:R1"),
                FootprintItem("R2", "R2", "desc2", "", "", tempDir, 1.0, 1.0, "Lib:R2"),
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

    @Test
    fun `svgConverter generates valid SVG that can be parsed`() {
        val converter = FootprintSvgConverter()
        val kicadMod =
            """
            (module Resistor_SMD:R_0805 (layer F.Cu)
             (fp_line (start -1.2 -0.6) (end 1.2 -0.6) (layer F.Fab) (width 0.1))
             (fp_line (start -1.2 0.6) (end 1.2 0.6) (layer F.Fab) (width 0.1))
             (pad 1 smd roundrect (at -1 0) (size 1.1 1.2) (layers F.Cu F.Paste F.Mask))
             (pad 2 smd roundrect (at 1 0) (size 1.1 1.2) (layers F.Cu F.Paste F.Mask))
            )
            """.trimIndent()

        val footprintFile = tempDir.resolve("R_0805.kicad_mod")
        Files.writeString(footprintFile, kicadMod)

        val svg = converter.convertToSvg(footprintFile)

        // Проверяем валидную структуру SVG
        assertTrue(svg.startsWith("<?xml"), "SVG should start with XML declaration")
        assertTrue(svg.contains("viewBox=\"0 0"), "SVG viewBox should start at 0 0. Actual: $svg")
        assertTrue(svg.contains("</svg>"), "SVG should have closing tag")
        assertTrue(svg.contains("<rect"), "SVG should contain pads")

        // Проверяем, что viewBox не содержит отрицательных значений
        val viewBoxMatch = Regex("viewBox=\"([^\"]+)\"").find(svg)
        assertNotNull(viewBoxMatch, "SVG should have viewBox attribute")
        val viewBox = viewBoxMatch!!.groupValues[1]
        val parts = viewBox.split(" ").map { it.toDouble() }
        assertTrue(parts[0] >= 0 && parts[1] >= 0, "viewBox origin should be non-negative: $viewBox")
    }

    @Test
    fun `svgConverter handles KiCAD 10 format`() {
        val converter = FootprintSvgConverter()
        val kicadMod10 =
            """
            (footprint "R_0603" (version 20240108) (generator pcbnew)
              (layer "F.Cu")
              (descr "0603 resistor")
              (fp_text reference "R**" (at 0 -3) (layer "F.SilkS"))
              (fp_text value "R_0603" (at 0 3) (layer "F.Fab"))
              (fp_line (start -1.2 -0.6) (end 1.2 -0.6) (layer "F.Fab") (width 0.1))
              (fp_line (start -1.2 0.6) (end 1.2 0.6) (layer "F.Fab") (width 0.1))
              (pad 1 smd roundrect (at -0.75 0) (size 0.8 0.8) (layers "F.Cu" "F.Paste" "F.Mask"))
              (pad 2 smd roundrect (at 0.75 0) (size 0.8 0.8) (layers "F.Cu" "F.Paste" "F.Mask"))
            )
            """.trimIndent()

        val prettyDir = tempDir.resolve("Resistor_SMD.pretty")
        Files.createDirectories(prettyDir)
        val footprintFile = prettyDir.resolve("R_0603.kicad_mod")
        Files.writeString(footprintFile, kicadMod10)

        val svg = converter.convertToSvg(footprintFile)

        assertTrue(svg.contains("<svg"))
        assertTrue(svg.contains("viewBox=\"0 0"))
        assertTrue(svg.contains("<rect"))
    }
}
