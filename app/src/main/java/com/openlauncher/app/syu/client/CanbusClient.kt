package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.EvoqueCan
import com.openlauncher.app.syu.FinalCanbus
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * CANBUS (module 7): live vehicle data from the ZHTD decoder (class
 * `Callback_0450_ZHTD_BWM_CarUi`), replacing the former CanVehicleReader.
 *
 * Subscription only: `get()` answers nothing on this module, and no command is
 * ever sent to it. Two ranges are subscribed — the per-car ids below 256 that
 * the decoder class names ([EvoqueCan]), and the block from 1000 common to every
 * CAN box ([FinalCanbus]).
 *
 * The service pushes on change. A value the car sends once and then holds
 * (outside temperature, fuel) is therefore asked for again, by re-registering
 * the ids still missing, for about twenty minutes after the start — brisk at
 * first, then patient. It is subscription traffic only and stops by itself once
 * everything has answered.
 */
class CanbusClient(bridge: SyuBridge) :
    SyuModuleClient<CanbusClient.State>(bridge, SyuModule.CANBUS, State()) {

    data class State(
        val engineRpm: Int? = null,
        val speedKph: Int? = null,
        /** Raw gear code (per-car id 131); its reverse value is still to be confirmed. */
        val gearRaw: Int? = null,
        val outsideTempC: Double? = null,
        /** Fuel remaining in litres (id 106). This car sends zero and nothing else. */
        val fuelRaw: Int? = null,
        /** The car's own low-fuel lamp (id 163). */
        val lowFuelWarning: Boolean? = null,
        val handbrake: Boolean? = null,
        val dippedBeam: Boolean? = null,
        val mainBeam: Boolean? = null,
        val indicatorLeft: Boolean? = null,
        val indicatorRight: Boolean? = null,
        /** Common block: U_EXIST_TEMP_OUT (1012). */
        val tempSensorPresent: Boolean? = null,
        /** Common block: U_CAR_BT_ON (1015). */
        val carBtOn: Int? = null,
        /** 0450 factory-system ids (109, 110, 111, 159/160), raw; see EvoqueCan. */
        val carUiState: Int? = null,
        val carAudioState: Int? = null,
        val carVoiceState: Int? = null,
        val carCallMinutes: Int? = null,
        val carCallSeconds: Int? = null,
        /** Common block speed / engine speed (1031 / 1032), used only as a fallback. */
        val commonSpeed: Int? = null,
        val commonEngine: Int? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var refreshJob: Job? = null

    override fun ids(): Collection<Int> =
        (0 until EvoqueCan.PER_CAR_ID_COUNT) + (EvoqueCan.COMMON_ID_FIRST..EvoqueCan.COMMON_ID_LAST)

    override fun reduce(state: State, id: Int, value: SyuValue): State {
        val v = value.int ?: return state
        return when (id) {
            EvoqueCan.ID_ENGINE -> state.copy(engineRpm = v)
            EvoqueCan.ID_SPEED -> state.copy(speedKph = v)
            EvoqueCan.ID_GEAR -> state.copy(gearRaw = v)
            EvoqueCan.ID_OUTSIDE_TEMP -> state.copy(outsideTempC = EvoqueCan.outsideTempC(v))
            EvoqueCan.ID_FUEL -> state.copy(fuelRaw = v)
            EvoqueCan.ID_FUEL_WARNING -> state.copy(lowFuelWarning = v != 0)
            EvoqueCan.ID_HANDBRAKE -> state.copy(handbrake = v != 0)
            EvoqueCan.ID_DIPPED -> state.copy(dippedBeam = v != 0)
            EvoqueCan.ID_MAIN_BEAM -> state.copy(mainBeam = v != 0)
            EvoqueCan.ID_INDICATOR_L -> state.copy(indicatorLeft = v != 0)
            EvoqueCan.ID_INDICATOR_R -> state.copy(indicatorRight = v != 0)
            FinalCanbus.U_EXIST_TEMP_OUT -> state.copy(tempSensorPresent = v != 0)
            FinalCanbus.U_CAR_BT_ON -> state.copy(carBtOn = v)
            EvoqueCan.ID_CAR_UI_STATE -> state.copy(carUiState = v)
            EvoqueCan.ID_CAR_AUDIO_STATE -> state.copy(carAudioState = v)
            EvoqueCan.ID_CAR_VOICE_STATE -> state.copy(carVoiceState = v)
            EvoqueCan.ID_CAR_BT_TIME_M -> state.copy(carCallMinutes = v)
            EvoqueCan.ID_CAR_BT_TIME_S -> state.copy(carCallSeconds = v)
            FinalCanbus.U_CUR_SPEED -> state.copy(commonSpeed = v)
            FinalCanbus.U_ENGINE_SPEED -> state.copy(commonEngine = v)
            else -> state
        }
    }

    override fun start() {
        super.start()
        startRefresh()
    }

    override fun stop() {
        refreshJob?.cancel()
        refreshJob = null
        super.stop()
    }

    private fun startRefresh() {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            repeat(REFRESH_ATTEMPTS) { attempt ->
                delay(
                    when {
                        attempt < FAST_ATTEMPTS -> FAST_INTERVAL_MS
                        attempt < BRISK_ATTEMPTS -> REFRESH_INTERVAL_MS
                        else -> SLOW_INTERVAL_MS
                    }
                )
                val missing = missingIds()
                if (missing.isEmpty()) return@launch
                subscription?.refresh(missing)
            }
        }
    }

    private fun missingIds(): List<Int> {
        val s = state.value
        return buildList {
            if (s.outsideTempC == null) add(EvoqueCan.ID_OUTSIDE_TEMP)
            if (s.fuelRaw == null) add(EvoqueCan.ID_FUEL)
            if (s.gearRaw == null) add(EvoqueCan.ID_GEAR)
            if (s.speedKph == null) add(EvoqueCan.ID_SPEED)
            if (s.engineRpm == null) add(EvoqueCan.ID_ENGINE)
        }
    }

    private companion object {
        /** The first seconds after a start, while the decoder is still waking. */
        const val FAST_ATTEMPTS = 8
        const val FAST_INTERVAL_MS = 700L
        const val BRISK_ATTEMPTS = 15
        const val REFRESH_INTERVAL_MS = 4_000L
        /** Once the first minute is up; the engine may not be running yet. */
        const val SLOW_INTERVAL_MS = 30_000L
        /** A minute brisk, then twenty patient. Past that nothing is coming. */
        const val REFRESH_ATTEMPTS = 55
    }
}
