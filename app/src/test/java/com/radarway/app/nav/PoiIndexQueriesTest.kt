package com.radarway.app.nav

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure JVM tests for [PoiIndexQueries], [PoiIndexStatus] and [NoPoiIndex]. */
class PoiIndexQueriesTest {

    private val sens = LatLon(48.26, 3.28)

    private fun place(name: String, lat: Double, lon: Double): Place =
        Place(name, name, lat, lon, PlaceKind.POI, 0.0)

    private fun placeholders(sql: String): Int = sql.count { it == '?' }

    // --- bboxAround ------------------------------------------------------------------------------

    @Test
    fun bboxAround_radius15kmAtLat48_tolerances() {
        val box = PoiIndexQueries.bboxAround(sens, 15_000.0)
        val dLat = 15_000.0 / 111_320.0 // 0.1347
        val dLon = 15_000.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(48.26))) // 0.2024
        assertEquals(dLat, 0.135, 0.002)
        assertEquals(dLon, 0.203, 0.003)
        assertEquals(sens.lat - dLat, box.minLat, 1e-9)
        assertEquals(sens.lat + dLat, box.maxLat, 1e-9)
        assertEquals(sens.lon - dLon, box.minLon, 1e-9)
        assertEquals(sens.lon + dLon, box.maxLon, 1e-9)
        assertTrue(box.minLat < sens.lat && sens.lat < box.maxLat)
        assertTrue(box.minLon < sens.lon && sens.lon < box.maxLon)
    }

    @Test
    fun bboxAround_highLatitudeGuard_usesWholeLongitudeRange() {
        val polar = PoiIndexQueries.bboxAround(LatLon(89.5, 10.0), 15_000.0)
        assertEquals(-180.0, polar.minLon, 0.0)
        assertEquals(180.0, polar.maxLon, 0.0)
        assertEquals(89.5 + 15_000.0 / 111_320.0, polar.maxLat, 1e-9)
        assertEquals(89.5 - 15_000.0 / 111_320.0, polar.minLat, 1e-9)

        // cos(87°) = 0.0523 > 0.05: still a bounded longitude span, not the whole world.
        val beforeGuard = PoiIndexQueries.bboxAround(LatLon(87.0, 10.0), 15_000.0)
        assertTrue(beforeGuard.maxLon - beforeGuard.minLon < 10.0)
        assertTrue(beforeGuard.minLon > -180.0 && beforeGuard.maxLon < 180.0)

        // cos(87.2°) ≈ 0.0488 < 0.05: guard kicks in.
        val afterGuard = PoiIndexQueries.bboxAround(LatLon(87.2, 10.0), 15_000.0)
        assertEquals(-180.0, afterGuard.minLon, 0.0)
        assertEquals(180.0, afterGuard.maxLon, 0.0)
    }

    @Test
    fun bboxAround_clampsLatAndLon() {
        val north = PoiIndexQueries.bboxAround(LatLon(89.95, 0.0), 15_000.0)
        assertEquals(90.0, north.maxLat, 0.0)

        val south = PoiIndexQueries.bboxAround(LatLon(-89.95, 0.0), 15_000.0)
        assertEquals(-90.0, south.minLat, 0.0)
        assertTrue(south.maxLat < -89.8)

        val east = PoiIndexQueries.bboxAround(LatLon(48.0, 179.9), 15_000.0)
        assertEquals(180.0, east.maxLon, 0.0)
        assertTrue(east.minLon in 179.5..179.9)
    }

    @Test
    fun bboxAround_zeroOrInvalidRadius_isDegenerate() {
        val zero = PoiIndexQueries.bboxAround(sens, 0.0)
        assertEquals(BBox(sens.lat, sens.lat, sens.lon, sens.lon), zero)
        assertEquals(zero, PoiIndexQueries.bboxAround(sens, -500.0))
        assertEquals(zero, PoiIndexQueries.bboxAround(sens, Double.NaN))
        assertEquals(zero, PoiIndexQueries.bboxAround(sens, Double.POSITIVE_INFINITY))
    }

    @Test
    fun bbox_intersectsAndUnion() {
        val a = BBox(48.0, 48.2, 3.0, 3.2)
        val overlapping = BBox(48.1, 48.3, 3.1, 3.3)
        val touching = BBox(48.2, 48.4, 3.2, 3.4)
        val apart = BBox(49.0, 49.2, 4.0, 4.2)
        assertTrue(a.intersects(overlapping))
        assertTrue(a.intersects(touching))
        assertFalse(a.intersects(apart))
        assertEquals(BBox(48.0, 48.3, 3.0, 3.3), a.union(overlapping))
        assertEquals(BBox(48.0, 48.4, 3.0, 3.4), a.union(touching))
    }

    // --- corridor sampling ------------------------------------------------------------------------

    @Test
    fun corridorSamples_keepsFirstEveryStepAndLast() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.1)) // ~7.4 km east
        val samples = PoiIndexQueries.corridorSamples(corridor, 2_500.0)
        // 0 m, 2.5 km, 5.0 km, then the final point (~7.4 km).
        assertEquals(4, samples.size)
        assertEquals(corridor.first(), samples.first())
        assertEquals(corridor.last(), samples.last())
        for (i in 1 until samples.size) {
            val step = Geo.distanceMeters(samples[i - 1], samples[i])
            assertTrue("step $i was $step", step > 0.0 && step <= 2_500.0 + 1.0)
        }
        // Monotonic eastward order.
        for (i in 1 until samples.size) assertTrue(samples[i].lon > samples[i - 1].lon)
        assertEquals(2_500.0, Geo.distanceMeters(samples[0], samples[1]), 2.0)
        assertEquals(2_500.0, Geo.distanceMeters(samples[1], samples[2]), 2.0)
    }

    @Test
    fun corridorSamples_followPolylineAcrossCorners() {
        // East ~4.5 km, then north ~6.7 km.
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.06), LatLon(48.06, 3.06))
        val samples = PoiIndexQueries.corridorSamples(corridor, 2_500.0)
        assertEquals(corridor.first(), samples.first())
        assertEquals(corridor.last(), samples.last())
        // 0, 2.5, 5 (on the northward leg), 7.5, 10, + final at ~11.1 km.
        assertEquals(6, samples.size)
        // Sample at 5 km has rounded the corner: longitude already at the corner, latitude north of it.
        assertEquals(3.06, samples[2].lon, 1e-6)
        assertTrue(samples[2].lat > 48.0)
        for (i in 1 until samples.size) {
            val step = Geo.distanceMeters(samples[i - 1], samples[i])
            assertTrue(step <= 2_500.0 + 1.0)
        }
    }

    @Test
    fun corridorSamples_edgeCases() {
        assertTrue(PoiIndexQueries.corridorSamples(emptyList()).isEmpty())
        val single = listOf(LatLon(48.0, 3.0))
        assertEquals(single, PoiIndexQueries.corridorSamples(single))
        // Invalid coordinates are ignored.
        val withInvalid = listOf(LatLon(48.0, 3.0), LatLon(Double.NaN, 3.0), LatLon(95.0, 3.0), LatLon(48.0, 3.1))
        val samples = PoiIndexQueries.corridorSamples(withInvalid)
        assertEquals(LatLon(48.0, 3.0), samples.first())
        assertEquals(LatLon(48.0, 3.1), samples.last())
        // Non-positive step keeps just the distinct vertices.
        assertEquals(withInvalid.filter { it.lat in -90.0..90.0 && it.lon in -180.0..180.0 }.let {
            listOf(it.first(), it.last())
        }, PoiIndexQueries.corridorSamples(withInvalid, 0.0))
        // Duplicate consecutive vertices collapse to the same sampling as a 2-point corridor.
        val dup = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.0), LatLon(48.0, 3.1))
        val dupSamples = PoiIndexQueries.corridorSamples(dup, 2_500.0)
        assertEquals(4, dupSamples.size)
        assertEquals(LatLon(48.0, 3.0), dupSamples.first())
        assertEquals(LatLon(48.0, 3.1), dupSamples.last())
    }

    // --- corridor boxes ---------------------------------------------------------------------------

    @Test
    fun corridorBoxes_mergesOverlappingBoxes() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.1))
        val boxes = PoiIndexQueries.corridorBoxes(corridor, 2_000.0)
        // Four samples ~2.5 km apart with 4 km wide boxes chain-merge into one box.
        assertEquals(1, boxes.size)
        val box = boxes.single()
        assertTrue(box.minLon <= 3.0 && box.maxLon >= 3.1)
        assertTrue(box.minLat < 48.0 && box.maxLat > 48.0)
    }

    @Test
    fun corridorBoxes_smallRadiusKeepsSeparateBoxesInOrder() {
        // 0.27° of latitude ≈ 30.02 km, radius 100 m → 13 boxes ~2.5 km apart, no overlap.
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.27, 3.0))
        val boxes = PoiIndexQueries.corridorBoxes(corridor, 100.0)
        assertEquals(13, boxes.size)
        assertTrue(boxes.first().minLat <= 48.0 && boxes.first().maxLat >= 48.0)
        assertTrue(boxes.last().minLat <= 48.27 && boxes.last().maxLat >= 48.27)
        for (i in 1 until boxes.size) assertTrue(boxes[i].minLat > boxes[i - 1].minLat)
        for (box in boxes) assertTrue(box.minLat <= box.maxLat && box.minLon <= box.maxLon)
    }

    @Test
    fun corridorBoxes_capsBoxCount() {
        // 2° of latitude ≈ 222 km: 90 samples at 2.5 km, boxes of 200 m do not merge.
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(50.0, 3.0))
        val boxes = PoiIndexQueries.corridorBoxes(corridor, 100.0)
        assertTrue("got ${boxes.size}", boxes.isNotEmpty())
        assertTrue("got ${boxes.size}", boxes.size <= PoiIndexQueries.MAX_CORRIDOR_BOXES)
        assertTrue(boxes.first().minLat <= 48.0 && boxes.first().maxLat >= 48.0)
        assertTrue(boxes.last().minLat <= 50.0 && boxes.last().maxLat >= 50.0)

        // Explicit lower cap is honoured.
        val capped = PoiIndexQueries.corridorBoxes(corridor, 100.0, maxBoxes = 3)
        assertTrue(capped.isNotEmpty())
        assertTrue(capped.size <= 3)
    }

    @Test
    fun corridorBoxes_edgeCases() {
        assertTrue(PoiIndexQueries.corridorBoxes(emptyList(), 2_000.0).isEmpty())
        assertTrue(PoiIndexQueries.corridorBoxes(listOf(LatLon(48.0, 3.0)), 2_000.0, maxBoxes = 0).isEmpty())
        val single = PoiIndexQueries.corridorBoxes(listOf(LatLon(48.0, 3.0)), 1_000.0)
        assertEquals(1, single.size)
        assertTrue(single.single().minLat < 48.0 && single.single().maxLat > 48.0)
    }

    // --- LIKE pattern -----------------------------------------------------------------------------

    @Test
    fun likePattern_escapesWildcardsAndBackslashes() {
        assertEquals("%100\\%%", PoiIndexQueries.likePattern("100%"))
        assertEquals("%a\\_b%", PoiIndexQueries.likePattern("a_b"))
        assertEquals("%a\\\\b%", PoiIndexQueries.likePattern("a\\b"))
        assertEquals("%marie%", PoiIndexQueries.likePattern("marie"))
        assertEquals("%boulangerie 100\\%%", PoiIndexQueries.likePattern("boulangerie 100%"))
        // SearchText.normalize turns '%' into a space, so normalized queries never carry wildcards.
        assertEquals("%boulangerie 100%", PoiIndexQueries.likePattern(SearchText.normalize("Boulangerie 100%")))
    }

    // --- SQL builders -----------------------------------------------------------------------------

    @Test
    fun categoryRadiusSql_placeholderCountsAndShape() {
        val plain = PoiIndexQueries.categoryRadiusSql(1, withNameFilter = false)
        assertEquals(1 + 4 + 1, placeholders(plain))
        assertTrue(plain.contains("category_id IN (?)"))
        assertTrue(plain.contains(PoiIndexQueries.SELECT_COLUMNS))
        assertTrue(plain.contains("pois_rtree"))
        assertTrue(plain.endsWith("LIMIT ?"))
        assertFalse(plain.contains("LIKE"))

        val filtered = PoiIndexQueries.categoryRadiusSql(4, withNameFilter = true)
        assertEquals(4 + 4 + 1 + 1, placeholders(filtered))
        assertTrue(filtered.contains("category_id IN (?, ?, ?, ?)"))
        assertTrue(filtered.contains("p.text_norm LIKE ? ESCAPE '\\'"))
        assertTrue(filtered.endsWith("LIMIT ?"))
        assertEquals(placeholders(plain) + (4 - 1) + 1, placeholders(filtered))
        assertFalse(filtered.contains("%"))
    }

    @Test
    fun categoryBboxSql_isFallbackOnPoisTable() {
        val plain = PoiIndexQueries.categoryBboxSql(2, withNameFilter = false)
        assertEquals(2 + 4 + 1, placeholders(plain))
        assertTrue(plain.contains("FROM pois p"))
        assertFalse(plain.contains("pois_rtree"))
        assertTrue(plain.contains("p.lat >= ? AND p.lat <= ? AND p.lon >= ? AND p.lon <= ?"))
        assertFalse(plain.contains("LIKE"))
        assertTrue(plain.endsWith("LIMIT ?"))

        val filtered = PoiIndexQueries.categoryBboxSql(2, withNameFilter = true)
        assertEquals(2 + 4 + 1 + 1, placeholders(filtered))
        assertTrue(filtered.contains("p.text_norm LIKE ? ESCAPE '\\'"))
        assertFalse(filtered.contains("%"))
    }

    @Test
    fun categoryAlongSql_joinsRouteBoxesTable() {
        val plain = PoiIndexQueries.categoryAlongSql(3, withNameFilter = false)
        assertEquals(3 + 1, placeholders(plain))
        assertTrue(plain.contains("route_boxes"))
        assertTrue(plain.contains("category_id IN (?, ?, ?)"))
        assertFalse(plain.contains("LIKE"))
        assertTrue(plain.endsWith("LIMIT ?"))

        val filtered = PoiIndexQueries.categoryAlongSql(3, withNameFilter = true)
        assertEquals(3 + 1 + 1, placeholders(filtered))
        assertTrue(filtered.contains("p.text_norm LIKE ? ESCAPE '\\'"))
        assertFalse(filtered.contains("%"))
        assertTrue(PoiIndexQueries.SQL_INSERT_TEMP_ROUTE_BOX.contains("route_boxes"))
        assertEquals(4, placeholders(PoiIndexQueries.SQL_INSERT_TEMP_ROUTE_BOX))
        assertTrue(PoiIndexQueries.SQL_CREATE_TEMP_ROUTE_BOXES.contains("route_boxes"))
        assertTrue(PoiIndexQueries.SQL_CLEAR_TEMP_ROUTE_BOXES.contains("route_boxes"))
    }

    @Test
    fun categoryAlongBboxSql_isTheRtreeFreeFallbackWithTheSameBindOrder() {
        val plain = PoiIndexQueries.categoryAlongBboxSql(3, withNameFilter = false)
        assertEquals(3 + 1, placeholders(plain))
        assertTrue(plain.contains("route_boxes"))
        assertFalse(plain.contains("pois_rtree"))
        assertTrue(plain.contains("FROM pois p"))
        assertTrue(plain.contains("JOIN route_boxes b ON p.lat >= b.min_lat"))
        assertTrue(plain.contains("p.lat <= b.max_lat"))
        assertTrue(plain.contains("p.lon >= b.min_lon"))
        assertTrue(plain.contains("p.lon <= b.max_lon"))
        assertTrue(plain.contains("category_id IN (?, ?, ?)"))
        assertFalse(plain.contains("LIKE"))
        assertTrue(plain.endsWith("LIMIT ?"))
        // Same bind order as the rtree variant: no placeholder before the IN list, so the
        // category ids are always bound first (coords are compared against route_boxes columns).
        assertEquals(0, placeholders(plain.substringBefore("category_id IN")))
        assertEquals(0, placeholders(PoiIndexQueries.categoryAlongSql(3, false).substringBefore("category_id IN")))

        val filtered = PoiIndexQueries.categoryAlongBboxSql(3, withNameFilter = true)
        assertEquals(3 + 1 + 1, placeholders(filtered))
        assertTrue(filtered.contains("p.text_norm LIKE ? ESCAPE '\\'"))
        assertFalse(filtered.contains("%"))
    }

    @Test
    fun searchByNameBboxSql_isTheRtreeFreeFallback() {
        val sql = PoiIndexQueries.SQL_SEARCH_BY_NAME_BBOX
        assertEquals(4 + 1 + 1, placeholders(sql))
        assertTrue(sql.contains("FROM pois p"))
        assertFalse(sql.contains("pois_rtree"))
        assertTrue(sql.contains("p.lat >= ? AND p.lat <= ? AND p.lon >= ? AND p.lon <= ?"))
        assertTrue(sql.contains("p.text_norm LIKE ? ESCAPE '\\'"))
        assertFalse(sql.contains("poi_categories"))
        assertFalse(sql.contains("%"))
        assertTrue(sql.endsWith("LIMIT ?"))
    }

    @Test
    fun searchByNameSql_shape() {
        val sql = PoiIndexQueries.searchByNameSql()
        assertEquals(PoiIndexQueries.SQL_SEARCH_BY_NAME, sql)
        assertEquals(4 + 1 + 1, placeholders(sql))
        assertTrue(sql.contains("pois_rtree"))
        assertTrue(sql.contains("p.text_norm LIKE ? ESCAPE '\\'"))
        assertFalse(sql.contains("poi_categories"))
        assertFalse(sql.contains("%"))
        assertTrue(sql.endsWith("LIMIT ?"))
    }

    @Test
    fun sqlBuilders_neverInterpolateValues() {
        // The only thing that varies is the number of `?` in the IN list; no literal values.
        val sqls = listOf(
            PoiIndexQueries.categoryRadiusSql(1, false),
            PoiIndexQueries.categoryRadiusSql(7, true),
            PoiIndexQueries.categoryBboxSql(2, false),
            PoiIndexQueries.categoryBboxSql(5, true),
            PoiIndexQueries.categoryAlongSql(2, false),
            PoiIndexQueries.categoryAlongSql(5, true),
            PoiIndexQueries.categoryAlongBboxSql(2, false),
            PoiIndexQueries.categoryAlongBboxSql(5, true),
            PoiIndexQueries.searchByNameSql(),
            PoiIndexQueries.SQL_SEARCH_BY_NAME_BBOX
        )
        val inList = Regex("IN \\(\\?(, \\?)*\\)")
        for (sql in sqls) {
            assertTrue(sql.contains("IN (") == inList.containsMatchIn(sql))
            assertFalse(sql.contains("boulangerie"))
            assertFalse(sql.contains("marie"))
            assertFalse(sql.contains("'%"))
            assertTrue(sql.contains("LIMIT ?"))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun categorySql_zeroCategoriesRejected() {
        PoiIndexQueries.categoryRadiusSql(0, withNameFilter = false)
    }

    // --- exact distance filters -------------------------------------------------------------------

    @Test
    fun withinRadius_filtersByHaversineAndPreservesOrder() {
        val inside = place("Proche", 48.27, 3.28) // ~1.1 km
        val edge = place("Loin mais dans", 48.35, 3.28) // ~10.0 km
        val outside = place("Dehors", 48.76, 3.28) // ~55.6 km
        val invalid = place("Invalide", Double.NaN, 3.28)
        val kept = PoiIndexQueries.withinRadius(listOf(outside, inside, invalid, edge), sens, 15_000.0)
        assertEquals(listOf(inside, edge), kept)

        val tiny = PoiIndexQueries.withinRadius(listOf(inside), sens, 100.0)
        assertTrue(tiny.isEmpty())
        assertTrue(PoiIndexQueries.withinRadius(listOf(inside), sens, -1.0).isEmpty())
        assertTrue(PoiIndexQueries.withinRadius(listOf(inside), sens, Double.NaN).isEmpty())
        assertTrue(PoiIndexQueries.withinRadius(emptyList(), sens, 15_000.0).isEmpty())
        // Exact centre is kept even with radius 0.
        val atCentre = place("Ici", sens.lat, sens.lon)
        assertEquals(listOf(atCentre), PoiIndexQueries.withinRadius(listOf(atCentre), sens, 0.0))
    }

    @Test
    fun withinCorridor_filtersByDistanceToPolyline() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.2))
        val onLine = place("Sur la route", 48.0, 3.1)
        val nearLine = place("Pres", 48.009, 3.1) // ~1.0 km north of the middle
        val beyondStart = place("Avant", 48.0, 2.9) // ~7.45 km west of the first point
        val farAway = place("Loin", 48.2, 3.1) // ~22 km north

        val kept = PoiIndexQueries.withinCorridor(
            listOf(farAway, onLine, nearLine, beyondStart), corridor, 1_500.0
        )
        assertEquals(listOf(onLine, nearLine), kept)
        assertTrue(PoiIndexQueries.withinCorridor(listOf(nearLine), corridor, 900.0).isEmpty())
        assertTrue(PoiIndexQueries.withinCorridor(listOf(onLine), corridor, 1.0).isNotEmpty())
        // Projection clamps to the first point for a place beyond the start of the polyline.
        assertTrue(PoiIndexQueries.withinCorridor(listOf(beyondStart), corridor, 8_000.0).isNotEmpty())
        assertTrue(PoiIndexQueries.withinCorridor(listOf(beyondStart), corridor, 7_000.0).isEmpty())
        // Invalid corridor points are ignored.
        val withInvalid = listOf(LatLon(Double.NaN, 0.0), LatLon(48.0, 3.0), LatLon(48.0, 3.2))
        assertTrue(PoiIndexQueries.withinCorridor(listOf(nearLine), withInvalid, 1_500.0).isNotEmpty())
        // Single-point corridor falls back to haversine from that point.
        val single = listOf(LatLon(48.0, 3.0))
        assertTrue(PoiIndexQueries.withinCorridor(listOf(place("P", 48.005, 3.0)), single, 600.0).isNotEmpty())
        assertTrue(PoiIndexQueries.withinCorridor(listOf(place("P", 48.005, 3.0)), single, 400.0).isEmpty())
        // Empty corridor / bad radius → nothing passes.
        assertTrue(PoiIndexQueries.withinCorridor(listOf(onLine), emptyList(), 10_000.0).isEmpty())
        assertTrue(PoiIndexQueries.withinCorridor(listOf(onLine), corridor, -5.0).isEmpty())
    }

    @Test
    fun corridorDistanceMeters_sanity() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.2))
        assertEquals(0.0, PoiIndexQueries.corridorDistanceMeters(LatLon(48.0, 3.1), corridor), 1.0)
        val north = PoiIndexQueries.corridorDistanceMeters(LatLon(48.01, 3.1), corridor)
        assertEquals(0.01 * 111_194.9, north, 25.0)
        assertEquals(Double.MAX_VALUE, PoiIndexQueries.corridorDistanceMeters(LatLon(48.0, 3.0), emptyList()), 0.0)
    }

    // --- dedupe + sort ----------------------------------------------------------------------------

    @Test
    fun dedupeAndSort_sortsByDistanceWhenNearGiven() {
        val far = place("B", 48.36, 3.28)
        val near = place("A", 48.27, 3.28)
        val sorted = PoiIndexQueries.dedupeAndSort(listOf(far, near), 10, sens)
        assertEquals(listOf(near, far), sorted)
        assertEquals(listOf(near), PoiIndexQueries.dedupeAndSort(listOf(far, near), 1, sens))
        assertTrue(PoiIndexQueries.dedupeAndSort(listOf(far, near), 0, sens).isEmpty())
        assertTrue(PoiIndexQueries.dedupeAndSort(emptyList(), 10, sens).isEmpty())
        // No centre: input order is kept.
        assertEquals(listOf(far, near), PoiIndexQueries.dedupeAndSort(listOf(far, near), 10))
    }

    @Test
    fun dedupeAndSort_collapsesSameRowAndNearDuplicates() {
        // Exact same row twice (overlapping corridor boxes).
        val row = place("Station service", 48.26, 3.28)
        assertEquals(1, PoiIndexQueries.dedupeAndSort(listOf(row, row.copy()), 10, sens).size)

        // Coordinates that round to the same 1e-5° cell.
        val roundedA = place("Station service", 48.260000, 3.28)
        val roundedB = place("Station service", 48.260001, 3.28)
        assertEquals(1, PoiIndexQueries.dedupeAndSort(listOf(roundedA, roundedB), 10, sens).size)

        // Same normalized name within dedupe radius (accents/case folded).
        val cafe = place("Café", 48.26, 3.28)
        val cafeDup = place("cafe", 48.2603, 3.28) // ~33 m
        val keptCafe = PoiIndexQueries.dedupeAndSort(listOf(cafeDup, cafe), 10, sens)
        assertEquals(1, keptCafe.size)
        assertEquals(48.26, keptCafe.single().lat, 0.0) // nearest one wins

        // Different names at the same spot are both kept.
        val a = place("Boulangerie A", 48.26, 3.28)
        val b = place("Boulangerie B", 48.2603, 3.28)
        assertEquals(2, PoiIndexQueries.dedupeAndSort(listOf(a, b), 10, sens).size)

        // Same name, too far apart to be the same POI: both kept.
        val farCopy = place("Station service", 48.2645, 3.28) // ~500 m
        assertEquals(2, PoiIndexQueries.dedupeAndSort(listOf(row, farCopy), 10, sens).size)
    }

    @Test
    fun dedupeAndSortAlong_sortsByNearestPointOnCorridor() {
        val corridor = listOf(LatLon(48.0, 3.0), LatLon(48.0, 3.2))
        val farFromRoute = place("Loin", 48.03, 3.1) // ~3.3 km
        val closeToRoute = place("Proche", 48.002, 3.1) // ~222 m
        val sorted = PoiIndexQueries.dedupeAndSortAlong(listOf(farFromRoute, closeToRoute), corridor, 10)
        assertEquals(listOf(closeToRoute, farFromRoute), sorted)
        assertEquals(listOf(closeToRoute), PoiIndexQueries.dedupeAndSortAlong(listOf(farFromRoute, closeToRoute), corridor, 1))
        assertTrue(PoiIndexQueries.dedupeAndSortAlong(listOf(closeToRoute), emptyList(), 10).isEmpty())
        assertTrue(PoiIndexQueries.dedupeAndSortAlong(listOf(closeToRoute), corridor, 0).isEmpty())

        // Duplicate from two overlapping corridor boxes collapses, nearest kept first.
        val dup1 = place("Station service", 48.0, 3.1)
        val dup2 = place("Station service", 48.0002, 3.1) // ~22 m
        val kept = PoiIndexQueries.dedupeAndSortAlong(listOf(dup2, dup1), corridor, 10)
        assertEquals(1, kept.size)
        assertEquals(48.0, kept.single().lat, 0.0)
    }

    // --- row mapping ------------------------------------------------------------------------------

    @Test
    fun placeFromRow_mapsFieldsAndFallbacks() {
        val full = PoiIndexQueries.placeFromRow(
            name = "TotalEnergies",
            brand = "TotalEnergies",
            operator = "Total",
            address = "12 rue X, 89100 Sens",
            lat = 48.1972,
            lon = 3.2833,
            categoryLabel = "Station service"
        )
        assertEquals("TotalEnergies", full.name)
        assertEquals("12 rue X, 89100 Sens, Station service", full.displayName)
        assertEquals(PlaceKind.POI, full.kind)
        assertEquals(0.0, full.importance, 0.0)
        assertEquals(48.1972, full.lat, 0.0)
        assertEquals(3.2833, full.lon, 0.0)

        val brandOnly = PoiIndexQueries.placeFromRow(
            name = " ", brand = "Leclerc", operator = "", address = "", lat = 48.0, lon = 3.0,
            categoryLabel = "Station service"
        )
        assertEquals("Leclerc", brandOnly.name)
        assertEquals("Station service", brandOnly.displayName)

        val operatorOnly = PoiIndexQueries.placeFromRow(
            name = "", brand = "", operator = "Carrefour", address = "", lat = 48.0, lon = 3.0
        )
        assertEquals("Carrefour", operatorOnly.name)
        assertEquals("Carrefour", operatorOnly.displayName)

        val addressFallback = PoiIndexQueries.placeFromRow(
            name = "", brand = "", operator = "", address = "5 place du Marché", lat = 48.0, lon = 3.0,
            categoryLabel = "Pharmacie"
        )
        assertEquals("5 place du Marché", addressFallback.name)
        assertEquals("Pharmacie", addressFallback.displayName)

        val labelOnly = PoiIndexQueries.placeFromRow(
            name = "", brand = "", operator = "", address = "", lat = 48.0, lon = 3.0,
            categoryLabel = "Parking"
        )
        assertEquals("Parking", labelOnly.name)
        assertEquals("Parking", labelOnly.displayName)

        // A category label identical to the title is not repeated in the subtitle.
        val sameLabel = PoiIndexQueries.placeFromRow(
            name = "Station service", brand = "", operator = "", address = "", lat = 48.0, lon = 3.0,
            categoryLabel = "Station service"
        )
        assertEquals("Station service", sameLabel.name)
        assertEquals("Station service", sameLabel.displayName)
    }

    // --- NoPoiIndex -------------------------------------------------------------------------------

    @Test
    fun noPoiIndex_isUnavailableAndReturnsEmpty() = runBlocking {
        val index: PoiIndex = NoPoiIndex
        val near = LatLon(48.26, 3.28)
        assertTrue(index.queryCategory(listOf("fuel"), near, 15_000.0).isEmpty())
        assertTrue(index.queryCategory(listOf("fuel", "charging"), near, 15_000.0, nameFilter = "total").isEmpty())
        assertTrue(
            index.queryCategoryAlong(listOf("fuel"), listOf(LatLon(48.0, 3.0), LatLon(48.1, 3.1)), 2_000.0).isEmpty()
        )
        assertTrue(index.queryCategoryAlong(listOf("fuel"), listOf(near), 2_000.0, nameFilter = null, limit = 5).isEmpty())
        assertTrue(index.searchByName("marie", near, 15_000.0).isEmpty())
        assertTrue(index.searchByName("marie", near, 15_000.0, limit = 10).isEmpty())

        val status = index.status()
        assertFalse(status.available)
        assertNull(status.dataDate)
        assertEquals(0, status.poiCount)
        assertNull(status.source)
        assertEquals(PoiIndexStatus(), status)
        // Defaults match the documented contract.
        assertFalse(PoiIndexStatus().available)
        assertNull(PoiIndexStatus().dataDate)
        assertNull(PoiIndexStatus().source)
        assertNotNull(PoiIndexStatus(available = true, dataDate = "2026-12-20", poiCount = 3, source = "x").dataDate)
    }
}
