package com.radarway.app.nav

import com.radarway.app.core.LatLon

/** Decoder for Google/Valhalla encoded polylines ("Encoded Polyline Algorithm Format"). */
object PolylineDecoder {

    /**
     * Decodes an encoded polyline with [precision] (6 for Valhalla shapes, 5 for OSRM).
     *
     * Tolerance: blank, malformed or truncated input yields an empty list; this function never
     * throws.
     */
    fun decode(encoded: String, precision: Int = 6): List<LatLon> {
        if (encoded.isBlank() || precision !in 1..9) return emptyList()
        var factor = 1
        repeat(precision) { factor *= 10 }
        val points = ArrayList<LatLon>()
        try {
            var index = 0
            var lat = 0
            var lon = 0
            while (index < encoded.length) {
                val dLat = decodeValue(encoded, index)
                val dLon = decodeValue(encoded, dLat.next)
                index = dLon.next
                lat += dLat.value
                lon += dLon.value
                points += LatLon(lat.toDouble() / factor, lon.toDouble() / factor)
            }
        } catch (e: IllegalArgumentException) {
            // Truncated or malformed input: treat the whole string as undecodable.
            return emptyList()
        }
        return points
    }

    /** One decoded variable-length integer: its signed [value] and the [next] character index. */
    private class Chunk(val value: Int, val next: Int)

    private fun decodeValue(encoded: String, start: Int): Chunk {
        var index = start
        var result = 0
        var shift = 0
        while (true) {
            if (index >= encoded.length) throw IllegalArgumentException("Truncated polyline")
            if (shift >= 30) throw IllegalArgumentException("Oversized polyline value")
            val b = encoded[index].code - 63
            // '>' (62) is the sign-extension terminator (-1); anything below it is not base-64-ish.
            if (b < -1 || b > 63) throw IllegalArgumentException("Invalid polyline character")
            index++
            result = result or ((b and 0x1f) shl shift)
            shift += 5
            if (b < 0x20) break
        }
        val value = if (result and 1 != 0) (result shr 1).inv() else result shr 1
        return Chunk(value, index)
    }
}
