package com.radarway.app.map

import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory

/**
 * Colours used by [applyRoadStrengthening]. ARGB ints, as accepted by `PropertyFactory.*(int)`.
 *
 * The palette is deliberately high-contrast on the Liberty base map: the whole point of RadarWay is
 * that roads stay clearly readable while driving, so every road tier gets its own hue, casings are
 * much darker than the fill, and nothing is left semi-transparent.
 */
object RoadColors {
    const val BACKGROUND: Int = 0xFFF2EFE9.toInt()

    /** Motorways and their ramps: vivid orange, the strongest tier. */
    const val MOTORWAY: Int = 0xFFFF8A00.toInt()
    const val MOTORWAY_CASING: Int = 0xFF7A3E00.toInt()

    /** Trunk roads, primary roads: amber. */
    const val TRUNK: Int = 0xFFFFB300.toInt()
    const val TRUNK_CASING: Int = 0xFF8A5A00.toInt()

    /** Secondary and tertiary roads, plus non-motorway links: pale yellow. */
    const val SECONDARY: Int = 0xFFFFE066.toInt()
    const val SECONDARY_CASING: Int = 0xFF9A7F3C.toInt()

    /** Minor / residential roads: white. */
    const val MINOR: Int = 0xFFFFFFFF.toInt()
    const val MINOR_CASING: Int = 0xFF8A8A8A.toInt()

    /** Service roads and tracks: slightly warm white, grey casing. */
    const val SERVICE: Int = 0xFFFFFDF7.toInt()
    const val SERVICE_CASING: Int = 0xFF9A9A9A.toInt()

    /** Foot paths and pedestrian ways: warm beige. */
    const val PATH: Int = 0xFFC9A27E.toInt()
}

/**
 * Declarative description of one Liberty road layer: the id used by the OpenFreeMap Liberty style,
 * the zoom → width stops we replace it with, and the colour it is painted in.
 *
 * Widths are in style pixels (MapLibre `line-width`), so they are resolution independent.
 * Stops are strictly ascending in zoom, widths are non-decreasing, and for every casing layer the
 * width is strictly larger than the inner layer it sits under (see `RoadStyleSpecTest`).
 */
data class RoadLayerSpec(
    val id: String,
    val stops: List<Pair<Double, Float>>,
    val color: Int,
    val casing: Boolean = false,
    val cap: String = Property.LINE_CAP_BUTT,
    val join: String = Property.LINE_JOIN_ROUND,
    val opacity: Float = 1f
) {
    /** The `interpolate(linear, zoom, stop…, stop…)` expression for [stops]. */
    fun widthExpression(): Expression {
        if (stops.isEmpty()) return Expression.literal(1f)
        val first = stops.first()
        if (stops.size == 1) return Expression.literal(first.second)
        val pairs = stops.map { (z, w) -> Expression.stop(z, w) }
        return Expression.interpolate(Expression.linear(), Expression.zoom(), *pairs.toTypedArray())
    }

    /** Linear interpolation of the width at [zoom], clamped to the first/last stop. */
    fun widthAt(zoom: Double): Float {
        if (stops.isEmpty()) return 0f
        if (zoom <= stops.first().first) return stops.first().second
        if (zoom >= stops.last().first) return stops.last().second
        for (i in 1 until stops.size) {
            val (z0, w0) = stops[i - 1]
            val (z1, w1) = stops[i]
            if (zoom <= z1) {
                val t = ((zoom - z0) / (z1 - z0)).coerceIn(0.0, 1.0)
                return (w0 + (w1 - w0) * t).toFloat()
            }
        }
        return stops.last().second
    }
}

/**
 * The road strengthening pass applied to the Liberty style right after it loads.
 *
 * Liberty paints roads as thin, low-contrast lines (motorway width 1 at z7, minor roads 2.5 at z14)
 * which is fine for a street-map aesthetic but hides the road you are steering along. We keep
 * Liberty's geometry, labels, land cover and water untouched and only:
 *  - recolour the background slightly warmer so casings pop,
 *  - make each road tier brighter and ~2× wider at every zoom, with a solid opaque casing,
 *  - keep all widths zoom-interpolated so the map still looks sane at low zoom.
 *
 * Every mutation is guarded by `style.getLayer(id)`, so an upstream Liberty change (a renamed layer)
 * degrades to "that one tier keeps its base styling" instead of crashing.
 *
 * Must be called on the main thread with a loaded style.
 */
fun applyRoadStrengthening(style: Style): Int {
    strengthenBackground(style)
    var applied = 0
    for (spec in ROAD_LAYER_SPECS) {
        val layer: Layer = style.getLayer(spec.id) ?: continue
        layer.setProperties(
            PropertyFactory.lineColor(spec.color),
            PropertyFactory.lineWidth(spec.widthExpression()),
            PropertyFactory.lineOpacity(spec.opacity),
            PropertyFactory.lineCap(spec.cap),
            PropertyFactory.lineJoin(spec.join)
        )
        applied++
    }
    return applied
}

/** Background layer of the Liberty style: warm off-white so the dark casings stand out. */
private fun strengthenBackground(style: Style) {
    val background = style.getLayer("background") ?: return
    background.setProperties(PropertyFactory.backgroundColor(RoadColors.BACKGROUND))
}

/** Human readable dump of the road spec table, handy when debugging the style at runtime. */
fun roadStyleSummary(): String = buildString {
    for (spec in ROAD_LAYER_SPECS) {
        append(spec.id)
        append(spec.casing.takeIf { it }?.let { " (casing)" } ?: "")
        append(" #").append(Integer.toHexString(spec.color))
        append(" stops=").append(spec.stops.joinToString(",") { (z, w) -> "$z:$w" })
        append('\n')
    }
}

/**
 * Every Liberty road layer id we strengthen, with its new widths.
 *
 * Zoom grids: inner/casing pairs share the same zoom stops (so the casing is wider than its inner
 * line at every zoom, not only at the stops).
 */
val ROAD_LAYER_SPECS: List<RoadLayerSpec> = listOf(
    // --- motorways -------------------------------------------------------------------------
    RoadLayerSpec(
        id = "road_motorway_casing",
        stops = listOf(
            5.0 to 0.8f, 6.0 to 2.0f, 8.0 to 6.4f, 10.0 to 10.0f, 12.0 to 15.0f,
            14.0 to 20.0f, 16.0 to 28.0f, 18.0 to 38.0f, 20.0 to 52.0f
        ),
        color = RoadColors.MOTORWAY_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_motorway",
        stops = listOf(
            5.0 to 0.0f, 6.0 to 1.0f, 8.0 to 4.0f, 10.0 to 6.5f, 12.0 to 10.0f,
            14.0 to 14.0f, 16.0 to 21.0f, 18.0 to 30.0f, 20.0 to 42.0f
        ),
        color = RoadColors.MOTORWAY
    ),
    RoadLayerSpec(
        id = "road_motorway_link_casing",
        stops = listOf(
            12.0 to 1.2f, 13.0 to 3.6f, 14.0 to 5.6f, 15.0 to 7.6f,
            16.0 to 9.8f, 18.0 to 16.0f, 20.0 to 24.0f
        ),
        color = RoadColors.MOTORWAY_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_motorway_link",
        stops = listOf(
            12.0 to 0.0f, 13.0 to 1.6f, 14.0 to 3.0f, 15.0 to 4.4f,
            16.0 to 6.0f, 18.0 to 11.0f, 20.0 to 18.0f
        ),
        color = RoadColors.MOTORWAY
    ),

    // --- trunk / primary -------------------------------------------------------------------
    RoadLayerSpec(
        id = "road_trunk_primary_casing",
        stops = listOf(
            5.0 to 0.8f, 6.0 to 1.6f, 7.0 to 3.6f, 8.0 to 5.6f, 10.0 to 8.6f, 12.0 to 12.6f,
            14.0 to 17.2f, 16.0 to 24.6f, 18.0 to 34.0f, 20.0 to 48.0f
        ),
        color = RoadColors.TRUNK_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_trunk_primary",
        stops = listOf(
            5.0 to 0.0f, 6.0 to 0.6f, 7.0 to 2.2f, 8.0 to 3.4f, 10.0 to 5.4f, 12.0 to 8.4f,
            14.0 to 12.0f, 16.0 to 18.0f, 18.0 to 26.0f, 20.0 to 38.0f
        ),
        color = RoadColors.TRUNK
    ),

    // --- secondary / tertiary --------------------------------------------------------------
    RoadLayerSpec(
        id = "road_secondary_tertiary_casing",
        stops = listOf(
            6.0 to 0.8f, 7.0 to 1.6f, 8.0 to 2.8f, 10.0 to 5.0f, 12.0 to 8.4f,
            14.0 to 12.2f, 16.0 to 18.4f, 18.0 to 26.4f, 20.0 to 38.0f
        ),
        color = RoadColors.SECONDARY_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_secondary_tertiary",
        stops = listOf(
            6.0 to 0.0f, 7.0 to 0.6f, 8.0 to 1.4f, 10.0 to 3.0f, 12.0 to 5.4f,
            14.0 to 8.4f, 16.0 to 13.5f, 18.0 to 20.0f, 20.0 to 30.0f
        ),
        color = RoadColors.SECONDARY
    ),

    // --- links (non-motorway ramps) ----------------------------------------------------------
    RoadLayerSpec(
        id = "road_link_casing",
        stops = listOf(
            13.0 to 1.2f, 14.0 to 4.6f, 15.0 to 6.6f, 16.0 to 9.0f, 18.0 to 15.0f, 20.0 to 22.0f
        ),
        color = RoadColors.SECONDARY_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_link",
        stops = listOf(
            13.0 to 0.0f, 14.0 to 2.4f, 15.0 to 3.8f, 16.0 to 5.6f, 18.0 to 10.0f, 20.0 to 16.0f
        ),
        color = RoadColors.SECONDARY
    ),

    // --- minor / residential -----------------------------------------------------------------
    RoadLayerSpec(
        id = "road_minor_casing",
        stops = listOf(
            12.0 to 0.0f, 13.5 to 1.2f, 14.0 to 4.8f, 15.0 to 7.4f, 16.0 to 10.4f,
            18.0 to 18.6f, 20.0 to 32.0f
        ),
        color = RoadColors.MINOR_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_minor",
        stops = listOf(
            13.5 to 0.0f, 14.0 to 2.6f, 15.0 to 4.6f, 16.0 to 7.2f,
            18.0 to 14.0f, 20.0 to 26.0f
        ),
        color = RoadColors.MINOR
    ),

    // --- service roads / tracks --------------------------------------------------------------
    RoadLayerSpec(
        id = "road_service_track_casing",
        stops = listOf(
            14.0 to 0.0f, 15.0 to 0.8f, 15.5 to 2.4f, 16.0 to 4.2f, 17.0 to 6.4f,
            18.0 to 9.0f, 20.0 to 17.0f
        ),
        color = RoadColors.SERVICE_CASING,
        casing = true
    ),
    RoadLayerSpec(
        id = "road_service_track",
        stops = listOf(
            15.0 to 0.0f, 15.5 to 1.0f, 16.0 to 2.4f, 17.0 to 4.0f, 18.0 to 6.0f, 20.0 to 12.0f
        ),
        color = RoadColors.SERVICE
    ),

    // --- paths / pedestrian ------------------------------------------------------------------
    RoadLayerSpec(
        id = "road_path_pedestrian",
        stops = listOf(
            14.0 to 0.6f, 15.0 to 1.2f, 16.0 to 2.0f, 18.0 to 4.0f, 20.0 to 8.0f
        ),
        color = RoadColors.PATH,
        casing = true,
        cap = Property.LINE_CAP_BUTT,
        join = Property.LINE_JOIN_ROUND,
        opacity = 0.9f
    )
)

/** Look-up used by the spec test: the inner layer that a casing sits under, if any. */
internal fun innerLayerIdForCasing(casingId: String): String? = when {
    casingId.endsWith("_casing") -> casingId.removeSuffix("_casing")
    else -> null
}
