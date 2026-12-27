package com.openlauncher.micdiag

import android.content.Context
import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.FinalMain
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuGet
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The microphone side of com.syu.ms, through the launcher's own [SyuBridge].
 *
 * Reads U_MIC_TYPE (MAIN 107), U_MIC_LEVEL (BT 32) and U_BT_MIC_MUTE (BT 49);
 * writes only C_MIC_TYPE (MAIN 71) and, on an explicit tap, C_MIC_LEVEL (BT 23).
 * Every write goes through [SyuBridge.cmd], so [com.openlauncher.app.syu.SyuCommandPolicy]
 * applies: nothing ever reaches module 7, and MAIN refuses anything but 71.
 */
class SyuMic private constructor(context: Context) {

    val bridge: SyuBridge = SyuBridge.get(context)

    private val _micType = MutableStateFlow<SyuValue?>(null)
    /** Last U_MIC_TYPE payload (MAIN 107), as the MCU answered it. */
    val micType: StateFlow<SyuValue?> = _micType

    private val _btMicLevel = MutableStateFlow<SyuValue?>(null)
    /** Last U_MIC_LEVEL payload (BT 32). */
    val btMicLevel: StateFlow<SyuValue?> = _btMicLevel

    private val _btMicMute = MutableStateFlow<SyuValue?>(null)
    val btMicMute: StateFlow<SyuValue?> = _btMicMute

    private var mainSub: SyuBridge.Subscription? = null
    private var btSub: SyuBridge.Subscription? = null
    private var users = 0

    @Synchronized
    fun acquire() {
        if (users++ > 0) return
        bridge.acquire()
        mainSub = bridge.subscribe(SyuModule.MAIN, listOf(FinalMain.U_MIC_TYPE)) { _, _, v ->
            _micType.value = v
        }
        btSub = bridge.subscribe(SyuModule.BT, listOf(FinalBt.U_MIC_LEVEL, FinalBt.U_BT_MIC_MUTE)) { _, id, v ->
            when (id) {
                FinalBt.U_MIC_LEVEL -> _btMicLevel.value = v
                FinalBt.U_BT_MIC_MUTE -> _btMicMute.value = v
            }
        }
    }

    @Synchronized
    fun release() {
        if (users == 0 || --users > 0) return
        mainSub?.close(); mainSub = null
        btSub?.close(); btSub = null
        bridge.release()
    }

    val linked: Boolean get() = bridge.link.value is SyuBridge.Link.Connected

    /** Waits up to [timeoutMs] for the link to com.syu.ms. */
    suspend fun awaitLink(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (!linked && System.currentTimeMillis() < end) delay(200)
        return linked
    }

    /**
     * Sends C_MIC_TYPE [value]. The MCU frame is (1, 12, value + 240), one byte,
     * so only 0..15 can exist; anything else is refused here, before the bridge.
     */
    fun setMicType(value: Int): String {
        if (value !in MIC_TYPE_RANGE) return "refusée : C_MIC_TYPE hors de 0..15 ($value)"
        return describe(bridge.cmd(SyuModule.MAIN, FinalMain.C_MIC_TYPE, intArrayOf(value)))
    }

    /** C_MIC_LEVEL (BT 23), only from the settings screen, never from the sweep. */
    fun setBtMicLevel(value: Int): String =
        describe(bridge.cmd(SyuModule.BT, FinalBt.C_MIC_LEVEL, intArrayOf(value)))

    /** A synchronous get() of U_MIC_TYPE, for when no update has arrived. Not on the main thread. */
    fun getMicType(): String = SyuGet.describe(bridge.get(SyuModule.MAIN, FinalMain.U_MIC_TYPE))

    fun getBtMicLevel(): String = SyuGet.describe(bridge.get(SyuModule.BT, FinalBt.U_MIC_LEVEL))

    /** What the bridge finally did with the last command (sent, lost, error). */
    fun lastCommandResult(module: Int, code: Int): String? =
        bridge.commands.value.lastOrNull { it.module == module && it.code == code }?.result

    /**
     * Waits up to [timeoutMs] for a U_MIC_TYPE update newer than [sinceMs].
     * Null when the MCU did not answer in time.
     */
    suspend fun awaitMicTypeAfter(sinceMs: Long, timeoutMs: Long): SyuValue? {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            _micType.value?.let { if (it.atMs >= sinceMs) return it }
            delay(100)
        }
        return null
    }

    private fun describe(outcome: SyuBridge.CmdOutcome): String = when (outcome) {
        SyuBridge.CmdOutcome.Queued -> "envoyée"
        is SyuBridge.CmdOutcome.Refused -> "refusée : ${outcome.reason}"
    }

    companion object {
        val MIC_TYPE_RANGE = 0..15

        /**
         * The C_MIC_TYPE to send back to reach the state U_MIC_TYPE reported.
         * The reply is either the value itself or the frame byte (value + 240):
         * the reverse does not settle which, so both are accepted.
         */
        fun restoreValueOf(raw: Int?): Int? = when (raw) {
            null -> null
            in MIC_TYPE_RANGE -> raw
            in 240..255 -> raw - 240
            else -> null
        }

        @Volatile private var instance: SyuMic? = null

        fun get(context: Context): SyuMic =
            instance ?: synchronized(this) {
                instance ?: SyuMic(context.applicationContext).also { instance = it }
            }
    }
}
