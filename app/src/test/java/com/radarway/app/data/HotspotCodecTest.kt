package com.radarway.app.data

import com.radarway.app.core.HotspotEvent
import com.radarway.app.core.HotspotKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JSON round-trip of the local control-hotspot log (DataStore string). */
class HotspotCodecTest {

    @Test
    fun roundTrip_keepsEveryValidEvent() {
        val events = listOf(
            HotspotEvent("s\u00001", 48.85, 2.35, 1_700_000_000_000L, HotspotKind.POLICE, "D 606"),
            HotspotEvent("s\u00002", 48.86, 2.36, 1_700_000_060_000L, HotspotKind.CAMERA, null)
        )
        val back = HotspotCodec.fromJson(HotspotCodec.toJson(events))
        assertEquals(events, back)
    }

    @Test
    fun fromJson_isForgiving() {
        assertTrue(HotspotCodec.fromJson(null).isEmpty())
        assertTrue(HotspotCodec.fromJson("").isEmpty())
        assertTrue(HotspotCodec.fromJson("garbage").isEmpty())
        assertTrue(HotspotCodec.fromJson("{}").isEmpty())
        assertTrue(HotspotCodec.fromJson("""{"events":[]}""").isEmpty())
    }

    @Test
    fun fromJson_skipsInvalidEntriesAndDuplicateIds() {
        val json = """{"events":[
            {"id":"a","lat":48.85,"lon":2.35,"ts":1700000000000,"k":"police","r":"D 606"},
            {"id":"a","lat":48.86,"lon":2.36,"ts":1700000001000,"k":"police"},
            {"id":"","lat":48.85,"lon":2.35,"ts":1700000000000,"k":"camera"},
            {"id":"b","lat":200.0,"lon":2.35,"ts":1700000000000,"k":"camera"},
            {"id":"c","lat":48.85,"lon":2.35,"ts":1700000000000,"k":"unknown-kind"},
            {"id":"d","lat":48.85,"lon":2.35,"ts":1700000000000,"k":"camera","r":"  "}
        ]}"""
        val events = HotspotCodec.fromJson(json)
        assertEquals(2, events.size)
        assertEquals("a", events[0].id)
        assertEquals("D 606", events[0].road)
        assertEquals("d", events[1].id)
        assertEquals(HotspotKind.CAMERA, events[1].kind)
        assertNull(events[1].road)
    }
}
