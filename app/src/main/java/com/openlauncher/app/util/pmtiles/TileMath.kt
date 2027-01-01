package com.openlauncher.app.util.pmtiles

import org.maplibre.android.geometry.LatLng
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.sinh
import kotlin.math.tan

/** A plain lat/lon bounding box — kept separate from MapLibre's own LatLngBounds to avoid depending on its exact constructor/argument order here. */
data class GeoBox(val minLat: Double, val minLon: Double, val maxLat: Double, val maxLon: Double) {
    companion object {
        private const val KM_PER_DEGREE_LAT = 111.32

        fun around(center: LatLng, radiusKm: Double): GeoBox {
            val dLat = radiusKm / KM_PER_DEGREE_LAT
            val dLon = radiusKm / (KM_PER_DEGREE_LAT * cos(Math.toRadians(center.latitude)).coerceAtLeast(0.01))
            return GeoBox(center.latitude - dLat, center.longitude - dLon, center.latitude + dLat, center.longitude + dLon)
        }

        /** Covers both points, each padded by [paddingKm] on every side. */
        fun covering(a: LatLng, b: LatLng, paddingKm: Double): GeoBox {
            val boxA = around(a, paddingKm)
            val boxB = around(b, paddingKm)
            return GeoBox(
                minOf(boxA.minLat, boxB.minLat), minOf(boxA.minLon, boxB.minLon),
                maxOf(boxA.maxLat, boxB.maxLat), maxOf(boxA.maxLon, boxB.maxLon)
            )
        }
    }
}

/** Standard OSM/slippy-map tile <-> lon/lat conversion (Web Mercator). */
object TileMath {

    fun tilesCovering(box: GeoBox, zoom: Int): List<Pair<Int, Int>> {
        val n = 1 shl zoom
        val (minX, maxY) = lonLatToTile(box.minLon, box.minLat, zoom)
        val (maxX, minY) = lonLatToTile(box.maxLon, box.maxLat, zoom)
        val tiles = ArrayList<Pair<Int, Int>>()
        for (x in minX.coerceIn(0, n - 1)..maxX.coerceIn(0, n - 1)) {
            for (y in minY.coerceIn(0, n - 1)..maxY.coerceIn(0, n - 1)) {
                tiles.add(x to y)
            }
        }
        return tiles
    }

    fun tileCount(box: GeoBox, zoom: Int): Int {
        val (minX, maxY) = lonLatToTile(box.minLon, box.minLat, zoom)
        val (maxX, minY) = lonLatToTile(box.maxLon, box.maxLat, zoom)
        val width = (maxX - minX + 1).coerceAtLeast(1)
        val height = (maxY - minY + 1).coerceAtLeast(1)
        return width * height
    }

    fun lonLatToTile(lon: Double, lat: Double, zoom: Int): Pair<Int, Int> {
        val n = 1 shl zoom
        val x = ((lon + 180.0) / 360.0 * n).toInt().coerceIn(0, n - 1)
        val latRad = Math.toRadians(lat.coerceIn(-85.05, 85.05))
        val y = ((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt().coerceIn(0, n - 1)
        return x to y
    }

    /** [localX]/[localY] are tile-local vector-tile coordinates in 0..[extent]. */
    fun tileLocalToLonLat(tileX: Int, tileY: Int, localX: Double, localY: Double, zoom: Int, extent: Int): LatLng {
        val n = (1 shl zoom).toDouble()
        val fx = tileX + (localX / extent)
        val fy = tileY + (localY / extent)
        val lon = fx / n * 360.0 - 180.0
        val latRad = atan(sinh(PI * (1.0 - 2.0 * fy / n)))
        return LatLng(Math.toDegrees(latRad), lon)
    }
}
