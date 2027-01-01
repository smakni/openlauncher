package com.openlauncher.app.util

import org.maplibre.android.geometry.LatLng

/** What kind of rendered feature a search hit came from. */
enum class SearchResultKind { ROAD, PLACE, POI }

data class SearchResult(
    val name: String,
    val kind: SearchResultKind,
    val position: LatLng,
    val distanceMetres: Double
)

/** A saved or recently-routed-to destination, persisted in [com.openlauncher.app.data.AppSettings]. */
data class SavedPlace(
    val label: String,
    val latitude: Double,
    val longitude: Double
)

/**
 * A named line, source-agnostic: either converted from a rendered MapLibre
 * [org.maplibre.geojson.Feature] (the viewport-limited fallback) or decoded
 * directly from a PMTiles archive (the region-wide path) — see
 * [com.openlauncher.app.util.RegionDataProvider].
 */
data class NamedLine(val points: List<LatLng>, val name: String?)

/** A named point, same source-agnostic role as [NamedLine] but for places/POIs/road labels. */
data class NamedPoint(val name: String, val kind: SearchResultKind, val position: LatLng)

data class RouteManeuver(
    val instruction: String,
    /** Cumulative distance from the start of the route to this maneuver's point. */
    val distanceFromStartMetres: Double,
    /** Index into [RouteResult.points] where this maneuver takes effect. */
    val pointIndex: Int
)

data class RouteResult(
    val points: List<LatLng>,
    val distanceMetres: Double,
    val maneuvers: List<RouteManeuver>
) {
    /**
     * No live traffic or road-class speed data exists for a route built this
     * way (see [OfflineRouter]), so this is a flat estimate rather than a
     * measured one — good enough for an ETA, not a promise.
     */
    val durationSeconds: Double
        get() = distanceMetres / (OfflineRouter.AVERAGE_SPEED_KPH * 1000.0 / 3600.0)
}

/** Where the vehicle currently stands relative to an active [RouteResult]. */
data class RouteProgress(
    val distanceRemainingMetres: Double,
    val nextManeuver: RouteManeuver?,
    val distanceToNextManeuverMetres: Double,
    val offRoute: Boolean
)
