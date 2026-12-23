package com.radarway.app.core

import java.util.UUID

/**
 * Driver Score: local, opt-in driving-score data model (no account, no server).
 *
 * A [DriverProfile] is a local driver identity (name + colour) the user manages in Settings; the
 * current profile owns the trips recorded while it is selected. A [ScoredTrip] is the summary of
 * one scored drive — the only thing stored, never the raw GPS trace. The score maths itself lives
 * in `core/DriverScoreMath.kt` ([DriverScoreTracker]) and the harsh-event detector in
 * `core/HarshEventDetector.kt`.
 */

/** A local driver profile: name + colour, created and edited by hand in Settings. */
data class DriverProfile(
    val id: String,
    val name: String,
    /** Profile colour as an ARGB int, e.g. `0xFF1E88E5.toInt()`. */
    val colorArgb: Int
)

/** Harsh-manoeuvre types reported by the accelerometer detector during a scored trip. */
enum class HarshEvent { ACCELERATION, BRAKING, CORNERING }

/** Everything the store keeps about driver scores: profiles, the current driver and trip summaries. */
data class DriverScoreData(
    val profiles: List<DriverProfile> = emptyList(),
    val currentProfileId: String? = null,
    val trips: List<ScoredTrip> = emptyList()
)

/**
 * Result of scoring one trip (before it gets an id, a profile and timestamps).
 *
 * @property score 0..100.
 * @property movingSeconds time the vehicle was moving (above the moving threshold), in seconds.
 * @property overspeedSeconds time spent above the limit + tolerance (samples with a known limit).
 * @property overspeedExcessKmhSeconds Σ(excess km/h × seconds) above limit + tolerance.
 */
data class TripScore(
    val score: Int,
    val distanceMeters: Double,
    val movingSeconds: Double,
    val overspeedSeconds: Double,
    val overspeedExcessKmhSeconds: Double,
    val harshAccelerations: Int,
    val harshBrakings: Int,
    val harshCorners: Int
) {
    val grade: Char get() = DriverScoreGrade.gradeFor(score)
}

/** Summary of one scored trip: the only trip data that is persisted (no raw GPS trace). */
data class ScoredTrip(
    val id: String,
    val profileId: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val distanceMeters: Double,
    val movingSeconds: Double,
    val score: Int,
    val overspeedSeconds: Double,
    val overspeedExcessKmhSeconds: Double,
    val harshAccelerations: Int,
    val harshBrakings: Int,
    val harshCorners: Int
) {
    val grade: Char get() = DriverScoreGrade.gradeFor(score)

    companion object {
        /** Builds the stored summary from the pure score result. */
        fun from(
            profileId: String,
            startedAtMs: Long,
            endedAtMs: Long,
            score: TripScore,
            id: String = newTripId()
        ): ScoredTrip = ScoredTrip(
            id = id,
            profileId = profileId,
            startedAtMs = startedAtMs,
            endedAtMs = endedAtMs,
            distanceMeters = score.distanceMeters,
            movingSeconds = score.movingSeconds,
            score = score.score.coerceIn(0, 100),
            overspeedSeconds = score.overspeedSeconds,
            overspeedExcessKmhSeconds = score.overspeedExcessKmhSeconds,
            harshAccelerations = score.harshAccelerations,
            harshBrakings = score.harshBrakings,
            harshCorners = score.harshCorners
        )

        fun newTripId(): String = "t-" + UUID.randomUUID().toString()

        fun newProfileId(): String = "p-" + UUID.randomUUID().toString()
    }
}

/** Per-profile averages shown in the comparison table and the leaderboard. */
data class DriverProfileStats(
    val profileId: String,
    val tripCount: Int,
    /** All-time average score (0..100), or null when the profile has no trips. */
    val allTimeAverage: Double?,
    /** Average of the trips of the current calendar week (Monday 00:00 local), or null. */
    val weekAverage: Double?,
    /** Average of the trips of the current calendar month (local), or null. */
    val monthAverage: Double?,
    val lastTripAtMs: Long?
)

/**
 * Fixed letter-grade bands shared by every profile (same formula, same thresholds): the American
 * school scale with no E and a for-fun top tier S — S ≥ 97, A 90–96, B 80–89, C 70–79, D 60–69,
 * F < 60.
 */
object DriverScoreGrade {
    fun gradeFor(score: Int): Char = when {
        score >= 97 -> 'S'
        score >= 90 -> 'A'
        score >= 80 -> 'B'
        score >= 70 -> 'C'
        score >= 60 -> 'D'
        else -> 'F'
    }
}

/** Colour palette offered when creating a driver profile. */
object DriverProfileColors {
    val PALETTE: List<Int> = listOf(
        0xFF1E88E5.toInt(), // blue
        0xFFE53935.toInt(), // red
        0xFF43A047.toInt(), // green
        0xFFFB8C00.toInt(), // orange
        0xFF8E24AA.toInt(), // purple
        0xFF00897B.toInt(), // teal
        0xFFD81B60.toInt(), // pink
        0xFF546E7A.toInt()  // blue grey
    )
}
