package com.radarway.app.audio

import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.ControlZones
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.dedupeKey

/**
 * One alert (or one group of closely spaced alerts of the exact same [AlertType]) that is
 * currently inside the proximity rings.
 *
 * When several alerts of the same type are within [ProximityEngine.GROUP_DISTANCE_METERS] of
 * each other, the nearest one becomes the representative of the group: its [alert],
 * [alertKey], [distanceMeters], [level] and [bearingDeg] are kept and the other alerts are
 * folded into [groupCount] / [groupKeys].
 *
 * @property alertKey stable key of [alert] (see [alertKey]); for a grouped state this is the
 *   representative's key and is used by [BeeperPolicy] to remember which alerts were already
 *   announced.
 * @property distanceMeters straight-line distance from the driver to the alert (for a grouped
 *   state, the distance to the representative).
 * @property level colour ring the alert currently falls in.
 * @property bearingDeg bearing from the driver to the alert, degrees clockwise from true north.
 * @property groupCount number of alerts merged into this state, including the representative
 *   (1 when the state is not grouped).
 * @property groupKeys stable keys of all alerts merged into this state, starting with
 *   [alertKey] (the representative) in ascending distance order; just `listOf(alertKey)` when
 *   the state is not grouped.
 */
data class ProximityState(
    val alertKey: String,
    val alert: SabreAlert,
    val distanceMeters: Double,
    val level: ProximityLevel,
    val bearingDeg: Double,
    val groupCount: Int = 1,
    val groupKeys: List<String> = listOf(alertKey)
)

/**
 * Pure proximity evaluation: turns "driver position + alerts + thresholds" into the ordered list
 * of alerts inside the green ring. No Android, no coroutines, no clock, no mutable state.
 */
class ProximityEngine {

    companion object {
        /**
         * Maximum straight-line distance, in metres, between two alerts of the exact same
         * [AlertType] for the farther one to be merged into the nearer one's group.
         *
         * The same hazard reported by several users, or two cameras a few dozen metres apart,
         * is one thing on the proximity panel; 75 m merges those duplicates while keeping alerts
         * belonging to separate junctions (typically a few hundred metres apart) distinct.
         */
        const val GROUP_DISTANCE_METERS = 75.0
    }

    /** Stable key of an alert for proximity bookkeeping: `(alert_source, alert_id)`. */
    fun alertKey(alert: SabreAlert): String = alert.dedupeKey()

    /**
     * Evaluates every alert against the thresholds in [settings].
     *
     * Alerts farther than [AppSettings.greenDistanceMeters] (or alerts without a fix, when
     * [driver] is null or not finite) are left out. The result is sorted by distance ascending.
     *
     * In-range alerts are then grouped: walking them in ascending distance order, a state is
     * merged into an existing group when that group's representative has the same exact
     * [AlertType] and lies within [GROUP_DISTANCE_METERS] (straight-line) of it. The nearest
     * alert of each group stays as the representative (its key, distance, level, bearing and
     * alert); the merged state is dropped and counted in [ProximityState.groupCount] /
     * [ProximityState.groupKeys]. Grouping compares against the representative only, so it
     * never chains transitively. The result remains sorted by representative distance ascending.
     */
    fun evaluate(
        driver: LatLon?,
        alerts: List<SabreAlert>,
        settings: AppSettings,
        nowMs: Long
    ): List<ProximityState> {
        if (driver == null || !driver.lat.isFinite() || !driver.lon.isFinite()) return emptyList()
        val out = ArrayList<ProximityState>(alerts.size)
        for (alert in alerts) {
            if (!alert.lat.isFinite() || !alert.lon.isFinite()) continue
            val raw = Geo.distanceMeters(driver, alert.latLon)
            if (!raw.isFinite()) continue
            // Legal-edition zone alert: the distance is measured to the road section (0 on the
            // road corridor, i.e. inside the zone) — never a countdown to a camera point.
            val distance = when {
                alert.zonePath.size >= 2 -> {
                    val toPath = ControlZones.distanceToPath(driver, alert.zonePath)
                    if (!toPath.isFinite()) continue
                    (toPath - ControlZones.CORRIDOR_M).coerceAtLeast(0.0)
                }
                alert.zoneRadiusMeters > 0.0 -> (raw - alert.zoneRadiusMeters).coerceAtLeast(0.0)
                else -> raw
            }
            val level = settings.levelFor(distance) ?: continue
            out += ProximityState(
                alertKey = alertKey(alert),
                alert = alert,
                distanceMeters = distance,
                level = level,
                bearingDeg = Geo.bearingDeg(driver, alert.latLon)
            )
        }
        out.sortWith(compareBy<ProximityState> { it.distanceMeters }.thenBy { it.alertKey })
        return groupStates(out)
    }

    /**
     * Merges same-type [states] (already sorted by distance ascending) that are within
     * [GROUP_DISTANCE_METERS] of their group's representative. Never transitive: a candidate is
     * only compared against representatives, never against already-merged members.
     */
    private fun groupStates(sorted: List<ProximityState>): List<ProximityState> {
        val groups = ArrayList<ProximityState>(sorted.size)
        for (state in sorted) {
            var merged = false
            for (i in groups.indices) {
                val rep = groups[i]
                if (rep.alert.type != state.alert.type) continue
                val apart = Geo.distanceMeters(rep.alert.latLon, state.alert.latLon)
                if (apart <= GROUP_DISTANCE_METERS) {
                    groups[i] = rep.copy(
                        groupCount = rep.groupCount + 1,
                        groupKeys = rep.groupKeys + state.alertKey
                    )
                    merged = true
                    break
                }
            }
            if (!merged) groups += state
        }
        return groups
    }

    /**
     * Alerts whose level is newly reached compared to [previous]: a key that was not previously
     * tracked, or one whose level rank increased (the driver got closer). Order follows [current].
     */
    fun detectNewEntries(
        previous: Map<String, ProximityLevel>,
        current: List<ProximityState>
    ): List<ProximityState> = current.filter { state ->
        val before = previous[state.alertKey]
        before == null || state.level.rank > before.rank
    }
}

/**
 * Stateless-beeps-on-tick policy. [BeeperPolicy] remembers, per alert key, the last announced
 * level and the time of the last beep, and decides on every tick which alerts should sound.
 *
 * Rules (all evaluated per alert in [onTick]):
 *  - the master switch [AppSettings.beepEnabled] is off → nothing ever beeps;
 *  - the alert type is muted ([AppSettings.isBeepEnabledFor]) → never beeps;
 *  - the effective sound ([AppSettings.soundFor]) is [AlertSound.SILENT] → never beeps;
 *  - the alert is a radar or police report ([AlertCategory.CAMERA] / [AlertCategory.POLICE]),
 *    [AppSettings.cameraBeepOnlyWhenSpeeding] is on, and the driver's speed is below the alert's
 *    limit (its own VMA / SABRE limit, else the road limit) minus
 *    [AppSettings.overspeedToleranceKmh] → muted, so radars and police only beep near the speed
 *    they allow;
 *  - the alert is farther than [AppSettings.beepDistanceMeters] → forgotten, so coming back inside
 *    the beep distance later counts as a first entry;
 *  - otherwise the alert beeps when (a) it is seen for the first time, (b) its level rank
 *    increased since the last tick, or (c) the distance-dependent repeat interval elapsed since its
 *    last beep while it is still inside the beep distance (see [repeatIntervalMs]: the closer the
 *    alert, the faster the beeps — down to [URGENT_INTERVAL_MS] inside [URGENT_DISTANCE_M]).
 *
 * Deterministic for a given clock and tick sequence, so it is unit-testable on the JVM.
 */
class BeeperPolicy(private val nowMs: () -> Long = { System.currentTimeMillis() }) {

    companion object {
        /** Inside this distance the beeps come at [URGENT_INTERVAL_MS] — a rapid blast. */
        const val URGENT_DISTANCE_M: Double = 150.0

        /** Fastest repeat interval (milliseconds) for an alert right on top of the driver. */
        const val URGENT_INTERVAL_MS: Long = 200L

        /**
         * Repeat interval for an alert at [distanceMeters], in milliseconds.
         *
         * [AppSettings.beepRepeatSeconds] is the *slowest* interval, reached at
         * [AppSettings.beepDistanceMeters] (the edge of the beep zone). As the alert gets closer the
         * interval shrinks quadratically — e.g. with a 500 m beep zone and a 10 s repeat: ≈ 5 s at
         * 400 m, ≈ 2 s at 300 m, 0.2 s inside 150 m — so a camera or police car right ahead
         * produces a rapid blast instead of a polite reminder. Never longer than the configured
         * repeat; a configured 0 keeps "every tick".
         */
        fun repeatIntervalMs(distanceMeters: Double, settings: AppSettings): Long {
            val base = settings.beepRepeatSeconds.coerceAtLeast(0).toLong() * 1_000L
            if (base <= URGENT_INTERVAL_MS) return base
            val beepDistance = settings.beepDistanceMeters.coerceAtLeast(1).toDouble()
            val distance = if (distanceMeters.isFinite()) distanceMeters.coerceAtLeast(0.0) else beepDistance
            if (distance <= URGENT_DISTANCE_M) return URGENT_INTERVAL_MS
            val span = (beepDistance - URGENT_DISTANCE_M).coerceAtLeast(1.0)
            val t = ((distance - URGENT_DISTANCE_M) / span).coerceIn(0.0, 1.0)
            val ramp = URGENT_INTERVAL_MS + (base - URGENT_INTERVAL_MS) * t * t
            return ramp.toLong().coerceIn(URGENT_INTERVAL_MS, base)
        }

        /** Radar and police alerts are the ones gated by the speed gate ("beep only when speeding"). */
        fun isSpeedGated(category: AlertCategory): Boolean =
            category == AlertCategory.CAMERA || category == AlertCategory.POLICE

        /**
         * Speed the alert is judged against: the alert's own limit (official radar VMA, SABRE
         * speed limit) when known, else the current road's speed limit. Null = unknown.
         */
        fun alertLimitKmh(alert: SabreAlert, roadLimitKmh: Int?): Int? =
            alert.speedLimitKmh?.takeIf { it > 0 } ?: roadLimitKmh?.takeIf { it > 0 }

        /**
         * True when [speedKmh] is close to [limitKmh]: at or above the limit minus the overspeed
         * tolerance (default 5 km/h → 75+ in an 80 zone). An unknown or non-finite speed never
         * passes the gate.
         */
        fun withinLimitMargin(speedKmh: Double?, limitKmh: Int, toleranceKmh: Int): Boolean {
            if (speedKmh == null || !speedKmh.isFinite()) return false
            return speedKmh >= limitKmh - toleranceKmh.coerceAtLeast(0)
        }
    }

    /** What should sound for one alert. */
    data class BeepEvent(
        val alertKey: String,
        val type: AlertType,
        val sound: AlertSound,
        val level: ProximityLevel,
        val distanceMeters: Double
    )

    private class Seen(var level: ProximityLevel, var lastBeepMs: Long)

    private val seen = HashMap<String, Seen>()

    /** Zone alert keys the driver is currently inside (legal edition: one chime per entry). */
    private val zoneInside = HashSet<String>()

    /**
     * Processes one proximity tick. [states] is the output of [ProximityEngine.evaluate] for the
     * same tick (ordered or not). Returns the beeps to play, in the order of [states].
     *
     * With `settings.cameraBeepOnlyWhenSpeeding` (default on) radar and police alerts only beep
     * when the driver is close to the speed they allow: [speedKmh] at or above the alert's own
     * limit (official radar VMA / SABRE speed limit, else [roadLimitKmh]) minus
     * `settings.overspeedToleranceKmh`. A missing speed or limit never silences the alert.
     */
    fun onTick(
        states: List<ProximityState>,
        settings: AppSettings,
        speedKmh: Double? = null,
        roadLimitKmh: Int? = null
    ): List<BeepEvent> {
        val now = nowMs()
        val presentKeys = HashSet<String>(states.size * 2)
        val events = ArrayList<BeepEvent>()

        if (!settings.beepEnabled) {
            // Master off: announce nothing and forget everything, so re-enabling re-announces.
            seen.clear()
            zoneInside.clear()
            return emptyList()
        }

        val beepDistance = settings.beepDistanceMeters.toDouble()

        for (state in states) {
            val key = state.alertKey
            presentKeys += key
            // Legal-edition control zone: ONE neutral chime when the driver enters the zone
            // (distance 0 = inside) — no approaching beeps, no repeats while inside, no urgent
            // ramp, and no speed gate. Silent again until the next zone entry.
            if (state.alert.type == AlertType.ZONE_CONTROL) {
                val inside = state.distanceMeters <= 0.0
                val wasInside = key in zoneInside
                if (inside) zoneInside.add(key) else zoneInside.remove(key)
                if (inside && !wasInside) {
                    val zoneSound = settings.soundFor(state.alert.type)
                    if (settings.isBeepEnabledFor(state.alert.type) && zoneSound != AlertSound.SILENT) {
                        events += BeepEvent(
                            alertKey = key,
                            type = state.alert.type,
                            sound = zoneSound,
                            level = state.level,
                            distanceMeters = state.distanceMeters
                        )
                    }
                }
                continue
            }
            if (state.distanceMeters > beepDistance) {
                // Too far to beep: forget the key so that coming back inside re-announces it.
                seen.remove(key)
                continue
            }
            val type = state.alert.type
            if (settings.cameraBeepOnlyWhenSpeeding && isSpeedGated(state.alert.category)) {
                val limit = alertLimitKmh(state.alert, roadLimitKmh)
                if (limit != null && speedKmh != null && speedKmh.isFinite() &&
                    !withinLimitMargin(speedKmh, limit, settings.overspeedToleranceKmh)
                ) {
                    // Radars and police only beep close to the allowed speed; forget the key so
                    // that speeding up inside the beep zone announces the alert right away.
                    seen.remove(key)
                    continue
                }
            }
            val sound = settings.soundFor(type)
            val audible = settings.isBeepEnabledFor(type) && sound != AlertSound.SILENT
            if (!audible) {
                // The key is still tracked (presentKeys) so its announced level does not reset
                // while it stays in range, but it never produces a sound.
                seen.remove(key)
                continue
            }
            val before = seen[key]
            val upgrade = before != null && state.level.rank > before.level.rank
            val firstEntry = before == null
            val repeatMs = repeatIntervalMs(state.distanceMeters, settings)
            val dueForRepeat = before != null && now - before.lastBeepMs >= repeatMs
            val beep = when {
                firstEntry -> true
                upgrade -> true
                dueForRepeat -> true
                else -> false
            }
            if (beep) {
                events += BeepEvent(
                    alertKey = key,
                    type = type,
                    sound = sound,
                    level = state.level,
                    distanceMeters = state.distanceMeters
                )
            }
            seen[key] = Seen(level = state.level, lastBeepMs = if (beep) now else (before?.lastBeepMs ?: now))
        }

        // Forget keys that are no longer present in this tick (alert removed or beyond green).
        if (seen.size > presentKeys.size) {
            val it = seen.keys.iterator()
            while (it.hasNext()) {
                if (it.next() !in presentKeys) it.remove()
            }
        } else {
            seen.keys.removeAll { it !in presentKeys }
        }
        return events
    }

    /** Drops all memory (e.g. when the driver position is lost or the service is reset). */
    fun reset() {
        seen.clear()
        zoneInside.clear()
    }

    /** Number of alert keys currently remembered (for tests/diagnostics). */
    fun trackedCount(): Int = seen.size
}
