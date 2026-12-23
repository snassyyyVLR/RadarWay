package com.radarway.app.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure harsh-manoeuvre detector for the Driver Score accelerometer path.
 *
 * Input: linear acceleration in the WORLD frame (east, north, up, m/s² — gravity removed), the GPS
 * course over ground and the GPS speed (km/h). The horizontal acceleration is smoothed with a
 * first-order low-pass filter (the first sample that passes the gate initialises the filter to
 * its raw value, then `filtered += alpha × (raw − filtered)`) and projected on the driving
 * direction (`courseDeg` clockwise from north):
 *
 * - `longitudinal = east·sin(course) + north·cos(course)`:
 *   braking when `longitudinal < −brakeThresholdMps2`,
 *   acceleration when `longitudinal > +accelThresholdMps2`;
 * - `lateral = east·cos(course) − north·sin(course)`:
 *   cornering when `|lateral| > cornerThresholdMps2`.
 *
 * A manoeuvre fires once its condition has held for [minDurationMs]; two events of the same type
 * are at least [cooldownMs] apart. After an event the condition must drop (go false for a sample)
 * before it can arm again, so one long sustained braking counts once. At most one event is
 * returned per sample, checked in the order BRAKING, ACCELERATION, CORNERING.
 *
 * Gate: without a finite course and a finite speed above [minSpeedKmh] no manoeuvre can start or
 * continue — all "since" timers are cleared (cooldowns are kept). Non-finite acceleration
 * components and timestamps that do not advance are ignored entirely.
 *
 * Android-free and deterministic: the caller supplies sample timestamps in milliseconds.
 */
class HarshEventDetector(
    private val accelThresholdMps2: Double = 2.5,
    private val brakeThresholdMps2: Double = 3.0,
    private val cornerThresholdMps2: Double = 3.2,
    private val minDurationMs: Long = 400L,
    private val cooldownMs: Long = 2000L,
    private val minSpeedKmh: Double = 20.0,
    private val smoothingAlpha: Double = 0.3
) {

    /** Per-type timer, latch and cooldown. */
    private class Trigger {
        var sinceMs: Long? = null
        var cooldownUntilMs: Long = Long.MIN_VALUE
        var latched: Boolean = false

        fun resetSince() {
            sinceMs = null
        }

        fun reset() {
            sinceMs = null
            cooldownUntilMs = Long.MIN_VALUE
            latched = false
        }

        /** Arms/advances the condition timer; true exactly at the sample that emits the event. */
        fun evaluate(active: Boolean, timestampMs: Long, minDurationMs: Long, cooldownMs: Long): Boolean {
            if (!active) {
                sinceMs = null
                latched = false
                return false
            }
            if (latched) return false
            val since = sinceMs ?: timestampMs.also { sinceMs = it }
            if (timestampMs - since < minDurationMs) return false
            if (timestampMs < cooldownUntilMs) return false
            cooldownUntilMs = timestampMs + cooldownMs
            sinceMs = null
            latched = true
            return true
        }
    }

    private val braking = Trigger()
    private val accelerating = Trigger()
    private val cornering = Trigger()

    private var filteredEastMps2: Double? = null
    private var filteredNorthMps2: Double? = null
    private var lastTimestampMs: Long? = null

    /**
     * Feeds one sensor sample. Returns the harsh event that completes at this sample, or null.
     * [courseDeg] (driving direction clockwise from north) and [speedKmh] come from the latest GPS fix.
     */
    fun onSample(
        timestampMs: Long,
        eastMps2: Double,
        northMps2: Double,
        upMps2: Double,
        courseDeg: Double?,
        speedKmh: Double?
    ): HarshEvent? {
        if (!eastMps2.isFinite() || !northMps2.isFinite() || !upMps2.isFinite()) return null
        val lastTimestamp = lastTimestampMs
        if (lastTimestamp != null && timestampMs <= lastTimestamp) return null
        lastTimestampMs = timestampMs

        if (courseDeg == null || !courseDeg.isFinite() ||
            speedKmh == null || !speedKmh.isFinite() ||
            speedKmh <= minSpeedKmh
        ) {
            braking.resetSince()
            accelerating.resetSince()
            cornering.resetSince()
            return null
        }

        val prevEast = filteredEastMps2
        val prevNorth = filteredNorthMps2
        val east = if (prevEast == null) eastMps2 else prevEast + smoothingAlpha * (eastMps2 - prevEast)
        val north = if (prevNorth == null) northMps2 else prevNorth + smoothingAlpha * (northMps2 - prevNorth)
        filteredEastMps2 = east
        filteredNorthMps2 = north

        val courseRad = Math.toRadians(courseDeg)
        val sinCourse = sin(courseRad)
        val cosCourse = cos(courseRad)
        val longitudinal = east * sinCourse + north * cosCourse
        val lateral = east * cosCourse - north * sinCourse

        if (braking.evaluate(longitudinal < -brakeThresholdMps2, timestampMs, minDurationMs, cooldownMs)) {
            return HarshEvent.BRAKING
        }
        if (accelerating.evaluate(longitudinal > accelThresholdMps2, timestampMs, minDurationMs, cooldownMs)) {
            return HarshEvent.ACCELERATION
        }
        if (cornering.evaluate(abs(lateral) > cornerThresholdMps2, timestampMs, minDurationMs, cooldownMs)) {
            return HarshEvent.CORNERING
        }
        return null
    }

    /** Clears filters, timers and cooldowns (trip start/stop). */
    fun reset() {
        filteredEastMps2 = null
        filteredNorthMps2 = null
        lastTimestampMs = null
        braking.reset()
        accelerating.reset()
        cornering.reset()
    }
}
