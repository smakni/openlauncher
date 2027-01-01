package com.openlauncher.app.ui.widget

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.openlauncher.app.util.LocationData
import com.openlauncher.app.util.RoadSnapper
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Where the camera sits before anything has said otherwise.
 *
 * Only a fallback now: the level in use comes from settings. Kept because the
 * map has to open somewhere on the very first run, and because the holder's
 * remembered zoom needs a value before a composition has supplied one.
 *
 * The tiles stop at zoom 15, so everything past it is overzoom — the same
 * geometry drawn larger. Vector data survives that where a raster tile would
 * blur, since the shapes are rendered rather than magnified, but no new detail
 * appears above 15 and labels thin out as they are spaced for a smaller scale.
 */
private const val DEFAULT_ZOOM = 18.0

// The marker grows with the scale, between these bounds. Sized for a
// full-bleed dashboard now rather than a small grid-tile map widget — the
// original 12–26dp range was tuned for a tile a few hundred dp on a side,
// and read as barely-there once the map became the whole screen.
private val MARKER_MIN_DP = 22.dp
private val MARKER_MAX_DP = 52.dp
private const val MARKER_MIN_ZOOM = 11.0
private const val MARKER_MAX_ZOOM = 19.0

/** Long enough for a re-attached GL surface to be live before it is queried. */
private const val SURFACE_SETTLE_MS = 700L

/**
 * Bounds on the ease, which otherwise follows the measured gap between fixes.
 *
 * The floor stops a burst of fixes becoming a flicker of overlapping eases; the
 * ceiling stops a long gap — a tunnel, a cold start — committing the camera to a
 * slow crawl across the distance it covered while blind.
 */
private const val MIN_EASE_MS = 400
private const val MAX_EASE_MS = 2000

/**
 * The box searched for roads, as offsets from the marker in pixels.
 *
 * It barely rises above the vehicle and reaches well below it. Symmetry was the
 * bug: with the camera pitched, the upper edge of a centred box can fall beyond
 * the horizon, where a screen point has no ground position at all. MapLibre
 * unprojects it to an infinite longitude and the render thread dies —
 * "longitude must not be infinite", which is exactly what the crash log says.
 *
 * Nothing is lost by the asymmetry. Snapping places the marker on the road it is
 * standing on, not on one ahead, so the road above it was never the question.
 */
private const val SNAP_LEFT_PX = 110f
private const val SNAP_ABOVE_PX = 20f
private const val SNAP_BELOW_PX = 150f

/** The vehicle marker's native source/layer/image ids, within this style. */
private const val VEHICLE_SOURCE_ID = "vehicle-position"
private const val VEHICLE_LAYER_ID = "vehicle-marker"
private const val VEHICLE_ICON_ID = "vehicle-marker-icon"

/** The active-route line's native source/layer ids, within this style. */
private const val ROUTE_SOURCE_ID = "active-route"
private const val ROUTE_LAYER_ID = "active-route-line"

/** A source needs a feature from the moment it's added; the first real fix replaces this. */
private const val EMPTY_POINT_GEOJSON = """{"type":"Feature","geometry":{"type":"Point","coordinates":[0,0]}}"""
private const val EMPTY_LINE_GEOJSON = """{"type":"Feature","geometry":{"type":"LineString","coordinates":[]}}"""

private fun pointGeoJson(lat: Double, lon: Double): String =
    """{"type":"Feature","geometry":{"type":"Point","coordinates":[$lon,$lat]}}"""

/** Null/empty clears the line (no active route); OfflineRouter never emits a one-point route. */
private fun routeGeoJson(points: List<LatLng>?): String {
    if (points == null || points.size < 2) return EMPTY_LINE_GEOJSON
    val coords = points.joinToString(",") { "[${it.longitude},${it.latitude}]" }
    return """{"type":"Feature","geometry":{"type":"LineString","coordinates":[$coords]}}"""
}


/**
 * Keeps the map alive between visits to the home screen.
 *
 * MapView is expensive to build and has to reload its style and tiles from
 * scratch each time, so tying its lifetime to the composition meant a visible
 * rebuild on every return from another screen. One instance is enough: the grid
 * allows a single map widget.
 *
 * Built against the application context rather than the activity, so holding it
 * past the activity cannot leak one.
 */
private object MapViewHolder {
    private var instance: MapView? = null

    /** The style currently applied, so a changed one is noticed. */
    var appliedStyle: String? = null

    /**
     * Whether the camera follows the vehicle, and the zoom it is at.
     *
     * Both live here rather than in the composition. The gesture listener can
     * only be registered once for the life of the map, so it captured the state
     * of whatever composition happened to be first — and every return from
     * another screen built a new one. Panning then switched off a state nothing
     * was reading while the live one stayed true, and the map recentred itself
     * out from under the finger.
     */
    val following = mutableStateOf(true)

    /**
     * Where the camera is heading, written once a fix and read every frame.
     *
     * Held here for the same reason as the rest: the follow loop outlives any
     * one composition, and a target owned by a composition that has been
     * replaced is a target nothing updates.
     */
    val targetLat = androidx.compose.runtime.mutableDoubleStateOf(0.0)
    val targetLon = androidx.compose.runtime.mutableDoubleStateOf(0.0)
    val targetBearing = androidx.compose.runtime.mutableFloatStateOf(0f)
    val targetZoom = androidx.compose.runtime.mutableDoubleStateOf(DEFAULT_ZOOM)
    val hasTarget = mutableStateOf(false)

    /**
     * Where the native marker is currently drawn — not Compose state,
     * because nothing in Compose needs to read it; it exists purely so each
     * new ease has somewhere to animate the marker *from*.
     *
     * Setting the marker's source straight to each new fix used to look
     * jerky rather than smooth. The camera eases toward a fix over up to a
     * couple of seconds, linearly; the marker's GeoJSON source has no
     * animation of its own, so it used to jump straight to the new fix the
     * instant it arrived and then sit still while the camera caught up
     * underneath it — a snap, then a held pause, once a second. Interpolating
     * this alongside the camera (same target, same duration, driven by the
     * same per-frame loop — see the ease effect) keeps the two moving
     * together instead.
     */
    var markerLat = Double.NaN
    var markerLon = Double.NaN

    /** When the last fix was applied, to size the next ease against it. */
    var lastFixAtMs = android.os.SystemClock.elapsedRealtime()

    fun obtain(context: android.content.Context): MapView {
        MapLibre.getInstance(context.applicationContext)
        return instance ?: MapView(context.applicationContext).also {
            it.onCreate(null)
            instance = it
        }
    }
}

/**
 * Position on a vector map rendered by MapLibre from a PMTiles archive.
 *
 * PMTiles holds a whole region in one file and MapLibre reads it in place,
 * either from storage or from a remote copy by HTTP range request — so an area
 * is available with no connection, which a tile cache can never do since it only
 * ever holds roads already driven. The vector form is also what makes the sizes
 * workable: a region runs to tens of megabytes against tens of gigabytes of
 * equivalent raster tiles.
 *
 * With no archive installed there is nothing to draw, so the widget says so
 * rather than showing an empty grey square.
 */
@Composable
fun MapWidget(
    location: LocationData?,
    bearing: Float,
    styleUri: String,
    hasMapData: Boolean,
    roadSnapMetres: Int = 0,
    /** The level the camera follows at, from settings. */
    defaultZoom: Double = DEFAULT_ZOOM,
    lastKnown: LatLng? = null,
    accent: Color,
    isDayMode: Boolean = false,
    isEditing: Boolean = false,
    /**
     * Camera tilt in degrees, 0 = straight down. Left at MapLibre's own
     * default pitch ceiling (60°) rather than raised further: RoadSnapper's
     * feature query already assumes a pitched camera can put the top of its
     * search box beyond the horizon (see its SNAP_ABOVE_PX/SNAP_BELOW_PX
     * asymmetry) and a longitude out there is what kills the render thread —
     * that margin only holds within the pitch range the library itself caps
     * gestures to.
     */
    pitch: Double = 0.0,
    /**
     * Extra bottom clearance for the recentre button, so it floats above a
     * dock pinned to the bottom edge instead of sitting underneath it — see
     * the `dockInset` passed down from `EvoqueHomeDashboard`.
     */
    bottomInset: androidx.compose.ui.unit.Dp = 0.dp,
    /** The route line to draw, or null while no route is active (search/routing feature). */
    route: List<LatLng>? = null,
    /**
     * Hands the live map (and its current pixel size) up to the caller once
     * it's ready. OfflineRouter/OfflineGeocoder both need a live
     * MapLibreMap to query rendered features from, and they live outside
     * this composable (in the view model) — this is how they get one,
     * since nothing inside MapWidget itself needs to route or search.
     */
    onMapReady: (map: MapLibreMap, widthPx: Int, heightPx: Int) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (!hasMapData) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "NO MAP ARCHIVE\nSettings › Maintenance › Offline Map Archive",
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                fontSize = 10.sp,
                lineHeight = 14.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(12.dp)
            )
        }
        return
    }

    // A stand-in while the grid is being rearranged. MapView is the one Android
    // view among the widgets, and it consumes touches before Compose can read
    // them as a drag or a resize — so the tile could not be moved or resized at
    // all. Not rendering it during editing hands the gestures back, and also
    // avoids dragging a live GL surface around the screen.
    if (isEditing) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(
                text = "MAP",
                color = accent,
                fontSize = 14.sp,
                letterSpacing = 2.sp
            )
        }
        return
    }

    // Held outside the composition so leaving the home screen does not destroy
    // it. Scoped to the composable, every trip to settings and back tore the map
    // down and rebuilt it, which meant waiting for tiles to redraw each time.
    val mapView = remember { MapViewHolder.obtain(context) }

    // Started and stopped with the widget, but never destroyed: destroying is
    // what forced the reload. The surface is released on pause, so nothing is
    // held while the map is off screen.
    DisposableEffect(Unit) {
        mapView.onStart()
        mapView.onResume()
        onDispose {
            mapView.onPause()
            mapView.onStop()
        }
    }

    // Drawn only once the style has actually loaded and a fix exists. The marker
    // used to sit over a blank widget while tiles were still arriving, claiming a
    // position on a map that was not there.
    var styleReady by remember { mutableStateOf(false) }

    // Held outside the composition — see MapViewHolder.
    var following by MapViewHolder.following
    // Held so the overlay controls can drive the camera; getMapAsync only
    // delivers it inside the view's own callback.
    var mapRef by remember { mutableStateOf<org.maplibre.android.maps.MapLibreMap?>(null) }

    // Rendered-feature queries are held off until the surface has had time to
    // come back. Returning from another screen re-attaches the retained MapView
    // and rebuilds its GL surface, and querying across that gap kills the
    // process in native code — below the level any handler can reach, which is
    // why such a crash leaves no report at all.
    var surfaceSettled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        surfaceSettled = false
        com.openlauncher.app.util.CrashLog.step(context, "map: attaching view")
        kotlinx.coroutines.delay(SURFACE_SETTLE_MS)
        surfaceSettled = true
        com.openlauncher.app.util.CrashLog.step(context, "map: surface settled")
    }

    // Moves the native vehicle marker (a SymbolLayer bound to this source —
    // see setupVehicleLayer) straight to each fix while the camera isn't
    // following it. While it is, the marker instead glides there in step
    // with the camera's own ease — see that effect below — since panning
    // isn't also panning the viewport underneath the marker to hide any
    // jump, the way following does.
    LaunchedEffect(mapRef, location, following, styleReady) {
        val map = mapRef ?: return@LaunchedEffect
        if (following) return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        val fix = location ?: return@LaunchedEffect
        if (!fix.latitude.isFinite() || !fix.longitude.isFinite()) return@LaunchedEffect
        MapViewHolder.markerLat = fix.latitude
        MapViewHolder.markerLon = fix.longitude
        runCatching {
            (map.style?.getSource(VEHICLE_SOURCE_ID) as? GeoJsonSource)
                ?.setGeoJson(pointGeoJson(fix.latitude, fix.longitude))
        }
    }

    // Rasterised at the on-screen pixel size wanted at maximum zoom, so an
    // iconSize of 1.0 in the style expression below reproduces it exactly —
    // sidesteps reasoning about the renderer's own pixel-ratio handling.
    // Regenerated only when the accent, day mode, or density actually change.
    val markerDensity = LocalDensity.current
    val markerBitmap = remember(accent, isDayMode, markerDensity) {
        val sizePx = with(markerDensity) { MARKER_MAX_DP.toPx() }.toInt().coerceAtLeast(8)
        buildMarkerBitmap(accent.toArgb(), isDayMode, sizePx)
    }

    // (Re)registers the marker image, source and layer every time the style
    // is (re)loaded — a fresh Style.Builder().fromUri(...) load, which
    // happens on every day/night switch, starts with none of the three —
    // and every time the bitmap itself changes (a new accent colour).
    LaunchedEffect(mapRef, styleReady, markerBitmap) {
        val map = mapRef ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        runCatching { setupVehicleLayer(map, markerBitmap) }
    }

    // Same reload-survival problem as the vehicle marker, same fix: the
    // source/layer are registered once per style load, empty until a route
    // actually exists.
    LaunchedEffect(mapRef, styleReady, accent) {
        val map = mapRef ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        runCatching { setupRouteLayer(map, accent) }
    }

    // The geometry itself is a separate effect from registering the layer:
    // a route can start/change/clear many times over one style's lifetime,
    // and re-running setupRouteLayer on every one of those would be
    // redundant (addSource/addLayer are already guarded to no-op when
    // present) but this keeps the two concerns apart regardless.
    LaunchedEffect(mapRef, styleReady, route) {
        val map = mapRef ?: return@LaunchedEffect
        if (!styleReady) return@LaunchedEffect
        runCatching {
            (map.style?.getSource(ROUTE_SOURCE_ID) as? GeoJsonSource)
                ?.setGeoJson(routeGeoJson(route))
        }
    }

    // Driven by the inputs rather than by recomposition. The AndroidView update
    // block runs on every recomposition, and the home screen recomposes
    // constantly — engine data, clock, speed. Each pass restarted a one-second
    // ease from wherever the camera had got to, so the previous one was
    // cancelled after covering a few percent of its path and the camera jittered
    // in place instead of travelling. The road query paid the same price, several
    // times a second instead of once a fix.
    LaunchedEffect(
        mapRef, location, bearing, following, styleReady, surfaceSettled, pitch
    ) {
        val map = mapRef ?: return@LaunchedEffect
        if (!following) return@LaunchedEffect
        val fix = location ?: return@LaunchedEffect

        val raw = LatLng(fix.latitude, fix.longitude)
        // Queried against what is already on screen, so this costs no network and
        // no extra geometry — the roads under the marker have necessarily been
        // drawn already.
        // Every condition here is a way the query has been seen to take the
        // process down: no surface yet, or a view with no dimensions to query
        // within.
        val canQuery = roadSnapMetres > 0 && styleReady && surfaceSettled &&
            mapView.width > 0 && mapView.height > 0
        val target = if (canQuery) {
            val cx = mapView.width / 2f
            val cy = mapView.height / 2f
            val box = android.graphics.RectF(
                cx - SNAP_LEFT_PX, cy - SNAP_ABOVE_PX,
                cx + SNAP_LEFT_PX, cy + SNAP_BELOW_PX
            )
            val roads = runCatching {
                map.queryRenderedFeatures(box, *RoadSnapper.ROAD_LAYERS)
            }.getOrDefault(emptyList())
            RoadSnapper.snap(raw, roads, roadSnapMetres.toDouble()) ?: raw
        } else raw

        // Whatever level is in effect is kept, so following again after a pinch
        // does not snap back to the default.
        val zoom = map.cameraPosition.zoom.takeIf { z -> z > 1.0 } ?: defaultZoom

        // Last line of defence. A non-finite coordinate reaching the renderer
        // kills the render thread outright rather than raising anything catchable
        // here, so it is refused before being handed over.
        if (!target.latitude.isFinite() || !target.longitude.isFinite()) return@LaunchedEffect

        // Published for the follow loop rather than applied here. Snapping is
        // expensive — it queries rendered features — so it stays on the fix,
        // once a second, while the motion it feeds runs every frame.
        MapViewHolder.targetLat.doubleValue = target.latitude
        MapViewHolder.targetLon.doubleValue = target.longitude
        MapViewHolder.targetBearing.floatValue = bearing
        MapViewHolder.targetZoom.doubleValue = zoom
        MapViewHolder.hasTarget.value = true
    }

    /**
     * Glides to the last fix, with a linear ease per fix.
     *
     * Three attempts, and the reasoning behind each is worth keeping. The
     * default easeCamera is an accelerate-then-decelerate curve, so a fresh one
     * every second cut the previous mid-flight and restarted it from a
     * standstill: the camera slowed and lunged, once a second.
     *
     * Driving the camera myself every frame fixed the curve and introduced a
     * worse problem. moveCamera forces an immediate camera set and a redraw, and
     * sixty of those a second on this hardware saturated the main thread — the
     * map rendered no better and the rest of the interface stopped updating with
     * it, which is what made the temperature widget appear to go blank.
     *
     * MapLibre already had the answer: easeCamera takes a flag that swaps the
     * curve for a linear one. Constant velocity, chained fix to fix, at one
     * camera call a second instead of sixty.
     */
    LaunchedEffect(mapRef, location, bearing, following, pitch) {
        val map = mapRef ?: return@LaunchedEffect
        if (!following || !MapViewHolder.hasTarget.value) return@LaunchedEffect

        val target = LatLng(
            MapViewHolder.targetLat.doubleValue,
            MapViewHolder.targetLon.doubleValue
        )
        if (!target.latitude.isFinite() || !target.longitude.isFinite()) return@LaunchedEffect

        // Measured rather than assumed. GPS caps near 1 Hz but delivers late
        // under a poor sky, and an ease shorter than the real gap finishes early
        // and leaves the map still for the remainder — the stutter this is meant
        // to remove.
        val now = android.os.SystemClock.elapsedRealtime()
        val gap = (now - MapViewHolder.lastFixAtMs).toInt()
        MapViewHolder.lastFixAtMs = now
        val duration = gap.coerceIn(MIN_EASE_MS, MAX_EASE_MS)

        runCatching {
            map.easeCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(target)
                        .zoom(MapViewHolder.targetZoom.doubleValue)
                        // The map turns and the vehicle stays pointing up the
                        // screen, which is what makes a moving map readable at a
                        // glance.
                        .bearing(MapViewHolder.targetBearing.floatValue.toDouble())
                        .tilt(pitch)
                        .build()
                ),
                duration,
                // Linear. This flag is the whole fix: with the default curve the
                // camera decelerates into every fix and accelerates out of the
                // next, which is the juddering.
                false
            )
        }

        // Glides the native marker to the same target over the same
        // duration, one display frame at a time, rather than jumping it to
        // the new fix instantly and leaving it to sit still while the
        // camera eases underneath it — which is what produced the
        // once-a-second little jump the marker used to make. Cancelled and
        // superseded by the next fix exactly like the ease above, since
        // both live in this same coroutine.
        val fromLat = MapViewHolder.markerLat.takeIf { !it.isNaN() } ?: target.latitude
        val fromLon = MapViewHolder.markerLon.takeIf { !it.isNaN() } ?: target.longitude
        val startMs = android.os.SystemClock.elapsedRealtime()
        while (true) {
            androidx.compose.runtime.withFrameMillis { }
            val elapsed = android.os.SystemClock.elapsedRealtime() - startMs
            val t = (elapsed.toFloat() / duration).coerceIn(0f, 1f)
            val lat = fromLat + (target.latitude - fromLat) * t
            val lon = fromLon + (target.longitude - fromLon) * t
            MapViewHolder.markerLat = lat
            MapViewHolder.markerLon = lon
            runCatching {
                (map.style?.getSource(VEHICLE_SOURCE_ID) as? GeoJsonSource)?.setGeoJson(pointGeoJson(lat, lon))
            }
            if (t >= 1f) break
        }
    }


    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            factory = {
                // Re-attaching a view that is still parented from its last use
                // throws, so it is detached before being handed over.
                (mapView.parent as? android.view.ViewGroup)?.removeView(mapView)
                mapView
            },
            modifier = Modifier.fillMaxSize(),
            update = { view ->
                view.getMapAsync { map ->
                    mapRef = map
                    onMapReady(map, view.width, view.height)
                    // The retained MapView keeps its style across navigation, so
                    // the branch below runs once for the life of the process while
                    // styleReady is remembered per composition. Returning to the
                    // home screen therefore left the flag false over a map that
                    // was perfectly loaded — and the marker simply vanished.
                    if (map.style != null) styleReady = true

                    // Re-applied when the file changes, which it does on a switch
                    // between day and night: the palette lives in the style, and
                    // testing only for a missing style left the map black under a
                    // light interface.
                    if (map.style != null && MapViewHolder.appliedStyle != styleUri) {
                        MapViewHolder.appliedStyle = styleUri
                        styleReady = false
                        map.setStyle(Style.Builder().fromUri(styleUri)) { styleReady = true }
                    }

                    if (map.style == null) {
                        MapViewHolder.appliedStyle = styleUri
                        map.setStyle(Style.Builder().fromUri(styleUri)) { styleReady = true }
                        // Placed before any fix exists. The camera was only ever
                        // touched once a position arrived, so until then the map
                        // sat at MapLibre's own default — the whole planet — which
                        // on a cold start is minutes of looking broken.
                        runCatching {
                            map.moveCamera(
                                CameraUpdateFactory.newCameraPosition(
                                    CameraPosition.Builder()
                                        .target(lastKnown ?: LatLng(0.0, 0.0))
                                        .zoom(defaultZoom)
                                        .tilt(pitch)
                                        .build()
                                )
                            )
                        }
                        map.uiSettings.apply {
                            isAttributionEnabled = false
                            isLogoEnabled = false
                            isCompassEnabled = false
                            // Rotation stays off: the map is turned to the
                            // heading, so letting it be rotated by hand fights
                            // that on the next fix.
                            isScrollGesturesEnabled = true
                            isZoomGesturesEnabled = true
                            isRotateGesturesEnabled = false
                            isTiltGesturesEnabled = false
                        }
                        // Reason 1 is a gesture; animations driven from here
                        // report their own reason and must not stop the follow.
                        map.addOnCameraMoveStartedListener { reason ->
                            if (reason == org.maplibre.android.maps.MapLibreMap
                                    .OnCameraMoveStartedListener.REASON_API_GESTURE
                            ) MapViewHolder.following.value = false
                        }
                        // The vehicle marker itself needs no listener at all any
                        // more: it is a native SymbolLayer (see
                        // setupVehicleLayer/markerBitmap above), and the renderer
                        // repositions and rescales it from the camera matrix on
                        // every frame for free, the same as it does for every
                        // road and label.
                    }
                }
            }
        )

        // Only the recentre control. Zoom keeps its pinch gesture, and buttons
        // for it took room on a tile that is already small.
        //
        // Padded above the dock rather than tucked into the screen's own
        // corner (the old 6dp) — that corner is exactly where the bottom
        // dock sits on the Evoque dashboard, so the button used to float
        // underneath it rather than above it.
        if (!following) {
            MapButton(
                label = "◉",
                accent = accent,
                onClick = { following = true },
                // end = 34dp centres this 44dp button over the 56dp search
                // button EvoqueHomeDashboard stacks it above (28dp end
                // padding there + half the width difference) — bottomInset
                // already clears that button's own height, so this just
                // adds the gap between the two.
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 34.dp, bottom = 14.dp + bottomInset)
            )
        }

    }
}

/**
 * Rasterises the vehicle arrow for registration as a native map image.
 *
 * Drawn once per accent/day-mode combination rather than every frame as a
 * Compose Canvas: as a SymbolLayer icon, the renderer positions, rotates and
 * scales it from the same camera matrix as every road and label, at zero
 * per-frame cost on this side. [sizePx] is the bitmap's native pixel size,
 * chosen so that a style iconSize of 1.0 reproduces the on-screen size
 * wanted at maximum zoom — see the `markerBitmap`/iconSize call sites.
 */
private fun buildMarkerBitmap(accentArgb: Int, isDayMode: Boolean, sizePx: Int): android.graphics.Bitmap {
    val bitmap = android.graphics.Bitmap.createBitmap(sizePx, sizePx, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    val w = sizePx.toFloat()
    val h = sizePx.toFloat()

    // Same pennant shape the old Compose Canvas drew.
    val arrow = android.graphics.Path().apply {
        moveTo(w * 0.5f, h * 0.04f)
        lineTo(w * 0.88f, h * 0.90f)
        lineTo(w * 0.5f, h * 0.68f)
        lineTo(w * 0.12f, h * 0.90f)
        close()
    }

    // Outlined first, then filled over the top — rounds the corners without
    // curve arithmetic, and keeps the arrow legible over a road drawn in the
    // same accent colour.
    val outline = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.STROKE
        strokeWidth = sizePx * 0.065f
        strokeJoin = android.graphics.Paint.Join.ROUND
        strokeCap = android.graphics.Paint.Cap.ROUND
        color = if (isDayMode) android.graphics.Color.WHITE else android.graphics.Color.BLACK
    }
    val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        style = android.graphics.Paint.Style.FILL
        color = accentArgb
    }
    canvas.drawPath(arrow, outline)
    canvas.drawPath(arrow, fill)
    return bitmap
}

/**
 * Registers the marker image, source and layer on a freshly (re)loaded
 * style — none of the three survive a new `Style.Builder().fromUri(...)`
 * load, which happens on every day/night switch.
 *
 * `icon-rotation-alignment: VIEWPORT` keeps the arrow fixed pointing up the
 * screen regardless of compass heading — the map itself is what turns to
 * put the vehicle's heading "up" (see the camera's `.bearing(...)` in the
 * ease effect), so the icon has to stay screen-locked rather than turning
 * with it, or it would point at true north on screen instead of at "ahead".
 * `icon-pitch-alignment: MAP` is the other half: it tilts and foreshortens
 * the icon into the same 3D perspective as the ground it's standing on,
 * instead of sitting flat against the glass like a sticker — which is what
 * a Compose overlay could never do, screen-space as it is by construction.
 */
private fun setupVehicleLayer(map: MapLibreMap, bitmap: android.graphics.Bitmap) {
    val style = map.style ?: return
    style.addImage(VEHICLE_ICON_ID, bitmap)
    if (style.getSource(VEHICLE_SOURCE_ID) == null) {
        style.addSource(GeoJsonSource(VEHICLE_SOURCE_ID, EMPTY_POINT_GEOJSON))
    }
    if (style.getLayer(VEHICLE_LAYER_ID) == null) {
        val layer = SymbolLayer(VEHICLE_LAYER_ID, VEHICLE_SOURCE_ID).withProperties(
            PropertyFactory.iconImage(VEHICLE_ICON_ID),
            PropertyFactory.iconAllowOverlap(true),
            PropertyFactory.iconIgnorePlacement(true),
            PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
            PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
            PropertyFactory.iconSize(
                Expression.interpolate(
                    Expression.linear(), Expression.zoom(),
                    Expression.stop(MARKER_MIN_ZOOM, (MARKER_MIN_DP.value / MARKER_MAX_DP.value)),
                    Expression.stop(MARKER_MAX_ZOOM, 1f)
                )
            )
        )
        // Above the route line when one already exists, so the vehicle
        // marker is never drawn underneath its own route — anchored
        // explicitly rather than relying on registration order between
        // this and setupRouteLayer's own LaunchedEffect, which isn't
        // guaranteed.
        if (style.getLayer(ROUTE_LAYER_ID) != null) {
            style.addLayerAbove(layer, ROUTE_LAYER_ID)
        } else {
            style.addLayer(layer)
        }
    }
}

/**
 * Registers the route line's source/layer on a freshly (re)loaded style —
 * same reload-survival reasoning as [setupVehicleLayer]. Styled in the
 * accent colour since that's this theme's existing language for "the
 * active thing" (the current gear, the highway tier in the Evoque map
 * palette) rather than a second hardcoded colour.
 */
private fun setupRouteLayer(map: MapLibreMap, accent: Color) {
    val style = map.style ?: return
    if (style.getSource(ROUTE_SOURCE_ID) == null) {
        style.addSource(GeoJsonSource(ROUTE_SOURCE_ID, EMPTY_LINE_GEOJSON))
    }
    if (style.getLayer(ROUTE_LAYER_ID) == null) {
        val layer = LineLayer(ROUTE_LAYER_ID, ROUTE_SOURCE_ID).withProperties(
            PropertyFactory.lineColor(accent.toArgb()),
            PropertyFactory.lineWidth(5f),
            PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
            PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
        )
        // Below the vehicle marker when one already exists — see the
        // matching check in setupVehicleLayer.
        if (style.getLayer(VEHICLE_LAYER_ID) != null) {
            style.addLayerBelow(layer, VEHICLE_LAYER_ID)
        } else {
            style.addLayer(layer)
        }
    }
}

@Composable
private fun MapButton(
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Same glass language as the dock: a translucent circle rather than a
    // solid chip, with its own darker backdrop behind the glyph so it stays
    // readable over whatever part of the map is under it.
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.4f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.3f)),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = accent, fontSize = 17.sp)
        }
    }
}
