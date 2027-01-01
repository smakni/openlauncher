package com.openlauncher.app.util

import android.content.Context
import android.graphics.RectF
import com.openlauncher.app.util.pmtiles.GeoBox
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.geojson.Feature
import org.maplibre.geojson.LineString
import org.maplibre.geojson.MultiLineString
import java.util.PriorityQueue
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * A from-scratch, self-contained router: Dijkstra over a graph built either
 * from [RegionDataProvider] (reading the installed PMTiles archive
 * directly, for whatever area the route actually needs — see that class)
 * or, failing that, from whatever road geometry MapLibre happens to have
 * *rendered* on screen (the original, viewport-limited version of this
 * class, kept as a fallback for when no local archive is installed, or
 * decoding one fails).
 *
 * No separate routing engine. GraphHopper (pure JVM, so it was the natural
 * fit for this project's Java-only ABI list) was the first choice, but its
 * own maintainers no longer consider Android support current — it doesn't
 * work with scoped storage's file-stream-not-path requirement, and there's
 * a per-process virtual-memory ceiling on the graphs it memory-maps.
 * Valhalla/OSRM need native code this project's ABI list
 * (`arm64-v8a`/`armeabi-v7a` only) doesn't carry.
 *
 * One real limit remains regardless of which graph source is used: it
 * carries no turn restrictions, one-way flags, or road-class speed
 * differences, because none of that is encoded in the rendered/decoded
 * line geometry either way — every segment is a two-way street at one flat
 * speed. Good enough for "which streets to follow," not a lane-accurate
 * route.
 */
object OfflineRouter {

    /** No live traffic data exists, so this stands in for it everywhere a duration is needed. */
    const val AVERAGE_SPEED_KPH = 40.0

    /** Beyond this, a query point isn't considered "on" the graph at all. */
    private const val SNAP_THRESHOLD_METRES = 250.0

    /** Below this heading change, a graph vertex is "continue straight," not a maneuver. */
    private const val TURN_THRESHOLD_DEGREES = 25.0

    /** Margin around the start/destination pair when reading the region directly — covers a route that bows out from the straight line between them. */
    private const val ROUTE_PADDING_KM = 3.0

    private const val METRES_PER_DEGREE_LAT = 111_320.0

    /**
     * Routes between [from] and [to]. Tries the region-wide path first
     * (see [RegionDataProvider]); falls back to whatever's currently
     * rendered on [map] within [viewportPx] when that's unavailable.
     */
    fun route(context: Context, map: MapLibreMap, from: LatLng, to: LatLng, viewportPx: RectF): RouteResult? {
        val roads = regionRoads(context, from, to) ?: viewportRoads(map, viewportPx)
        if (roads.isEmpty()) return null

        val graph = RoadGraph.build(roads)
        val startNode = graph.nearestNode(from, SNAP_THRESHOLD_METRES) ?: return null
        val endNode = graph.nearestNode(to, SNAP_THRESHOLD_METRES) ?: return null
        if (startNode == endNode) return null

        val path = dijkstra(graph, startNode, endNode) ?: return null
        val points = path.map { graph.position(it) }
        val distance = pathLength(points)
        return RouteResult(points, distance, buildManeuvers(points, path, graph))
    }

    private fun regionRoads(context: Context, from: LatLng, to: LatLng): List<NamedLine>? =
        runCatching {
            RegionDataProvider.load(context, GeoBox.covering(from, to, ROUTE_PADDING_KM))?.roads
        }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun viewportRoads(map: MapLibreMap, viewportPx: RectF): List<NamedLine> {
        val features = runCatching {
            map.queryRenderedFeatures(viewportPx, *RoadSnapper.ROAD_LAYERS)
        }.getOrDefault(emptyList())
        val lines = ArrayList<NamedLine>()
        for (feature in features) {
            val name = runCatching { feature.getStringProperty("name") }.getOrNull()
            for (line in linesOf(feature)) {
                if (line.size < 2) continue
                lines.add(NamedLine(line.map { LatLng(it.latitude(), it.longitude()) }, name))
            }
        }
        return lines
    }

    private fun linesOf(feature: Feature): List<List<org.maplibre.geojson.Point>> =
        when (val geometry = feature.geometry()) {
            is LineString -> listOf(geometry.coordinates())
            is MultiLineString -> geometry.coordinates()
            else -> emptyList()
        }

    /** Where [fix] currently stands relative to [route]. */
    fun progress(route: RouteResult, fix: LatLng): RouteProgress {
        val lonScale = cos(Math.toRadians(fix.latitude))
        var bestSegmentDistance = Double.MAX_VALUE
        var bestCumulative = 0.0
        var cumulative = 0.0

        for (i in 0 until route.points.size - 1) {
            val a = route.points[i]
            val b = route.points[i + 1]
            val segmentLength = metres(a, b, lonScale)
            val (projected, t) = closestOnSegment(fix, a, b, lonScale)
            val distanceToSegment = metres(fix, projected, lonScale)
            if (distanceToSegment < bestSegmentDistance) {
                bestSegmentDistance = distanceToSegment
                bestCumulative = cumulative + segmentLength * t
            }
            cumulative += segmentLength
        }

        val distanceRemaining = (route.distanceMetres - bestCumulative).coerceAtLeast(0.0)
        val next = route.maneuvers.firstOrNull { it.distanceFromStartMetres > bestCumulative + 1.0 }
        val distanceToNext = next?.let { (it.distanceFromStartMetres - bestCumulative).coerceAtLeast(0.0) } ?: 0.0
        return RouteProgress(
            distanceRemainingMetres = distanceRemaining,
            nextManeuver = next,
            distanceToNextManeuverMetres = distanceToNext,
            // Same reasoning as RoadSnapper's own threshold: being visibly off
            // the line is a better signal than snapping to a route that was
            // actually left behind several turns ago.
            offRoute = bestSegmentDistance > SNAP_THRESHOLD_METRES
        )
    }

    private fun dijkstra(graph: RoadGraph, start: Int, end: Int): List<Int>? {
        val distances = HashMap<Int, Double>()
        val previous = HashMap<Int, Int>()
        val visited = HashSet<Int>()
        val queue = PriorityQueue<Pair<Int, Double>>(compareBy { it.second })

        distances[start] = 0.0
        queue.add(start to 0.0)

        while (queue.isNotEmpty()) {
            val (node, dist) = queue.poll()
            if (node in visited) continue
            visited.add(node)
            if (node == end) break

            for (edge in graph.edgesFrom(node)) {
                if (edge.to in visited) continue
                val candidate = dist + edge.distanceMetres
                if (candidate < (distances[edge.to] ?: Double.MAX_VALUE)) {
                    distances[edge.to] = candidate
                    previous[edge.to] = node
                    queue.add(edge.to to candidate)
                }
            }
        }

        if (end !in distances) return null
        val path = ArrayList<Int>()
        var current = end
        path.add(current)
        while (current != start) {
            current = previous[current] ?: return null
            path.add(current)
        }
        return path.asReversed()
    }

    private fun buildManeuvers(points: List<LatLng>, nodePath: List<Int>, graph: RoadGraph): List<RouteManeuver> {
        if (points.size < 2) return emptyList()
        val maneuvers = ArrayList<RouteManeuver>()
        var cumulative = 0.0
        var previousBearing: Double? = null
        var previousRoadName: String? = null

        for (i in 0 until points.size - 1) {
            val bearing = bearingBetween(points[i], points[i + 1])
            val roadName = if (i < nodePath.size - 1) graph.edgeName(nodePath[i], nodePath[i + 1]) else null

            if (previousBearing != null) {
                val delta = signedAngleDelta(previousBearing, bearing)
                val nameChanged = roadName != null && roadName != previousRoadName
                if (kotlin.math.abs(delta) > TURN_THRESHOLD_DEGREES || (nameChanged && maneuvers.isEmpty())) {
                    maneuvers.add(
                        RouteManeuver(
                            instruction = instructionFor(delta, roadName),
                            distanceFromStartMetres = cumulative,
                            pointIndex = i
                        )
                    )
                }
            }

            cumulative += metres(points[i], points[i + 1], cos(Math.toRadians(points[i].latitude)))
            previousBearing = bearing
            previousRoadName = roadName ?: previousRoadName
        }

        maneuvers.add(
            RouteManeuver(
                instruction = "Arrive at destination",
                distanceFromStartMetres = cumulative,
                pointIndex = points.lastIndex
            )
        )
        return maneuvers
    }

    private fun instructionFor(deltaDegrees: Double, roadName: String?): String {
        val suffix = roadName?.let { " onto $it" } ?: ""
        return when {
            deltaDegrees > 135 -> "Make a U-turn"
            deltaDegrees > TURN_THRESHOLD_DEGREES -> "Turn right$suffix"
            deltaDegrees < -135 -> "Make a U-turn"
            deltaDegrees < -TURN_THRESHOLD_DEGREES -> "Turn left$suffix"
            else -> "Continue straight$suffix"
        }
    }

    private fun pathLength(points: List<LatLng>): Double {
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += metres(points[i], points[i + 1], cos(Math.toRadians(points[i].latitude)))
        }
        return total
    }

    private fun bearingBetween(a: LatLng, b: LatLng): Double {
        val lat1 = Math.toRadians(a.latitude)
        val lat2 = Math.toRadians(b.latitude)
        val dLon = Math.toRadians(b.longitude - a.longitude)
        val y = kotlin.math.sin(dLon) * kotlin.math.cos(lat2)
        val x = kotlin.math.cos(lat1) * kotlin.math.sin(lat2) -
            kotlin.math.sin(lat1) * kotlin.math.cos(lat2) * kotlin.math.cos(dLon)
        return Math.toDegrees(atan2(y, x))
    }

    private fun signedAngleDelta(from: Double, to: Double): Double {
        var delta = to - from
        while (delta > 180) delta -= 360
        while (delta < -180) delta += 360
        return delta
    }

    private fun metres(a: LatLng, b: LatLng, lonScale: Double): Double {
        val dLat = (b.latitude - a.latitude) * METRES_PER_DEGREE_LAT
        val dLon = (b.longitude - a.longitude) * lonScale * METRES_PER_DEGREE_LAT
        return sqrt(dLat * dLat + dLon * dLon)
    }

    /** Closest point on segment a-b to [position], plus how far along (0-1) it sits. */
    private fun closestOnSegment(position: LatLng, a: LatLng, b: LatLng, lonScale: Double): Pair<LatLng, Double> {
        val sx = (a.longitude - position.longitude) * lonScale
        val sy = a.latitude - position.latitude
        val ex = (b.longitude - position.longitude) * lonScale
        val ey = b.latitude - position.latitude

        val dx = ex - sx
        val dy = ey - sy
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared == 0.0) return LatLng(a.latitude, a.longitude) to 0.0

        val t = (((-sx) * dx + (-sy) * dy) / lengthSquared).coerceIn(0.0, 1.0)
        val point = LatLng(
            position.latitude + sy + t * dy,
            position.longitude + (sx + t * dx) / lonScale
        )
        return point to t
    }

    /** One directed road-graph edge. */
    private data class Edge(val to: Int, val distanceMetres: Double, val name: String?)

    /**
     * Nodes are road-geometry vertices, merged by rounded coordinate so that
     * shared endpoints between adjacent rendered segments (an intersection)
     * collapse onto the same node rather than staying as disconnected
     * islands — which is what the raw per-feature geometry would otherwise
     * produce.
     */
    private class RoadGraph private constructor(
        private val positions: List<LatLng>,
        private val adjacency: List<MutableList<Edge>>
    ) {
        fun position(node: Int): LatLng = positions[node]
        fun edgesFrom(node: Int): List<Edge> = adjacency[node]
        fun edgeName(from: Int, to: Int): String? = adjacency[from].firstOrNull { it.to == to }?.name

        fun nearestNode(position: LatLng, thresholdMetres: Double): Int? {
            val lonScale = cos(Math.toRadians(position.latitude))
            var best = -1
            var bestDistance = Double.MAX_VALUE
            for (i in positions.indices) {
                val d = metres(position, positions[i], lonScale)
                if (d < bestDistance) {
                    bestDistance = d
                    best = i
                }
            }
            return if (best >= 0 && bestDistance <= thresholdMetres) best else null
        }

        companion object {
            /** ~1cm at this latitude scale — merges true shared vertices without merging distinct nearby ones. */
            private const val COORD_ROUND = 1e7

            /**
             * Source-agnostic: works the same whether [lines] came from
             * rendered MapLibre features or directly decoded PMTiles tiles
             * (see [RegionDataProvider]) — both arrive as the same
             * [NamedLine] shape, converted by their respective callers.
             */
            fun build(lines: List<NamedLine>): RoadGraph {
                val positions = ArrayList<LatLng>()
                val adjacency = ArrayList<MutableList<Edge>>()
                val nodeIndex = HashMap<Long, Int>()

                fun nodeFor(point: LatLng): Int {
                    val key = roundKey(point.latitude, point.longitude)
                    return nodeIndex.getOrPut(key) {
                        positions.add(point)
                        adjacency.add(ArrayList())
                        positions.size - 1
                    }
                }

                for (line in lines) {
                    val points = line.points
                    for (i in 0 until points.size - 1) {
                        val a = nodeFor(points[i])
                        val b = nodeFor(points[i + 1])
                        if (a == b) continue
                        val lonScale = cos(Math.toRadians(points[i].latitude))
                        val dist = metres(points[i], points[i + 1], lonScale)
                        // Undirected: neither source carries a one-way flag
                        // (see the class doc), so both directions are offered.
                        adjacency[a].add(Edge(b, dist, line.name))
                        adjacency[b].add(Edge(a, dist, line.name))
                    }
                }
                return RoadGraph(positions, adjacency)
            }

            private fun roundKey(lat: Double, lon: Double): Long {
                val latPart = Math.round(lat * COORD_ROUND)
                val lonPart = Math.round(lon * COORD_ROUND)
                return latPart * 1_000_000_007L xor lonPart
            }
        }
    }
}
