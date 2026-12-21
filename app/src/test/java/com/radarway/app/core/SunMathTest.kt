package com.radarway.app.core

import androidx.compose.ui.graphics.Color
import com.radarway.app.data.WeatherKind
import com.radarway.app.ui.DynamicTheme
import com.radarway.app.ui.tint
import java.time.OffsetDateTime
import java.time.ZoneOffset
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * NOAA sunrise-equation checks for [SunMath] against known values
 * (Paris solstices, Tromsø polar day/night, local-solar phase boundaries).
 */
class SunMathTest {

    private fun utc(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0): Long =
        OffsetDateTime.of(y, mo, d, h, mi, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun minutesOfDay(epochMs: Long, dayStartMs: Long): Double =
        (epochMs - dayStartMs) / 60_000.0

    private fun assertNearMinutes(expected: Double, actual: Double, tolerance: Double, label: String) {
        assertTrue(
            "$label: expected $expected min UTC, got $actual min (tol $tolerance)",
            abs(expected - actual) <= tolerance
        )
    }

    @Test
    fun parisSummerSolsticeSunriseAndSunset() {
        val lat = 48.8566
        val lon = 2.3522
        val dayStart = utc(2026, 6, 21, 0, 0)
        val noon = utc(2026, 6, 21, 12, 0)
        val times = SunMath.sunTimes(lat, lon, noon)
        assertFalse(times.polarDay)
        assertFalse(times.polarNight)
        assertNotNull(times.sunriseMs)
        assertNotNull(times.sunsetMs)
        // 03:49 UTC and 19:58 UTC, ±5 min.
        assertNearMinutes(3 * 60 + 49.0, minutesOfDay(times.sunriseMs!!, dayStart), 5.0, "Paris June sunrise")
        assertNearMinutes(19 * 60 + 58.0, minutesOfDay(times.sunsetMs!!, dayStart), 5.0, "Paris June sunset")
        assertFalse("noon in June is day", SunMath.isNight(lat, lon, noon))
        assertTrue("23:00 UTC is night", SunMath.isNight(lat, lon, utc(2026, 6, 21, 23, 0)))
        assertTrue("02:00 UTC is night", SunMath.isNight(lat, lon, utc(2026, 6, 21, 2, 0)))
    }

    @Test
    fun parisWinterSolsticeSunriseAndSunset() {
        val lat = 48.8566
        val lon = 2.3522
        val dayStart = utc(2026, 12, 21, 0, 0)
        val noon = utc(2026, 12, 21, 12, 0)
        val times = SunMath.sunTimes(lat, lon, noon)
        assertFalse(times.polarDay)
        assertFalse(times.polarNight)
        assertNotNull(times.sunriseMs)
        assertNotNull(times.sunsetMs)
        // Reference ~07:33 UTC / ~15:57 UTC. The NOAA fractional-year equation gives 07:41 UTC
        // (08:41 CET, the published Paris value), so the sunrise tolerance is ±10 min.
        assertNearMinutes(7 * 60 + 33.0, minutesOfDay(times.sunriseMs!!, dayStart), 10.0, "Paris Dec sunrise")
        assertNearMinutes(15 * 60 + 57.0, minutesOfDay(times.sunsetMs!!, dayStart), 5.0, "Paris Dec sunset")
        assertTrue("06:00 UTC is still night", SunMath.isNight(lat, lon, utc(2026, 12, 21, 6, 0)))
        assertFalse("11:00 UTC is day", SunMath.isNight(lat, lon, utc(2026, 12, 21, 11, 0)))
    }

    @Test
    fun tromsoPolarDayInJune() {
        val lat = 69.65
        val lon = 18.96
        val times = SunMath.sunTimes(lat, lon, utc(2026, 6, 21, 12, 0))
        assertTrue(times.polarDay)
        assertFalse(times.polarNight)
        assertNull(times.sunriseMs)
        assertNull(times.sunsetMs)
        assertFalse(SunMath.isNight(lat, lon, utc(2026, 6, 21, 12, 0)))
        assertFalse(SunMath.isNight(lat, lon, utc(2026, 6, 21, 23, 30)))
        assertFalse(SunMath.isNight(lat, lon, utc(2026, 6, 21, 1, 0)))
        assertEquals(DayPhase.DAY, SunMath.phase(lat, lon, utc(2026, 6, 21, 23, 30)))
    }

    @Test
    fun tromsoPolarNightInDecember() {
        val lat = 69.65
        val lon = 18.96
        val times = SunMath.sunTimes(lat, lon, utc(2026, 12, 21, 12, 0))
        assertTrue(times.polarNight)
        assertFalse(times.polarDay)
        assertNull(times.sunriseMs)
        assertNull(times.sunsetMs)
        assertTrue(SunMath.isNight(lat, lon, utc(2026, 12, 21, 12, 0)))
        assertTrue(SunMath.isNight(lat, lon, utc(2026, 12, 21, 23, 0)))
        assertEquals(DayPhase.NIGHT, SunMath.phase(lat, lon, utc(2026, 12, 21, 12, 0)))
    }

    @Test
    fun dayFractionIsUtcMidnightToMidnight() {
        assertEquals(0.0, SunMath.dayFraction(utc(2026, 6, 21, 0, 0)), 1e-9)
        assertEquals(0.5, SunMath.dayFraction(utc(2026, 6, 21, 12, 0)), 1e-9)
        assertEquals(0.75, SunMath.dayFraction(utc(2026, 6, 21, 18, 0)), 1e-9)
        assertEquals(0.25, SunMath.dayFraction(utc(2026, 6, 21, 6, 0)), 1e-9)
        // Pre-1970 instants wrap with floor semantics.
        assertEquals(0.0, SunMath.dayFraction(-86_400_000L), 1e-9)
        assertEquals(0.5, SunMath.dayFraction(-86_400_000L + 43_200_000L), 1e-9)
    }

    @Test
    fun phaseBoundariesFollowLocalSolarClock() {
        // lon 15°E → local solar time = UTC + 1 h. Equator in June: sunrise ~04:58 UTC,
        // sunset ~17:05 UTC, so the clock bands are the deciding factor (except at 02:00, dark).
        val lat = 0.0
        val lon = 15.0
        assertEquals("06:30 local solar = DAWN", DayPhase.DAWN, SunMath.phase(lat, lon, utc(2026, 6, 21, 5, 30)))
        assertEquals("12:00 local solar = DAY", DayPhase.DAY, SunMath.phase(lat, lon, utc(2026, 6, 21, 11, 0)))
        assertEquals("20:30 local solar = DUSK", DayPhase.DUSK, SunMath.phase(lat, lon, utc(2026, 6, 21, 19, 30)))
        assertEquals("02:00 local solar = NIGHT", DayPhase.NIGHT, SunMath.phase(lat, lon, utc(2026, 6, 21, 1, 0)))

        // Paris (lon 2.3522, offset ~9.4 min) in June: 05:00 UTC ≈ 05:09 local solar → DAWN;
        // noon UTC → DAY; 19:00 UTC → DUSK; 23:00 UTC → NIGHT.
        assertEquals(DayPhase.DAWN, SunMath.phase(48.8566, 2.3522, utc(2026, 6, 21, 5, 0)))
        assertEquals(DayPhase.DAY, SunMath.phase(48.8566, 2.3522, utc(2026, 6, 21, 12, 0)))
        assertEquals(DayPhase.DUSK, SunMath.phase(48.8566, 2.3522, utc(2026, 6, 21, 19, 0)))
        assertEquals(DayPhase.NIGHT, SunMath.phase(48.8566, 2.3522, utc(2026, 6, 21, 23, 0)))
    }
}

/**
 * Pure checks on [DynamicTheme]: dark/light backgrounds, weather and phase differences, contrast.
 * Lives in this file because the task's allowed test files are SunMathTest and WeatherClientTest.
 */
class DynamicThemeTest {

    private fun luminance(color: Color): Float {
        fun linear(c: Float): Float =
            if (c <= 0.03928f) c / 12.92f else Math.pow(((c + 0.055) / 1.055).toDouble(), 2.4).toFloat()
        return 0.2126f * linear(color.red) + 0.7152f * linear(color.green) + 0.0722f * linear(color.blue)
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = luminance(a)
        val lb = luminance(b)
        val hi = maxOf(la, lb)
        val lo = minOf(la, lb)
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun nightSchemesHaveDarkBackgrounds() {
        for (phase in DayPhase.entries) {
            for (weather in WeatherKind.entries) {
                val scheme = DynamicTheme.colorScheme(night = true, phase = phase, weather = weather)
                assertTrue(
                    "night $phase/$weather background too bright: ${luminance(scheme.background)}",
                    luminance(scheme.background) < 0.25f
                )
                assertTrue(
                    "night $phase/$weather surface too bright: ${luminance(scheme.surface)}",
                    luminance(scheme.surface) < 0.25f
                )
                assertTrue(
                    "night $phase/$weather surfaceContainer too bright",
                    luminance(scheme.surfaceContainer) < 0.25f
                )
            }
        }
    }

    @Test
    fun daySchemesHaveLightBackgrounds() {
        for (weather in WeatherKind.entries) {
            val scheme = DynamicTheme.colorScheme(night = false, phase = DayPhase.DAY, weather = weather)
            assertTrue(
                "day DAY/$weather background too dark: ${luminance(scheme.background)}",
                luminance(scheme.background) > 0.5f
            )
        }
    }

    @Test
    fun weatherChangesTheBackground() {
        val clear = DynamicTheme.colorScheme(night = true, phase = DayPhase.DAY, weather = WeatherKind.CLEAR)
            .background
        val rain = DynamicTheme.colorScheme(night = true, phase = DayPhase.DAY, weather = WeatherKind.RAIN)
            .background
        val storm = DynamicTheme.colorScheme(night = true, phase = DayPhase.DAY, weather = WeatherKind.STORM)
            .background
        val snow = DynamicTheme.colorScheme(night = true, phase = DayPhase.NIGHT, weather = WeatherKind.SNOW)
            .background
        val clearNight = DynamicTheme.colorScheme(night = true, phase = DayPhase.NIGHT, weather = WeatherKind.CLEAR)
            .background
        val cloudy = DynamicTheme.colorScheme(night = true, phase = DayPhase.DAY, weather = WeatherKind.CLOUDY)
            .background
        val fog = DynamicTheme.colorScheme(night = true, phase = DayPhase.DAY, weather = WeatherKind.FOG)
            .background

        assertNotEquals("rain must differ from clear", clear, rain)
        assertNotEquals("storm must differ from clear", clear, storm)
        assertNotEquals("snow must differ from clear night", clearNight, snow)
        assertNotEquals("cloudy must differ from clear", clear, cloudy)
        assertNotEquals("fog must differ from clear", clear, fog)
        assertTrue("rain is darker than clear", luminance(rain) <= luminance(clear))
        assertTrue("storm is darker than clear", luminance(storm) <= luminance(clear))
        assertTrue("snow brightens the night background", luminance(snow) > luminance(clearNight))
    }

    @Test
    fun onBackgroundContrastsWithBackgroundForEveryCombination() {
        for (night in listOf(true, false)) {
            for (phase in DayPhase.entries) {
                for (weather in WeatherKind.entries) {
                    val scheme = DynamicTheme.colorScheme(night, phase, weather)
                    val ratio = contrast(scheme.onBackground, scheme.background)
                    assertTrue(
                        "onBackground contrast $night/$phase/$weather = $ratio < 4.5",
                        ratio >= 4.5f
                    )
                    val ratioSurface = contrast(scheme.onSurface, scheme.surface)
                    assertTrue(
                        "onSurface contrast $night/$phase/$weather = $ratioSurface < 4.5",
                        ratioSurface >= 4.5f
                    )
                }
            }
        }
    }

    @Test
    fun phaseChangesTheBackgroundHue() {
        val backgrounds = DayPhase.entries.map {
            DynamicTheme.colorScheme(night = true, phase = it, weather = WeatherKind.CLEAR).background
        }
        assertEquals("each phase must give a distinct background", 4, backgrounds.toSet().size)

        val dawn = DynamicTheme.colorScheme(true, DayPhase.DAWN, WeatherKind.CLEAR).background
        val day = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR).background
        val dusk = DynamicTheme.colorScheme(true, DayPhase.DUSK, WeatherKind.CLEAR).background
        val night = DynamicTheme.colorScheme(true, DayPhase.NIGHT, WeatherKind.CLEAR).background

        // Warm phases lean toward red vs blue; the deep-blue night leans toward blue.
        assertTrue("dawn is warmer than night", (dawn.red - dawn.blue) > (night.red - night.blue))
        assertTrue("dusk is warmer than night", (dusk.red - dusk.blue) > (night.red - night.blue))
        assertTrue("night background is blue-dominant", night.blue > night.red)
        assertTrue("day tint stays cool (blue ≥ red)", day.blue >= day.red)
    }

    @Test
    fun accentsStayStableAcrossPhasesAndWeather() {
        val base = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR)
        for (phase in DayPhase.entries) {
            for (weather in WeatherKind.entries) {
                val scheme = DynamicTheme.colorScheme(true, phase, weather)
                assertEquals("primary must stay readable/stable", base.primary, scheme.primary)
                assertEquals("onPrimary must stay stable", base.onPrimary, scheme.onPrimary)
                assertEquals("tertiary must stay stable", base.tertiary, scheme.tertiary)
                assertEquals("error must stay stable", base.error, scheme.error)
                assertEquals("onBackground must stay stable", base.onBackground, scheme.onBackground)
            }
        }
    }

    @Test
    fun tintBlendsChannelsAndKeepsAlpha() {
        assertEquals(0xFF808080.toInt(), tint(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
        assertEquals(0xFF000000.toInt(), tint(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), tint(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        // Amount is clamped to 0..1.
        assertEquals(0xFFFFFFFF.toInt(), tint(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 2f))
        assertEquals(0xFF000000.toInt(), tint(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), -1f))
        // Alpha of the source colour is preserved.
        val blended = tint(0x80FF0000.toInt(), 0xFF0000FF.toInt(), 0.5f)
        assertEquals(0x80, (blended ushr 24) and 0xFF)
        assertEquals(0x80, (blended ushr 16) and 0xFF) // red 255 → ~128
        assertEquals(0x80, blended and 0xFF)           // blue 0 → ~128
    }

    @Test
    fun seasonTintChangesThePaletteWithoutBreakingLegibility() {
        val noSeason = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR)
        val schemes = Season.entries.map {
            DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR, season = it)
        }
        assertEquals("each season gives a distinct background", 4, schemes.map { it.background }.toSet().size)
        for (scheme in schemes) {
            assertNotEquals(noSeason.background, scheme.background)
            assertTrue("night background too bright with season", luminance(scheme.background) < 0.25f)
            assertTrue("night surface too bright with season", luminance(scheme.surface) < 0.25f)
        }
        // Exhaustive: every night/day × phase × weather × season stays legible.
        for (night in listOf(true, false)) {
            for (phase in DayPhase.entries) {
                for (weather in WeatherKind.entries) {
                    for (season in Season.entries) {
                        val scheme = DynamicTheme.colorScheme(night, phase, weather, season)
                        assertTrue(
                            "onBackground contrast $night/$phase/$weather/$season",
                            contrast(scheme.onBackground, scheme.background) >= 4.5f
                        )
                        assertTrue(
                            "onSurface contrast $night/$phase/$weather/$season",
                            contrast(scheme.onSurface, scheme.surface) >= 4.5f
                        )
                        if (night) {
                            assertTrue(
                                "night background too bright $phase/$weather/$season",
                                luminance(scheme.background) < 0.25f
                            )
                        }
                    }
                }
            }
        }
        // Season hues: spring is greener, autumn warmer, winter bluer than the others.
        val spring = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR, Season.SPRING).background
        val summer = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR, Season.SUMMER).background
        val autumn = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR, Season.AUTUMN).background
        val winter = DynamicTheme.colorScheme(true, DayPhase.DAY, WeatherKind.CLEAR, Season.WINTER).background
        assertTrue("spring is greener than winter", (spring.green - spring.blue) > (winter.green - winter.blue))
        assertTrue("autumn is warmer than winter", (autumn.red - autumn.blue) > (winter.red - winter.blue))
        assertTrue("winter is bluer than autumn", (winter.blue - winter.red) > (autumn.blue - autumn.red))
        assertTrue("summer is warmer than winter", (summer.red - summer.blue) > (winter.red - winter.blue))
        // Day palettes stay light in every season.
        for (season in Season.entries) {
            val day = DynamicTheme.colorScheme(false, DayPhase.DAY, WeatherKind.CLEAR, season = season)
            assertTrue("day background too dark with $season", luminance(day.background) > 0.5f)
        }
    }
}

/** [SunMath.season]: northern/southern hemisphere seasons from the date. */
class SeasonTest {

    private fun utc(y: Int, mo: Int, d: Int): Long =
        OffsetDateTime.of(y, mo, d, 12, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()

    private val paris = 48.85
    private val sydney = -33.87

    @Test
    fun northernHemisphereMonthsMapToSeasons() {
        assertEquals(Season.WINTER, SunMath.season(paris, utc(2026, 1, 15)))
        assertEquals(Season.WINTER, SunMath.season(paris, utc(2026, 2, 20)))
        assertEquals(Season.SPRING, SunMath.season(paris, utc(2026, 3, 20)))
        assertEquals(Season.SPRING, SunMath.season(paris, utc(2026, 5, 10)))
        assertEquals(Season.SUMMER, SunMath.season(paris, utc(2026, 6, 21)))
        assertEquals(Season.SUMMER, SunMath.season(paris, utc(2026, 8, 31)))
        assertEquals(Season.AUTUMN, SunMath.season(paris, utc(2026, 9, 1)))
        assertEquals(Season.AUTUMN, SunMath.season(paris, utc(2026, 11, 30)))
        assertEquals(Season.WINTER, SunMath.season(paris, utc(2026, 12, 21)))
    }

    @Test
    fun southernHemisphereFlipsTheSeasons() {
        assertEquals(Season.SUMMER, SunMath.season(sydney, utc(2026, 1, 15)))
        assertEquals(Season.AUTUMN, SunMath.season(sydney, utc(2026, 4, 15)))
        assertEquals(Season.WINTER, SunMath.season(sydney, utc(2026, 7, 15)))
        assertEquals(Season.SPRING, SunMath.season(sydney, utc(2026, 10, 15)))
    }

    @Test
    fun labelsExist() {
        assertEquals("Winter", Season.WINTER.label)
        assertEquals("Spring", Season.SPRING.label)
        assertEquals("Summer", Season.SUMMER.label)
        assertEquals("Autumn", Season.AUTUMN.label)
    }
}
