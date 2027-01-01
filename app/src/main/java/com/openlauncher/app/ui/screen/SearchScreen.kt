package com.openlauncher.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.ui.theme.LocalDayMode
import com.openlauncher.app.util.SavedPlace
import com.openlauncher.app.util.SearchResult
import com.openlauncher.app.util.SearchResultKind
import kotlin.math.roundToInt

/**
 * Mock 5b from the design handoff: a text field, a results list, and a
 * "recent" panel of saved destinations when the field is empty.
 *
 * Results come from [com.openlauncher.app.util.OfflineGeocoder], which only
 * knows about features the map has already rendered — see that class's doc
 * for why a query can come back empty even for a real address. The "no
 * results" message below says so rather than implying nothing exists.
 *
 * The dictate icon from the mock is drawn but not wired to anything: voice
 * input is explicitly out of scope for this first version (see
 * docs/search-and-routing-plan.md §1).
 */
@Composable
fun SearchScreen(
    query: String,
    results: List<SearchResult>,
    recents: List<SavedPlace>,
    accent: Color,
    onQueryChange: (String) -> Unit,
    onResultClick: (SearchResult) -> Unit,
    onRecentClick: (SavedPlace) -> Unit,
    onRecentRemove: (SavedPlace) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDayMode    = LocalDayMode.current
    val screenBg     = MaterialTheme.colorScheme.background
    val ink          = MaterialTheme.colorScheme.onBackground
    val inkMuted     = if (isDayMode) Color(0xFF888888) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f)
    val fieldBorder  = if (isDayMode) Color(0xFFCCCCCC) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.2f)
    val dividerColor = if (isDayMode) Color(0xFFCCCCCC) else MaterialTheme.colorScheme.onBackground.copy(alpha = 0.1f)

    Column(modifier = modifier.fillMaxSize().background(screenBg)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                Icons.Default.Close, contentDescription = "Close", tint = inkMuted,
                modifier = Modifier.size(22.dp).clickable(onClick = onClose)
            )

            var focused by remember { mutableStateOf(false) }
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .border(1.dp, if (focused) accent else fieldBorder, RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Search, null, tint = inkMuted, modifier = Modifier.size(16.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = TextStyle(color = ink, fontSize = 15.sp),
                        cursorBrush = SolidColor(accent),
                        modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                        decorationBox = { inner ->
                            Box {
                                if (query.isEmpty()) Text("Search an address or place", color = inkMuted, fontSize = 15.sp)
                                inner()
                            }
                        }
                    )
                }
            }

            Icon(
                Icons.Default.Mic, contentDescription = "Dictate (not yet available)",
                tint = inkMuted.copy(alpha = 0.4f), modifier = Modifier.size(22.dp)
            )
        }

        HorizontalDivider(color = dividerColor)

        when {
            query.isBlank() && recents.isEmpty() -> EmptyState("Search for an address or place", inkMuted)
            query.isBlank() -> {
                Text(
                    "RECENT", color = inkMuted, fontSize = 11.sp, letterSpacing = 3.sp,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp)
                )
                LazyColumn(Modifier.fillMaxSize()) {
                    items(recents) { place ->
                        RecentRow(place, ink, inkMuted, dividerColor, onClick = { onRecentClick(place) }, onRemove = { onRecentRemove(place) })
                    }
                }
            }
            results.isEmpty() -> EmptyState("No results in the loaded map area — try zooming out first", inkMuted)
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(results) { result ->
                    ResultRow(result, ink, inkMuted, dividerColor, onClick = { onResultClick(result) })
                }
            }
        }
    }
}

@Composable
private fun EmptyState(message: String, color: Color) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(message, color = color, fontSize = 13.sp, letterSpacing = 0.5.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(32.dp))
    }
}

@Composable
private fun ResultRow(result: SearchResult, ink: Color, inkMuted: Color, dividerColor: Color, onClick: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp)) {
        Text(result.name, color = ink, fontSize = 16.sp)
        Spacer(Modifier.height(4.dp))
        Text(
            "${kindLabel(result.kind)} · ${formatDistance(result.distanceMetres)}",
            color = inkMuted, fontSize = 12.sp, letterSpacing = 0.5.sp
        )
    }
    HorizontalDivider(color = dividerColor)
}

@Composable
private fun RecentRow(
    place: SavedPlace,
    ink: Color,
    inkMuted: Color,
    dividerColor: Color,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.History, contentDescription = null, tint = inkMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(14.dp))
        Text(place.label, color = ink, fontSize = 15.sp, modifier = Modifier.weight(1f))
        Icon(
            Icons.Default.Close, contentDescription = "Remove", tint = inkMuted,
            modifier = Modifier.size(16.dp).clickable(onClick = onRemove)
        )
    }
    HorizontalDivider(color = dividerColor)
}

private fun kindLabel(kind: SearchResultKind): String = when (kind) {
    SearchResultKind.ROAD -> "Road"
    SearchResultKind.PLACE -> "Place"
    SearchResultKind.POI -> "Point of interest"
}

private fun formatDistance(metres: Double): String =
    if (metres < 1000) "${metres.roundToInt()} m" else "%.1f km".format(metres / 1000)
