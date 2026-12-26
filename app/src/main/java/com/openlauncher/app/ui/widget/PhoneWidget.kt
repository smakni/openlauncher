package com.openlauncher.app.ui.widget

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.syu.FinalBt
import com.openlauncher.app.syu.client.BtClient

/**
 * Home-screen phone tile: which phone is connected to the head unit's Bluetooth,
 * the call in progress, and a way into the Phone screen. Tapping anywhere opens it.
 */
@Composable
fun PhoneWidget(
    bt: BtClient.State,
    accent: Color,
    isDayMode: Boolean,
    onOpen: () -> Unit,
    onRedial: () -> Unit,
    modifier: Modifier = Modifier
) {
    val textColor = if (isDayMode) Color(0xFF111111) else Color.White
    val subColor = if (isDayMode) Color(0xFF666666) else Color(0xFF8A8A8A)
    val connected = bt.phoneConnected == true
    Column(
        modifier = modifier.clickable(onClick = onOpen).padding(14.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bluetooth, null, tint = if (connected) accent else subColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(
                when {
                    bt.inCall -> when (bt.phoneState) {
                        FinalBt.PHONE_RING -> "APPEL ENTRANT"
                        FinalBt.PHONE_DIAL -> "APPEL…"
                        else -> "EN COMMUNICATION"
                    }
                    connected -> "CONNECTÉ"
                    bt.phoneState == null -> "BLUETOOTH ?"
                    else -> "AUCUN TÉLÉPHONE"
                },
                color = if (connected) accent else subColor, fontSize = 11.sp, letterSpacing = 2.sp
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (bt.inCall) bt.phoneNumber.orEmpty().ifEmpty { "—" } else bt.phoneName?.takeIf { it.isNotBlank() } ?: "Téléphone",
            color = textColor, fontSize = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        if (bt.a2dpConnected && !bt.id3Title.isNullOrBlank()) {
            Text("♪ ${bt.id3Title}", color = subColor, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Icon(Icons.Default.Dialpad, "Clavier", tint = subColor, modifier = Modifier.size(28.dp).clickable(onClick = onOpen))
            Icon(Icons.Default.Contacts, "Contacts", tint = subColor, modifier = Modifier.size(28.dp).clickable(onClick = onOpen))
            if (connected) {
                Icon(Icons.Default.Call, "Rappeler le dernier", tint = accent, modifier = Modifier.size(28.dp).clickable(onClick = onRedial))
            }
        }
    }
}
