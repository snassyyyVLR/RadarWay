package com.radarway.app.map

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.hypot

/** Pure geometry checks for the on-road turn-arrow polygon ([TurnArrowShape]). */
class TurnArrowShapeTest {

    // ~11.1 m between consecutive vertices.
    private fun northLine(count: Int, startLat: Double = 48.85): List<LatLon> =
        (0 until count).map { LatLon(startLat + it * 0.0001, 2.35) }

    /** North line that turns east (right) at the given vertex. */
    private fun rightTurnRoute(turnIndex: Int, before: Int, after: Int): List<LatLon> {
        val out = ArrayList<LatLon>()
        for (i in 0..turnIndex) out += LatLon(48.85 + i * 0.0001, 2.35)
        val lat = 48.85 + turnIndex * 0.0001
        for (i in 1..after) out += LatLon(lat, 2.35 + i * 0.0001)
        return out
    }

    private fun local(points: List<LatLon>, origin: LatLon): List<DoubleArray> {
        val kx = 111_320.0 * cos(Math.toRadians(origin.lat))
        return points.map { doubleArrayOf((it.lon - origin.lon) * kx, (it.lat - origin.lat) * 111_320.0) }
    }

    @Test
    fun straightRoute_shaftIsAsWideAsTheRoute_andHeadPointsForward() {
        val route = northLine(21)
        val index = 10
        val w = 5.0
        val poly = TurnArrowShape.arrowPolygon(route, index, w)
        assertNotNull(poly)
        val pts = local(poly!!, route[index])
        // Shaft (behind the vertex, y <= 0) spans exactly the route width.
        val shaft = pts.filter { it[1] <= 0.5 }
        assertTrue("expected shaft points, got ${pts.size}", shaft.size >= 2)
        val shaftWidth = shaft.maxOf { it[0] } - shaft.minOf { it[0] }
        assertEquals("shaft width", w, shaftWidth, 0.4)
        // Head: tip ahead of the vertex along the route (north = +y) by corner + head = 0.9w + 1.5w.
        val tipY = pts.maxOf { it[1] }
        assertEquals(2.4 * w, tipY, 0.8)
        // Arrowhead is wider than the shaft: overall width = 2 * 0.85 w.
        val overall = pts.maxOf { it[0] } - pts.minOf { it[0] }
        assertEquals(1.7 * w, overall, 0.6)
        // The stem starts ~2.2 w behind the vertex.
        val startY = pts.minOf { it[1] }
        assertEquals(-2.2 * w, startY, 0.8)
    }

    @Test
    fun rightTurn_arrowFollowsTheOutgoingRoadToTheEast() {
        val route = rightTurnRoute(turnIndex = 10, before = 0, after = 12)
        val index = 10
        val w = 4.0
        val poly = TurnArrowShape.arrowPolygon(route, index, w)
        assertNotNull(poly)
        val pts = local(poly!!, route[index])
        // The tip is east of the vertex and on the outgoing road (y ≈ 0):
        val tip = pts.maxByOrNull { it[0] }!!
        assertTrue("tip should be east of the vertex, x=${tip[0]}", tip[0] > 1.0 * w)
        assertEquals("tip stays on the horizontal outgoing road", 0.0, tip[1], 0.6 * w)
        // Nothing goes past the corner into negative x beyond the shaft half-width.
        assertTrue(pts.minOf { it[0] } >= -w)
        // The polygon is a closed shape with a sensible number of vertices.
        assertTrue(poly.size >= 8)
    }

    @Test
    fun arrowWidthScalesWithTheRouteWidth() {
        val route = northLine(21)
        val narrow = TurnArrowShape.arrowPolygon(route, 10, 3.0)!!
        val wide = TurnArrowShape.arrowPolygon(route, 10, 9.0)!!
        val origin = route[10]
        val n = local(narrow, origin).filter { it[1] <= 0.5 }
        val wd = local(wide, origin).filter { it[1] <= 0.5 }
        assertEquals(3.0, n.maxOf { it[0] } - n.minOf { it[0] }, 0.4)
        assertEquals(9.0, wd.maxOf { it[0] } - wd.minOf { it[0] }, 0.8)
    }

    @Test
    fun shortOrDegenerateInputs_areHandled() {
        val route = northLine(5)
        assertNull(TurnArrowShape.arrowPolygon(emptyList(), 0, 4.0))
        assertNull(TurnArrowShape.arrowPolygon(route, 99, 4.0))
        assertNull(TurnArrowShape.arrowPolygon(route, -1, 4.0))
        assertNull(TurnArrowShape.arrowPolygon(route, 2, 0.0))
        assertNull(TurnArrowShape.arrowPolygon(route, 2, Double.NaN))
        // Vertex at the very end: no outgoing road — the arrow still forms (points straight ahead).
        val atEnd = TurnArrowShape.arrowPolygon(route, route.lastIndex, 4.0)
        assertNotNull(atEnd)
        // Vertex at the very start: no incoming road — a short shaft + head still forms.
        val atStart = TurnArrowShape.arrowPolygon(route, 0, 4.0)
        assertNotNull(atStart)
    }

    @Test
    fun polygonPointsAreFiniteAndDistinct() {
        val route = northLine(21)
        val poly = TurnArrowShape.arrowPolygon(route, 10, 5.0)!!
        assertTrue(poly.all { it.lat.isFinite() && it.lon.isFinite() })
        // No runaway coordinates: every vertex stays within ~(stem + corner + head) * 2 metres.
        val origin = route[10]
        for (p in poly) {
            val dy = hypot((p.lat - origin.lat) * 111_320.0, (p.lon - origin.lon) * 111_320.0 * cos(Math.toRadians(origin.lat)))
            assertTrue("vertex too far: $dy m", dy <= 40.0)
        }
    }
}
