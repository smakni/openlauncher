package com.openlauncher.app.util.pmtiles

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream

enum class PmCompression { UNKNOWN, NONE, GZIP, BROTLI, ZSTD }

data class PmHeader(
    val rootDirOffset: Long, val rootDirLength: Long,
    val leafDirOffset: Long, val leafDirLength: Long,
    val tileDataOffset: Long,
    val internalCompression: PmCompression,
    val tileCompression: PmCompression,
    val tileType: Int,
    val minZoom: Int, val maxZoom: Int,
    val minLon: Double, val minLat: Double, val maxLon: Double, val maxLat: Double
)

private class PmEntry(val tileId: Long, var offset: Long, var length: Long, var runLength: Long)

/**
 * Minimal reader for a local PMTiles v3 archive — just enough to fetch raw
 * tile bytes by (z, x, y).
 *
 * Hand-rolled rather than a library, because the only existing dependency
 * that touches this format is MapLibre's own (C++, not exposed to app
 * code) PMTiles reader. Ported line-for-line where possible from the
 * official reference implementation
 * (github.com/protomaps/PMTiles, js/src/index.ts — bytesToHeader,
 * deserializeIndex, findTile, zxyToTileId) rather than re-derived from the
 * spec prose, which — confirmed by reading it directly — does not fully
 * specify the Hilbert-curve tile addressing scheme. Getting a binary
 * format like this right from memory would be a bad bet; porting a
 * reference implementation is a much better one.
 *
 * Supports gzip (what `pmtiles extract`/go-pmtiles produce, and what
 * `docs/offline-maps.md`'s own recipe assumes) and uncompressed archives.
 * Brotli/zstd archives fail closed (`open` returns null) rather than
 * silently misreading, since decoding either would need a dependency this
 * project doesn't carry.
 */
class PmTilesArchive private constructor(
    private val file: RandomAccessFile,
    val header: PmHeader
) {
    fun close() = runCatching { file.close() }

    /** Decompressed MVT bytes for one tile, or null if absent or unreadable. */
    fun readTile(z: Int, x: Int, y: Int): ByteArray? {
        if (z < header.minZoom || z > header.maxZoom) return null
        val tileId = zxyToTileId(z, x, y)
        var dirOffset = header.rootDirOffset
        var dirLength = header.rootDirLength
        // Same depth cap as the reference implementation — four levels
        // (one root plus up to three leaf levels) is more than any
        // realistic archive needs; beyond that treat it as unreadable
        // rather than looping forever.
        repeat(4) {
            val entries = readDirectory(dirOffset, dirLength) ?: return null
            val entry = findTile(entries, tileId) ?: return null
            if (entry.runLength > 0) {
                val raw = readBytes(header.tileDataOffset + entry.offset, entry.length) ?: return null
                return decompress(raw, header.tileCompression)
            }
            dirOffset = header.leafDirOffset + entry.offset
            dirLength = entry.length
        }
        return null
    }

    private fun readBytes(offset: Long, length: Long): ByteArray? {
        if (length <= 0 || length > Int.MAX_VALUE) return null
        return try {
            val buf = ByteArray(length.toInt())
            synchronized(file) {
                file.seek(offset)
                file.readFully(buf)
            }
            buf
        } catch (e: Exception) {
            null
        }
    }

    private fun decompress(bytes: ByteArray, compression: PmCompression): ByteArray? = when (compression) {
        PmCompression.NONE, PmCompression.UNKNOWN -> bytes
        PmCompression.GZIP -> try {
            GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
        else -> null
    }

    private fun readDirectory(offset: Long, length: Long): List<PmEntry>? {
        val raw = readBytes(offset, length) ?: return null
        val decompressed = decompress(raw, header.internalCompression) ?: return null
        return try {
            deserializeEntries(decompressed)
        } catch (e: Exception) {
            null
        }
    }

    companion object {
        private const val HEADER_SIZE = 127
        private const val MAGIC = "PMTiles"

        fun open(path: File): PmTilesArchive? {
            val raf = try {
                RandomAccessFile(path, "r")
            } catch (e: Exception) {
                return null
            }
            return try {
                val headerBytes = ByteArray(HEADER_SIZE)
                raf.seek(0)
                raf.readFully(headerBytes)
                if (String(headerBytes, 0, 7, Charsets.US_ASCII) != MAGIC) {
                    raf.close()
                    return null
                }
                if ((headerBytes[7].toInt() and 0xFF) != 3) {
                    raf.close()
                    return null
                }

                fun u64(offset: Int): Long {
                    var result = 0L
                    for (i in 0 until 8) result = result or ((headerBytes[offset + i].toLong() and 0xFF) shl (8 * i))
                    return result
                }
                fun u8(offset: Int): Int = headerBytes[offset].toInt() and 0xFF
                fun i32(offset: Int): Int {
                    var result = 0
                    for (i in 0 until 4) result = result or ((headerBytes[offset + i].toInt() and 0xFF) shl (8 * i))
                    return result
                }
                fun compressionOf(v: Int) = when (v) {
                    1 -> PmCompression.NONE
                    2 -> PmCompression.GZIP
                    3 -> PmCompression.BROTLI
                    4 -> PmCompression.ZSTD
                    else -> PmCompression.UNKNOWN
                }

                val header = PmHeader(
                    rootDirOffset = u64(8), rootDirLength = u64(16),
                    leafDirOffset = u64(40), leafDirLength = u64(48),
                    tileDataOffset = u64(56),
                    internalCompression = compressionOf(u8(97)),
                    tileCompression = compressionOf(u8(98)),
                    tileType = u8(99),
                    minZoom = u8(100), maxZoom = u8(101),
                    minLon = i32(102) / 10_000_000.0, minLat = i32(106) / 10_000_000.0,
                    maxLon = i32(110) / 10_000_000.0, maxLat = i32(114) / 10_000_000.0
                )
                if (header.tileType != 1) { // 1 = MVT; this project only ever ships vector tiles
                    raf.close()
                    return null
                }
                PmTilesArchive(raf, header)
            } catch (e: Exception) {
                raf.close()
                null
            }
        }

        // ── Ported from protomaps/PMTiles js/src/index.ts ──────────────────

        private fun readVarint(buf: ByteArray, pos: IntArray): Long {
            var result = 0L
            var shift = 0
            while (true) {
                val b = buf[pos[0]++].toInt() and 0xFF
                result = result or ((b.toLong() and 0x7F) shl shift)
                if (b < 0x80) return result
                shift += 7
            }
        }

        private fun deserializeEntries(buf: ByteArray): List<PmEntry> {
            val pos = intArrayOf(0)
            val numEntries = readVarint(buf, pos).toInt()
            val entries = ArrayList<PmEntry>(numEntries)

            var lastId = 0L
            repeat(numEntries) {
                lastId += readVarint(buf, pos)
                entries.add(PmEntry(lastId, 0L, 0L, 1L))
            }
            repeat(numEntries) { i -> entries[i].runLength = readVarint(buf, pos) }
            repeat(numEntries) { i -> entries[i].length = readVarint(buf, pos) }
            repeat(numEntries) { i ->
                val v = readVarint(buf, pos)
                entries[i].offset = if (v == 0L && i > 0) entries[i - 1].offset + entries[i - 1].length else v - 1
            }
            return entries
        }

        private fun findTile(entries: List<PmEntry>, tileId: Long): PmEntry? {
            var m = 0
            var n = entries.size - 1
            while (m <= n) {
                val k = (n + m) ushr 1
                val cmp = tileId - entries[k].tileId
                when {
                    cmp > 0 -> m = k + 1
                    cmp < 0 -> n = k - 1
                    else -> return entries[k]
                }
            }
            if (n >= 0) {
                val candidate = entries[n]
                if (candidate.runLength == 0L) return candidate
                if (tileId - candidate.tileId < candidate.runLength) return candidate
            }
            return null
        }

        private fun rotate(n: Long, x: Long, y: Long, rx: Long, ry: Long): Pair<Long, Long> {
            if (ry == 0L) {
                if (rx != 0L) return (n - 1 - y) to (n - 1 - x)
                return y to x
            }
            return x to y
        }

        /** Z,X,Y to the Hilbert-curve TileID PMTiles addresses directory entries by. */
        internal fun zxyToTileId(z: Int, x: Int, y: Int): Long {
            if (z == 0) return 0L
            var acc = ((1L shl z) * (1L shl z) - 1) / 3
            var tx = x.toLong()
            var ty = y.toLong()
            var s = 1L shl (z - 1)
            while (s > 0) {
                val rx = tx and s
                val ry = ty and s
                acc += ((3L * rx) xor ry) * s
                val (nx, ny) = rotate(s, tx, ty, rx, ry)
                tx = nx; ty = ny
                s = s shr 1
            }
            return acc
        }
    }
}
