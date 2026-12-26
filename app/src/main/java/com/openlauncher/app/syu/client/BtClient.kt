package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue

/**
 * BT (module 2): the head unit's own Bluetooth (HFP, A2DP, PBAP), not the car's.
 * Read-only here; the Bluetooth task builds calls and media on top of this state.
 */
class BtClient(bridge: SyuBridge) :
    SyuModuleClient<BtClient.State>(bridge, SyuModule.BT, State()) {

    data class State(
        /** U_PHONE_STATE (9): FinalBt.PHONE_* values. */
        val phoneState: Int? = null,
        val hfp: Int? = null,
        /** U_A2DP_SINK_STATE (34): FinalBt.A2DP_* values. */
        val a2dpState: Int? = null,
        val pbapState: Int? = null,
        val powerOn: Boolean? = null,
        val phoneName: String? = null,
        val phoneNumber: String? = null,
        val id3Title: String? = null,
        val id3Artist: String? = null,
        val id3Album: String? = null,
        val playState: Int? = null,
        val micMuted: Boolean? = null
    ) {
        val phoneConnected: Boolean?
            get() = phoneState?.let { it >= FinalBt.PHONE_CONNECTED && it != FinalBt.PHONE_PAIR }
    }

    override fun ids(): Collection<Int> = IDS

    override fun reduce(state: State, id: Int, value: SyuValue): State = when (id) {
        FinalBt.U_PHONE_STATE -> value.int?.let { state.copy(phoneState = it) } ?: state
        FinalBt.U_HFP -> value.int?.let { state.copy(hfp = it) } ?: state
        FinalBt.U_A2DP_SINK_STATE -> value.int?.let { state.copy(a2dpState = it) } ?: state
        FinalBt.U_PBAP_STATE -> value.int?.let { state.copy(pbapState = it) } ?: state
        FinalBt.U_BT_POWER_ON -> value.flag()?.let { state.copy(powerOn = it) } ?: state
        FinalBt.U_BTAV_PLAY_STATE -> value.int?.let { state.copy(playState = it) } ?: state
        FinalBt.U_BT_MIC_MUTE -> value.flag()?.let { state.copy(micMuted = it) } ?: state
        FinalBt.U_PHONE_NAME -> state.copy(phoneName = value.string)
        FinalBt.U_PHONE_NUMBER -> state.copy(phoneNumber = value.string)
        FinalBt.U_BTAV_ID3_TITLE -> state.copy(id3Title = value.string)
        FinalBt.U_BTAV_ID3_ARTIST -> state.copy(id3Artist = value.string)
        FinalBt.U_BTAV_ID3_ALBUM -> state.copy(id3Album = value.string)
        else -> state
    }

    companion object {
        val IDS = listOf(
            FinalBt.U_BTAV_ID3_TITLE, FinalBt.U_BTAV_ID3_ARTIST, FinalBt.U_PHONE_NAME,
            FinalBt.U_PHONE_NUMBER, FinalBt.U_PHONE_STATE, FinalBt.U_BTAV_PLAY_STATE,
            FinalBt.U_HFP, FinalBt.U_BTAV_ID3_ALBUM, FinalBt.U_PBAP_STATE,
            FinalBt.U_BT_POWER_ON, FinalBt.U_A2DP_SINK_STATE, FinalBt.U_BT_MIC_MUTE
        )
    }
}
