package com.openlauncher.app.ui.screen

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.openlauncher.app.diagnostic.CanIdDumper
import com.openlauncher.app.diagnostic.CanbusDbDumper
import com.openlauncher.app.diagnostic.MicProbe
import com.openlauncher.app.diagnostic.UnitVerification
import com.openlauncher.app.diagnostic.VendorApkExporter
import com.openlauncher.app.diagnostic.VendorInterfaceDumper
import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.ui.components.DiagnosticsDialog
import com.openlauncher.app.ui.components.SyuLiveDialog
import com.openlauncher.app.ui.theme.LocalDayMode
import com.openlauncher.app.ui.theme.contrastOn
import com.openlauncher.app.util.CrashLog
import com.openlauncher.app.viewmodel.VehicleViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The one place for every diagnostic: the unit verification the owner runs in
 * the car, the state of the SYU link, and the probes and dumps that used to sit
 * at the bottom of the settings.
 *
 * Everything here reads; nothing sends a command to the head unit.
 */
@Composable
fun DiagnosticScreen(
    vehicleVm: VehicleViewModel,
    accent: Color,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isDayMode = LocalDayMode.current
    val textColor = if (isDayMode) Color(0xFF111111) else Color(0xFFDDDDDD)
    val subColor = if (isDayMode) Color(0xFF666666) else Color(0xFF9A9A9A)
    val scope = rememberCoroutineScope()

    val link by vehicleVm.link.collectAsState()
    val main by vehicleVm.main.collectAsState()
    val sound by vehicleVm.sound.collectAsState()
    val bt by vehicleVm.bt.collectAsState()
    val canbus by vehicleVm.canbus.collectAsState()
    val verif by vehicleVm.verification.ui.collectAsState()

    var showReport by remember { mutableStateOf<String?>(null) }
    var exportResult by remember { mutableStateOf<String?>(null) }
    var showSyuLive by remember { mutableStateOf(false) }
    var showUnitInfo by remember { mutableStateOf(false) }
    var probeRunning by remember { mutableStateOf(vehicleVm.probeRunning) }
    var probeStatus by remember { mutableStateOf<String?>(null) }
    var micResult by remember { mutableStateOf<String?>(null) }
    var canIdResult by remember { mutableStateOf<String?>(null) }
    var canDbResult by remember { mutableStateOf<String?>(null) }
    var vendorExport by remember { mutableStateOf<String?>(null) }
    var lastCrash by remember { mutableStateOf(CrashLog.read(context)) }

    // CreateDocument needs no storage permission and lets the owner pick a USB
    // stick — on a head unit usually the only practical way to get a file off.
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        exportResult = if (uri == null) null else runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(vehicleVm.verification.reportText().toByteArray())
            } ?: error("no stream")
            "rapport exporté"
        }.getOrElse { "export impossible : ${it.javaClass.simpleName}" }
    }

    fun runMicProbe() {
        // Off the main thread: opening each audio source blocks for as long as
        // the driver takes.
        micResult = "probing…"
        scope.launch(Dispatchers.IO) {
            val result = runCatching {
                val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
                val text = MicProbe.run(context, File(dir, "mic-probe.txt"))
                val muted = text.lineSequence().firstOrNull { it.startsWith("microphone muted") }
                "saved · ${muted.orEmpty()}"
            }.getOrElse { "failed: ${it.javaClass.simpleName} — partial file saved" }
            withContext(Dispatchers.Main) { micResult = result }
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) runMicProbe() else micResult = "permission refused" }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) {
                Icon(Icons.Default.ChevronLeft, null, tint = accent)
                Text("RÉGLAGES", color = accent, fontSize = 11.sp, letterSpacing = 1.sp)
            }
            Spacer(Modifier.width(12.dp))
            Text("DIAGNOSTIC", color = textColor, fontSize = 14.sp, letterSpacing = 3.sp)
        }

        // ── Unit verification ────────────────────────────────────────────────
        Section("Vérification unité — verif-v2", subColor) {
            Text(
                "À faire dans la voiture, à l'arrêt. L'application ne fait que lire : " +
                    "aucune commande n'est envoyée à l'autoradio ni à la voiture. " +
                    "Le rapport est écrit dans Android/data/com.openlauncher.app/files/vendor/" +
                    UnitVerification.REPORT_NAME + " à chaque étape.",
                color = subColor, fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))

            when {
                verif.running && verif.stepIndex < 0 -> {
                    Text(verif.phase.ifEmpty { "Préparation…" }, color = accent, fontSize = 15.sp)
                }
                verif.running -> {
                    val step = UnitVerification.STEPS[verif.stepIndex]
                    Text(
                        "ÉTAPE ${verif.stepIndex + 1} / ${UnitVerification.STEPS.size} — ${step.title}",
                        color = accent, fontSize = 16.sp, fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(step.instruction, color = textColor, fontSize = 15.sp)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val last = verif.stepIndex == UnitVerification.STEPS.lastIndex
                        BigButton(if (last) "TERMINER" else "ÉTAPE SUIVANTE  ›", accent) {
                            vehicleVm.verification.nextStep()
                        }
                        OutlinedButton(onClick = { vehicleVm.verification.finish() }) {
                            Text("Arrêter et écrire le rapport", color = subColor, fontSize = 12.sp)
                        }
                    }
                }
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BigButton(
                            if (verif.finished) "RECOMMENCER" else "DÉMARRER LA VÉRIFICATION",
                            accent
                        ) { vehicleVm.verification.start() }
                        if (verif.finished) {
                            OutlinedButton(onClick = { showReport = vehicleVm.verification.reportText() }) {
                                Text("Voir le rapport", color = textColor, fontSize = 12.sp)
                            }
                            OutlinedButton(onClick = {
                                exportResult = runCatching {
                                    exporter.launch(UnitVerification.REPORT_NAME)
                                    null
                                }.getOrElse { "pas de sélecteur de fichier : le rapport reste dans ${verif.reportPath}" }
                            }) {
                                Text("Exporter (clé USB…)", color = textColor, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            listOfNotNull(verif.lastWrite, verif.reportPath, exportResult).forEach {
                Text(it, color = subColor, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            if (verif.values.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text("Valeurs reçues", color = subColor, fontSize = 11.sp, letterSpacing = 1.sp)
                verif.values.forEach { (watch, value) ->
                    Text(
                        "m${watch.module} id${watch.id}  ${watch.name} : $value",
                        color = textColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // ── SYU link ─────────────────────────────────────────────────────────
        Section("Liaison SYU (com.syu.ms)", subColor) {
            val linkText = when (val l = link) {
                is SyuBridge.Link.Connected -> "connectée · action ${l.action} · ${l.descriptor ?: "?"}"
                is SyuBridge.Link.Binding -> "liaison en cours · action ${l.action} · tour ${l.round}"
                is SyuBridge.Link.Waiting -> "en attente (${l.reason}) · nouvel essai dans ${l.retryInMs / 1000} s"
                SyuBridge.Link.Idle -> "arrêtée"
            }
            Mono(linkText, textColor)
            vehicleVm.bridge.lastFailure?.let { Mono("dernier échec : $it", subColor) }
            val subs = vehicleVm.bridge.subscriptionsSnapshot()
            val refused = subs.sumOf { s ->
                s.outcomes.values.count { it is SyuBridge.RegisterOutcome.Refused }
            }
            Mono("${subs.size} abonnements · ${subs.sumOf { it.ids.size }} ids · $refused refusés", subColor)
            Spacer(Modifier.height(6.dp))
            Mono(
                "CAN   régime=${canbus.engineRpm ?: "—"}  vitesse=${canbus.speedKph ?: "—"}  " +
                    "rapport=${canbus.gearRaw ?: "—"}  ext=${canbus.outsideTempC ?: "—"}°C  " +
                    "alerte carbu=${canbus.lowFuelWarning ?: "—"}",
                textColor
            )
            Mono(
                "MAIN  marche AR=${main.reverse ?: "—"}  éclairage=${main.lamplet ?: "—"}  " +
                    "ACC=${main.accOn ?: "—"}  batterie(brut)=${main.batteryRaw ?: "—"}",
                textColor
            )
            Mono(
                "SON   volume=${sound.volume ?: "—"}  muet=${sound.muted ?: "—"}  source=${sound.source ?: "—"}",
                textColor
            )
            Mono(
                "BT    tél=${bt.phoneState?.let { FinalBt.phoneStateName(it) } ?: "—"}  " +
                    "a2dp=${bt.a2dpState?.let { FinalBt.a2dpStateName(it) } ?: "—"}  " +
                    "nom=${bt.phoneName ?: "—"}",
                textColor
            )
        }

        // ── Tools ────────────────────────────────────────────────────────────
        Section("Outils", subColor) {
            ToolButton("Live Vehicle Values", "Watch which id moves as you turn a knob",
                Icons.Default.Timeline, textColor, subColor) {
                vehicleVm.startProbe()
                probeRunning = true
                showSyuLive = true
            }
            ToolButton(
                "Probe Vehicle Data",
                probeStatus ?: if (probeRunning) "sweeping — press again to save syu-probe.txt"
                else "Subscribes every id of modules 0–15 and records a timeline",
                Icons.Default.Sensors, textColor, subColor
            ) {
                if (probeRunning) {
                    probeStatus = vehicleVm.probe.writeReport() + "  ·  " + vehicleVm.probe.status.value
                    vehicleVm.stopProbe()
                    probeRunning = false
                } else {
                    vehicleVm.startProbe()
                    probeRunning = true
                    probeStatus = "sweeping — press again in ~20s to save"
                }
            }
            ToolButton("Probe Microphone", micResult ?: "Tests every audio source for a usable signal",
                Icons.Default.Mic, textColor, subColor) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED
                ) runMicProbe() else runCatching { micPermission.launch(Manifest.permission.RECORD_AUDIO) }
            }
            ToolButton("Dump Vendor Data IDs",
                canIdResult ?: "Reads the id constants out of the installed CAN box class",
                Icons.Default.Tag, textColor, subColor) {
                canIdResult = "reading…"
                scope.launch(Dispatchers.IO) {
                    val result = runCatching {
                        val text = CanIdDumper.dump(context)
                        val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
                        File(dir, "can-ids.txt").writeText(text)
                        "saved · ${text.lines().size} lines"
                    }.getOrElse { "failed: ${it.javaClass.simpleName}: ${it.message}" }
                    withContext(Dispatchers.Main) { canIdResult = result }
                }
            }
            ToolButton("Dump CAN Database",
                canDbResult ?: "Reads the vendor id table out of protocolupdate",
                Icons.Default.Storage, textColor, subColor) {
                canDbResult = "reading…"
                scope.launch(Dispatchers.IO) {
                    val result = runCatching {
                        val text = CanbusDbDumper.dump(context)
                        val dir = File(context.getExternalFilesDir(null), "vendor").apply { mkdirs() }
                        val file = File(dir, "canbus-db.txt")
                        file.writeText(text)
                        "saved to ${file.absolutePath}"
                    }.getOrElse { "failed: ${it.javaClass.simpleName}" }
                    withContext(Dispatchers.Main) { canDbResult = result }
                }
            }
            ToolButton("Dump Vendor Interfaces",
                vendorExport ?: "Reads the SYU AIDL signatures out as text",
                Icons.Default.Archive, textColor, subColor) {
                vendorExport = runCatching {
                    val text = VendorInterfaceDumper.dump(context)
                    val file = File(VendorApkExporter.exportDir(context), "syu-interfaces.txt")
                    file.writeText(text)
                    "saved to ${file.absolutePath}"
                }.getOrElse { "failed: ${it.javaClass.simpleName}" }
            }
            ToolButton(
                "Last Crash",
                lastCrash?.lineSequence()?.firstOrNull { it.startsWith("when") }?.plus(" — press to clear")
                    ?: ("None recorded · last step: " + (CrashLog.lastStep(context)?.trim() ?: "none")),
                Icons.Default.BugReport, textColor, subColor
            ) {
                CrashLog.clear(context)
                lastCrash = null
            }
            ToolButton("Head Unit Diagnostics", "Screen metrics, sensors, vendor packages",
                Icons.Default.Info, textColor, subColor) { showUnitInfo = true }
        }
        Spacer(Modifier.height(32.dp))
    }

    showReport?.let { text ->
        AlertDialog(
            onDismissRequest = { showReport = null },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.VerifiedUser, null, tint = accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(UnitVerification.REPORT_NAME, color = accent, fontSize = 12.sp)
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(text, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                TextButton(onClick = { showReport = null }) { Text("FERMER", color = accent) }
            }
        )
    }

    if (showSyuLive) {
        SyuLiveDialog(probe = vehicleVm.probe, accent = accent, onDismiss = { showSyuLive = false })
    }

    if (showUnitInfo) {
        DiagnosticsDialog(accent = accent, onDismiss = { showUnitInfo = false })
    }
}

@Composable
private fun Section(title: String, color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(title.uppercase(), color = color, fontSize = 11.sp, letterSpacing = 2.sp)
        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp), color = color.copy(alpha = 0.3f))
        content()
    }
}

@Composable
private fun Mono(text: String, color: Color) {
    Text(text, color = color, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
}

@Composable
private fun BigButton(label: String, accent: Color, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = contrastOn(accent)),
        modifier = Modifier.height(56.dp)
    ) {
        Text(label, fontSize = 15.sp, letterSpacing = 1.sp)
    }
}

@Composable
private fun ToolButton(
    label: String,
    sublabel: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    textColor: Color,
    subColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(label, color = textColor, fontSize = 13.sp)
            Text(sublabel, color = subColor, fontSize = 11.sp)
        }
        Icon(Icons.Default.ChevronRight, null, tint = subColor, modifier = Modifier.size(16.dp))
    }
}
