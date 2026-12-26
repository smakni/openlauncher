package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.FinalMain
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue

/**
 * MAIN (module 0): reverse gear, illumination, ACC, battery, camera, mic.
 *
 * Values are kept raw where their meaning on this unit is not yet confirmed;
 * the unit verification (verif-v2.txt) is what settles them.
 */
class MainClient(bridge: SyuBridge) :
    SyuModuleClient<MainClient.State>(bridge, SyuModule.MAIN, State()) {

    data class State(
        /** U_BACKCAR (12): reverse engaged, as the MCU sees it. */
        val reverse: Boolean? = null,
        /** U_LAMPLET (4): illumination (side lights) on — the real day/night. */
        val lamplet: Boolean? = null,
        /** U_ACC_ON (50). */
        val accOn: Boolean? = null,
        /** U_HANDBRAKE (7). */
        val handbrake: Boolean? = null,
        /** U_CAR_BATTERY_VATAGE (114), raw: scaling not yet confirmed. */
        val batteryRaw: Int? = null,
        /** U_APP_ID (0): the current source, FinalMain APP_ID_* values. */
        val appId: Int? = null,
        val backcarType: Int? = null,
        val signalOn: Int? = null,
        val signalNtscPal: Int? = null,
        val cameraVoltage: Int? = null,
        val cameraAhdEnable: Int? = null,
        val micType: Int? = null,
        /** U_ECARLINK_ON (67): phone projection (CarLink) running — to confirm on the car. */
        val ecarlinkOn: Int? = null,
        /** U_RADAR_* sensors that have answered, by id. */
        val radar: Map<Int, Int> = emptyMap()
    )

    override fun ids(): Collection<Int> = IDS

    override fun reduce(state: State, id: Int, value: SyuValue): State {
        val v = value.int ?: return state
        return when (id) {
            FinalMain.U_BACKCAR -> state.copy(reverse = v != 0)
            FinalMain.U_LAMPLET -> state.copy(lamplet = v != 0)
            FinalMain.U_ACC_ON -> state.copy(accOn = v != 0)
            FinalMain.U_HANDBRAKE -> state.copy(handbrake = v != 0)
            FinalMain.U_CAR_BATTERY_VATAGE -> state.copy(batteryRaw = v)
            FinalMain.U_APP_ID -> state.copy(appId = v)
            FinalMain.U_BACKCAR_TYPE -> state.copy(backcarType = v)
            FinalMain.U_SIGNAL_ON -> state.copy(signalOn = v)
            FinalMain.U_SIGNAL_NTSC_PAL -> state.copy(signalNtscPal = v)
            FinalMain.U_CAMERA_VOTAGE -> state.copy(cameraVoltage = v)
            FinalMain.U_CAMERA_AHD_ENABLE -> state.copy(cameraAhdEnable = v)
            FinalMain.U_MIC_TYPE -> state.copy(micType = v)
            FinalMain.U_ECARLINK_ON -> state.copy(ecarlinkOn = v)
            in RADAR_IDS -> state.copy(radar = state.radar + (id to v))
            else -> state
        }
    }

    /**
     * C_MIC_TYPE (MAIN 71) — the only MAIN command the app may send
     * (SyuCommandPolicy). Called from the microphone setting, after the user has
     * confirmed; what each value selects is still to be measured on the car.
     */
    fun setMicType(value: Int): SyuBridge.CmdOutcome =
        bridge.cmd(SyuModule.MAIN, FinalMain.C_MIC_TYPE, intArrayOf(value))

    companion object {
        val RADAR_IDS: Set<Int> = (FinalMain.U_RADAR_FL..FinalMain.U_RADAR_RR).toSet() +
            (FinalMain.U_RADAR_RSF..FinalMain.U_RADAR_LSB).toSet()

        val IDS: List<Int> = listOf(
            FinalMain.U_APP_ID,
            FinalMain.U_LAMPLET,
            FinalMain.U_HANDBRAKE,
            FinalMain.U_BACKCAR,
            FinalMain.U_TEMP_OUT,
            FinalMain.U_BACKCAR_TYPE,
            FinalMain.U_ACC_ON,
            FinalMain.U_SIGNAL_ON,
            FinalMain.U_SIGNAL_NTSC_PAL,
            FinalMain.U_MIC_TYPE,
            FinalMain.U_ECARLINK_ON,
            FinalMain.U_CAR_BATTERY_VATAGE,
            FinalMain.U_CAMERA_VOTAGE,
            FinalMain.U_CAMERA_AHD_ENABLE
        ) + RADAR_IDS
    }
}
