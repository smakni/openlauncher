package com.openlauncher.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.client.BtClient
import kotlinx.coroutines.delay

/**
 * The call, on top of everything the launcher shows.
 *
 * Appears while the head unit's Bluetooth reports a call (dialling, ringing,
 * talking) and goes away by itself when it ends. Every button is one command on
 * the BT module: answer (C_PICKUP), decline (C_REJECT_RING), hang up (C_HANG),
 * mute (C_BT_MIC_MUTE), call audio car/phone (C_HFP), keypad (C_KEY).
 *
 * Swallows every touch, so nothing underneath is pressed by accident while
 * reaching for a button.
 */
@Composable
fun CallOverlay(
    bt: BtClient.State,
    contacts: List<BtClient.Contact>,
    accent: Color,
    onAnswer: () -> Unit,
    onReject: () -> Unit,
    onHangUp: () -> Unit,
    onMute: (Boolean) -> Unit,
    onToggleAudio: () -> Unit,
    onKey: (Char) -> Unit
) {
    val number = bt.phoneNumber.orEmpty()
    val name = remember(number, contacts) { nameFor(number, contacts) }
    var showKeypad by remember { mutableStateOf(false) }
    var dtmf by remember { mutableStateOf("") }

    // Counted here: U_TALK_TIME is not confirmed on this unit, the clock is.
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(bt.phoneState) {
        seconds = 0
        if (bt.phoneState == FinalBt.PHONE_TALK) {
            while (true) { delay(1000); seconds++ }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xF2000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(520.dp)) {
                Text(
                    when (bt.phoneState) {
                        FinalBt.PHONE_RING -> "APPEL ENTRANT"
                        FinalBt.PHONE_DIAL -> "APPEL EN COURS…"
                        else -> "EN COMMUNICATION  " + formatDuration(seconds)
                    },
                    color = accent, fontSize = 16.sp, letterSpacing = 3.sp
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    name ?: number.ifEmpty { "Numéro masqué" },
                    color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Light
                )
                if (name != null) {
                    Text(number, color = Color(0xFFAAAAAA), fontSize = 22.sp)
                }
                bt.phoneName?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("via $it", color = Color(0xFF777777), fontSize = 16.sp)
                }
                if (dtmf.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(dtmf, color = Color.White, fontSize = 24.sp, letterSpacing = 4.sp)
                }
                Spacer(Modifier.height(36.dp))

                if (bt.ringing) {
                    Row(horizontalArrangement = Arrangement.spacedBy(72.dp)) {
                        RoundButton(Icons.Default.CallEnd, "Refuser", Color(0xFFD32F2F), onReject)
                        RoundButton(Icons.Default.Call, "Décrocher", Color(0xFF2E7D32), onAnswer)
                    }
                } else {
                    val muted = bt.micMuted == true
                    Row(horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                        RoundButton(
                            if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                            if (muted) "Micro coupé" else "Muet",
                            if (muted) accent else Color(0xFF333333)
                        ) { onMute(!muted) }
                        RoundButton(
                            if (bt.hfp == 0) Icons.Default.PhoneAndroid else Icons.Default.Speaker,
                            "Son : voiture / tél.",
                            Color(0xFF333333),
                            onToggleAudio
                        )
                        RoundButton(Icons.Default.Dialpad, "Clavier", if (showKeypad) accent else Color(0xFF333333)) {
                            showKeypad = !showKeypad
                        }
                        RoundButton(Icons.Default.CallEnd, "Raccrocher", Color(0xFFD32F2F), onHangUp)
                    }
                }
            }
            if (showKeypad && !bt.ringing) {
                Spacer(Modifier.width(48.dp))
                Keypad(accent = accent, keySize = 72) { c ->
                    dtmf += c
                    onKey(c)
                }
            }
        }
    }
}

@Composable
internal fun RoundButton(icon: ImageVector, label: String, color: Color, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .clip(CircleShape)
                .background(color)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = Color(0xFFBBBBBB), fontSize = 14.sp)
    }
}

/** 0–9, * and #, in the usual phone layout. */
@Composable
internal fun Keypad(accent: Color, keySize: Int, onKey: (Char) -> Unit) {
    val rows = listOf("123", "456", "789", "*0#")
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(keySize.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF222222))
                            .clickable { onKey(c) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(c.toString(), color = Color.White, fontSize = (keySize / 2.6).sp)
                    }
                }
            }
        }
    }
}

internal fun formatDuration(totalSeconds: Int): String =
    "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)

/** The contact whose number ends like [number] (national and international forms both match). */
internal fun nameFor(number: String, contacts: List<BtClient.Contact>): String? {
    val digits = number.filter { it.isDigit() }
    if (digits.length < 6) return null
    val tail = digits.takeLast(9)
    return contacts.firstOrNull { c -> c.number.filter { it.isDigit() }.endsWith(tail) }?.name
}
