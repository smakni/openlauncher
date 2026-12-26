package com.openlauncher.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.FinalMain
import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuModule
import com.openlauncher.app.syu.client.BtClient
import com.openlauncher.app.ui.components.ConfirmDialog
import com.openlauncher.app.ui.theme.LocalDayMode
import com.openlauncher.app.viewmodel.VehicleViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class PhoneTab(val label: String, val icon: ImageVector) {
    KEYPAD("Clavier", Icons.Default.Dialpad),
    CONTACTS("Contacts", Icons.Default.Contacts),
    HISTORY("Historique", Icons.Default.History),
    DEVICES("Appareils", Icons.Default.Bluetooth),
    MIC("Micro", Icons.Default.Mic)
}

/**
 * The phone, inside the launcher: keypad, contacts, call log, paired phones and
 * the microphone setting. Replaces opening the vendor's com.syu.bt.
 *
 * Everything goes through the head unit's own Bluetooth (module 2). The call
 * itself is shown by [CallOverlay], above every screen.
 */
@Composable
fun PhoneScreen(
    vehicleVm: VehicleViewModel,
    accent: Color,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bt by vehicleVm.bt.collectAsState()
    val isDayMode = LocalDayMode.current
    val textColor = if (isDayMode) Color(0xFF111111) else Color(0xFFDDDDDD)
    val subColor = if (isDayMode) Color(0xFF666666) else Color(0xFF8A8A8A)
    var tab by remember { mutableStateOf(PhoneTab.KEYPAD) }
    var message by remember { mutableStateOf<String?>(null) }
    val report: (SyuBridge.CmdOutcome) -> Unit = { outcome ->
        message = (outcome as? SyuBridge.CmdOutcome.Refused)?.let { "Commande refusée : ${it.reason}" }
    }

    Row(modifier = modifier.fillMaxSize().padding(16.dp)) {
        // ── Left: status + tabs ─────────────────────────────────────────────
        Column(modifier = Modifier.width(240.dp).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable(onClick = onBack)) {
                Icon(Icons.Default.ChevronLeft, null, tint = subColor)
                Text("TÉLÉPHONE", color = subColor, fontSize = 13.sp, letterSpacing = 3.sp)
            }
            Spacer(Modifier.height(12.dp))
            StatusCard(bt, accent, textColor, subColor)
            Spacer(Modifier.height(16.dp))
            PhoneTab.entries.forEach { t ->
                val active = t == tab
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (active) accent.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable { tab = t; message = null }
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                ) {
                    Icon(t.icon, null, tint = if (active) accent else subColor, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(t.label, color = if (active) accent else textColor, fontSize = 18.sp)
                }
            }
            message?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = Color(0xFFFF7043), fontSize = 13.sp)
            }
        }
        Spacer(Modifier.width(24.dp))
        // ── Right: the tab ──────────────────────────────────────────────────
        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
            when (tab) {
                PhoneTab.KEYPAD -> KeypadTab(bt, accent, textColor, subColor,
                    onDial = { report(vehicleVm.phone.dial(it)) },
                    onRedial = { report(vehicleVm.phone.redial()) })
                PhoneTab.CONTACTS -> ContactsTab(bt, accent, textColor, subColor,
                    onDownload = { report(vehicleVm.phone.downloadContacts()) },
                    onDial = { report(vehicleVm.phone.dial(it)) })
                PhoneTab.HISTORY -> HistoryTab(bt, accent, textColor, subColor,
                    onDownload = { report(vehicleVm.phone.downloadCallLog()) },
                    onDial = { report(vehicleVm.phone.dial(it)) })
                PhoneTab.DEVICES -> DevicesTab(vehicleVm, bt, accent, textColor, subColor, report)
                PhoneTab.MIC -> MicTab(vehicleVm, accent, textColor, subColor, report)
            }
        }
    }
}

@Composable
private fun StatusCard(bt: BtClient.State, accent: Color, textColor: Color, subColor: Color) {
    val connected = bt.phoneConnected == true
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (connected) accent.copy(alpha = 0.10f) else Color(0x22888888))
            .padding(12.dp)
    ) {
        Text(
            when {
                bt.phoneState == null -> "Bluetooth : pas de réponse"
                connected -> "Connecté"
                bt.phoneState == FinalBt.PHONE_PAIR -> "Appairage…"
                else -> "Aucun téléphone"
            },
            color = if (connected) accent else subColor, fontSize = 14.sp
        )
        Text(
            bt.phoneName?.takeIf { it.isNotBlank() } ?: "—",
            color = textColor, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (bt.a2dpConnected) Text("Musique BT disponible", color = subColor, fontSize = 12.sp)
        bt.localName?.let { Text("Autoradio : $it", color = subColor, fontSize = 12.sp) }
    }
}

@Composable
private fun KeypadTab(
    bt: BtClient.State,
    accent: Color,
    textColor: Color,
    subColor: Color,
    onDial: (String) -> Unit,
    onRedial: () -> Unit
) {
    var number by remember { mutableStateOf("") }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxSize()) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    number.ifEmpty { "Numéro" },
                    color = if (number.isEmpty()) subColor else textColor,
                    fontSize = 40.sp, letterSpacing = 2.sp
                )
                if (number.isNotEmpty()) {
                    Spacer(Modifier.width(12.dp))
                    Icon(
                        Icons.Default.Clear, "Effacer", tint = subColor,
                        modifier = Modifier.size(36.dp).clickable { number = number.dropLast(1) }
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                OutlinedButton(onClick = onRedial, enabled = bt.phoneConnected == true) {
                    Text("RAPPELER LE DERNIER", color = subColor)
                }
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .clip(CircleShape)
                        .background(if (number.isNotEmpty() && bt.phoneConnected == true) Color(0xFF2E7D32) else Color(0xFF444444))
                        .clickable(enabled = number.isNotEmpty()) { onDial(number) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Call, "Appeler", tint = Color.White, modifier = Modifier.size(40.dp))
                }
            }
            if (bt.phoneConnected != true) {
                Spacer(Modifier.height(12.dp))
                Text("Connectez un téléphone (onglet Appareils)", color = subColor, fontSize = 14.sp)
            }
        }
        Keypad(accent = accent, keySize = 84) { c -> if (number.length < 24) number += c }
    }
}

@Composable
private fun ListHeader(title: String, action: String, subColor: Color, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(title, color = subColor, fontSize = 13.sp, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = onAction) { Text(action, color = subColor) }
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun PersonRow(
    title: String,
    subtitle: String,
    textColor: Color,
    subColor: Color,
    accent: Color,
    onCall: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onCall).padding(vertical = 10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = textColor, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = subColor, fontSize = 14.sp, maxLines = 1)
        }
        Icon(Icons.Default.Call, "Appeler", tint = accent, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun ContactsTab(
    bt: BtClient.State,
    accent: Color,
    textColor: Color,
    subColor: Color,
    onDownload: () -> Unit,
    onDial: (String) -> Unit
) {
    var filter by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader(
            "CONTACTS (${bt.contacts.size})" + pbapLabel(bt.pbapState),
            "TÉLÉCHARGER DU TÉLÉPHONE", subColor, onDownload
        )
        // Initial-letter filter: no keyboard needed in a car.
        val initials = bt.contacts.mapNotNull { it.name.firstOrNull()?.uppercaseChar() }.distinct().sorted()
        if (initials.size > 1) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (listOf('•') + initials).take(28).forEach { c ->
                    val key = if (c == '•') "" else c.toString()
                    Text(
                        c.toString(),
                        color = if (filter == key) accent else subColor,
                        fontSize = 18.sp,
                        modifier = Modifier.clickable { filter = key }.padding(4.dp)
                    )
                }
            }
        }
        val shown = if (filter.isEmpty()) bt.contacts else bt.contacts.filter { it.name.uppercase().startsWith(filter) }
        if (shown.isEmpty()) {
            Text(
                "Aucun contact. Appuyez sur « Télécharger » et acceptez le partage des contacts sur le téléphone.",
                color = subColor, fontSize = 15.sp
            )
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(shown) { _, c ->
                PersonRow(c.name, c.number, textColor, subColor, accent) { onDial(c.number) }
            }
        }
    }
}

private fun pbapLabel(state: Int?): String = when (state) {
    FinalBt.PBAP_LOAD, FinalBt.PBAP_RECORD_LOAD -> " — téléchargement…"
    else -> ""
}

@Composable
private fun HistoryTab(
    bt: BtClient.State,
    accent: Color,
    textColor: Color,
    subColor: Color,
    onDownload: () -> Unit,
    onDial: (String) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        ListHeader("HISTORIQUE (${bt.records.size})" + pbapLabel(bt.pbapState), "METTRE À JOUR", subColor, onDownload)
        if (bt.records.isEmpty()) {
            Text("Aucun appel chargé. Appuyez sur « Mettre à jour ».", color = subColor, fontSize = 15.sp)
        }
        LazyColumn(modifier = Modifier.fillMaxSize()) {
            itemsIndexed(bt.records) { _, r ->
                val title = r.name.takeIf { it != r.number } ?: nameFor(r.number, bt.contacts) ?: r.number
                val sub = listOfNotNull(r.number.takeIf { it != title }, r.time).joinToString("  ·  ")
                PersonRow(title, sub, textColor, subColor, accent) { onDial(r.number) }
            }
        }
    }
}

@Composable
private fun DevicesTab(
    vehicleVm: VehicleViewModel,
    bt: BtClient.State,
    accent: Color,
    textColor: Color,
    subColor: Color,
    report: (SyuBridge.CmdOutcome) -> Unit
) {
    var confirmDisconnect by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "Pour appairer un nouveau téléphone : sur le téléphone, Réglages › Bluetooth, choisissez " +
                "« ${bt.localName ?: "le nom de l'autoradio"} »" + (bt.pinCode?.let { ", code $it" } ?: "") + ".",
            color = subColor, fontSize = 15.sp
        )
        Spacer(Modifier.height(12.dp))
        ListHeader("TÉLÉPHONES APPAIRÉS (${bt.paired.size})", "ACTUALISER", subColor) { report(vehicleVm.phone.queryPaired()) }
        bt.paired.forEachIndexed { i, d -> DeviceRow(d, i, bt, accent, textColor, subColor) { report(vehicleVm.phone.connect(d, i)) } }
        if (bt.phoneConnected == true) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { confirmDisconnect = true }) { Text("DÉCONNECTER ${bt.phoneName ?: ""}", color = subColor) }
        }
        Spacer(Modifier.height(20.dp))
        ListHeader("RECHERCHE (${bt.found.size})", "RECHERCHER", subColor) { report(vehicleVm.phone.discover()) }
        bt.found.forEachIndexed { i, d -> DeviceRow(d, i, bt, accent, textColor, subColor) { report(vehicleVm.phone.connect(d, i)) } }
        Spacer(Modifier.height(20.dp))
        TechnicalPanel(vehicleVm, subColor)
    }
    if (confirmDisconnect) {
        ConfirmDialog(
            title = "Déconnecter le téléphone ?",
            message = "Le téléphone ${bt.phoneName ?: ""} sera déconnecté de l'autoradio.",
            confirmLabel = "Déconnecter",
            onConfirm = { confirmDisconnect = false; report(vehicleVm.phone.disconnect()) },
            onDismiss = { confirmDisconnect = false }
        )
    }
}

@Composable
private fun DeviceRow(
    d: BtClient.Device,
    index: Int,
    bt: BtClient.State,
    accent: Color,
    textColor: Color,
    subColor: Color,
    onConnect: () -> Unit
) {
    val current = d.address.isNotEmpty() && d.address.equals(bt.phoneAddress, ignoreCase = true) && bt.phoneConnected == true
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(enabled = !current, onClick = onConnect).padding(vertical = 10.dp)
    ) {
        Icon(Icons.Default.Bluetooth, null, tint = if (current) accent else subColor, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(d.name.ifEmpty { "Appareil ${index + 1}" }, color = textColor, fontSize = 18.sp)
            if (d.address.isNotEmpty()) Text(d.address, color = subColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        Text(if (current) "CONNECTÉ" else "CONNECTER", color = if (current) accent else subColor, fontSize = 13.sp)
    }
}

/** Raw payloads of the list events and the last commands: what to photograph if a list looks wrong. */
@Composable
private fun TechnicalPanel(vehicleVm: VehicleViewModel, subColor: Color) {
    var open by remember { mutableStateOf(false) }
    val raw by vehicleVm.btRawLists.collectAsState()
    val commands by vehicleVm.commands.collectAsState()
    val canbus by vehicleVm.canbus.collectAsState()
    val main by vehicleVm.main.collectAsState()
    Text(
        if (open) "▾ DÉTAILS TECHNIQUES" else "▸ DÉTAILS TECHNIQUES (à photographier si une liste est fausse)",
        color = subColor, fontSize = 13.sp, letterSpacing = 1.sp,
        modifier = Modifier.clickable { open = !open }.padding(vertical = 6.dp)
    )
    if (!open) return
    val time = SimpleDateFormat("HH:mm:ss", Locale.FRANCE)
    val mono: @Composable (String) -> Unit = { Text(it, color = subColor, fontSize = 12.sp, fontFamily = FontFamily.Monospace) }
    mono("Téléphone d'origine (CAN, lecture seule) : U_CAR_BT_ON=${canbus.carBtOn ?: "—"}  " +
        "109=${canbus.carUiState ?: "—"}  110=${canbus.carAudioState ?: "—"}  111=${canbus.carVoiceState ?: "—"}  " +
        "appel=${canbus.carCallMinutes ?: "—"}:${canbus.carCallSeconds ?: "—"}  source MAIN=${main.appId ?: "—"}  " +
        "U_ECARLINK_ON=${main.ecarlinkOn ?: "—"}")
    Spacer(Modifier.height(6.dp))
    mono("Listes reçues (id : payload) :")
    raw.takeLast(12).forEach { (id, v) -> mono("  ${FinalBt.NAMES[id] ?: id} : ${v.describe()}") }
    Spacer(Modifier.height(6.dp))
    mono("Commandes envoyées :")
    commands.takeLast(12).forEach { c ->
        val name = if (c.module == SyuModule.BT) FinalBt.COMMAND_NAMES[c.code] else if (c.code == FinalMain.C_MIC_TYPE) "C_MIC_TYPE" else null
        mono("  ${time.format(Date(c.atMs))} m${c.module} ${name ?: c.code} ints=${c.ints} strs=${c.strings} → ${c.result}")
    }
}

/**
 * The microphone setting. Nothing changes without a confirmation dialog, and the
 * dialog says plainly that what the values select is still to be measured.
 */
@Composable
private fun MicTab(
    vehicleVm: VehicleViewModel,
    accent: Color,
    textColor: Color,
    subColor: Color,
    report: (SyuBridge.CmdOutcome) -> Unit
) {
    val main by vehicleVm.main.collectAsState()
    val bt by vehicleVm.bt.collectAsState()
    var pendingType by remember { mutableStateOf<Int?>(null) }
    var micVol by remember { mutableIntStateOf(bt.micLevel ?: 8) }
    var confirmVol by remember { mutableStateOf(false) }
    var confirmAutoAnswer by remember { mutableStateOf<Boolean?>(null) }

    Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("MICRO", color = subColor, fontSize = 13.sp, letterSpacing = 2.sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "Type de micro actuel (U_MIC_TYPE) : ${main.micType?.toString() ?: "pas de réponse"}",
            color = textColor, fontSize = 18.sp
        )
        Text(
            "Ce que chaque valeur sélectionne n'est écrit dans aucune source disponible : " +
                "notez la valeur actuelle avant de changer, et revenez-y si l'appel ne marche plus.",
            color = subColor, fontSize = 14.sp
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            (0..3).forEach { v ->
                val current = main.micType == v
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (current) accent.copy(alpha = 0.25f) else Color(0x22888888))
                        .clickable(enabled = !current) { pendingType = v }
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                ) {
                    Text("Valeur $v" + if (current) " (actuelle)" else "", color = if (current) accent else textColor, fontSize = 17.sp)
                }
            }
        }

        Spacer(Modifier.height(28.dp))
        Text("GAIN DU MICRO BLUETOOTH (C_MIC_VOL)", color = subColor, fontSize = 13.sp, letterSpacing = 2.sp)
        Text("Niveau remonté par le module (U_MIC_LEVEL) : ${bt.micLevel ?: "—"}", color = subColor, fontSize = 14.sp)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            OutlinedButton(onClick = { if (micVol > 0) micVol-- }) { Text("−", color = textColor, fontSize = 22.sp) }
            Text("$micVol", color = textColor, fontSize = 28.sp)
            OutlinedButton(onClick = { if (micVol < 31) micVol++ }) { Text("+", color = textColor, fontSize = 22.sp) }
            OutlinedButton(onClick = { confirmVol = true }) { Text("APPLIQUER", color = accent) }
        }

        Spacer(Modifier.height(28.dp))
        Text("DÉCROCHAGE AUTOMATIQUE (C_AUTOPICK)", color = subColor, fontSize = 13.sp, letterSpacing = 2.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf(false to "Non", true to "Oui").forEach { (on, label) ->
                val current = bt.autoAnswer == on
                OutlinedButton(onClick = { if (!current) confirmAutoAnswer = on }) {
                    Text(label + if (current) " ✓" else "", color = if (current) accent else textColor)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Text(
            "Micro d'origine de la voiture : il est branché sur le système audio d'origine, pas sur " +
                "l'autoradio. Ce réglage ne peut pas le sélectionner sans câblage — voir la note de la PR.",
            color = subColor, fontSize = 14.sp
        )
    }

    pendingType?.let { v ->
        ConfirmDialog(
            title = "Changer le type de micro ?",
            message = "Envoyer C_MIC_TYPE = $v à l'autoradio (valeur actuelle : ${main.micType ?: "inconnue"}). " +
                "Ce que fait chaque valeur n'est pas encore mesuré : faites un appel d'essai juste après, " +
                "et remettez ${main.micType ?: "l'ancienne valeur"} si l'interlocuteur ne vous entend plus.",
            confirmLabel = "Envoyer",
            onConfirm = { pendingType = null; report(vehicleVm.setMicType(v)) },
            onDismiss = { pendingType = null }
        )
    }
    if (confirmVol) {
        ConfirmDialog(
            title = "Régler le gain du micro ?",
            message = "Envoyer C_MIC_VOL = $micVol au module Bluetooth.",
            confirmLabel = "Envoyer",
            onConfirm = { confirmVol = false; report(vehicleVm.phone.setMicVolume(micVol)) },
            onDismiss = { confirmVol = false }
        )
    }
    confirmAutoAnswer?.let { on ->
        ConfirmDialog(
            title = if (on) "Décrocher automatiquement ?" else "Ne plus décrocher automatiquement ?",
            message = "Envoyer C_AUTOPICK = ${if (on) 1 else 0} au module Bluetooth.",
            confirmLabel = "Envoyer",
            onConfirm = { confirmAutoAnswer = null; report(vehicleVm.phone.setAutoAnswer(on)) },
            onDismiss = { confirmAutoAnswer = null }
        )
    }
}
