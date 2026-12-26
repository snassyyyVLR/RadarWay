package com.radarway.app.core

import java.io.Reader
import java.util.Arrays

/** Traffic density bucket of a road segment, used for the map colours. */
enum class TrafficLevel { FREE, SLOW, JAM, CLOSED }

/** One road segment of the shared TomTom flow sheet, with its density bucket. */
data class TrafficSegment(
    val points: List<LatLon>,
    val level: TrafficLevel,
    /** Relative speed (current / free-flow, 0..1) when known. */
    val relative: Double?
)

/**
 * Compact in-memory form of the shared TomTom flow sheet.
 *
 * The France-wide sheet holds ~175 000 segments / ~1.1 M points (~29 MB of JSON). Building it as a
 * JSON DOM (org.json) takes several hundred MB of objects, which does not fit an Android heap, so
 * [TrafficSheet.parseSheetData] scans the text once into flat primitive arrays (≈ 20 MB for the
 * whole country). A segment becomes a [TrafficSegment] only when [near] selects it for drawing.
 */
class TrafficData internal constructor(
    /** `generated_at` of the sheet (epoch seconds), 0 when absent. */
    val generatedAt: Long,
    private val lats: DoubleArray,
    private val lons: DoubleArray,
    /** Point range of segment `i`: `offsets[i] until offsets[i + 1]`. Size = segmentCount + 1. */
    private val offsets: IntArray,
    /** [TrafficLevel] ordinal per segment. */
    private val levels: ByteArray,
    /** Relative speed per segment; NaN when unknown. */
    private val relatives: DoubleArray
) {
    val segmentCount: Int get() = offsets.size - 1
    val pointCount: Int get() = lats.size

    /** Materialises segment [index] (points in travel order). */
    fun segment(index: Int): TrafficSegment {
        val from = offsets[index]
        val to = offsets[index + 1]
        val points = ArrayList<LatLon>(to - from)
        for (k in from until to) points += LatLon(lats[k], lons[k])
        val rel = relatives[index]
        return TrafficSegment(
            points = points,
            level = TrafficLevel.entries[levels[index].toInt()],
            relative = if (rel.isFinite()) rel else null
        )
    }

    /** Latitude of the vertex the sheet's midpoint rule uses for segment [index]. */
    internal fun midpointLat(index: Int): Double {
        val from = offsets[index]
        return lats[from + (offsets[index + 1] - from) / 2]
    }

    /** Longitude of the vertex the sheet's midpoint rule uses for segment [index]. */
    internal fun midpointLon(index: Int): Double {
        val from = offsets[index]
        return lons[from + (offsets[index + 1] - from) / 2]
    }

    /**
     * Segments whose midpoint lies within [radiusMeters] of [center], nearest first, at most
     * [limit] (keeps the map layer light). Empty when [limit] ≤ 0 or [center] is not finite.
     */
    fun near(center: LatLon, radiusMeters: Double, limit: Int = 1_500): List<TrafficSegment> =
        TrafficSheet.near(this, center, radiusMeters, limit)

    companion object {
        /** Empty sheet (parse failure / nothing downloaded yet). */
        val EMPTY = TrafficData(0L, DoubleArray(0), DoubleArray(0), intArrayOf(0), ByteArray(0), DoubleArray(0))
    }
}

/**
 * Pure parsing / bucketing / filtering of the shared TomTom traffic flow sheet
 * (`sheet.json.gz` written by `tools/traffic/tomtom_sheet.py`: `{"generated_at":…,
 * "segments":[{"c":"motorway","r":0.62,"v":"…","x":0,"p":[[lat,lon],…]},…]}`).
 *
 * [parseSheetData] is a single-pass scanner (no JSON DOM, no per-point objects), usable both from
 * a [String] and from a [Reader] so the decompressed sheet never has to be held as one huge
 * string on the device.
 */
object TrafficSheet {
    /** Relative speed at or above this is free-flowing (green). */
    const val FREE_AT: Double = 0.7
    /** Relative speed at or above this is slow (orange); below it is a jam (red). */
    const val SLOW_AT: Double = 0.4

    /** Bucket of a segment: closures are [TrafficLevel.CLOSED]; else by relative speed (free ≥ 0.7, slow ≥ 0.4, jam below); unknown → [TrafficLevel.FREE]. */
    fun levelFor(relative: Double?, closed: Boolean): TrafficLevel = when {
        closed -> TrafficLevel.CLOSED
        relative == null || !relative.isFinite() -> TrafficLevel.FREE
        relative >= FREE_AT -> TrafficLevel.FREE
        relative >= SLOW_AT -> TrafficLevel.SLOW
        else -> TrafficLevel.JAM
    }

    /** Wire code of a level for the map layer property: "free" / "slow" / "jam" / "closed". */
    fun levelCode(level: TrafficLevel): String = level.name.lowercase()

    /**
     * Parses the sheet JSON into a [TrafficData] (never throws: bad JSON → [TrafficData.EMPTY];
     * malformed entries skipped; a segment needs ≥ 2 valid points). `x` truthy → closed; `r`
     * non-finite → null. Keys may come in any order; unknown keys and extra values are skipped.
     */
    fun parseSheetData(json: String): TrafficData = Scanner(StringCursor(json)).parse()

    /** Same as [parseSheetData(String)], reading the JSON text from [reader] (not closed). */
    fun parseSheetData(reader: Reader): TrafficData = Scanner(ReaderCursor(reader)).parse()

    /**
     * Parses the sheet JSON into segments (never throws: bad JSON → empty; malformed entries
     * skipped; a segment needs ≥ 2 valid points). `x` truthy → closed; `r` non-finite → null.
     */
    fun parseSheet(json: String): List<TrafficSegment> {
        val data = parseSheetData(json)
        val out = ArrayList<TrafficSegment>(data.segmentCount)
        for (i in 0 until data.segmentCount) out += data.segment(i)
        return out
    }

    /**
     * Keeps the segments whose midpoint is within [radiusMeters] of [center], nearest first, at
     * most [limit] (keeps the map layer light). Empty when [limit] ≤ 0 or [center] is not finite.
     */
    fun near(
        segments: List<TrafficSegment>,
        center: LatLon,
        radiusMeters: Double,
        limit: Int = 1_500
    ): List<TrafficSegment> {
        if (limit <= 0 || !center.lat.isFinite() || !center.lon.isFinite() || !radiusMeters.isFinite()) {
            return emptyList()
        }
        val scored = ArrayList<Pair<TrafficSegment, Double>>()
        for (segment in segments) {
            val mid = segment.points[segment.points.size / 2]
            val d = Geo.distanceMeters(center, mid)
            if (d.isFinite() && d <= radiusMeters) scored += segment to d
        }
        scored.sortBy { it.second }
        return scored.take(limit).map { it.first }
    }

    /**
     * Same selection over [data] without allocating a [TrafficSegment] for segments that are not
     * drawn: one scan for the midpoint distances, then the nearest [limit] are materialised.
     */
    fun near(
        data: TrafficData,
        center: LatLon,
        radiusMeters: Double,
        limit: Int = 1_500
    ): List<TrafficSegment> {
        if (limit <= 0 || !center.lat.isFinite() || !center.lon.isFinite() || !radiusMeters.isFinite()) {
            return emptyList()
        }
        val n = data.segmentCount
        if (n == 0) return emptyList()
        // Pack (distance bits << 21) | segmentIndex: positive float bits sort like the float, and
        // the sheet holds far fewer than 2^21 segments. Sorting a LongArray allocates nothing.
        var packed = LongArray(minOf(n, maxOf(limit, 64)))
        var count = 0
        for (i in 0 until n) {
            val d = Geo.distanceMeters(center, LatLon(data.midpointLat(i), data.midpointLon(i)))
            if (!d.isFinite() || d > radiusMeters) continue
            if (count == packed.size) packed = packed.copyOf(packed.size * 2)
            packed[count++] = (java.lang.Float.floatToIntBits(d.toFloat()).toLong() shl 21) or i.toLong()
        }
        if (count == 0) return emptyList()
        Arrays.sort(packed, 0, count)
        val take = minOf(count, limit)
        val out = ArrayList<TrafficSegment>(take)
        for (j in 0 until take) out += data.segment((packed[j] and INDEX_MASK).toInt())
        return out
    }

    private const val INDEX_MASK = 0x1FFFFFL

    // -----------------------------------------------------------------------------------------
    // Streaming scanner: one pass over the characters, no intermediate JSON objects.
    // -----------------------------------------------------------------------------------------

    private const val KEY_OTHER = 0
    private const val KEY_R = 1
    private const val KEY_X = 2
    private const val KEY_P = 3
    private const val KEY_GENERATED_AT = 4
    private const val KEY_SEGMENTS = 5

    private val POW10 = doubleArrayOf(
        1.0, 1e1, 1e2, 1e3, 1e4, 1e5, 1e6, 1e7, 1e8, 1e9, 1e10, 1e11,
        1e12, 1e13, 1e14, 1e15, 1e16, 1e17, 1e18, 1e19, 1e20, 1e21, 1e22
    )

    internal interface CharCursor {
        fun peek(): Int
        fun next(): Int
    }

    internal class StringCursor(private val text: CharSequence) : CharCursor {
        private var pos = 0
        override fun peek(): Int = if (pos < text.length) text[pos].code else -1
        override fun next(): Int = if (pos < text.length) text[pos++].code else -1
    }

    internal class ReaderCursor(private val reader: Reader) : CharCursor {
        private val buf = CharArray(1 shl 15)
        private var pos = 0
        private var len = 0

        private fun ensure(): Boolean {
            if (pos < len) return true
            if (len < 0) return false
            len = reader.read(buf)
            pos = 0
            if (len <= 0) {
                len = -1
                return false
            }
            return true
        }

        override fun peek(): Int = if (ensure()) buf[pos].code else -1
        override fun next(): Int = if (ensure()) buf[pos++].code else -1
    }

    private class Scanner(private val c: CharCursor) {
        // Growable flat storage: points, then one (level, relative, endOffset) slot per segment.
        private var lats = DoubleArray(4096)
        private var lons = DoubleArray(4096)
        private var pointCount = 0
        // offsets always has one slot more than levels/relatives: offsets[segCount] is the end of
        // the last segment, so growth is keyed on the segment arrays.
        private var offsets = IntArray(513).also { it[0] = 0 }
        private var levels = ByteArray(512)
        private var relatives = DoubleArray(512)
        private var segCount = 0

        private val keyBuf = CharArray(16)
        private var keyLen = 0
        private var pairLat = Double.NaN
        private var pairLon = Double.NaN
        private var pairSlot = 0

        fun parse(): TrafficData {
            var generatedAt = 0L
            skipWs()
            if (c.peek() != '{'.code) return TrafficData.EMPTY
            c.next()
            while (true) {
                skipWs()
                val ch = c.peek()
                if (ch == -1) break
                if (ch == '}'.code) {
                    c.next()
                    break
                }
                if (ch == ','.code) {
                    c.next()
                    continue
                }
                val key = readKeyCode()
                if (key < 0) break
                skipWs()
                if (c.peek() != ':'.code) break
                c.next()
                skipWs()
                when (key) {
                    KEY_GENERATED_AT -> {
                        val v = readNumberOrNull()
                        if (v != null && v.isFinite()) generatedAt = v.toLong() else skipValue()
                    }
                    KEY_SEGMENTS -> {
                        if (c.peek() == '['.code) {
                            c.next()
                            readSegments()
                        } else {
                            skipValue()
                        }
                    }
                    else -> skipValue()
                }
            }
            return build(generatedAt)
        }

        private fun readSegments() {
            while (true) {
                skipWs()
                val ch = c.peek()
                if (ch == -1) return
                if (ch == ']'.code) {
                    c.next()
                    return
                }
                if (ch == ','.code) {
                    c.next()
                    continue
                }
                if (ch == '{'.code) {
                    c.next()
                    readSegment()
                } else {
                    skipValue()
                }
            }
        }

        private fun readSegment() {
            val startPoint = pointCount
            var relative = Double.NaN
            var closed = false
            while (true) {
                skipWs()
                val ch = c.peek()
                if (ch == -1) break
                if (ch == '}'.code) {
                    c.next()
                    break
                }
                if (ch == ','.code) {
                    c.next()
                    continue
                }
                val key = readKeyCode()
                if (key < 0) break
                skipWs()
                if (c.peek() != ':'.code) break
                c.next()
                skipWs()
                when (key) {
                    KEY_R -> {
                        val v = readNumberOrNull()
                        if (v != null) relative = v else skipValue()
                    }
                    KEY_X -> {
                        val t = c.peek()
                        if (t == 't'.code) {
                            closed = true
                            skipValue()
                        } else if (t == 'f'.code) {
                            closed = false
                            skipValue()
                        } else {
                            val v = readNumberOrNull()
                            if (v != null) closed = v != 0.0 else skipValue()
                        }
                    }
                    KEY_P -> {
                        if (c.peek() == '['.code) {
                            c.next()
                            readPoints()
                        } else {
                            skipValue()
                        }
                    }
                    else -> skipValue()
                }
            }
            if (pointCount - startPoint < 2) {
                pointCount = startPoint
            } else {
                addSegment(levelFor(relative, closed).ordinal, relative)
            }
        }

        private fun readPoints() {
            while (true) {
                skipWs()
                val ch = c.peek()
                if (ch == -1) return
                if (ch == ']'.code) {
                    c.next()
                    return
                }
                if (ch == ','.code) {
                    c.next()
                    continue
                }
                if (ch == '['.code) {
                    c.next()
                    readPair()
                    val la = pairLat
                    val lo = pairLon
                    if (la.isFinite() && lo.isFinite() && la in -90.0..90.0 && lo in -180.0..180.0) {
                        addPoint(la, lo)
                    }
                } else {
                    skipValue()
                }
            }
        }

        /** Reads one `[lat, lon, …]` pair body after its opening `[`; extra values are skipped. */
        private fun readPair() {
            pairLat = Double.NaN
            pairLon = Double.NaN
            pairSlot = 0
            while (true) {
                skipWs()
                val ch = c.peek()
                if (ch == -1) return
                if (ch == ']'.code) {
                    c.next()
                    return
                }
                if (ch == ','.code) {
                    c.next()
                    continue
                }
                val num = readNumberOrNull()
                if (num != null) {
                    if (pairSlot == 0) pairLat = num else if (pairSlot == 1) pairLon = num
                } else {
                    skipValue()
                }
                pairSlot++
            }
        }

        // ---- low-level JSON tokens ---------------------------------------------------------

        private fun isWs(ch: Int): Boolean =
            ch == ' '.code || ch == '\n'.code || ch == '\r'.code || ch == '\t'.code

        private fun skipWs() {
            while (true) {
                val ch = c.peek()
                if (ch == -1 || !isWs(ch)) return
                c.next()
            }
        }

        /** Skips one JSON value of any type (string, object, array, number, literal). */
        private fun skipValue() {
            skipWs()
            when (c.peek()) {
                -1 -> return
                '"'.code -> skipString()
                '{'.code -> {
                    c.next()
                    while (true) {
                        skipWs()
                        val ch = c.peek()
                        if (ch == -1) return
                        if (ch == '}'.code) {
                            c.next()
                            return
                        }
                        if (ch == ','.code || ch == ':'.code) {
                            c.next()
                            continue
                        }
                        if (ch == '"'.code) skipString() else skipValue()
                    }
                }
                '['.code -> {
                    c.next()
                    while (true) {
                        skipWs()
                        val ch = c.peek()
                        if (ch == -1) return
                        if (ch == ']'.code) {
                            c.next()
                            return
                        }
                        if (ch == ','.code) {
                            c.next()
                            continue
                        }
                        skipValue()
                    }
                }
                else -> while (true) {
                    val ch = c.peek()
                    if (ch == -1 || ch == ','.code || ch == ']'.code || ch == '}'.code || isWs(ch)) return
                    c.next()
                }
            }
        }

        private fun skipString() {
            if (c.peek() != '"'.code) return
            c.next()
            while (true) {
                val ch = c.next()
                if (ch == -1) return
                if (ch == '\\'.code) {
                    if (c.next() == -1) return
                } else if (ch == '"'.code) {
                    return
                }
            }
        }

        /**
         * Reads a quoted key into the reusable buffer and maps it to a KEY_* code (-1 = not a
         * quoted string / EOF). No allocation in the hot loop.
         */
        private fun readKeyCode(): Int {
            skipWs()
            if (c.peek() != '"'.code) return -1
            c.next()
            keyLen = 0
            while (true) {
                val ch = c.next()
                if (ch == -1) return -1
                if (ch == '"'.code) break
                if (ch == '\\'.code) {
                    if (c.next() == -1) return -1
                    keyLen = -1
                } else if (keyLen >= 0) {
                    if (keyLen < keyBuf.size) keyBuf[keyLen++] = ch.toChar() else keyLen = -1
                }
            }
            return when {
                keyEquals("r") -> KEY_R
                keyEquals("x") -> KEY_X
                keyEquals("p") -> KEY_P
                keyEquals("generated_at") -> KEY_GENERATED_AT
                keyEquals("segments") -> KEY_SEGMENTS
                else -> KEY_OTHER
            }
        }

        private fun keyEquals(literal: String): Boolean {
            if (keyLen != literal.length) return false
            for (i in 0 until keyLen) if (keyBuf[i] != literal[i]) return false
            return true
        }

        /** Reads a JSON number, or returns null without consuming when the next token is not one. */
        private fun readNumberOrNull(): Double? {
            skipWs()
            var ch = c.peek()
            if (ch == -1) return null
            val startsNumber = ch == '-'.code || ch == '+'.code || ch == '.'.code || (ch in '0'.code..'9'.code)
            if (!startsNumber) return null
            var negative = false
            if (ch == '-'.code) {
                negative = true
                c.next()
                ch = c.peek()
            } else if (ch == '+'.code) {
                c.next()
                ch = c.peek()
            }
            var mantissa = 0.0
            var digits = 0
            while (ch in '0'.code..'9'.code) {
                mantissa = mantissa * 10.0 + (ch - '0'.code)
                digits++
                c.next()
                ch = c.peek()
            }
            var decimals = 0
            if (ch == '.'.code) {
                c.next()
                ch = c.peek()
                while (ch in '0'.code..'9'.code) {
                    mantissa = mantissa * 10.0 + (ch - '0'.code)
                    digits++
                    decimals++
                    c.next()
                    ch = c.peek()
                }
            }
            var exponent = 0
            if (ch == 'e'.code || ch == 'E'.code) {
                c.next()
                ch = c.peek()
                var expNegative = false
                if (ch == '-'.code) {
                    expNegative = true
                    c.next()
                    ch = c.peek()
                } else if (ch == '+'.code) {
                    c.next()
                    ch = c.peek()
                }
                var expDigits = 0
                while (ch in '0'.code..'9'.code) {
                    if (exponent < 1_000_000) exponent = exponent * 10 + (ch - '0'.code)
                    expDigits++
                    c.next()
                    ch = c.peek()
                }
                if (expDigits == 0) exponent = Integer.MIN_VALUE
                if (expNegative) exponent = -exponent
            }
            if (digits == 0) return null
            var value = if (decimals <= 22) mantissa / POW10[decimals] else mantissa / Math.pow(10.0, decimals.toDouble())
            if (exponent != 0 && exponent != Integer.MIN_VALUE) {
                value *= Math.pow(10.0, exponent.toDouble())
            }
            return if (negative) -value else value
        }

        // ---- flat storage ------------------------------------------------------------------

        private fun addPoint(lat: Double, lon: Double) {
            if (pointCount == lats.size) {
                lats = lats.copyOf(lats.size * 2)
                lons = lons.copyOf(lons.size * 2)
            }
            lats[pointCount] = lat
            lons[pointCount] = lon
            pointCount++
        }

        private fun addSegment(levelOrdinal: Int, relative: Double) {
            if (segCount == levels.size) {
                val newSize = levels.size * 2
                levels = levels.copyOf(newSize)
                relatives = relatives.copyOf(newSize)
                offsets = offsets.copyOf(newSize + 1)
            }
            levels[segCount] = levelOrdinal.toByte()
            relatives[segCount] = relative
            segCount++
            offsets[segCount] = pointCount
        }

        private fun build(generatedAt: Long): TrafficData {
            if (segCount == 0) return TrafficData.EMPTY
            return TrafficData(
                generatedAt = generatedAt,
                lats = lats.copyOf(pointCount),
                lons = lons.copyOf(pointCount),
                offsets = offsets.copyOf(segCount + 1),
                levels = levels.copyOf(segCount),
                relatives = relatives.copyOf(segCount)
            )
        }
    }
}
