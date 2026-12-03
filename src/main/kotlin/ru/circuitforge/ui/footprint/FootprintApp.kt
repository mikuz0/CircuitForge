package ru.circuitforge.ui.footprint

import ru.circuitforge.ui.common.ModuleLauncher

/**
 * Standalone launcher для модуля назначения Footprint.
 * Usage: FootprintApp [project_path]
 */
object FootprintApp {
    @JvmStatic
    fun main(args: Array<String>) {
        ModuleLauncher.run({ FootprintWindow() }, args)
    }
}
