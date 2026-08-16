package com.openlauncher.app.util

import android.content.Context
import java.io.File

/**
 * Finds which settings-provider key moves when something changes in the car's
 * own UI.
 *
 * SyuProbe sweeps the CAN service and catches anything the decoder pushes over
 * Binder, but a toggle inside the vendor's own settings screen — dark mode,
 * for one — has no reason to touch the CAN bus at all. It is Android state,
 * written straight into Settings.System/Global/Secure by the vendor's own app,
 * with no callback to subscribe to. Polling twice and comparing is the only
 * way in: read the tables, do the one thing in question, read them again, and
 * whatever key changed value is the answer.
 */
object SettingsDiffProbe {

    /**
     * Every key across all three tables, table-qualified so a name reused
     * between System and Secure cannot be mistaken for the same key.
     */
    fun snapshot(context: Context): Map<String, String> = buildMap {
        for ((table, uri) in listOf(
            "system" to android.provider.Settings.System.CONTENT_URI,
            "global" to android.provider.Settings.Global.CONTENT_URI,
            "secure" to android.provider.Settings.Secure.CONTENT_URI
        )) {
            runCatching {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameCol = cursor.getColumnIndex("name")
                    val valueCol = cursor.getColumnIndex("value")
                    if (nameCol < 0) return@use
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(nameCol) ?: continue
                        val value = if (valueCol >= 0) cursor.getString(valueCol).orEmpty() else ""
                        put("$table.$key", value)
                    }
                }
            }
        }
    }

    /**
     * Keys present in either snapshot whose value differs between them.
     *
     * A key can also appear or disappear rather than just change value — the
     * vendor app is free to write a row only when it first matters — so both
     * snapshots' key sets are walked, not just the keys common to both.
     */
    fun diff(before: Map<String, String>, after: Map<String, String>): List<Triple<String, String, String>> =
        (before.keys + after.keys).mapNotNull { key ->
            val a = before[key]
            val b = after[key]
            if (a != b) Triple(key, a ?: "(absent)", b ?: "(absent)") else null
        }.sortedBy { it.first }

    /** Writes the diff to the same vendor folder the other probes report into. */
    fun writeReport(context: Context, changes: List<Triple<String, String, String>>): String = runCatching {
        val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
        val file = File(dir, "settings-diff.txt")
        file.writeText(buildString {
            append("Open Launcher — settings snapshot diff\n")
            append("=".repeat(44)).append('\n')
            if (changes.isEmpty()) {
                append("no keys changed between the two snapshots\n")
            } else {
                changes.forEach { (key, before, after) ->
                    append(key).append('\n')
                    append("  before: ").append(before.take(80)).append('\n')
                    append("  after:  ").append(after.take(80)).append('\n')
                }
            }
        })
        "${changes.size} key(s) changed → ${file.absolutePath}"
    }.getOrElse { "report failed: ${it.javaClass.simpleName}" }
}
