package com.radarway.app.core

import kotlin.math.cos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parsing, selection, route-projection and formatting helpers of [FuelPrices]. */
class FuelPricesTest {

    private val near = LatLon(48.85, 2.35)

    private fun station(
        id: String,
        lat: Double = near.lat,
        lon: Double = near.lon,
        address: String = "",
        city: String = "",
        postalCode: String = "",
        prices: Map<FuelType, Double> = emptyMap()
    ) = FuelStation(id, lat, lon, address, city, postalCode, prices)

    private val recordsJson = """
        {
          "total_count": 6,
          "results": [
            {
              "id": 92230008,
              "geom": {"lon": 2.3044, "lat": 48.9327},
              "latitude": 4800000, "longitude": 200000,
              "adresse": "192 Avenue Louis Roche", "ville": "Gennevilliers", "cp": "92230",
              "gazole_prix": 1.999, "sp95_prix": 1.999, "sp98_prix": 2.049, "e10_prix": 1.949,
              "e85_prix": null, "gplc_prix": null
            },
            {
              "id": 75001,
              "geom": null,
              "latitude": 4885670, "longitude": 235220,
              "adresse": "  1 Rue de Rivoli  ", "ville": " Paris ", "cp": "75001",
              "gazole_prix": 1.879, "sp95_prix": 1.899, "sp98_prix": 2.099, "e10_prix": 1.849
            },
            {
              "id": 15,
              "geom": {"lon": 2.3, "lat": 95.0},
              "adresse": "Hors bornes", "ville": "Nulle Part", "cp": "00000",
              "gazole_prix": 1.70
            },
            {
              "id": 14,
              "geom": {"lon": 2.3, "lat": 48.8},
              "adresse": "Sans prix", "ville": "Nulle Part", "cp": "00000",
              "gazole_prix": null, "sp95_prix": 0, "sp98_prix": -1.2, "e10_prix": 99.9, "e85_prix": 10.0
            },
            {
              "id": 92230008,
              "geom": {"lon": 2.0, "lat": 48.0},
              "adresse": "Doublon", "ville": "Ailleurs", "cp": "00000",
              "gazole_prix": 1.111
            },
            "pas un objet"
          ]
        }
    """.trimIndent()

    @Test
    fun parseStations_keeps_good_records_and_skips_malformed_ones() {
        val stations = FuelPrices.parseStations(recordsJson)
        assertEquals(2, stations.size)

        val first = stations[0]
        assertEquals("92230008", first.id)
        // `geom` wins over the integer latitude/longitude fields (which would give 48.0 / 2.0).
        assertEquals(48.9327, first.lat, 1e-9)
        assertEquals(2.3044, first.lon, 1e-9)
        assertEquals(LatLon(48.9327, 2.3044), first.latLon)
        assertEquals("192 Avenue Louis Roche", first.address)
        assertEquals("Gennevilliers", first.city)
        assertEquals("92230", first.postalCode)
        assertEquals(
            mapOf(
                FuelType.GAZOLE to 1.999,
                FuelType.SP95 to 1.999,
                FuelType.SP98 to 2.049,
                FuelType.E10 to 1.949
            ),
            first.prices
        )
        assertNull(first.price(FuelType.E85))
        assertNull(first.price(FuelType.GPLC))

        // Second record: no geom, coordinates fall back to latitude/longitude in 1e-5 degrees.
        val second = stations[1]
        assertEquals("75001", second.id)
        assertEquals(48.8567, second.lat, 1e-9)
        assertEquals(2.3522, second.lon, 1e-9)
        assertEquals("1 Rue de Rivoli", second.address)
        assertEquals("Paris", second.city)
        assertEquals(1.879, second.price(FuelType.GAZOLE)!!, 1e-9)
        assertEquals(1.849, second.price(FuelType.E10)!!, 1e-9)
        assertNull(second.price(FuelType.E85))
        assertNull(second.price(FuelType.GPLC))
    }

    @Test
    fun parseStations_rejects_invalid_prices_and_keeps_valid_ones() {
        val json = """
            {"results":[
              {"id":"STR-1","geom":{"lat":48.85,"lon":2.35},
               "gazole_prix":1.95,"sp98_prix":0,"e10_prix":-1.5,"e85_prix":99.9,"gplc_prix":10.0}
            ]}
        """.trimIndent()
        val stations = FuelPrices.parseStations(json)
        assertEquals(1, stations.size)
        assertEquals("STR-1", stations[0].id)
        assertEquals(setOf(FuelType.GAZOLE), stations[0].prices.keys)
        assertEquals(1.95, stations[0].price(FuelType.GAZOLE)!!, 1e-9)
        assertNull(stations[0].price(FuelType.SP95))
    }

    @Test
    fun parseStations_never_throws_on_bad_input() {
        assertTrue(FuelPrices.parseStations("not json").isEmpty())
        assertTrue(FuelPrices.parseStations("").isEmpty())
        assertTrue(FuelPrices.parseStations("   ").isEmpty())
        assertTrue(FuelPrices.parseStations("{}").isEmpty())
        assertTrue(FuelPrices.parseStations("[]").isEmpty())
        assertTrue(FuelPrices.parseStations("""{"results": null}""").isEmpty())
        assertTrue(FuelPrices.parseStations("""{"results": []}""").isEmpty())
        assertTrue(FuelPrices.parseStations("""{"results": "oops"}""").isEmpty())
        assertTrue(FuelPrices.parseStations("""{"results": [null, 3, "x", {}]}""").isEmpty())
    }

    @Test
    fun fuelType_codes_and_lookup() {
        assertEquals(
            listOf(FuelType.GAZOLE, FuelType.SP95, FuelType.SP98, FuelType.E10, FuelType.E85, FuelType.GPLC),
            FuelType.entries.toList()
        )
        assertEquals(listOf("gazole", "sp95", "sp98", "e10", "e85", "gplc"), FuelType.entries.map { it.code })
        assertEquals(
            listOf("gazole_prix", "sp95_prix", "sp98_prix", "e10_prix", "e85_prix", "gplc_prix"),
            FuelType.entries.map { it.priceField }
        )
        assertEquals("GPLc", FuelType.GPLC.label)

        assertEquals(FuelType.GAZOLE, FuelType.fromCode("gazole"))
        assertEquals(FuelType.GAZOLE, FuelType.fromCode("GAZOLE"))
        assertEquals(FuelType.SP98, FuelType.fromCode(" Sp98 "))
        assertEquals(FuelType.E85, FuelType.fromCode("e85"))
        assertNull(FuelType.fromCode(null))
        assertNull(FuelType.fromCode(""))
        assertNull(FuelType.fromCode("   "))
        assertNull(FuelType.fromCode("diesel"))
        assertNull(FuelType.fromCode("sp100"))
    }

    @Test
    fun fuelType_enabled_keeps_declaration_order_and_ignores_unknown_codes() {
        assertEquals(setOf("gazole", "sp95", "sp98", "e10", "e85", "gplc"), FuelType.DEFAULT_ENABLED)
        assertEquals(
            listOf(FuelType.GAZOLE, FuelType.E85),
            FuelType.enabled(setOf("e85", "gazole", "inconnu"))
        )
        assertEquals(
            listOf(FuelType.SP95, FuelType.SP98, FuelType.E10, FuelType.E85, FuelType.GPLC),
            FuelType.enabled(setOf("e85", "sp95", "gplc", "e10", "sp98"))
        )
        assertEquals(listOf(FuelType.E10), FuelType.enabled(setOf("E10")))
        assertTrue(FuelType.enabled(emptySet()).isEmpty())
        assertTrue(FuelType.enabled(setOf("inconnu")).isEmpty())
    }

    @Test
    fun formatPrice_and_formatShort_use_three_decimals_root_locale() {
        assertEquals("1.879 €/L", FuelPrices.formatPrice(1.879))
        assertEquals("1.900 €/L", FuelPrices.formatPrice(1.9))
        assertEquals("2.000 €/L", FuelPrices.formatPrice(2.0))
        assertEquals("1.879", FuelPrices.formatShort(1.879))
        assertEquals("1.900", FuelPrices.formatShort(1.9))
        for (bad in listOf(0.0, -0.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            assertEquals("—", FuelPrices.formatPrice(bad))
            assertEquals("—", FuelPrices.formatShort(bad))
        }
    }

    @Test
    fun cheapest_orders_by_price_then_distance_then_id() {
        val oneKmNorth = Geo.destination(near, 0.0, 1000.0)
        val twoKmNorth = Geo.destination(near, 0.0, 2000.0)
        val stations = listOf(
            station("300", prices = mapOf(FuelType.GAZOLE to 1.80)),
            station("050", twoKmNorth.lat, twoKmNorth.lon, prices = mapOf(FuelType.GAZOLE to 1.90)),
            station("200", oneKmNorth.lat, oneKmNorth.lon, prices = mapOf(FuelType.GAZOLE to 1.90)),
            station("100", oneKmNorth.lat, oneKmNorth.lon, prices = mapOf(FuelType.GAZOLE to 1.90))
        )
        val offers = FuelPrices.cheapest(stations, listOf(FuelType.GAZOLE), limitPerFuel = 10, near = near)
        // 050 would win an id tie-break but is the farthest, so distance decides before id.
        assertEquals(listOf("300", "100", "200", "050"), offers.map { it.station.id })
        assertEquals(1.80, offers[0].priceEur, 1e-9)
        assertEquals(0.0, offers[0].distanceMeters, 1e-6)
        assertEquals(1000.0, offers[1].distanceMeters, 0.5)
        assertEquals(offers[1].distanceMeters, offers[2].distanceMeters, 1e-9)
        assertEquals(2000.0, offers[3].distanceMeters, 1.0)
        assertTrue(offers.all { it.fuel == FuelType.GAZOLE && it.alongRouteMeters == 0.0 && it.offRouteMeters == 0.0 })

        val limited = FuelPrices.cheapest(stations, listOf(FuelType.GAZOLE), limitPerFuel = 2, near = near)
        assertEquals(listOf("300", "100"), limited.map { it.station.id })

        // Without a reference point every distance is 0 and ids break ties.
        val samePrice = listOf(
            station("c", prices = mapOf(FuelType.GAZOLE to 1.90)),
            station("a", prices = mapOf(FuelType.GAZOLE to 1.90)),
            station("z", prices = mapOf(FuelType.GAZOLE to 1.80)),
            station("b", prices = mapOf(FuelType.GAZOLE to 1.90))
        )
        val noNear = FuelPrices.cheapest(samePrice, listOf(FuelType.GAZOLE), limitPerFuel = 10)
        assertEquals(listOf("z", "a", "b", "c"), noNear.map { it.station.id })
        assertTrue(noNear.all { it.distanceMeters == 0.0 })
    }

    @Test
    fun cheapest_flattens_by_fuel_and_honours_limits() {
        val stations = listOf(
            station("s1", prices = mapOf(FuelType.GAZOLE to 1.80, FuelType.E10 to 1.75)),
            station("s2", prices = mapOf(FuelType.GAZOLE to 1.90, FuelType.E10 to 1.65)),
            station("s3", prices = mapOf(FuelType.E10 to 1.99))
        )
        val offers = FuelPrices.cheapest(stations, listOf(FuelType.GAZOLE, FuelType.E10), limitPerFuel = 2)
        assertEquals(
            listOf(
                FuelType.GAZOLE to "s1",
                FuelType.GAZOLE to "s2",
                FuelType.E10 to "s2",
                FuelType.E10 to "s1"
            ),
            offers.map { it.fuel to it.station.id }
        )
        assertEquals(1.65, offers[2].priceEur, 1e-9)

        // Fuel order follows the caller's list, not enum order.
        val reversed = FuelPrices.cheapest(stations, listOf(FuelType.E10, FuelType.GAZOLE), limitPerFuel = 1)
        assertEquals(listOf(FuelType.E10 to "s2", FuelType.GAZOLE to "s1"), reversed.map { it.fuel to it.station.id })

        // A fuel no station sells contributes nothing.
        val missing = FuelPrices.cheapest(stations, listOf(FuelType.SP98, FuelType.GAZOLE), limitPerFuel = 1)
        assertEquals(listOf(FuelType.GAZOLE to "s1"), missing.map { it.fuel to it.station.id })

        assertTrue(FuelPrices.cheapest(stations, listOf(FuelType.GAZOLE), limitPerFuel = 0).isEmpty())
        assertTrue(FuelPrices.cheapest(stations, listOf(FuelType.GAZOLE), limitPerFuel = -3).isEmpty())
        assertTrue(FuelPrices.cheapest(stations, emptyList(), limitPerFuel = 2).isEmpty())
        assertTrue(FuelPrices.cheapest(emptyList(), listOf(FuelType.GAZOLE), limitPerFuel = 2).isEmpty())

        // Garbage prices on a hand-built station are ignored.
        val garbage = listOf(station("x", prices = mapOf(FuelType.GAZOLE to 0.0, FuelType.E10 to 99.0)))
        assertTrue(FuelPrices.cheapest(garbage, listOf(FuelType.GAZOLE, FuelType.E10), limitPerFuel = 3).isEmpty())
    }

    @Test
    fun cheapestAlongRoute_filters_corridor_and_orders_by_price_then_along() {
        val route = listOf(LatLon(48.80, 2.35), LatLon(48.90, 2.35))
        val lonScale = metersPerDegLon(48.85)
        val stations = listOf(
            station("s5", 48.84, 2.35 + 2000.0 / lonScale, prices = mapOf(FuelType.GAZOLE to 1.10)),
            station("s2", 48.81, 2.35, prices = mapOf(FuelType.GAZOLE to 1.85, FuelType.E10 to 1.75)),
            station("s7", 48.78, 2.35, prices = mapOf(FuelType.GAZOLE to 1.05)),
            station("s8", 48.85, 2.35, prices = mapOf(FuelType.E10 to 1.50)),
            station("s4", 48.83, 2.35 + 500.0 / lonScale, prices = mapOf(FuelType.GAZOLE to 1.60)),
            station("s3", 48.89, 2.35, prices = mapOf(FuelType.GAZOLE to 1.85, FuelType.E10 to 1.80)),
            station("s6", 48.795, 2.35, prices = mapOf(FuelType.GAZOLE to 1.70))
        )

        val gazole = FuelPrices.cheapestAlongRoute(stations, route, 1000.0, listOf(FuelType.GAZOLE), limitPerFuel = 10)
        // s5 (2 km off) and s7 (2.2 km beyond the origin) are outside the corridor; s8 sells no gazole.
        assertEquals(listOf("s4", "s6", "s2", "s3"), gazole.map { it.station.id })
        assertTrue(gazole.all { it.fuel == FuelType.GAZOLE && it.distanceMeters == 0.0 })

        val first = gazole[0]
        assertEquals(1.60, first.priceEur, 1e-9)
        // 0.03° of latitude from the origin, measured with Geo.distanceMeters (≈ 3 335.9 m).
        assertEquals(Geo.distanceMeters(route[0], LatLon(48.83, 2.35)), first.alongRouteMeters, 1.0)
        assertEquals(500.0, first.offRouteMeters, 2.0)

        // A station just before the origin clamps to along = 0 and is measured to the origin vertex.
        val second = gazole[1]
        assertEquals(1.70, second.priceEur, 1e-9)
        assertEquals(0.0, second.alongRouteMeters, 1e-9)
        assertEquals(556.0, second.offRouteMeters, 2.0)

        // Same price: the station earlier along the route comes first.
        assertEquals(1.85, gazole[2].priceEur, 1e-9)
        assertEquals(1.85, gazole[3].priceEur, 1e-9)
        assertEquals(1112.0, gazole[2].alongRouteMeters, 5.0)
        assertTrue(gazole[2].alongRouteMeters < gazole[3].alongRouteMeters)

        // Limit applies per fuel; E10 is cheapest at s8 (on the route midpoint).
        val both = FuelPrices.cheapestAlongRoute(
            stations, route, 1000.0, listOf(FuelType.GAZOLE, FuelType.E10), limitPerFuel = 1
        )
        assertEquals(listOf(FuelType.GAZOLE to "s4", FuelType.E10 to "s8"), both.map { it.fuel to it.station.id })
        assertEquals(1.50, both[1].priceEur, 1e-9)
        assertEquals(5560.0, both[1].alongRouteMeters, 5.0)
        assertEquals(0.0, both[1].offRouteMeters, 1e-6)

        // Tighter corridor keeps only the stations on the route itself.
        val tight = FuelPrices.cheapestAlongRoute(stations, route, 200.0, listOf(FuelType.GAZOLE), limitPerFuel = 10)
        assertEquals(listOf("s2", "s3"), tight.map { it.station.id })

        assertTrue(FuelPrices.cheapestAlongRoute(stations, route, 1000.0, listOf(FuelType.GAZOLE), limitPerFuel = 0).isEmpty())
        assertTrue(FuelPrices.cheapestAlongRoute(stations, listOf(route[0]), 1000.0, listOf(FuelType.GAZOLE)).isEmpty())
        assertTrue(FuelPrices.cheapestAlongRoute(stations, route, 1000.0, emptyList()).isEmpty())
    }

    @Test
    fun alongRoute_projects_stations_onto_the_polyline() {
        val route = listOf(LatLon(48.85, 2.30), LatLon(48.85, 2.40), LatLon(48.95, 2.40))
        val seg1 = Geo.distanceMeters(route[0], route[1])
        val seg2 = Geo.distanceMeters(route[1], route[2])
        val total = seg1 + seg2
        val lonScale = metersPerDegLon(48.85)

        val stations = listOf(
            station("beyond", 48.95 + 1112.0 / M_PER_DEG_LAT, 2.40),
            station("edgeOut", 48.85 + 301.0 / M_PER_DEG_LAT, 2.30 + 1032.0 / lonScale),
            station("mid2", 48.90, 2.40 + 73.0 / metersPerDegLon(48.90)),
            station("before", 48.85, 2.30 - 731.0 / lonScale),
            station("edgeIn", 48.85 + 299.0 / M_PER_DEG_LAT, 2.30 + 1030.0 / lonScale),
            station("mid1", 48.85 + 200.0 / M_PER_DEG_LAT, 2.35)
        )

        val res = FuelPrices.alongRoute(stations, route, 1500.0)
        assertEquals(listOf("before", "edgeIn", "edgeOut", "mid1", "mid2", "beyond"), res.map { it.station.id })

        val byId = res.associateBy { it.station.id }
        assertEquals(0.0, byId.getValue("before").alongRouteMeters, 1e-6)
        assertEquals(731.0, byId.getValue("before").offRouteMeters, 1.0)
        assertEquals(1030.0, byId.getValue("edgeIn").alongRouteMeters, 2.0)
        assertEquals(299.0, byId.getValue("edgeIn").offRouteMeters, 0.5)
        assertEquals(1032.0, byId.getValue("edgeOut").alongRouteMeters, 2.0)
        assertEquals(301.0, byId.getValue("edgeOut").offRouteMeters, 0.5)
        assertEquals(seg1 / 2.0, byId.getValue("mid1").alongRouteMeters, 1.0)
        assertEquals(200.0, byId.getValue("mid1").offRouteMeters, 0.5)
        assertEquals(seg1 + seg2 / 2.0, byId.getValue("mid2").alongRouteMeters, 1.0)
        assertEquals(73.0, byId.getValue("mid2").offRouteMeters, 0.5)
        // Beyond the destination: clamps to the end vertex.
        assertEquals(total, byId.getValue("beyond").alongRouteMeters, 1e-6)
        assertEquals(1112.0, byId.getValue("beyond").offRouteMeters, 0.5)

        // Corridor edge: 299 m is in, 301 m is out for a 300 m corridor; mid2 (73 m off) stays.
        val tight = FuelPrices.alongRoute(stations, route, 300.0)
        assertEquals(listOf("edgeIn", "mid1", "mid2"), tight.map { it.station.id })

        assertTrue(FuelPrices.alongRoute(stations, emptyList(), 1500.0).isEmpty())
        assertTrue(FuelPrices.alongRoute(stations, listOf(route[0]), 1500.0).isEmpty())
        assertTrue(FuelPrices.alongRoute(emptyList(), route, 1500.0).isEmpty())
    }

    @Test
    fun cheapestAt_picks_the_cheapest_enabled_fuel() {
        val s = station(
            "s",
            address = "10 Rue X",
            city = "Paris",
            prices = mapOf(FuelType.GAZOLE to 1.95, FuelType.E10 to 1.80, FuelType.E85 to 1.20)
        )
        val all = FuelPrices.cheapestAt(s, FuelType.enabled(FuelType.DEFAULT_ENABLED))
        assertNotNull(all)
        assertEquals(FuelType.E85, all!!.fuel)
        assertEquals(1.20, all.priceEur, 1e-9)
        assertEquals(s, all.station)
        assertEquals(0.0, all.distanceMeters, 0.0)
        assertEquals(0.0, all.alongRouteMeters, 0.0)
        assertEquals(0.0, all.offRouteMeters, 0.0)

        assertEquals(FuelType.E10, FuelPrices.cheapestAt(s, listOf(FuelType.GAZOLE, FuelType.E10))!!.fuel)
        assertEquals(FuelType.GAZOLE, FuelPrices.cheapestAt(s, listOf(FuelType.GAZOLE))!!.fuel)
        assertNull(FuelPrices.cheapestAt(s, listOf(FuelType.SP98, FuelType.GPLC)))
        assertNull(FuelPrices.cheapestAt(s, emptyList()))

        // Equal prices keep the caller's fuel order.
        val tie = station("tie", prices = mapOf(FuelType.GAZOLE to 1.80, FuelType.E10 to 1.80))
        assertEquals(FuelType.GAZOLE, FuelPrices.cheapestAt(tie, listOf(FuelType.GAZOLE, FuelType.E10))!!.fuel)
        assertEquals(FuelType.E10, FuelPrices.cheapestAt(tie, listOf(FuelType.E10, FuelType.GAZOLE))!!.fuel)
    }

    @Test
    fun nearestStation_respects_maxmeters() {
        val point = LatLon(48.85, 2.35)
        val at100 = Geo.destination(point, 90.0, 100.0)
        val at500 = Geo.destination(point, 90.0, 500.0)
        val at3000 = Geo.destination(point, 90.0, 3000.0)
        val stations = listOf(
            station("far", at3000.lat, at3000.lon),
            station("mid", at500.lat, at500.lon),
            station("close", at100.lat, at100.lon)
        )
        assertEquals("close", FuelPrices.nearestStation(stations, point, 1000.0)?.id)
        assertEquals("close", FuelPrices.nearestStation(stations, point, 120.0)?.id)
        assertNull(FuelPrices.nearestStation(stations, point, 50.0))
        assertNull(FuelPrices.nearestStation(emptyList(), point, 1000.0))

        // The limit is inclusive.
        val exact = Geo.distanceMeters(point, stations[2].latLon)
        assertEquals("close", FuelPrices.nearestStation(stations, point, exact)?.id)
        assertNull(FuelPrices.nearestStation(stations, point, exact - 0.5))

        // A station without prices still counts as a station.
        val priceLess = listOf(station("empty", at100.lat, at100.lon))
        assertEquals("empty", FuelPrices.nearestStation(priceLess, point, 1000.0)?.id)
    }

    @Test
    fun mapLabel_uses_the_cheapest_enabled_fuel() {
        val s = station("s", prices = mapOf(FuelType.GAZOLE to 1.879, FuelType.E10 to 1.799))
        assertEquals("E10 1.799", FuelPrices.mapLabel(s, listOf(FuelType.GAZOLE, FuelType.E10)))
        assertEquals("Gazole 1.879", FuelPrices.mapLabel(s, listOf(FuelType.GAZOLE)))
        assertEquals("E10 1.799", FuelPrices.mapLabel(s, listOf(FuelType.E85, FuelType.E10)))
        assertNull(FuelPrices.mapLabel(s, listOf(FuelType.SP98, FuelType.GPLC)))
        assertNull(FuelPrices.mapLabel(s, emptyList()))
        assertNull(FuelPrices.mapLabel(station("none"), listOf(FuelType.GAZOLE)))
    }

    @Test
    fun stationPlaceText_falls_back_from_address_to_coordinates() {
        val full = station("a", address = " 12 Rue de la Paix ", city = "Paris", postalCode = "75002")
        assertEquals("12 Rue de la Paix, Paris", FuelPrices.stationPlaceText(full))

        val addressOnly = station("b", address = "12 Rue de la Paix", city = "   ", postalCode = "75002")
        assertEquals("12 Rue de la Paix", FuelPrices.stationPlaceText(addressOnly))

        val cityOnly = station("c", city = "Lyon", postalCode = "69001")
        assertEquals("Lyon", FuelPrices.stationPlaceText(cityOnly))

        val postalOnly = station("d", postalCode = " 75001 ")
        assertEquals("75001", FuelPrices.stationPlaceText(postalOnly))

        val coordsOnly = station("e", 48.8566, 2.3522)
        assertEquals("48.8566, 2.3522", FuelPrices.stationPlaceText(coordsOnly))

        val southern = station("f", -33.8688, 151.2093)
        assertEquals("-33.8688, 151.2093", FuelPrices.stationPlaceText(southern))
    }

    private companion object {
        /** Metres per degree of latitude in the spherical model of [Geo.distanceMeters]. */
        val M_PER_DEG_LAT: Double = 6_371_008.8 * Math.PI / 180.0

        /** Metres per degree of longitude at [latDeg]. */
        fun metersPerDegLon(latDeg: Double): Double = M_PER_DEG_LAT * cos(Math.toRadians(latDeg))
    }
}
