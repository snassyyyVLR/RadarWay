package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClosureMathTest {

    /** Straight northbound line near Évry: ~11.1 m between consecutive vertices. */
    private fun northLine(count: Int): List<LatLon> =
        (0 until count).map { LatLon(48.63 + it * 0.0001, 2.44) }

    private fun eastOf(lat: Double, lon: Double, eastMeters: Double): LatLon =
        LatLon(lat, lon + eastMeters / (111_320.0 * Math.cos(Math.toRadians(lat))))

    @Test
    fun closureOnTheLine_isDetected() {
        val line = northLine(10)
        val onLine = LatLon(48.63045, 2.44)
        val hits = ClosureMath.closuresOnPath(listOf(onLine), line)
        assertEquals(listOf(onLine), hits)
    }

    @Test
    fun closureNearTheLine_withinTolerance_isDetected() {
        val line = northLine(10)
        val near = eastOf(48.63045, 2.44, 25.0)
        assertEquals(listOf(near), ClosureMath.closuresOnPath(listOf(near), line, meters = 60.0))
        // A tighter tolerance rejects it.
        assertTrue(ClosureMath.closuresOnPath(listOf(near), line, meters = 10.0).isEmpty())
    }

    @Test
    fun closureOffThePath_isIgnored() {
        val line = northLine(10)
        val far = eastOf(48.63045, 2.44, 150.0)
        assertTrue(ClosureMath.closuresOnPath(listOf(far), line).isEmpty())
        // Beyond the end of the line (north of the last vertex) is far from the polyline.
        val beyond = LatLon(48.6350, 2.44)
        assertTrue(ClosureMath.closuresOnPath(listOf(beyond), line).isEmpty())
    }

    @Test
    fun onlyTheClosuresOnThePathAreReturned_inInputOrder() {
        val line = northLine(10)
        val a = LatLon(48.6302, 2.44)
        val off = eastOf(48.63045, 2.44, 400.0)
        val b = LatLon(48.6308, 2.44)
        assertEquals(listOf(a, b), ClosureMath.closuresOnPath(listOf(a, off, b), line))
    }

    @Test
    fun closuresAhead_ignoresClosuresBehindTheDriver() {
        val line = northLine(10) // vertices 0..9, vertex i around 48.63 + i*0.0001 (≈ 11 m apart)
        val behind = LatLon(48.6301, 2.44)    // near vertex 1 — ~67 m behind vertex 7
        val ahead = LatLon(48.63085, 2.44)    // between vertices 8 and 9
        val all = listOf(behind, ahead)
        // Driver at vertex 7: the closure near vertex 1 is behind (outside the 60 m tolerance) and ignored.
        assertEquals(listOf(ahead), ClosureMath.closuresAhead(all, line, fromIndex = 7))
        // Driver at the start: both are ahead.
        assertEquals(all, ClosureMath.closuresAhead(all, line, fromIndex = 0))
        // Out-of-range index falls back to the whole geometry.
        assertEquals(all, ClosureMath.closuresAhead(all, line, fromIndex = 999))
        assertEquals(all, ClosureMath.closuresAhead(all, line, fromIndex = -5))
    }

    @Test
    fun degenerateInputs_returnNoClosures() {
        val line = northLine(10)
        val p = LatLon(48.63045, 2.44)
        assertTrue(ClosureMath.closuresOnPath(emptyList(), line).isEmpty())
        assertTrue(ClosureMath.closuresOnPath(listOf(p), emptyList()).isEmpty())
        assertTrue(ClosureMath.closuresOnPath(listOf(p), listOf(LatLon(48.63, 2.44))).isEmpty())
        assertTrue(ClosureMath.closuresOnPath(listOf(LatLon(Double.NaN, 2.44)), line).isEmpty())
        assertTrue(ClosureMath.closuresAhead(listOf(p), emptyList(), 0).isEmpty())
        // Invalid points inside the geometry are skipped, the rest still works.
        val gappy = listOf(LatLon(48.6300, 2.44), LatLon(Double.NaN, 2.44), LatLon(48.6310, 2.44))
        assertEquals(listOf(p), ClosureMath.closuresOnPath(listOf(p), gappy))
    }

    @Test
    fun distanceToPath_isZeroOnTheLineAndGrowsWithDistance() {
        val line = northLine(10)
        val onLine = LatLon(48.63045, 2.44)
        assertEquals(0.0, ClosureMath.distanceToPath(onLine, line), 0.5)
        val near = eastOf(48.63045, 2.44, 30.0)
        assertEquals(30.0, ClosureMath.distanceToPath(near, line), 2.0)
        assertTrue(ClosureMath.distanceToPath(onLine, emptyList()).isInfinite())
        assertTrue(ClosureMath.distanceToPath(LatLon(Double.NaN, 0.0), line).isInfinite())
    }
}
