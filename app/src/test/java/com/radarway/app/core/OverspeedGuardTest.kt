package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for the [OverspeedGuard] state machine. */
class OverspeedGuardTest {

    private val guard = OverspeedGuard() // default rearmUnderMs = 4000

    // ---------------------------------------------------------------- isOverspeeding (pure)

    @Test
    fun isOverspeeding_unknownSpeedOrLimit_isFalse() {
        assertFalse(guard.isOverspeeding(null, 50, 0))
        assertFalse(guard.isOverspeeding(60.0, null, 0))
        assertFalse(guard.isOverspeeding(null, null, 0))
        assertFalse(guard.isOverspeeding(60.0, 0, 0))
        assertFalse(guard.isOverspeeding(60.0, -50, 0))
        assertFalse(guard.isOverspeeding(Double.NaN, 50, 0))
        assertFalse(guard.isOverspeeding(Double.POSITIVE_INFINITY, 50, 0))
    }

    @Test
    fun isOverspeeding_speedSanityRange() {
        assertFalse(guard.isOverspeeding(-1.0, 50, 0))
        assertFalse(guard.isOverspeeding(401.0, 50, 0))
        assertFalse(guard.isOverspeeding(400.001, 50, 0))
        assertTrue(guard.isOverspeeding(400.0, 50, 0))
        assertTrue(guard.isOverspeeding(0.0, 50, 0).not()) // 0 is never over a positive limit
        assertFalse(guard.isOverspeeding(0.0, 50, 0))
    }

    @Test
    fun isOverspeeding_toleranceBoundary() {
        assertFalse(guard.isOverspeeding(50.0, 50, 0))
        assertTrue(guard.isOverspeeding(50.1, 50, 0))
        assertFalse(guard.isOverspeeding(55.0, 50, 5))
        assertFalse(guard.isOverspeeding(55.0, 50, 5))
        assertTrue(guard.isOverspeeding(55.1, 50, 5))
        assertFalse(guard.isOverspeeding(60.0, 50, 10))
        assertTrue(guard.isOverspeeding(60.5, 50, 10))
    }

    @Test
    fun isOverspeeding_negativeToleranceIsCoercedToZero() {
        assertFalse(guard.isOverspeeding(50.0, 50, -10))
        assertTrue(guard.isOverspeeding(50.5, 50, -10))
    }

    // ---------------------------------------------------------------- update state machine

    @Test
    fun update_unknownLimitOrSpeed_isNone() {
        assertEquals(OverspeedSignal.NONE, guard.update(90.0, null, 0L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(90.0, 0, 0L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(90.0, -10, 0L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(null, 50, 1_000L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(Double.NaN, 50, 2_000L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(500.0, 50, 3_000L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(-5.0, 50, 4_000L, 0))
        assertFalse(guard.active)
    }

    @Test
    fun update_belowOrAtTolerance_isNone() {
        assertEquals(OverspeedSignal.NONE, guard.update(45.0, 50, 0L, 5))
        assertEquals(OverspeedSignal.NONE, guard.update(50.0, 50, 1_000L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(55.0, 50, 2_000L, 5))
        assertFalse(guard.active)
    }

    @Test
    fun update_firstOverStartsThenActive() {
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 0L, 0))
        assertTrue(guard.active)
        assertEquals(OverspeedSignal.ACTIVE, guard.update(61.0, 50, 500L, 0))
        assertEquals(OverspeedSignal.ACTIVE, guard.update(60.5, 50, 1_000L, 0))
        assertTrue(guard.active)
    }

    @Test
    fun update_endsOnceThenNone() {
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 0L, 0))
        assertEquals(OverspeedSignal.ACTIVE, guard.update(60.0, 50, 500L, 0))
        assertEquals(OverspeedSignal.ENDED, guard.update(49.0, 50, 1_000L, 0))
        assertFalse(guard.active)
        assertEquals(OverspeedSignal.NONE, guard.update(48.0, 50, 1_500L, 0))
        assertEquals(OverspeedSignal.NONE, guard.update(40.0, 50, 2_000L, 0))
    }

    @Test
    fun update_missingLimitWhileOver_emitsEndedThenNone() {
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 0L, 0))
        assertEquals(OverspeedSignal.ENDED, guard.update(60.0, null, 500L, 0))
        assertFalse(guard.active)
        assertEquals(OverspeedSignal.NONE, guard.update(60.0, null, 1_000L, 0))
    }

    @Test
    fun update_dipUnderThenOverWithinRearmWindow_isActiveNotStarted() {
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 0L, 0))
        assertEquals(OverspeedSignal.ENDED, guard.update(48.0, 50, 1_000L, 0))
        assertFalse(guard.active)
        // Back over after only 1 s under the limit (< 4 s rearm): resume without re-flashing.
        assertEquals(OverspeedSignal.ACTIVE, guard.update(60.0, 50, 2_000L, 0))
        assertTrue(guard.active)
        assertEquals(OverspeedSignal.ACTIVE, guard.update(62.0, 50, 3_000L, 0))
    }

    @Test
    fun update_underForLongerThanRearm_allowsNewStarted() {
        val g = OverspeedGuard(rearmUnderMs = 4_000L)
        assertEquals(OverspeedSignal.STARTED, g.update(60.0, 50, 0L, 0))
        assertEquals(OverspeedSignal.ENDED, g.update(45.0, 50, 1_000L, 0))
        assertEquals(OverspeedSignal.NONE, g.update(45.0, 50, 2_000L, 0)) // 1 s under
        assertEquals(OverspeedSignal.NONE, g.update(45.0, 50, 4_999L, 0)) // 3.999 s under
        assertEquals(OverspeedSignal.NONE, g.update(45.0, 50, 5_000L, 0)) // 4 s under → re-armed
        assertEquals(OverspeedSignal.STARTED, g.update(60.0, 50, 5_100L, 0))
        assertTrue(g.active)
        assertEquals(OverspeedSignal.ACTIVE, g.update(60.0, 50, 5_200L, 0))
    }

    @Test
    fun update_resumedEventEndsAgainAndRearmsProperly() {
        val g = OverspeedGuard(rearmUnderMs = 4_000L)
        assertEquals(OverspeedSignal.STARTED, g.update(60.0, 50, 0L, 0))
        assertEquals(OverspeedSignal.ENDED, g.update(45.0, 50, 1_000L, 0))
        assertEquals(OverspeedSignal.ACTIVE, g.update(60.0, 50, 2_000L, 0)) // resumed, no STARTED
        assertEquals(OverspeedSignal.ENDED, g.update(45.0, 50, 3_000L, 0))
        assertFalse(g.active)
        assertEquals(OverspeedSignal.NONE, g.update(45.0, 50, 4_000L, 0))
        assertEquals(OverspeedSignal.NONE, g.update(45.0, 50, 6_999L, 0))
        // 4000 ms since the last ENDED (t = 3000) → re-armed; next overspeed is a fresh STARTED.
        assertEquals(OverspeedSignal.NONE, g.update(45.0, 50, 7_000L, 0))
        assertEquals(OverspeedSignal.STARTED, g.update(60.0, 50, 7_100L, 0))
    }

    @Test
    fun update_exactLimitPlusTolerance_isNotOver() {
        val g = OverspeedGuard()
        assertEquals(OverspeedSignal.NONE, g.update(55.0, 50, 0L, 5))
        assertEquals(OverspeedSignal.STARTED, g.update(55.1, 50, 100L, 5))
    }

    @Test
    fun reset_clearsActiveEventAndRearms() {
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 0L, 0))
        assertEquals(OverspeedSignal.ACTIVE, guard.update(60.0, 50, 500L, 0))
        assertTrue(guard.active)

        guard.reset()
        assertFalse(guard.active)
        // Fully re-armed: a new overspeed is a fresh STARTED.
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 1_000L, 0))

        // Reset also clears a pending rearm window.
        assertEquals(OverspeedSignal.ENDED, guard.update(40.0, 50, 1_500L, 0))
        assertFalse(guard.active)
        guard.reset()
        assertEquals(OverspeedSignal.STARTED, guard.update(60.0, 50, 2_000L, 0))
    }

    @Test
    fun reset_onFreshGuard_isHarmless() {
        guard.reset()
        assertFalse(guard.active)
        assertEquals(OverspeedSignal.NONE, guard.update(null, null, 0L, 0))
    }
}
