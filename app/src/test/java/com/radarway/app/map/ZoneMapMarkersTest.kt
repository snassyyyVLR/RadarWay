package com.radarway.app.map

import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.dedupeKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GeoJSON checks for the legal edition's "Zone de contrôle" areas and their alert-pin exclusion. */
class ZoneMapMarkersTest {

    private val paris = LatLon(48.85, 2.35)

    private fun alert(
        id: String,
        type: AlertType,
        lat: Double = paris.lat,
        lon: Double = paris.lon,
        zoneRadiusMeters: Double = 0.0
    ): SabreAlert = SabreAlert(
        source = "sabre",
        id = id,
        type = type,
        rawType = type.code,
        lat = lat,
        lon = lon,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null,
        zoneRadiusMeters = zoneRadiusMeters
    )

    @Test
    fun alertFeatureCollection_skipsZoneControlButKeepsNormalAlerts() {
        val settings = AppSettings()
        val police = alert("police-1", AlertType.POLICE_VISIBLE)
        val zone = alert("zone-1", AlertType.ZONE_CONTROL, zoneRadiusMeters = 400.0)
        val driver = LatLon(48.851, 2.351)

        val mixed = JSONObject(
            buildAlertFeatureCollection(listOf(police, zone), driver, settings)
        ).getJSONArray("features")
        assertEquals(1, mixed.length())
        val props = mixed.getJSONObject(0).getJSONObject("properties")
        assertEquals("alert", props.getString("kind"))
        assertEquals(police.dedupeKey(), props.getString("id"))
        assertEquals(AlertType.POLICE_VISIBLE.code, props.getString("type"))

        // The collection is byte-identical to the one built from the normal alert alone.
        assertEquals(
            buildAlertFeatureCollection(listOf(police), driver, settings),
            buildAlertFeatureCollection(listOf(police, zone), driver, settings)
        )
    }

    @Test
    fun alertFeatureCollection_ignoresAZoneEvenWithoutRadius() {
        val settings = AppSettings()
        val zone = alert("zone-1", AlertType.ZONE_CONTROL)
        val root = JSONObject(buildAlertFeatureCollection(listOf(zone), null, settings))
        assertEquals(0, root.getJSONArray("features").length())
    }

    @Test
    fun zoneCollection_singleZone_isClosedCircleOfRadius() {
        val points = 48
        val zone = alert("zone-1", AlertType.ZONE_CONTROL, zoneRadiusMeters = 400.0)
        val json = buildZoneFeatureCollection(listOf(zone))
        val root = JSONObject(json)
        assertEquals("FeatureCollection", root.getString("type"))
        val features = root.getJSONArray("features")
        assertEquals(1, features.length())

        val feature = features.getJSONObject(0)
        assertEquals("Feature", feature.getString("type"))
        val geometry = feature.getJSONObject("geometry")
        assertEquals("Polygon", geometry.getString("type"))
        val rings = geometry.getJSONArray("coordinates")
        assertEquals(1, rings.length())
        val ring = rings.getJSONArray(0)
        assertEquals(points + 1, ring.length())

        val first = ring.getJSONArray(0)
        val last = ring.getJSONArray(ring.length() - 1)
        assertEquals(first.getDouble(0), last.getDouble(0), 1e-12)
        assertEquals(first.getDouble(1), last.getDouble(1), 1e-12)

        for (i in 0 until ring.length()) {
            val vertex = ring.getJSONArray(i)
            val distance = Geo.distanceMeters(paris, LatLon(vertex.getDouble(1), vertex.getDouble(0)))
            assertEquals("vertex $i distance", 400.0, distance, 2.0)
        }

        val props = feature.getJSONObject("properties")
        assertEquals("zone", props.getString("kind"))
        assertEquals(zone.dedupeKey(), props.getString("id"))
        assertEquals("Zone de contrôle", props.getString("label"))
        assertEquals(400.0, props.getDouble("radius"), 1e-9)
        assertEquals(AlertType.ZONE_CONTROL.label, props.getString("label"))
    }

    @Test
    fun zoneCollection_customAndMinimumPointCount() {
        val zone = alert("zone-1", AlertType.ZONE_CONTROL, zoneRadiusMeters = 250.0)
        val ten = JSONObject(buildZoneFeatureCollection(listOf(zone), points = 10))
            .getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(11, ten.length())

        val tiny = JSONObject(buildZoneFeatureCollection(listOf(zone), points = 2))
            .getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates").getJSONArray(0)
        assertEquals(4, tiny.length())
    }

    @Test
    fun zoneCollection_ignoresZeroRadiusAndNonZoneTypes() {
        val alerts = listOf(
            alert("zone-zero", AlertType.ZONE_CONTROL, zoneRadiusMeters = 0.0),
            alert("zone-neg", AlertType.ZONE_CONTROL, zoneRadiusMeters = -50.0),
            alert("police", AlertType.POLICE_VISIBLE, zoneRadiusMeters = 400.0),
            alert("fixed", AlertType.FIXED_CAMERA)
        )
        val root = JSONObject(buildZoneFeatureCollection(alerts))
        assertEquals(0, root.getJSONArray("features").length())
    }

    @Test
    fun zoneCollection_ignoresNonFiniteCentreOrRadius() {
        val alerts = listOf(
            alert("nan-lat", AlertType.ZONE_CONTROL, lat = Double.NaN, zoneRadiusMeters = 400.0),
            alert("inf-lon", AlertType.ZONE_CONTROL, lon = Double.POSITIVE_INFINITY, zoneRadiusMeters = 400.0),
            alert("nan-radius", AlertType.ZONE_CONTROL, zoneRadiusMeters = Double.NaN)
        )
        val root = JSONObject(buildZoneFeatureCollection(alerts))
        assertEquals(0, root.getJSONArray("features").length())
    }

    @Test
    fun zoneCollection_twoZones_twoFeatures() {
        val alerts = listOf(
            alert("zone-a", AlertType.ZONE_CONTROL, lat = 48.85, lon = 2.35, zoneRadiusMeters = 400.0),
            alert("zone-b", AlertType.ZONE_CONTROL, lat = 48.86, lon = 2.36, zoneRadiusMeters = 800.0),
            alert("police", AlertType.POLICE_VISIBLE)
        )
        val features = JSONObject(buildZoneFeatureCollection(alerts)).getJSONArray("features")
        assertEquals(2, features.length())
        assertEquals("zone-a", features.getJSONObject(0).getJSONObject("properties").getString("id").split("\u0000").last())
        assertEquals(400.0, features.getJSONObject(0).getJSONObject("properties").getDouble("radius"), 1e-9)
        assertEquals("zone-b", features.getJSONObject(1).getJSONObject("properties").getString("id").split("\u0000").last())
        assertEquals(800.0, features.getJSONObject(1).getJSONObject("properties").getDouble("radius"), 1e-9)
    }

    @Test
    fun zoneCollection_emptyList_isEmptyValidJson() {
        val root = JSONObject(buildZoneFeatureCollection(emptyList()))
        assertEquals("FeatureCollection", root.getString("type"))
        assertEquals(0, root.getJSONArray("features").length())
        assertTrue(root.getJSONArray("features").length() == 0)
    }
}
