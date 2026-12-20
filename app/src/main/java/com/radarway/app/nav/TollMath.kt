package com.radarway.app.nav

import java.util.Locale
import kotlin.math.max

/**
 * Toll detection and price estimate from Valhalla manoeuvres.
 *
 * Valhalla only tells us *which manoeuvres* run on a toll road (`maneuver.toll`) — it carries no
 * fares. Everything price-related below is therefore a distance model, grounded in published
 * French light-vehicle tariffs:
 *
 *  - Data: the APRR tariff grid published on data.gouv.fr (21 497 entry/exit pairs, 2026-02 file).
 *    Class-1 median price per tariff kilometre sits between 0.093 and 0.105 €/km across every
 *    distance band (0–10 km: 0.106; 10–20: 0.097; 20–40: 0.096; 40–80: 0.096; 80–160: 0.093;
 *    160–400: 0.097) → [EUR_PER_KM] uses 0.096 €/km. The smallest class-1 fare in the grid is
 *    0.20 € (1.2 km hop) → [MIN_FARE_EUR]. Individual concessions (Vinci, SANEF…) differ by roughly
 *    ±35 % (per-km p10–p90: 0.085–0.14 €), which is why the UI says "≈".
 *  - Distance: Valhalla marks the manoeuvre that *enters* a toll road too, and that manoeuvre is a
 *    roundabout exit or a slip road with no street name (observed: "Exit the roundabout", 0.49 km,
 *    before "Keep left to take A 5", 13.10 km). Those approach/exit manoeuvres are not paid
 *    kilometres: a toll section is measured on its *named* toll road only. A section with no
 *    named step at all (or one shorter than [MIN_TOLL_SECTION_M]) is not a toll section — that is
 *    what used to turn a stray `toll` flag on a slip road into a "Tolls ≈ 1 €" badge.
 *  - Price: `max(0.20 €, km × 0.096 €/km)` and only once the toll distance reaches
 *    [MIN_PRICE_TOLL_METERS]; shorter stretches get a "Tolls" badge with no invented price.
 *
 * Pure Kotlin, no Android: unit-testable on the JVM.
 */
object TollMath {

    /** A flagged run shorter than this is not a toll journey (slip road, stray OSM `toll=yes`). */
    const val MIN_TOLL_SECTION_M: Double = 500.0

    /** Toll distance below which no price is shown (the minimum fare dominates, "Tolls" only). */
    const val MIN_PRICE_TOLL_METERS: Double = 1_000.0

    /** Class-1 median price per tariff kilometre on the APRR grid (2026-02): 0.093–0.105 €/km. */
    const val EUR_PER_KM: Double = 0.096

    /** Smallest class-1 fare on the same grid (1.2 km hop). */
    const val MIN_FARE_EUR: Double = 0.20

    /**
     * One contiguous run of `toll`-flagged manoeuvres.
     *
     * @property startIndex index of the first flagged step in the route's step list.
     * @property endIndex index of the last flagged step (inclusive).
     * @property meters paid toll distance of the run: the sum of its named steps, or of all its
     *   steps when none is named.
     */
    data class TollSection(val startIndex: Int, val endIndex: Int, val meters: Double)

    /**
     * Splits [steps] into contiguous runs of `toll` steps and measures each run on its named
     * (real) toll road. Runs shorter than [MIN_TOLL_SECTION_M] are dropped.
     */
    fun sections(steps: List<RouteStep>): List<TollSection> {
        val out = ArrayList<TollSection>()
        var i = 0
        while (i < steps.size) {
            if (!steps[i].toll) {
                i++
                continue
            }
            val start = i
            var end = i
            while (end + 1 < steps.size && steps[end + 1].toll) end++
            val run = steps.subList(start, end + 1)
            val named = run.filter { it.name.isNotBlank() }
            val meters = (named.ifEmpty { run }).sumOf { it.distanceMeters.coerceAtLeast(0.0) }
            if (meters.isFinite() && meters >= MIN_TOLL_SECTION_M) {
                out += TollSection(startIndex = start, endIndex = end, meters = meters)
            }
            i = end + 1
        }
        return out
    }

    /** Total paid toll distance in metres; 0 when the route does not really use a toll road. */
    fun tollMeters(steps: List<RouteStep>): Double =
        sections(steps).sumOf { it.meters }.let { if (it.isFinite() && it > 0.0) it else 0.0 }

    /**
     * Estimated class-1 toll price in euros for [tollMeters], or null when there is no toll
     * distance to price ([tollMeters] below [MIN_PRICE_TOLL_METERS]).
     */
    fun estimateEur(tollMeters: Double): Double? {
        if (!tollMeters.isFinite() || tollMeters < MIN_PRICE_TOLL_METERS) return null
        return max(MIN_FARE_EUR, tollMeters / 1000.0 * EUR_PER_KM)
    }

    /** Short price text: one decimal below 10 €, whole euros above ("1.3 €", "12 €"). */
    fun formatEur(eur: Double): String {
        if (!eur.isFinite() || eur < 0.0) return "—"
        return if (eur >= 10.0) {
            String.format(Locale.ROOT, "%.0f €", eur)
        } else {
            String.format(Locale.ROOT, "%.1f €", eur)
        }
    }
}
