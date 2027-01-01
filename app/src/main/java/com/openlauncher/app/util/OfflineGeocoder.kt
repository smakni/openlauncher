package com.openlauncher.app.util

import android.content.Context
import android.graphics.RectF
import com.openlauncher.app.util.pmtiles.GeoBox
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.geojson.Point
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Finds addresses/places/POIs by name. Tries the region-wide path first
 * (see [RegionDataProvider] — reads the installed PMTiles archive directly
 * for a generous radius around [near], independent of the camera), and
 * falls back to scanning whatever MapLibre has currently rendered on
 * screen when that's unavailable (no local archive installed, or
 * decoding failed) — the original, viewport-limited version of this
 * class.
 */
object OfflineGeocoder {

    /** How far around the search origin the region-wide path looks, regardless of the current camera. */
    private const val SEARCH_RADIUS_KM = 20.0

    private const val METRES_PER_DEGREE_LAT = 111_320.0

    private val LAYER_KINDS = listOf(
        "road-labels" to SearchResultKind.ROAD,
        "place-labels" to SearchResultKind.PLACE,
        "poi-labels" to SearchResultKind.POI
    )

    fun search(
        context: Context,
        map: MapLibreMap,
        query: String,
        near: LatLng,
        viewportPx: RectF,
        limit: Int = 20
    ): List<SearchResult> {
        val needle = query.trim()
        if (needle.isEmpty()) return emptyList()

        val candidates = regionCandidates(context, near) ?: viewportCandidates(map, viewportPx)
        val lonScale = cos(Math.toRadians(near.latitude))
        val seen = HashSet<String>()
        val results = ArrayList<SearchResult>()

        for (candidate in candidates) {
            if (!candidate.name.contains(needle, ignoreCase = true)) continue
            val key = "${candidate.name}|${candidate.position.latitude}|${candidate.position.longitude}"
            if (!seen.add(key)) continue

            val dLat = (candidate.position.latitude - near.latitude) * METRES_PER_DEGREE_LAT
            val dLon = (candidate.position.longitude - near.longitude) * lonScale * METRES_PER_DEGREE_LAT
            val distance = sqrt(dLat * dLat + dLon * dLon)
            results.add(SearchResult(candidate.name, candidate.kind, candidate.position, distance))
        }

        return results.sortedBy { it.distanceMetres }.take(limit)
    }

    private fun regionCandidates(context: Context, near: LatLng): List<NamedPoint>? =
        runCatching {
            val region = RegionDataProvider.load(context, GeoBox.around(near, SEARCH_RADIUS_KM)) ?: return@runCatching null
            region.places + region.roads.mapNotNull { line ->
                line.name?.let { NamedPoint(it, SearchResultKind.ROAD, line.points.first()) }
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun viewportCandidates(map: MapLibreMap, viewportPx: RectF): List<NamedPoint> {
        val results = ArrayList<NamedPoint>()
        for ((layerId, kind) in LAYER_KINDS) {
            val features = runCatching { map.queryRenderedFeatures(viewportPx, layerId) }.getOrDefault(emptyList())
            for (feature in features) {
                val name = runCatching { feature.getStringProperty("name") }.getOrNull() ?: continue
                val point = feature.geometry() as? Point ?: continue
                results.add(NamedPoint(name, kind, LatLng(point.latitude(), point.longitude())))
            }
        }
        return results
    }
}
