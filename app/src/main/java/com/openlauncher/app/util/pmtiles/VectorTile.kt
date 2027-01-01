package com.openlauncher.app.util.pmtiles

/**
 * Minimal Mapbox Vector Tile (MVT) decoder: only pulls out named
 * line/point geometry from specific layers, by direct protobuf
 * wire-format parsing — field numbers and the geometry-command encoding
 * below are ported from the public spec
 * (github.com/mapbox/vector-tile-spec, 2.1/vector_tile.proto), fetched and
 * checked directly rather than recalled from memory, for the same reason
 * [PmTilesArchive] ports rather than reconstructs its binary format.
 *
 * Deliberately narrow: no polygon support (nothing here routes or
 * searches through building/landuse polygons), no non-string property
 * values (only `name`, always a string, is read), no layers beyond the
 * caller's `wantedLayers`.
 */
object VectorTile {

    data class Feature(
        val name: String?,
        /** Tile-local coordinates (0..extent), one list of points per line/ring. */
        val parts: List<List<IntArray>>
    )

    data class Layer(val name: String, val extent: Int, val features: List<Feature>)

    fun decode(bytes: ByteArray, wantedLayers: Set<String>): List<Layer> {
        val r = Reader(bytes)
        val layers = ArrayList<Layer>()
        while (r.pos < bytes.size) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            if (field == 3 && wireType == 2) {
                val len = r.readVarint().toInt()
                val end = r.pos + len
                val layer = decodeLayer(bytes, r.pos, end)
                r.pos = end
                if (layer != null && wantedLayers.contains(layer.name)) layers.add(layer)
            } else {
                r.skipField(wireType)
            }
        }
        return layers
    }

    private class RawFeature(val tags: List<Long>, val geometry: List<Long>)

    private fun decodeLayer(bytes: ByteArray, start: Int, end: Int): Layer? {
        val r = Reader(bytes, start)
        var name: String? = null
        var extent = 4096
        val keys = ArrayList<String>()
        val values = ArrayList<String?>()
        val rawFeatures = ArrayList<RawFeature>()

        while (r.pos < end) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            when {
                field == 1 && wireType == 2 -> name = r.readString()
                field == 2 && wireType == 2 -> {
                    val len = r.readVarint().toInt()
                    val fEnd = r.pos + len
                    rawFeatures.add(decodeFeature(bytes, r.pos, fEnd))
                    r.pos = fEnd
                }
                field == 3 && wireType == 2 -> keys.add(r.readString())
                field == 4 && wireType == 2 -> {
                    val len = r.readVarint().toInt()
                    val vEnd = r.pos + len
                    values.add(decodeValueString(bytes, r.pos, vEnd))
                    r.pos = vEnd
                }
                field == 5 -> extent = r.readVarint().toInt()
                else -> r.skipField(wireType)
            }
        }
        val layerName = name ?: return null

        val features = rawFeatures.map { raw ->
            var featureName: String? = null
            var i = 0
            while (i + 1 < raw.tags.size) {
                val keyName = keys.getOrNull(raw.tags[i].toInt())
                val value = values.getOrNull(raw.tags[i + 1].toInt())
                if (keyName == "name") featureName = value
                i += 2
            }
            Feature(featureName, decodeGeometry(raw.geometry))
        }
        return Layer(layerName, extent, features)
    }

    private fun decodeFeature(bytes: ByteArray, start: Int, end: Int): RawFeature {
        val r = Reader(bytes, start)
        var tags: List<Long> = emptyList()
        var geometry: List<Long> = emptyList()
        while (r.pos < end) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            when {
                field == 2 && wireType == 2 -> { val len = r.readVarint().toInt(); tags = r.readPackedVarints(len) }
                field == 4 && wireType == 2 -> { val len = r.readVarint().toInt(); geometry = r.readPackedVarints(len) }
                else -> r.skipField(wireType)
            }
        }
        return RawFeature(tags, geometry)
    }

    private fun decodeValueString(bytes: ByteArray, start: Int, end: Int): String? {
        val r = Reader(bytes, start)
        var result: String? = null
        while (r.pos < end) {
            val tag = r.readVarint()
            val field = (tag ushr 3).toInt()
            val wireType = (tag and 0x7L).toInt()
            if (field == 1 && wireType == 2) result = r.readString() else r.skipField(wireType)
        }
        return result
    }

    /**
     * MVT geometry commands: each command integer packs `(id & 0x7) |
     * (count << 3)` — id 1=MoveTo (starts a new part), 2=LineTo, 7=ClosePath
     * (polygon-only, no params, ignored here). MoveTo/LineTo are each
     * followed by `count` zigzag-delta-encoded (dx, dy) pairs, accumulated
     * from (0,0) at the start of the feature.
     */
    private fun decodeGeometry(commands: List<Long>): List<List<IntArray>> {
        val parts = ArrayList<List<IntArray>>()
        var current = ArrayList<IntArray>()
        var x = 0
        var y = 0
        var i = 0
        while (i < commands.size) {
            val cmdInt = commands[i].toInt(); i++
            val id = cmdInt and 0x7
            val count = cmdInt ushr 3
            when (id) {
                1 -> {
                    if (current.isNotEmpty()) { parts.add(current); current = ArrayList() }
                    repeat(count) {
                        if (i + 1 >= commands.size) return@repeat
                        x += zigzag(commands[i]); i++
                        y += zigzag(commands[i]); i++
                        current.add(intArrayOf(x, y))
                    }
                }
                2 -> repeat(count) {
                    if (i + 1 >= commands.size) return@repeat
                    x += zigzag(commands[i]); i++
                    y += zigzag(commands[i]); i++
                    current.add(intArrayOf(x, y))
                }
                7 -> { /* ClosePath: polygon-only, nothing to accumulate */ }
                else -> i = commands.size // unrecognised command — stop rather than misreading further
            }
        }
        if (current.isNotEmpty()) parts.add(current)
        return parts
    }

    private fun zigzag(v: Long): Int {
        val n = v.toInt()
        return (n ushr 1) xor -(n and 1)
    }

    private class Reader(val buf: ByteArray, var pos: Int = 0) {
        fun readVarint(): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = buf[pos++].toInt() and 0xFF
                result = result or ((b.toLong() and 0x7F) shl shift)
                if (b < 0x80) return result
                shift += 7
            }
        }

        fun readString(): String {
            val len = readVarint().toInt()
            val s = String(buf, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        fun readPackedVarints(byteLen: Int): List<Long> {
            val end = pos + byteLen
            val list = ArrayList<Long>()
            while (pos < end) list.add(readVarint())
            return list
        }

        fun skipField(wireType: Int) {
            when (wireType) {
                0 -> readVarint()
                1 -> pos += 8
                2 -> pos += readVarint().toInt()
                5 -> pos += 4
            }
        }
    }
}
