package com.openlauncher.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openlauncher.app.R
import com.openlauncher.app.data.AppSettings
import com.openlauncher.app.data.UnitSystem
import com.openlauncher.app.model.VehicleState
import com.openlauncher.app.ui.theme.EvoqueColors
import com.openlauncher.app.ui.theme.IBMPlexMono
import com.openlauncher.app.ui.theme.JostVariable
import com.openlauncher.app.ui.theme.animatedBearing
import com.openlauncher.app.ui.theme.animatedFix
import com.openlauncher.app.ui.widget.MapWidget
import com.openlauncher.app.util.DownloadState
import com.openlauncher.app.util.LocationData
import com.openlauncher.app.util.OfflineRouter
import com.openlauncher.app.util.RouteManeuver
import com.openlauncher.app.util.RouteProgress
import com.openlauncher.app.util.RouteResult
import kotlinx.coroutines.delay
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The Evoque redesign's home screen: a full-bleed tilted map with clock,
 * weather/heading/position, speed/gear and a nav-summary card overlaid —
 * the sole Home content now (the old modular widget grid was retired
 * outright, not just hidden — see `MainActivity`'s `NavDestination.HOME`
 * branch for what that leaves running in the background unsurfaced).
 *
 * States covered: map with a fix (4a/5a — the "next step" card only ever
 * shows the idle "search" prompt for now, since routing doesn't exist yet —
 * see the plan's Phase 4/5), no map archive for this area (4b), and a
 * region download in progress (4c). The tilted 3D look is the real map
 * (MapLibre pitch + building extrusion + the bronze "Evoque" style variant
 * in `OfflineMapStore.recolourForEvoque`), not a decorative illustration.
 */
private const val EVOQUE_PITCH = 58.0

@Composable
fun EvoqueHomeDashboard(
    settings: AppSettings,
    location: LocationData?,
    bearing: Float,
    vehicle: VehicleState,
    mapStyleUri: String,
    hasMapData: Boolean,
    mapDownloadState: DownloadState,
    accent: Color,
    onDownloadArea: () -> Unit,
    onCancelDownload: () -> Unit,
    onOpenSearch: () -> Unit = {},
    /** Null while no destination is set — shows the search button instead of guidance. */
    activeRoute: RouteResult? = null,
    routeProgress: RouteProgress? = null,
    onCancelRoute: () -> Unit = {},
    // Extra bottom clearance for a dock floating over this screen (see
    // MainActivity's isBottomBar branch) — 0 when the dock sits in its own
    // row instead, or off the bottom edge entirely.
    dockInset: androidx.compose.ui.unit.Dp = 0.dp,
    // OfflineRouter/OfflineGeocoder need a live MapLibreMap to query
    // rendered features from — this is how it's handed up to whoever owns
    // search/routing state (the view model), since nothing in this
    // composable tree needs to route or search on its own.
    onMapReady: (map: MapLibreMap, widthPx: Int, heightPx: Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    // One hybrid look, used at all hours rather than swapping between a dark
    // night palette and a pale day one. Most factory dash clusters do the
    // same — a single dark, matte-finished theme relies on the screen's own
    // brightness and anti-glare coating for daylight legibility rather than
    // on a lighter palette, which is what let the bronze/graphite theme keep
    // the contrast work already done for the map (see
    // OfflineMapStore.recolourForEvoque) instead of needing a second,
    // separately-tuned light variant of the same fixes.
    val bg    = EvoqueColors.Graphite
    val ink   = EvoqueColors.Ivory
    val inkMuted = EvoqueColors.IvoryMuted

    // The kill switch (Settings › Maps › Search & Routing): off hides the
    // search button and treats any route as if none were active, rather
    // than just hiding the button and leaving a route silently still
    // tracked underneath — a route started before the toggle was flipped
    // off shouldn't keep drawing its line/cards once search/routing is
    // supposed to be off.
    val routingEnabled = settings.searchRoutingEnabled
    val effectiveRoute = if (routingEnabled) activeRoute else null

    val lastKnown = if (settings.lastLatitude != 0.0 || settings.lastLongitude != 0.0)
        LatLng(settings.lastLatitude, settings.lastLongitude) else null

    Box(modifier = modifier.fillMaxSize().background(bg)) {

        if (hasMapData) {
            MapWidget(
                location       = location,
                bearing        = bearing,
                styleUri       = mapStyleUri,
                hasMapData     = true,
                roadSnapMetres = settings.roadSnapMetres,
                defaultZoom    = settings.mapDefaultZoom.toDouble(),
                lastKnown      = lastKnown,
                accent         = accent,
                isDayMode      = false,
                pitch          = EVOQUE_PITCH,
                // Clears the search button's own bottom offset (24dp) and
                // height (56dp) so the recentre button stacks above it
                // instead of landing on top of it — MapWidget adds the gap
                // between the two on top of this.
                bottomInset    = 24.dp + 56.dp + dockInset,
                route          = effectiveRoute?.points,
                onMapReady     = onMapReady,
                modifier       = Modifier.fillMaxSize()
            )
        } else {
            OfflineAreaPanel(
                state       = mapDownloadState,
                location    = location ?: lastKnown?.let { LocationData(it.latitude, it.longitude, 0.0, 0f) },
                ink         = ink,
                inkMuted    = inkMuted,
                accent      = accent,
                onDownload  = onDownloadArea,
                onCancel    = onCancelDownload,
                modifier    = Modifier.fillMaxSize()
            )
        }

        // Legibility gradients — chrome sits above the map/placeholder either way.
        Box(
            Modifier.fillMaxWidth().height(190.dp).align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(EvoqueColors.Ink.copy(alpha = 0.9f), Color.Transparent)))
        )
        Box(
            Modifier.fillMaxWidth().height(180.dp).align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, EvoqueColors.Ink.copy(alpha = 0.85f))))
        )

        // The clock gives way to the next maneuver while guiding — the turn
        // coming up is worth more than the time at a glance, the same
        // trade every turn-by-turn app makes in this corner of the screen.
        if (effectiveRoute != null) {
            ManeuverCard(
                maneuver = routeProgress?.nextManeuver,
                distanceToManeuverMetres = routeProgress?.distanceToNextManeuverMetres ?: 0.0,
                ink = ink, inkMuted = inkMuted, accent = accent,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 22.dp)
            )
        } else {
            ClockDatePanel(
                ink = ink, inkMuted = inkMuted,
                modifier = Modifier.align(Alignment.TopStart).padding(start = 28.dp, top = 22.dp)
            )
        }

        AmbientHeadingPositionPanel(
            vehicle = vehicle, bearing = bearing, location = location, isMetric = settings.unitSystem == UnitSystem.METRIC,
            ink = ink, inkMuted = inkMuted,
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 28.dp, top = 22.dp)
        )

        SpeedGearPanel(
            vehicle = vehicle, location = location, isMetric = settings.unitSystem == UnitSystem.METRIC, accent = accent,
            ink = ink, inkMuted = inkMuted,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 24.dp + dockInset)
        )

        if (hasMapData && routingEnabled) {
            if (effectiveRoute != null) {
                TripCard(
                    route = effectiveRoute, progress = routeProgress,
                    ink = ink, inkMuted = inkMuted, accent = accent,
                    onCancel = onCancelRoute,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 24.dp + dockInset)
                )
            } else {
                SearchButton(
                    accent = accent,
                    onClick = onOpenSearch,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 24.dp + dockInset)
                )
            }
        }
    }
}

@Composable
private fun ManeuverCard(
    maneuver: RouteManeuver?,
    distanceToManeuverMetres: Double,
    ink: Color,
    inkMuted: Color,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.guidance_next_turn_label), color = inkMuted,
            fontFamily = IBMPlexMono, fontWeight = FontWeight.Medium, fontSize = 13.sp, letterSpacing = 3.sp
        )
        Text(
            text = formatGuidanceDistance(distanceToManeuverMetres),
            color = accent, fontFamily = JostVariable, fontWeight = FontWeight.Light, fontSize = 40.sp, lineHeight = 40.sp
        )
        Text(
            text = maneuver?.instruction ?: stringResource(R.string.guidance_arriving),
            color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Normal, fontSize = 18.sp
        )
    }
}

@Composable
private fun TripCard(
    route: RouteResult,
    progress: RouteProgress?,
    ink: Color,
    inkMuted: Color,
    accent: Color,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val remainingMetres = progress?.distanceRemainingMetres ?: route.distanceMetres
    val remainingSeconds = remainingMetres / (OfflineRouter.AVERAGE_SPEED_KPH * 1000.0 / 3600.0)
    val eta = remember(remainingSeconds) {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.SECOND, remainingSeconds.roundToInt())
        "%02d:%02d".format(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE))
    }
    val fractionDone = (1.0 - remainingMetres / route.distanceMetres).coerceIn(0.0, 1.0).toFloat()

    Column(
        modifier = modifier.width(240.dp),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(eta, color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Light, fontSize = 28.sp)
            Text(
                "${formatGuidanceDuration(remainingSeconds)} · ${formatGuidanceDistance(remainingMetres)}",
                color = inkMuted, fontFamily = IBMPlexMono, fontSize = 12.sp, letterSpacing = 1.sp,
                modifier = Modifier.padding(bottom = 5.dp)
            )
        }
        Box(
            Modifier.width(200.dp).height(4.dp).clip(RoundedCornerShape(2.dp))
                .background(inkMuted.copy(alpha = 0.35f))
        ) {
            Box(
                Modifier.fillMaxWidth(fractionDone).height(4.dp)
                    .clip(RoundedCornerShape(2.dp)).background(accent)
            )
        }
        Text(
            stringResource(R.string.guidance_end_route), color = inkMuted,
            fontFamily = IBMPlexMono, fontSize = 11.sp, letterSpacing = 2.sp,
            modifier = Modifier.clickable(onClick = onCancel)
        )
    }
}

private fun formatGuidanceDistance(metres: Double): String =
    if (metres < 1000) "${metres.roundToInt()} m" else "%.1f km".format(metres / 1000)

private fun formatGuidanceDuration(seconds: Double): String {
    val minutes = (seconds / 60).roundToInt()
    return if (minutes < 60) "$minutes MIN" else "${minutes / 60}H${(minutes % 60).toString().padStart(2, '0')}"
}

@Composable
private fun ClockDatePanel(ink: Color, inkMuted: Color, modifier: Modifier = Modifier) {
    var calendar by remember { mutableStateOf(Calendar.getInstance()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) { delay(1_000); calendar = Calendar.getInstance() }
    }
    val dateLabel = remember(calendar.timeInMillis / 60_000) {
        SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(calendar.time).uppercase(Locale.getDefault())
    }
    val periodRes = when (calendar.get(Calendar.HOUR_OF_DAY)) {
        in 5..11  -> R.string.time_period_morning
        in 12..16 -> R.string.time_period_afternoon
        in 17..20 -> R.string.time_period_evening
        else      -> R.string.time_period_night
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "$dateLabel · ${stringResource(periodRes)}",
            color = inkMuted, fontFamily = IBMPlexMono, fontWeight = FontWeight.Medium,
            fontSize = 13.sp, letterSpacing = 3.sp
        )
        Text(
            text = "%02d:%02d".format(calendar.get(Calendar.HOUR_OF_DAY), calendar.get(Calendar.MINUTE)),
            color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Light,
            fontSize = 56.sp, lineHeight = 56.sp
        )
    }
}

@Composable
private fun AmbientHeadingPositionPanel(
    vehicle: VehicleState,
    bearing: Float,
    location: LocationData?,
    isMetric: Boolean,
    ink: Color,
    inkMuted: Color,
    modifier: Modifier = Modifier
) {
    val smoothBearing by animatedBearing(bearing)
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        LabelledStat(stringResource(R.string.dashboard_outside), inkMuted) {
            val ambient = vehicle.ambientTempC
            if (ambient == null) {
                // Distinguished from a reading of zero — a plausible
                // winter temperature — same reasoning as TemperatureWidget.
                Text(
                    text = "—", color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Light, fontSize = 18.sp
                )
                Text(
                    text = stringResource(
                        when {
                            vehicle.tempSensorPresent == false -> R.string.dashboard_temp_no_sensor
                            vehicle.canConnected -> R.string.dashboard_temp_can_silent
                            else -> R.string.dashboard_temp_can_disconnected
                        }
                    ),
                    color = inkMuted, fontFamily = IBMPlexMono, fontSize = 9.sp, letterSpacing = 1.sp
                )
            } else {
                val shown = if (isMetric) "%.0f°C".format(ambient) else "%.0f°F".format(ambient * 9 / 5 + 32)
                Text(
                    text = shown, color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Light, fontSize = 18.sp
                )
                // Below freezing is the one thing this reading exists to
                // catch, so it says so rather than leaving a small negative
                // sign to carry it.
                if (ambient <= 3.0) {
                    Text(
                        text = stringResource(if (ambient <= 0.0) R.string.dashboard_temp_ice else R.string.dashboard_temp_near_freezing),
                        color = EvoqueColors.Bronze, fontFamily = IBMPlexMono, fontSize = 9.sp, letterSpacing = 1.sp
                    )
                }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            LabelledStat(stringResource(R.string.dashboard_position), inkMuted, alignEnd = true) {
                Text(
                    text = if (location != null) "${formatCoord(location.latitude, "N", "S")}\n${formatCoord(location.longitude, "E", "W")}" else "—",
                    color = ink.copy(alpha = 0.85f), fontFamily = IBMPlexMono, fontSize = 12.sp, lineHeight = 17.sp,
                    textAlign = TextAlign.End
                )
            }
            LabelledStat(stringResource(R.string.dashboard_heading), inkMuted, alignEnd = true) {
                Text(
                    text = "${cardinalFor(smoothBearing)} ${(((smoothBearing % 360f) + 360f) % 360f).roundToInt()}°",
                    color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Light, fontSize = 18.sp,
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
private fun LabelledStat(label: String, labelColor: Color, alignEnd: Boolean = false, content: @Composable () -> Unit) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(label, color = labelColor, fontFamily = IBMPlexMono, fontWeight = FontWeight.Medium, fontSize = 11.sp, letterSpacing = 3.sp)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun SpeedGearPanel(
    vehicle: VehicleState,
    location: LocationData?,
    isMetric: Boolean,
    accent: Color,
    ink: Color,
    inkMuted: Color,
    modifier: Modifier = Modifier
) {
    // Same fallback order as SpeedometerWidget: the CAN decoder's wheel speed
    // wins where present (answers in a tunnel, and with no GPS lag), GPS
    // speed otherwise.
    val speedTarget = vehicle.speedKph?.let { kph -> if (isMetric) kph.toFloat() else kph * 0.621371f }
        ?: ((location?.speedMps ?: 0f) * if (isMetric) 3.6f else 2.237f)
    val speedDisplay by animatedFix(speedTarget.coerceAtLeast(0f))
    val unitLabel = if (isMetric) stringResource(R.string.dashboard_unit_kmh) else stringResource(R.string.dashboard_unit_mph)

    Column(modifier = modifier, horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = speedDisplay.roundToInt().toString(),
                color = ink, fontFamily = JostVariable, fontWeight = FontWeight.Light, fontSize = 64.sp, lineHeight = 58.sp
            )
            Text(
                unitLabel, color = inkMuted, fontFamily = IBMPlexMono, fontWeight = FontWeight.Medium, fontSize = 13.sp,
                letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("P", "R", "N", "D").forEach { letter ->
                val active = vehicle.gear == letter
                Text(
                    text = letter,
                    color = if (active) EvoqueColors.Graphite else inkMuted.copy(alpha = 0.5f),
                    fontFamily = JostVariable, fontWeight = FontWeight.Medium, fontSize = 12.sp,
                    modifier = if (active)
                        Modifier.clip(RoundedCornerShape(4.dp)).background(accent).padding(horizontal = 10.dp, vertical = 4.dp)
                    else Modifier.padding(horizontal = 2.dp)
                )
            }
        }
    }
}

/**
 * Replaces the old destination card — a 400dp-wide glass rectangle with a
 * label and a "search" prompt — with a single icon button. The card mostly
 * said "search", in more words than the action needed, and it ate a
 * sizeable chunk of map on a screen where the map is the point.
 *
 * No background at all now, same as the dock's nav/shortcut icons — just a
 * bright, near-opaque glyph, which reads on its own over the map without a
 * disc or glass panel behind it.
 */
@Composable
private fun SearchButton(
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector        = Icons.Default.Search,
            contentDescription = stringResource(R.string.dashboard_destination_label),
            tint               = accent,
            modifier           = Modifier.size(26.dp)
        )
    }
}

@Composable
private fun OfflineAreaPanel(
    state: DownloadState,
    location: LocationData?,
    ink: Color,
    inkMuted: Color,
    accent: Color,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.widthIn(max = 560.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier.size(64.dp).border(2.dp, inkMuted, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(inkMuted))
            }
            Text(
                stringResource(R.string.offline_map_eyebrow), color = inkMuted,
                fontFamily = IBMPlexMono, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 4.sp,
                textAlign = TextAlign.Center
            )
            Text(
                stringResource(R.string.offline_map_heading), color = ink,
                fontFamily = JostVariable, fontWeight = FontWeight.SemiBold, fontSize = 30.sp,
                textAlign = TextAlign.Center
            )
            if (location != null) {
                Text(
                    "${stringResource(R.string.offline_map_last_known)} · ${formatCoord(location.latitude, "N", "S")} / ${formatCoord(location.longitude, "E", "W")}",
                    color = inkMuted, fontFamily = IBMPlexMono, fontSize = 14.sp, textAlign = TextAlign.Center
                )
            }

            when (state) {
                is DownloadState.Running -> Column(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                            .background(inkMuted.copy(alpha = 0.25f))
                    ) {
                        Box(
                            Modifier.fillMaxWidth(state.percent / 100f).height(6.dp)
                                .clip(RoundedCornerShape(3.dp)).background(accent)
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            stringResource(R.string.downloading_progress, state.percent, state.megabytes),
                            color = inkMuted, fontFamily = IBMPlexMono, fontSize = 11.sp, letterSpacing = 2.sp
                        )
                        Text(
                            stringResource(R.string.action_cancel), color = accent,
                            fontFamily = IBMPlexMono, fontSize = 11.sp, letterSpacing = 2.sp,
                            modifier = Modifier.clickable(onClick = onCancel)
                        )
                    }
                }
                is DownloadState.Failed -> Text(
                    state.reason, color = inkMuted, fontFamily = IBMPlexMono, fontSize = 12.sp, textAlign = TextAlign.Center
                )
                else -> DownloadButton(accent = accent, onClick = onDownload)
            }
        }
    }
}

@Composable
private fun DownloadButton(accent: Color, onClick: () -> Unit) {
    Text(
        text = stringResource(R.string.offline_map_download_action),
        color = EvoqueColors.Graphite,
        fontFamily = JostVariable, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(accent)
            .clickable(onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 16.dp)
    )
}

private fun cardinalFor(bearing: Float): String {
    val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    val normalized = ((bearing % 360f) + 360f) % 360f
    return dirs[(normalized / 45f).roundToInt() % 8]
}

private fun formatCoord(value: Double, positive: String, negative: String): String =
    "%.4f° %s".format(kotlin.math.abs(value), if (value >= 0) positive else negative)
