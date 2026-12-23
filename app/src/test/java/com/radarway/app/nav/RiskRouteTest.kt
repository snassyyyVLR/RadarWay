package com.radarway.app.nav

import com.radarway.app.core.LatLon
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskRouteTest {

    private val origin = LatLon(48.0, 2.0)
    private val dest = LatLon(48.1, 2.1)
    private val hit = LatLon(48.05, 2.05)

    private fun query(excludes: List<LatLon> = emptyList()) = RouteQuery(
        origin = origin,
        stops = listOf(dest),
        mode = TravelMode.DRIVING,
        avoidTolls = false,
        alternatives = 3,
        excludeLocations = excludes
    )

    /** Straight test candidate; [lastLon] gives it a distinct signature. */
    private fun candidate(
        distanceMeters: Double,
        durationSeconds: Double,
        lastLon: Double = 2.1
    ): RouteCandidate {
        val geometry = (0..2).map { i ->
            LatLon(48.0 + 0.1 * i / 2.0, 2.0 + (lastLon - 2.0) * i / 2.0)
        }
        return RouteCandidate(
            distanceMeters = distanceMeters,
            durationSeconds = durationSeconds,
            geometry = geometry,
            steps = emptyList()
        )
    }

    @Test
    fun improve_excludesTheHitPointsAndAddsTheRiskFreeDetour() = runBlocking {
        val base1 = candidate(10_000.0, 600.0)
        val base2 = candidate(10_200.0, 630.0, lastLon = 2.11)
        val detour = candidate(11_000.0, 700.0, lastLon = 2.12)
        var requested: RouteQuery? = null
        var calls = 0

        val result = RiskRoute.improve(
            baseQuery = query(),
            baseCandidates = listOf(base1, base2),
            riskOf = { c -> if (c.signature() == detour.signature()) 0.0 else 50.0 },
            riskPoints = { c -> if (c.signature() == detour.signature()) emptyList() else listOf(hit) },
            request = { q ->
                calls++
                requested = q
                listOf(detour)
            }
        )

        assertEquals(1, calls)
        assertEquals(listOf(hit), requested?.excludeLocations)
        assertEquals(3, result.size)
        assertTrue(result.any { it.signature() == detour.signature() })
    }

    @Test
    fun improve_doesNotRequestWhenTheBestCandidateIsAlreadyRiskFree() = runBlocking {
        var calls = 0
        val result = RiskRoute.improve(
            baseQuery = query(),
            baseCandidates = listOf(candidate(10_000.0, 600.0)),
            riskOf = { 0.0 },
            riskPoints = { emptyList() },
            request = { calls++; emptyList() }
        )

        assertEquals(0, calls)
        assertEquals(1, result.size)
    }

    @Test
    fun improve_stopsWhenTheRouterReturnsNoNewCandidate() = runBlocking {
        val base = candidate(10_000.0, 600.0)
        var calls = 0
        val result = RiskRoute.improve(
            baseQuery = query(),
            baseCandidates = listOf(base),
            riskOf = { 40.0 },
            riskPoints = { listOf(hit) },
            request = { calls++; listOf(base) }
        )

        assertEquals(1, calls)
        assertEquals(1, result.size)
    }

    @Test
    fun improve_stopsAfterMaxRounds() = runBlocking {
        var calls = 0
        val result = RiskRoute.improve(
            baseQuery = query(),
            baseCandidates = listOf(candidate(10_000.0, 600.0)),
            riskOf = { 40.0 },
            // A fresh hit point for every candidate (distance → distinct longitude).
            riskPoints = { c -> listOf(LatLon(48.05, 2.0 + c.distanceMeters / 100_000.0)) },
            request = { q ->
                calls++
                listOf(candidate(10_000.0 + calls * 100.0, 600.0 + calls * 5.0, lastLon = 2.1 + 0.01 * calls))
            },
            maxRounds = 2
        )

        assertEquals(2, calls)
        assertEquals(3, result.size)
    }

    @Test
    fun improve_returnsTheBaseCandidatesWhenTheRouterFails() = runBlocking {
        val base = candidate(10_000.0, 600.0)
        var calls = 0
        val result = RiskRoute.improve(
            baseQuery = query(),
            baseCandidates = listOf(base),
            riskOf = { 40.0 },
            riskPoints = { listOf(hit) },
            request = { calls++; throw java.io.IOException("HTTP 500") }
        )

        assertEquals(1, calls)
        assertEquals(listOf(base.signature()), result.map { it.signature() })
    }

    @Test
    fun improve_keepsTheExistingExclusionsAndSkipsPointsAlreadyExcluded() = runBlocking {
        val existing = LatLon(48.2, 2.2)
        var calls = 0
        val result = RiskRoute.improve(
            baseQuery = query(listOf(existing)),
            baseCandidates = listOf(candidate(10_000.0, 600.0)),
            riskOf = { 40.0 },
            riskPoints = { listOf(existing) }, // already excluded → nothing new to exclude
            request = { calls++; emptyList() }
        )

        assertEquals(0, calls)
        assertEquals(1, result.size)
    }

    @Test
    fun improve_appendsNewHitsToTheExistingExclusions() = runBlocking {
        val existing = LatLon(48.2, 2.2)
        val detour = candidate(11_000.0, 700.0, lastLon = 2.12)
        var requested: RouteQuery? = null

        RiskRoute.improve(
            baseQuery = query(listOf(existing)),
            baseCandidates = listOf(candidate(10_000.0, 600.0)),
            riskOf = { c -> if (c.signature() == detour.signature()) 0.0 else 40.0 },
            riskPoints = { listOf(hit, existing) },
            request = { q ->
                requested = q
                listOf(detour)
            }
        )

        assertEquals(listOf(existing, hit), requested?.excludeLocations)
    }

    @Test
    fun improve_ignoresCandidatesBeyondTheDetourCapWhenChoosingWhatToAvoid() = runBlocking {
        val fastRisky = candidate(10_000.0, 600.0)
        val slowFree = candidate(12_000.0, 1000.0, lastLon = 2.13) // 1.67 × fastest → beyond the cap
        val detour = candidate(11_000.0, 700.0, lastLon = 2.12)
        var calls = 0

        val result = RiskRoute.improve(
            baseQuery = query(),
            baseCandidates = listOf(fastRisky, slowFree),
            riskOf = { c -> if (c.signature() == fastRisky.signature()) 40.0 else 0.0 },
            riskPoints = { listOf(hit) },
            request = { calls++; listOf(detour) }
        )

        // The cap-eligible risky run is what gets avoided, not the over-cap slow one.
        assertEquals(1, calls)
        assertEquals(3, result.size)
    }
}
