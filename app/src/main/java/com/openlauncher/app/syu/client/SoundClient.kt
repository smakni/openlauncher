package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.FinalSound
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue

/**
 * SOUND (module 4): the head unit's own volume (U_VOL = 2, confirmed on the car),
 * mute and current audio source.
 *
 * The car's volume (per-car id 137) is not sent by the Evoque: this installation
 * feeds the original audio over AUX, see docs/vehicle-data.md.
 */
class SoundClient(bridge: SyuBridge) :
    SyuModuleClient<SoundClient.State>(bridge, SyuModule.SOUND, State()) {

    data class State(
        val volume: Int? = null,
        val muted: Boolean? = null,
        /** U_SB (12): SB_RADIO 0, SB_DVD 1, SB_BTPHONE 2, SB_BTAV 3, SB_PLAYER 6, SB_NAVI 7… */
        val source: Int? = null,
        val eqMode: Int? = null,
        val loudness: Int? = null,
        val amp: Int? = null
    )

    override fun ids(): Collection<Int> = IDS

    override fun reduce(state: State, id: Int, value: SyuValue): State {
        val v = value.int ?: return state
        return when (id) {
            FinalSound.U_VOL -> state.copy(volume = v)
            FinalSound.U_MUTE -> state.copy(muted = v != 0)
            FinalSound.U_SB -> state.copy(source = v)
            FinalSound.U_EQ_MODE -> state.copy(eqMode = v)
            FinalSound.U_LOUD -> state.copy(loudness = v)
            FinalSound.U_AMP -> state.copy(amp = v)
            else -> state
        }
    }

    companion object {
        val IDS = listOf(
            FinalSound.U_VOL, FinalSound.U_MUTE, FinalSound.U_DEF_VOL, FinalSound.U_BACKCAR_MUTE,
            FinalSound.U_BAL_FADE, FinalSound.U_EQ_MODE, FinalSound.U_LOUD, FinalSound.U_SB,
            FinalSound.U_AMP
        )
    }
}
