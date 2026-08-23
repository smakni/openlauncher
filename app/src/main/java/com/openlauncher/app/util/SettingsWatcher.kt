package com.openlauncher.app.util

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Logs every settings-provider key that ever changes, with nothing to press.
 *
 * SNAPSHOT/COMPARE asked for two taps bracketing the one moment that
 * mattered — reasonable at a desk, not from behind the wheel. This instead
 * polls Settings.System/Global/Secure on a timer for as long as the launcher
 * is running and writes down only what actually moved, with a clock time
 * against it. Drive normally, flip whatever toggle is in question whenever
 * it's convenient, and read the log back later: the line timestamped to that
 * moment names the key.
 */
class SettingsWatcher(private val context: Context) {

    private var job: Job? = null
    private var last: Map<String, String> = emptyMap()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** Idempotent: the launcher process can call this more than once. */
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            last = SettingsDiffProbe.snapshot(context)
            while (true) {
                delay(POLL_MS)
                val now = runCatching { SettingsDiffProbe.snapshot(context) }.getOrNull() ?: continue
                val changes = SettingsDiffProbe.diff(last, now)
                if (changes.isNotEmpty()) append(changes)
                last = now
            }
        }
    }

    /** Idempotent, and safe to call whether or not [start] ever ran. */
    fun stop() {
        job?.cancel()
        job = null
    }

    private fun append(changes: List<Triple<String, String, String>>) = runCatching {
        val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
        val file = File(dir, "settings-watch.log")
        val stamp = timeFormat.format(Date())
        file.appendText(
            buildString {
                changes.forEach { (key, before, after) -> append("$stamp  $key: $before -> $after\n") }
            }
        )
        trim(file)
    }

    /**
     * Caps the log rather than letting it grow across days of ordinary
     * driving. Kept generous: a key worth finding might not get flipped
     * until well after this has started.
     */
    private fun trim(file: File) = runCatching {
        val lines = file.readLines()
        if (lines.size > MAX_LINES) {
            file.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
        }
    }

    private companion object {
        const val POLL_MS = 3000L
        const val MAX_LINES = 6000
    }
}
