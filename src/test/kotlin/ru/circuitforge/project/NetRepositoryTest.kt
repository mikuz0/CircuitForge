package ru.circuitforge.project

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files

class NetRepositoryTest {
    @TempDir
    lateinit var tempDir: java.nio.file.Path

    private fun setupProjectPaths(): ProjectPaths {
        val projectDir = tempDir.resolve("testproject")
        Files.createDirectories(projectDir.resolve("components"))
        return ProjectPaths(projectDir, "testproject")
    }

    @Test
    fun `testLoadEmpty`() {
        val paths = setupProjectPaths()

        val doc = NetRepository.load(paths)

        assertEquals(1, doc.schemaVersion)
        assertTrue(doc.nets.isEmpty())
    }

    @Test
    fun `testSaveAndLoad`() {
        val paths = setupProjectPaths()

        // Создаём компоненты с refDes для валидации
        val comp1Path = paths.projectDir.resolve("components").resolve("resistor-0603.cfcomp")
        ComponentRepository.save(
            comp1Path,
            Component(
                schemaVersion = 1, name = "Resistor 0603", description = "", refPrefix = "R", refDes = "R1",
                ports = listOf(Port(1, "1", "A", ""), Port(2, "2", "B", "")),
            ),
        )

        val comp2Path = paths.projectDir.resolve("components").resolve("capacitor-10uf.cfcomp")
        ComponentRepository.save(
            comp2Path,
            Component(
                schemaVersion = 1, name = "Capacitor 10uF", description = "", refPrefix = "C", refDes = "C1",
                ports = listOf(Port(1, "1", "A", ""), Port(2, "2", "B", "")),
            ),
        )

        // Создаём BOM с реальными componentId из компонентов
        val comp1 = ComponentRepository.load(comp1Path)
        val comp2 = ComponentRepository.load(comp2Path)
        val bomDoc =
            BomDocument(
                schemaVersion = 1,
                items =
                    listOf(
                        BomItem(
                            number = 1,
                            componentId = comp1.id,
                            componentSlug = "resistor-0603",
                            comment = "",
                        ),
                        BomItem(
                            number = 2,
                            componentId = comp2.id,
                            componentSlug = "capacitor-10uf",
                            comment = "",
                        ),
                    ),
            )
        BomRepository.save(paths, bomDoc)

        val doc =
            NetDocument(
                schemaVersion = 1,
                nets =
                    listOf(
                        Net(
                            name = "VCC",
                            connections =
                                listOf(
                                    NetConnection(refDes = "R1", pinNumber = "1"),
                                    NetConnection(refDes = "C1", pinNumber = "1"),
                                ),
                        ),
                        Net(
                            name = "GND",
                            connections =
                                listOf(
                                    NetConnection(refDes = "C1", pinNumber = "2"),
                                ),
                        ),
                    ),
            )

        NetRepository.save(paths, doc)

        val loaded = NetRepository.load(paths)
        assertEquals(2, loaded.nets.size)
        assertEquals("VCC", loaded.nets[0].name)
        assertEquals(2, loaded.nets[0].connections.size)
        assertEquals("GND", loaded.nets[1].name)
        assertEquals(1, loaded.nets[1].connections.size)
    }

    @Test
    fun `testValidateDuplicateNetNames`() {
        val paths = setupProjectPaths()

        val doc =
            NetDocument(
                schemaVersion = 1,
                nets =
                    listOf(
                        Net(name = "NET1", connections = emptyList()),
                        Net(name = "NET1", connections = emptyList()),
                    ),
            )

        val errors = NetRepository.validate(doc, paths)
        assertTrue(errors.any { it.contains("Duplicate net name") })
    }

    @Test
    fun `testValidateEmptyRefDes`() {
        val paths = setupProjectPaths()

        // Создаём компоненты с refDes для загрузки в кэш
        val comp1Path = paths.projectDir.resolve("components").resolve("resistor-0603.cfcomp")
        ComponentRepository.save(
            comp1Path,
            Component(
                schemaVersion = 1, name = "Resistor 0603", description = "", refPrefix = "R", refDes = "R1",
                ports = listOf(Port(1, "1", "A", "")),
            ),
        )

        val doc =
            NetDocument(
                schemaVersion = 1,
                nets =
                    listOf(
                        Net(
                            name = "NET1",
                            connections =
                                listOf(
                                    NetConnection(refDes = "", pinNumber = "1"),
                                ),
                        ),
                    ),
            )

        val errors = NetRepository.validate(doc, paths)
        assertTrue(errors.any { it.contains("empty refDes") })
    }

    @Test
    fun `testValidateRefDesNotInBom`() {
        val paths = setupProjectPaths()

        // Создаём компоненты с refDes для загрузки в кэш
        val comp1Path = paths.projectDir.resolve("components").resolve("resistor-0603.cfcomp")
        ComponentRepository.save(
            comp1Path,
            Component(
                schemaVersion = 1, name = "Resistor 0603", description = "", refPrefix = "R", refDes = "R1",
                ports = listOf(Port(1, "1", "A", "")),
            ),
        )

        val doc =
            NetDocument(
                schemaVersion = 1,
                nets =
                    listOf(
                        Net(
                            name = "NET1",
                            connections =
                                listOf(
                                    NetConnection(refDes = "X99", pinNumber = "1"),
                                ),
                        ),
                    ),
            )

        val errors = NetRepository.validate(doc, paths)
        assertTrue(errors.any { it.contains("not found in BOM") })
    }

    @Test
    fun `testValidateEmptyPinNumber`() {
        val paths = setupProjectPaths()

        // Создаём компоненты с refDes для загрузки в кэш
        val comp1Path = paths.projectDir.resolve("components").resolve("resistor-0603.cfcomp")
        ComponentRepository.save(
            comp1Path,
            Component(
                schemaVersion = 1, name = "Resistor 0603", description = "", refPrefix = "R", refDes = "R1",
                ports = listOf(Port(1, "1", "A", "")),
            ),
        )

        // Создаём BOM с реальным componentId из компонента
        val comp = ComponentRepository.load(comp1Path)
        BomRepository.save(
            paths,
            BomDocument(
                schemaVersion = 1,
                items = listOf(BomItem(number = 1, componentId = comp.id, componentSlug = "resistor-0603", comment = "")),
            ),
        )

        val doc =
            NetDocument(
                schemaVersion = 1,
                nets =
                    listOf(
                        Net(
                            name = "NET1",
                            connections =
                                listOf(
                                    NetConnection(refDes = "R1", pinNumber = ""),
                                ),
                        ),
                    ),
            )

        val errors = NetRepository.validate(doc, paths)
        assertTrue(errors.any { it.contains("empty pinNumber") })
    }

    @Test
    fun `testValidateValidNets`() {
        val paths = setupProjectPaths()

        // Создаём компоненты с правильными пинами и refDes
        val comp1Path = paths.projectDir.resolve("components").resolve("resistor-0603.cfcomp")
        ComponentRepository.save(
            comp1Path,
            Component(
                schemaVersion = 1, name = "Resistor 0603", description = "", refPrefix = "R", refDes = "R1",
                ports = listOf(Port(1, "1", "A", ""), Port(2, "2", "B", "")),
            ),
        )

        val comp2Path = paths.projectDir.resolve("components").resolve("capacitor-10uf.cfcomp")
        ComponentRepository.save(
            comp2Path,
            Component(
                schemaVersion = 1, name = "Capacitor 10uF", description = "", refPrefix = "C", refDes = "C1",
                ports = listOf(Port(1, "1", "A", ""), Port(2, "2", "B", "")),
            ),
        )

        // Создаём BOM с реальными componentId из компонентов
        val comp1 = ComponentRepository.load(comp1Path)
        val comp2 = ComponentRepository.load(comp2Path)
        BomRepository.save(
            paths,
            BomDocument(
                schemaVersion = 1,
                items =
                    listOf(
                        BomItem(number = 1, componentId = comp1.id, componentSlug = "resistor-0603", comment = ""),
                        BomItem(number = 2, componentId = comp2.id, componentSlug = "capacitor-10uf", comment = ""),
                    ),
            ),
        )

        val doc =
            NetDocument(
                schemaVersion = 1,
                nets =
                    listOf(
                        Net(
                            name = "VCC",
                            connections =
                                listOf(
                                    NetConnection(refDes = "R1", pinNumber = "1"),
                                    NetConnection(refDes = "C1", pinNumber = "1"),
                                ),
                        ),
                    ),
            )

        val errors = NetRepository.validate(doc, paths)
        assertTrue(errors.isEmpty(), "Ожидаем валидный netlist: $errors")
    }

    @Test
    fun `testFilePathUsesMachineNamePrefix`() {
        val paths = setupProjectPaths()

        val doc = NetDocument(schemaVersion = 1, nets = emptyList())
        NetRepository.save(paths, doc)

        assertTrue(Files.exists(paths.nets), "Файл nets должен существовать")
        assertEquals("testproject.nets.json", paths.nets.fileName.toString())
    }
}
