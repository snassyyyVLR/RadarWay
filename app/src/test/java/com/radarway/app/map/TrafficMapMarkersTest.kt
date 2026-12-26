package com.radarway.app.map

import com.radarway.app.core.LatLon
import com.radarway.app.core.TrafficLevel
import com.radarway.app.core.TrafficSegment
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** GeoJSON checks for the traffic-coloured road layer ([buildTrafficFeatureCollection]). */
class TrafficMapMarkersTest {

    private fun segment(lat: Double, level: TrafficLevel) = TrafficSegment(
        points = listOf(LatLon(lat, 2.35), LatLon(lat + 0.002, 2.355)),
        level = level,
        relative = null
    )

    @Test
    fun featuresCarryLineStringsWithTheLevelCode() {
        val segments = listOf(
            segment(48.85, TrafficLevel.FREE),
            segment(48.86, TrafficLevel.SLOW),
            segment(48.87, TrafficLevel.JAM),
            segment(48.88, TrafficLevel.CLOSED)
        )
        val features = JSONObject(buildTrafficFeatureCollection(segments)).getJSONArray("features")
        assertEquals(4, features.length())
        val expected = listOf("free", "slow", "jam", "closed")
        for (i in 0 until features.length()) {
            val feature = features.getJSONObject(i)
            val geometry = feature.getJSONObject("geometry")
            assertEquals("LineString", geometry.getString("type"))
            val coords = geometry.getJSONArray("coordinates")
            assertEquals(2, coords.length())
            assertEquals(2.35, coords.getJSONArray(0).getDouble(0), 1e-9)
            assertEquals(segments[i].points[0].lat, coords.getJSONArray(0).getDouble(1), 1e-9)
            assertEquals(expected[i], feature.getJSONObject("properties").getString("level"))
            assertEquals("traffic", feature.getJSONObject("properties").getString("kind"))
        }
    }

    @Test
    fun segmentsWithFewerThanTwoValidPointsAreSkipped() {
        val bad = listOf(
            TrafficSegment(listOf(LatLon(48.85, 2.35)), TrafficLevel.FREE, null),
            TrafficSegment(listOf(LatLon(48.85, 2.35), LatLon(Double.NaN, 2.35)), TrafficLevel.SLOW, null)
        )
        val features = JSONObject(buildTrafficFeatureCollection(bad)).getJSONArray("features")
        assertEquals(0, features.length())
        val empty = JSONObject(buildTrafficFeatureCollection(emptyList()))
        assertEquals("FeatureCollection", empty.getString("type"))
        assertEquals(0, empty.getJSONArray("features").length())
    }
}
