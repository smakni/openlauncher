package com.openlauncher.app.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openlauncher.app.data.SettingsRepository
import com.openlauncher.app.model.ObdStatus
import com.openlauncher.app.model.VehicleState
import com.openlauncher.app.obd.ObdManager
import com.openlauncher.app.syu.EvoqueCan
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.client.BtClient
import com.openlauncher.app.syu.client.CanbusClient
import com.openlauncher.app.syu.client.MainClient
import com.openlauncher.app.syu.client.RadioClient
import com.openlauncher.app.syu.client.SoundClient
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * How long a remembered outside temperature stays worth showing.
 *
 * Long enough to cover a stop for fuel or a night's parking in settled weather,
 * short enough that yesterday's warm afternoon is never presented as this
 * morning's frost.
 */
private const val REMEMBERED_TEMP_MAX_AGE_MS = 3L * 60 * 60 * 1000

/**
 * Everything the launcher knows about the car: the head unit modules through
 * [SyuBridge], and the optional OBD dongle.
 *
 * Split out of LauncherViewModel, which keeps settings, layout, apps, media,
 * weather and map. The phone (screen, widget, call overlay) uses [bt] and
 * [phone]; the microphone setting uses [main] and [setMicType].
 */
class VehicleViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val obdMgr = ObdManager(application)

    val bridge: SyuBridge = SyuBridge.get(application)

    private val mainClient = MainClient(bridge)
    private val soundClient = SoundClient(bridge)
    private val btClient = BtClient(bridge)
    private val canbusClient = CanbusClient(bridge)
    private val radioClient = RadioClient(bridge)

    val link: StateFlow<SyuBridge.Link> = bridge.link
    val main: StateFlow<MainClient.State> = mainClient.state
    val sound: StateFlow<SoundClient.State> = soundClient.state
    val bt: StateFlow<BtClient.State> = btClient.state
    val canbus: StateFlow<CanbusClient.State> = canbusClient.state
    val radio: StateFlow<RadioClient.State> = radioClient.state

    val obdStatus: StateFlow<ObdStatus> = obdMgr.status

    /**
     * The head unit's Bluetooth phone: state in [bt], commands here (dial, answer,
     * hang up, music keys, pairing, phone book). Every command is a user's tap.
     */
    val phone: BtClient get() = btClient

    /** Payloads of the BT list events, for the phone screen's technical panel. */
    val btRawLists get() = btClient.rawLists

    /** The commands sent to the head unit, newest last (diagnostics). */
    val commands get() = bridge.commands

    /** C_MIC_TYPE (MAIN 71). Only after the user confirmed, see PhoneScreen. */
    fun setMicType(value: Int) = mainClient.setMicType(value)

    /** Diagnostic tools, kept here so they survive the screen (the reverse camera covers it). */
    val verification = com.openlauncher.app.diagnostic.UnitVerification(application)
    val probe = com.openlauncher.app.diagnostic.SyuProbe(application)
    private var probeStarted = false

    fun startProbe() { if (!probeStarted) { probeStarted = true; probe.start() } }
    fun stopProbe() { if (probeStarted) { probeStarted = false; probe.stop() } }
    val probeRunning: Boolean get() = probeStarted

    /**
     * Engine data from whichever source has it.
     *
     * The dongle wins where it answers, because it reads the ECU directly and
     * carries readings the decoder has no id for at all — coolant, boost, load.
     * The decoder needs no adapter, so it fills in underneath; on a car with no
     * dongle fitted it is the only source.
     */
    val vehicle: StateFlow<VehicleState> =
        combine(obdMgr.vehicle, canbusClient.state, bridge.link, settingsRepo.settingsFlow) { obd, can, link, prefs ->
            // Falls back to the temperature last seen, if it was seen recently.
            // The decoder sends this only when it changes, so on a car that has
            // been sitting there is nothing to send. An hour old is still a better
            // answer than none; a day old is not an answer at all.
            val remembered = prefs.lastAmbientTempC.toDouble()
                .takeIf {
                    prefs.lastAmbientTempAtMs > 0L &&
                        System.currentTimeMillis() - prefs.lastAmbientTempAtMs < REMEMBERED_TEMP_MAX_AGE_MS
                }
            obd.copy(
                rpm = obd.rpm ?: can.engineRpm,
                speedKph = obd.speedKph ?: can.speedKph,
                ambientTempC = can.outsideTempC ?: remembered,
                fuelLevelPct = obd.fuelLevelPct,
                fuelLitresCan = can.fuelRaw?.let { EvoqueCan.fuelLitres(it) },
                lowFuelWarning = can.lowFuelWarning,
                canConnected = link is SyuBridge.Link.Connected,
                tempSensorPresent = can.tempSensorPresent
            )
        }.stateIn(viewModelScope, SharingStarted.Eagerly, VehicleState())

    /**
     * Paired adapters as (MAC, display name). Empty rather than throwing when
     * BLUETOOTH_CONNECT has not been granted yet.
     */
    fun pairedObdAdapters(): List<Pair<String, String>> = runCatching {
        obdMgr.bondedAdapters().map { it.address to (it.name ?: it.address) }
    }.getOrDefault(emptyList())

    /** Keeps the last outside temperature, so the next start has one to show. */
    private fun rememberAmbientTemperature() {
        viewModelScope.launch {
            canbusClient.state
                .map { it.outsideTempC }
                .filterNotNull()
                .distinctUntilChanged()
                .collect { celsius ->
                    settingsRepo.updateSettings {
                        it.copy(
                            lastAmbientTempC = celsius.toFloat(),
                            lastAmbientTempAtMs = System.currentTimeMillis()
                        )
                    }
                }
        }
    }

    init {
        // Bound for the life of the view model. The decoder reports whether or
        // not a dongle is fitted, so there is nothing to wait for.
        bridge.acquire()
        listOf(mainClient, soundClient, btClient, canbusClient, radioClient)
            .forEach { runCatching { it.start() } }
        rememberAmbientTemperature()

        // Follow the OBD settings rather than starting the link once: changing
        // the adapter or the fuel type rebuilds the connection, and turning the
        // feature off releases the socket.
        viewModelScope.launch {
            settingsRepo.settingsFlow
                .map { Triple(it.obdEnabled, it.obdDeviceMac, it.fuelType) }
                .distinctUntilChanged()
                .collect { (enabled, mac, fuelType) ->
                    if (enabled && mac.isNotBlank()) obdMgr.start(mac, fuelType) else obdMgr.stop()
                }
        }
    }

    override fun onCleared() {
        listOf(mainClient, soundClient, btClient, canbusClient, radioClient)
            .forEach { runCatching { it.stop() } }
        if (probeStarted) runCatching { probe.stop() }
        runCatching { verification.finish() }
        bridge.release()
        obdMgr.stop()
        super.onCleared()
    }
}
