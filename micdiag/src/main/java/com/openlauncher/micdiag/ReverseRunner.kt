package com.openlauncher.micdiag

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import com.openlauncher.app.diagnostic.MicProbe
import com.openlauncher.app.diagnostic.VendorApkExporter
import com.openlauncher.app.syu.FinalMain
import com.openlauncher.app.syu.SyuModule
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The "Lancer le reverse" button: one unattended run that
 * 1. records the starting state (U_MIC_TYPE, U_MIC_LEVEL, audio settings, properties),
 * 2. measures every selected AudioRecord source as things stand (the baseline),
 * 3. for each C_MIC_TYPE in the range, sends it, waits for U_MIC_TYPE, and
 *    measures every source again — one source at a time, 16 kHz only, with a
 *    pause between opens (the rules MicProbe learnt the hard way),
 * 4. puts C_MIC_TYPE and the audio settings back — in a finally block, so on an
 *    error or the Stop button too, and from [PendingRestore] at the next start
 *    if the process itself died,
 * 5. reads U_MIC_LEVEL and the properties again, exports the vendor APKs,
 * 6. leaves a text and a JSON report, written as it goes.
 *
 * Runs in a process-wide scope, not the activity's: rotating or leaving the
 * screen does not interrupt it (and so cannot skip the restore).
 */
object ReverseRunner {

    data class Params(
        val from: Int,
        val to: Int,
        val sources: List<Pair<String, Int>>,
        /** Audio settings applied for the test; null leaves the current one. */
        val mode: Int?,
        val speakerphone: Boolean?,
        val sco: Boolean?,
        val unmuteMic: Boolean,
        val pauseMs: Long,
        val reads: Int,
        val settleAfterCmdMs: Long,
        val exportApks: Boolean,
        /** C_MIC_TYPE to put back when U_MIC_TYPE never answered; null = put nothing back. */
        val fallbackMicType: Int?
    )

    data class Status(
        val running: Boolean = false,
        val log: List<String> = emptyList(),
        val textReport: File? = null,
        val jsonReport: File? = null,
        val verdict: String? = null
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    val running: Boolean get() = job?.isActive == true

    fun start(context: Context, params: Params): Boolean {
        if (running) return false
        val app = context.applicationContext
        _status.value = Status(running = true)
        job = scope.launch { execute(app, params) }
        return true
    }

    fun stop() {
        job?.cancel()
    }

    /**
     * Puts back a starting state a previous run left behind when its process died
     * (see [PendingRestore]). Called when the app starts; a no-op when there is none
     * or a run is in progress.
     */
    fun restorePending(context: Context): Boolean {
        if (running) return false
        val app = context.applicationContext
        val pending = PendingRestore.load(app) ?: return false
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = Storage.dir(app)
        _status.value = Status(running = true)
        job = scope.launch {
            val report = Report(File(dir, "micdiag-restore-$stamp.txt"), File(dir, "micdiag-restore-$stamp.json")) { s ->
                _status.value = _status.value.copy(log = (_status.value.log + s).takeLast(400))
            }
            _status.value = _status.value.copy(textReport = report.txt, jsonReport = report.json)
            val mic = SyuMic.get(app)
            mic.acquire()
            try {
                withContext(NonCancellable) {
                    report.line("Le test du ${pending.startedAt} s'est arrêté sans remettre l'état de départ.")
                    report.line("Remise en cours…")
                    val out = JSONObject()
                    restore(app, mic, pending, report, out)
                    report.root.put("restoreOf", pending.startedAt).put("restore", out)
                    report.flush()
                    report.line("fait.")
                }
            } finally {
                mic.release()
                _status.value = _status.value.copy(running = false, verdict = "État du test du ${pending.startedAt} remis.")
            }
        }
        return true
    }

    /** Signal / noise / digital silence, from one measurement. */
    fun classify(l: MicProbe.Level): String = when {
        !l.opened -> l.state
        l.samples == 0 -> "aucune lecture"
        l.zeroFraction >= 0.99 -> "zéros"
        l.peakDbfs >= SIGNAL_PEAK_DBFS || l.rmsDbfs >= SIGNAL_RMS_DBFS -> "SIGNAL"
        else -> "bruit"
    }

    /** A peak above -30 dBFS or an RMS above -50 dBFS: speech or a tap, not a noise floor. */
    const val SIGNAL_PEAK_DBFS = -30.0
    const val SIGNAL_RMS_DBFS = -50.0

    // ── The run ──────────────────────────────────────────────────────────────

    private class Report(val txt: File, val json: File, val onLine: (String) -> Unit) {
        val root = JSONObject()
        private val text = StringBuilder()

        fun line(s: String = "") {
            text.append(s).append('\n')
            onLine(s)
            runCatching { txt.writeText(text.toString()) }
        }

        fun flush() {
            runCatching { json.writeText(root.toString(2)) }
        }
    }

    private suspend fun execute(ctx: Context, p: Params) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val dir = Storage.dir(ctx)
        val report = Report(File(dir, "micdiag-$stamp.txt"), File(dir, "micdiag-$stamp.json")) { s ->
            _status.value = _status.value.copy(log = (_status.value.log + s).takeLast(400))
        }
        _status.value = _status.value.copy(textReport = report.txt, jsonReport = report.json)
        val r = report.root
        val mic = SyuMic.get(ctx)
        mic.acquire()

        var start: PendingRestore.State? = null
        val sweep = JSONArray()
        val signals = mutableListOf<JSONObject>()

        try {
            report.line("MicDiag — reverse du micro (C_MIC_TYPE × sources AudioRecord)")
            report.line("début : $stamp")
            report.line("dossier du rapport : ${dir.absolutePath}" +
                if (!Storage.publicWritable()) "  (/sdcard/MicDiag non accessible en écriture)" else "")
            r.put("app", "com.openlauncher.micdiag")
            r.put("version", runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull())
            r.put("startedAt", stamp)
            r.put("reportDir", dir.absolutePath)
            r.put("device", JSONObject()
                .put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL)
                .put("board", Build.BOARD).put("hardware", Build.HARDWARE)
                .put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
                .put("fingerprint", Build.FINGERPRINT))
            r.put("params", JSONObject()
                .put("from", p.from).put("to", p.to)
                .put("sources", JSONArray(p.sources.map { it.first }))
                .put("mode", p.mode?.let { AudioState.modeName(it) } ?: JSONObject.NULL)
                .put("speakerphone", p.speakerphone ?: JSONObject.NULL)
                .put("sco", p.sco ?: JSONObject.NULL)
                .put("unmuteMic", p.unmuteMic)
                .put("sampleRate", MicProbe.SAMPLE_RATE)
                .put("pauseMs", p.pauseMs).put("reads", p.reads)
                .put("settleAfterCmdMs", p.settleAfterCmdMs)
                .put("signalThreshold", "crête ≥ $SIGNAL_PEAK_DBFS dBFS ou RMS ≥ $SIGNAL_RMS_DBFS dBFS"))
            report.flush()

            // 1. Starting state.
            report.line()
            report.line("== 1. État de départ ==")
            val linked = mic.awaitLink(LINK_TIMEOUT_MS)
            report.line("com.syu.ms : ${if (linked) "lié (${mic.bridge.link.value})" else "NON lié (${mic.bridge.lastFailure})"}")
            // register(…, 1) pushes the held value; give it a moment before asking get().
            if (linked) waitFor(MICTYPE_INITIAL_WAIT_MS) { mic.micType.value != null }
            val startMicType = mic.micType.value
            val getMicType = if (linked) withContext(Dispatchers.IO) { mic.getMicType() } else "non lié"
            val startRaw = startMicType?.int
            val restoreValue = SyuMic.restoreValueOf(startRaw) ?: p.fallbackMicType
            val audio0 = AudioState.capture(ctx)
            val props0 = withContext(Dispatchers.IO) { Props.relevant() }
            report.line("U_MIC_TYPE (MAIN 107) : ${startMicType?.describe() ?: "pas de mise à jour"}")
            report.line("get(U_MIC_TYPE) : $getMicType")
            report.line("C_MIC_TYPE à remettre à la fin : ${restoreValue ?: "AUCUNE (U_MIC_TYPE inconnu, pas de valeur de repli)"}" +
                if (SyuMic.restoreValueOf(startRaw) == null && p.fallbackMicType != null) " (valeur de repli)" else "")
            report.line("U_MIC_LEVEL (BT 32) : ${mic.btMicLevel.value?.describe() ?: "pas de mise à jour"}")
            report.line("U_BT_MIC_MUTE (BT 49) : ${mic.btMicMute.value?.describe() ?: "pas de mise à jour"}")
            report.line("audio : ${audio0.describe()}")
            report.line("propriétés codec :")
            Props.CODEC_KEYS.forEach { report.line("  $it = ${props0[it].orEmpty().ifEmpty { "(vide)" }}") }
            r.put("start", JSONObject()
                .put("linked", linked)
                .put("uMicType", startMicType?.describe() ?: JSONObject.NULL)
                .put("uMicTypeRaw", startRaw ?: JSONObject.NULL)
                .put("getMicType", getMicType)
                .put("restoreMicType", restoreValue ?: JSONObject.NULL)
                .put("restoreFromFallback", SyuMic.restoreValueOf(startRaw) == null && p.fallbackMicType != null)
                .put("uMicLevel", mic.btMicLevel.value?.describe() ?: JSONObject.NULL)
                .put("uBtMicMute", mic.btMicMute.value?.describe() ?: JSONObject.NULL)
                .put("audio", audio0.toJson())
                .put("props", JSONObject(props0 as Map<*, *>)))
            report.flush()

            start = PendingRestore.State(restoreValue, audio0, stamp)
            PendingRestore.save(ctx, start)

            // Test audio settings.
            val test = AudioState(
                mode = p.mode ?: audio0.mode,
                speakerphone = p.speakerphone ?: audio0.speakerphone,
                sco = p.sco ?: audio0.sco,
                micMute = if (p.unmuteMic) false else audio0.micMute
            )
            if (test != audio0) {
                val errs = AudioState.apply(ctx, test)
                report.line("réglages audio du test : ${test.describe()}" +
                    if (errs.isNotEmpty()) "  erreurs: ${errs.joinToString()}" else "")
                delay(AUDIO_SETTLE_MS)
            }
            r.put("testAudio", AudioState.capture(ctx).toJson())

            // 2. Baseline.
            report.line()
            report.line("== 2. Mesure de départ (C_MIC_TYPE inchangé) ==")
            report.line("PARLEZ OU TAPOTEZ LE MICRO PENDANT TOUT LE TEST")
            val baseline = measureAll(p, report, null, signals)
            r.put("baseline", baseline)
            report.flush()

            // 3. Sweep.
            report.line()
            report.line("== 3. Balayage C_MIC_TYPE ${p.from}..${p.to} ==")
            if (!linked) report.line("com.syu.ms non lié : les commandes seront refusées, les mesures restent faites.")
            for (v in p.from..p.to) {
                currentCoroutineContext().ensureActive()
                val sentAt = System.currentTimeMillis()
                val sent = mic.setMicType(v)
                val answer = mic.awaitMicTypeAfter(sentAt, READBACK_TIMEOUT_MS)
                val answerMs = answer?.let { it.atMs - sentAt }
                delay(p.settleAfterCmdMs)
                val cmdResult = mic.lastCommandResult(SyuModule.MAIN, FinalMain.C_MIC_TYPE)
                report.line()
                report.line("-- C_MIC_TYPE = $v : $sent / ${cmdResult ?: "?"} ; U_MIC_TYPE = " +
                    (answer?.let { "${it.describe()} (en $answerMs ms)" } ?: "pas de réponse en ${READBACK_TIMEOUT_MS} ms"))
                val step = JSONObject()
                    .put("micType", v)
                    .put("cmd", sent)
                    .put("cmdResult", cmdResult ?: JSONObject.NULL)
                    .put("uMicType", answer?.describe() ?: JSONObject.NULL)
                    .put("uMicTypeRaw", answer?.int ?: JSONObject.NULL)
                    .put("uMicTypeMs", answerMs ?: JSONObject.NULL)
                step.put("measures", measureAll(p, report, v, signals))
                step.put("uMicLevel", mic.btMicLevel.value?.describe() ?: JSONObject.NULL)
                sweep.put(step)
                r.put("sweep", sweep)
                report.flush()
            }
            r.put("sweepComplete", true)
        } catch (c: CancellationException) {
            report.line()
            report.line("!! INTERROMPU (bouton Arrêter)")
            r.put("interrupted", true)
        } catch (t: Throwable) {
            report.line()
            report.line("!! ERREUR ${t.javaClass.simpleName}: ${t.message}")
            r.put("error", "${t.javaClass.simpleName}: ${t.message}")
        } finally {
            withContext(NonCancellable) {
                // 4. Restore — always, before anything else that could fail.
                report.line()
                report.line("== 4. Remise de l'état de départ ==")
                val restoreOut = JSONObject()
                val startState = start
                if (startState != null) restore(ctx, mic, startState, report, restoreOut)
                else report.line("rien n'a été modifié")
                r.put("restore", restoreOut)
                report.flush()

                // 5. After: U_MIC_LEVEL, properties, vendor APKs.
                runCatching { after(ctx, mic, p, report, stamp, dir) }
                    .onFailure { report.line("!! après-test : ${it.javaClass.simpleName}: ${it.message}") }

                // 6. Verdict.
                val summary = verdict(signals, r)
                report.line()
                report.line("== RÉSULTAT ==")
                summary.lines().forEach { report.line(it) }
                r.put("signals", JSONArray(signals))
                r.put("verdict", summary)
                r.put("finishedAt", SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()))
                report.flush()
                report.line()
                report.line("rapport : ${report.txt.absolutePath}")
                report.line("JSON    : ${report.json.absolutePath}")
                mic.release()
                _status.value = _status.value.copy(running = false, verdict = summary)
            }
        }
    }

    /** Measures every selected source once, one at a time, with a pause between opens. */
    private suspend fun measureAll(
        p: Params,
        report: Report,
        micType: Int?,
        signals: MutableList<JSONObject>
    ): JSONArray {
        val out = JSONArray()
        for ((name, source) in p.sources) {
            currentCoroutineContext().ensureActive()
            val level = withContext(Dispatchers.IO) { MicProbe.measureLevel(source, MicProbe.SAMPLE_RATE, p.reads) }
            val verdict = classify(level)
            report.line("   %-20s %-14s RMS %6.1f dBFS  crête %6.1f dBFS  zéros %3.0f%%  %s".format(
                Locale.US, name, level.state, level.rmsDbfs, level.peakDbfs, level.zeroFraction * 100, verdict))
            val o = JSONObject()
                .put("source", name)
                .put("state", level.state)
                .put("rmsDbfs", round1(level.rmsDbfs))
                .put("peakDbfs", round1(level.peakDbfs))
                .put("zeroFraction", round1(level.zeroFraction * 100) / 100)
                .put("samples", level.samples)
                .put("verdict", verdict)
            out.put(o)
            if (verdict == "SIGNAL") {
                signals += JSONObject(o.toString()).put("micType", micType ?: JSONObject.NULL)
                    .put("phase", if (micType == null) "départ" else "balayage")
            }
            delay(p.pauseMs)
        }
        return out
    }

    private suspend fun restore(
        ctx: Context,
        mic: SyuMic,
        s: PendingRestore.State,
        report: Report,
        out: JSONObject
    ) {
        var micTypeSent = s.micType == null
        s.micType?.let { v ->
            if (!mic.linked) mic.awaitLink(LINK_TIMEOUT_MS)
            val at = System.currentTimeMillis()
            val sent = mic.setMicType(v)
            micTypeSent = sent == "envoyée"
            val back = mic.awaitMicTypeAfter(at, READBACK_TIMEOUT_MS)
            delay(300)
            val result = mic.lastCommandResult(SyuModule.MAIN, FinalMain.C_MIC_TYPE)
            report.line("C_MIC_TYPE = $v : $sent / ${result ?: "?"} ; U_MIC_TYPE = ${back?.describe() ?: "pas de réponse"}")
            out.put("micType", v).put("cmd", sent).put("cmdResult", result ?: JSONObject.NULL)
                .put("uMicType", back?.describe() ?: JSONObject.NULL)
        } ?: run {
            report.line("C_MIC_TYPE NON remis : valeur de départ inconnue")
            out.put("micType", JSONObject.NULL)
        }
        val errs = AudioState.apply(ctx, s.audio)
        val now = AudioState.capture(ctx)
        report.line("audio remis : ${now.describe()}" + if (errs.isNotEmpty()) "  erreurs: ${errs.joinToString()}" else "")
        out.put("audio", now.toJson()).put("audioErrors", JSONArray(errs))
        if (micTypeSent) {
            PendingRestore.clear(ctx)
        } else {
            // Kept: the next start of the app tries again.
            report.line("!! C_MIC_TYPE n'a pas pu être envoyé : l'état de départ est gardé, il sera remis à la prochaine ouverture de MicDiag")
        }
    }

    private suspend fun after(ctx: Context, mic: SyuMic, p: Params, report: Report, stamp: String, dir: File) {
        val r = report.root
        report.line()
        report.line("== 5. Relevés de fin ==")
        val getLevel = if (mic.linked) withContext(Dispatchers.IO) { mic.getBtMicLevel() } else "non lié"
        report.line("U_MIC_LEVEL (BT 32) : ${mic.btMicLevel.value?.describe() ?: "pas de mise à jour"} ; get() : $getLevel")
        report.line("U_BT_MIC_MUTE (BT 49) : ${mic.btMicMute.value?.describe() ?: "pas de mise à jour"}")
        val props = withContext(Dispatchers.IO) { Props.relevant() }
        report.line("propriétés mic/codec/audio/lsec (${props.size}) :")
        props.forEach { (k, v) -> report.line("  $k = ${v.ifEmpty { "(vide)" }}") }
        val before = r.optJSONObject("start")?.optJSONObject("props")
        val changed = JSONObject()
        if (before != null) {
            (props.keys + before.keys().asSequence().toList()).toSet().sorted().forEach { k ->
                val a = before.optString(k, "")
                val b = props[k].orEmpty()
                if (a != b) changed.put(k, JSONObject().put("avant", a).put("après", b))
            }
        }
        if (changed.length() > 0) report.line("propriétés changées pendant le test : $changed")
        r.put("after", JSONObject()
            .put("uMicLevel", mic.btMicLevel.value?.describe() ?: JSONObject.NULL)
            .put("getMicLevel", getLevel)
            .put("uBtMicMute", mic.btMicMute.value?.describe() ?: JSONObject.NULL)
            .put("props", JSONObject(props as Map<*, *>))
            .put("propsChanged", changed))
        report.flush()

        // Vendor packages: everything listed, the useful ones copied.
        val vendor = vendorPackages(ctx)
        report.line()
        report.line("paquets du vendeur installés (${vendor.size}) :")
        vendor.forEach { report.line("  ${it.packageName}  ${it.sourceDir}  ${File(it.sourceDir).length() / 1024} KB") }
        val toExport = exportList(vendor.map { it.packageName })
        val exports = if (p.exportApks) {
            val out = File(dir, "vendor-$stamp")
            report.line("export des APK vers ${out.absolutePath} :")
            withContext(Dispatchers.IO) { VendorApkExporter.export(ctx, toExport, out) }
                .onEach { report.line("  $it") }
        } else {
            report.line("export des APK désactivé")
            emptyList()
        }
        r.put("vendor", JSONObject()
            .put("installed", JSONArray(vendor.map { "${it.packageName} ${it.sourceDir}" }))
            .put("exported", JSONArray(exports)))
        report.flush()
    }

    private fun vendorPackages(ctx: Context): List<ApplicationInfo> =
        runCatching { ctx.packageManager.getInstalledApplications(0) }.getOrDefault(emptyList())
            .filter { a ->
                val n = a.packageName.lowercase(Locale.US)
                VENDOR_PREFIXES.any { n.startsWith(it) } || n.contains("factory")
            }
            .sortedBy { it.packageName }

    /** The three named packages, then every vendor package that looks like a factory or settings app. */
    private fun exportList(installed: List<String>): List<String> {
        val extra = installed.filter { n ->
            val l = n.lowercase(Locale.US)
            l.contains("factory") || l.contains("setting") || l.contains("sound")
        }
        return (EXPORT_ALWAYS + extra).distinct()
    }

    private fun verdict(signals: List<JSONObject>, r: JSONObject): String {
        val sb = StringBuilder()
        val base = signals.filter { it.optString("phase") == "départ" }
        val swept = signals.filter { it.optString("phase") == "balayage" }
        if (swept.isEmpty() && base.isEmpty()) {
            sb.append("AUCUN SIGNAL : aucune valeur de C_MIC_TYPE, sur aucune source, n'a donné de son ")
              .append("(seuil : crête ≥ $SIGNAL_PEAK_DBFS dBFS ou RMS ≥ $SIGNAL_RMS_DBFS dBFS).\n")
            val noise = noiseChanges(r)
            if (noise.isNotEmpty()) sb.append("Mais le bruit de fond change avec C_MIC_TYPE : $noise\n")
            sb.append("Si toutes les sources donnent « zéros », rien n'arrive au codec (micro non alimenté, mauvaise prise, ")
              .append("ou entrée coupée en amont) ; si elles donnent « bruit », l'entrée est vivante mais le micro n'y arrive pas.")
        } else {
            if (base.isNotEmpty()) {
                sb.append("Signal DÉJÀ présent au départ sur : ")
                  .append(base.joinToString { "${it.optString("source")} (${it.optDouble("rmsDbfs")} dBFS)" }).append('\n')
            }
            swept.groupBy { it.optInt("micType") }.toSortedMap().forEach { (v, list) ->
                sb.append("C_MIC_TYPE = $v → signal sur ")
                  .append(list.joinToString { "${it.optString("source")} (RMS ${it.optDouble("rmsDbfs")} dBFS, crête ${it.optDouble("peakDbfs")})" })
                  .append('\n')
            }
            swept.maxByOrNull { it.optDouble("rmsDbfs") }?.let {
                sb.append("Meilleur : C_MIC_TYPE = ${it.optInt("micType")} sur ${it.optString("source")}.")
            }
        }
        return sb.toString().trim()
    }

    /** Steps where some source left digital silence (zéros → bruit), i.e. the input came alive. */
    private fun noiseChanges(r: JSONObject): String {
        val sweep = r.optJSONArray("sweep") ?: return ""
        val alive = mutableListOf<String>()
        for (i in 0 until sweep.length()) {
            val step = sweep.getJSONObject(i)
            val m = step.optJSONArray("measures") ?: continue
            for (j in 0 until m.length()) {
                val o = m.getJSONObject(j)
                if (o.optString("verdict") == "bruit") alive += "${step.optInt("micType")}/${o.optString("source")}"
            }
        }
        val base = r.optJSONArray("baseline")
        var baseAllZero = base != null && base.length() > 0
        if (base != null) for (j in 0 until base.length()) {
            if (base.getJSONObject(j).optString("verdict") != "zéros") baseAllZero = false
        }
        return if (baseAllZero && alive.isNotEmpty()) "entrée vivante (bruit) pour ${alive.joinToString()}" else ""
    }

    private suspend fun waitFor(ms: Long, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond() && System.currentTimeMillis() < end) delay(100)
    }

    private fun round1(d: Double) = Math.round(d * 10) / 10.0

    private const val LINK_TIMEOUT_MS = 12_000L
    private const val MICTYPE_INITIAL_WAIT_MS = 3_000L
    private const val READBACK_TIMEOUT_MS = 2_000L
    private const val AUDIO_SETTLE_MS = 600L

    private val VENDOR_PREFIXES = listOf("com.syu.", "com.fyt.", "com.lsec.", "com.android.fyt")
    private val EXPORT_ALWAYS = listOf("com.syu.ms", "com.syu.bt", "com.syu.carlink")
}
