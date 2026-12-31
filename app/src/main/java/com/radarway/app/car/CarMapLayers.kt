package com.radarway.app.car

import com.radarway.app.core.FuelPrices
import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.TrafficLevel
import com.radarway.app.core.TrafficSegment
import kotlin.math.abs
import kotlin.math.cos

/** One fuel price plate on the car map ("Gazole 1.879"). */
data class CarFuelMarker(
    val position: LatLon,
    val label: String,
    val fuel: FuelType,
    val priceEur: Double
)

/**
 * Pure helpers for the car map's traffic / fuel layers — the same data the phone map draws
 * (`DriveEngine.trafficMapSegments` / `DriveEngine.fuelMapStations`): traffic colours from the
 * shared sheet and the per-station price label (first enabled fuel the station sells leads,
 * exactly like `MapMarkers.buildFuelFeatureCollection`).
 *
 * Unit-tested in `CarMapLayersTest`.
 */
object CarMapLayers {

    /** How many fuel plates the car map draws at most (nearest first). */
    const val MAX_FUEL_MARKERS = 12

    /** Phone map traffic colours (MapMarkers traffic layer): free / slow / jam / closed. */
    fun trafficColor(level: TrafficLevel): Int = when (level) {
        TrafficLevel.FREE -> 0xFF2E9E5B.toInt()
        TrafficLevel.SLOW -> 0xFFF2A03D.toInt()
        TrafficLevel.JAM -> 0xFFE53935.toInt()
        TrafficLevel.CLOSED -> 0xFF8E1B1B.toInt()
    }

    /** Compact label of a station: "<fuel label> <price>" using the first enabled fuel it sells. */
    fun fuelLabel(station: FuelStation, fuels: List<FuelType>): String? {
        val fuel = fuels.firstOrNull { station.price(it) != null } ?: return null
        val price = station.price(fuel) ?: return null
        return "${fuel.label} ${FuelPrices.formatShort(price)}"
    }

    /** Every enabled fuel's price at [station]: "Gazole 1.879 · SP95 1.799 · E10 —". */
    fun fuelPriceLine(station: FuelStation, fuels: List<FuelType>): String =
        fuels.joinToString(" · ") { fuel ->
            val price = station.price(fuel)
            fuel.label + " " + (if (price != null) FuelPrices.formatShort(price) else "—")
        }

    /**
     * Fuel plates for the car map: [stations] that sell at least one of [fuels], nearest to
     * [near] first (unordered when [near] is null), at most [limit].
     */
    fun fuelMarkers(
        stations: List<FuelStation>,
        fuels: List<FuelType>,
        near: LatLon?,
        limit: Int = MAX_FUEL_MARKERS
    ): List<CarFuelMarker> {
        if (limit <= 0 || fuels.isEmpty()) return emptyList()
        val out = ArrayList<CarFuelMarker>(minOf(stations.size, limit))
        for (s in stations) {
            val fuel = fuels.firstOrNull { s.price(it) != null } ?: continue
            val price = s.price(fuel) ?: continue
            out += CarFuelMarker(s.latLon, "${fuel.label} ${FuelPrices.formatShort(price)}", fuel, price)
        }
        val ordered = if (near != null) out.sortedBy { Geo.distanceMeters(near, it.position) } else out
        return ordered.take(limit)
    }

    /**
     * Cheap visibility test for a traffic segment: the segment's first, middle and last points
     * are checked against the degree box of half-size [radiusMeters] around [centre]. Avoids
     * projecting (trig) segments that cannot be on screen.
     */
    fun segmentNear(segment: TrafficSegment, centre: LatLon, radiusMeters: Double): Boolean {
        val pts = segment.points
        if (pts.isEmpty()) return false
        val dLat = radiusMeters / CarProjection.METERS_PER_DEG_LAT
        val dLon = dLat / cos(Math.toRadians(centre.lat)).coerceAtLeast(0.02)
        val indices = intArrayOf(0, pts.size / 2, pts.size - 1)
        for (i in indices) {
            val p = pts[i]
            if (abs(p.lat - centre.lat) <= dLat && abs(p.lon - centre.lon) <= dLon) return true
        }
        return false
    }
}
