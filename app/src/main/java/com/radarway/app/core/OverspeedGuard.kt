package com.radarway.app.core

/** What the UI should do on this tick. */
enum class OverspeedSignal { NONE, STARTED, ACTIVE, ENDED }

/**
 * Pure overspeed state machine. Overspeeding = speed known, limit known and
 * `speedKmh > limitKmh + toleranceKmh`. STARTED is emitted exactly once per overspeed event
 * (the moment it begins); ACTIVE on following ticks while it lasts; ENDED once when it stops.
 * A new event re-arms only after the driver has been under the limit for [rearmUnderMs].
 *
 * Android-free and deterministic: the caller supplies [update]'s `nowMs`.
 */
class OverspeedGuard(private val rearmUnderMs: Long = 4_000L) {

    private var eventActive: Boolean = false
    private var armed: Boolean = true
    private var underSinceMs: Long? = null

    /** True while the guard is inside an active overspeed event (flashing has been triggered). */
    val active: Boolean get() = eventActive

    /**
     * Feeds one tick into the state machine.
     *
     * Missing/non-finite speed, a null or non-positive limit, and out-of-range speed
     * (< 0 or > 400 km/h) all count as NOT overspeeding. When an event stops, ENDED is
     * emitted once and the guard stays unarmed until the driver has been under the limit
     * for [rearmUnderMs]; going over again inside that window emits ACTIVE without a new
     * STARTED.
     */
    fun update(speedKmh: Double?, limitKmh: Int?, nowMs: Long, toleranceKmh: Int): OverspeedSignal {
        if (isOverspeeding(speedKmh, limitKmh, toleranceKmh)) {
            underSinceMs = null
            if (eventActive) return OverspeedSignal.ACTIVE
            if (!armed) {
                eventActive = true
                return OverspeedSignal.ACTIVE
            }
            eventActive = true
            armed = false
            return OverspeedSignal.STARTED
        }

        if (eventActive) {
            eventActive = false
            armed = false
            underSinceMs = nowMs
            return OverspeedSignal.ENDED
        }

        if (!armed) {
            val since = underSinceMs ?: nowMs.also { underSinceMs = it }
            if (nowMs - since >= rearmUnderMs) armed = true
        }
        return OverspeedSignal.NONE
    }

    /**
     * Pure predicate, no state. True when the speed and limit are known, the limit is
     * positive, the speed is finite and within 0..400 km/h, and
     * `speedKmh > limitKmh + toleranceKmh` (tolerance coerced to >= 0).
     */
    fun isOverspeeding(speedKmh: Double?, limitKmh: Int?, toleranceKmh: Int): Boolean {
        if (speedKmh == null || limitKmh == null) return false
        if (limitKmh <= 0) return false
        if (!speedKmh.isFinite() || speedKmh < 0.0 || speedKmh > 400.0) return false
        val tolerance = toleranceKmh.coerceAtLeast(0)
        return speedKmh > limitKmh + tolerance
    }

    /** Clears all state: no active event and fully re-armed. */
    fun reset() {
        eventActive = false
        armed = true
        underSinceMs = null
    }
}
