package com.radarway.app.map

import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns the OpenFreeMap *Liberty* style (bundled as `assets/style/liberty.json`) into RadarWay's
 * "Signage" map style, in JSON, before MapLibre ever sees it.
 *
 * Signage is a daylight paper map with road-sign plates: warm paper ground, white minor roads,
 * amber motorways, signage blue route and ink outlines. [buildSignageStyleJson] repaints the whole
 * base for both modes (night = the inverted ink variant, day = the paper variant) using the same
 * JSON-transform approach as [NightStyle]:
 *
 *  - buildings (and their 3D extrusions) are moved *below* the road network so they can never cover
 *    a road or a marker; the 3D extrusion is hidden in 2D mode and the flat footprints are lifted to
 *    every driving zoom (`maxzoom = 24`);
 *  - roads: Signage tier colours (tunnels dimmer, bridges normal) with RadarWay's widened
 *    zoom-interpolated widths;
 *  - labels: Signage text colours with a contrasting halo; POI icons recoloured;
 *  - everything unknown is left untouched, so an upstream Liberty change degrades gracefully.
 *
 * Pure Kotlin + org.json, unit-testable on the JVM (see `SignageStyleTest`).
 */
object SignageStyle {

    // --- Signage daylight ("paper") palette --------------------------------------------------
    const val DAY_BACKGROUND = "#EAE6DC"
    const val DAY_WATER = "#CBDCE4"
    const val DAY_WATERWAY = "#A9C4D4"
    const val DAY_PARK = "#D9E4C9"
    const val DAY_PARK_OUTLINE = "#B9C9A6"
    const val DAY_WOOD = "#D2DEC0"
    const val DAY_GRASS = "#D9E4C6"
    const val DAY_RESIDENTIAL = "#E2DDD0"
    const val DAY_LANDUSE_OTHER = "#E0DBCD"
    const val DAY_AEROWAY_FILL = "#DDD8CB"
    const val DAY_AEROWAY_LINE = "#C6BFAC"
    const val DAY_BUILDING = "#D8D2C2"
    const val DAY_BUILDING_OUTLINE = "#BDB5A2"
    const val DAY_BUILDING_3D = "#D0C9B7"
    const val DAY_RAIL = "#B8B1A0"
    const val DAY_RAIL_HATCH = "#C9C2B2"
    const val DAY_BOUNDARY = "#B0A896"
    const val DAY_LABEL = "#4A4F57"
    const val DAY_LABEL_ROAD = "#3A3F45"
    const val DAY_LABEL_WATER = "#5C7F94"
    const val DAY_LABEL_POI = "#6B7078"
    const val DAY_LABEL_HALO = "#FAF7EF"

    const val DAY_MOTORWAY = "#F2A100"
    const val DAY_MOTORWAY_CASING = "#B97E00"
    const val DAY_MOTORWAY_TUNNEL = "#D98F00"
    const val DAY_TRUNK = "#F7B23A"
    const val DAY_TRUNK_CASING = "#B97E00"
    const val DAY_TRUNK_TUNNEL = "#D98F00"
    const val DAY_SECONDARY = "#FFF4C9"
    const val DAY_SECONDARY_CASING = "#C6BFAC"
    const val DAY_SECONDARY_TUNNEL = "#E6DAB0"
    const val DAY_MINOR = "#FFFFFF"
    const val DAY_MINOR_CASING = "#C6BFAC"
    const val DAY_MINOR_TUNNEL = "#EDE9DF"
    const val DAY_SERVICE = "#FFFFFF"
    const val DAY_SERVICE_CASING = "#CFC8B8"
    const val DAY_SERVICE_TUNNEL = "#E3DDD0"
    const val DAY_PATH = "#B9B2A0"
    const val DAY_PATH_CASING = "#C6BFAC"

    const val DAY_ROUTE_CASING = "#FFFFFF"
    const val DAY_ROUTE = "#1E4FD8"
    const val DAY_ROUTE_ALT = "#93AAE8"
    const val DAY_TURN_ARROW = "#1E4FD8"
    const val DAY_TURN_ARROW_OUTLINE = "#FFFFFF"
    const val DAY_CURSOR_DISC = "#FFFFFF"
    const val DAY_CURSOR_RING = "#101418"
    const val DAY_CURSOR_ARROW = "#1E4FD8"
    const val DAY_CURSOR_WHISKER = "#101418"
    const val DAY_DESTINATION = "#1E4FD8"
    const val DAY_RADAR_FILL = "#101418"
    const val DAY_RADAR_GLYPH = "#FFD23F"
    const val DAY_ATTRIBUTION = "#5D646D"

    // --- Signage night (inverted ink) palette ------------------------------------------------
    const val NIGHT_BACKGROUND = "#0F1214"
    const val NIGHT_WATER = "#14202B"
    const val NIGHT_WATERWAY = "#1B2C3A"
    const val NIGHT_PARK = "#131C15"
    const val NIGHT_PARK_OUTLINE = "#1E2A1F"
    const val NIGHT_WOOD = "#14201A"
    const val NIGHT_GRASS = "#151F18"
    const val NIGHT_RESIDENTIAL = "#131619"
    const val NIGHT_LANDUSE_OTHER = "#16191D"
    const val NIGHT_AEROWAY_FILL = "#15181C"
    const val NIGHT_AEROWAY_LINE = "#242A30"
    const val NIGHT_BUILDING = "#1E2328"
    const val NIGHT_BUILDING_OUTLINE = "#2C3339"
    const val NIGHT_BUILDING_3D = "#22282E"
    const val NIGHT_RAIL = "#3A4148"
    const val NIGHT_RAIL_HATCH = "#2A3036"
    const val NIGHT_BOUNDARY = "#2A3036"
    const val NIGHT_LABEL = "#F2ECDD"
    const val NIGHT_LABEL_ROAD = "#FFFFFF"
    const val NIGHT_LABEL_WATER = "#7FA6D9"
    const val NIGHT_LABEL_POI = "#B9AF9C"
    const val NIGHT_LABEL_HALO = "#0F1214"

    const val NIGHT_MOTORWAY = "#FF9F1C"
    const val NIGHT_MOTORWAY_CASING = "#4A2A00"
    const val NIGHT_MOTORWAY_TUNNEL = "#D9871A"
    const val NIGHT_TRUNK = "#FFB84D"
    const val NIGHT_TRUNK_CASING = "#4A3200"
    const val NIGHT_TRUNK_TUNNEL = "#D99F3E"
    const val NIGHT_SECONDARY = "#F2D675"
    const val NIGHT_SECONDARY_CASING = "#3F3A1A"
    const val NIGHT_SECONDARY_TUNNEL = "#C9B15E"
    const val NIGHT_MINOR = "#EDE6D6"
    const val NIGHT_MINOR_CASING = "#0B0D0F"
    const val NIGHT_MINOR_TUNNEL = "#A79E8C"
    const val NIGHT_SERVICE = "#A79E8C"
    const val NIGHT_SERVICE_CASING = "#0B0D0F"
    const val NIGHT_SERVICE_TUNNEL = "#7C7466"
    const val NIGHT_PATH = "#8C8577"

    const val NIGHT_ROUTE_CASING = "#0B0D0F"
    const val NIGHT_ROUTE = "#6E9BFF"
    const val NIGHT_ROUTE_ALT = "#33509F"
    const val NIGHT_TURN_ARROW = "#6E9BFF"
    const val NIGHT_TURN_ARROW_OUTLINE = "#0B0D0F"
    const val NIGHT_CURSOR_DISC = "#F2ECDD"
    const val NIGHT_CURSOR_RING = "#0B0D0F"
    const val NIGHT_CURSOR_ARROW = "#1E4FD8"
    const val NIGHT_CURSOR_WHISKER = "#0B0D0F"
    const val NIGHT_DESTINATION = "#6E9BFF"
    const val NIGHT_RADAR_FILL = "#101418"
    const val NIGHT_RADAR_GLYPH = "#F2ECDD"
    const val NIGHT_ATTRIBUTION = "#B9AF9C"

    /** Everything the style transform needs for one mode. */
    private data class Palette(
        val background: String,
        val water: String,
        val waterway: String,
        val park: String,
        val parkOutline: String,
        val wood: String,
        val grass: String,
        val residential: String,
        val landuseOther: String,
        val aerowayFill: String,
        val aerowayLine: String,
        val building: String,
        val buildingOutline: String,
        val building3d: String,
        val rail: String,
        val railHatch: String,
        val boundary: String,
        val label: String,
        val labelRoad: String,
        val labelWater: String,
        val labelPoi: String,
        val labelHalo: String,
        val motorway: String,
        val motorwayCasing: String,
        val motorwayTunnel: String,
        val trunk: String,
        val trunkCasing: String,
        val trunkTunnel: String,
        val secondary: String,
        val secondaryCasing: String,
        val secondaryTunnel: String,
        val minor: String,
        val minorCasing: String,
        val minorTunnel: String,
        val service: String,
        val serviceCasing: String,
        val serviceTunnel: String,
        val path: String,
        val pathCasing: String
    )

    private val DAY = Palette(
        background = DAY_BACKGROUND,
        water = DAY_WATER,
        waterway = DAY_WATERWAY,
        park = DAY_PARK,
        parkOutline = DAY_PARK_OUTLINE,
        wood = DAY_WOOD,
        grass = DAY_GRASS,
        residential = DAY_RESIDENTIAL,
        landuseOther = DAY_LANDUSE_OTHER,
        aerowayFill = DAY_AEROWAY_FILL,
        aerowayLine = DAY_AEROWAY_LINE,
        building = DAY_BUILDING,
        buildingOutline = DAY_BUILDING_OUTLINE,
        building3d = DAY_BUILDING_3D,
        rail = DAY_RAIL,
        railHatch = DAY_RAIL_HATCH,
        boundary = DAY_BOUNDARY,
        label = DAY_LABEL,
        labelRoad = DAY_LABEL_ROAD,
        labelWater = DAY_LABEL_WATER,
        labelPoi = DAY_LABEL_POI,
        labelHalo = DAY_LABEL_HALO,
        motorway = DAY_MOTORWAY,
        motorwayCasing = DAY_MOTORWAY_CASING,
        motorwayTunnel = DAY_MOTORWAY_TUNNEL,
        trunk = DAY_TRUNK,
        trunkCasing = DAY_TRUNK_CASING,
        trunkTunnel = DAY_TRUNK_TUNNEL,
        secondary = DAY_SECONDARY,
        secondaryCasing = DAY_SECONDARY_CASING,
        secondaryTunnel = DAY_SECONDARY_TUNNEL,
        minor = DAY_MINOR,
        minorCasing = DAY_MINOR_CASING,
        minorTunnel = DAY_MINOR_TUNNEL,
        service = DAY_SERVICE,
        serviceCasing = DAY_SERVICE_CASING,
        serviceTunnel = DAY_SERVICE_TUNNEL,
        path = DAY_PATH,
        pathCasing = DAY_PATH_CASING
    )

    private val NIGHT = Palette(
        background = NIGHT_BACKGROUND,
        water = NIGHT_WATER,
        waterway = NIGHT_WATERWAY,
        park = NIGHT_PARK,
        parkOutline = NIGHT_PARK_OUTLINE,
        wood = NIGHT_WOOD,
        grass = NIGHT_GRASS,
        residential = NIGHT_RESIDENTIAL,
        landuseOther = NIGHT_LANDUSE_OTHER,
        aerowayFill = NIGHT_AEROWAY_FILL,
        aerowayLine = NIGHT_AEROWAY_LINE,
        building = NIGHT_BUILDING,
        buildingOutline = NIGHT_BUILDING_OUTLINE,
        building3d = NIGHT_BUILDING_3D,
        rail = NIGHT_RAIL,
        railHatch = NIGHT_RAIL_HATCH,
        boundary = NIGHT_BOUNDARY,
        label = NIGHT_LABEL,
        labelRoad = NIGHT_LABEL_ROAD,
        labelWater = NIGHT_LABEL_WATER,
        labelPoi = NIGHT_LABEL_POI,
        labelHalo = NIGHT_LABEL_HALO,
        motorway = NIGHT_MOTORWAY,
        motorwayCasing = NIGHT_MOTORWAY_CASING,
        motorwayTunnel = NIGHT_MOTORWAY_TUNNEL,
        trunk = NIGHT_TRUNK,
        trunkCasing = NIGHT_TRUNK_CASING,
        trunkTunnel = NIGHT_TRUNK_TUNNEL,
        secondary = NIGHT_SECONDARY,
        secondaryCasing = NIGHT_SECONDARY_CASING,
        secondaryTunnel = NIGHT_SECONDARY_TUNNEL,
        minor = NIGHT_MINOR,
        minorCasing = NIGHT_MINOR_CASING,
        minorTunnel = NIGHT_MINOR_TUNNEL,
        service = NIGHT_SERVICE,
        serviceCasing = NIGHT_SERVICE_CASING,
        serviceTunnel = NIGHT_SERVICE_TUNNEL,
        path = NIGHT_PATH,
        pathCasing = NIGHT_MINOR_CASING
    )

    /**
     * The Liberty layer ids whose paint/layout we hide in every mode. Only the light low-zoom
     * raster terrain is removed; the POI layers are kept and recoloured for the Signage base.
     */
    private val HIDDEN_LAYERS = setOf("natural_earth")

    /** Layers that must be drawn *below* the road network. */
    private val BUILDING_LAYERS = setOf("building", "building-3d")

    private fun isRoadNetworkLayer(id: String): Boolean =
        id.startsWith("road_") || id.startsWith("tunnel_") || id.startsWith("bridge_")

    /**
     * Builds the Signage style.
     *
     * @param sourceJson the Liberty style JSON.
     * @param buildings2d true → `building-3d` is hidden, buildings are flat footprints lifted to
     *   driving zooms; false → extruded buildings are kept (still drawn below the roads).
     * @param night true → the inverted-ink Signage night palette, false → the daylight paper map.
     * @return the transformed style JSON (returns [sourceJson] unchanged if it is not parseable).
     */
    fun buildSignageStyleJson(sourceJson: String, buildings2d: Boolean, night: Boolean): String {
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
        val palette = if (night) NIGHT else DAY

        if (id in HIDDEN_LAYERS) {
            hide(layer)
            return
        }
        if (id == "building-3d") {
            if (buildings2d) {
                hide(layer)
            } else {
                ensureVisible(layer)
                val paint = paint(layer)
                paint.put("fill-extrusion-color", palette.building3d)
                paint.put("fill-extrusion-opacity", 0.88)
            }
            return
        }

        when {
            id == "background" -> paint(layer).put("background-color", palette.background)
            id == "water" -> paint(layer).put("fill-color", palette.water)
            id.startsWith("waterway_") && type == "line" -> paint(layer).put("line-color", palette.waterway)
            id == "park" -> {
                paint(layer)
                    .put("fill-color", palette.park)
                    .put("fill-opacity", 0.9)
                    .put("fill-outline-color", palette.parkOutline)
            }
            id == "park_outline" -> paint(layer).put("line-color", palette.parkOutline)
            id == "landuse_residential" -> paint(layer).put("fill-color", palette.residential)
            id == "landcover_wood" -> paint(layer).put("fill-color", palette.wood)
            id == "landcover_grass" -> paint(layer).put("fill-color", palette.grass)
            id.startsWith("landcover_") || id.startsWith("landuse_") ->
                paint(layer).put("fill-color", palette.landuseOther)
            id == "aeroway_fill" -> paint(layer).put("fill-color", palette.aerowayFill)
            id.startsWith("aeroway_") -> paint(layer).put("line-color", palette.aerowayLine)
            id == "building" -> {
                paint(layer)
                    .put("fill-color", palette.building)
                    .put("fill-outline-color", palette.buildingOutline)
                // Liberty only shows flat footprints at z13–14 (the 3D extrusion takes over from
                // z14). In 2D mode the extrusion is hidden, so lift the maxzoom to keep the flat
                // footprints visible at every zoom a driver uses.
                if (buildings2d) layer.put("maxzoom", 24)
            }
            id.startsWith("road_major_rail") || id.startsWith("road_transit_rail") ||
                id.startsWith("tunnel_major_rail") || id.startsWith("tunnel_transit_rail") ||
                id.startsWith("bridge_major_rail") || id.startsWith("bridge_transit_rail") -> {
                val hatch = id.endsWith("_hatching")
                paint(layer).put("line-color", if (hatch) palette.railHatch else palette.rail)
            }
            id.startsWith("boundary_") -> paint(layer).put("line-color", palette.boundary)
            isRoadNetworkLayer(id) -> styleRoadLayer(layer, id, night)
            type == "symbol" -> restyleLabel(layer, id, night)
        }
    }

    private fun styleRoadLayer(layer: JSONObject, id: String, night: Boolean) {
        val baseId = baseRoadId(id) ?: return
        val casing = baseId.endsWith("_casing")
        val tunnel = id.startsWith("tunnel_")
        val color = roadColor(baseId.removeSuffix("_casing"), casing, tunnel, night) ?: return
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
    internal fun baseRoadId(id: String): String? = NightStyle.baseRoadId(id)

    /** Signage colour of a road tier (pass the tier id WITHOUT the `_casing` suffix). */
    internal fun roadColor(tierId: String, casing: Boolean, tunnel: Boolean, night: Boolean): String? {
        val palette = if (night) NIGHT else DAY
        return when (tierId) {
            "road_motorway", "road_motorway_link" -> when {
                casing -> palette.motorwayCasing
                tunnel -> palette.motorwayTunnel
                else -> palette.motorway
            }
            "road_trunk_primary" -> when {
                casing -> palette.trunkCasing
                tunnel -> palette.trunkTunnel
                else -> palette.trunk
            }
            "road_secondary_tertiary", "road_link" -> when {
                casing -> palette.secondaryCasing
                tunnel -> palette.secondaryTunnel
                else -> palette.secondary
            }
            "road_minor" -> when {
                casing -> palette.minorCasing
                tunnel -> palette.minorTunnel
                else -> palette.minor
            }
            "road_service_track" -> when {
                casing -> palette.serviceCasing
                tunnel -> palette.serviceTunnel
                else -> palette.service
            }
            "road_path_pedestrian" -> if (casing) palette.pathCasing else palette.path
            else -> null
        }
    }

    private fun restyleLabel(layer: JSONObject, id: String, night: Boolean) {
        val paint = layer.optJSONObject("paint") ?: return
        if (!paint.has("text-color") && !paint.has("text-halo-color")) return
        val palette = if (night) NIGHT else DAY
        val isRoadName = id.startsWith("highway-name")
        val color = when {
            id.startsWith("water_name") || id.startsWith("waterway_line") -> palette.labelWater
            isRoadName -> palette.labelRoad
            id.startsWith("poi") -> palette.labelPoi
            else -> palette.label
        }
        if (paint.has("text-color")) paint.put("text-color", color)
        paint.put("text-halo-color", palette.labelHalo)
        paint.put("text-halo-width", if (isRoadName) (if (night) 1.8 else 1.6) else 1.3)
        paint.put("text-halo-blur", 0.4)
        if (id.startsWith("poi") && paint.has("icon-color")) {
            paint.put("icon-color", palette.labelPoi)
            paint.put("icon-halo-color", palette.labelHalo)
        }
    }

    // --- overlay colours read by RadarWayMapController ---------------------------------------

    /** Casing colour of the main route (the halo painted under the route line). */
    fun routeCasingColor(night: Boolean): String = if (night) NIGHT_ROUTE_CASING else DAY_ROUTE_CASING

    /** Main route line colour. */
    fun routeColor(night: Boolean): String = if (night) NIGHT_ROUTE else DAY_ROUTE

    /** Dimmed alternative-route line colour. */
    fun alternativeRouteColor(night: Boolean): String = if (night) NIGHT_ROUTE_ALT else DAY_ROUTE_ALT

    /** On-road turn arrow fill colour. */
    fun turnArrowFillColor(night: Boolean): String = if (night) NIGHT_TURN_ARROW else DAY_TURN_ARROW

    /** On-road turn arrow outline colour. */
    fun turnArrowOutlineColor(night: Boolean): String =
        if (night) NIGHT_TURN_ARROW_OUTLINE else DAY_TURN_ARROW_OUTLINE

    /** Driver heading whisker colour. */
    fun cursorWhiskerColor(night: Boolean): String =
        if (night) NIGHT_CURSOR_WHISKER else DAY_CURSOR_WHISKER

    /** MapLibre attribution tint colour (ARGB) for the current mode. */
    fun attributionTintColor(night: Boolean): Int =
        hexToArgb(if (night) NIGHT_ATTRIBUTION else DAY_ATTRIBUTION)

    /** Parses `#RRGGBB` (or `#AARRGGBB`) into an opaque ARGB int; falls back to opaque black. */
    internal fun hexToArgb(hex: String): Int {
        val cleaned = hex.removePrefix("#")
        val parsed = cleaned.toLongOrNull(16) ?: return 0xFF000000.toInt()
        return when (cleaned.length) {
            6 -> (0xFF000000L or parsed).toInt()
            8 -> parsed.toInt()
            else -> 0xFF000000.toInt()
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
