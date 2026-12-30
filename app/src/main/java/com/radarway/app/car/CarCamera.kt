package com.radarway.app.car

import com.radarway.app.core.LatLon

/**
 * One resolved camera frame of the car map: the snapshot's camera target ([centre] at the
 * screen centre), [bearingDeg] (heading-up) and the ground scale. Both the MapLibre snapshot
 * and the Canvas overlay projection are built from this one object, so they cannot drift apart.
 */
data class CarView(
    val centre: LatLon,
    val bearingDeg: Double,
    val metersPerPixel: Double,
    val widthPx: Float,
    val heightPx: Float,
    /** Visible area of the surface (multi-view window / insets), or null for the whole surface. */
    val viewport: CarBox? = null
) {
    /** MapLibre Web-Mercator zoom of this view. */
    fun zoom(): Double = CarProjection.zoomFor(centre.lat, metersPerPixel)

    /** Overlay projection: [centre] is drawn at the anchor of the viewport, the same as the snapshot. */
    fun projection(): CarProjection =
        CarProjection(centre, bearingDeg, metersPerPixel, widthPx, heightPx, viewport = viewport)

    companion object {
        /**
         * Resolves the view from the car state and the user's [camera] choice. Follow mode
         * (no manual centre) anchors on [position], placing the car at
         * [CarProjection.CAR_Y_FRACTION] of the viewport's height; returns null while there is
         * no position to anchor on.
         */
        fun resolve(
            position: LatLon?,
            frameHeadingDeg: Double,
            frameSpeedMps: Double?,
            camera: CarCamera,
            widthPx: Float,
            heightPx: Float,
            viewport: CarBox? = null
        ): CarView? {
            val heading = camera.bearingDeg ?: frameHeadingDeg
            val mpp = camera.metersPerPixel ?: CarProjection.metersPerPixelForSpeed(frameSpeedMps)
            val viewportHeight = viewport?.height ?: heightPx
            val centre = camera.centre ?: position?.let {
                CarProjection.centreFor(it, heading, mpp, viewportHeight, CarProjection.CAR_Y_FRACTION)
            } ?: return null
            return CarView(centre, heading, mpp, widthPx, heightPx, viewport)
        }
    }
}

/**
 * User camera state of the car map. [FOLLOW] (the default) anchors the view to the car; a
 * pan/pinch gesture switches to manual (fixed centre, zoom and bearing) until the user taps
 * the map or the car has driven away from where the gesture happened.
 *
 * Pure Kotlin (no Android, no clock), unit-tested in `CarCameraTest`.
 */
data class CarCamera(
    val centre: LatLon? = null,
    val metersPerPixel: Double? = null,
    val bearingDeg: Double? = null,
    /** Car position when the last gesture happened (reference for the automatic recenter). */
    val gestureAt: LatLon? = null
) {
    val manual: Boolean get() = centre != null

    companion object {
        /** Follow camera: anchored on the car, heading-up, zoom from the driving speed. */
        val FOLLOW = CarCamera()

        /** Manual zoom range: ~640 m to ~26 km across a 1280 px surface. */
        const val MIN_MPP = 0.5
        const val MAX_MPP = 20.0

        /** Follow mode resumes once the car moved this far from where the gesture happened. */
        const val RECENTER_MOVE_METERS = 150.0

        fun clampMpp(value: Double): Double =
            if (!value.isFinite()) MIN_MPP else value.coerceIn(MIN_MPP, MAX_MPP)

        /**
         * Finger drag: the map content is moved by ([dx], [dy]) screen pixels (right / down);
         * enters manual mode at the view's current centre, zoom and bearing.
         */
        fun afterScroll(camera: CarCamera, view: CarView, dx: Float, dy: Float, car: LatLon?): CarCamera =
            CarCamera(
                centre = CarProjection.panned(view.centre, dx, dy, view.bearingDeg, view.metersPerPixel),
                metersPerPixel = view.metersPerPixel,
                bearingDeg = view.bearingDeg,
                gestureAt = car
            )

        /**
         * Pinch zoom around ([focusX], [focusY]) with [factor] (> 1 zooms in); the ground point
         * under the fingers stays put. The zoom is clamped to [MIN_MPP]..[MAX_MPP].
         */
        fun afterScale(
            camera: CarCamera,
            view: CarView,
            focusX: Float,
            focusY: Float,
            factor: Float,
            car: LatLon?
        ): CarCamera {
            if (!factor.isFinite() || factor <= 0f) return camera
            val newMpp = clampMpp(view.metersPerPixel / factor)
            // Effective factor after clamping, so the focus point still stays under the fingers.
            val applied = (view.metersPerPixel / newMpp).toFloat()
            val proj = view.projection()
            val centre = CarProjection.zoomedAround(
                centre = view.centre,
                focusX = focusX,
                focusY = focusY,
                scaleFactor = applied,
                headingDeg = view.bearingDeg,
                metersPerPixel = view.metersPerPixel,
                widthPx = view.widthPx,
                heightPx = view.heightPx,
                anchorX = proj.anchorX,
                anchorY = proj.anchorY
            )
            return CarCamera(
                centre = centre,
                metersPerPixel = newMpp,
                bearingDeg = view.bearingDeg,
                gestureAt = car
            )
        }

        /**
         * Resumes follow mode once the car has driven [RECENTER_MOVE_METERS] away from where the
         * gesture happened; a stationary car keeps the inspected map. A manual camera without a
         * gesture reference (no fix when it was panned) takes the first known fix as reference.
         */
        fun autoRecentered(camera: CarCamera, car: LatLon?): CarCamera {
            if (!camera.manual) return camera
            val now = car ?: return camera
            val reference = camera.gestureAt ?: return camera.copy(gestureAt = now)
            return if (CarProjection.distanceMeters(reference, now) >= RECENTER_MOVE_METERS) FOLLOW else camera
        }
    }
}
