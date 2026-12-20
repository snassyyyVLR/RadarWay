package com.radarway.app.map

import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns the OpenFreeMap *Liberty* style (bundled as `assets/style/liberty.json`) into RadarWay's
 * night navigation style, in JSON, before MapLibre ever sees it.
 *
 * Why JSON instead of post-load property setters: it lets the style be **reordered**. Liberty draws
 * buildings (and their 3D extrusions) *after* the roads, so in villages where building footprints are
 * large the extrusion covered the road and every marker. [buildNightStyleJson] moves the building
 * layers underneath the road layers, hides the 3D extrusion in 2D mode (or keeps it in 3D mode,
 * still below the roads), and repaints the whole base:
 *
 *  - dark navy ground, dark water, muted land cover → no more "paper map" white;
 *  - roads: vivid tier colours with near-black casings and RadarWay's widened zoom-interpolated
 *    widths (tunnels dimmer, bridges normal);
 *  - labels: light text with dark halos; POI icons and the low-zoom raster removed;
 *  - everything unknown is left untouched, so an upstream Liberty change degrades gracefully.
 *
 * Pure Kotlin + org.json, unit-testable on the JVM (see `NightStyleTest`).
 */
object NightStyle {

    // --- palette -----------------------------------------------------------------------------
    const val BACKGROUND = "#0E1420"
    const val WATER = "#13263F"
    const val WATERWAY = "#1B3555"
    const val PARK = "#12231C"
    const val PARK_OUTLINE = "#1D3A2A"
    const val WOOD = "#12261D"
    const val GRASS = "#13241B"
    const val RESIDENTIAL = "#111827"
    const val LANDUSE_OTHER = "#151E2C"
    const val AEROWAY_FILL = "#141C2A"
    const val AEROWAY_LINE = "#1F2B3D"
    const val BUILDING = "#25324A"
    const val BUILDING_OUTLINE = "#3E5278"
    const val BUILDING_3D = "#2B3A56"
    const val RAIL = "#3B475C"
    const val RAIL_HATCH = "#2C3647"
    const val BOUNDARY = "#2A3548"
    const val LABEL = "#D5DDEA"
    const val LABEL_ROAD = "#FFFFFF"
    const val LABEL_WATER = "#7FA6D9"
    const val LABEL_POI = "#9FB0C8"
    const val LABEL_HALO = "#0B1220"

    const val MOTORWAY = "#FF8A1F"
    const val MOTORWAY_CASING = "#472000"
    const val MOTORWAY_TUNNEL = "#C26510"
    const val TRUNK = "#FFB81F"
    const val TRUNK_CASING = "#4A3200"
    const val TRUNK_TUNNEL = "#C48C14"
    const val SECONDARY = "#E8C547"
    const val SECONDARY_CASING = "#3F3A1A"
    const val SECONDARY_TUNNEL = "#B39A35"
    const val MINOR = "#D7E0EE"
    const val MINOR_CASING = "#0C121C"
    const val MINOR_TUNNEL = "#8E99AB"
    const val SERVICE = "#8E9BB0"
    const val SERVICE_CASING = "#0B111A"
    const val SERVICE_TUNNEL = "#5F6A7C"
    const val PATH = "#7C88A0"

    /**
     * The Liberty layer ids whose paint/layout we hide in every mode. Only the light low-zoom
     * raster terrain is removed; the POI layers (parking, fuel, shops…) are kept and recoloured for
     * the dark background instead.
     */
    private val HIDDEN_LAYERS = setOf("natural_earth")

    /** Layers that must be drawn *below* the road network. */
    private val BUILDING_LAYERS = setOf("building", "building-3d")

    private fun isRoadNetworkLayer(id: String): Boolean =
        id.startsWith("road_") || id.startsWith("tunnel_") || id.startsWith("bridge_")

    /**
     * Builds the night style.
     *
     * @param sourceJson the Liberty style JSON.
     * @param buildings2d true → `building-3d` is hidden, buildings are flat footprints;
     *   false → extruded buildings are kept (still drawn below the roads).
     * @return the transformed style JSON (returns [sourceJson] unchanged if it is not parseable).
     */
    fun buildNightStyleJson(sourceJson: String, buildings2d: Boolean): String =
        buildStyleJson(sourceJson, buildings2d, night = true)

    /**
     * Builds the day style: Liberty's own daylight colours are kept, only the geometry fixes every
     * RadarWay style needs are applied — buildings below the road network, no low-zoom raster
     * terrain, flat footprints lifted to driving zooms in 2D mode, and RadarWay's widened road
     * widths so the road network reads the same as at night.
     */
    fun buildDayStyleJson(sourceJson: String, buildings2d: Boolean): String =
        buildStyleJson(sourceJson, buildings2d, night = false)

    private fun buildStyleJson(sourceJson: String, buildings2d: Boolean, night: Boolean): String {
        val root = try {
            JSONObject(sourceJson)
        } catch (e: Exception) {
            return sourceJson
        }
        val layers = root.optJSONArray("layers") ?: return sourceJson

        val buildings = ArrayList<JSONObject>()
        val rest = ArrayList<JSONObject>()
        for (i in 0 until layers.length()) {
            val layer = layers.optJSONObject(i) ?: continue
            val id = layer.optString("id")
            if (id in BUILDING_LAYERS) buildings += layer else rest += layer
        }
        // Insert the buildings right before the first road-network layer (tunnels included), or
        // at the front when the road network is missing entirely.
        val ordered = ArrayList<JSONObject>(rest.size + buildings.size)
        val firstRoad = rest.indexOfFirst { isRoadNetworkLayer(it.optString("id")) }
        for (i in rest.indices) {
            if (i == firstRoad || (firstRoad == -1 && i == 0)) ordered += buildings
            ordered += rest[i]
        }
        if (firstRoad == -1) ordered += buildings

        val outLayers = JSONArray()
        for (layer in ordered) {
            restyleLayer(layer, buildings2d, night)
            outLayers.put(layer)
        }
        root.put("layers", outLayers)
        return root.toString()
    }

    private fun restyleLayer(layer: JSONObject, buildings2d: Boolean, night: Boolean) {
        val id = layer.optString("id")
        val type = layer.optString("type")

        if (id in HIDDEN_LAYERS) {
            hide(layer)
            return
        }
        if (id == "building-3d") {
            if (buildings2d) {
                hide(layer)
            } else {
                ensureVisible(layer)
                if (night) {
                    val paint = paint(layer)
                    paint.put("fill-extrusion-color", BUILDING_3D)
                    paint.put("fill-extrusion-opacity", 0.88)
                }
            }
            return
        }

        if (!night) {
            // Day style: keep Liberty's colours, apply only the geometry fixes.
            if (id == "building") {
                if (buildings2d) layer.put("maxzoom", 24)
            } else if (isRoadNetworkLayer(id)) {
                widenRoadLayer(layer, id)
            }
            return
        }

        when {
            id == "background" -> paint(layer).put("background-color", BACKGROUND)
            id == "water" -> paint(layer).put("fill-color", WATER)
            id.startsWith("waterway_") && type == "line" -> paint(layer).put("line-color", WATERWAY)
            id == "park" -> {
                paint(layer).put("fill-color", PARK).put("fill-opacity", 0.9).put("fill-outline-color", PARK_OUTLINE)
            }
            id == "park_outline" -> paint(layer).put("line-color", PARK_OUTLINE)
            id == "landuse_residential" -> paint(layer).put("fill-color", RESIDENTIAL)
            id == "landcover_wood" -> paint(layer).put("fill-color", WOOD)
            id == "landcover_grass" -> paint(layer).put("fill-color", GRASS)
            id.startsWith("landcover_") || id.startsWith("landuse_") -> paint(layer).put("fill-color", LANDUSE_OTHER)
            id == "aeroway_fill" -> paint(layer).put("fill-color", AEROWAY_FILL)
            id.startsWith("aeroway_") -> paint(layer).put("line-color", AEROWAY_LINE)
            id == "building" -> {
                paint(layer).put("fill-color", BUILDING).put("fill-outline-color", BUILDING_OUTLINE)
                // Liberty only shows flat footprints at z13–14 (the 3D extrusion takes over from
                // z14). In 2D mode the extrusion is hidden, so lift the maxzoom to keep the flat
                // footprints visible at every zoom a driver uses.
                if (buildings2d) layer.put("maxzoom", 24)
            }
            id.startsWith("road_major_rail") || id.startsWith("road_transit_rail") ||
                id.startsWith("tunnel_major_rail") || id.startsWith("tunnel_transit_rail") ||
                id.startsWith("bridge_major_rail") || id.startsWith("bridge_transit_rail") -> {
                val hatch = id.endsWith("_hatching")
                paint(layer).put("line-color", if (hatch) RAIL_HATCH else RAIL)
            }
            id.startsWith("boundary_") -> paint(layer).put("line-color", BOUNDARY)
            isRoadNetworkLayer(id) -> styleRoadLayer(layer, id)
            type == "symbol" -> restyleLabel(layer, id)
        }
    }

    private fun styleRoadLayer(layer: JSONObject, id: String) {
        val baseId = baseRoadId(id) ?: return
        val casing = baseId.endsWith("_casing")
        val tunnel = id.startsWith("tunnel_")
        val color = roadColor(baseId.removeSuffix("_casing"), casing, tunnel) ?: return
        val paint = paint(layer)
        paint.put("line-color", color)
        paint.put("line-opacity", if (tunnel) 0.85 else 1.0)
        widenRoadLayer(layer, id)
    }

    /** RadarWay's widened, round-capped line widths for the road tier of [id]. */
    private fun widenRoadLayer(layer: JSONObject, id: String) {
        val baseId = baseRoadId(id) ?: return
        val paint = paint(layer)
        paint.put("line-cap", "round")
        paint.put("line-join", "round")
        // Widen the road with RadarWay's zoom-interpolated widths when this tier is in the table.
        val spec = ROAD_LAYER_SPECS.firstOrNull { it.id == baseId }
        if (spec != null && spec.stops.isNotEmpty()) {
            paint.put("line-width", widthExpressionJson(spec))
        }
    }

    /** `["interpolate", ["linear"], ["zoom"], z1, w1, z2, w2, …]` for a road spec's stops. */
    internal fun widthExpressionJson(spec: RoadLayerSpec): JSONArray {
        val arr = JSONArray()
        arr.put("interpolate")
        arr.put(JSONArray().put("linear"))
        arr.put(JSONArray().put("zoom"))
        for ((zoom, width) in spec.stops) {
            arr.put(zoom)
            arr.put(width.toDouble())
        }
        return arr
    }

    /**
     * Maps any Liberty road/tunnel/bridge layer id to its road-tier spec id, e.g.
     * `tunnel_motorway_casing` → `road_motorway_casing`, `bridge_street` → `road_minor`.
     */
    internal fun baseRoadId(id: String): String? {
        val stripped = when {
            id.startsWith("tunnel_") -> "road_" + id.removePrefix("tunnel_")
            id.startsWith("bridge_") -> "road_" + id.removePrefix("bridge_")
            else -> id
        }
        if (!stripped.startsWith("road_")) return null
        val mapped = if (stripped == "road_street" || stripped == "road_street_casing") {
            stripped.replace("road_street", "road_minor")
        } else {
            stripped
        }
        // Only the tiers RadarWay actually styles: symbols and patterns (road_shield_us,
        // road_area_pattern, road_one_way_arrow…) are not road line tiers.
        return if (ROAD_LAYER_SPECS.any { it.id == mapped }) mapped else null
    }

    /** Night colour of a road tier (pass the tier id WITHOUT the `_casing` suffix). */
    internal fun roadColor(tierId: String, casing: Boolean, tunnel: Boolean): String? {
        return when (tierId) {
            "road_motorway" -> when {
                casing -> MOTORWAY_CASING
                tunnel -> MOTORWAY_TUNNEL
                else -> MOTORWAY
            }
            "road_motorway_link" -> when {
                casing -> MOTORWAY_CASING
                tunnel -> MOTORWAY_TUNNEL
                else -> MOTORWAY
            }
            "road_trunk_primary" -> when {
                casing -> TRUNK_CASING
                tunnel -> TRUNK_TUNNEL
                else -> TRUNK
            }
            "road_secondary_tertiary" -> when {
                casing -> SECONDARY_CASING
                tunnel -> SECONDARY_TUNNEL
                else -> SECONDARY
            }
            "road_link" -> when {
                casing -> SECONDARY_CASING
                tunnel -> SECONDARY_TUNNEL
                else -> SECONDARY
            }
            "road_minor" -> when {
                casing -> MINOR_CASING
                tunnel -> MINOR_TUNNEL
                else -> MINOR
            }
            "road_service_track" -> when {
                casing -> SERVICE_CASING
                tunnel -> SERVICE_TUNNEL
                else -> SERVICE
            }
            "road_path_pedestrian" -> if (casing) SERVICE_CASING else PATH
            else -> null
        }
    }

    private fun restyleLabel(layer: JSONObject, id: String) {
        val paint = layer.optJSONObject("paint") ?: return
        if (!paint.has("text-color") && !paint.has("text-halo-color")) return
        val isRoadName = id.startsWith("highway-name")
        val color = when {
            id.startsWith("water_name") || id.startsWith("waterway_line") -> LABEL_WATER
            isRoadName -> LABEL_ROAD
            id.startsWith("poi") -> LABEL_POI
            else -> LABEL
        }
        if (paint.has("text-color")) paint.put("text-color", color)
        // Street names sit on bright coloured roads: give every text layer a dark halo so the
        // name stays readable whatever the road colour under it.
        paint.put("text-halo-color", LABEL_HALO)
        paint.put("text-halo-width", if (isRoadName) 1.8 else 1.3)
        paint.put("text-halo-blur", 0.4)
        // POI symbols are SDF icons: recolour them light so they read on the night base map.
        if (id.startsWith("poi") && paint.has("icon-color")) {
            paint.put("icon-color", LABEL_POI)
            paint.put("icon-halo-color", LABEL_HALO)
        }
    }

    private fun paint(layer: JSONObject): JSONObject {
        val existing = layer.optJSONObject("paint")
        if (existing != null) return existing
        val created = JSONObject()
        layer.put("paint", created)
        return created
    }

    private fun hide(layer: JSONObject) {
        val layout = layer.optJSONObject("layout") ?: JSONObject()
        layout.put("visibility", "none")
        layer.put("layout", layout)
    }

    private fun ensureVisible(layer: JSONObject) {
        val layout = layer.optJSONObject("layout") ?: return
        if (layout.optString("visibility") == "none") layout.remove("visibility")
    }
}
