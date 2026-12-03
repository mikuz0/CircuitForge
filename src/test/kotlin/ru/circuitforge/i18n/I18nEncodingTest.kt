package ru.circuitforge.i18n

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class I18nEncodingTest {
    
    @Test
    fun `test RU locale loads with Cyrillic text`() {
        I18n.load(I18n.LocaleType.RU)
        
        val title = I18n.tr("app.title")
        assertTrue(title.contains("Менеджер"), "Title should contain Cyrillic: $title")
        println("app.title = $title")
        
        val workspace = I18n.tr("projects.label.workspace")
        assertTrue(workspace.contains("Рабочая"), "Workspace should contain Cyrillic: $workspace")
        println("projects.label.workspace = $workspace")
        
        val create = I18n.tr("projects.btn.create")
        assertTrue(create.contains("Создать"), "Create should contain Cyrillic: $create")
        println("projects.btn.create = $create")
    }
    
    @Test
    fun `test EN locale still works`() {
        I18n.load(I18n.LocaleType.EN)
        
        val title = I18n.tr("app.title")
        assertEquals("CircuitForge — Project Manager", title)
    }
}
