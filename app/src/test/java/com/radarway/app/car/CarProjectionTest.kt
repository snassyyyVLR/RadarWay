package com.radarway.app.car

import com.radarway.app.core.LatLon
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Head-up projection and zoom/mpp helpers of the Android Auto car map. */
class CarProjectionTest {

    private val center = LatLon(48.2, 3.28)

    @Test
    fun zoomAndMetersPerPixelAreInverse() {
        for (zoom in listOf(12.5, 14.0, 14.75, 16.25, 18.0)) {
            val mpp = CarProjection.metersPerPixelForZoom(48.2, zoom)
            assertEquals(zoom, CarProjection.zoomFor(48.2, mpp), 1e-9)
        }
        // A known value: at 48.2 deg and zoom 15, 78271.5 * cos(48.2) / 2^15 metres per pixel.
        val expected = 78271.5 * Math.cos(Math.toRadians(48.2)) / 32768.0
        assertEquals(expected, CarProjection.metersPerPixelForZoom(48.2, 15.0), 1e-6)
    }

    @Test
    fun projection_putsPointsAheadUpAndPointsBehindDown() {
        val proj = CarProjection(center, headingDeg = 0.0, metersPerPixel = 2.0, widthPx = 1280f, heightPx = 720f)
        val ahead = proj.project(CarProjection.distanceMeters(center, center).let { LatLon(center.lat + 0.001, center.lon) })
        assertTrue("ahead is above the anchor", ahead.y < proj.anchorY)
        assertEquals(proj.anchorX, ahead.x, 0.5f)
        val behind = proj.project(LatLon(center.lat - 0.001, center.lon))
        assertTrue(behind.y > proj.anchorY)
        // Driving east (heading 90): the point ahead in longitude is up, north is to the left.
        val east = CarProjection(center, headingDeg = 90.0, metersPerPixel = 2.0, widthPx = 1280f, heightPx = 720f)
        val aheadEast = east.project(LatLon(center.lat, center.lon + 0.001))
        assertTrue(aheadEast.y < east.anchorY)
        assertEquals(east.anchorX, aheadEast.x, 0.5f)
        val north = east.project(LatLon(center.lat + 0.001, center.lon))
        assertTrue("north is on the left when driving east", north.x < east.anchorX)
        assertEquals(east.anchorY, north.y, 0.5f)
    }

    @Test
    fun onScreenAndScaleBounds() {
        val proj = CarProjection(center, 0.0, 2.0, 1280f, 720f)
        assertTrue(proj.onScreen(proj.project(center)))
        assertFalse(proj.onScreen(ScreenPoint(-50f, 300f)))
        // Speed scaling: unknown / standing still = 1.8 m/px, grows 8 s of travel + 160 m over
        // 256 px, clamped to 1.2 .. 4.0 m/px.
        assertEquals(1.8, CarProjection.metersPerPixelForSpeed(null), 1e-9)
        assertEquals(1.8, CarProjection.metersPerPixelForSpeed(0.0), 1e-9)
        assertEquals(1.25, CarProjection.metersPerPixelForSpeed(20.0), 1e-9)
        assertEquals(2.5, CarProjection.metersPerPixelForSpeed(60.0), 1e-9)
        assertEquals(4.0, CarProjection.metersPerPixelForSpeed(200.0), 1e-9)
    }

    @Test
    fun centreFor_putsTheCarAtCarYFractionAndTheTargetAtTheScreenCentre() {
        // The snapshot is rendered with its camera target at `centre`; the overlay projection
        // must draw that same point at the screen centre and the car at CAR_Y_FRACTION, with
        // the ~0.12 * height * mpp of road ahead visible above it.
        val car = LatLon(48.6, 2.4)
        val w = 1280f
        val h = 720f
        val mpp = 2.0
        val centre = CarProjection.centreFor(car, headingDeg = 37.0, metersPerPixel = mpp, heightPx = h)
        val proj = CarProjection(centre, 37.0, mpp, w, h)

        val carPx = proj.project(car)
        assertEquals(w / 2f, carPx.x, 0.5f)
        assertEquals(h * CarProjection.CAR_Y_FRACTION.toFloat(), carPx.y, 0.5f)

        val targetPx = proj.project(centre)
        assertEquals(w / 2f, targetPx.x, 0.01f)
        assertEquals(h / 2f, targetPx.y, 0.01f)

        val ahead = CarProjection.distanceMeters(car, centre)
        assertEquals((CarProjection.CAR_Y_FRACTION - 0.5) * h * mpp, ahead, 0.5)

        // At the north-up heading the centre lies due north of the car; heading 90 due east.
        val north = CarProjection.centreFor(car, 0.0, mpp, h)
        assertTrue(north.lat > car.lat)
        assertEquals(car.lon, north.lon, 1e-9)
        val east = CarProjection.centreFor(car, 90.0, mpp, h)
        assertEquals(car.lat, east.lat, 1e-9)
        assertTrue(east.lon > car.lon)
    }

    @Test
    fun panned_movesTheCameraOppositeToTheFinger() {
        val c = LatLon(48.6, 2.4)
        // Heading north: dragging right moves the map east, so the camera goes west.
        val right = CarProjection.panned(c, dxPx = 100f, dyPx = 0f, headingDeg = 0.0, metersPerPixel = 2.0)
        assertTrue(right.lon < c.lon)
        assertEquals(c.lat, right.lat, 1e-9)
        assertEquals(200.0, CarProjection.distanceMeters(c, right), 1.0)
        // Heading north: dragging down moves the map south, so the camera goes north.
        val down = CarProjection.panned(c, dxPx = 0f, dyPx = 100f, headingDeg = 0.0, metersPerPixel = 2.0)
        assertTrue(down.lat > c.lat)
        assertEquals(c.lon, down.lon, 1e-9)
        // Heading east (90): screen-right is south, so dragging right moves the camera north.
        val east = CarProjection.panned(c, dxPx = 100f, dyPx = 0f, headingDeg = 90.0, metersPerPixel = 2.0)
        assertTrue(east.lat > c.lat)
        assertEquals(c.lon, east.lon, 1e-6)
    }

    @Test
    fun viewport_anchorsTheCarInTheVisibleArea() {
        val car = LatLon(48.6, 2.4)
        // Multi-view small landscape surface 720x400: cursor centred, 62 % down.
        val land = CarView.resolve(
            car, 0.0, null, CarCamera.FOLLOW, 720f, 400f, viewport = CarBox(0f, 0f, 720f, 400f)
        )!!
        val lp = land.projection().project(car)
        assertEquals(360f, lp.x, 0.5f)
        assertEquals(0.62f * 400f, lp.y, 0.5f)

        // Portrait split 400x720.
        val port = CarView.resolve(
            car, 90.0, null, CarCamera.FOLLOW, 400f, 720f, viewport = CarBox(0f, 0f, 400f, 720f)
        )!!
        val pp = port.projection().project(car)
        assertEquals(200f, pp.x, 0.5f)
        assertEquals(0.62f * 720f, pp.y, 0.5f)

        // Multi-view window offset inside a full-display surface: the car centres in the window.
        val win = CarBox(1160f, 80f, 2320f, 759f)
        val off = CarView.resolve(car, 10.0, null, CarCamera.FOLLOW, 2320f, 1358f, viewport = win)!!
        val op = off.projection().project(car)
        assertEquals(win.centerX, op.x, 0.5f)
        assertEquals(win.top + win.height * 0.62f, op.y, 0.5f)

        // Without a viewport the whole surface is used (unchanged behaviour).
        val full = CarView.resolve(car, 0.0, null, CarCamera.FOLLOW, 720f, 400f)!!
        assertEquals(360f, full.projection().project(car).x, 0.5f)
        assertEquals(0.62f * 400f, full.projection().project(car).y, 0.5f)
    }

    @Test
    fun projection_withViewport_drawsTheCentreAtTheVisibleCentre() {
        val box = CarBox(100f, 50f, 500f, 450f)
        val proj = CarProjection(center, 0.0, 2.0, 800f, 600f, viewport = box)
        assertEquals(300f, proj.anchorX, 0.01f)
        assertEquals(250f, proj.anchorY, 0.01f)
        val p = proj.project(center)
        assertEquals(300f, p.x, 0.01f)
        assertEquals(250f, p.y, 0.01f)
    }

    @Test
    fun zoomedAround_keepsTheGroundPointUnderTheFingers() {
        val c = LatLon(48.6, 2.4)
        val w = 1280f
        val h = 720f
        val focusX = 300f
        val focusY = 500f
        val focusPoint = CarProjection.offsetMeters(
            c, headingDeg = 30.0,
            rightMeters = (focusX - w / 2f) * 2.0,
            forwardMeters = -(focusY - h / 2f) * 2.0
        )
        val zoomed = CarProjection.zoomedAround(c, focusX, focusY, 2f, 30.0, 2.0, w, h)
        val after = CarProjection(zoomed, 30.0, 1.0, w, h).project(focusPoint)
        assertEquals(focusX, after.x, 0.75f)
        assertEquals(focusY, after.y, 0.75f)
    }
}
