package com.radarway.app.core

import kotlin.math.abs

/**
 * Robust filter for GPS speed samples (km/h), meant for the overspeed guard and the notification.
 *
 * GPS receivers occasionally emit a single wild speed sample (e.g. 40 → 100 km/h for one second
 * and back). The filter:
 *  - rejects samples that imply an impossible acceleration since the last sample
 *    (more than [maxAccelKmhPerSec] km/h per second plus [jumpMarginKmh]) and keeps the previous
 *    value for that sample;
 *  - returns the median of the last [windowSize] accepted samples (1 = no smoothing, 2 = mean of
 *    the pair, 3+ = true median), which removes the remaining single-sample noise;
 *  - treats a missing / non-finite / out-of-range (< 0 or > 400 km/h) sample as "keep the last
 *    known speed" instead of losing the speed for a tick.
 *
 * Pure and deterministic (caller passes the timestamp); unit-tested on the JVM.
 */
class SpeedFilter(
    private val windowSize: Int = 3,
    private val maxAccelKmhPerSec: Double = 15.0,
    private val jumpMarginKmh: Double = 20.0
) {
    private val window: ArrayDeque<Double> = ArrayDeque()
    private var lastKmh: Double? = null
    private var lastMs: Long = 0L

    /** Feeds one raw sample at [nowMs] and returns the filtered speed (null until the first valid one). */
    fun update(rawKmh: Double?, nowMs: Long): Double? {
        val sample = rawKmh?.takeIf { it.isFinite() && it >= 0.0 && it <= MAX_KMH } ?: return lastKmh
        var value = sample
        val previous = lastKmh
        if (previous != null) {
            val seconds = if (lastMs > 0L) {
                ((nowMs - lastMs).toDouble() / 1000.0).coerceIn(MIN_STEP_SEC, MAX_STEP_SEC)
            } else {
                MIN_STEP_SEC
            }
            val allowed = maxAccelKmhPerSec * seconds + jumpMarginKmh
            if (abs(value - previous) > allowed) value = previous
        }
        val capacity = windowSize.coerceAtLeast(1)
        window.addLast(value)
        while (window.size > capacity) window.removeFirst()
        val sorted = window.sorted()
        val median = if (sorted.size % 2 == 1) {
            sorted[sorted.size / 2]
        } else {
            (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
        }
        lastKmh = median
        lastMs = nowMs
        return median
    }

    /** Forgets every sample (e.g. when tracking stops or the driver position is lost). */
    fun reset() {
        window.clear()
        lastKmh = null
        lastMs = 0L
    }

    companion object {
        const val MIN_STEP_SEC: Double = 0.25
        const val MAX_STEP_SEC: Double = 5.0
        const val MAX_KMH: Double = 400.0
    }
}
