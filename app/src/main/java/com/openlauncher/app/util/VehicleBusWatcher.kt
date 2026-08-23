package com.openlauncher.app.util

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.syu.ipc.IModuleCallback
import com.syu.ipc.IRemoteModule
import com.syu.ipc.IRemoteToolkit
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Logs every id, on every module, that ever changes — for as long as the
 * launcher is running, with nothing asked of the driver.
 *
 * SyuProbe already sweeps this widely, but only for the length of a manual
 * capture someone remembered to arm before the moment in question. A signal
 * that fires with nobody looking — a warning lamp lighting on a cold start,
 * the car's own dark-mode toggle, whatever moves when reverse engages — is
 * invisible to that. This binds once at launch and stays bound: whatever
 * happens in the car leaves a timestamped line whether or not it was
 * expected, and the log can be read back after the fact instead of having to
 * be watched as it happens.
 *
 * Independent of CanVehicleReader's own binding. The two overlap on module 7,
 * which costs a second set of callbacks on the ids already read for real —
 * cheap next to covering the other seventeen modules at all.
 */
class VehicleBusWatcher(private val context: Context) {

    private var toolkit: IRemoteToolkit? = null
    /** Held with the module and id they were registered under — both are needed to unregister. */
    private val callbacks = mutableListOf<Triple<IRemoteModule, Int, IModuleCallback>>()

    /** Last rendered value per (module, id), so only genuine changes are written. */
    private val last = HashMap<Pair<Int, Int>, String>()
    /**
     * When each (module, id) last wrote a line, so one relentless id cannot
     * fill the whole retained log by itself.
     *
     * Not every id that "changes" is saying something new: the raw relay id
     * and a few counters carry a checksum or tick that moves on nearly every
     * message, so the value-only check above never treats two of them as the
     * same. Left alone, those alone can push out thousands of lines a
     * minute, and a trim keeps only what is most recent — so an hour of
     * driving with nothing else wrong could still surface as the last ninety
     * seconds by the time anyone reads it back.
     */
    private val lastWrite = HashMap<Pair<Int, Int>, Long>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private var linesSinceTrim = 0
    @Volatile private var bound = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            toolkit = IRemoteToolkit.Stub.asInterface(binder)
            // onServiceConnected runs on the main thread, and sweep() is
            // several thousand synchronous register() calls — one per id on
            // every module. Run on the UI thread, that is the launcher
            // hanging on launch for however long that many binder round
            // trips takes; a background thread costs nothing since nothing
            // here depends on the result being ready by any particular time.
            Thread(::sweep, "vehicle-bus-sweep").start()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            toolkit = null
        }
    }

    /** Idempotent: the launcher process can call this more than once. */
    fun start() {
        if (bound) return
        val intent = Intent(TOOLKIT_ACTION).apply { setPackage(TOOLKIT_PACKAGE) }
        val ok = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
            .getOrDefault(false)
        bound = ok
    }

    /**
     * Idempotent, and safe to call whether or not [start] ever ran.
     *
     * Unregistering every callback rather than just unbinding: the service is
     * shared with CanVehicleReader's own binding, and an unregister sent
     * against a dead binder is a no-op, so there is nothing to lose by trying
     * even after the connection is already gone.
     */
    fun stop() {
        if (!bound) return
        bound = false
        synchronized(this) {
            callbacks.forEach { (remote, id, callback) ->
                runCatching { remote.unregister(callback, id) }
            }
            callbacks.clear()
        }
        runCatching { context.unbindService(connection) }
        toolkit = null
    }

    private fun sweep() {
        val toolkit = this.toolkit ?: return
        for (module in 0 until VendorIds.MODULE_COUNT) {
            val remote = runCatching { toolkit.getRemoteModule(module) }.getOrNull() ?: continue
            // The common block only exists on the canbus module — it is a
            // second range on the same remote, not a module of its own.
            val ids = if (module == VendorIds.CANBUS_MODULE) {
                (0 until ID_COUNT) + (COMMON_ID_FIRST..COMMON_ID_LAST)
            } else {
                0 until ID_COUNT
            }
            for (id in ids) {
                val callback = object : IModuleCallback.Stub() {
                    override fun update(
                        updateId: Int,
                        ints: IntArray?,
                        floats: FloatArray?,
                        strings: Array<String>?
                    ) {
                        onUpdate(module, updateId, ints, floats, strings)
                    }
                }
                runCatching { remote.register(callback, id, 1) }
                    .onSuccess { synchronized(this) { callbacks += Triple(remote, id, callback) } }
            }
        }
    }

    private fun onUpdate(module: Int, id: Int, ints: IntArray?, floats: FloatArray?, strings: Array<String>?) {
        val rendered = buildString {
            ints?.takeIf { it.isNotEmpty() }?.let { append("ints=").append(it.toList()) }
            floats?.takeIf { it.isNotEmpty() }?.let { append(" floats=").append(it.toList()) }
            strings?.filterNotNull()?.takeIf { it.isNotEmpty() }?.let { append(" strings=").append(it) }
        }
        if (rendered.isEmpty()) return

        // Updates arrive on separate binder threads per id; the map and the
        // file both need one writer at a time or two changes at once can
        // interleave into a corrupt line.
        synchronized(this) {
            val key = module to id
            if (last[key] == rendered) return
            last[key] = rendered

            // A real but unhelpful change still gets throttled: the id keeps
            // whatever it just became, so the next line for it — whenever it
            // comes — reflects the current state rather than a stale one.
            val now = System.currentTimeMillis()
            if (now - (lastWrite[key] ?: 0L) < WRITE_INTERVAL_MS) return
            lastWrite[key] = now

            append(module, id, rendered)
        }
    }

    private fun append(module: Int, id: Int, rendered: String) = runCatching {
        val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
        val file = File(dir, "canbus-watch.log")
        val name = VendorIds.MODULE_NAMES[module] ?: "m$module"
        val label = VendorIds.label(module, id)?.let { " ($it)" } ?: ""
        file.appendText("${timeFormat.format(Date())}  $name id$id$label: $rendered\n")
        // Checked by size rather than reading the file on every line: this
        // fires once per genuine change, which on the busier modules is often
        // enough that re-reading thousands of lines each time would matter.
        if (file.length() > MAX_BYTES && ++linesSinceTrim >= TRIM_EVERY) {
            linesSinceTrim = 0
            val lines = file.readLines()
            if (lines.size > MAX_LINES) {
                file.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
            }
        }
    }

    private companion object {
        const val TOOLKIT_PACKAGE = "com.syu.ms"
        const val TOOLKIT_ACTION = "com.syu.ms.toolkit"

        const val ID_COUNT = 256
        const val COMMON_ID_FIRST = 1000
        const val COMMON_ID_LAST = 1099

        const val MAX_BYTES = 6_000_000L
        const val MAX_LINES = 50_000
        const val TRIM_EVERY = 100
        /** How rarely the same id can write, even while genuinely changing. */
        const val WRITE_INTERVAL_MS = 3_000L
    }
}
