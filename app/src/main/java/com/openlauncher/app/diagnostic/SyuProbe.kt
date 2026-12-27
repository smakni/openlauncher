package com.openlauncher.app.diagnostic

import android.content.Context
import com.openlauncher.app.syu.SyuBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Sweeps the vendor service for whatever it will report.
 *
 * The interface is now known exactly, but the meaning of its identifiers is not:
 * module numbers and data ids differ between CAN box models, so the id carrying
 * outside temperature on one vehicle means nothing on another. There is no table
 * to look them up in — they have to be found on the car itself.
 *
 * So this registers a callback across a range of modules and ids and records
 * every value that arrives. Reading the result twice, with something changed in
 * between — headlights on, volume turned, engine started — is what identifies an
 * id: only the one that tracks the change is the one being looked for.
 *
 * Goes through the shared [SyuBridge]: no bind of its own, register with the
 * flag 1 (values held by the service arrive at once), and only subscriptions —
 * never a command.
 */
class SyuProbe(private val context: Context) {

    data class Reading(
        val module: Int,
        val id: Int,
        val ints: List<Int>,
        val floats: List<Float>,
        val strings: List<String>
    )

    private val _status = MutableStateFlow("idle")
    val status: StateFlow<String> = _status

    /**
     * Current values, published as they arrive.
     *
     * Watching a value move while turning the knob that causes it identifies an
     * id immediately, where comparing exported files cannot: it needs one action
     * at a time and a round trip per guess.
     */
    private val _live = MutableStateFlow<List<Reading>>(emptyList())
    val live: StateFlow<List<Reading>> = _live

    /** When each id last changed, so the display can show what just moved. */
    private val _lastChangedAt = MutableStateFlow<Map<Pair<Int, Int>, Long>>(emptyMap())
    val lastChangedAt: StateFlow<Map<Pair<Int, Int>, Long>> = _lastChangedAt

    private val readings = linkedMapOf<Pair<Int, Int>, Reading>()

    /**
     * Every update in the order it arrived, with the time since the sweep began.
     *
     * Two snapshots only separate values that differ between them, which fails
     * the moment more than one thing is changed — and changing one thing at a
     * time, six times over, is not a reasonable thing to ask of someone sitting
     * in a car. A timeline lets everything happen in one session: say roughly
     * when each thing was done and the ids that moved at that moment are the
     * answer.
     */
    private val timeline = mutableListOf<Pair<Long, Reading>>()

    /**
     * Isolates one action instead of asking anyone to read a moving list.
     *
     * Watching values scroll works at a desk and not in a car: dozens of ids
     * re-send constantly, the interesting one is on screen for a moment, and it
     * has to be spotted while operating the control that caused it. Arming a
     * capture, performing the action, then stopping turns that into a question
     * with an answer — whatever changed inside the window, and nothing else.
     */
    private var captureFromMs: Long? = null

    private val _capturing = MutableStateFlow(false)
    val capturing: StateFlow<Boolean> = _capturing

    /** What moved during the last capture, newest first. Empty until one ends. */
    private val _captured = MutableStateFlow<List<Reading>>(emptyList())
    val captured: StateFlow<List<Reading>> = _captured
    private var startedAtMs = 0L
    private val bridge = SyuBridge.get(context)
    private val subscriptions = mutableListOf<SyuBridge.Subscription>()
    private var running = false

    fun start() {
        if (running) return
        running = true
        synchronized(readings) {
            readings.clear()
            timeline.clear()
        }
        startedAtMs = System.currentTimeMillis()
        bridge.acquire()
        for (module in 0 until MODULE_COUNT) {
            subscriptions += bridge.subscribe(module, (0 until ID_COUNT).toList()) { m, updateId, value ->
                val reading = Reading(
                    module = m,
                    id = updateId,
                    ints = value.ints,
                    floats = value.floats,
                    strings = value.strings
                )
                synchronized(readings) {
                    val previous = readings[m to updateId]
                    readings[m to updateId] = reading
                    // Only changes go in the timeline. Some ids re-send an
                    // unchanged value steadily, and logging those buries the
                    // handful that actually respond to something.
                    if (previous == null || previous != reading) {
                        timeline += (System.currentTimeMillis() - startedAtMs) to reading
                        _lastChangedAt.value = _lastChangedAt.value +
                            ((m to updateId) to System.currentTimeMillis())
                    }
                    _live.value = readings.values.sortedWith(compareBy({ it.module }, { it.id }))
                }
            }
        }
        _status.value = "subscribed ${MODULE_COUNT * ID_COUNT} ids on $MODULE_COUNT modules (flag 1), waiting for values"
    }

    /** Writes what has arrived so far, and returns where it landed. */
    fun beginCapture() {
        _captured.value = emptyList()
        captureFromMs = System.currentTimeMillis() - startedAtMs
        _capturing.value = true
    }

    /**
     * Ends the window and reports what changed inside it.
     *
     * Ids are de-duplicated to their final value: a dial swept through a range
     * emits a long run of updates, and the useful line is the id, not each step
     * it passed through on the way.
     */
    fun endCapture() {
        val from = captureFromMs ?: return
        _capturing.value = false
        captureFromMs = null
        val moved = synchronized(readings) {
            timeline.filter { (at, _) -> at >= from }
        }
        _captured.value = moved
            .reversed()
            .distinctBy { (_, r) -> r.module to r.id }
            .map { (_, r) -> r }
    }

    fun writeReport(): String = runCatching {
        val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
        val file = File(dir, "syu-probe.txt")
        val (snapshot, events) = synchronized(readings) {
            readings.values.toList() to timeline.toList()
        }

        fun StringBuilder.appendReading(r: Reading) {
            append("m%-3d id%-5d".format(r.module, r.id))
            if (r.ints.isNotEmpty()) append(" ints=${r.ints}")
            if (r.floats.isNotEmpty()) append(" floats=${r.floats}")
            if (r.strings.isNotEmpty()) append(" strings=${r.strings}")
        }

        file.writeText(buildString {
            append("SYU probe — ${snapshot.size} ids, ${events.size} changes\n")
            append("=".repeat(52)).append('\n')

            // The timeline is the part that identifies anything: an id that moved
            // at the moment something was switched is the id for that thing.
            append("\nTIMELINE (seconds from start)\n")
            events.forEach { (elapsed, r) ->
                append("%7.1f  ".format(elapsed / 1000.0))
                appendReading(r)
                append('\n')
            }

            append("\nFINAL VALUES\n")
            snapshot.sortedWith(compareBy({ it.module }, { it.id })).forEach { r ->
                appendReading(r)
                append('\n')
            }
        })
        "${snapshot.size} ids, ${events.size} changes → ${file.absolutePath}"
    }.getOrElse { "report failed: ${it.javaClass.simpleName}" }

    fun stop() {
        if (!running) return
        running = false
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        bridge.release()
        _status.value = "stopped"
    }

    private companion object {
        /**
         * Covers the four documented interfaces: 0 Main, 4 Sound, 7 Canbus and
         * 14 CanUp. The earlier ceiling of 12 stopped short of CanUp entirely,
         * so nothing it carries was ever seen.
         */
        const val MODULE_COUNT = 16
        const val ID_COUNT = 256
    }
}
