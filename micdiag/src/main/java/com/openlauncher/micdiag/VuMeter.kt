package com.openlauncher.micdiag

import android.media.AudioFormat
import android.media.AudioRecord
import com.openlauncher.app.diagnostic.MicProbe
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * A live level meter on one AudioRecord source, at the probe's single rate.
 * One AudioRecord, opened once and held until [stop] — never reopened in a loop.
 */
class VuMeter {

    /** rms and peak in dBFS (-120 = pure zeros), and the fraction of zero samples. */
    fun interface Listener {
        fun onLevel(rmsDbfs: Double, peakDbfs: Double, zeroFraction: Double, error: String?)
    }

    @Volatile private var running = false
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    fun start(source: Int, listener: Listener) {
        stop()
        running = true
        thread = Thread({ loop(source, listener) }, "micdiag-vu").apply { start() }
    }

    fun stop() {
        running = false
        thread?.let { runCatching { it.join(1500) } }
        thread = null
    }

    private fun loop(source: Int, listener: Listener) {
        val rate = MicProbe.SAMPLE_RATE
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) {
            listener.onLevel(-120.0, -120.0, 1.0, "source non prise en charge")
            running = false
            return
        }
        var record: AudioRecord? = null
        try {
            record = AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2)
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                listener.onLevel(-120.0, -120.0, 1.0, "AudioRecord non initialisé")
                return
            }
            record.startRecording()
            // About 100 ms per update.
            val buffer = ShortArray(maxOf(min / 2, rate / 10))
            while (running) {
                val n = record.read(buffer, 0, buffer.size)
                if (n <= 0) {
                    listener.onLevel(-120.0, -120.0, 1.0, "read() = $n")
                    Thread.sleep(200)
                    continue
                }
                var sum = 0.0
                var peak = 0
                var zeros = 0
                for (i in 0 until n) {
                    val v = buffer[i].toInt()
                    sum += v.toDouble() * v
                    if (abs(v) > peak) peak = abs(v)
                    if (v == 0) zeros++
                }
                val rms = sqrt(sum / n) / Short.MAX_VALUE
                val pk = peak.toDouble() / Short.MAX_VALUE
                listener.onLevel(db(rms), db(pk), zeros.toDouble() / n, null)
            }
        } catch (e: SecurityException) {
            listener.onLevel(-120.0, -120.0, 1.0, "permission micro refusée")
        } catch (t: Throwable) {
            listener.onLevel(-120.0, -120.0, 1.0, "${t.javaClass.simpleName}: ${t.message}")
        } finally {
            runCatching { record?.stop() }
            runCatching { record?.release() }
            running = false
        }
    }

    private fun db(x: Double) = if (x <= 0.0) -120.0 else 20 * log10(x)
}
