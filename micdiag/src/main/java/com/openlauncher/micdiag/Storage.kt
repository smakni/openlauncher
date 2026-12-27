package com.openlauncher.micdiag

import android.content.Context
import android.os.Environment
import java.io.File

/**
 * Where reports go: /sdcard/MicDiag/ when the unit lets this app write there,
 * otherwise the app's own external folder (Android/data/com.openlauncher.micdiag/files/MicDiag),
 * which a file manager can still reach. The report always states which one.
 */
object Storage {

    @Suppress("DEPRECATION")
    fun publicDir(): File = File(Environment.getExternalStorageDirectory(), "MicDiag")

    fun dir(context: Context): File {
        val pub = publicDir()
        if (writable(pub)) return pub
        val private = File(context.getExternalFilesDir(null) ?: context.filesDir, "MicDiag")
        private.mkdirs()
        return private
    }

    fun publicWritable(): Boolean = writable(publicDir())

    private fun writable(dir: File): Boolean = runCatching {
        dir.mkdirs()
        val probe = File(dir, ".probe")
        probe.writeText("ok")
        probe.delete()
        true
    }.getOrDefault(false)
}
