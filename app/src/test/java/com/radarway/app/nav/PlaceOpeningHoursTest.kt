package com.radarway.app.nav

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
}
