package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon

/** Where the driver is on the active route, for the navigation HUD. */
data class NavProgress(
    val nearestIndex: Int,
    val offRouteMeters: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val currentStepIndex: Int,
    val currentInstruction: String,
    val distanceToNextManeuverMeters: Double,
    val arrived: Boolean
)

/**
 * Pure route-progress math: maps a driver position onto a route geometry and derives the current
 * instruction, the distance to the next manoeuvre, the remaining distance/time and whether the
 * driver left the route. No Android, no network, unit-testable.
 */
object NavMath {

    /** Distance from the driver to the route below which they are considered on-route. */
    const val OFF_ROUTE_METERS = 70.0

    /** Distance from the destination under which the trip counts as arrived. */
    const val ARRIVAL_RADIUS_METERS = 25.0

    /** Cumulative distance (metres) from the first vertex to each vertex. */
    fun cumulativeDistances(geometry: List<LatLon>): DoubleArray {
        val out = DoubleArray(geometry.size)
        if (geometry.isEmpty()) return out
        for (i in 1 until geometry.size) {
            out[i] = out[i - 1] + Geo.distanceMeters(geometry[i - 1], geometry[i])
        }
        return out
    }

    /**
     * Projects [driver] onto [geometry] (nearest vertex) and builds the [NavProgress].
     *
     * Remaining distance is scaled by `totalDistanceMeters / geometryLength` when both are
     * positive, so the back-end's distance and the decoded geometry agree; remaining time is the
     * back-end's duration scaled by the remaining fraction of the geometry.
     */
    fun progress(
        geometry: List<LatLon>,
        steps: List<RouteStep>,
        driver: LatLon,
        totalDistanceMeters: Double,
        totalDurationSeconds: Double,
        arrivalRadiusMeters: Double = ARRIVAL_RADIUS_METERS
    ): NavProgress {
        if (geometry.isEmpty()) {
            return NavProgress(
                nearestIndex = 0,
                offRouteMeters = Double.POSITIVE_INFINITY,
                remainingMeters = 0.0,
                remainingSeconds = 0.0,
                currentStepIndex = 0,
                currentInstruction = steps.firstOrNull()?.instruction.orEmpty(),
                distanceToNextManeuverMeters = 0.0,
                arrived = false
            )
        }
        val cumulative = cumulativeDistances(geometry)
        val geometryLength = cumulative.last()

        var nearestIndex = 0
        var nearestDistance = Double.POSITIVE_INFINITY
        for (i in geometry.indices) {
            val d = Geo.distanceMeters(driver, geometry[i])
            if (d < nearestDistance) {
                nearestDistance = d
                nearestIndex = i
            }
        }

        val scale = if (geometryLength > 0.0 && totalDistanceMeters > 0.0) {
            totalDistanceMeters / geometryLength
        } else {
            1.0
        }
        val remainingGeometry = (geometryLength - cumulative[nearestIndex]).coerceAtLeast(0.0)
        val remainingMeters = remainingGeometry * scale
        val geometryFractionSeconds = if (geometryLength > 0.0 && totalDurationSeconds > 0.0) {
            totalDurationSeconds * (remainingGeometry / geometryLength)
        } else {
            0.0
        }

        val stepIndex = steps.indexOfLast { it.beginIndex <= nearestIndex }.coerceAtLeast(0)
        val nextStep = steps.getOrNull(stepIndex + 1)
        val distanceToNext = if (nextStep != null) {
            val nextVertex = nextStep.beginIndex.coerceIn(0, geometry.lastIndex)
            ((cumulative[nextVertex] - cumulative[nearestIndex]).coerceAtLeast(0.0)) * scale
        } else {
            remainingMeters
        }
        val remainingSeconds = remainingSecondsFromSteps(
            geometry = geometry,
            steps = steps,
            cumulative = cumulative,
            nearestIndex = nearestIndex,
            stepIndex = stepIndex,
            fallbackSeconds = geometryFractionSeconds
        )

        return NavProgress(
            nearestIndex = nearestIndex,
            offRouteMeters = nearestDistance,
            remainingMeters = remainingMeters,
            remainingSeconds = remainingSeconds,
            currentStepIndex = stepIndex,
            currentInstruction = steps.getOrNull(stepIndex)?.instruction.orEmpty(),
            distanceToNextManeuverMeters = distanceToNext,
            arrived = remainingMeters <= arrivalRadiusMeters
        )
    }

    /**
     * Remaining duration derived from the per-step durations: the remaining fraction of the
     * current step (by geometry length inside that step) plus the full duration of every later
     * step. Falls back to the geometry-proportional [fallbackSeconds] when the steps carry no
     * timing information.
     */
    private fun remainingSecondsFromSteps(
        geometry: List<LatLon>,
        steps: List<RouteStep>,
        cumulative: DoubleArray,
        nearestIndex: Int,
        stepIndex: Int,
        fallbackSeconds: Double
    ): Double {
        if (steps.isEmpty() || stepIndex !in steps.indices) return fallbackSeconds
        val current = steps[stepIndex]
        val startVertex = current.beginIndex.coerceIn(0, geometry.lastIndex)
        val nextStep = steps.getOrNull(stepIndex + 1)
        val endVertex = (nextStep?.beginIndex ?: geometry.lastIndex).coerceIn(startVertex, geometry.lastIndex)
        val stepGeometry = cumulative[endVertex] - cumulative[startVertex]
        val remainingStepGeometry = (cumulative[endVertex] - cumulative[nearestIndex.coerceIn(startVertex, endVertex)])
            .coerceAtLeast(0.0)
        val fraction = if (stepGeometry > 0.0) (remainingStepGeometry / stepGeometry).coerceIn(0.0, 1.0) else 0.0
        var seconds = current.durationSeconds.coerceAtLeast(0.0) * fraction
        for (i in (stepIndex + 1) until steps.size) {
            seconds += steps[i].durationSeconds.coerceAtLeast(0.0)
        }
        return if (seconds > 0.0) seconds else fallbackSeconds
    }
}
