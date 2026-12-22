package com.radarway.app.nav

/**
 * Learns the residual driving-time factor from completed navigations: how much longer (or shorter)
 * real trips take compared with the free-flow estimate (Valhalla time × RouteMath.DRIVING_TIME_FACTOR).
 * The factor is an exponentially weighted average of (actualSeconds / predictedSeconds).
 *
 * Rules:
 * - A sample is accepted only when both values are finite, `predictedSeconds >= MIN_PREDICTED_SECONDS`
 *   and `actualSeconds > 0`; the ratio `actualSeconds / predictedSeconds` must lie within
 *   `MIN_RATIO..MAX_RATIO`, otherwise the sample is rejected (implausible: off-route detours,
 *   stopped app in background, etc.) and [record] returns false without touching [factor]/[samples].
 * - The accepted ratio is clamped to `MIN_FACTOR..MAX_FACTOR`.
 * - First accepted sample (`samples == 0`): `factor = clamped ratio`. Later samples:
 *   `factor = factor * (1 - ALPHA) + ratio * ALPHA` with `ALPHA = 0.3`; the stored factor is
 *   clamped to `MIN_FACTOR..MAX_FACTOR` after every update.
 * - The constructor clamps [initialFactor] into range (non-finite values fall back to 1.0) and
 *   [initialSamples] to >= 0.
 *
 * Pure Kotlin, no Android, unit-testable.
 */
class EtaCalibration(initialFactor: Double = 1.0, initialSamples: Int = 0) {

    /** Current multiplier, always within [MIN_FACTOR, MAX_FACTOR]. */
    var factor: Double = clampFactor(initialFactor)
        private set

    /** Accepted trips so far. */
    var samples: Int = initialSamples.coerceAtLeast(0)
        private set

    /** Records a completed trip. Returns true when the sample was accepted and the factor updated. */
    fun record(predictedSeconds: Double, actualSeconds: Double): Boolean {
        if (!predictedSeconds.isFinite() || !actualSeconds.isFinite()) return false
        if (predictedSeconds < MIN_PREDICTED_SECONDS || actualSeconds <= 0.0) return false
        val rawRatio = actualSeconds / predictedSeconds
        if (!rawRatio.isFinite() || rawRatio < MIN_RATIO || rawRatio > MAX_RATIO) return false
        val ratio = clampFactor(rawRatio)
        factor = if (samples == 0) {
            ratio
        } else {
            clampFactor(factor * (1.0 - ALPHA) + ratio * ALPHA)
        }
        samples += 1
        return true
    }

    /** Scales an estimate by the learned factor (returns [seconds] unchanged when not usable). */
    fun adjusted(seconds: Double): Double {
        if (!seconds.isFinite() || seconds <= 0.0) return seconds
        return seconds * factor
    }

    /** [adjusted] for a whole-second estimate, rounded to the nearest second ([Math.round]). */
    fun adjustedLong(seconds: Long): Long = Math.round(adjusted(seconds.toDouble()))

    companion object {
        /** Trips shorter than this (exploration noise, parking manoeuvres) are ignored. */
        const val MIN_PREDICTED_SECONDS: Double = 240.0

        /** Below this actual/predicted ratio the trip is implausible (off-route, backgrounded app…). */
        const val MIN_RATIO: Double = 0.5

        /** Above this actual/predicted ratio the trip is implausible (detour, long stop…). */
        const val MAX_RATIO: Double = 2.0

        /** EWMA weight of the newest accepted sample. */
        const val ALPHA: Double = 0.3

        /** Lower bound of the stored multiplier. */
        const val MIN_FACTOR: Double = 0.8

        /** Upper bound of the stored multiplier. */
        const val MAX_FACTOR: Double = 1.35

        /** Clamps [value] into [MIN_FACTOR, MAX_FACTOR]; non-finite input falls back to 1.0. */
        internal fun clampFactor(value: Double): Double {
            if (value.isNaN()) return 1.0
            return value.coerceIn(MIN_FACTOR, MAX_FACTOR)
        }
    }
}
