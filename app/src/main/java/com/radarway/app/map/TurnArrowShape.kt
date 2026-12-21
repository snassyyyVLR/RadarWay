package com.radarway.app.map

import com.radarway.app.core.LatLon
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Builds the white turn-arrow polygon painted along the route at the upcoming manoeuvre — the
 * Google-Maps-style arrow that *is* the road: its shaft follows the route's own polyline (same
 * width as the route line, bending at the manoeuvre vertex into the outgoing road) and its
 * triangular head points along the outgoing road.
 *
 * Pure geometry in local metres (equirectangular around the manoeuvre vertex, same approximation
 * as [com.radarway.app.core.SnapMath]); the caller converts the route line width to metres for the
 * current zoom, so the arrow keeps the route's exact width at every zoom level.
 */
object TurnArrowShape {

    /**
     * Arrow polygon around the manoeuvre vertex `geometry[index]`, or null when the geometry is
     * unusable. [widthMeters] is the route line width in metres at the current zoom/map scale.
     *
     * Proportions (relative to the route width `w`): shaft length behind the vertex `2.2 w`,
     * shaft after the bend `0.9 w`, head length `1.5 w`, head half-width `0.85 w` (head is 1.7×
     * the road wide). The tip lies along the outgoing road.
     */
    fun arrowPolygon(geometry: List<LatLon>, index: Int, widthMeters: Double): List<LatLon>? {
        if (geometry.size < 2 || !widthMeters.isFinite() || widthMeters <= 0.0) return null
        if (index !in geometry.indices) return null
        val pivot = geometry[index]
        if (!pivot.lat.isFinite() || !pivot.lon.isFinite()) return null
        val w = widthMeters
        val stemLen = 2.2 * w
        val cornerLen = 0.9 * w
        val headLen = 1.5 * w
        val headHalf = 0.85 * w

        val kx = 111_320.0 * max(0.2, cos(Math.toRadians(pivot.lat)))
        val ky = 111_320.0
        fun local(p: LatLon): DoubleArray? =
            if (p.lat.isFinite() && p.lon.isFinite()) {
                doubleArrayOf((p.lon - pivot.lon) * kx, (p.lat - pivot.lat) * ky)
            } else {
                null
            }

        // Incoming road: walk backwards from the pivot up to stemLen metres.
        val incoming = ArrayList<DoubleArray>()
        incoming += doubleArrayOf(0.0, 0.0)
        var remaining = stemLen
        var cursorX = 0.0
        var cursorY = 0.0
        var i = index - 1
        while (remaining > 1e-6 && i >= 0) {
            val p = local(geometry[i]) ?: break
            val dx = p[0] - cursorX
            val dy = p[1] - cursorY
            val d = hypot(dx, dy)
            if (d < 1e-6) {
                i--
                continue
            }
            if (d >= remaining) {
                val t = remaining / d
                cursorX += dx * t
                cursorY += dy * t
                incoming += doubleArrayOf(cursorX, cursorY)
                remaining = 0.0
            } else {
                cursorX = p[0]
                cursorY = p[1]
                incoming += doubleArrayOf(cursorX, cursorY)
                remaining -= d
                i--
            }
        }
        val stemUsed = stemLen - remaining

        // Outgoing road: walk forwards from the pivot up to the bend + head length.
        val maxForward = cornerLen + headLen
        var left = maxForward
        cursorX = 0.0
        cursorY = 0.0
        i = index + 1
        val outgoing = ArrayList<DoubleArray>()
        while (left > 1e-6 && i <= geometry.lastIndex) {
            val p = local(geometry[i])
            if (p == null) {
                i++
                continue
            }
            val dx = p[0] - cursorX
            val dy = p[1] - cursorY
            val d = hypot(dx, dy)
            if (d < 1e-6) {
                i++
                continue
            }
            if (d >= left) {
                val t = left / d
                cursorX += dx * t
                cursorY += dy * t
                outgoing += doubleArrayOf(cursorX, cursorY)
                left = 0.0
            } else {
                cursorX = p[0]
                cursorY = p[1]
                outgoing += doubleArrayOf(cursorX, cursorY)
                left -= d
                i++
            }
        }
        val forwardUsed = maxForward - left

        // Centreline: start (behind the pivot) → pivot → outgoing road.
        val centre = ArrayList<DoubleArray>(incoming.size + outgoing.size)
        for (k in incoming.indices.reversed()) centre += incoming[k]
        for (p in outgoing) centre += p

        // If the outgoing road is (almost) missing, keep a short bend and point the head along
        // the incoming direction rotated by 90°-ish — the arrow must still be visible.
        val corner = min(cornerLen, forwardUsed * 0.5)
        val baseDist = stemUsed + corner
        val cumulative = DoubleArray(centre.size)
        for (k in 1 until centre.size) {
            cumulative[k] = cumulative[k - 1] + distance(centre[k - 1], centre[k])
        }
        val total = cumulative.lastOrNull() ?: 0.0
        if (total < w * 0.5) return null
        val base = pointAt(centre, cumulative, min(baseDist, total))
        val tangent = base.second

        // Shaft polyline: centreline clipped at the head base.
        val shaft = ArrayList<DoubleArray>()
        for (k in centre.indices) {
            if (cumulative[k] < baseDist) shaft += centre[k]
        }
        shaft += base.first
        if (shaft.size < 2) return null

        val (leftSide, rightSide) = offsetSides(shaft, w / 2.0)
        val nx = -tangent[1]
        val ny = tangent[0]
        val headLeft = doubleArrayOf(base.first[0] + nx * headHalf, base.first[1] + ny * headHalf)
        val tip = doubleArrayOf(base.first[0] + tangent[0] * headLen, base.first[1] + tangent[1] * headLen)
        val headRight = doubleArrayOf(base.first[0] - nx * headHalf, base.first[1] - ny * headHalf)

        // Polygon: left side start→base, head left → tip → head right, right side base→start.
        val ring = ArrayList<DoubleArray>(leftSide.size + rightSide.size + 3)
        ring += leftSide
        ring += headLeft
        ring += tip
        ring += headRight
        for (k in rightSide.indices.reversed()) ring += rightSide[k]

        val out = ArrayList<LatLon>(ring.size)
        for (p in ring) {
            val lat = pivot.lat + p[1] / ky
            val lon = pivot.lon + p[0] / kx
            if (lat.isFinite() && lon.isFinite()) out += LatLon(lat, lon)
        }
        return if (out.size >= 4) out else null
    }

    /** Point and unit tangent at [distance] along the polyline [points] (cumulative lengths). */
    private fun pointAt(
        points: List<DoubleArray>,
        cumulative: DoubleArray,
        distance: Double
    ): Pair<DoubleArray, DoubleArray> {
        if (points.size < 2) {
            val fallback = if (points.isEmpty()) doubleArrayOf(0.0, 0.0) else points[0]
            return Pair(fallback, doubleArrayOf(0.0, -1.0))
        }
        var seg = 1
        while (seg < points.size - 1 && cumulative[seg] < distance) seg++
        val a = points[seg - 1]
        val b = points[seg]
        val segLen = cumulative[seg] - cumulative[seg - 1]
        val t = if (segLen > 1e-9) ((distance - cumulative[seg - 1]) / segLen).coerceIn(0.0, 1.0) else 0.0
        val point = doubleArrayOf(a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t)
        var dx = b[0] - a[0]
        var dy = b[1] - a[1]
        val len = hypot(dx, dy)
        if (len < 1e-9) {
            // Degenerate last segment: look back for a direction.
            for (k in seg - 1 downTo 1) {
                dx = points[k][0] - points[k - 1][0]
                dy = points[k][1] - points[k - 1][1]
                val l2 = hypot(dx, dy)
                if (l2 > 1e-9) {
                    dx /= l2
                    dy /= l2
                    return Pair(point, doubleArrayOf(dx, dy))
                }
            }
            return Pair(point, doubleArrayOf(0.0, -1.0))
        }
        return Pair(point, doubleArrayOf(dx / len, dy / len))
    }

    /** Left and right offset polylines at [half] metres from the centreline (mitred joins). */
    private fun offsetSides(
        points: List<DoubleArray>,
        half: Double
    ): Pair<List<DoubleArray>, List<DoubleArray>> {
        val leftPts = ArrayList<DoubleArray>(points.size)
        val rightPts = ArrayList<DoubleArray>(points.size)
        for (k in points.indices) {
            val dirIn = if (k > 0) unit(points[k - 1], points[k]) else null
            val dirOut = if (k < points.size - 1) unit(points[k], points[k + 1]) else null
            // Left normals of the incoming / outgoing segments (perpendicular to the direction).
            val nIn = dirIn?.let { doubleArrayOf(-it[1], it[0]) }
            val nOut = dirOut?.let { doubleArrayOf(-it[1], it[0]) }
            val normal: DoubleArray
            val scale: Double
            when {
                nIn != null && nOut != null -> {
                    val sx = nIn[0] + nOut[0]
                    val sy = nIn[1] + nOut[1]
                    val l = hypot(sx, sy)
                    if (l > 1e-9) {
                        normal = doubleArrayOf(sx / l, sy / l)
                        // Miter: stretch so the edge stays `half` from both segments.
                        val cosHalf = (normal[0] * nIn[0] + normal[1] * nIn[1]).coerceIn(0.35, 1.0)
                        scale = half / cosHalf
                    } else {
                        // 180° reversal: fall back to the incoming normal.
                        normal = nIn
                        scale = half
                    }
                }
                nIn != null -> {
                    normal = nIn
                    scale = half
                }
                nOut != null -> {
                    normal = nOut
                    scale = half
                }
                else -> {
                    normal = doubleArrayOf(0.0, -1.0)
                    scale = half
                }
            }
            leftPts += doubleArrayOf(points[k][0] + normal[0] * scale, points[k][1] + normal[1] * scale)
            rightPts += doubleArrayOf(points[k][0] - normal[0] * scale, points[k][1] - normal[1] * scale)
        }
        return Pair(leftPts, rightPts)
    }

    private fun unit(a: DoubleArray, b: DoubleArray): DoubleArray? {
        val dx = b[0] - a[0]
        val dy = b[1] - a[1]
        val len = hypot(dx, dy)
        return if (len > 1e-9) doubleArrayOf(dx / len, dy / len) else null
    }

    private fun distance(a: DoubleArray, b: DoubleArray): Double = hypot(b[0] - a[0], b[1] - a[1])
}
