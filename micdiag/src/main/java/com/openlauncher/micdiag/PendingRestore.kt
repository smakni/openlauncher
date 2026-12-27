package com.openlauncher.micdiag

import android.content.Context
import org.json.JSONObject

/**
 * The starting state of a sweep, kept on disk until it has been put back.
 *
 * The sweep restores in a finally block, which covers errors and the Stop
 * button, but not the process dying — and opening the audio HAL many times is
 * exactly what took the launcher down once. So the state is saved before the
 * first change and cleared only after the restore: if it is still there when
 * the app starts, the previous run died midway and the app restores it then.
 */
object PendingRestore {

    private const val PREFS = "micdiag"
    private const val KEY = "pending_restore"

    data class State(val micType: Int?, val audio: AudioState, val startedAt: String)

    fun save(context: Context, state: State) {
        val o = JSONObject()
            .put("micType", state.micType ?: JSONObject.NULL)
            .put("audio", state.audio.toJson())
            .put("startedAt", state.startedAt)
        prefs(context).edit().putString(KEY, o.toString()).commit()
    }

    fun load(context: Context): State? = runCatching {
        val s = prefs(context).getString(KEY, null) ?: return null
        val o = JSONObject(s)
        State(
            micType = if (o.isNull("micType")) null else o.getInt("micType"),
            audio = AudioState.fromJson(o.getJSONObject("audio")),
            startedAt = o.optString("startedAt")
        )
    }.getOrNull()

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).commit()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
