package com.openlauncher.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the launcher shows instead of the call overlay while CarPlay / Android
 * Auto is running: one small bar, nothing pressed for the user, nothing sent.
 * "Afficher" opens the full overlay for this call, in case the detection is
 * wrong (the projection signals are still to be confirmed on the car).
 */
@Composable
fun ProjectionCallBar(
    accent: Color,
    onOpenProjection: (() -> Unit)?,
    onShowControls: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(8.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xE0202020))
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Text("Appel en cours dans CarPlay / Android Auto", color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.width(12.dp))
        if (onOpenProjection != null) {
            TextButton(onClick = onOpenProjection) { Text("OUVRIR", color = accent) }
        }
        TextButton(onClick = onShowControls) { Text("AFFICHER ICI", color = Color(0xFFAAAAAA)) }
    }
}
