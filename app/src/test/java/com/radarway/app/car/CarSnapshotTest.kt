package com.radarway.app.car

import com.radarway.app.core.LatLon
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Overscan snapshot geometry: coverage, refresh policy and bitmap placement transform. */
class CarSnapshotTest {

    private val car = LatLon(48.6, 2.4)

    private fun view(
        carPos: LatLon = car,
        heading: Double = 30.0,
        mpp: Double = 2.0,
        w: Float = 1920f,
        h: Float = 1080f
    ): CarView = CarView(
        centre = CarProjection.centreFor(carPos, heading, mpp, h, CarProjection.CAR_Y_FRACTION),
        bearingDeg = heading,
        metersPerPixel = mpp,
        widthPx = w,
        heightPx = h
    )

    @Test
    fun specFor_coversTheSurfaceWithOverscanAndCapsTheBitmapLongSide() {
        val v = view()
        val spec = CarSnapshots.specFor(v, 2320, 1358)
        val m = CarSnapshots.marginPx(2320, 1358)
        assertEquals(2320f + 2f * m, spec.widthPx, 0.01f)
        assertEquals(1358f + 2f * m, spec.heightPx, 0.01f)
        assertEquals(CarSnapshots.LONG_SIDE_CAP_PX, max(spec.bitmapWidth, spec.bitmapHeight))
        val ratio = spec.bitmapWidth.toFloat() / spec.widthPx
        assertEquals(ratio, spec.bitmapHeight / spec.heightPx, 0.01f)

        // One bitmap pixel covers mpp * widthPx / bitmapWidth ground metres.
        val bitmapMpp = CarProjection.metersPerPixelForZoom(v.centre.lat, CarSnapshots.bitmapZoom(spec))
        assertEquals(v.metersPerPixel * spec.widthPx / spec.bitmapWidth, bitmapMpp, 1e-6)
    }

    @Test
    fun smallMovesStayCoveredAndFarMovesForceARefresh() {
        val v1 = view()
        val spec = CarSnapshots.specFor(v1, 1920, 1080)
        assertFalse(CarSnapshots.needsRefresh(spec, v1, 1920, 1080))

        // 100 m forward is inside the overscan margin (0.16 × 1080 px × 2 m/px ≈ 345 m).
        val v2 = view(carPos = CarProjection.offsetMeters(car, 30.0, 0.0, 100.0))
        assertFalse(CarSnapshots.needsRefresh(spec, v2, 1920, 1080))
        assertTrue(CarSnapshots.covers(spec, v2, 1920, 1080))

        // 600 m forward outruns the margin: a new snapshot is needed.
        val v3 = view(carPos = CarProjection.offsetMeters(car, 30.0, 0.0, 600.0))
        assertTrue(CarSnapshots.needsRefresh(spec, v3, 1920, 1080))
        assertFalse(CarSnapshots.covers(spec, v3, 1920, 1080))
    }

    @Test
    fun refresh_whenBearingSlidesTooFarOrScaleDriftsOrSurfaceResizes() {
        val v = view()
        val spec = CarSnapshots.specFor(v, 1920, 1080)
        assertFalse(CarSnapshots.needsRefresh(spec, view(heading = 33.0), 1920, 1080))
        assertTrue(
            CarSnapshots.needsRefresh(
                spec, view(heading = 30.0 + CarSnapshots.MAX_BEARING_DRIFT_DEG + 1.0), 1920, 1080
            )
        )
        assertFalse(CarSnapshots.needsRefresh(spec, view(mpp = 2.0 * 1.10), 1920, 1080))
        assertTrue(CarSnapshots.needsRefresh(spec, view(mpp = 2.0 * 1.50), 1920, 1080))
        assertTrue(CarSnapshots.needsRefresh(spec, v, 2320, 1358))
        assertTrue(CarSnapshots.needsRefresh(null, v, 1920, 1080))
    }

    @Test
    fun transform_mapsGroundPointsToTheSameSurfacePixelsAsTheLiveView() {
        val w = 1920
        val h = 1080
        val snapView = view(carPos = CarProjection.offsetMeters(car, 30.0, 0.0, 40.0), heading = 28.0, mpp = 2.0)
        val live = view(carPos = CarProjection.offsetMeters(car, 30.0, 0.0, 120.0), heading = 34.0, mpp = 1.9)
        val spec = CarSnapshots.specFor(snapView, w, h)
        assertTrue(CarSnapshots.covers(spec, live, w, h))
        val t = CarSnapshots.transform(spec, live, w, h)

        val snapProj = CarProjection(spec.centre, spec.bearingDeg, spec.metersPerPixel, spec.widthPx, spec.heightPx)
        val liveProj = CarProjection(live.centre, live.bearingDeg, live.metersPerPixel, w.toFloat(), h.toFloat())
        val points = listOf(
            spec.centre,
            live.centre,
            CarProjection.offsetMeters(live.centre, 40.0, 60.0, 90.0),
            CarProjection.offsetMeters(live.centre, 200.0, -300.0, 150.0)
        )
        for (p in points) {
            val ps = snapProj.project(p) // logical pixel inside the snapshot bitmap area
            // Canvas transform: translate(anchor) · rotate(rotationDeg) · scale(scale) · (ps - centre)
            val dx = (ps.x - spec.widthPx / 2f) * t.scale
            val dy = (ps.y - spec.heightPx / 2f) * t.scale
            val rad = Math.toRadians(t.rotationDeg.toDouble())
            val sx = t.anchorX + (dx * cos(rad) - dy * sin(rad)).toFloat()
            val sy = t.anchorY + (dx * sin(rad) + dy * cos(rad)).toFloat()
            val pl = liveProj.project(p)
            assertEquals("x for $p", pl.x, sx, 0.75f)
            assertEquals("y for $p", pl.y, sy, 0.75f)
        }
    }

    @Test
    fun manualCamera_getsABiggerOverscanAndPrefetchesBeforeRunningOut() {
        val v = view()
        val follow = CarSnapshots.specFor(v, 1920, 1080, manual = false)
        val manual = CarSnapshots.specFor(v, 1920, 1080, manual = true)
        assertTrue(manual.widthPx > follow.widthPx)

        assertFalse(CarSnapshots.needsRefresh(manual, v, 1920, 1080, manual = true))
        assertFalse(CarSnapshots.prefetchDue(manual, v, 1920, 1080, manual = true))

        // Dragged 350 px: still covered by the 0.38 overscan margin, but close to the edge.
        val dragged = v.copy(
            centre = CarProjection.panned(v.centre, 350f, 0f, v.bearingDeg, v.metersPerPixel)
        )
        assertFalse(CarSnapshots.needsRefresh(manual, dragged, 1920, 1080, manual = true))
        assertTrue(CarSnapshots.prefetchDue(manual, dragged, 1920, 1080, manual = true))

        // Dragged 500 px: out of the snapshot, an urgent refresh is needed.
        val out = v.copy(
            centre = CarProjection.panned(v.centre, 500f, 0f, v.bearingDeg, v.metersPerPixel)
        )
        assertTrue(CarSnapshots.needsRefresh(manual, out, 1920, 1080, manual = true))
        assertFalse(CarSnapshots.prefetchDue(manual, out, 1920, 1080, manual = true))

        // Switching to the manual camera uses a bigger logical area: one refresh is expected.
        assertTrue(CarSnapshots.needsRefresh(follow, v, 1920, 1080, manual = true))
    }

    @Test
    fun transformAndCoverage_followTheVisibleAreaAnchor() {
        val w = 2320
        val h = 1358
        val win = CarBox(1200f, 100f, 2280f, 900f)
        val v = CarView(
            centre = CarProjection.centreFor(car, 30.0, 2.0, win.height, CarProjection.CAR_Y_FRACTION),
            bearingDeg = 30.0,
            metersPerPixel = 2.0,
            widthPx = w.toFloat(),
            heightPx = h.toFloat(),
            viewport = win
        )
        val spec = CarSnapshots.specFor(v, w, h)
        // The snapshot still backs the whole surface (the base map fills the screen behind any
        // host card), centred on the surface centre, while the car stays centred in the window.
        assertTrue(CarSnapshots.covers(spec, v, w, h))
        assertFalse(CarSnapshots.needsRefresh(spec, v, w, h))
        val carPx = v.projection().project(car)
        assertEquals(win.centerX, carPx.x, 0.5f)
        assertEquals(win.top + win.height * 0.62f, carPx.y, 0.5f)
        val t = CarSnapshots.transform(spec, v, w, h)
        assertEquals(w / 2f, t.anchorX, 0.5f)
        assertEquals(h / 2f, t.anchorY, 0.5f)
    }

    @Test
    fun transform_ofTheSameViewIsAnIdentityAtTheScreenCentre() {
        val w = 1920
        val h = 1080
        val v = view()
        val spec = CarSnapshots.specFor(v, w, h)
        val t = CarSnapshots.transform(spec, v, w, h)
        assertEquals(w / 2f, t.anchorX, 0.01f)
        assertEquals(h / 2f, t.anchorY, 0.01f)
        assertEquals(0f, t.rotationDeg, 1e-4f)
        assertEquals(1f, t.scale, 1e-4f)
    }
}
