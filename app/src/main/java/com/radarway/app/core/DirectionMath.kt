package com.radarway.app.core

import kotlin.math.abs

/**
 * Pure "opposite direction" filter for proximity alerts.
 *
 * The [AlertRelevance] filter decides whether an alert sits on the road being driven. On a
 * dual carriageway both directions lie on the same road corridor, so an alert on the opposite
 * carriageway — or one the driver has already passed — still passes the on-road check. This
 * object adds the missing direction test so those alerts can be ignored.
 *
 * Two independent signals are used:
 *
 *  1. **The alert's own declared direction** ([SabreAlert.headingDeg]): the SABRE wire field
 *     `heading_deg`, in degrees clockwise from true north, declared travel direction of the
 *     alert. RawWay/plugin parsing turns the `-720.0` "unknown" sentinel, out-of-range values
 *     and absent fields into `null` (see `sabre/SabreMessages.kt`). When present, an alert is
 *     kept only when its heading is within [MAX_ALERT_HEADING_DELTA_DEG] of the driver's
 *     heading; beyond that it refers to the other direction of travel. This test applies at any
 *     speed: a stationary alert or one just passed still has a direction.
 *  2. **Geometry** (only when the alert declares no heading): when the driver is actually moving
 *     ([MIN_SPEED_MPS] or faster, because heading is unreliable at walking pace / when stopped),
 *     an alert whose bearing from the driver deviates from the driver's heading by more than
 *     [MAX_BEHIND_ANGLE_DEG] lies behind the driver (or on the opposite carriageway) and is
 *     dropped.
 *
 * Fail-safe rules — the filter never makes the app go blind:
 *  - driver heading unknown or non-finite -> `false` (keep the alert);
 *  - driver or alert coordinates non-finite -> `false`;
 *  - driver speed unknown / non-finite / below [MIN_SPEED_MPS] without an alert heading ->
 *    `false`;
 *  - driver and alert at (almost) the same position without an alert heading -> `false`
 *    (bearing to self is undefined).
 *
 * Pure Kotlin, no Android imports, fully unit-testable on the JVM.
 */
object DirectionMath {

    /** Below this speed (m/s) the driver heading is unreliable and the direction filter is skipped. */
    const val MIN_SPEED_MPS: Double = 5.0

    /** Bearing (driver -> alert) vs driver heading beyond this angle = behind / opposite. */
    const val MAX_BEHIND_ANGLE_DEG: Double = 100.0

    /** Alert-declared heading vs driver heading beyond this angle = opposite direction. */
    const val MAX_ALERT_HEADING_DELTA_DEG: Double = 90.0

    /** Below this distance (metres) the bearing from driver to alert is not meaningful. */
    private const val MIN_BEARING_DISTANCE_M = 1.0

    /**
     * True when [alert] should be ignored for proximity alerts because it refers to the opposite
     * direction of travel or lies behind the driver.
     *
     * @param driver driver position; returned `false` when either coordinate is non-finite.
     * @param headingDeg driver travel heading in degrees clockwise from north, or `null` when
     *   unknown. Unknown / non-finite heading -> `false` (never go blind).
     * @param speedMps driver speed in m/s, or `null` when unknown. Used only when the alert has
     *   no declared heading; non-finite values are treated as unknown.
     * @param alert the alert to test. Non-finite alert coordinates -> `false`.
     *
     * Rules, in order:
     *  1. Non-finite driver or alert coordinates, or unknown / non-finite driver heading ->
     *     `false`.
     *  2. If the alert declares a heading (SABRE `headingDeg`, finite): it is kept only when
     *     within [MAX_ALERT_HEADING_DELTA_DEG] of the driver's heading; otherwise it is opposite
     *     -> `true`. This rule applies at any speed: a stationary alert or a passed one still
     *     has a direction. The boundary (delta exactly 90°) is kept.
     *  3. Otherwise (no alert heading): only when the driver is moving (`speedMps` finite and
     *     `>= MIN_SPEED_MPS`) and the bearing from the driver to the alert is more than
     *     [MAX_BEHIND_ANGLE_DEG] off the driver's heading -> `true` (the boundary, exactly 100°,
     *     is kept). A zero-length vector (alert at the driver's position) is kept.
     */
    fun isOppositeDirection(
        driver: LatLon,
        headingDeg: Double?,
        speedMps: Float?,
        alert: SabreAlert
    ): Boolean {
        if (!isFinitePoint(driver)) return false
        val alertPoint = alert.latLon
        if (!isFinitePoint(alertPoint)) return false
        val heading = headingDeg?.takeIf { it.isFinite() } ?: return false

        val alertHeading = alert.headingDeg?.takeIf { it.isFinite() }
        if (alertHeading != null) {
            val delta = abs(Geo.angleDeltaDeg(heading, alertHeading))
            return delta > MAX_ALERT_HEADING_DELTA_DEG
        }

        val speed = speedMps?.takeIf { it.isFinite() }?.toDouble() ?: return false
        if (speed < MIN_SPEED_MPS) return false

        val distance = Geo.distanceMeters(driver, alertPoint)
        if (!distance.isFinite() || distance < MIN_BEARING_DISTANCE_M) return false
        val bearing = Geo.bearingDeg(driver, alertPoint)
        if (!bearing.isFinite()) return false
        val delta = abs(Geo.angleDeltaDeg(heading, bearing))
        return delta > MAX_BEHIND_ANGLE_DEG
    }

    /**
     * [alerts] without the opposite-direction ones, preserving their original order.
     *
     * Returns [alerts] itself (same list instance) when it is empty, and also when nothing had
     * to be dropped, so callers doing cheap identity comparisons keep working.
     */
    fun filterRelevant(
        driver: LatLon,
        headingDeg: Double?,
        speedMps: Float?,
        alerts: List<SabreAlert>
    ): List<SabreAlert> {
        if (alerts.isEmpty()) return alerts
        val out = ArrayList<SabreAlert>(alerts.size)
        for (alert in alerts) {
            if (!isOppositeDirection(driver, headingDeg, speedMps, alert)) out += alert
        }
        return if (out.size == alerts.size) alerts else out
    }

    private fun isFinitePoint(point: LatLon): Boolean =
        point.lat.isFinite() && point.lon.isFinite()
}
