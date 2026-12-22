package com.radarway.app.core

import kotlin.math.roundToLong

/**
 * Pure formatting helpers for the map alert info card (unit-tested on the JVM).
 *
 * No Android or Compose types are referenced so the rules can be exercised directly on the JVM.
 */
object AlertInfoFormat {

    private const val MINUTE_MS = 60_000L
    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L
    private const val WEEK_MS = 7L * DAY_MS
    private const val MONTH_MS = 30L * DAY_MS

    /** Maximum amount a report timestamp may sit in the future before it is treated as invalid. */
    private const val FUTURE_TOLERANCE_MS = MINUTE_MS

    /**
     * Relative age of a report: null when [reportTsMs] <= 0, [nowMs] <= 0, or the timestamp is
     * more than one minute in the future.
     *
     * Buckets: "just now" (< 1 min), "N min ago" (< 1 h), "N h ago" (< 1 day), "N day(s) ago"
     * (< 14 days), "N week(s) ago" (< 30 days), "N month(s) ago" (30-day months). Singular units
     * are used for 1 ("1 min ago", "1 h ago", "1 day ago", "1 week ago", "1 month ago").
     * [nowMs] is a parameter for testability.
     */
    fun ageText(reportTsMs: Long, nowMs: Long): String? {
        if (reportTsMs <= 0L || nowMs <= 0L) return null
        val diffMs: Long = if (reportTsMs > nowMs) {
            val ahead = reportTsMs - nowMs
            if (ahead > FUTURE_TOLERANCE_MS) return null
            0L
        } else {
            nowMs - reportTsMs
        }
        return when {
            diffMs < MINUTE_MS -> "just now"
            diffMs < HOUR_MS -> {
                val minutes = diffMs / MINUTE_MS
                if (minutes == 1L) "1 min ago" else "$minutes min ago"
            }
            diffMs < DAY_MS -> {
                val hours = diffMs / HOUR_MS
                if (hours == 1L) "1 h ago" else "$hours h ago"
            }
            diffMs < 14L * DAY_MS -> {
                val days = diffMs / DAY_MS
                if (days == 1L) "1 day ago" else "$days days ago"
            }
            diffMs < MONTH_MS -> {
                val weeks = diffMs / WEEK_MS
                if (weeks == 1L) "1 week ago" else "$weeks weeks ago"
            }
            else -> {
                val months = diffMs / MONTH_MS
                if (months == 1L) "1 month ago" else "$months months ago"
            }
        }
    }

    /**
     * Distance label: "150 m away" below 1 km (nearest 10 m from 100 m up, nearest metre below
     * 100 m) or "2.4 km away" from 1 km (one decimal below 10 km, whole kilometres above).
     * Returns null when [meters] is null, non-finite or negative.
     *
     * A metre value that rounds up to 1000 m (e.g. 999 m → 1000 m) switches to the km format
     * ("1.0 km away"), and a km value that rounds up to 10.0 (e.g. 9960 m) switches to whole km.
     */
    fun distanceText(meters: Double?): String? {
        if (meters == null || !meters.isFinite() || meters < 0.0) return null
        if (meters < 1000.0) {
            val roundedMeters: Long = if (meters >= 100.0) {
                (meters / 10.0).roundToLong() * 10L
            } else {
                meters.roundToLong()
            }
            if (roundedMeters < 1000L) return "$roundedMeters m away"
            // Rounded up to a full kilometre: fall through to the km format.
        }
        val km = meters / 1000.0
        val tenths = (km * 10.0).roundToLong()
        return if (tenths < 100L) {
            "${tenths / 10L}.${tenths % 10L} km away"
        } else {
            "${km.roundToLong()} km away"
        }
    }

    /** "by anonymous" for a null/blank reporter; "by [name]" otherwise (name trimmed). */
    fun reporterText(reporter: String?): String {
        val name = reporter?.trim().orEmpty()
        return if (name.isEmpty()) "by anonymous" else "by $name"
    }

    /** "Confirmed 2 h ago" style text for a confirmation timestamp, or null when null/<=0/invalid. */
    fun confirmedText(confirmTsMs: Long?, nowMs: Long): String? {
        if (confirmTsMs == null || confirmTsMs <= 0L) return null
        val age = ageText(confirmTsMs, nowMs) ?: return null
        return "Confirmed $age"
    }
}
