package com.openlauncher.app.diagnostic

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.openlauncher.app.syu.EvoqueCan
import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.FinalCanbus
import com.openlauncher.app.syu.FinalMain
import com.openlauncher.app.syu.FinalSound
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuGet
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.SyuValue
import com.syu.ipc.IRemoteToolkit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * « Vérification unité » : settles, with the owner at the wheel, the questions
 * the reverse and the repository disagree on, and writes the answers to
 * `Android/data/com.openlauncher.app/files/vendor/verif-v2.txt`.
 *
 * Three parts:
 * 1. **Bind** — which action answers: `com.syu.ms.toolkit` and `com.syu.ms`, each
 *    tried on a short-lived test binding of its own.
 * 2. **get()** — whether it answers on modules 0, 2 and 4. Never on module 7.
 * 3. **Steps** — the watched ids are subscribed (flag 1) and their values are
 *    recorded through guided steps: engine, reverse, lights, phone.
 *
 * Read-only from end to end: subscriptions and get() only, no `cmd()` on any
 * module. Every line of the report says « transaction refusée », « acceptée
 * sans valeur » or « valeur ».
 */
class UnitVerification(context: Context) {

    private val app = context.applicationContext
    private val bridge = SyuBridge.get(app)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    data class Watch(val module: Int, val id: Int, val name: String, val question: String)

    data class Step(val title: String, val instruction: String)

    data class UiState(
        val running: Boolean = false,
        val phase: String = "",
        val stepIndex: Int = -1,
        val values: List<Pair<Watch, String>> = emptyList(),
        val reportPath: String? = null,
        val lastWrite: String? = null,
        val finished: Boolean = false
    )

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private data class Event(val atMs: Long, val step: Int, val watch: Watch, val value: SyuValue)

    private val lock = Any()
    private val events = mutableListOf<Event>()
    private val current = linkedMapOf<Watch, SyuValue>()
    private val stepStartedAt = mutableListOf<Long>()
    private val bindLines = mutableListOf<String>()
    private val getLines = mutableListOf<String>()
    /** Key presses the launcher received during the run (steering-wheel buttons). */
    private val keyLines = mutableListOf<String>()
    private val subscriptions = java.util.concurrent.CopyOnWriteArrayList<SyuBridge.Subscription>()
    /** Register outcomes kept when the subscriptions are closed, for the final report. */
    private val finalOutcomes = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, SyuBridge.RegisterOutcome>()
    private var startedAt = 0L
    private var stepIndex = -1
    private var job: Job? = null

    val reportFile: File
        get() = File(File(app.getExternalFilesDir(null), "vendor"), REPORT_NAME)

    // ── Flow ──────────────────────────────────────────────────────────────────

    fun start() {
        if (_ui.value.running) return
        synchronized(lock) {
            events.clear(); current.clear(); stepStartedAt.clear()
            bindLines.clear(); getLines.clear(); keyLines.clear()
            stepIndex = -1
        }
        startedAt = System.currentTimeMillis()
        _ui.value = UiState(running = true, phase = "Test des liaisons au service…")
        bridge.acquire()
        job = scope.launch {
            probeBinds()
            _ui.update { it.copy(phase = "Attente de la liaison principale…") }
            waitForLink()
            _ui.update { it.copy(phase = "Test de get() sur les modules 0, 2, 4…") }
            probeGets()
            // Step 1 starts now, so the values pushed on subscription (flag 1)
            // are that step's starting point.
            synchronized(lock) {
                stepIndex = 0
                stepStartedAt += System.currentTimeMillis()
            }
            subscribeWatches()
            _ui.update { it.copy(phase = "", stepIndex = 0) }
            write()
        }
    }

    /** Ends the current step and starts the next; the last one finishes. */
    fun nextStep() {
        if (!_ui.value.running || _ui.value.stepIndex < 0) return
        val next = synchronized(lock) {
            stepIndex++
            stepStartedAt += System.currentTimeMillis()
            stepIndex
        }
        if (next >= STEPS.size) {
            finish()
            return
        }
        _ui.update { it.copy(stepIndex = next) }
        scope.launch { write() }
    }

    /** Stops listening and writes the final report. */
    fun finish() {
        if (!_ui.value.running) return
        job?.cancel()
        subscriptions.forEach { sub ->
            sub.outcomes.forEach { (id, outcome) -> finalOutcomes[sub.module to id] = outcome }
        }
        subscriptions.forEach { it.close() }
        subscriptions.clear()
        bridge.release()
        _ui.update { it.copy(running = false, finished = true, phase = "") }
        scope.launch { write() }
    }

    // ── Part 1: bind ──────────────────────────────────────────────────────────

    private suspend fun probeBinds() {
        for (action in SyuBridge.ACTIONS) {
            val line = probeBind(action)
            synchronized(lock) { bindLines += line }
        }
    }

    private suspend fun probeBind(action: String): String {
        val connected = CompletableDeferred<IBinder?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                connected.complete(service)
            }
            override fun onServiceDisconnected(name: ComponentName?) {}
            override fun onNullBinding(name: ComponentName?) { connected.complete(null) }
        }
        val label = "action %-20s".format(action)
        val t0 = System.currentTimeMillis()
        val accepted = withContext(Dispatchers.Main) {
            runCatching {
                app.bindService(Intent(action).setPackage(SyuBridge.PACKAGE), conn, Context.BIND_AUTO_CREATE)
            }
        }
        return try {
            accepted.exceptionOrNull()?.let {
                return "$label : transaction refusée (bindService a levé ${it.javaClass.simpleName}: ${it.message})"
            }
            if (accepted.getOrNull() != true) {
                return "$label : transaction refusée (bindService = false : aucun service ne répond à cette action)"
            }
            val binder = withTimeoutOrNull(BIND_TIMEOUT_MS) { connected.await() }
            val ms = System.currentTimeMillis() - t0
            when {
                !connected.isCompleted ->
                    "$label : acceptée sans valeur (bindService = true mais aucune connexion en ${BIND_TIMEOUT_MS / 1000} s)"
                binder == null ->
                    "$label : acceptée sans valeur (connexion avec un binder nul)"
                else -> {
                    val descriptor = runCatching { binder.interfaceDescriptor }.getOrNull()
                    val main = runCatching {
                        IRemoteToolkit.Stub.asInterface(binder).getRemoteModule(SyuModule.MAIN) != null
                    }.getOrElse { false }
                    "$label : valeur — connecté en $ms ms, descripteur=$descriptor, " +
                        "getRemoteModule(0)=${if (main) "ok" else "null"}"
                }
            }
        } finally {
            withContext(NonCancellable + Dispatchers.Main) { runCatching { app.unbindService(conn) } }
        }
    }

    private suspend fun waitForLink() {
        withTimeoutOrNull(LINK_TIMEOUT_MS) {
            while (bridge.link.value !is SyuBridge.Link.Connected) kotlinx.coroutines.delay(200)
        }
    }

    // ── Part 2: get() on 0, 2, 4 ──────────────────────────────────────────────

    private fun probeGets() {
        val lines = mutableListOf<String>()
        val targets = WATCHES.filter { it.module in GET_MODULES }.map { it.module to (it.id to it.name) } +
            EXTRA_GETS
        for ((module, idName) in targets.distinctBy { it.first to it.second.first }) {
            val (id, name) = idName
            val outcome = bridge.get(module, id)
            lines += "m%-2d id%-5d %-34s : %s".format(module, id, name, SyuGet.describe(outcome))
        }
        lines += "m7  (tous)  CANBUS                             : non demandé (règle : jamais de get() sur le module 7)"
        synchronized(lock) { getLines += lines }
    }

    // ── Part 3: steps ─────────────────────────────────────────────────────────

    private fun subscribeWatches() {
        WATCHES.groupBy { it.module }.forEach { (module, watches) ->
            val byId = watches.associateBy { it.id }
            subscriptions += bridge.subscribe(module, watches.map { it.id }) { _, id, value ->
                val watch = byId[id] ?: return@subscribe
                record(watch, value)
            }
        }
    }

    /**
     * Records a key the launcher received while the verification runs: the
     * steering-wheel buttons, if the head unit passes them on as key events.
     * Only while the launcher is in front — not while CarPlay is.
     */
    fun recordKey(event: android.view.KeyEvent) {
        if (!_ui.value.running || event.action != android.view.KeyEvent.ACTION_DOWN || event.repeatCount > 0) return
        synchronized(lock) {
            val step = if (stepIndex in STEPS.indices) "ét.${stepIndex + 1}" else "avant"
            keyLines += "%7.1f  %-5s %s (code %d, scan %d)".format(
                (System.currentTimeMillis() - startedAt) / 1000.0, step,
                android.view.KeyEvent.keyCodeToString(event.keyCode), event.keyCode, event.scanCode
            )
        }
    }

    private fun record(watch: Watch, value: SyuValue) {
        val changed = synchronized(lock) {
            val previous = current[watch]
            current[watch] = value
            if (!value.sameAs(previous)) {
                events += Event(System.currentTimeMillis(), stepIndex, watch, value)
                true
            } else false
        }
        if (changed) {
            val snapshot = synchronized(lock) { WATCHES.map { it to (current[it]?.describe() ?: "—") } }
            _ui.update { it.copy(values = snapshot) }
        }
    }

    // ── Report ────────────────────────────────────────────────────────────────

    private fun registerOutcome(watch: Watch): SyuBridge.RegisterOutcome? =
        subscriptions.firstOrNull { it.module == watch.module }?.outcomes?.get(watch.id)
            ?: finalOutcomes[watch.module to watch.id]

    private fun write() {
        val text = buildReport()
        val result = runCatching {
            val file = reportFile
            file.parentFile?.mkdirs()
            file.writeText(text)
            file.absolutePath
        }
        _ui.update {
            it.copy(
                reportPath = result.getOrNull() ?: it.reportPath,
                lastWrite = result.fold(
                    { "rapport écrit à ${TIME.format(Date())}" },
                    { e -> "écriture impossible : ${e.javaClass.simpleName}" }
                )
            )
        }
    }

    fun reportText(): String = runCatching { reportFile.readText() }.getOrElse { buildReport() }

    private fun buildReport(): String = synchronized(lock) {
        val version = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull()
        val lastStep = minOf(stepIndex, STEPS.size - 1)
        buildString {
            appendLine("VÉRIFICATION UNITÉ — verif-v2")
            appendLine("=".repeat(60))
            appendLine("Open Launcher $version — démarré le ${DATE.format(Date(startedAt))}")
            appendLine("Liaison principale : ${describeLink(bridge.link.value)}")
            bridge.lastFailure?.let { appendLine("Dernier échec de liaison : $it") }
            appendLine("Lecture seule : aucun cmd() envoyé, sur aucun module.")
            appendLine()
            appendLine("Légende : « transaction refusée » = l'appel lui-même a échoué ;")
            appendLine("« acceptée sans valeur » = appel accepté, rien reçu ; « valeur » = une donnée.")
            appendLine()

            appendLine("1. QUELLE ACTION DE BIND RÉPOND")
            appendLine("-".repeat(60))
            if (bindLines.isEmpty()) appendLine("(pas encore testé)")
            bindLines.forEach { appendLine(it) }
            appendLine()

            appendLine("2. get() SUR LES MODULES 0 (MAIN), 2 (BT), 4 (SOUND)")
            appendLine("-".repeat(60))
            if (getLines.isEmpty()) appendLine("(pas encore testé)")
            getLines.forEach { appendLine(it) }
            appendLine()

            appendLine("3. VALEURS PAR ÉTAPE (abonnement register(cb, id, 1))")
            appendLine("-".repeat(60))
            if (stepIndex < 0) appendLine("(étapes pas encore commencées)")
            STEPS.forEachIndexed { i, step ->
                val state = when {
                    i < stepIndex -> "faite"
                    i == stepIndex && _ui.value.running -> "en cours"
                    i == stepIndex -> "interrompue"
                    else -> "pas faite"
                }
                appendLine("  Étape ${i + 1} (${state}) : ${step.title}")
            }
            appendLine()
            WATCHES.forEach { w ->
                appendLine("m%d id%d %s — %s".format(w.module, w.id, w.name, w.question))
                val outcome = registerOutcome(w)
                val seen = events.filter { it.watch == w }
                when {
                    outcome is SyuBridge.RegisterOutcome.Refused ->
                        appendLine("    abonnement : transaction refusée (${outcome.reason})")
                    seen.isEmpty() && outcome == null && stepIndex < 0 ->
                        appendLine("    abonnement : pas encore fait")
                    seen.isEmpty() && outcome == null ->
                        appendLine("    abonnement : transaction refusée (service non lié, abonnement jamais envoyé)")
                    seen.isEmpty() ->
                        appendLine("    abonnement : acceptée sans valeur (aucune mise à jour reçue)")
                    else -> {
                        var previous: SyuValue? = null
                        for (i in 0..maxOf(lastStep, 0)) {
                            val atEnd = seen.lastOrNull { it.step <= i }?.value
                            val inStep = seen.filter { it.step == i }.map { it.value.describe() }.distinct()
                            val label = "    %-34s".format("${i + 1}. ${STEPS[i].title}")
                            val line = when {
                                atEnd == null -> "$label : acceptée sans valeur"
                                inStep.isEmpty() -> "$label : valeur ${atEnd.describe()} (inchangée)"
                                else -> "$label : valeur ${atEnd.describe()}" +
                                    (if (i > 0 && !atEnd.sameAs(previous)) "   <== CHANGÉ" else "") +
                                    (if (inStep.size > 1) "  (passé par ${inStep.joinToString(" → ")})" else "")
                            }
                            appendLine(line)
                            previous = atEnd ?: previous
                        }
                    }
                }
            }
            appendLine()

            appendLine("4. CHRONOLOGIE (chaque changement, secondes depuis le début)")
            appendLine("-".repeat(60))
            events.forEach { e ->
                val step = if (e.step in STEPS.indices) "ét.${e.step + 1}" else "avant"
                appendLine(
                    "%7.1f  %-5s m%d id%-5d %-28s %s".format(
                        (e.atMs - startedAt) / 1000.0, step, e.watch.module, e.watch.id,
                        e.watch.name, e.value.describe()
                    )
                )
            }
            stepStartedAt.forEachIndexed { i, at ->
                if (i < STEPS.size) {
                    appendLine("%7.1f  début de l'étape %d".format((at - startedAt) / 1000.0, i + 1))
                }
            }
            appendLine()

            appendLine("5. TOUCHES REÇUES PAR LE LAUNCHER (boutons du volant, launcher au premier plan)")
            appendLine("-".repeat(60))
            if (keyLines.isEmpty()) appendLine("  aucune")
            keyLines.forEach { appendLine(it) }
        }
    }

    private fun describeLink(link: SyuBridge.Link): String = when (link) {
        is SyuBridge.Link.Connected -> "connectée par l'action ${link.action} (descripteur ${link.descriptor})"
        is SyuBridge.Link.Binding -> "en cours (action ${link.action})"
        is SyuBridge.Link.Waiting -> "en attente : ${link.reason}"
        SyuBridge.Link.Idle -> "arrêtée"
    }

    companion object {
        const val REPORT_NAME = "verif-v2.txt"
        private const val BIND_TIMEOUT_MS = 5_000L
        private const val LINK_TIMEOUT_MS = 15_000L
        private val DATE = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.FRANCE)
        private val TIME = SimpleDateFormat("HH:mm:ss", Locale.FRANCE)

        private val GET_MODULES = setOf(SyuModule.MAIN, SyuModule.BT, SyuModule.SOUND)

        /** get() also asked for the volume, the one SOUND value known to work. */
        private val EXTRA_GETS = listOf(
            SyuModule.SOUND to (FinalSound.U_VOL to "SOUND U_VOL"),
            SyuModule.SOUND to (FinalSound.U_MUTE to "SOUND U_MUTE"),
            SyuModule.SOUND to (FinalSound.U_SB to "SOUND U_SB (source)"),
            SyuModule.MAIN to (FinalMain.U_APP_ID to "MAIN U_APP_ID"),
            SyuModule.MAIN to (FinalMain.U_MCU_VER to "MAIN U_MCU_VER")
        )

        val WATCHES: List<Watch> = listOf(
            Watch(SyuModule.MAIN, FinalMain.U_BACKCAR, "MAIN U_BACKCAR", "marche arrière ?"),
            Watch(SyuModule.CANBUS, FinalCanbus.U_CAR_BACKCAR, "CANBUS U_CAR_BACKCAR / 0450 clignot. D",
                "marche arrière, ou clignotant droit ?"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_GEAR, "CANBUS id 131 rapport (0450)", "valeur en R ?"),
            Watch(SyuModule.MAIN, FinalMain.U_LAMPLET, "MAIN U_LAMPLET", "suit les phares ?"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_DIPPED, "CANBUS id 98 croisement (0450)", "suit les phares ?"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_MAIN_BEAM, "CANBUS id 99 route (0450)", "repère"),
            Watch(SyuModule.MAIN, FinalMain.U_HANDBRAKE, "MAIN U_HANDBRAKE", "repère"),
            Watch(SyuModule.MAIN, FinalMain.U_ACC_ON, "MAIN U_ACC_ON", "contact"),
            Watch(SyuModule.MAIN, FinalMain.U_CAR_BATTERY_VATAGE, "MAIN U_CAR_BATTERY_VATAGE", "tension, échelle ?"),
            Watch(SyuModule.MAIN, FinalMain.U_BACKCAR_TYPE, "MAIN U_BACKCAR_TYPE", "caméra"),
            Watch(SyuModule.MAIN, FinalMain.U_SIGNAL_ON, "MAIN U_SIGNAL_ON", "caméra"),
            Watch(SyuModule.MAIN, FinalMain.U_SIGNAL_NTSC_PAL, "MAIN U_SIGNAL_NTSC_PAL", "caméra"),
            Watch(SyuModule.MAIN, FinalMain.U_CAMERA_VOTAGE, "MAIN U_CAMERA_VOTAGE", "caméra"),
            Watch(SyuModule.MAIN, FinalMain.U_CAMERA_AHD_ENABLE, "MAIN U_CAMERA_AHD_ENABLE", "caméra AHD/CVBS"),
            Watch(SyuModule.MAIN, FinalMain.U_MIC_TYPE, "MAIN U_MIC_TYPE", "micro"),
            Watch(SyuModule.CANBUS, FinalCanbus.U_CAR_BT_ON, "CANBUS U_CAR_BT_ON", "BT d'origine"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_CAR_UI_STATE, "CANBUS id 109 U_CAR_UI_STATE (0450)", "écran d'origine ?"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_CAR_AUDIO_STATE, "CANBUS id 110 U_CAR_AUDIO_STATE (0450)", "source d'origine ?"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_CAR_VOICE_STATE, "CANBUS id 111 U_CAR_VOICE_STATE (0450)", "appel d'origine ?"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_CAR_BT_TIME_M, "CANBUS id 159 U_CAR_BT_TIME_M (0450)", "durée appel d'origine"),
            Watch(SyuModule.CANBUS, EvoqueCan.ID_CAR_BT_TIME_S, "CANBUS id 160 U_CAR_BT_TIME_S (0450)", "durée appel d'origine"),
            Watch(SyuModule.MAIN, FinalMain.U_APP_ID, "MAIN U_APP_ID", "source (12 = tél. voiture ?)"),
            Watch(SyuModule.BT, FinalBt.U_PHONE_STATE, "BT U_PHONE_STATE", "téléphone"),
            Watch(SyuModule.BT, FinalBt.U_MIC_LEVEL, "BT U_MIC_LEVEL", "micro"),
            Watch(SyuModule.MAIN, FinalMain.U_ECARLINK_ON, "MAIN U_ECARLINK_ON", "CarPlay actif ?"),
            Watch(SyuModule.BT, FinalBt.U_HFP, "BT U_HFP", "téléphone"),
            Watch(SyuModule.BT, FinalBt.U_A2DP_SINK_STATE, "BT U_A2DP_SINK_STATE", "musique BT"),
            Watch(SyuModule.SOUND, FinalSound.U_VOL, "SOUND U_VOL", "repère (marche déjà)")
        )

        val STEPS: List<Step> = listOf(
            Step(
                "Départ : contact, moteur arrêté, P",
                "Contact mis, moteur arrêté, levier sur P (ou point mort + frein à main). " +
                    "Phares éteints. Téléphone NON connecté en Bluetooth. Attendez 10 secondes."
            ),
            Step(
                "Moteur tournant, sur P",
                "Démarrez le moteur. Restez sur P, frein à main serré. Attendez 10 secondes."
            ),
            Step(
                "Marche arrière (R)",
                "Pied sur le frein, passez la marche arrière (R). Ne bougez pas. Restez 10 secondes. " +
                    "L'écran de la caméra peut s'afficher : revenez ensuite dans l'application."
            ),
            Step(
                "Retour sur P",
                "Remettez le levier sur P (ou point mort). Attendez 10 secondes."
            ),
            Step(
                "Phares allumés",
                "Allumez les feux de croisement (position phares, pas AUTO). Attendez 10 secondes."
            ),
            Step(
                "Phares éteints",
                "Éteignez les phares. Attendez 10 secondes."
            ),
            Step(
                "Téléphone connecté + musique",
                "Connectez votre téléphone en Bluetooth à l'autoradio, puis lancez une musique " +
                    "sur le téléphone. Attendez 15 secondes."
            ),
            Step(
                "Appel (facultatif)",
                "À l'arrêt uniquement : appelez un numéro depuis le téléphone, attendez que ça sonne, " +
                    "raccrochez. Sinon passez directement à la suite."
            ),
            Step(
                "Appel par le Bluetooth de la VOITURE (facultatif)",
                "Déconnectez le téléphone de l'autoradio. Connectez-le au Bluetooth d'origine de la " +
                    "voiture (comme d'habitude), passez un appel avec le bouton du volant, parlez " +
                    "15 secondes, raccrochez avec le volant. Sinon passez."
            ),
            Step(
                "Boutons du volant (sur cet écran)",
                "Reconnectez le téléphone à l'autoradio. Restez sur cet écran et appuyez une fois sur " +
                    "chaque bouton du volant, dans cet ordre : décrocher, raccrocher, piste suivante, " +
                    "piste précédente, volume +, volume −, commande vocale. Attendez 2 secondes entre chaque."
            ),
            Step(
                "CarPlay + appel au volant",
                "Lancez CarPlay. Faites-vous appeler : décrochez avec le bouton du volant, parlez 10 s, " +
                    "raccrochez au volant. Notez si ça a marché. Revenez ensuite sur cet écran."
            )
        )
    }
}
