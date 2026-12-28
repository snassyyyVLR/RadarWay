package com.radarway.app.car

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Camera state machine of the car map: follow view, pan / pinch gestures, auto recenter. */
class CarCameraTest {

    private val car = LatLon(48.6, 2.4)

    private fun followView(mpp: Double = 2.0, w: Float = 1280f, h: Float = 720f): CarView =
        CarView(CarProjection.centreFor(car, 0.0, mpp, h), 0.0, mpp, w, h)

    @Test
    fun followView_anchorsTheCarAtCarYFractionAndIsHeadingUp() {
        val view = CarView.resolve(car, 42.0, null, CarCamera.FOLLOW, 1280f, 720f)!!
        assertEquals(42.0, view.bearingDeg, 1e-9)
        assertEquals(CarProjection.metersPerPixelForSpeed(null), view.metersPerPixel, 1e-9)
        val carPx = view.projection().project(car)
        assertEquals(640f, carPx.x, 0.5f)
        assertEquals(720f * CarProjection.CAR_Y_FRACTION.toFloat(), carPx.y, 0.5f)
        assertFalse(CarCamera.FOLLOW.manual)
    }

    @Test
    fun scroll_entersManualModeAndPansTheCentre() {
        val view = followView()
        val cam = CarCamera.afterScroll(CarCamera.FOLLOW, view, dx = 60f, dy = 0f, car = car)

        assertTrue(cam.manual)
        assertEquals(view.metersPerPixel, cam.metersPerPixel!!, 1e-9)
        assertEquals(0.0, cam.bearingDeg!!, 1e-9)
        assertEquals(car, cam.gestureAt)
        // Dragged east: the map content moved right, so the camera centre moved west.
        assertTrue(cam.centre!!.lon < view.centre.lon)
        assertEquals(120.0, CarProjection.distanceMeters(view.centre, cam.centre!!), 1.5)

        // A further drag continues from the manual centre, not from the car.
        val again = CarCamera.afterScroll(cam, camView(view, cam), dx = 0f, dy = 30f, car = car)
        assertEquals(cam.centre!!.lon, again.centre!!.lon, 1e-9)
        assertTrue(again.centre!!.lat > cam.centre!!.lat)
    }

    @Test
    fun scale_zoomsAroundTheFocusAndClampsTheRange() {
        val view = followView()
        // Fingers centred on screen: the centre stays put, the scale halves/doubles.
        val zoomIn = CarCamera.afterScale(CarCamera.FOLLOW, view, 640f, 360f, 2f, car)
        assertEquals(1.0, zoomIn.metersPerPixel!!, 1e-9)
        assertEquals(view.centre.lat, zoomIn.centre!!.lat, 1e-9)
        assertEquals(view.centre.lon, zoomIn.centre!!.lon, 1e-9)

        val maxOut = CarCamera.afterScale(CarCamera.FOLLOW, view, 640f, 360f, 0.001f, car)
        assertEquals(CarCamera.MAX_MPP, maxOut.metersPerPixel!!, 1e-9)
        val maxIn = CarCamera.afterScale(CarCamera.FOLLOW, view, 640f, 360f, 1000f, car)
        assertEquals(CarCamera.MIN_MPP, maxIn.metersPerPixel!!, 1e-9)

        // A degenerate factor leaves the camera untouched (no accidental manual mode).
        assertSame(CarCamera.FOLLOW, CarCamera.afterScale(CarCamera.FOLLOW, view, 0f, 0f, 0f, car))
        assertSame(CarCamera.FOLLOW, CarCamera.afterScale(CarCamera.FOLLOW, view, 0f, 0f, Float.NaN, car))
    }

    @Test
    fun scale_keepsTheFocusedGroundPointUnderTheFingers() {
        val view = followView()
        val focusX = 320f
        val focusY = 520f
        val focusGeo = CarProjection.offsetMeters(
            view.centre, view.bearingDeg,
            rightMeters = (focusX - view.widthPx / 2f) * view.metersPerPixel,
            forwardMeters = -(focusY - view.heightPx / 2f) * view.metersPerPixel
        )
        val cam = CarCamera.afterScale(CarCamera.FOLLOW, view, focusX, focusY, 2f, car)
        val after = camView(view, cam).projection().project(focusGeo)
        assertEquals(focusX, after.x, 1f)
        assertEquals(focusY, after.y, 1f)
    }

    @Test
    fun autoRecenter_returnsToFollowOnlyAfterTheCarDroveAway() {
        val view = followView()
        val cam = CarCamera.afterScroll(CarCamera.FOLLOW, view, dx = 60f, dy = 0f, car = car)

        // Stationary: the inspected map stays.
        assertEquals(cam, CarCamera.autoRecentered(cam, car))
        // ~89 m away: still inspecting.
        assertEquals(cam, CarCamera.autoRecentered(cam, LatLon(car.lat + 0.0008, car.lon)))
        // ~223 m away: back to the follow camera.
        assertEquals(CarCamera.FOLLOW, CarCamera.autoRecentered(cam, LatLon(car.lat + 0.002, car.lon)))
        // Follow camera is unaffected; without a GPS fix a manual camera keeps its pose, and
        // the first fix it sees becomes the recenter reference.
        assertEquals(CarCamera.FOLLOW, CarCamera.autoRecentered(CarCamera.FOLLOW, LatLon(car.lat + 0.002, car.lon)))
        val noFix = cam.copy(gestureAt = null)
        assertEquals(noFix, CarCamera.autoRecentered(noFix, null))
        val anchored = CarCamera.autoRecentered(noFix, car)
        assertTrue(anchored.manual)
        assertEquals(car, anchored.gestureAt)
    }

    @Test
    fun resolve_withoutFixStillRendersAManualCamera() {
        assertNull(CarView.resolve(null, 0.0, null, CarCamera.FOLLOW, 1280f, 720f))
        val manual = CarCamera(centre = car, metersPerPixel = 3.0, bearingDeg = 45.0)
        val view = CarView.resolve(null, 0.0, null, manual, 1280f, 720f)!!
        assertEquals(car, view.centre)
        assertEquals(45.0, view.bearingDeg, 1e-9)
        assertEquals(3.0, view.metersPerPixel, 1e-9)
    }

    /** The CarView a manual camera resolves to (same size as [base]). */
    private fun camView(base: CarView, camera: CarCamera): CarView =
        CarView(
            centre = camera.centre ?: base.centre,
            bearingDeg = camera.bearingDeg ?: base.bearingDeg,
            metersPerPixel = camera.metersPerPixel ?: base.metersPerPixel,
            widthPx = base.widthPx,
            heightPx = base.heightPx
        )
}
