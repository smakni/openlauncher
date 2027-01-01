package com.openlauncher.app.util

import android.content.Context
import com.openlauncher.app.util.pmtiles.GeoBox
import com.openlauncher.app.util.pmtiles.PmTilesArchive
import com.openlauncher.app.util.pmtiles.TileMath

/**
 * The real fix for the limit [OfflineRouter]/[OfflineGeocoder] shipped with
 * first: rather than asking MapLibre for whatever it happens to have
 * rendered on screen, this reads the installed PMTiles archive directly —
 * a format the app already depends on ([OfflineMapStore]), just not
 * previously read outside of MapLibre's own renderer — for every tile
 * covering a bounded area around the points actually being searched or
 * routed to, regardless of what the camera currently shows.
 *
 * Still bounded, on purpose: decoding steps down a zoom level at a time
 * until the requested area fits under [MAX_TILES], so a search or a long
 * route can't trigger decoding an entire country-sized archive in one go.
 *
 * Only works when a local PMTiles file is installed (the "Route A" path
 * in docs/offline-maps.md) — there is no single local file to read
 * directly when the map source is a remote tile-URL template instead, so
 * callers fall back to the old rendered-viewport approach in that case
 * (and whenever decoding fails for any reason: corrupt file, unsupported
 * compression, etc. — every failure path here returns null rather than
 * throwing).
 */
object RegionDataProvider {

    private const val PREFERRED_ZOOM = 14
    private const val MAX_TILES = 400
    private const val LAYER_ROADS = "roads"
    private const val LAYER_PLACES = "places"
    private const val LAYER_POIS = "pois"

    data class RegionData(val roads: List<NamedLine>, val places: List<NamedPoint>)

    @Volatile private var cachedPath: String? = null
    @Volatile private var cachedModified: Long = 0L
    @Volatile private var cachedArchive: PmTilesArchive? = null

    /** Null when no local archive is installed, or it can't be opened/decoded. */
    fun load(context: Context, box: GeoBox): RegionData? {
        val archive = openInstalled(context) ?: return null
        val zoom = chooseZoom(archive, box)
        val tiles = TileMath.tilesCovering(box, zoom)

        val roads = ArrayList<NamedLine>()
        val places = ArrayList<NamedPoint>()

        for ((tx, ty) in tiles) {
            val bytes = runCatching { archive.readTile(zoom, tx, ty) }.getOrNull() ?: continue
            val layers = runCatching {
                com.openlauncher.app.util.pmtiles.VectorTile.decode(bytes, setOf(LAYER_ROADS, LAYER_PLACES, LAYER_POIS))
            }.getOrNull() ?: continue

            for (layer in layers) {
                for (feature in layer.features) {
                    val firstPart = feature.parts.firstOrNull() ?: continue
                    if (layer.name == LAYER_ROADS) {
                        if (firstPart.size < 2) continue
                        val points = firstPart.map { (lx, ly) ->
                            TileMath.tileLocalToLonLat(tx, ty, lx.toDouble(), ly.toDouble(), zoom, layer.extent)
                        }
                        roads.add(NamedLine(points, feature.name))
                    } else {
                        val name = feature.name ?: continue
                        val (lx, ly) = firstPart.firstOrNull() ?: continue
                        val position = TileMath.tileLocalToLonLat(tx, ty, lx.toDouble(), ly.toDouble(), zoom, layer.extent)
                        val kind = if (layer.name == LAYER_PLACES) SearchResultKind.PLACE else SearchResultKind.POI
                        places.add(NamedPoint(name, kind, position))
                    }
                }
            }
        }
        return RegionData(roads, places)
    }

    private fun chooseZoom(archive: PmTilesArchive, box: GeoBox): Int {
        var z = PREFERRED_ZOOM.coerceAtMost(archive.header.maxZoom)
        while (z > archive.header.minZoom && TileMath.tileCount(box, z) > MAX_TILES) z--
        return z
    }

    private fun openInstalled(context: Context): PmTilesArchive? {
        val file = OfflineMapStore.installedPmTiles(context) ?: return null
        val modified = file.lastModified()
        val cached = cachedArchive
        if (cached != null && cachedPath == file.absolutePath && cachedModified == modified) {
            return cached
        }
        cachedArchive?.close()
        val archive = PmTilesArchive.open(file)
        cachedArchive = archive
        cachedPath = file.absolutePath
        cachedModified = modified
        return archive
    }
}
