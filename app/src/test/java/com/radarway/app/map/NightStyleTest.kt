package com.radarway.app.map

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for [NightStyle], run against the bundled Liberty style asset that ships in the APK:
 * the style the map actually loads is the output of this transform, so these assertions are the
 * contract for "roads above buildings", the 2D/3D switch, and the night palette.
 */
class NightStyleTest {

    private val sourceJson: String by lazy {
        val candidates = listOf(
            File("src/main/assets/style/liberty.json"),
            File("app/src/main/assets/style/liberty.json")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("liberty.json asset must exist (checked $candidates)", file)
        file!!.readText()
    }

    private fun layerIndex(layers: List<JSONObject>, id: String): Int =
        layers.indexOfFirst { it.optString("id") == id }

    private fun layersOf(json: String): Pair<JSONObject, List<JSONObject>> {
        val root = JSONObject(json)
        val array = root.getJSONArray("layers")
        val list = (0 until array.length()).map { array.getJSONObject(it) }
        return root to list
    }

    private fun isRoadNetwork(id: String): Boolean =
        id.startsWith("road_") || id.startsWith("tunnel_") || id.startsWith("bridge_")

    @Test
    fun keepsEveryLayer_andOutputIsValidJson() {
        val source = JSONObject(sourceJson)
        val sourceCount = source.getJSONArray("layers").length()
        for (buildings2d in listOf(true, false)) {
            val (root, layers) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d))
            assertEquals(sourceCount, layers.size)
            assertEquals("version", source.getInt("version"), root.getInt("version"))
            assertEquals(
                "sources",
                source.getJSONObject("sources").keys().asSequence().toSet(),
                root.getJSONObject("sources").keys().asSequence().toSet()
            )
        }
    }

    @Test
    fun buildingsAreDrawnBelowEveryRoadTunnelAndBridgeLayer_inBothModes() {
        for (buildings2d in listOf(true, false)) {
            val (_, layers) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d))
            val firstRoad = layers.indexOfFirst { isRoadNetwork(it.optString("id")) }
            assertTrue("style must contain road layers", firstRoad > 0)
            for (buildingId in listOf("building", "building-3d")) {
                val index = layerIndex(layers, buildingId)
                assertTrue("$buildingId must be present", index >= 0)
                assertTrue(
                    "$buildingId (index $index) must come before the first road layer ($firstRoad) when buildings2d=$buildings2d",
                    index < firstRoad
                )
            }
        }
    }

    @Test
    fun buildings2dTrue_hidesThe3dExtrusion_buildings2dFalse_keepsItVisible() {
        val (_, flat) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = true))
        val flat3d = flat.first { it.optString("id") == "building-3d" }
        assertEquals("none", flat3d.optJSONObject("layout")?.optString("visibility"))

        val (_, extruded) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = false))
        val extruded3d = extruded.first { it.optString("id") == "building-3d" }
        assertFalse(extruded3d.optJSONObject("layout")?.optString("visibility") == "none")
        assertEquals(
            NightStyle.BUILDING_3D,
            extruded3d.getJSONObject("paint").getString("fill-extrusion-color")
        )
    }

    @Test
    fun buildings2dTrue_keepsFlatFootprintsVisibleAtDrivingZooms() {
        // Liberty's flat `building` layer has maxzoom 14; the 2D mode must lift that or there
        // would be no buildings at all at z14+.
        val (_, flat) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = true))
        val building = flat.first { it.optString("id") == "building" }
        assertTrue("flat building layer must be visible at z14+", building.optInt("maxzoom", 0) >= 20)
        assertEquals(NightStyle.BUILDING, building.getJSONObject("paint").getString("fill-color"))

        val (_, extruded) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = false))
        val building3dMode = extruded.first { it.optString("id") == "building" }
        // 3D mode keeps Liberty's z13–14 flat footprints and lets the extrusion take over.
        assertEquals(14, building3dMode.optInt("maxzoom", 0))
    }

    @Test
    fun paintsTheNightPalette() {
        val (_, layers) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = true))
        val byId = layers.associateBy { it.optString("id") }

        assertEquals(NightStyle.BACKGROUND, byId.getValue("background").getJSONObject("paint").getString("background-color"))
        assertEquals(NightStyle.WATER, byId.getValue("water").getJSONObject("paint").getString("fill-color"))
        assertEquals(NightStyle.BUILDING, byId.getValue("building").getJSONObject("paint").getString("fill-color"))
        assertEquals(NightStyle.PARK, byId.getValue("park").getJSONObject("paint").getString("fill-color"))
    }

    @Test
    fun strengthensRoadColoursAndWidths() {
        val (_, layers) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = true))
        val byId = layers.associateBy { it.optString("id") }

        val motorway = byId.getValue("road_motorway").getJSONObject("paint")
        assertEquals(NightStyle.MOTORWAY, motorway.getString("line-color"))
        val width = motorway.getJSONArray("line-width")
        assertEquals("interpolate", width.getString(0))
        assertEquals("zoom", width.getJSONArray(2).getString(0))
        // Last stop pair must match the strengthened spec for that tier.
        val spec = ROAD_LAYER_SPECS.first { it.id == "road_motorway" }
        val last = spec.stops.last()
        assertEquals(last.first, width.getDouble(width.length() - 2), 1e-9)
        assertEquals(last.second.toDouble(), width.getDouble(width.length() - 1), 1e-6)

        assertEquals(
            NightStyle.MOTORWAY_CASING,
            byId.getValue("road_motorway_casing").getJSONObject("paint").getString("line-color")
        )
        assertEquals(
            NightStyle.MOTORWAY_TUNNEL,
            byId.getValue("tunnel_motorway").getJSONObject("paint").getString("line-color")
        )
        assertEquals(
            NightStyle.MINOR,
            byId.getValue("road_minor").getJSONObject("paint").getString("line-color")
        )
        // bridge_street has no road_street spec: it maps onto the minor tier.
        assertEquals(
            NightStyle.MINOR,
            byId.getValue("bridge_street").getJSONObject("paint").getString("line-color")
        )
        // Paths are recoloured but keep their original width.
        assertEquals(
            NightStyle.PATH,
            byId.getValue("road_path_pedestrian").getJSONObject("paint").getString("line-color")
        )
    }

    @Test
    fun hidesRasterTerrain_butKeepsPoiLayersVisibleAndRecoloured() {
        val (_, layers) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = true))
        val byId = layers.associateBy { it.optString("id") }
        val terrain = byId["natural_earth"]
        assertNotNull("natural_earth must still exist", terrain)
        assertEquals("natural_earth must be hidden", "none", terrain!!.optJSONObject("layout")?.optString("visibility"))
        for (id in listOf("poi_r20", "poi_r7", "poi_r1", "poi_transit")) {
            val layer = byId[id]
            assertNotNull("$id must still exist", layer)
            assertFalse("$id must stay visible on the map", layer!!.optJSONObject("layout")?.optString("visibility") == "none")
            layer.optJSONObject("paint")?.let { paint ->
                if (paint.has("text-color")) assertEquals(NightStyle.LABEL_POI, paint.getString("text-color"))
            }
        }
        // Layer ids are preserved.
        for (i in 0 until JSONObject(sourceJson).getJSONArray("layers").length()) {
            val id = JSONObject(sourceJson).getJSONArray("layers").getJSONObject(i).getString("id")
            assertNotNull("layer $id must survive the transform", byId[id])
        }
    }

    @Test
    fun recoloursLabelsForADarkBackground() {
        val (_, layers) = layersOf(NightStyle.buildNightStyleJson(sourceJson, buildings2d = true))
        val byId = layers.associateBy { it.optString("id") }

        val city = byId.getValue("label_city").getJSONObject("paint")
        assertEquals(NightStyle.LABEL, city.getString("text-color"))
        assertEquals(NightStyle.LABEL_HALO, city.getString("text-halo-color"))

        val roadName = byId.getValue("highway-name-major").getJSONObject("paint")
        assertEquals(NightStyle.LABEL_ROAD, roadName.getString("text-color"))

        val waterName = byId.getValue("water_name_point_label").getJSONObject("paint")
        assertEquals(NightStyle.LABEL_WATER, waterName.getString("text-color"))
    }

    @Test
    fun baseRoadId_mapsTunnelAndBridgeVariants() {
        assertEquals("road_motorway_casing", NightStyle.baseRoadId("tunnel_motorway_casing"))
        assertEquals("road_minor", NightStyle.baseRoadId("bridge_street"))
        assertEquals("road_minor_casing", NightStyle.baseRoadId("bridge_street_casing"))
        assertEquals("road_path_pedestrian", NightStyle.baseRoadId("bridge_path_pedestrian"))
        assertNull(NightStyle.baseRoadId("road_shield_us"))
        assertNull(NightStyle.baseRoadId("building"))
    }

    @Test
    fun roadColor_returnsNullForNonRoadSpecs() {
        assertNull(NightStyle.roadColor("road_area_pattern", casing = false, tunnel = false))
        assertEquals(NightStyle.TRUNK, NightStyle.roadColor("road_trunk_primary", casing = false, tunnel = false))
        assertEquals(NightStyle.SECONDARY, NightStyle.roadColor("road_link", casing = false, tunnel = false))
        assertEquals(NightStyle.SERVICE, NightStyle.roadColor("road_service_track", casing = false, tunnel = false))
    }

    @Test
    fun garbageInput_isReturnedUnchanged() {
        assertEquals("not json", NightStyle.buildNightStyleJson("not json", buildings2d = true))
        assertEquals("{}", NightStyle.buildNightStyleJson("{}", buildings2d = true))
    }
}
