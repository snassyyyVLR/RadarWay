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
 * Tests for [SignageStyle], run against the bundled Liberty style asset that ships in the APK:
 * the style the map actually loads is the output of this transform, so these assertions are the
 * contract for "roads above buildings", the 2D/3D switch, and the Signage day/night palettes.
 */
class SignageStyleTest {

    private val sourceJson: String by lazy {
        val candidates = listOf(
            File("src/main/assets/style/liberty.json"),
            File("app/src/main/assets/style/liberty.json")
        )
        val file = candidates.firstOrNull { it.isFile }
        assertNotNull("liberty.json asset must exist (checked $candidates)", file)
        file!!.readText()
    }

    private fun layersOf(json: String): Pair<JSONObject, List<JSONObject>> {
        val root = JSONObject(json)
        val array = root.getJSONArray("layers")
        val list = (0 until array.length()).map { array.getJSONObject(it) }
        return root to list
    }

    private fun isRoadNetwork(id: String): Boolean =
        id.startsWith("road_") || id.startsWith("tunnel_") || id.startsWith("bridge_")

    private fun paintOf(layers: List<JSONObject>, id: String): JSONObject =
        layers.first { it.optString("id") == id }.getJSONObject("paint")

    @Test
    fun keepsEveryLayer_andOutputIsValidJson() {
        val source = JSONObject(sourceJson)
        val sourceCount = source.getJSONArray("layers").length()
        for (night in listOf(false, true)) {
            for (buildings2d in listOf(true, false)) {
                val (root, layers) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d, night))
                assertEquals(sourceCount, layers.size)
                assertEquals("version", source.getInt("version"), root.getInt("version"))
                assertEquals(
                    "sources",
                    source.getJSONObject("sources").keys().asSequence().toSet(),
                    root.getJSONObject("sources").keys().asSequence().toSet()
                )
            }
        }
    }

    @Test
    fun buildingsAreDrawnBelowEveryRoadTunnelAndBridgeLayer_inBothModesAndPalettes() {
        for (night in listOf(false, true)) {
            for (buildings2d in listOf(true, false)) {
                val (_, layers) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d, night))
                val firstRoad = layers.indexOfFirst { isRoadNetwork(it.optString("id")) }
                assertTrue("style must contain road layers", firstRoad > 0)
                for (buildingId in listOf("building", "building-3d")) {
                    val index = layers.indexOfFirst { it.optString("id") == buildingId }
                    assertTrue("$buildingId must be present", index >= 0)
                    assertTrue(
                        "$buildingId (index $index) must come before the first road layer ($firstRoad) " +
                            "when night=$night buildings2d=$buildings2d",
                        index < firstRoad
                    )
                }
            }
        }
    }

    @Test
    fun buildings2dTrue_hidesThe3dExtrusion_buildings2dFalse_keepsItVisible() {
        for (night in listOf(false, true)) {
            val (_, flat) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = true, night = night))
            val flat3d = flat.first { it.optString("id") == "building-3d" }
            assertEquals("none", flat3d.optJSONObject("layout")?.optString("visibility"))

            val (_, extruded) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = false, night = night))
            val extruded3d = extruded.first { it.optString("id") == "building-3d" }
            assertFalse(extruded3d.optJSONObject("layout")?.optString("visibility") == "none")
            assertEquals(
                if (night) SignageStyle.NIGHT_BUILDING_3D else SignageStyle.DAY_BUILDING_3D,
                extruded3d.getJSONObject("paint").getString("fill-extrusion-color")
            )
        }
    }

    @Test
    fun buildings2dTrue_liftsFlatFootprints_andKeepsLibertyMaxzoomIn3d() {
        val (_, flat) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = true, night = false))
        val building = flat.first { it.optString("id") == "building" }
        assertTrue("flat building layer must be visible at z14+", building.optInt("maxzoom", 0) >= 20)

        val (_, extruded) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = false, night = false))
        val building3dMode = extruded.first { it.optString("id") == "building" }
        assertEquals(14, building3dMode.optInt("maxzoom", 0))
    }

    @Test
    fun appliesTheDayPaperPalette() {
        val (_, layers) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = true, night = false))

        assertEquals(SignageStyle.DAY_BACKGROUND, paintOf(layers, "background").getString("background-color"))
        assertEquals(SignageStyle.DAY_WATER, paintOf(layers, "water").getString("fill-color"))
        assertEquals(SignageStyle.DAY_PARK, paintOf(layers, "park").getString("fill-color"))
        assertEquals(SignageStyle.DAY_BUILDING, paintOf(layers, "building").getString("fill-color"))
        assertEquals(SignageStyle.DAY_BUILDING_OUTLINE, paintOf(layers, "building").getString("fill-outline-color"))

        assertEquals(SignageStyle.DAY_MOTORWAY, paintOf(layers, "road_motorway").getString("line-color"))
        assertEquals(SignageStyle.DAY_MOTORWAY_CASING, paintOf(layers, "road_motorway_casing").getString("line-color"))
        assertEquals(SignageStyle.DAY_MOTORWAY_TUNNEL, paintOf(layers, "tunnel_motorway").getString("line-color"))
        assertEquals(SignageStyle.DAY_MINOR, paintOf(layers, "road_minor").getString("line-color"))
        assertEquals(SignageStyle.DAY_MINOR, paintOf(layers, "bridge_street").getString("line-color"))
        assertEquals(SignageStyle.DAY_PATH, paintOf(layers, "road_path_pedestrian").getString("line-color"))

        val city = paintOf(layers, "label_city")
        assertEquals(SignageStyle.DAY_LABEL, city.getString("text-color"))
        assertEquals(SignageStyle.DAY_LABEL_HALO, city.getString("text-halo-color"))
        val roadName = paintOf(layers, "highway-name-major")
        assertEquals(SignageStyle.DAY_LABEL_ROAD, roadName.getString("text-color"))
        assertEquals(SignageStyle.DAY_LABEL_HALO, roadName.getString("text-halo-color"))
        assertEquals(1.6, roadName.getDouble("text-halo-width"), 1e-6)
        assertEquals(SignageStyle.DAY_LABEL_WATER, paintOf(layers, "water_name_point_label").getString("text-color"))
        assertEquals(SignageStyle.DAY_LABEL_POI, paintOf(layers, "poi_r20").getString("text-color"))
    }

    @Test
    fun appliesTheNightInkPalette() {
        val (_, layers) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = true, night = true))

        assertEquals(SignageStyle.NIGHT_BACKGROUND, paintOf(layers, "background").getString("background-color"))
        assertEquals(SignageStyle.NIGHT_WATER, paintOf(layers, "water").getString("fill-color"))
        assertEquals(SignageStyle.NIGHT_PARK, paintOf(layers, "park").getString("fill-color"))
        assertEquals(SignageStyle.NIGHT_BUILDING, paintOf(layers, "building").getString("fill-color"))

        assertEquals(SignageStyle.NIGHT_MOTORWAY, paintOf(layers, "road_motorway").getString("line-color"))
        assertEquals(SignageStyle.NIGHT_MOTORWAY_CASING, paintOf(layers, "road_motorway_casing").getString("line-color"))
        assertEquals(SignageStyle.NIGHT_MOTORWAY_TUNNEL, paintOf(layers, "tunnel_motorway").getString("line-color"))
        assertEquals(SignageStyle.NIGHT_MINOR, paintOf(layers, "road_minor").getString("line-color"))
        assertEquals(SignageStyle.NIGHT_PATH, paintOf(layers, "road_path_pedestrian").getString("line-color"))

        val city = paintOf(layers, "label_city")
        assertEquals(SignageStyle.NIGHT_LABEL, city.getString("text-color"))
        assertEquals(SignageStyle.NIGHT_LABEL_HALO, city.getString("text-halo-color"))
        val roadName = paintOf(layers, "highway-name-major")
        assertEquals(SignageStyle.NIGHT_LABEL_ROAD, roadName.getString("text-color"))
        assertEquals(SignageStyle.NIGHT_LABEL_HALO, roadName.getString("text-halo-color"))
        assertEquals(SignageStyle.NIGHT_LABEL_WATER, paintOf(layers, "water_name_point_label").getString("text-color"))
        assertEquals(SignageStyle.NIGHT_LABEL_POI, paintOf(layers, "poi_r20").getString("text-color"))
    }

    @Test
    fun widensRoadWidthsInBothModes() {
        for (night in listOf(false, true)) {
            val (_, layers) = layersOf(SignageStyle.buildSignageStyleJson(sourceJson, buildings2d = true, night = night))
            val road = paintOf(layers, "road_motorway")
            val width = road.getJSONArray("line-width")
            assertEquals("interpolate", width.getString(0))
            assertEquals("zoom", width.getJSONArray(2).getString(0))
            val spec = ROAD_LAYER_SPECS.first { it.id == "road_motorway" }
            val last = spec.stops.last()
            assertEquals(last.first, width.getDouble(width.length() - 2), 1e-9)
            assertEquals(last.second.toDouble(), width.getDouble(width.length() - 1), 1e-6)
            assertEquals("round", road.getString("line-cap"))
        }
    }

    @Test
    fun unknownLayersAreLeftUntouched() {
        val minimal = """
            {
              "version": 8,
              "sources": {},
              "layers": [
                {"id": "background", "type": "background", "paint": {"background-color": "#000000"}},
                {"id": "custom_unknown", "type": "fill", "paint": {"fill-color": "#123456", "fill-opacity": 0.5}},
                {"id": "building", "type": "fill", "maxzoom": 14, "paint": {"fill-color": "#abcdef"}},
                {"id": "building-3d", "type": "fill-extrusion", "paint": {"fill-extrusion-color": "#abcdef"}},
                {"id": "road_motorway", "type": "line", "paint": {"line-color": "#abcdef"}}
              ]
            }
        """.trimIndent()
        for (night in listOf(false, true)) {
            val (_, layers) = layersOf(SignageStyle.buildSignageStyleJson(minimal, buildings2d = true, night = night))
            val unknown = layers.first { it.optString("id") == "custom_unknown" }
            assertEquals("#123456", unknown.getJSONObject("paint").getString("fill-color"))
            assertEquals(0.5, unknown.getJSONObject("paint").getDouble("fill-opacity"), 1e-9)
            assertEquals("fill", unknown.getString("type"))
            assertEquals("background", layers.first().optString("id"))
        }
    }

    @Test
    fun garbageInput_isReturnedUnchanged() {
        assertEquals("not json", SignageStyle.buildSignageStyleJson("not json", buildings2d = true, night = false))
        assertEquals("not json", SignageStyle.buildSignageStyleJson("not json", buildings2d = true, night = true))
        assertEquals("{}", SignageStyle.buildSignageStyleJson("{}", buildings2d = true, night = false))
    }

    @Test
    fun roadColorAndOverlayAccessorsReturnTheSignagePalette() {
        assertEquals(
            SignageStyle.DAY_TRUNK,
            SignageStyle.roadColor("road_trunk_primary", casing = false, tunnel = false, night = false)
        )
        assertEquals(
            SignageStyle.NIGHT_TRUNK_CASING,
            SignageStyle.roadColor("road_trunk_primary", casing = true, tunnel = false, night = true)
        )
        assertEquals(
            SignageStyle.NIGHT_SERVICE_TUNNEL,
            SignageStyle.roadColor("road_service_track", casing = false, tunnel = true, night = true)
        )
        assertNull(SignageStyle.roadColor("road_area_pattern", casing = false, tunnel = false, night = false))

        assertEquals(SignageStyle.DAY_ROUTE, SignageStyle.routeColor(night = false))
        assertEquals(SignageStyle.NIGHT_ROUTE, SignageStyle.routeColor(night = true))
        assertEquals(SignageStyle.DAY_ROUTE_CASING, SignageStyle.routeCasingColor(night = false))
        assertEquals(SignageStyle.NIGHT_ROUTE_CASING, SignageStyle.routeCasingColor(night = true))
        assertEquals(SignageStyle.DAY_ROUTE_ALT, SignageStyle.alternativeRouteColor(night = false))
        assertEquals(SignageStyle.NIGHT_ROUTE_ALT, SignageStyle.alternativeRouteColor(night = true))
        assertEquals(SignageStyle.DAY_TURN_ARROW, SignageStyle.turnArrowFillColor(night = false))
        assertEquals(SignageStyle.NIGHT_TURN_ARROW_OUTLINE, SignageStyle.turnArrowOutlineColor(night = true))
        assertEquals(SignageStyle.DAY_CURSOR_WHISKER, SignageStyle.cursorWhiskerColor(night = false))
        assertEquals(SignageStyle.NIGHT_CURSOR_WHISKER, SignageStyle.cursorWhiskerColor(night = true))
        assertEquals(0xFF5D646D.toInt(), SignageStyle.attributionTintColor(night = false))
        assertEquals(0xFFB9AF9C.toInt(), SignageStyle.attributionTintColor(night = true))
        assertEquals("road_minor", SignageStyle.baseRoadId("bridge_street"))
        assertNull(SignageStyle.baseRoadId("road_shield_us"))
    }
}
