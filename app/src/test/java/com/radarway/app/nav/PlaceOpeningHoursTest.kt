package com.radarway.app.nav

import com.radarway.app.core.LatLon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** POI index rows carry the whitelisted tags JSON, so a place can show its opening hours. */
class PlaceOpeningHoursTest {

    @Test
    fun placeFromRow_readsOpeningHoursFromTagsJson() {
        val place = PoiIndexQueries.placeFromRow(
            name = "Burger King",
            brand = "",
            operator = "",
            address = "12 rue X",
            lat = 48.85,
            lon = 2.35,
            categoryLabel = "Restaurant",
            tagsJson = """{"opening_hours":"Mo-Th 11:00-23:00; Fr-Sa 11:00-24:00"}"""
        )
        assertEquals("Mo-Th 11:00-23:00; Fr-Sa 11:00-24:00", place.openingHours)
        assertEquals(PlaceKind.POI, place.kind)
    }

    @Test
    fun placeFromRow_withoutTagsHasNoOpeningHours() {
        assertNull(PoiIndexQueries.placeFromRow("Burger King", "", "", "", 48.85, 2.35).openingHours)
        assertNull(
            PoiIndexQueries.placeFromRow("Burger King", "", "", "", 48.85, 2.35, tagsJson = "{}").openingHours
        )
    }

    @Test
    fun selectColumns_includeTheTagsColumn() {
        assertTrue(PoiIndexQueries.SELECT_COLUMNS.contains("p.tags"))
        assertEquals(7, PoiIndexQueries.COL_TAGS)
        assertTrue(PoiIndexQueries.categoryRadiusSql(1, false).contains(PoiIndexQueries.SELECT_COLUMNS))
    }

    @Test
    fun nearestOpeningHours_picksTheClosestCandidateWithinRadius() {
        val near = LatLon(48.85, 2.35)
        val candidates = listOf(
            PoiIndexQueries.OpeningHoursCandidate(48.86, 2.35, """{"opening_hours":"Mo-Fr 09:00-18:00"}"""),
            PoiIndexQueries.OpeningHoursCandidate(48.8502, 2.35, """{"opening_hours":"24/7"}"""),
            PoiIndexQueries.OpeningHoursCandidate(48.85, 2.35, """{"name":"no hours"}""")
        )
        assertEquals("24/7", PoiIndexQueries.nearestOpeningHours(candidates, near, 100.0))
        assertNull(PoiIndexQueries.nearestOpeningHours(candidates, near, 10.0))
        assertNull(PoiIndexQueries.nearestOpeningHours(emptyList(), near, 100.0))
        assertNull(PoiIndexQueries.nearestOpeningHours(candidates, LatLon(Double.NaN, 2.35), 100.0))
        assertTrue(PoiIndexQueries.SQL_OPENING_HOURS_NEAR_RTREE.contains("opening_hours"))
        assertTrue(PoiIndexQueries.SQL_OPENING_HOURS_NEAR.contains("p.tags"))
    }
}
