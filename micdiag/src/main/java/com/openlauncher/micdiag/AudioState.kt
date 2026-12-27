package com.openlauncher.micdiag

import android.content.Context
import android.media.AudioManager
import org.json.JSONObject

/**
 * The AudioManager settings the test touches, captured so they can be put back.
 */
data class AudioState(
    val mode: Int,
    val speakerphone: Boolean,
    val sco: Boolean,
    val micMute: Boolean
) {
    fun toJson(): JSONObject = JSONObject()
        .put("mode", mode).put("modeName", modeName(mode))
        .put("speakerphone", speakerphone).put("sco", sco).put("micMute", micMute)

    fun describe(): String =
        "mode=${modeName(mode)} haut-parleur=$speakerphone sco=$sco micro_coupé=$micMute"

    companion object {
        val MODES = listOf(
            "normal" to AudioManager.MODE_NORMAL,
            "in_call" to AudioManager.MODE_IN_CALL,
            "in_communication" to AudioManager.MODE_IN_COMMUNICATION
        )

        fun modeName(mode: Int): String = when (mode) {
            AudioManager.MODE_NORMAL -> "normal"
            AudioManager.MODE_RINGTONE -> "ringtone"
            AudioManager.MODE_IN_CALL -> "in_call"
            AudioManager.MODE_IN_COMMUNICATION -> "in_communication"
            else -> "mode $mode"
        }

        fun fromJson(o: JSONObject) = AudioState(
            o.getInt("mode"), o.getBoolean("speakerphone"), o.getBoolean("sco"), o.getBoolean("micMute")
        )

        private fun am(context: Context) =
            context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

        @Suppress("DEPRECATION")
        fun capture(context: Context): AudioState {
            val a = am(context)
            return AudioState(
                mode = runCatching { a.mode }.getOrDefault(AudioManager.MODE_NORMAL),
                speakerphone = runCatching { a.isSpeakerphoneOn }.getOrDefault(false),
                sco = runCatching { a.isBluetoothScoOn }.getOrDefault(false),
                micMute = runCatching { a.isMicrophoneMute }.getOrDefault(false)
            )
        }

        /** Applies [state], one setting at a time; returns what failed, if anything. */
        @Suppress("DEPRECATION")
        fun apply(context: Context, state: AudioState): List<String> {
            val a = am(context)
            val errors = mutableListOf<String>()
            fun step(name: String, block: () -> Unit) {
                runCatching(block).onFailure { errors += "$name: ${it.javaClass.simpleName} ${it.message}" }
            }
            step("mode") { a.mode = state.mode }
            step("haut-parleur") { a.isSpeakerphoneOn = state.speakerphone }
            step("sco") {
                if (state.sco && !a.isBluetoothScoOn) { a.startBluetoothSco(); a.isBluetoothScoOn = true }
                if (!state.sco && a.isBluetoothScoOn) { a.isBluetoothScoOn = false; a.stopBluetoothSco() }
            }
            step("micro coupé") { a.isMicrophoneMute = state.micMute }
            return errors
        }
    }
}
