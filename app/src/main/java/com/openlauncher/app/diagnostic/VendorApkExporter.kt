package com.openlauncher.app.diagnostic

import android.content.Context
import java.io.File

/**
 * Copies a vendor APK out of the system image so its interfaces can be read.
 *
 * The vehicle data on these units sits behind com.syu.ms/ToolkitService, whose
 * AIDL is not published anywhere. Its method signatures cannot be guessed —
 * a binder transaction built against the wrong ones fails silently rather than
 * reporting a mismatch — and the unit has no reachable ADB to pull the APK with.
 *
 * The APK is world readable and its path comes from the package manager, so the
 * launcher can copy it somewhere the file can be collected by hand, and the
 * interface read from the dex instead of guessed at.
 */
object VendorApkExporter {

    /** Packages worth exporting, in the order they are most likely to help. */
    val CANDIDATES = listOf("com.syu.ms", "com.syu.canbus", "com.syu.carradio")

    fun exportDir(context: Context): File =
        File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }

    /**
     * Copies every candidate that is installed, returning a line per package
     * describing what happened — including failures, since a package being
     * absent or unreadable is itself worth knowing.
     */
    fun exportAll(context: Context): List<String> =
        export(context, CANDIDATES, exportDir(context))

    /**
     * Copies each of [packages] that is installed into [dir] as `<package>.apk`,
     * plus its split APKs as `<package>-<split>.apk`, one line per package.
     */
    fun export(context: Context, packages: List<String>, dir: File): List<String> {
        dir.mkdirs()
        return packages.map { pkg ->
            runCatching {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                val target = File(dir, "$pkg.apk")
                copy(File(info.sourceDir), target)
                var size = target.length()
                info.splitSourceDirs.orEmpty().forEach { split ->
                    val f = File(split)
                    val t = File(dir, "$pkg-${f.nameWithoutExtension}.apk")
                    copy(f, t)
                    size += t.length()
                }
                "$pkg -> ${size / 1024} KB (${info.sourceDir})"
            }.getOrElse { "$pkg -> ${it.javaClass.simpleName}" }
        }
    }

    private fun copy(source: File, target: File) {
        source.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
    }
}
