package com.radarway.app.core

import org.json.JSONObject

/** Traffic density bucket of a road segment, used for the map colours. */
enum class TrafficLevel { FREE, SLOW, JAM, CLOSED }

/** One road segment of the shared TomTom flow sheet, with its density bucket. */
data class TrafficSegment(
    val points: List<LatLon>,
    val level: TrafficLevel,
    /** Relative speed (current / free-flow, 0..1) when known. */
    val relative: Double?
)

/**
 * Pure parsing / bucketing / filtering of the shared TomTom traffic flow sheet
 * (`sheet.json.gz` written by `tools/traffic/tomtom_sheet.py`: `{"generated_at":…,
 * "segments":[{"c":"motorway","r":0.62,"v":"…","x":0,"p":[[lat,lon],…]}]}`).
 */
object TrafficSheet {
    /** Relative speed at or above this is free-flowing (green). */
    const val FREE_AT: Double = 0.7
    /** Relative speed at or above this is slow (orange); below it is a jam (red). */
    const val SLOW_AT: Double = 0.4

    /** Bucket of a segment: closures are [TrafficLevel.CLOSED]; else by relative speed (free ≥ 0.7, slow ≥ 0.4, jam below); unknown → [TrafficLevel.FREE]. */
    fun levelFor(relative: Double?, closed: Boolean): TrafficLevel = when {
        closed -> TrafficLevel.CLOSED
        relative == null || !relative.isFinite() -> TrafficLevel.FREE
        relative >= FREE_AT -> TrafficLevel.FREE
        relative >= SLOW_AT -> TrafficLevel.SLOW
        else -> TrafficLevel.JAM
    }

    /** Wire code of a level for the map layer property: "free" / "slow" / "jam" / "closed". */
    fun levelCode(level: TrafficLevel): String = level.name.lowercase()

    /**
     * Parses the sheet JSON into segments (never throws: bad JSON → empty; malformed entries
     * skipped; a segment needs ≥ 2 valid points). `x` truthy → closed; `r` non-finite → null.
     */
    fun parseSheet(json: String): List<TrafficSegment> {
        if (json.isBlank()) return emptyList()
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return emptyList()
        }
        val array = root.optJSONArray("segments") ?: return emptyList()
        val out = ArrayList<TrafficSegment>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val rawPoints = obj.optJSONArray("p") ?: continue
            val points = ArrayList<LatLon>(rawPoints.length())
            for (j in 0 until rawPoints.length()) {
                val pair = rawPoints.optJSONArray(j) ?: continue
                val lat = pair.optDouble(0, Double.NaN)
                val lon = pair.optDouble(1, Double.NaN)
                if (lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0) {
                    points += LatLon(lat, lon)
                }
            }
            if (points.size < 2) continue
            val relative = if (obj.has("r") && !obj.isNull("r")) obj.optDouble("r", Double.NaN) else Double.NaN
            val rel = if (relative.isFinite()) relative else null
            val closed = obj.optInt("x", 0) != 0 || obj.optBoolean("x", false)
            out += TrafficSegment(points = points, level = levelFor(rel, closed), relative = rel)
        }
        return out
    }

    /**
     * Keeps the segments whose midpoint is within [radiusMeters] of [center], nearest first, at
     * most [limit] (keeps the map layer light). Empty when [limit] ≤ 0 or [center] is not finite.
     */
    fun near(
        segments: List<TrafficSegment>,
        center: LatLon,
        radiusMeters: Double,
        limit: Int = 1_500
    ): List<TrafficSegment> {
        if (limit <= 0 || !center.lat.isFinite() || !center.lon.isFinite() || !radiusMeters.isFinite()) {
            return emptyList()
        }
        val scored = ArrayList<Pair<TrafficSegment, Double>>()
        for (segment in segments) {
            val mid = segment.points[segment.points.size / 2]
            val d = Geo.distanceMeters(center, mid)
            if (d.isFinite() && d <= radiusMeters) scored += segment to d
        }
        scored.sortBy { it.second }
        return scored.take(limit).map { it.first }
    }
}
