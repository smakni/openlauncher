package com.openlauncher.app.syu

/**
 * Names for (module, id) pairs, for diagnostics only.
 *
 * On the CANBUS module the Evoque's per-car name wins below 256, because the
 * decoder class redefines those ids; FinalCanbus is only trusted for the common
 * block from 1000 up, and is shown in brackets below 256 so a conflict is visible
 * rather than silently resolved.
 */
object SyuLabels {
    fun label(module: Int, id: Int): String? = when (module) {
        SyuModule.MAIN -> FinalMain.NAMES[id]
        SyuModule.RADIO -> FinalRadio.NAMES[id]
        SyuModule.BT -> FinalBt.NAMES[id]
        SyuModule.SOUND -> FinalSound.NAMES[id]
        SyuModule.CANBUS -> {
            val car = EvoqueCan.label(id)
            val generic = FinalCanbus.NAMES[id]
            when {
                id >= EvoqueCan.COMMON_ID_FIRST -> generic
                car != null && generic != null -> "$car [$generic]"
                else -> car ?: generic?.let { "[$it]" }
            }
        }
        else -> null
    }
}
