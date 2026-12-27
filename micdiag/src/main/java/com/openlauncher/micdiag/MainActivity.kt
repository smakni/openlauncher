package com.openlauncher.micdiag

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.openlauncher.app.diagnostic.MicProbe
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * MicDiag: every microphone setting on one screen, a live meter, and the
 * "Lancer le reverse" button ([ReverseRunner]).
 */
class MainActivity : Activity() {

    private lateinit var mic: SyuMic
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val vu = VuMeter()

    /** The audio settings as the app found them, for the "remettre" button. */
    private lateinit var audioAtOpen: AudioState

    private lateinit var status: TextView
    private lateinit var micTypeInput: EditText
    private lateinit var btLevelInput: EditText
    private lateinit var sourceSpinner: Spinner
    private lateinit var modeSpinner: Spinner
    private lateinit var speaker: CheckBox
    private lateinit var sco: CheckBox
    private lateinit var micMute: CheckBox
    private lateinit var vuBar: ProgressBar
    private lateinit var vuText: TextView
    private lateinit var vuButton: Button
    private lateinit var propsText: TextView
    private lateinit var fromInput: EditText
    private lateinit var toInput: EditText
    private lateinit var pauseInput: EditText
    private lateinit var readsInput: EditText
    private lateinit var settleInput: EditText
    private lateinit var fallbackInput: EditText
    private lateinit var testModeSpinner: Spinner
    private lateinit var unmute: CheckBox
    private lateinit var exportApks: CheckBox
    private val sourceChecks = mutableListOf<Pair<CheckBox, Pair<String, Int>>>()
    private lateinit var startButton: Button
    private lateinit var stopButton: Button
    private lateinit var verdictText: TextView
    private lateinit var logText: TextView
    private lateinit var shareButton: Button
    private lateinit var storageButton: Button

    private var updatingAudioViews = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        mic = SyuMic.get(this)
        mic.acquire()
        audioAtOpen = AudioState.capture(this)
        setContentView(buildUi())
        requestPermissionsIfNeeded()
        if (ReverseRunner.restorePending(this)) {
            toast("Le test précédent s'était arrêté en route : remise de l'état de départ…")
        }
        scope.launch { ReverseRunner.status.collect { render(it) } }
        refreshProps()
        tick.run()
    }

    override fun onDestroy() {
        main.removeCallbacks(tick)
        vu.stop()
        scope.cancel()
        // The sweep holds its own reference: releasing ours never cuts it short.
        mic.release()
        super.onDestroy()
    }

    // ── UI ───────────────────────────────────────────────────────────────────

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "MicDiag — micro de l'autoradio"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
        })
        status = mono().also { root.addView(it) }
        storageButton = button("Autoriser l'écriture dans /sdcard/MicDiag") { askAllFiles() }.also {
            it.visibility = View.GONE
            root.addView(it)
        }

        // C_MIC_TYPE
        root.addView(header("Micro de l'autoradio — C_MIC_TYPE (MAIN 71) → U_MIC_TYPE (MAIN 107)"))
        root.addView(note("Réglage de la carte envoyé au MCU (trame 1,12,valeur+240). Valeurs 0 à 15."))
        micTypeInput = number("valeur 0–15")
        root.addView(row(micTypeInput,
            button("Envoyer") { sendMicType() },
            button("Lire U_MIC_TYPE") { readMicType() }))

        // BT mic level
        root.addView(header("Micro Bluetooth — U_MIC_LEVEL (BT 32) / C_MIC_LEVEL (BT 23)"))
        btLevelInput = number("niveau")
        root.addView(row(btLevelInput,
            button("Envoyer C_MIC_LEVEL") { sendBtLevel() },
            button("Lire U_MIC_LEVEL") { readBtLevel() }))

        // Android audio
        root.addView(header("Audio Android"))
        sourceSpinner = spinner(MicProbe.SOURCES.map { it.first }).apply {
            setSelection(MicProbe.SOURCES.indexOfFirst { it.first == "MIC" }.coerceAtLeast(0))
        }
        root.addView(row(label("Source AudioRecord"), sourceSpinner))
        modeSpinner = spinner(AudioState.MODES.map { it.first })
        root.addView(row(label("Mode AudioManager"), modeSpinner))
        modeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (updatingAudioViews) return
                val mode = AudioState.MODES[position].second
                val now = AudioState.capture(this@MainActivity)
                if (now.mode != mode) applyAudio(now.copy(mode = mode))
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        speaker = check("Haut-parleur (setSpeakerphoneOn)") { on ->
            applyAudio(AudioState.capture(this).copy(speakerphone = on))
        }
        sco = check("Bluetooth SCO (startBluetoothSco)") { on ->
            applyAudio(AudioState.capture(this).copy(sco = on))
        }
        micMute = check("Micro coupé par Android (setMicrophoneMute)") { on ->
            applyAudio(AudioState.capture(this).copy(micMute = on))
        }
        root.addView(speaker); root.addView(sco); root.addView(micMute)
        root.addView(button("Remettre l'audio comme à l'ouverture") { applyAudio(audioAtOpen) })

        // VU meter
        root.addView(header("Vumètre en direct (source choisie, 16 kHz)"))
        vuBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 120
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28))
        }
        vuText = mono()
        vuButton = button("Démarrer le vumètre") { toggleVu() }
        root.addView(vuBar); root.addView(vuText); root.addView(vuButton)

        // Properties
        root.addView(header("Propriétés du codec (getprop mic / codec / audio / lsec)"))
        propsText = mono()
        root.addView(button("Relire les propriétés") { refreshProps() })
        root.addView(propsText)

        // Reverse
        root.addView(header("Reverse automatique"))
        fromInput = number("de").apply { setText("0") }
        toInput = number("à").apply { setText("15") }
        root.addView(row(label("C_MIC_TYPE de"), fromInput, label("à"), toInput))
        pauseInput = number("ms").apply { setText("400") }
        readsInput = number("n").apply { setText("12") }
        root.addView(row(label("Pause entre sources (ms)"), pauseInput, label("Lectures / source"), readsInput))
        settleInput = number("ms").apply { setText("800") }
        root.addView(row(label("Attente après C_MIC_TYPE (ms)"), settleInput))
        fallbackInput = number("vide = aucune")
        root.addView(row(label("C_MIC_TYPE à remettre si U_MIC_TYPE ne répond pas"), fallbackInput))
        testModeSpinner = spinner(listOf("réglage actuel") + AudioState.MODES.map { it.first })
        root.addView(row(label("Mode audio pendant le test"), testModeSpinner))
        root.addView(label("Sources mesurées (une à une, 16 kHz) :"))
        MicProbe.SOURCES.forEach { src ->
            val c = CheckBox(this).apply { text = src.first; isChecked = true }
            sourceChecks += c to src
            root.addView(c)
        }
        unmute = CheckBox(this).apply { text = "Forcer « micro coupé par Android » à non pendant le test"; isChecked = true }
        exportApks = CheckBox(this).apply { text = "Exporter les APK du vendeur (com.syu.ms, .bt, .carlink, réglages d'usine)"; isChecked = true }
        root.addView(unmute); root.addView(exportApks)
        root.addView(TextView(this).apply {
            text = "Pendant le test : parlez ou tapotez le micro sans arrêt."
            textSize = 18f
            setTextColor(Color.rgb(255, 170, 0))
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(8))
        })
        startButton = button("Lancer le reverse") { confirmStart() }.apply { textSize = 20f }
        stopButton = button("Arrêter (remet l'état de départ)") { ReverseRunner.stop() }.apply { isEnabled = false }
        root.addView(startButton); root.addView(stopButton)

        // Result
        root.addView(header("Résultat"))
        verdictText = TextView(this).apply { textSize = 16f; setTypeface(typeface, Typeface.BOLD) }
        root.addView(verdictText)
        shareButton = button("Partager le rapport") { share() }.apply { isEnabled = false }
        root.addView(shareButton)
        logText = mono().apply { textSize = 11f }
        root.addView(logText)

        return ScrollView(this).apply { addView(root) }
    }

    private val tick = object : Runnable {
        override fun run() {
            renderStatus()
            main.postDelayed(this, 700)
        }
    }

    private fun renderStatus() {
        val a = AudioState.capture(this)
        val link = mic.bridge.link.value
        val dir = Storage.dir(this)
        status.text = buildString {
            append("com.syu.ms : ").append(link).append('\n')
            append("U_MIC_TYPE : ").append(mic.micType.value?.describe() ?: "—").append('\n')
            append("U_MIC_LEVEL : ").append(mic.btMicLevel.value?.describe() ?: "—")
            append("   U_BT_MIC_MUTE : ").append(mic.btMicMute.value?.describe() ?: "—").append('\n')
            append("audio : ").append(a.describe()).append('\n')
            append("rapports : ").append(dir.absolutePath)
        }
        storageButton.visibility =
            if (!Storage.publicWritable() && Build.VERSION.SDK_INT >= 30) View.VISIBLE else View.GONE
        updatingAudioViews = true
        val idx = AudioState.MODES.indexOfFirst { it.second == a.mode }
        if (idx >= 0 && modeSpinner.selectedItemPosition != idx) modeSpinner.setSelection(idx)
        speaker.isChecked = a.speakerphone
        sco.isChecked = a.sco
        micMute.isChecked = a.micMute
        updatingAudioViews = false
    }

    private fun render(s: ReverseRunner.Status) {
        startButton.isEnabled = !s.running
        stopButton.isEnabled = s.running
        shareButton.isEnabled = s.textReport?.exists() == true
        verdictText.text = s.verdict ?: if (s.running) "Test en cours… parlez ou tapotez le micro." else ""
        logText.text = s.log.takeLast(120).joinToString("\n")
    }

    // ── Actions ──────────────────────────────────────────────────────────────

    private fun sendMicType() {
        val v = micTypeInput.text.toString().toIntOrNull()
        if (v == null || v !in SyuMic.MIC_TYPE_RANGE) { toast("Valeur de 0 à 15"); return }
        if (ReverseRunner.running) { toast("Test en cours"); return }
        AlertDialog.Builder(this)
            .setTitle("Envoyer C_MIC_TYPE = $v ?")
            .setMessage("Change le réglage micro de la carte (MCU). U_MIC_TYPE actuel : " +
                (mic.micType.value?.describe() ?: "inconnu") + ".")
            .setPositiveButton("Envoyer") { _, _ ->
                val at = System.currentTimeMillis()
                val r = mic.setMicType(v)
                toast("C_MIC_TYPE $v : $r")
                scope.launch {
                    val back = mic.awaitMicTypeAfter(at, 2000)
                    toast("U_MIC_TYPE : ${back?.describe() ?: "pas de réponse en 2 s"}")
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun readMicType() {
        scope.launch {
            val r = withContext(Dispatchers.IO) { mic.getMicType() }
            toast("get(U_MIC_TYPE) : $r ; dernière mise à jour : ${mic.micType.value?.describe() ?: "aucune"}")
        }
    }

    private fun sendBtLevel() {
        val v = btLevelInput.text.toString().toIntOrNull() ?: run { toast("Niveau ?"); return }
        AlertDialog.Builder(this)
            .setTitle("Envoyer C_MIC_LEVEL = $v ?")
            .setMessage("Niveau micro du module Bluetooth. U_MIC_LEVEL actuel : " +
                (mic.btMicLevel.value?.describe() ?: "inconnu") + " (notez-le pour le remettre).")
            .setPositiveButton("Envoyer") { _, _ -> toast("C_MIC_LEVEL $v : ${mic.setBtMicLevel(v)}") }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun readBtLevel() {
        scope.launch {
            val r = withContext(Dispatchers.IO) { mic.getBtMicLevel() }
            toast("get(U_MIC_LEVEL) : $r ; dernière mise à jour : ${mic.btMicLevel.value?.describe() ?: "aucune"}")
        }
    }

    private fun applyAudio(state: AudioState) {
        if (ReverseRunner.running) { toast("Test en cours"); return }
        val errs = AudioState.apply(this, state)
        if (errs.isNotEmpty()) toast(errs.joinToString())
        renderStatus()
    }

    private fun toggleVu() {
        if (vu.isRunning) {
            vu.stop()
            vuButton.text = "Démarrer le vumètre"
            return
        }
        if (!hasMicPermission()) { requestPermissionsIfNeeded(); return }
        if (ReverseRunner.running) { toast("Test en cours"); return }
        val src = MicProbe.SOURCES[sourceSpinner.selectedItemPosition]
        vu.start(src.second) { rms, peak, zeros, error ->
            main.post {
                vuBar.progress = (rms + 120).toInt().coerceIn(0, 120)
                vuText.text = error ?: String.format(Locale.US,
                    "%s : RMS %.1f dBFS   crête %.1f dBFS   zéros %.0f%%   %s",
                    src.first, rms, peak, zeros * 100,
                    when {
                        zeros >= 0.99 -> "silence numérique"
                        peak >= ReverseRunner.SIGNAL_PEAK_DBFS || rms >= ReverseRunner.SIGNAL_RMS_DBFS -> "SIGNAL"
                        else -> "bruit de fond"
                    })
                if (!vu.isRunning) vuButton.text = "Démarrer le vumètre"
            }
        }
        vuButton.text = "Arrêter le vumètre"
    }

    private fun refreshProps() {
        scope.launch {
            val p = withContext(Dispatchers.IO) { Props.relevant() }
            propsText.text = Props.format(p).ifEmpty { "getprop n'a rien rendu" }
        }
    }

    private fun confirmStart() {
        if (ReverseRunner.running) return
        if (!hasMicPermission()) { requestPermissionsIfNeeded(); toast("Autorisez le micro puis relancez"); return }
        val from = fromInput.text.toString().toIntOrNull()
        val to = toInput.text.toString().toIntOrNull()
        if (from == null || to == null || from !in SyuMic.MIC_TYPE_RANGE || to !in SyuMic.MIC_TYPE_RANGE || from > to) {
            toast("Plage C_MIC_TYPE : de 0 à 15, début ≤ fin"); return
        }
        val sources = sourceChecks.filter { it.first.isChecked }.map { it.second }
        if (sources.isEmpty()) { toast("Choisissez au moins une source"); return }
        val fallbackText = fallbackInput.text.toString().trim()
        val fallback = fallbackText.toIntOrNull()
        if (fallbackText.isNotEmpty() && (fallback == null || fallback !in SyuMic.MIC_TYPE_RANGE)) {
            toast("Valeur de repli : 0 à 15, ou vide"); return
        }
        val modeIdx = testModeSpinner.selectedItemPosition
        val params = ReverseRunner.Params(
            from = from, to = to, sources = sources,
            mode = if (modeIdx <= 0) null else AudioState.MODES[modeIdx - 1].second,
            speakerphone = null, sco = null,
            unmuteMic = unmute.isChecked,
            pauseMs = (pauseInput.text.toString().toLongOrNull() ?: 400L).coerceIn(250L, 5000L),
            reads = (readsInput.text.toString().toIntOrNull() ?: 12).coerceIn(3, 60),
            settleAfterCmdMs = (settleInput.text.toString().toLongOrNull() ?: 800L).coerceIn(0L, 10_000L),
            exportApks = exportApks.isChecked,
            fallbackMicType = fallback
        )
        // Rough duration: a read is ~80 ms at 16 kHz with the usual minimum buffer.
        val perSource = params.reads * 80 + params.pauseMs
        val seconds = ((to - from + 2) * (sources.size * perSource + params.settleAfterCmdMs + 1000)) / 1000
        val unknown = SyuMic.restoreValueOf(mic.micType.value?.int) == null
        val warn = if (unknown && fallback == null)
            "\n\nAttention : U_MIC_TYPE n'a pas encore répondu. Si rien n'arrive au lancement, C_MIC_TYPE ne pourra pas être remis " +
                "automatiquement. Indiquez une « valeur à remettre » si vous la connaissez."
        else ""
        AlertDialog.Builder(this)
            .setTitle("Parlez ou tapotez le micro pendant le test")
            .setMessage("Le test dure environ ${seconds / 60} min ${seconds % 60} s. Il essaie C_MIC_TYPE $from à $to " +
                "et mesure ${sources.size} source(s) pour chaque valeur.\n\nParlez ou tapotez le micro SANS ARRÊT " +
                "pendant tout le test, et ne touchez pas aux réglages. L'état de départ est remis à la fin, " +
                "même si vous appuyez sur Arrêter.$warn")
            .setPositiveButton("C'est parti") { _, _ ->
                vu.stop(); vuButton.text = "Démarrer le vumètre"
                if (!ReverseRunner.start(this, params)) toast("Un test est déjà en cours")
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun share() {
        val s = ReverseRunner.status.value
        val files = listOfNotNull(s.textReport, s.jsonReport).filter { it.exists() }
        if (files.isEmpty()) return
        val uris = files.mapNotNull { f ->
            runCatching { FileProvider.getUriForFile(this, "$packageName.files", f) }.getOrNull()
        }
        if (uris.isEmpty()) { toast("Rapport : ${files.first().absolutePath}"); return }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/plain"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList<Uri>(uris))
            putExtra(Intent.EXTRA_SUBJECT, "MicDiag ${files.first().nameWithoutExtension}")
            putExtra(Intent.EXTRA_TEXT, s.verdict ?: "")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, "Partager le rapport")) }
            .onFailure { toast("Aucune app de partage. Rapport : ${files.first().absolutePath}") }
    }

    // ── Permissions ──────────────────────────────────────────────────────────

    private fun hasMicPermission(): Boolean =
        Build.VERSION.SDK_INT < 23 ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun requestPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT < 23) return
        val wanted = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.WRITE_EXTERNAL_STORAGE,
            Manifest.permission.READ_EXTERNAL_STORAGE
        )
        if (Build.VERSION.SDK_INT >= 31) wanted += Manifest.permission.BLUETOOTH_CONNECT
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        renderStatus()
    }

    private fun askAllFiles() {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName")))
        }.onFailure { toast("Réglage indisponible : les rapports restent dans ${Storage.dir(this).absolutePath}") }
    }

    // ── Small view helpers ───────────────────────────────────────────────────

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun header(s: String) = TextView(this).apply {
        text = s
        textSize = 17f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, dp(18), 0, dp(4))
    }

    private fun note(s: String) = TextView(this).apply { text = s; textSize = 13f }

    private fun label(s: String) = TextView(this).apply {
        text = s
        textSize = 14f
        setPadding(0, 0, dp(8), 0)
    }

    private fun mono() = TextView(this).apply {
        typeface = Typeface.MONOSPACE
        textSize = 12f
        setTextIsSelectable(true)
    }

    private fun number(hint: String) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_NUMBER
        minWidth = dp(90)
    }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun check(s: String, onChange: (Boolean) -> Unit) = CheckBox(this).apply {
        text = s
        setOnCheckedChangeListener { _, on -> if (!updatingAudioViews) onChange(on) }
    }

    private fun spinner(items: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
    }

    private fun row(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }
}
