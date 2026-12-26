package com.radarway.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** OSM `opening_hours` read from the POI index tags and rendered for the place card. */
class OpeningHoursTest {

    @Test
    fun fromTags_readsTheTagOrNulls() {
        assertEquals("Mo-Fr 08:00-18:00", OpeningHours.fromTags("""{"opening_hours":"Mo-Fr 08:00-18:00"}"""))
        assertEquals("24/7", OpeningHours.fromTags("""{"name":"Eni","opening_hours":"24/7"}"""))
        assertNull(OpeningHours.fromTags("""{"name":"Eni"}"""))
        assertNull(OpeningHours.fromTags("""{"opening_hours":"   "}"""))
        assertNull(OpeningHours.fromTags(""))
        assertNull(OpeningHours.fromTags(null))
        assertNull(OpeningHours.fromTags("not json"))
    }

    @Test
    fun format_translatesWeekdayCodesAnd247InFrench() {
        assertEquals("Lu-Ve 08:00-18:00", OpeningHours.format("Mo-Fr 08:00-18:00", french = true))
        assertEquals("Lu-Je 11:00-23:00; Ve-Sa 11:00-24:00; Di 11:00-23:00",
            OpeningHours.format("Mo-Th 11:00-23:00; Fr-Sa 11:00-24:00; Su 11:00-23:00", french = true))
        assertEquals("24h/24", OpeningHours.format("24/7", french = true))
        assertEquals("24/7", OpeningHours.format("24/7", french = false))
        // English keeps the OSM codes.
        assertEquals("Mo-Fr 08:00-18:00", OpeningHours.format("Mo-Fr 08:00-18:00", french = false))
        // Day codes are only replaced as whole words (not inside "Mayo" etc.).
        assertEquals("Sa-Ma fermé", OpeningHours.format("  Sa-Ma   off ", french = true))
        assertNull(OpeningHours.format("   ", french = true))
        assertNull(OpeningHours.format(null, french = false))
    }
}
