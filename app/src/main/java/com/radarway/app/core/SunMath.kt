package com.radarway.app.core

import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/** Day-phase bucket used by the dynamic palette (ordered from morning to night in a day). */
enum class DayPhase { DAWN, DAY, DUSK, NIGHT }

/** Meteorological season (used by the Dynamic palette for a seasonal tint). */
enum class Season(val label: String) { WINTER("Winter"), SPRING("Spring"), SUMMER("Summer"), AUTUMN("Autumn") }

/**
 * Pure NOAA solar maths: sunrise/sunset, day/night and day phase for a (lat, lon) at a UTC instant.
 *
 * Uses the NOAA "sunrise equation" approximation (fractional-year solar declination and equation
 * of time, zenith 90.833° including refraction) — accurate to a minute or two, which is plenty for
 * switching the theme. No Android or java.time dependency: the calendar date is derived from the
 * epoch milliseconds with the civil-from-days algorithm, so it is JVM-testable and works on minSdk 23.
 */
object SunMath {
    private const val DAY_MS = 86_400_000L
    private const val MINUTE_MS = 60_000.0
    private const val ZENITH_DEG = 90.833
    private const val TWO_PI = 2.0 * Math.PI

    /**
     * Sunrise and sunset (UTC epoch ms) for the calendar day (UTC) containing [epochMs] at
     * ([lat], [lon]) (degrees, longitude east-positive).
     *
     * At high latitudes the sun may never rise ([polarNight] = true, times null) or never set
     * ([polarDay] = true, times null).
     */
    data class SunTimes(
        val sunriseMs: Long?,
        val sunsetMs: Long?,
        val polarDay: Boolean = false,
        val polarNight: Boolean = false
    )

    /** NOAA solar equations for the calendar day containing [epochMs] at (lat, lon) (UTC ms). */
    fun sunTimes(lat: Double, lon: Double, epochMs: Long): SunTimes {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0) {
            return SunTimes(sunriseMs = null, sunsetMs = null)
        }
        val days = floorDiv(epochMs, DAY_MS)
        val dayStartMs = days * DAY_MS
        val doy = dayOfYear(days)
        // Fractional year γ at the day's midpoint (NOAA: γ = 2π/365 · (dayOfYear - 1 + (hour - 12)/24)).
        val gamma = TWO_PI / 365.0 * (doy - 1)

        // Equation of time in minutes.
        val eqTime = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) -
                0.032077 * sin(gamma) -
                0.014615 * cos(2 * gamma) -
                0.040849 * sin(2 * gamma)
            )
        // Solar declination in radians.
        val decl = 0.006918 -
            0.399912 * cos(gamma) +
            0.070257 * sin(gamma) -
            0.006758 * cos(2 * gamma) +
            0.000907 * sin(2 * gamma) -
            0.002697 * cos(3 * gamma) +
            0.00148 * sin(3 * gamma)

        val latRad = Math.toRadians(lat)
        val cosHa = (cos(Math.toRadians(ZENITH_DEG)) - sin(latRad) * sin(decl)) /
            (cos(latRad) * cos(decl))
        if (cosHa > 1.0) return SunTimes(sunriseMs = null, sunsetMs = null, polarNight = true)
        if (cosHa < -1.0) return SunTimes(sunriseMs = null, sunsetMs = null, polarDay = true)

        val haDeg = Math.toDegrees(acos(cosHa))
        // Minutes since 00:00 UTC of this date (longitude east-positive).
        val sunriseMin = 720.0 - 4.0 * lon - 4.0 * haDeg - eqTime
        val sunsetMin = 720.0 - 4.0 * lon + 4.0 * haDeg - eqTime
        return SunTimes(
            sunriseMs = dayStartMs + (sunriseMin * MINUTE_MS).toLong(),
            sunsetMs = dayStartMs + (sunsetMin * MINUTE_MS).toLong()
        )
    }

    /** True when it is dark: before sunrise or after sunset (polar cases handled). */
    fun isNight(lat: Double, lon: Double, epochMs: Long): Boolean {
        val times = sunTimes(lat, lon, epochMs)
        if (times.polarDay) return false
        if (times.polarNight) return true
        return isNightAt(epochMs, times, lon)
    }

    /**
     * 0.0–1.0 position of the day: 0 = midnight, 0.5 = solar noon (UTC-based; good enough for
     * tinting). Wrap-around for instants before 1970 is handled with floor semantics.
     */
    fun dayFraction(epochMs: Long): Double =
        floorMod(epochMs, DAY_MS).toDouble() / DAY_MS.toDouble()

    /**
     * One of DAWN, DAY, DUSK, NIGHT from the local solar time + sun times (for the dynamic palette).
     *
     * Local solar clock bands: DAWN 05:00–08:00, DAY 08:00–18:00, DUSK 18:00–21:00, NIGHT otherwise,
     * corrected by the real sun times: in the core daytime band, full darkness becomes NIGHT (or
     * DAWN when sunrise is within 90 min); in the night bands, a sun that is still up becomes DAY;
     * polar day is always DAY and polar night always NIGHT.
     */
    fun phase(lat: Double, lon: Double, epochMs: Long): DayPhase {
        val times = sunTimes(lat, lon, epochMs)
        if (times.polarNight) return DayPhase.NIGHT
        if (times.polarDay) return DayPhase.DAY
        val localHour = localSolarHour(lon, epochMs)
        val dark = isNightAt(epochMs, times, lon)
        return when {
            localHour >= 5.0 && localHour < 8.0 -> DayPhase.DAWN
            localHour >= 8.0 && localHour < 18.0 -> {
                if (!dark) DayPhase.DAY
                else {
                    val sunrise = times.sunriseMs
                    if (sunrise != null && sunrise >= epochMs && sunrise - epochMs <= DAWN_LEAD_MS) {
                        DayPhase.DAWN
                    } else {
                        DayPhase.NIGHT
                    }
                }
            }
            localHour >= 18.0 && localHour < 21.0 -> DayPhase.DUSK
            else -> if (dark) DayPhase.NIGHT else DayPhase.DAY
        }
    }

    /** Local solar hour in [0, 24) for longitude [lon] (east-positive) at [epochMs]. */
    private fun localSolarHour(lon: Double, epochMs: Long): Double {        val fraction = dayFraction(epochMs) + lon / 360.0
        val wrapped = fraction - kotlin.math.floor(fraction)
        return wrapped * 24.0
    }

    private fun isNightAt(epochMs: Long, times: SunTimes, lon: Double): Boolean {
        if (times.polarDay) return false
        if (times.polarNight) return true
        val sunrise = times.sunriseMs
        val sunset = times.sunsetMs
        if (sunrise == null || sunset == null) {
            // Degenerate coordinates (e.g. poles): fall back to the local solar clock 06:00–18:00.
            val h = localSolarHour(lon, epochMs)
            return h < 6.0 || h >= 18.0
        }
        return epochMs < sunrise || epochMs >= sunset
    }

    private const val DAWN_LEAD_MS = 90L * 60_000L

    /**
     * Meteorological season at [lat] on [epochMs]: northern-hemisphere months 3–5 spring, 6–8
     * summer, 9–11 autumn, December–February winter; flipped south of the equator (lat < 0).
     * Used by the Dynamic palette for a subtle seasonal tint.
     */
    fun season(lat: Double, epochMs: Long): Season {
        val doy = dayOfYear(floorDiv(epochMs, DAY_MS))
        val north = when {
            doy in 60..151 -> Season.SPRING
            doy in 152..243 -> Season.SUMMER
            doy in 244..334 -> Season.AUTUMN
            else -> Season.WINTER
        }
        if (lat >= 0.0) return north
        return when (north) {
            Season.SPRING -> Season.AUTUMN
            Season.SUMMER -> Season.WINTER
            Season.AUTUMN -> Season.SPRING
            Season.WINTER -> Season.SUMMER
        }
    }

    // ---- Calendar helpers (no java.time: minSdk 23) ---------------------------------------------

    /** Day of the year (1-based) for a count of days since 1970-01-01 (proleptic Gregorian). */
    private fun dayOfYear(daysSinceEpoch: Long): Int {
        val z = daysSinceEpoch + 719_468
        val era = floorDiv(z, 146_097)
        val doe = z - era * 146_097
        val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        val y = yoe + era * 400
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val m = mp + if (mp < 10) 3 else -9
        val year = y + if (m <= 2) 1 else 0
        return (daysSinceEpoch - daysFromCivil(year, 1, 1) + 1).toInt()
    }

    /** Days since 1970-01-01 for the proleptic Gregorian date [y]-[m]-[d]. */
    private fun daysFromCivil(y0: Long, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (m + if (m > 2) -3 else 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }

    private fun floorDiv(a: Long, b: Long): Long {
        var q = a / b
        if (a % b != 0L && (a < 0L) != (b < 0L)) q -= 1
        return q
    }

    private fun floorMod(a: Long, b: Long): Long = a - floorDiv(a, b) * b
}
