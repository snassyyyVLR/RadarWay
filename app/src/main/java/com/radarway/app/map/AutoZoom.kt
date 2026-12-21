package com.radarway.app.map

/**
 * Dynamic driving zoom: the map zooms in inside built-up areas (speed limit ≤ 50 km/h and below)
 * and zooms out progressively on bigger roads (80 → 130 km/h) so the driver sees further ahead
 * without losing orientation. The current road's speed limit drives the zoom when the app knows
 * it; otherwise the current speed is used instead.
 *
 * Pure and deterministic, so unit-tested on the JVM.
 */
object AutoZoom {
    /** Zoom used when nothing is known about the road or the speed. */
    const val DEFAULT_ZOOM = 16.5
    const val MIN_ZOOM = 13.5
    const val MAX_ZOOM = 17.8

    /** Per-frame easing factor (≈30 Hz loop): ~95 % of a change is applied in ~2 s. */
    const val EASE_ALPHA = 0.05

    /** Zoom for a road speed limit in km/h: tighter in town, wider on motorways. */
    fun zoomForLimit(limitKmh: Double): Double = clamp(
        when {
            limitKmh <= 0.0 -> DEFAULT_ZOOM
            limitKmh <= 50.0 -> 16.8
            limitKmh <= 70.0 -> 16.2
            limitKmh <= 80.0 -> 15.8
            limitKmh <= 90.0 -> 15.4
            limitKmh <= 100.0 -> 15.0
            limitKmh <= 110.0 -> 14.5
            else -> 14.0
        }
    )

    /** Zoom for the current speed in km/h (used when the road's limit is unknown). */
    fun zoomForSpeed(speedKmh: Double): Double = clamp(
        when {
            speedKmh < 25.0 -> 17.4
            speedKmh < 50.0 -> 16.8
            speedKmh < 80.0 -> 15.8
            speedKmh < 100.0 -> 15.0
            speedKmh < 120.0 -> 14.5
            else -> 14.0
        }
    )

    /**
     * Target zoom for the current [speedKmh] and the road's [speedLimitKmh] (null/<= 0 when
     * unknown). The limit wins when known — it describes the road class better than the
     * momentary speed (stopped at a red light in town stays at town zoom, a jam on a motorway
     * stays at motorway zoom); otherwise the speed is used; otherwise [DEFAULT_ZOOM].
     */
    fun targetZoom(speedKmh: Double?, speedLimitKmh: Int?): Double {
        val limit = speedLimitKmh?.takeIf { it > 0 }?.toDouble()
        if (limit != null) return zoomForLimit(limit)
        val speed = speedKmh?.takeIf { it.isFinite() } ?: return DEFAULT_ZOOM
        return zoomForSpeed(speed)
    }

    /** Eases [current] towards [target] by [alpha] (per update), clamped to the allowed range. */
    fun approach(current: Double, target: Double, alpha: Double = EASE_ALPHA): Double {
        if (!current.isFinite()) return clamp(target)
        if (!target.isFinite()) return clamp(current)
        val a = if (alpha.isFinite()) alpha.coerceIn(0.0, 1.0) else EASE_ALPHA
        val next = current + (target - current) * a
        return if (kotlin.math.abs(target - next) < 0.01) target else clamp(next)
    }

    private fun clamp(zoom: Double): Double =
        if (!zoom.isFinite()) DEFAULT_ZOOM else zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
}
