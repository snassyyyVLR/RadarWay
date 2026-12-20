package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [PolylineDecoder]. */
class PolylineDecoderTest {

    @Test
    fun decode_canonicalGooglePolylineAtPrecision5_returnsThreeKnownPoints() {
        // Example from Google's "Encoded Polyline Algorithm Format" documentation.
        val points = PolylineDecoder.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)

        assertEquals(3, points.size)
        assertPoint(38.5, -120.2, points[0])
        assertPoint(40.7, -120.95, points[1])
        assertPoint(43.252, -126.453, points[2])
    }

    @Test
    fun decode_singlePointAtPrecision5() {
        val points = PolylineDecoder.decode("_p~iF~ps|U", 5)

        assertEquals(1, points.size)
        assertPoint(38.5, -120.2, points[0])
    }

    @Test
    fun decode_precision6RoundTrip_restoresOriginalPoints() {
        val original = listOf(
            LatLon(48.8566, 2.3522),
            LatLon(48.860001, 2.340002),
            LatLon(-12.345678, -76.54321),
            LatLon(0.000001, -0.000001)
        )
        val encoded = encode(original, 6)
        assertTrue(encoded.isNotEmpty())

        // No explicit precision: the default (6) is the Valhalla precision used by the encoder.
        val decoded = PolylineDecoder.decode(encoded)

        assertEquals(original.size, decoded.size)
        for (i in original.indices) {
            assertPoint(original[i].lat, original[i].lon, decoded[i])
        }
    }

    @Test
    fun decode_blankInput_returnsEmpty() {
        assertTrue(PolylineDecoder.decode("").isEmpty())
        assertTrue(PolylineDecoder.decode("   ").isEmpty())
    }

    @Test
    fun decode_garbageOrTruncatedInput_returnsEmptyWithoutThrowing() {
        assertTrue("continuation-only garbage", PolylineDecoder.decode("abc").isEmpty())
        assertTrue("characters below '?'", PolylineDecoder.decode("!!!!").isEmpty())
        assertTrue("digit characters are invalid", PolylineDecoder.decode("12345").isEmpty())
        assertTrue("truncated mid-value", PolylineDecoder.decode("~~~").isEmpty())
        assertTrue("missing longitude chunk", PolylineDecoder.decode("_p~iF").isEmpty())
        assertTrue("truncated longitude chunk", PolylineDecoder.decode("_p~iF~").isEmpty())
    }

    private fun assertPoint(lat: Double, lon: Double, actual: LatLon) {
        assertEquals(lat, actual.lat, 1e-9)
        assertEquals(lon, actual.lon, 1e-9)
    }

    /** Independent reference encoder (Google algorithm, signed deltas accumulated per axis). */
    private fun encode(points: List<LatLon>, precision: Int): String {
        var factor = 1L
        repeat(precision) { factor *= 10L }
        val out = StringBuilder()
        var prevLat = 0L
        var prevLon = 0L
        for (point in points) {
            val lat = Math.round(point.lat * factor)
            val lon = Math.round(point.lon * factor)
            appendValue(out, lat - prevLat)
            appendValue(out, lon - prevLon)
            prevLat = lat
            prevLon = lon
        }
        return out.toString()
    }

    private fun appendValue(out: StringBuilder, delta: Long) {
        var value = if (delta < 0) (delta shl 1).inv() else delta shl 1
        while (value >= 0x20) {
            out.append((((value and 0x1f) or 0x20) + 63).toInt().toChar())
            value = value shr 5
        }
        out.append((value + 63).toInt().toChar())
    }
}
