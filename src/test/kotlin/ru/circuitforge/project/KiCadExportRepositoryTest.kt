package ru.circuitforge.project

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import ru.circuitforge.ui.projects.KiCadExportDialog
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KiCadExportRepositoryTest {
    @TempDir
    lateinit var tempDir: Path

    private fun createTestProject(): ProjectPaths {
        val projectDir = tempDir.resolve("test_project")
        Files.createDirectories(projectDir)
        val paths = ProjectPaths(projectDir, "test_project")

        // project.cfproj
        val projectFile = projectDir.resolve("project.cfproj")
        Files.writeString(
            projectFile,
            """{"name":"TestProject","machineName":"test_project","created":"2026-01-01T00:00:00Z"}""",
        )

        // components directory
        val componentsDir = projectDir.resolve("components")
        Files.createDirectories(componentsDir)

        // Create a simple resistor component
        val resistor =
            Component(
                id = "resistor-id-001",
                componentClass = "resistor",
                name = "Resistor 10k",
                description = "10k Ohm resistor",
                refPrefix = "R",
                refDes = "R1",
                ports =
                    listOf(
                        Port(number = 1, pinNumber = "1", name = "Pin1"),
                        Port(number = 2, pinNumber = "2", name = "Pin2"),
                    ),
                mainProperties =
                    listOf(
                        Property(key = "resistance", value = "10000"),
                        Property(key = "package", value = "0603"),
                    ),
            )
        ComponentRepository.save(
            componentsDir.resolve("resistor.cfcomp"),
            resistor,
        )

        // Create a capacitor component
        val capacitor =
            Component(
                id = "capacitor-id-001",
                componentClass = "capacitor",
                name = "Capacitor 100nF",
                description = "100nF capacitor",
                refPrefix = "C",
                refDes = "C1",
                ports =
                    listOf(
                        Port(number = 1, pinNumber = "1", name = "Pin1"),
                        Port(number = 2, pinNumber = "2", name = "Pin2"),
                    ),
                mainProperties =
                    listOf(
                        Property(key = "capacitance", value = "100"),
                        Property(key = "package", value = "0603"),
                    ),
            )
        ComponentRepository.save(
            componentsDir.resolve("capacitor.cfcomp"),
            capacitor,
        )

        // Create a component without footprint (for testing skip)
        val noFootprint =
            Component(
                id = "no-footprint-id-001",
                componentClass = "inductor",
                name = "Inductor 10uH",
                description = "10uH inductor",
                refPrefix = "L",
                refDes = "L1",
                ports =
                    listOf(
                        Port(number = 1, pinNumber = "1", name = "Pin1"),
                        Port(number = 2, pinNumber = "2", name = "Pin2"),
                    ),
                mainProperties =
                    listOf(
                        Property(key = "inductance", value = "10"),
                        Property(key = "package", value = "0603"),
                    ),
            )
        ComponentRepository.save(
            componentsDir.resolve("inductor.cfcomp"),
            noFootprint,
        )

        // BOM with 3 items (one without footprint)
        val bomDoc =
            BomDocument(
                schemaVersion = 1,
                items =
                    listOf(
                        BomItem(
                            bomnetId = "node-1",
                            number = 1,
                            componentId = "resistor-id-001",
                            componentSlug = "resistor",
                            description = "R1",
                            comment = "10k",
                            kicadFootprint = "Resistors_Rounded:S_0402",
                        ),
                        BomItem(
                            bomnetId = "node-2",
                            number = 2,
                            componentId = "capacitor-id-001",
                            componentSlug = "capacitor",
                            description = "C1",
                            comment = "100nF",
                            kicadFootprint = "Capacitors_SMD:C_0603",
                        ),
                        BomItem(
                            bomnetId = "node-3",
                            number = 3,
                            componentId = "no-footprint-id-001",
                            componentSlug = "inductor",
                            description = "L1",
                            comment = "10uH",
                            kicadFootprint = null,
                            // No footprint
                        ),
                    ),
            )
        BomRepository.save(paths, bomDoc)

        // Nets with connections
        val netDoc =
            NetDocument(
                nets =
                    listOf(
                        Net(
                            name = "GND",
                            connections =
                                listOf(
                                    NetConnection("R1", "1"),
                                    NetConnection("C1", "2"),
                                ),
                        ),
                        Net(
                            name = "VCC",
                            connections = listOf(NetConnection("R1", "2")),
                        ),
                        Net(
                            name = "Signal",
                            connections = listOf(NetConnection("C1", "1")),
                        ),
                    ),
            )
        NetRepository.save(paths, netDoc)

        // Schematic with placement
        val schematicDoc =
            SchematicDocument(
                nodes =
                    listOf(
                        SchematicNode(
                            bomnetId = "node-1",
                            x = 350.0,
                            y = 100.0,
                            rotation = 0.0,
                        ),
                        SchematicNode(
                            bomnetId = "node-2",
                            x = 700.0,
                            y = 200.0,
                            rotation = 90.0,
                        ),
                        // node-3 has no placement
                    ),
            )
        SchematicRepository.save(paths, schematicDoc)

        return paths
    }

    @Test
    fun `testExportMinimalProject`() {
        val paths = createTestProject()
        val options = KiCadExportDialog.ExportOptions(true, true, true)
        val result = KiCadExportRepository.export(paths, "test_project", options)

        // Verify output files exist
        assertNotNull(result.pcbPath)
        assertNotNull(result.proPath)
        assertNotNull(result.netPath)
        assertTrue(Files.exists(result.pcbPath), "PCB file should exist")
        assertTrue(Files.exists(result.proPath), "PRO file should exist")
        assertTrue(Files.exists(result.netPath), "NET file should exist")

        // Verify 2 components exported (one skipped due to missing footprint)
        assertEquals(2, result.componentCount)

        // Verify warnings
        assertTrue(result.warnings.isNotEmpty(), "Should have warnings for missing footprint")
        assertTrue(
            result.warnings.any { it.contains("no KiCAD footprint") },
            "Warning should mention missing footprint",
        )

        // Verify PCB content
        val pcbContent = Files.readString(result.pcbPath)
        assertTrue(pcbContent.contains("(kicad_pcb"), "Should start with kicad_pcb")
        assertTrue(pcbContent.contains("(version 20241021)"), "Should have KiCAD 10 version")
        assertTrue(pcbContent.contains("(layers"), "Should have layers")
        assertTrue(pcbContent.contains("(nets"), "Should have nets")
        assertTrue(pcbContent.contains("(net 1 \"GND\")"), "Should have GND net")
        // Should have modules (components)
        assertTrue(pcbContent.contains("(module"), "Should have module sections")
        assertTrue(pcbContent.contains("(gr_line"), "Should have board outline")
    }

    @Test
    fun `testExportSkipsMissingFootprint`() {
        val paths = createTestProject()
        val options = KiCadExportDialog.ExportOptions(true, true, true)
        val result = KiCadExportRepository.export(paths, "test_project", options)

        // Should have exactly one warning
        assertEquals(1, result.warnings.size)

        // The inductor L1 should NOT be in the exported PCB
        val pcbContent = Files.readString(result.pcbPath)
        assertTrue(
            !pcbContent.contains("Inductor 10uH"),
            "Component without footprint should not be in PCB",
        )
    }

    @Test
    fun `testExportNetlistWithConnections`() {
        val paths = createTestProject()
        val options = KiCadExportDialog.ExportOptions(true, true, true)
        val result = KiCadExportRepository.export(paths, "test_project", options)

        val netContent = Files.readString(result.netPath)

        // Netlist should have components with ref and footprint
        assertTrue(netContent.contains("(comp (ref R1)"), "Should have R1 component")
        assertTrue(netContent.contains("(comp (ref C1)"), "Should have C1 component")
        assertTrue(netContent.contains("(footprint"), "Should have footprint")

        // Netlist should have nets with nodes (refDes.pinNumber)
        assertTrue(netContent.contains("(net (code 1) (name"), "Should have net code")
        assertTrue(netContent.contains("(node (ref"), "Should have node references")
        assertTrue(netContent.contains("(ref \"R1\")"), "Should have R1 reference in node")
        assertTrue(netContent.contains("(pin \"1\")"), "Should have pin 1 in node")
    }

    @Test
    fun `testExportKiCadProJson`() {
        val paths = createTestProject()
        val options = KiCadExportDialog.ExportOptions(true, true, true)
        val result = KiCadExportRepository.export(paths, "test_project", options)

        val proContent = Files.readString(result.proPath)

        // Should be valid JSON with expected fields
        assertTrue(proContent.contains("\"title\""), "Should contain title field")
        assertTrue(proContent.contains("\"test_project\""), "Title should be project name")
        assertTrue(proContent.contains("\"F.Cu\""), "Should contain F.Cu layer")
        assertTrue(proContent.contains("\"B.Cu\""), "Should contain B.Cu layer")
        assertTrue(
            proContent.contains("\"legacy_gerbers\""),
            "Should contain general settings",
        )
        assertTrue(
            proContent.contains("\"net_class_settings\""),
            "Should contain net class settings",
        )
    }

    @Test
    fun `testExportHandlesEmptyBom`() {
        val projectDir = tempDir.resolve("empty_project")
        Files.createDirectories(projectDir)
        Files.createDirectories(projectDir.resolve("components"))

        // Minimal project file
        Files.writeString(
            projectDir.resolve("project.cfproj"),
            """{"name":"EmptyProject","machineName":"empty_project","created":"2026-01-01T00:00:00Z"}""",
        )

        val paths = ProjectPaths(projectDir, "empty_project")
        val options = KiCadExportDialog.ExportOptions(true, true, true)
        val result = KiCadExportRepository.export(paths, "empty_project", options)

        // Should export 0 components without error
        assertEquals(0, result.componentCount)
        assertTrue(Files.exists(result.pcbPath))
        assertTrue(Files.exists(result.proPath))
        assertTrue(Files.exists(result.netPath))
    }
}
