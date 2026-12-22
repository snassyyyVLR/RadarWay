package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure JVM tests for [AlertInfoFormat] (map alert info card formatting). */
class AlertInfoFormatTest {

    private val now = 1_800_000_000_000L // fixed reference instant (epoch ms)

    // --- ageText -------------------------------------------------------------------------------

    @Test
    fun ageText_underOneMinute_isJustNow() {
        assertEquals("just now", AlertInfoFormat.ageText(now, now))
        assertEquals("just now", AlertInfoFormat.ageText(now - 1_000L, now))
        assertEquals("just now", AlertInfoFormat.ageText(now - 59_999L, now))
    }

    @Test
    fun ageText_minuteBoundary() {
        assertEquals("1 min ago", AlertInfoFormat.ageText(now - 60_000L, now))
        assertEquals("5 min ago", AlertInfoFormat.ageText(now - 5 * 60_000L, now))
        assertEquals("59 min ago", AlertInfoFormat.ageText(now - (59 * 60_000L + 59_000L), now))
    }

    @Test
    fun ageText_hours() {
        assertEquals("1 h ago", AlertInfoFormat.ageText(now - 3_600_000L, now))
        assertEquals("3 h ago", AlertInfoFormat.ageText(now - 3 * 3_600_000L, now))
        assertEquals("23 h ago", AlertInfoFormat.ageText(now - (23 * 3_600_000L + 59 * 60_000L), now))
    }

    @Test
    fun ageText_days() {
        assertEquals("1 day ago", AlertInfoFormat.ageText(now - 86_400_000L, now))
        assertEquals("3 days ago", AlertInfoFormat.ageText(now - 3 * 86_400_000L, now))
        assertEquals("13 days ago", AlertInfoFormat.ageText(now - (13 * 86_400_000L + 23 * 3_600_000L), now))
    }

    @Test
    fun ageText_weeks() {
        assertEquals("2 weeks ago", AlertInfoFormat.ageText(now - 14 * 86_400_000L, now))
        assertEquals("3 weeks ago", AlertInfoFormat.ageText(now - 21 * 86_400_000L, now))
        assertEquals("4 weeks ago", AlertInfoFormat.ageText(now - 29 * 86_400_000L, now))
    }

    @Test
    fun ageText_months() {
        assertEquals("1 month ago", AlertInfoFormat.ageText(now - 30 * 86_400_000L, now))
        assertEquals("3 months ago", AlertInfoFormat.ageText(now - 90 * 86_400_000L, now))
        assertEquals("12 months ago", AlertInfoFormat.ageText(now - 365 * 86_400_000L, now))
    }

    @Test
    fun ageText_invalidTimestamps_returnNull() {
        assertNull(AlertInfoFormat.ageText(0L, now))
        assertNull(AlertInfoFormat.ageText(-1L, now))
        assertNull(AlertInfoFormat.ageText(now, 0L))
        assertNull(AlertInfoFormat.ageText(now, -5L))
    }

    @Test
    fun ageText_futureWithinOneMinute_isJustNow_beyondIsNull() {
        assertEquals("just now", AlertInfoFormat.ageText(now + 30_000L, now))
        assertEquals("just now", AlertInfoFormat.ageText(now + 60_000L, now))
        assertNull(AlertInfoFormat.ageText(now + 60_001L, now))
        assertNull(AlertInfoFormat.ageText(now + 10 * 60_000L, now))
    }

    @Test
    fun ageText_overflowFarFuture_isNull() {
        assertNull(AlertInfoFormat.ageText(Long.MAX_VALUE, now))
    }

    // --- distanceText --------------------------------------------------------------------------

    @Test
    fun distanceText_belowHundredMeters_roundsToNearestMetre() {
        assertEquals("0 m away", AlertInfoFormat.distanceText(0.0))
        assertEquals("49 m away", AlertInfoFormat.distanceText(49.0))
        assertEquals("49 m away", AlertInfoFormat.distanceText(49.4))
        assertEquals("50 m away", AlertInfoFormat.distanceText(49.6))
        assertEquals("99 m away", AlertInfoFormat.distanceText(99.4))
    }

    @Test
    fun distanceText_hundredMetersToUnderOneKm_roundsToNearestTenMeters() {
        assertEquals("100 m away", AlertInfoFormat.distanceText(100.0))
        assertEquals("150 m away", AlertInfoFormat.distanceText(150.0))
        assertEquals("150 m away", AlertInfoFormat.distanceText(154.0))
        assertEquals("160 m away", AlertInfoFormat.distanceText(156.0))
        assertEquals("990 m away", AlertInfoFormat.distanceText(994.0))
    }

    @Test
    fun distanceText_999m_roundsUpToKm() {
        assertEquals("1.0 km away", AlertInfoFormat.distanceText(999.0))
    }

    @Test
    fun distanceText_kilometers() {
        assertEquals("1.0 km away", AlertInfoFormat.distanceText(1000.0))
        assertEquals("2.4 km away", AlertInfoFormat.distanceText(2400.0))
        assertEquals("9.9 km away", AlertInfoFormat.distanceText(9900.0))
        assertEquals("10 km away", AlertInfoFormat.distanceText(9960.0))
    }

    @Test
    fun distanceText_tenKmAndAbove_wholeKilometers() {
        assertEquals("12 km away", AlertInfoFormat.distanceText(12_000.0))
        assertEquals("12 km away", AlertInfoFormat.distanceText(12_345.0))
        assertEquals("11 km away", AlertInfoFormat.distanceText(10_500.0))
    }

    @Test
    fun distanceText_invalidInputs_returnNull() {
        assertNull(AlertInfoFormat.distanceText(null))
        assertNull(AlertInfoFormat.distanceText(Double.NaN))
        assertNull(AlertInfoFormat.distanceText(Double.POSITIVE_INFINITY))
        assertNull(AlertInfoFormat.distanceText(Double.NEGATIVE_INFINITY))
        assertNull(AlertInfoFormat.distanceText(-0.1))
        assertNull(AlertInfoFormat.distanceText(-150.0))
    }

    // --- reporterText --------------------------------------------------------------------------

    @Test
    fun reporterText_nullOrBlank_isAnonymous() {
        assertEquals("by anonymous", AlertInfoFormat.reporterText(null))
        assertEquals("by anonymous", AlertInfoFormat.reporterText(""))
        assertEquals("by anonymous", AlertInfoFormat.reporterText("   "))
    }

    @Test
    fun reporterText_namedReporter_isTrimmedAndPrefixed() {
        assertEquals("by Alice", AlertInfoFormat.reporterText("Alice"))
        assertEquals("by Bob", AlertInfoFormat.reporterText("  Bob  "))
    }

    // --- confirmedText -------------------------------------------------------------------------

    @Test
    fun confirmedText_validTimestamp() {
        assertEquals("Confirmed just now", AlertInfoFormat.confirmedText(now - 10_000L, now))
        assertEquals("Confirmed 2 h ago", AlertInfoFormat.confirmedText(now - 2 * 3_600_000L, now))
        assertEquals("Confirmed 3 days ago", AlertInfoFormat.confirmedText(now - 3 * 86_400_000L, now))
    }

    @Test
    fun confirmedText_invalidTimestamp_returnsNull() {
        assertNull(AlertInfoFormat.confirmedText(null, now))
        assertNull(AlertInfoFormat.confirmedText(0L, now))
        assertNull(AlertInfoFormat.confirmedText(-1L, now))
        assertNull(AlertInfoFormat.confirmedText(now + 10 * 60_000L, now))
    }
}
