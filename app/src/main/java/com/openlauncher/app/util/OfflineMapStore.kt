package com.openlauncher.app.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Where offline map archives live, and how one gets there.
 *
 * osmdroid scans its base directory for tile archives and serves them before
 * reaching for the network, so an archive dropped here makes an area available
 * with no connection at all — unlike the tile cache, which only ever holds
 * roads already driven.
 *
 * The directory sits under external files rather than internal storage: an
 * archive has to be put there by hand, and internal storage cannot be reached
 * by a file manager or from a USB stick, which is the only route onto a head
 * unit with no usable ADB.
 */
object OfflineMapStore {

    /**
     * Archive formats MapLibre can read in place.
     *
     * PMTiles only. The native library carries no MBTiles support whatever —
     * searching the binary finds the one and not the other — so accepting an
     * .mbtiles import only ever produced a file nothing could open.
     */
    private val SUPPORTED = setOf("pmtiles")

    fun baseDir(context: Context): File {
        val external = context.getExternalFilesDir(null)
        // Falls back to internal storage only if external is genuinely absent,
        // which keeps the map working even though importing would not.
        val parent = external ?: context.filesDir
        return File(parent, "maps").apply { mkdirs() }
    }

    /** Archives currently installed, by file name. The tile cache is not one. */
    fun installedArchives(context: Context): List<String> =
        baseDir(context).listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in SUPPORTED }
            ?.map { it.name }
            .orEmpty()
            .sorted()

    /**
     * Copies an archive into the base directory.
     *
     * Copied rather than referenced in place: osmdroid opens archives by file
     * path, and a document URI handed over by the picker is not one — and would
     * stop resolving once the USB stick it came from is unplugged.
     */
    fun import(context: Context, uri: Uri): Result<String> = runCatching {
        val name = displayName(context, uri)
        require(name.substringAfterLast('.', "").lowercase() in SUPPORTED) {
            "unsupported: .${name.substringAfterLast('.', "")}"
        }
        val target = File(baseDir(context), name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("cannot read file")
        name
    }

    /**
     * The archive the map should render, or null when none is installed.
     *
     * PMTiles wins over MBTiles when both are present: it is the vector format,
     * so it covers far more ground per megabyte and is what the bundled style is
     * written against.
     */
    fun installedPmTiles(context: Context): File? =
        baseDir(context).listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in SUPPORTED }
            ?.minByOrNull { if (it.extension.lowercase() == "pmtiles") 0 else 1 }

    /**
     * Writes the bundled style out with its source resolved, and returns a URI
     * MapLibre can fetch.
     *
     * Both the map view and the region downloader need to name the same style,
     * and the downloader can only take a URL — an asset with an unresolved
     * placeholder is no use to it. Materialising the patched copy once gives
     * both a single file to point at.
     *
     * An installed archive wins over the remote build: it is already on the
     * device, so it costs nothing to read and works with no connection at all.
     */
    /**
     * Whether anything can be drawn: an archive on disk, or a remote build to
     * pull from. A downloaded region lives in MapLibre's own store rather than
     * as a file here, so the archive alone is not the test.
     */
    fun hasAnySource(
        context: Context,
        remotePmTilesUrl: String,
        tileUrlTemplate: String = ""
    ): Boolean =
        installedPmTiles(context) != null ||
            remotePmTilesUrl.isNotBlank() ||
            tileUrlTemplate.isNotBlank() ||
            // Downloaded tiles are a source in their own right, and the only one
            // that survives losing the connection.
            File(baseDir(context), "tiles").listFiles()?.any { it.isDirectory } == true

    fun resolvedStyleUri(
        context: Context,
        remotePmTilesUrl: String,
        tileUrlTemplate: String = "",
        tilted: Boolean = false,
        showPlaces: Boolean = false,
        localTileTemplate: String = "",
        dayMode: Boolean = false,
        // The Evoque dashboard's bronze/graphite look. Independent of
        // dayMode — it's a warm night palette, not a light one — so the two
        // are mutually exclusive rather than combined.
        warmPalette: Boolean = false
    ): String {
        val archive = installedPmTiles(context)
        // A tile template wins over everything: it is the only source the region
        // downloader can enumerate, so choosing it is choosing that feature.
        // Otherwise an installed archive beats the remote build, being local.
        val sourceJson = when {
            // Downloaded tiles win outright: having them is the whole point of
            // downloading them, and preferring the network would leave the map
            // as dependent on a connection as before.
            localTileTemplate.isNotBlank() ->
                // The declared maximum has to be the deepest level actually on
                // disk. Claiming fifteen when the download stopped at thirteen
                // makes the renderer ask for tiles that were never fetched, and
                // those areas come out blank instead of being drawn larger from
                // the level that does exist.
                """"tiles": ["$localTileTemplate"], "maxzoom": ${
                    localTileMaxZoom(context)
                }"""
            tileUrlTemplate.isNotBlank() ->
                """"tiles": ["${tileUrlTemplate.replace("\"", "\\\"")}"], "maxzoom": 15"""
            archive != null -> """"url": "pmtiles://file://${archive.absolutePath}""""
            else            -> """"url": "pmtiles://$remotePmTilesUrl""""
        }
        // Named for the palette it holds, and that matters beyond tidiness.
        // The widget re-applies a style when the URI changes and one file for
        // both modes meant the URI never did: switching between day and night
        // rewrote the file under a name the renderer had already loaded, so the
        // map kept the palette it started with until the launcher was restarted.
        val styleFile = File(
            baseDir(context),
            when {
                dayMode     -> "style-day.json"
                warmPalette -> "style-evoque.json"
                else        -> "style-night.json"
            }
        )
        val json = context.assets.open("map-style.json").bufferedReader().use { it.readText() }
            .replace("\"url\": \"__PMTILES_URL__\"", sourceJson)

        // Layer surgery is done on the parsed document rather than by patching
        // text: the flat and raised building layers are not interchangeable
        // strings, and a style that fails to parse renders as nothing at all.
        val withLayers = runCatching { withLayers(json, tilted, showPlaces) }.getOrDefault(json)
        // Recoloured after the layers are settled, so anything injected above is
        // caught by the same pass rather than needing its own light variant.
        val patched = when {
            dayMode     -> recolourForDay(withLayers)
            warmPalette -> recolourForEvoque(withLayers)
            else        -> withLayers
        }
        styleFile.writeText(patched)
        return "file://${styleFile.absolutePath}"
    }

    /**
     * Raises the buildings and adds points of interest, as asked for.
     *
     * Buildings are only extruded when the camera is tilted. Seen from directly
     * above, an extrusion is indistinguishable from the flat shape it replaces,
     * so drawing one would cost frames and change nothing — and frames are not
     * abundant on this hardware.
     */
    private fun withLayers(json: String, tilted: Boolean, showPlaces: Boolean): String {
        val root = JSONObject(json)
        val layers = root.getJSONArray("layers")
        val rebuilt = JSONArray()

        for (i in 0 until layers.length()) {
            val layer = layers.getJSONObject(i)
            if (tilted && layer.optString("id") == "buildings") {
                rebuilt.put(JSONObject(BUILDINGS_3D))
            } else {
                rebuilt.put(layer)
            }
        }

        if (showPlaces) {
            // Labels only, appended last so they sit above everything.
            //
            // There was a circle layer under them and it had to go. Circles carry
            // no collision detection while labels do, so at close range almost
            // every name was dropped for overlapping and the map filled with
            // orphaned dots — and a dot with no name says nothing at all.
            rebuilt.put(JSONObject(POI_LABELS))
        }

        root.put("layers", rebuilt)
        return root.toString()
    }

    /**
     * Heights come from the data where it has them and fall back to a storey or
     * two — a building drawn at zero height is a hole in the skyline, which
     * reads worse than a wrong but plausible guess.
     */
    private const val BUILDINGS_3D = """
        {"id": "buildings", "type": "fill-extrusion", "source": "protomaps",
         "source-layer": "buildings", "minzoom": 14,
         "paint": {
           "fill-extrusion-color": "#2b323d",
           "fill-extrusion-height": ["coalesce", ["get", "height"], 8],
           "fill-extrusion-base": ["coalesce", ["get", "min_height"], 0],
           "fill-extrusion-opacity": 0.92
         }}
    """

    private const val POI_LABELS = """
        {"id": "poi-labels", "type": "symbol", "source": "protomaps",
         "source-layer": "pois", "minzoom": 16,
         "filter": ["has", "name"],
         "layout": {
           "text-field": ["get", "name"],
           "text-padding": 6,
           "text-font": ["Noto Sans Regular"],
           "text-size": ["interpolate", ["linear"], ["zoom"], 16, 15, 18, 19, 20, 23],
           "text-anchor": "top",
           "text-offset": [0, 0.6],
           "text-max-width": 8
         },
         "paint": {
           "text-color": "#a8b2c0",
           "text-halo-color": "#12151a",
           "text-halo-width": 2.2
         }}
    """

    /** The deepest zoom directory present under the downloaded tiles. */
    fun localTileMaxZoom(context: Context): Int =
        File(baseDir(context), "tiles").listFiles()
            ?.mapNotNull { it.name.toIntOrNull() }
            ?.maxOrNull()
            ?: 15

    /**
     * Swaps the night palette for a daylight one.
     *
     * A second style file was the alternative and would have had to be kept in
     * step with this one by hand; every layer added to the dark map would have
     * needed remembering in the light one. Substituting the colours keeps a
     * single source and cannot drift.
     *
     * The ink and the paper trade places rather than simply inverting: the
     * land turns pale and the roads stay the darker mark on it, the way ink
     * sits on paper — not the lightest thing on the map, which is what made
     * them vanish into the earth under direct light.
     */
    private fun recolourForDay(json: String): String {
        var out = json
        DAY_PALETTE.forEach { (night, day) -> out = out.replace(night, day) }
        return out
    }

    private val DAY_PALETTE = listOf(
        "#12151a" to "#F6F4F1",  // background, and every label halo
        "#1a1e25" to "#EFEDE8",  // earth
        "#1e2530" to "#E6EADF",  // landuse
        "#16324a" to "#BFD5E6",  // water
        "#252b34" to "#DAD5C9",  // buildings
        "#2b323d" to "#DAD5C9",  // buildings, raised
        // Roads were near-white on a near-white earth — legible on a screen
        // in a dim room, gone under sun glare on the dash. Cool grey against
        // the warm paper tone carries the contrast a shared brightness alone
        // could not, and highways trade grey for a saturated amber so they
        // read at a glance the way they do on every other map.
        "#333b46" to "#C7CCD3",  // minor roads
        "#454f5d" to "#AEB6C0",  // medium roads
        "#5b6675" to "#98A2AF",  // major roads
        "#7d8899" to "#F3A94E",  // highways
        "#4a5260" to "#B8B2A5",  // boundaries
        "#9aa4b2" to "#5F5D66",  // road labels
        "#c3cbd6" to "#3A3940",  // place labels
        "#a8b2c0" to "#6B6A72"   // points of interest
    )

    /**
     * Swaps the night palette for the Evoque handoff's bronze/graphite one.
     *
     * Same substitution approach as [recolourForDay] and for the same
     * reason — one source style, recoloured, rather than a second file to
     * keep in step by hand. This one stays a *night* palette (dark ground,
     * light ink) rather than inverting like the day swap does; only the hue
     * shifts, from cool blue-grey to warm bronze/graphite. The highway tier
     * is recoloured to the exact bronze the handoff uses for the current
     * street, so an active route reads the same way the mock draws it.
     */
    private fun recolourForEvoque(json: String): String {
        var out = json
        EVOQUE_PALETTE.forEach { (night, evoque) -> out = out.replace(night, evoque) }
        return out
    }

    // The first attempt at this palette borrowed its hex values straight from
    // the handoff mock's decorative div colours — chosen there for a single
    // flat rectangle each, with its own border and shadow doing the work of
    // separating it from its neighbours. Laid over an actual map, with roads
    // and buildings and earth all touching, those colours turned out to sit
    // within a few RGB points of each other: minor roads (#333b46-derived)
    // barely lighter than the buildings around them, both barely lighter
    // than the earth under both. The whole map read as one dark mass with no
    // way to tell a street from a block. This version keeps the same warm
    // hue but spaces the tiers out in brightness on purpose — roads have to
    // clearly outshine the ground and buildings around them, the way they do
    // on every other map style, or the map is illustration rather than
    // information.
    // One more brightness notch over the whole ground/building/road stack
    // (background through major roads), on top of the contrast fix above —
    // the tiers stayed correctly separated but the map read as too dark
    // overall on the actual hardware. Highways/labels are already at full
    // brightness and untouched.
    //
    // Third pass, after on-road daylight testing: the first two passes only
    // fixed *relative* brightness between tiers, which is not what sun glare
    // cares about. A panel showing mostly near-black (the background was
    // #16130f, barely above RGB zero) has almost no light of its own to push
    // back against direct sun on the glass — the eye reads the reflection,
    // not the map, no matter how well the tiers above it are separated.
    // This raises the floor on every ground/building tier by a further
    // notch so the display actually has brightness to compete with, while
    // keeping the same bronze hue and the tier ordering from the pass above.
    //
    // Fourth pass: still too dark in direct sun. Pushed every ground/
    // building/road tier up again by roughly the same amount as the third
    // pass on top of it — same hue, same ordering, just another step
    // towards a panel that has real brightness to spend against the sun.
    //
    // Fifth pass: four small, similarly-sized steps in a row and still "way
    // too dark" each time means the step size itself was the mistake, not
    // the direction — nudging a touch further was never going to clear
    // that bar. This jumps the whole ground/building/road stack by roughly
    // 2-3x the size of any single earlier pass in one go, landing background
    // in mid-grey-brown territory rather than one more shade of dark bronze.
    // Same hue and tier ordering as every pass before it; highway/labels
    // still untouched and still the brightest things on the map.
    //
    // Sixth pass: that overshot into "too light". Raising every tier by the
    // same amount keeps the contrast *between* tiers but loses the feel of
    // a dark map, since the ground brightened right along with the roads.
    // Waze/Google's dark modes stay genuinely dark at the ground (roughly
    // #1a1a1a-#212121) and get their punch from a big jump specifically at
    // the roads, not from an overall wash of brightness. This pulled
    // background/earth/landuse/buildings back down toward dark and widened
    // the gap into the road tiers — right direction, but still guesswork on
    // exactly how dark and how big a gap.
    //
    // Seventh pass: stopped guessing and anchored to Google Maps' actual
    // "Night Mode" style — the most widely deployed dark map palette there
    // is (road background #242f3e, roads #38414e, highway #746855, water
    // #17263c in the original cool navy). Converted here by hue-rotating
    // each colour from its navy ~215° to this theme's bronze ~32° while
    // keeping its exact lightness and saturation, so the tier-to-tier
    // brightness relationships — how much darker the ground is than the
    // roads, how much further the highway jumps beyond that — are the ones
    // that palette actually ships with, just recoloured rather than
    // invented. Background lands at roughly 19% lightness (this theme's
    // ground had been as low as ~11%), roads step up through the high-20s
    // to mid-40s, and the existing bronze highway/label colours were left
    // alone since they already sit in the same warm family Google's own
    // khaki highway tier does.
    private val EVOQUE_PALETTE = listOf(
        "#12151a" to "#3a3024",  // background, and every label halo
        "#1a1e25" to "#423627",  // earth
        "#1e2530" to "#4a3c2c",  // landuse
        "#16324a" to "#1f2d38",  // water — kept a distinct cool hue rather than
                                  // another brown, so it still reads as water
        "#252b34" to "#544434",  // buildings
        "#2b323d" to "#5e4c3a",  // buildings, raised
        "#333b46" to "#6e5a42",  // minor roads
        "#454f5d" to "#80694c",  // medium roads
        "#5b6675" to "#957b58",  // major roads
        // Highways double as "the current street" in the handoff's active-
        // guidance screen, drawn in the bronze accent rather than a neutral
        // tone — so the tier that reads as "the road you're on" here is the
        // same bronze used everywhere else for that idea.
        "#7d8899" to "#c2a878",  // highways
        "#4a5260" to "#594a39",  // boundaries
        "#9aa4b2" to "#cabfa8",  // road labels
        "#c3cbd6" to "#e4d7bd",  // place labels
        "#a8b2c0" to "#b3a58c"   // points of interest
    )

    fun remove(context: Context, name: String): Boolean =
        File(baseDir(context), name).takeIf { it.isFile }?.delete() ?: false

    private fun displayName(context: Context, uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
            }
        }.getOrNull()
        return (fromProvider ?: uri.lastPathSegment ?: "map.mbtiles")
            .substringAfterLast('/')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
    }
}
