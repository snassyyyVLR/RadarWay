package com.radarway.app.core

import java.text.Normalizer
import java.util.Locale
import kotlin.math.cos
import kotlin.math.hypot
import org.json.JSONObject

/** The six fuels of the official French price feed, in display order. */
enum class FuelType(val code: String, val label: String, val priceField: String) {
    /** Diesel. */
    GAZOLE("gazole", "Gazole", "gazole_prix"),

    /** 95-octane petrol. */
    SP95("sp95", "SP95", "sp95_prix"),

    /** 98-octane petrol. */
    SP98("sp98", "SP98", "sp98_prix"),

    /** 95-octane petrol with up to 10 % ethanol. */
    E10("e10", "E10", "e10_prix"),

    /** Superethanol E85. */
    E85("e85", "E85", "e85_prix"),

    /** Automotive LPG (GPL carburant). */
    GPLC("gplc", "GPLc", "gplc_prix");

    companion object {
        /** Every fuel code: the default of `AppSettings.fuelTypesEnabled`. */
        val DEFAULT_ENABLED: Set<String> = FuelType.entries.map { it.code }.toSet()

        /** Case-insensitive code lookup (surrounding whitespace ignored), null when unknown. */
        fun fromCode(raw: String?): FuelType? {
            val code = raw?.trim()?.lowercase() ?: return null
            if (code.isEmpty()) return null
            return FuelType.entries.firstOrNull { it.code == code }
        }

        /** Enabled fuels from settings codes (unknown codes ignored), in enum declaration order. */
        fun enabled(codes: Set<String>): List<FuelType> {
            if (codes.isEmpty()) return emptyList()
            val wanted = codes.mapNotNull { fromCode(it) }.toSet()
            return FuelType.entries.filter { it in wanted }
        }
    }
}

/** A filling station from the feed (no brand in the dataset — address + city identify it). */
data class FuelStation(
    /** Feed identifier (the official `id`), unique per station. */
    val id: String,
    /** WGS84 latitude in degrees. */
    val lat: Double,
    /** WGS84 longitude in degrees. */
    val lon: Double,
    /** Street address as published (`adresse`). */
    val address: String = "",
    /** City (`ville`). */
    val city: String = "",
    /** Postal code (`cp`). */
    val postalCode: String = "",
    /** Valid prices in €/L per fuel; fuels without a valid price are absent. */
    val prices: Map<FuelType, Double> = emptyMap()
) {
    /** The station position as a [LatLon]. */
    val latLon: LatLon get() = LatLon(lat, lon)

    /** Stored price in €/L of [fuel], or null when the station does not sell it. */
    fun price(fuel: FuelType): Double? = prices[fuel]
}

/** A priced offer: station + fuel + price + where it sits relative to a reference/route. */
data class FuelOffer(
    /** The station selling [fuel] at [priceEur]. */
    val station: FuelStation,
    /** The offered fuel. */
    val fuel: FuelType,
    /** Price in €/L. */
    val priceEur: Double,
    /** Straight-line distance from the reference point (`near`), metres; 0 when no reference. */
    val distanceMeters: Double = 0.0,
    /** Distance along the route from its origin, metres; 0 when not a route query. */
    val alongRouteMeters: Double = 0.0,
    /** Straight-line distance from the route polyline, metres; 0 when not a route query. */
    val offRouteMeters: Double = 0.0
)

/** A station matched to a route polyline with its position along it. */
data class RouteStation(
    /** The matched station. */
    val station: FuelStation,
    /** Distance along the route from its origin, metres. */
    val alongRouteMeters: Double,
    /** Straight-line distance from the route polyline, metres. */
    val offRouteMeters: Double
)

/** Pure fuel-station selection, parsing and formatting helpers. */
object FuelPrices {

    /** Prices at or above this many €/L are rejected as garbage. */
    private const val MAX_PRICE_EUR = 10.0

    /** Earth radius used by [Geo.distanceMeters]; 1° of latitude is 111 194.9 m. */
    private const val EARTH_RADIUS_M = 6_371_008.8
    private const val DEG = Math.PI / 180.0
    private val METERS_PER_DEG_LAT: Double = EARTH_RADIUS_M * DEG

    /** Placeholder shown when a price is not a usable number. */
    private const val NO_PRICE = "\u2014"

    // ---------------------------------------------------------------------------------------
    // Parsing
    // ---------------------------------------------------------------------------------------

    /**
     * Opendatasoft records JSON → stations. Never throws: bad JSON → empty list; malformed
     * records skipped; a station without any valid price is dropped; duplicate ids kept once
     * (first wins).
     *
     * Coordinates come from `geom` (`lat`/`lon`) and fall back to the integer `latitude`/
     * `longitude` fields, which are in 1e-5 degrees (4893270 → 48.9327). A record whose
     * coordinates are missing, non-numeric or outside lat -90..90 / lon -180..180 is skipped.
     * A price is valid when it is finite, strictly positive and below 10 €/L; missing, null,
     * zero, negative or absurd values leave that fuel absent.
     */
    fun parseStations(json: String): List<FuelStation> {
        if (json.isBlank()) return emptyList()
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return emptyList()
        }
        val results = root.optJSONArray("results") ?: return emptyList()
        val stations = ArrayList<FuelStation>(results.length())
        val seen = HashSet<String>()
        for (i in 0 until results.length()) {
            val record = results.optJSONObject(i) ?: continue
            val station = try {
                parseStation(record)
            } catch (e: Exception) {
                null
            } ?: continue
            if (seen.add(station.id)) stations += station
        }
        return stations
    }

    /** One `results` entry → station, or null when it lacks an id, coordinates or any valid price. */
    private fun parseStation(obj: JSONObject): FuelStation? {
        val id = stationId(obj) ?: return null
        val position = coordinates(obj) ?: return null
        val prices = LinkedHashMap<FuelType, Double>()
        for (fuel in FuelType.entries) {
            val price = numeric(obj.opt(fuel.priceField)) ?: continue
            if (isValidPrice(price)) prices[fuel] = price
        }
        if (prices.isEmpty()) return null
        return FuelStation(
            id = id,
            lat = position.lat,
            lon = position.lon,
            address = text(obj, "adresse"),
            city = text(obj, "ville"),
            postalCode = text(obj, "cp"),
            prices = prices
        )
    }

    /** Feed `id` as text (numeric ids lose any fractional part), null when absent or blank. */
    private fun stationId(obj: JSONObject): String? {
        val raw = obj.opt("id") ?: return null
        val id = when (raw) {
            is Number -> raw.toLong().toString()
            is String -> raw.trim()
            else -> ""
        }
        return id.ifEmpty { null }
    }

    /** A JSON number or numeric string as Double; anything else null. */
    private fun numeric(raw: Any?): Double? = when (raw) {
        is Number -> raw.toDouble()
        is String -> raw.trim().toDoubleOrNull()
        else -> null
    }

    /** A JSON string trimmed; a numeric field rendered as an integer string; else empty. */
    private fun text(obj: JSONObject, key: String): String = when (val raw = obj.opt(key)) {
        is String -> raw.trim()
        is Number -> raw.toLong().toString()
        else -> ""
    }

    private fun isValidPrice(price: Double): Boolean =
        price.isFinite() && price > 0.0 && price < MAX_PRICE_EUR

    private fun isValidLatLon(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && lat in -90.0..90.0 && lon in -180.0..180.0

    /** `geom` first, then the 1e-5-degree integer `latitude`/`longitude` fallback. */
    private fun coordinates(obj: JSONObject): LatLon? {
        val geom = obj.optJSONObject("geom")
        if (geom != null) {
            val lat = numeric(geom.opt("lat")) ?: Double.NaN
            val lon = numeric(geom.opt("lon")) ?: Double.NaN
            if (isValidLatLon(lat, lon)) return LatLon(lat, lon)
        }
        val rawLat = numeric(obj.opt("latitude")) ?: return null
        val rawLon = numeric(obj.opt("longitude")) ?: return null
        val lat = rawLat / 1e5
        val lon = rawLon / 1e5
        return if (isValidLatLon(lat, lon)) LatLon(lat, lon) else null
    }

    // ---------------------------------------------------------------------------------------
    // Route matching
    // ---------------------------------------------------------------------------------------

    /**
     * Stations within [corridorMeters] straight-line of [route], each with its along-route and
     * off-route metres, sorted by along-route distance ascending (input order breaks ties).
     *
     * The projection is planar: every route segment is handled in a local equirectangular frame
     * at the segment's mid-latitude whose north-south scale matches [Geo.distanceMeters]
     * (R·π/180 m per degree), and along-route distances accumulate [Geo.distanceMeters] segment
     * lengths. A station before the origin or beyond the destination clamps to that end vertex
     * (along = 0 or the route length, off-route = distance to the vertex). `route.size < 2`
     * yields an empty list.
     */
    fun alongRoute(stations: List<FuelStation>, route: List<LatLon>, corridorMeters: Double): List<RouteStation> {
        if (stations.isEmpty() || route.size < 2) return emptyList()
        val cumulative = DoubleArray(route.size)
        for (i in 1 until route.size) {
            cumulative[i] = cumulative[i - 1] + Geo.distanceMeters(route[i - 1], route[i])
        }
        val out = ArrayList<RouteStation>(stations.size)
        for (station in stations) {
            val match = project(station.latLon, route, cumulative) ?: continue
            if (match.offRouteMeters <= corridorMeters) {
                out += RouteStation(station, match.alongRouteMeters, match.offRouteMeters)
            }
        }
        return out.sortedBy { it.alongRouteMeters }
    }

    /** Position of a point relative to the route: along-route and off-route metres. */
    private class Projection(val alongRouteMeters: Double, val offRouteMeters: Double)

    /**
     * Closest projection of [point] onto the polyline [route] ([cumulative] holds the distance
     * from the origin at each vertex). Returns the projection with the smallest perpendicular
     * distance, or null when the coordinates are not finite.
     */
    private fun project(point: LatLon, route: List<LatLon>, cumulative: DoubleArray): Projection? {
        if (!point.lat.isFinite() || !point.lon.isFinite()) return null
        var bestPerp = Double.POSITIVE_INFINITY
        var bestAlong = 0.0
        for (i in 0 until route.size - 1) {
            val a = route[i]
            val b = route[i + 1]
            val metersPerDegLon = METERS_PER_DEG_LAT * cos(((a.lat + b.lat) / 2.0) * DEG)
            val bx = (b.lon - a.lon) * metersPerDegLon
            val by = (b.lat - a.lat) * METERS_PER_DEG_LAT
            val px = (point.lon - a.lon) * metersPerDegLon
            val py = (point.lat - a.lat) * METERS_PER_DEG_LAT
            val lengthSq = bx * bx + by * by
            val t = if (lengthSq > 0.0) ((px * bx + py * by) / lengthSq).coerceIn(0.0, 1.0) else 0.0
            val perp = hypot(px - bx * t, py - by * t)
            if (!perp.isFinite() || perp >= bestPerp) continue
            bestPerp = perp
            bestAlong = cumulative[i] + (cumulative[i + 1] - cumulative[i]) * t
        }
        if (!bestPerp.isFinite()) return null
        return Projection(bestAlong, bestPerp)
    }

    // ---------------------------------------------------------------------------------------
    // Selection
    // ---------------------------------------------------------------------------------------

    /**
     * For each fuel in [fuels] (enum order as given): the [limitPerFuel] cheapest stations having
     * that fuel, sorted by price ascending then distance from [near] ascending then id. A
     * non-positive [limitPerFuel] yields an empty list. `distanceMeters` = distance from [near]
     * when given (0 otherwise). Flattened in [fuels] order.
     */
    fun cheapest(
        stations: List<FuelStation>,
        fuels: List<FuelType>,
        limitPerFuel: Int = 1,
        near: LatLon? = null
    ): List<FuelOffer> {
        val limit = limitPerFuel.coerceAtLeast(0)
        if (limit == 0 || fuels.isEmpty() || stations.isEmpty()) return emptyList()
        val out = ArrayList<FuelOffer>()
        for (fuel in fuels) {
            val offers = ArrayList<FuelOffer>(stations.size)
            for (station in stations) {
                val price = station.price(fuel) ?: continue
                if (!isValidPrice(price)) continue
                val distance = if (near != null) Geo.distanceMeters(near, station.latLon) else 0.0
                offers += FuelOffer(
                    station = station,
                    fuel = fuel,
                    priceEur = price,
                    distanceMeters = distance
                )
            }
            offers.sortWith(compareBy({ it.priceEur }, { it.distanceMeters }, { it.station.id }))
            out += offers.take(limit)
        }
        return out
    }

    /**
     * Same as [cheapest] but only for stations within [corridorMeters] of [route]: sorted by
     * price then along-route distance (then id); `alongRouteMeters`/`offRouteMeters` filled,
     * `distanceMeters` = 0. A non-positive [limitPerFuel] yields an empty list. Flattened in
     * [fuels] order.
     */
    fun cheapestAlongRoute(
        stations: List<FuelStation>,
        route: List<LatLon>,
        corridorMeters: Double,
        fuels: List<FuelType>,
        limitPerFuel: Int = 1
    ): List<FuelOffer> {
        val limit = limitPerFuel.coerceAtLeast(0)
        if (limit == 0 || fuels.isEmpty()) return emptyList()
        val matched = alongRoute(stations, route, corridorMeters)
        if (matched.isEmpty()) return emptyList()
        val out = ArrayList<FuelOffer>()
        for (fuel in fuels) {
            val offers = ArrayList<FuelOffer>(matched.size)
            for (rs in matched) {
                val price = rs.station.price(fuel) ?: continue
                if (!isValidPrice(price)) continue
                offers += FuelOffer(
                    station = rs.station,
                    fuel = fuel,
                    priceEur = price,
                    distanceMeters = 0.0,
                    alongRouteMeters = rs.alongRouteMeters,
                    offRouteMeters = rs.offRouteMeters
                )
            }
            offers.sortWith(compareBy({ it.priceEur }, { it.alongRouteMeters }, { it.station.id }))
            out += offers.take(limit)
        }
        return out
    }

    /** The cheapest enabled fuel of one station (ties → [fuels] order), or null when it has none of them. */
    fun cheapestAt(station: FuelStation, fuels: List<FuelType>): FuelOffer? {
        var best: FuelOffer? = null
        for (fuel in fuels) {
            val price = station.price(fuel) ?: continue
            if (!isValidPrice(price)) continue
            if (best == null || price < best.priceEur) {
                best = FuelOffer(station = station, fuel = fuel, priceEur = price)
            }
        }
        return best
    }

    /** Nearest station to [point] within [maxMeters] (any price), or null. */
    fun nearestStation(stations: List<FuelStation>, point: LatLon, maxMeters: Double): FuelStation? {
        var best: FuelStation? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (station in stations) {
            val distance = Geo.distanceMeters(point, station.latLon)
            if (distance <= maxMeters && distance < bestDistance) {
                best = station
                bestDistance = distance
            }
        }
        return best
    }

    // ---------------------------------------------------------------------------------------
    // Formatting
    // ---------------------------------------------------------------------------------------

    /** Words that mark a place as a filling station (fuel category labels, fuels, French brands). */
    private val FUEL_PLACE_KEYWORDS = listOf(
        "station service", "station essence", "station d essence", "station a essence",
        "station gaz", "station de service", "fuel station", "gas station", "petrol station",
        "filling station", "essence", "carburant", "gazole", "gasoil", "diesel", "sp95", "sp98",
        "e85", "gplc", "totalenergies", "total access", "esso", "shell", "avia", "intermarche",
        "carrefour", "leclerc", "auchan", "super u", "hyper u", "netto", "repsol", "agip", "texaco"
    )

    /**
     * True when the name of a search result looks like a filling station: a fuel phrase, a fuel
     * name or a fuel brand. The route planner uses it to match a destination place to the official
     * fuel feed with a wider radius than a plain landmark (OSM and the feed place the station a
     * few hundred metres apart).
     */
    fun looksLikeFuelPlace(name: String, displayName: String = ""): Boolean {
        val joined = (name + " " + displayName).lowercase(Locale.ROOT)
        val folded = Normalizer.normalize(joined, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        if (folded.isEmpty()) return false
        return FUEL_PLACE_KEYWORDS.any { keyword -> folded.contains(keyword) }
    }

    /** "1.879 €/L" (Locale.ROOT, 3 decimals); "—" when not finite/positive. */
    fun formatPrice(priceEur: Double): String =
        if (priceEur.isFinite() && priceEur > 0.0) String.format(Locale.ROOT, "%.3f €/L", priceEur) else NO_PRICE

    /** "1.879" (3 decimals, Locale.ROOT); "—" when not finite/positive. */
    fun formatShort(priceEur: Double): String =
        if (priceEur.isFinite() && priceEur > 0.0) String.format(Locale.ROOT, "%.3f", priceEur) else NO_PRICE

    /** Short map label for a station: "<Fuel label> <price, 3 decimals>" using its cheapest enabled fuel (e.g. "Gazole 1.879"), or null when it has no enabled fuel. */
    fun mapLabel(station: FuelStation, fuels: List<FuelType>): String? {
        val offer = cheapestAt(station, fuels) ?: return null
        return offer.fuel.label + " " + formatShort(offer.priceEur)
    }

    /** Station place text: "address, city" (skipping blank parts), falling back to city, postal code, then "lat, lon" 4 decimals. */
    fun stationPlaceText(station: FuelStation): String {
        val address = station.address.trim()
        val city = station.city.trim()
        val postalCode = station.postalCode.trim()
        if (address.isNotEmpty() && city.isNotEmpty()) return "$address, $city"
        if (address.isNotEmpty()) return address
        if (city.isNotEmpty()) return city
        if (postalCode.isNotEmpty()) return postalCode
        return String.format(Locale.ROOT, "%.4f, %.4f", station.lat, station.lon)
    }
}
