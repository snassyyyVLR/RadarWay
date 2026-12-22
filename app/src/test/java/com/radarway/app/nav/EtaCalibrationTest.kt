package com.radarway.app.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaCalibrationTest {

    private val eps = 1e-9

    @Test
    fun freshInstance_defaultsToOneAndZeroSamples() {
        val c = EtaCalibration()
        assertEquals(1.0, c.factor, eps)
        assertEquals(0, c.samples)
    }

    @Test
    fun firstSample_setsFactorAndCountsSample() {
        val c = EtaCalibration()
        assertTrue(c.record(predictedSeconds = 600.0, actualSeconds = 540.0))
        assertEquals(0.9, c.factor, eps)
        assertEquals(1, c.samples)
    }

    @Test
    fun subsequentSamples_applyEwmaWithAlpha() {
        val c = EtaCalibration()
        assertTrue(c.record(600.0, 540.0)) // ratio 0.9 -> factor 0.9
        assertTrue(c.record(600.0, 600.0)) // ratio 1.0 -> 0.9 * 0.7 + 1.0 * 0.3 = 0.93
        assertEquals(0.93, c.factor, eps)
        assertEquals(2, c.samples)
        assertTrue(c.record(600.0, 480.0)) // ratio 0.8 -> 0.93 * 0.7 + 0.8 * 0.3 = 0.891
        assertEquals(0.891, c.factor, eps)
        assertEquals(3, c.samples)
    }

    @Test
    fun highRatios_areClampedToMaxFactor_andNeverExceedIt() {
        val c = EtaCalibration()
        // Ratio 2.0 is within MIN_RATIO..MAX_RATIO so it is accepted, but clamped to MAX_FACTOR.
        assertTrue(c.record(300.0, 600.0))
        assertEquals(EtaCalibration.MAX_FACTOR, c.factor, eps)
        repeat(20) {
            assertTrue(c.record(300.0, 600.0))
        }
        assertEquals(EtaCalibration.MAX_FACTOR, c.factor, eps)
        assertEquals(21, c.samples)
        assertTrue(c.factor <= EtaCalibration.MAX_FACTOR)
    }

    @Test
    fun lowRatios_areClampedToMinFactor() {
        val c = EtaCalibration()
        // Ratio 0.5 is accepted but clamped to MIN_FACTOR.
        assertTrue(c.record(600.0, 300.0))
        assertEquals(EtaCalibration.MIN_FACTOR, c.factor, eps)
        repeat(10) {
            assertTrue(c.record(600.0, 300.0))
        }
        assertEquals(EtaCalibration.MIN_FACTOR, c.factor, eps)
    }

    @Test
    fun boundaryRatiosAndDuration_areAccepted() {
        val short = EtaCalibration()
        assertTrue(short.record(EtaCalibration.MIN_PREDICTED_SECONDS, 120.0)) // ratio exactly 0.5
        assertEquals(EtaCalibration.MIN_FACTOR, short.factor, eps)
        assertTrue(short.record(EtaCalibration.MIN_PREDICTED_SECONDS, 480.0)) // ratio exactly 2.0
    }

    @Test
    fun ratioOutsideRange_isRejected_andFactorUntouched() {
        val c = EtaCalibration()
        assertFalse(c.record(600.0, 299.4)) // ratio 0.499
        assertFalse(c.record(600.0, 1201.0)) // ratio > 2.0
        assertEquals(1.0, c.factor, eps)
        assertEquals(0, c.samples)
    }

    @Test
    fun nonFiniteInputs_areRejected_andFactorUntouched() {
        val c = EtaCalibration()
        assertFalse(c.record(Double.NaN, 600.0))
        assertFalse(c.record(600.0, Double.NaN))
        assertFalse(c.record(Double.POSITIVE_INFINITY, 600.0))
        assertFalse(c.record(600.0, Double.POSITIVE_INFINITY))
        assertFalse(c.record(600.0, Double.NEGATIVE_INFINITY))
        assertEquals(1.0, c.factor, eps)
        assertEquals(0, c.samples)
    }

    @Test
    fun shortTripOrNonPositiveActual_isRejected_andFactorUntouched() {
        val c = EtaCalibration()
        assertFalse(c.record(239.9, 239.9)) // predicted below MIN_PREDICTED_SECONDS
        assertFalse(c.record(600.0, 0.0))
        assertFalse(c.record(600.0, -10.0))
        assertEquals(1.0, c.factor, eps)
        assertEquals(0, c.samples)
    }

    @Test
    fun rejectedSample_afterAcceptedOne_leavesFactorAndSamplesUnchanged() {
        val c = EtaCalibration()
        assertTrue(c.record(600.0, 540.0))
        assertEquals(0.9, c.factor, eps)
        assertFalse(c.record(600.0, 60.0)) // ratio 0.1
        assertFalse(c.record(100.0, 100.0)) // too short
        assertEquals(0.9, c.factor, eps)
        assertEquals(1, c.samples)
    }

    @Test
    fun adjusted_scalesPositiveSeconds_andLeavesNonFiniteOrZeroUnchanged() {
        val c = EtaCalibration()
        assertTrue(c.record(600.0, 540.0)) // factor 0.9
        assertEquals(900.0, c.adjusted(1000.0), eps)
        assertEquals(0.0, c.adjusted(0.0), 0.0)
        assertEquals(-5.0, c.adjusted(-5.0), 0.0)
        assertTrue(c.adjusted(Double.NaN).isNaN())
        assertEquals(Double.POSITIVE_INFINITY, c.adjusted(Double.POSITIVE_INFINITY), 0.0)
        assertEquals(Double.NEGATIVE_INFINITY, c.adjusted(Double.NEGATIVE_INFINITY), 0.0)
    }

    @Test
    fun adjustedLong_roundsToNearestSecond() {
        val c = EtaCalibration(initialFactor = 1.25, initialSamples = 1)
        assertEquals(13L, c.adjustedLong(10L)) // 12.5 -> 13 (Math.round)
        assertEquals(14L, c.adjustedLong(11L)) // 13.75 -> 14
        assertEquals(0L, c.adjustedLong(0L))
        assertEquals(-5L, c.adjustedLong(-5L)) // non-positive values are returned unchanged
    }

    @Test
    fun constructor_clampsOutOfRangeInitialFactor() {
        assertEquals(EtaCalibration.MAX_FACTOR, EtaCalibration(initialFactor = 5.0).factor, eps)
        assertEquals(EtaCalibration.MIN_FACTOR, EtaCalibration(initialFactor = 0.1).factor, eps)
        assertEquals(EtaCalibration.MAX_FACTOR, EtaCalibration(initialFactor = Double.POSITIVE_INFINITY).factor, eps)
        assertEquals(1.0, EtaCalibration(initialFactor = Double.NaN).factor, eps)
    }

    @Test
    fun constructor_clampsNegativeInitialSamples() {
        assertEquals(0, EtaCalibration(initialSamples = -3).samples)
    }

    @Test
    fun restoredState_withSamplesBlendsIncomingSample() {
        val c = EtaCalibration(initialFactor = 1.2, initialSamples = 5)
        assertTrue(c.record(600.0, 720.0)) // ratio 1.2 -> 1.2 * 0.7 + 1.2 * 0.3 = 1.2
        assertEquals(1.2, c.factor, eps)
        assertEquals(6, c.samples)
        assertTrue(c.record(600.0, 480.0)) // ratio 0.8 -> 1.2 * 0.7 + 0.8 * 0.3 = 1.08
        assertEquals(1.08, c.factor, eps)
        assertEquals(7, c.samples)
    }

    @Test
    fun companionConstants_matchSpecification() {
        assertEquals(240.0, EtaCalibration.MIN_PREDICTED_SECONDS, 0.0)
        assertEquals(0.5, EtaCalibration.MIN_RATIO, 0.0)
        assertEquals(2.0, EtaCalibration.MAX_RATIO, 0.0)
        assertEquals(0.3, EtaCalibration.ALPHA, 0.0)
        assertEquals(0.8, EtaCalibration.MIN_FACTOR, 0.0)
        assertEquals(1.35, EtaCalibration.MAX_FACTOR, 0.0)
    }
}
