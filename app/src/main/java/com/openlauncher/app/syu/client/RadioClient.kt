package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.FinalRadio
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue

/**
 * RADIO (module 1): the unit's tuner, read-only. Constants from the vendor's
 * FinalRadio, not yet confirmed on this unit — the verification report says
 * whether they answer. Not shown in the UI yet: the radio widget still mirrors
 * the radio app's MediaSession, as before.
 */
class RadioClient(bridge: SyuBridge) :
    SyuModuleClient<RadioClient.State>(bridge, SyuModule.RADIO, State()) {

    data class State(
        val band: Int? = null,
        val freq: Int? = null,
        val area: Int? = null,
        val channel: Int? = null,
        val psText: String? = null,
        val rdsText: String? = null,
        val stereo: Boolean? = null
    )

    override fun ids(): Collection<Int> = FinalRadio.NAMES.keys

    override fun reduce(state: State, id: Int, value: SyuValue): State = when (id) {
        FinalRadio.U_BAND -> value.int?.let { state.copy(band = it) } ?: state
        FinalRadio.U_FREQ -> value.int?.let { state.copy(freq = it) } ?: state
        FinalRadio.U_AREA -> value.int?.let { state.copy(area = it) } ?: state
        FinalRadio.U_CHANNEL -> value.int?.let { state.copy(channel = it) } ?: state
        FinalRadio.U_STEREO -> value.flag()?.let { state.copy(stereo = it) } ?: state
        FinalRadio.U_PS_TEXT -> state.copy(psText = value.string)
        FinalRadio.U_RDS_TEXT -> state.copy(rdsText = value.string)
        else -> state
    }
}
