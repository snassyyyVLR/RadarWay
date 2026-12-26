package com.radarway.app.map

import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.LatLon
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.dedupeKey
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** GeoJSON checks for the legal edition's "Zone de contrôle" road sections and their alert-pin exclusion. */
class ZoneMapMarkersTest {

    private val paris = LatLon(48.85, 2.35)

    private fun alert(
        id: String,
        type: AlertType,
        lat: Double = paris.lat,
        lon: Double = paris.lon,
        zonePath: List<LatLon> = emptyList()
    ): SabreAlert = SabreAlert(
        source = "zone_control",
        id = id,
        type = type,
        rawType = type.code,
        lat = lat,
        lon = lon,
        headingDeg = null,
        streetName = "",
        reportTs = 0L,
        confirmTs = null,
        zonePath = zonePath
    )

    private val section = listOf(LatLon(48.85, 2.30), LatLon(48.852, 2.35), LatLon(48.854, 2.40))

    @Test
    fun alertFeatureCollection_skipsZoneControlButKeepsNormalAlerts() {
        val settings = AppSettings()
        val police = alert("police-1", AlertType.POLICE_VISIBLE).copy(source = "sabre")
        val zone = alert("zone-1", AlertType.ZONE_CONTROL, zonePath = section)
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
    fun alertFeatureCollection_ignoresAZoneWithoutSection() {
        val settings = AppSettings()
        val zone = alert("zone-1", AlertType.ZONE_CONTROL)
        val root = JSONObject(buildAlertFeatureCollection(listOf(zone), null, settings))
        assertEquals(0, root.getJSONArray("features").length())
    }

    @Test
    fun zoneCollection_singleZone_isALineStringAlongTheSection() {
        val zone = alert("zone-1", AlertType.ZONE_CONTROL, zonePath = section)
        val root = JSONObject(buildZoneFeatureCollection(listOf(zone)))
        assertEquals("FeatureCollection", root.getString("type"))
        val features = root.getJSONArray("features")
        assertEquals(1, features.length())

        val feature = features.getJSONObject(0)
        assertEquals("Feature", feature.getString("type"))
        val geometry = feature.getJSONObject("geometry")
        assertEquals("LineString", geometry.getString("type"))
        val coords = geometry.getJSONArray("coordinates")
        assertEquals(section.size, coords.length())
        for (i in section.indices) {
            val c = coords.getJSONArray(i)
            assertEquals(section[i].lon, c.getDouble(0), 1e-9)
            assertEquals(section[i].lat, c.getDouble(1), 1e-9)
        }

        val props = feature.getJSONObject("properties")
        assertEquals("zone", props.getString("kind"))
        assertEquals(zone.dedupeKey(), props.getString("id"))
        assertEquals("Zone de contrôle", props.getString("label"))
        assertEquals(AlertType.ZONE_CONTROL.label, props.getString("label"))
        // No circle / radius in the displayed section geometry anymore.
        assertTrue(!props.has("radius"))
    }

    @Test
    fun zoneCollection_ignoresZonesWithoutASectionOrNonZoneTypes() {
        val alerts = listOf(
            alert("zone-empty", AlertType.ZONE_CONTROL),
            alert("zone-one-point", AlertType.ZONE_CONTROL, zonePath = listOf(paris)),
            alert("police", AlertType.POLICE_VISIBLE, zonePath = section),
            alert("fixed", AlertType.FIXED_CAMERA, zonePath = section)
        )
        val root = JSONObject(buildZoneFeatureCollection(alerts))
        assertEquals(0, root.getJSONArray("features").length())
    }

    @Test
    fun zoneCollection_skipsNonFiniteSectionPoints() {
        val zone = alert(
            "zone-nan", AlertType.ZONE_CONTROL,
            zonePath = listOf(LatLon(48.85, 2.30), LatLon(Double.NaN, 2.35), LatLon(48.854, 2.40))
        )
        val json = buildZoneFeatureCollection(listOf(zone))
        val coords = JSONObject(json).getJSONArray("features").getJSONObject(0)
            .getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(2, coords.length())
    }

    @Test
    fun zoneCollection_twoZones_twoLineFeatures() {
        val a = alert("zone-a", AlertType.ZONE_CONTROL, zonePath = section)
        val b = alert(
            "zone-b", AlertType.ZONE_CONTROL,
            zonePath = listOf(LatLon(48.86, 2.35), LatLon(48.90, 2.36))
        )
        val features = JSONObject(buildZoneFeatureCollection(listOf(a, b))).getJSONArray("features")
        assertEquals(2, features.length())
        assertEquals("LineString", features.getJSONObject(1).getJSONObject("geometry").getString("type"))
    }

    @Test
    fun zoneCollection_emptyList_isEmptyValidJson() {
        val root = JSONObject(buildZoneFeatureCollection(emptyList()))
        assertEquals("FeatureCollection", root.getString("type"))
        assertEquals(0, root.getJSONArray("features").length())
    }
}
