package com.radarway.app.map

import android.view.Gravity
import com.radarway.app.core.AppSettings
import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.Radar
import com.radarway.app.core.SabreAlert
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource

/**
 * Owns everything that touches the MapLibre map: the style (built from the bundled Liberty asset
 * by [SignageStyle]), the marker images, the GeoJSON sources/layers and the camera.
 *
 * Layer order, bottom to top: proximity rings (fill, line), alternative routes, route casing,
 * route, destination pin, manoeuvre arrow, driver heading whisker, fuel price plates, alert
 * markers, radar badges, driver cursor. Every RadarWay layer is appended on top of the whole base
 * style
 * (`style.addLayer`), so nothing
 * in the base map — in particular buildings and labels — can draw over the roads' markers, the
 * cursor or the route. Buildings themselves are moved below the roads by [SignageStyle].
 *
 * Threading: every public method must be called on the main thread. The class never blocks.
 */
class RadarWayMapController {

    companion object {
        const val SOURCE_RINGS = "rw-rings-src"
        const val SOURCE_ROUTE = "rw-route-src"
        const val SOURCE_ROUTE_ALT = "rw-route-alt-src"
        const val SOURCE_DEST = "rw-dest-src"
        const val SOURCE_ALERTS = "rw-alerts-src"
        const val SOURCE_ZONES = "rw-zones-src"
        const val SOURCE_RADARS = "rw-radars-src"
        const val SOURCE_CURSOR = "rw-cursor-src"
        const val SOURCE_LINE = "rw-driver-line-src"
        const val SOURCE_MANEUVER = "rw-maneuver-src"
        const val SOURCE_FUEL = "rw_fuel_src"

        const val LAYER_RINGS_FILL = "rw-rings-fill"
        const val LAYER_RINGS_LINE = "rw-rings"
        const val LAYER_ZONES_LINE = "rw-zones-line"
        /** Control-zone band colour: deep violet by day, light violet on the night style. */
        const val ZONE_COLOR_DAY: Int = 0xFF8B3FD9.toInt()
        const val ZONE_COLOR_NIGHT: Int = 0xFFC084FC.toInt()
        const val SOURCE_TRAFFIC = "rw-traffic-src"
        const val LAYER_TRAFFIC = "rw-traffic"
        const val LAYER_ROUTE_ALT = "rw-route-alt"
        const val LAYER_ROUTE_CASING = "rw-route-casing"
        const val LAYER_ROUTE = "rw-route"
        const val LAYER_DEST = "rw-dest"
        const val LAYER_MANEUVER = "rw-maneuver"
    const val LAYER_MANEUVER_OUTLINE = "rw-maneuver-outline"
        const val LAYER_LINE = "rw-driver-line"
        const val LAYER_FUEL = "rw_fuel"
        /** Constant icon scale of the fuel price plates: big enough to read at a glance while driving. */
        private const val FUEL_ICON_SIZE = 0.8f
        const val LAYER_ALERTS = "rw-alerts"
        const val LAYER_RADARS = "rw-radars"
        const val LAYER_CURSOR = "rw-cursor"

        /** France-wide default view, used until the first GPS fix arrives. */
        const val DEFAULT_LAT = 46.6
        const val DEFAULT_LON = 2.4
        const val DEFAULT_ZOOM = 5.2

        /** Zoom used when the camera first locks onto the driver. */
        const val DRIVER_ZOOM = 15.5
        /** Zoom used while navigating. */
        const val NAVIGATION_ZOOM = 16.5

        const val MIN_ZOOM = 2.5
        const val MAX_ZOOM = 20.0

        /** Ring radius change (metres) below which the ring polygons are not rebuilt. */
        const val RING_REBUILD_METERS = 1.5

        /**
         * Fraction of the remaining angle the camera closes per frame toward the heading (about
         * 0.18 at 30 Hz ≈ 180 ms lag): the map follows the arrow without being glued to it.
         */
        const val BEARING_FOLLOW_ALPHA = 0.18
    }

    private var map: MapLibreMap? = null
    private var libertyJson: String = ""
    private var buildings2dApplied: Boolean = true
    private var nightApplied: Boolean = true
    private var styleReady = false
    private var centeredOnDriver = false
    private var navigationBearing = false

    private var lastRingsJson: String? = null
    private var lastRouteJson: String? = null
    private var lastRouteAltJson: String? = null
    private var lastDestJson: String? = null
    private var lastAlertsJson: String? = null
    private var lastZonesJson: String? = null
    private var lastTrafficJson: String? = null
    private var lastRadarsJson: String? = null
    private var lastCursorJson: String? = null
    private var lastLineJson: String? = null
    private var lastManeuverJson: String? = null
    private var lastFuelJson: String? = null
    private var lastRingCenter: LatLon? = null
    private var lastRingSignature: String = ""

    /**
     * Fuel price plate image ids already added to the current style, and the icon specs last
     * requested through [showFuelPrices]. The set is cleared whenever a new style is applied so
     * the plates are re-registered with the current day/night palette.
     */
    private val registeredFuelIcons = HashSet<String>()
    private var lastFuelSpecs: Map<String, Pair<String, String>> = emptyMap()

    /** True when the map is attached. */
    val isAttached: Boolean get() = map != null

    /** True once the style finished loading and the RadarWay sources/layers exist. */
    val isStyleReady: Boolean get() = styleReady

    /**
     * True while the user has panned away from the driver and the camera should not snap back.
     * Cleared by [recenter] or by toggling follow-driver off and on again.
     */
    var userPanned: Boolean = false
        private set

    /**
     * One alternative route drawn under the main one.
     *
     * Also a read-only view of [geometry] (`List<LatLon>`): Kotlin/JVM erases both
     * `List<List<LatLon>>` and `List<AltRoute>` to `List`, so the two [showRoute] overloads would
     * otherwise share one JVM signature (`@JvmName` keeps them apart), and delegating to
     * [geometry] makes the [AltRoute] overload strictly more specific so existing
     * `showRoute(geometry, emptyList(), destination)` call sites keep compiling unchanged.
     */
    data class AltRoute(
        val id: String,
        val geometry: List<LatLon>
    ) : List<LatLon> by geometry

    /** Invoked with the [AltRoute.id] when the user taps an alternative line on the map. */
    var onAlternativeTap: ((String) -> Unit)? = null

    /** Invoked with the alert dedupe key (`properties.id`) when the user taps an alert/radar marker. */
    var onAlertTap: ((String) -> Unit)? = null

    /**
     * Screen density (dp → px factor), used to size the on-road turn arrow so its stroke is
     * exactly as wide as the route line it is painted over (route width is in dp, icon bitmaps
     * are drawn in pixels × iconSize). Defaults to a typical 2.625 until [attach] supplies it.
     */
    private var screenDensity: Float = 2.625f

    // -----------------------------------------------------------------------------------------
    // Attach / style
    // -----------------------------------------------------------------------------------------

    /**
     * Attaches the map and loads RadarWay's Signage style built from [libertyStyleJson] (the
     * bundled OpenFreeMap Liberty style JSON): the Signage night variant when [night] is true, the
     * daylight paper variant otherwise.
     *
     * @param buildings2d initial value of the "2D buildings" setting.
     * @param night initial value of the night/day setting (resolved from [AppSettings.themeMode]).
     */
    fun attach(
        mapLibreMap: MapLibreMap,
        libertyStyleJson: String,
        buildings2d: Boolean,
        night: Boolean = true,
        density: Float = 0f
    ) {
        if (map != null) return
        if (density.isFinite() && density > 0f) screenDensity = density.coerceIn(1f, 5f)
        map = mapLibreMap
        libertyJson = libertyStyleJson
        configureUi(mapLibreMap)
        mapLibreMap.addOnCameraMoveStartedListener { reason ->
            // REASON_API_GESTURE: the user dragged/pinched the map. Developer animations
            // (our own follow/recenter calls) must never latch the "user panned" flag.
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) {
                userPanned = true
            }
        }
        mapLibreMap.addOnMapClickListener { latLng -> onMapTapped(latLng) }
        applyStyle(mapLibreMap, buildings2d, night)
    }

    /**
     * Tap handler: an alternative-route line first (see [onAlternativeLineTapped]), then an
     * alert/radar marker under [latLng] — its `properties.id` (alert dedupe key) is forwarded to
     * [onAlertTap]. Returns true only when something was hit so the map keeps its default click
     * handling otherwise.
     */
    private fun onMapTapped(latLng: LatLng): Boolean {
        if (onAlternativeLineTapped(latLng)) return true
        val currentMap = map ?: return false
        return try {
            val point = currentMap.projection.toScreenLocation(latLng)
            val features = currentMap.queryRenderedFeatures(point, LAYER_ALERTS, LAYER_RADARS)
            val id = features?.firstOrNull()?.getStringProperty("id")
            if (id.isNullOrEmpty()) {
                false
            } else {
                onAlertTap?.invoke(id)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Tap handler: hits the alternative-route line under [latLng] (if any) and forwards its
     * `properties.id` to [onAlternativeTap]. Returns true only when an alternative was hit so the
     * map keeps its default click handling otherwise.
     */
    private fun onAlternativeLineTapped(latLng: LatLng): Boolean {
        val currentMap = map ?: return false
        return try {
            val point = currentMap.projection.toScreenLocation(latLng)
            val features = currentMap.queryRenderedFeatures(point, LAYER_ROUTE_ALT)
            val id = features?.firstOrNull()?.getStringProperty("id")
            if (id.isNullOrEmpty()) {
                false
            } else {
                onAlternativeTap?.invoke(id)
                true
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Switches between 2D footprints and 3D extrusions. Rebuilds and reapplies the style only when
     * the value actually changed; all data pushed so far is replayed once the new style is ready.
     */
    fun setBuildings2d(buildings2d: Boolean) {
        if (buildings2d == buildings2dApplied) return
        val currentMap = map ?: run {
            buildings2dApplied = buildings2d
            return
        }
        applyStyle(currentMap, buildings2d, nightApplied)
    }

    /**
     * Switches between the Signage night variant and the Signage daylight style. Rebuilds and
     * reapplies the style only when the value actually changed; all data pushed so far is replayed
     * once the new style is ready. Safe to call before [attach] (the value is kept for it).
     */
    fun setNightMode(night: Boolean) {
        if (night == nightApplied) return
        nightApplied = night
        val currentMap = map ?: return
        applyStyle(currentMap, buildings2dApplied, night)
    }

    private fun applyStyle(mapLibreMap: MapLibreMap, buildings2d: Boolean, night: Boolean) {
        buildings2dApplied = buildings2d
        nightApplied = night
        styleReady = false
        registeredFuelIcons.clear()
        val json = try {
            SignageStyle.buildSignageStyleJson(libertyJson, buildings2d, night)
        } catch (_: Throwable) {
            libertyJson
        }
        if (json.isBlank()) return
        try {
            mapLibreMap.uiSettings.setAttributionTintColor(SignageStyle.attributionTintColor(night))
        } catch (_: Throwable) {
        }
        try {
            mapLibreMap.setStyle(Style.Builder().fromJson(json)) { loaded -> onStyleLoaded(loaded) }
        } catch (_: Throwable) {
            // A style that cannot be applied leaves the map blank; the UI keeps working.
        }
    }

    private fun configureUi(map: MapLibreMap) {
        map.setMinZoomPreference(MIN_ZOOM)
        map.setMaxZoomPreference(MAX_ZOOM)
        map.cameraPosition = CameraPosition.Builder()
            .target(LatLng(DEFAULT_LAT, DEFAULT_LON))
            .zoom(DEFAULT_ZOOM)
            .bearing(0.0)
            .tilt(0.0)
            .build()
        val ui = map.uiSettings
        // No MapLibre compass: the HUD owns the top corners, and the only camera rotation happens
        // while navigating (bearing-up), where the Stop action resets north-up.
        ui.setCompassEnabled(false)
        // Our own attribution strip at the bottom of the HUD carries the OSM / OpenFreeMap /
        // data.gouv.fr credits, so MapLibre's floating (i) widget is disabled to stop it
        // overlapping the strip.
        ui.setAttributionEnabled(false)
        ui.setAttributionGravity(Gravity.BOTTOM or Gravity.START)
        ui.setAttributionMargins(24, 24, 24, 24)
        ui.setAttributionTintColor(SignageStyle.attributionTintColor(nightApplied))
        ui.setLogoEnabled(false)
        ui.setRotateGesturesEnabled(true)
        ui.setTiltGesturesEnabled(true)
        ui.setZoomGesturesEnabled(true)
        ui.setDoubleTapGesturesEnabled(true)
        ui.setQuickZoomGesturesEnabled(true)
        ui.setScrollGesturesEnabled(true)
        ui.setHorizontalScrollGesturesEnabled(true)
        ui.setZoomRate(1.0f)
    }

    private fun onStyleLoaded(loaded: Style) {
        // Register every marker bitmap before any layer references it.
        try {
            MapSymbols.registerMarkerImages(loaded, nightApplied)
        } catch (_: Throwable) {
        }
        // Re-register the runtime fuel price plates for this style's day/night palette, before the
        // fuel JSON replay below references their icon ids.
        registeredFuelIcons.clear()
        registerFuelIcons(lastFuelSpecs, loaded)
        installSources(loaded)
        installLayers(loaded)
        styleReady = true
        // Replay everything that was pushed before the style finished loading.
        lastRingsJson?.let { setJson(SOURCE_RINGS, it) }
        lastRouteAltJson?.let { setJson(SOURCE_ROUTE_ALT, it) }
        lastRouteJson?.let { setJson(SOURCE_ROUTE, it) }
        lastDestJson?.let { setJson(SOURCE_DEST, it) }
        lastManeuverJson?.let { setJson(SOURCE_MANEUVER, it) }
        lastLineJson?.let { setJson(SOURCE_LINE, it) }
        lastFuelJson?.let { setJson(SOURCE_FUEL, it) }
        lastZonesJson?.let { setJson(SOURCE_ZONES, it) }
        lastTrafficJson?.let { setJson(SOURCE_TRAFFIC, it) }
        lastAlertsJson?.let { setJson(SOURCE_ALERTS, it) }
        lastRadarsJson?.let { setJson(SOURCE_RADARS, it) }
        lastCursorJson?.let { setJson(SOURCE_CURSOR, it) }
    }

    private fun installSources(style: Style) {
        for (id in listOf(
            SOURCE_RINGS, SOURCE_ROUTE_ALT, SOURCE_ROUTE, SOURCE_DEST,
            SOURCE_MANEUVER, SOURCE_LINE, SOURCE_FUEL, SOURCE_ZONES, SOURCE_TRAFFIC, SOURCE_ALERTS, SOURCE_RADARS, SOURCE_CURSOR
        )) {
            if (style.getSource(id) != null) continue
            try {
                style.addSource(GeoJsonSource(id, emptyFeatureCollection()))
            } catch (_: Throwable) {
            }
        }
    }

    /** Appends every RadarWay layer on top of the base style (see the class KDoc for the order). */
    private fun installLayers(style: Style) {
        val night = nightApplied
        // Traffic density colours (shared TomTom flow sheet): road bands right above the base map
        // roads and BELOW its labels, the route and every marker (see [addLayerBelowLabels]).
        addLayerBelowLabels(style, LAYER_TRAFFIC) {
            LineLayer(LAYER_TRAFFIC, SOURCE_TRAFFIC).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.lineWidth(zoomWidth(10.0, 3.5f, 14.0, 6.0f, 17.0, 8.5f)),
                PropertyFactory.lineOpacity(if (night) 0.85f else 0.9f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        // Legal edition generic "Zone de contrôle" road sections: one translucent purple band along
        // the zone's section, above the traffic colours and below the labels, the route and the
        // markers. Purple keeps it clearly apart from the road fill, the traffic colours and the
        // blue route (an amber band read as a road colour).
        val zoneColor = if (night) ZONE_COLOR_NIGHT else ZONE_COLOR_DAY
        addLayerBelowLabels(style, LAYER_ZONES_LINE) {
            LineLayer(LAYER_ZONES_LINE, SOURCE_ZONES).withProperties(
                PropertyFactory.lineColor(zoneColor),
                PropertyFactory.lineWidth(zoomWidth(10.0, 5.0f, 14.0, 8.0f, 17.0, 11.0f)),
                PropertyFactory.lineOpacity(if (night) 0.5f else 0.55f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        addLayer(style, LAYER_RINGS_FILL) {
            FillLayer(LAYER_RINGS_FILL, SOURCE_RINGS).withProperties(
                PropertyFactory.fillColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.fillOpacity(0.03f)
            )
        }
        addLayer(style, LAYER_RINGS_LINE) {
            LineLayer(LAYER_RINGS_LINE, SOURCE_RINGS).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get("color"))),
                PropertyFactory.lineWidth(2.0f),
                PropertyFactory.lineOpacity(1.0f)
            )
        }
        addLayer(style, LAYER_ROUTE_ALT) {
            LineLayer(LAYER_ROUTE_ALT, SOURCE_ROUTE_ALT).withProperties(
                // Dimmed Signage blue: alternatives sit under the main route.
                PropertyFactory.lineColor(SignageStyle.alternativeRouteColor(night)),
                PropertyFactory.lineWidth(zoomWidth(10.0, 3.0f, 15.0, 5.0f, 18.0, 7.0f)),
                PropertyFactory.lineOpacity(0.55f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        addLayer(style, LAYER_ROUTE_CASING) {
            LineLayer(LAYER_ROUTE_CASING, SOURCE_ROUTE).withProperties(
                PropertyFactory.lineColor(SignageStyle.routeCasingColor(night)),
                PropertyFactory.lineWidth(zoomWidth(10.0, 8f, 15.0, 14f, 18.0, 20f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        addLayer(style, LAYER_ROUTE) {
            LineLayer(LAYER_ROUTE, SOURCE_ROUTE).withProperties(
                PropertyFactory.lineColor(SignageStyle.routeColor(night)),
                PropertyFactory.lineWidth(zoomWidth(10.0, 4.5f, 15.0, 8.5f, 18.0, 12f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        addLayer(style, LAYER_DEST) {
            SymbolLayer(LAYER_DEST, SOURCE_DEST).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconSize(zoomWidth(8.0, 0.75f, 13.0, 1.0f, 17.0, 1.2f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM)
            )
        }
        // Signage turn arrow painted ON the route (a polygon built from the route's own geometry,
        // so it is always glued to the road whatever the map rotation/zoom): outline first, then
        // the sign-blue fill on top.
        addLayer(style, LAYER_MANEUVER_OUTLINE) {
            LineLayer(LAYER_MANEUVER_OUTLINE, SOURCE_MANEUVER).withProperties(
                PropertyFactory.lineColor(SignageStyle.turnArrowOutlineColor(night)),
                PropertyFactory.lineWidth(zoomWidth(10.0, 1.8f, 15.0, 3.0f, 18.0, 4.4f)),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        addLayer(style, LAYER_MANEUVER) {
            FillLayer(LAYER_MANEUVER, SOURCE_MANEUVER).withProperties(
                PropertyFactory.fillColor(SignageStyle.turnArrowFillColor(night)),
                PropertyFactory.fillOpacity(1.0f)
            )
        }
        addLayer(style, LAYER_LINE) {
            LineLayer(LAYER_LINE, SOURCE_LINE).withProperties(
                PropertyFactory.lineColor(SignageStyle.cursorWhiskerColor(night)),
                PropertyFactory.lineWidth(zoomWidth(10.0, 2.5f, 15.0, 4f, 18.0, 6f)),
                PropertyFactory.lineOpacity(0.55f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND)
            )
        }
        addLayer(style, LAYER_FUEL) {
            SymbolLayer(LAYER_FUEL, SOURCE_FUEL).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                // One fixed, readable plate size: no zoom resizing (which resized awkwardly while
                // the camera moved); the plates fade out below zoom ~11.5 instead.
                PropertyFactory.iconSize(FUEL_ICON_SIZE),
                PropertyFactory.iconOpacity(zoomWidth(10.5, 0.0f, 11.5, 1.0f)),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true)
            )
        }
        addLayer(style, LAYER_ALERTS) {
            SymbolLayer(LAYER_ALERTS, SOURCE_ALERTS).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconSize(zoomWidth(9.0, 0.8f, 13.0, 1.0f, 16.0, 1.2f, 19.0, 1.4f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP)
            )
        }
        addLayer(style, LAYER_RADARS) {
            SymbolLayer(LAYER_RADARS, SOURCE_RADARS).withProperties(
                PropertyFactory.iconImage(Expression.get("icon")),
                PropertyFactory.iconSize(zoomWidth(9.0, 0.9f, 13.0, 1.1f, 16.0, 1.3f, 19.0, 1.55f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP)
            )
        }
        addLayer(style, LAYER_CURSOR) {
            SymbolLayer(LAYER_CURSOR, SOURCE_CURSOR).withProperties(
                PropertyFactory.iconImage(MarkerImages.CURSOR),
                PropertyFactory.iconSize(zoomWidth(9.0, 1.0f, 13.0, 1.2f, 16.0, 1.45f, 19.0, 1.7f)),
                PropertyFactory.iconAllowOverlap(true),
                PropertyFactory.iconIgnorePlacement(true),
                PropertyFactory.iconAnchor(Property.ICON_ANCHOR_CENTER),
                PropertyFactory.iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_MAP),
                PropertyFactory.iconRotate(Expression.get("heading")),
                PropertyFactory.iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP)
            )
        }
    }

    private fun addLayer(
        style: Style,
        id: String,
        factory: () -> org.maplibre.android.style.layers.Layer
    ) {
        if (style.getLayer(id) != null) return
        try {
            style.addLayer(factory())
        } catch (_: Throwable) {
        }
    }

    /**
     * Adds a layer just below the base map's first symbol (label) layer: road-level bands
     * (traffic colours, control zones) end up above the base roads and below the labels, the
     * route and every marker. Falls back to appending on top when the style has no symbol layer.
     */
    private fun addLayerBelowLabels(
        style: Style,
        id: String,
        factory: () -> org.maplibre.android.style.layers.Layer
    ) {
        if (style.getLayer(id) != null) return
        try {
            val layer = factory()
            val anchor = style.layers.firstOrNull { it is SymbolLayer }?.id
            if (anchor != null) style.addLayerBelow(layer, anchor) else style.addLayer(layer)
        } catch (_: Throwable) {
        }
    }

    private fun zoomWidth(vararg stops: Any): Expression {
        val pairs = ArrayList<Expression.Stop>()
        var i = 0
        while (i + 1 < stops.size) {
            val zoom = (stops[i] as Number).toDouble()
            val value = (stops[i + 1] as Number).toFloat()
            pairs += Expression.stop(zoom, value)
            i += 2
        }
        return Expression.interpolate(Expression.linear(), Expression.zoom(), *pairs.toTypedArray())
    }

    // -----------------------------------------------------------------------------------------
    // Data updates
    // -----------------------------------------------------------------------------------------

    /** Renders the official fixed radars (or clears them when [radars] is empty). */
    fun showRadars(radars: List<Radar>) {
        val json = buildRadarFeatureCollection(radars)
        lastRadarsJson = json
        setJson(SOURCE_RADARS, json)
    }

    /**
     * Renders the fuel price sign plates (or clears them when [stations] is empty). The plate
     * bitmaps are registered on the current style when it is ready; otherwise [onStyleLoaded]
     * registers them from the remembered specs before replaying the JSON. Replayed when the style
     * reloads (night switch) with the new day/night palette. Safe to call before the style is ready.
     */
    fun showFuelPrices(stations: List<FuelStation>, fuels: List<FuelType>, near: LatLon?) {
        val specs = fuelIconSpecs(stations, fuels)
        lastFuelSpecs = specs
        if (styleReady) style?.let { registerFuelIcons(specs, it) }
        val json = buildFuelFeatureCollection(stations, fuels, near)
        lastFuelJson = json
        setJson(SOURCE_FUEL, json)
    }

    /**
     * Adds the price plate bitmap for every id in [specs] not yet registered on [target], using
     * the current day/night palette. Images must be on the style before the fuel JSON references
     * their icon ids. Registration failures (duplicate id, style gone away) are ignored.
     */
    private fun registerFuelIcons(specs: Map<String, Pair<String, String>>, target: Style?) {
        val loadedStyle = target ?: return
        for ((id, spec) in specs) {
            if (id in registeredFuelIcons) continue
            try {
                loadedStyle.addImage(id, MapSymbols.createFuelPriceIcon(spec.first, spec.second, nightApplied))
            } catch (_: Throwable) {
                // Duplicate id or a style that went away mid-registration: not fatal.
            }
            registeredFuelIcons.add(id)
        }
    }

    /** Renders the legal edition's generic "Zone de contrôle" areas (clears them when [alerts] has none). Replayed when the style reloads. */
    fun showZones(alerts: List<SabreAlert>) {
        val json = buildZoneFeatureCollection(alerts)
        lastZonesJson = json
        setJson(SOURCE_ZONES, json)
    }

    /**
     * Renders the traffic-coloured road segments (shared TomTom flow sheet, see
     * [buildTrafficFeatureCollection]); an empty list clears the layer. Replayed when the style
     * reloads.
     */
    fun showTraffic(segments: List<com.radarway.app.core.TrafficSegment>) {
        val json = buildTrafficFeatureCollection(segments)
        lastTrafficJson = json
        setJson(SOURCE_TRAFFIC, json)
    }

    /** Renders the SABRE alerts with their proximity level rings. */
    fun showAlerts(alerts: List<SabreAlert>, driver: LatLon?, settings: AppSettings) {
        val json = buildAlertFeatureCollection(alerts, driver, settings)
        lastAlertsJson = json
        setJson(SOURCE_ALERTS, json)
    }

    /**
     * Draws the RED/ORANGE/YELLOW/GREEN proximity rings around [center], or clears them when
     * [settings.showProximityRings] is off. Rebuilds the polygons only when the centre moved more
     * than [RING_REBUILD_METERS] or the radii/visibility changed.
     */
    fun showRings(center: LatLon?, settings: AppSettings) {
        // Legal edition: no proximity rings at all, whatever the stored setting says.
        if (com.radarway.app.BuildConfig.LEGAL_ZONES || center == null || !settings.showProximityRings) {
            if (lastRingsJson == null) return
            lastRingsJson = null
            lastRingCenter = null
            lastRingSignature = ""
            setJson(SOURCE_RINGS, emptyFeatureCollection())
            return
        }
        val signature = "${settings.redDistanceMeters}|${settings.orangeDistanceMeters}|" +
            "${settings.yellowDistanceMeters}|${settings.greenDistanceMeters}"
        val last = lastRingCenter
        val moved = last == null || Geo.distanceMeters(last, center) >= RING_REBUILD_METERS
        if (!moved && signature == lastRingSignature) return
        lastRingCenter = center
        lastRingSignature = signature
        val json = buildRingFeatureCollection(center, settings)
        lastRingsJson = json
        setJson(SOURCE_RINGS, json)
    }

    /**
     * Draws the active route, the alternative routes (dimmed) and the destination pin.
     *
     * Legacy overload kept source-compatible: alternatives get ids `"alt-0"`, `"alt-1"`, … in
     * order (see the [AltRoute] overload to supply real ids instead).
     */
    fun showRoute(
        selected: List<LatLon>,
        alternates: List<List<LatLon>> = emptyList(),
        destination: LatLon? = null
    ) {
        showRouteInternal(
            selected,
            alternates.mapIndexed { index, geometry -> AltRoute("alt-$index", geometry) },
            destination
        )
    }

    /**
     * Same as the legacy overload but with explicit [AltRoute.id]s, echoed back through
     * [onAlternativeTap] when the user taps an alternative line.
     */
    @JvmName("showRouteAlt")
    fun showRoute(
        geometry: List<LatLon>,
        alternatives: List<AltRoute>,
        destination: LatLon?
    ) {
        showRouteInternal(geometry, alternatives, destination)
    }

    private fun showRouteInternal(
        selected: List<LatLon>,
        alternatives: List<AltRoute>,
        destination: LatLon?
    ) {
        try {
            val routeJson = if (selected.size >= 2) buildLineFeatureCollection(listOf(selected)) else null
            val altJson = if (alternatives.isNotEmpty()) buildAltRouteFeatureCollection(alternatives) else null
            val destJson = destination?.let { buildDestinationFeatureCollection(it) }
            lastRouteJson = routeJson
            lastRouteAltJson = altJson
            lastDestJson = destJson
            setJson(SOURCE_ROUTE_ALT, altJson ?: emptyFeatureCollection())
            setJson(SOURCE_ROUTE, routeJson ?: emptyFeatureCollection())
            setJson(SOURCE_DEST, destJson ?: emptyFeatureCollection())
        } catch (_: Throwable) {
        }
    }

    /**
     * Draws the white turn arrow painted **on the route** at the manoeuvre vertex `geometry[index]`
     * (route polyline + step `beginIndex`), for the current map [zoom]: a polygon built from the
     * route's own geometry ([TurnArrowShape]) whose shaft is exactly as wide as the route line and
     * follows the road around the bend, ending in a triangular head pointing along the outgoing
     * road. Because it is real map geometry it stays glued to the road whatever the map rotation
     * or zoom. Call with an empty geometry / invalid index to hide the arrow.
     *
     * The GeoJSON is rebuilt only when the polygon actually changes (route, index or zoom), so
     * calling this every frame is cheap.
     */
    fun showTurnArrow(geometry: List<LatLon>, maneuverIndex: Int, zoom: Double) {
        try {
            val json = if (geometry.size >= 2 && maneuverIndex in geometry.indices) {
                val lat = geometry[maneuverIndex].lat
                val widthDp = routeWidthDp(zoom)
                val widthMeters = widthDp * metersPerPixel(lat, zoom)
                val polygon = TurnArrowShape.arrowPolygon(geometry, maneuverIndex, widthMeters)
                polygon?.let { buildTurnArrowFeatureCollection(it) } ?: emptyFeatureCollection()
            } else {
                emptyFeatureCollection()
            }
            if (json == lastManeuverJson) return
            lastManeuverJson = json
            setJson(SOURCE_MANEUVER, json)
        } catch (_: Throwable) {
        }
    }

    /** Route (cyan core) line width in dp at [zoom] — the same stops as the route line layer. */
    internal fun routeWidthDp(zoom: Double): Double = when {
        !zoom.isFinite() -> 8.5
        zoom <= 10.0 -> 4.5
        zoom >= 18.0 -> 12.0
        zoom <= 15.0 -> 4.5 + (8.5 - 4.5) * (zoom - 10.0) / 5.0
        else -> 8.5 + (12.0 - 8.5) * (zoom - 15.0) / 3.0
    }

    /**
     * Metres per map pixel (dp) at [zoom] / [latitude] for MapLibre's 512 px world at zoom 0:
     * `40975016.686 * cos(lat) / (512 * 2^zoom)`. (Line widths are dp, the map projection is in
     * the same dp-space, so route width in metres = widthDp × metersPerPixel.)
     */
    internal fun metersPerPixel(latitude: Double, zoom: Double): Double {
        if (!latitude.isFinite() || !zoom.isFinite()) return 0.0
        return 40_075_016.686 * kotlin.math.cos(Math.toRadians(latitude)) / (512.0 * Math.pow(2.0, zoom))
    }

    /** Removes the route, the alternative routes, the destination pin and the manoeuvre arrow. */
    fun clearRoute() {
        try {
            lastRouteJson = null
            lastRouteAltJson = null
            lastDestJson = null
            lastManeuverJson = null
            setJson(SOURCE_ROUTE_ALT, emptyFeatureCollection())
            setJson(SOURCE_ROUTE, emptyFeatureCollection())
            setJson(SOURCE_DEST, emptyFeatureCollection())
            setJson(SOURCE_MANEUVER, emptyFeatureCollection())
        } catch (_: Throwable) {
        }
    }

    /**
     * Moves the driver cursor. [focus] asks the camera to follow [point] (the caller decides
     * whether following is currently allowed); the cursor arrow is rotated to [headingDeg].
     *
     * @param bearingUp when true (navigation) the camera is rotated so the driver's heading points
     *   up; the cursor arrow keeps pointing up with it because it rotates with the map.
     * @param zoom when non-null and larger than the current zoom, used as the followed zoom.
     */
    fun showCursor(
        point: LatLon,
        headingDeg: Double?,
        focus: Boolean,
        bearingUp: Boolean = false,
        zoom: Double? = null
    ) {
        val heading = headingDeg?.takeIf { it.isFinite() }
        val cursorJson = buildCursorFeatureCollection(point, heading)
        val lineJson = if (heading != null) buildDriverPolyline(point, heading, lengthM = 45.0) else emptyFeatureCollection()
        lastCursorJson = cursorJson
        lastLineJson = lineJson
        setJson(SOURCE_CURSOR, cursorJson)
        setJson(SOURCE_LINE, lineJson)
        if (focus) followCamera(point, heading, bearingUp, zoom)
    }

    /** Clears the cursor (used when the position is lost). */
    fun clearCursor() {
        lastCursorJson = null
        lastLineJson = null
        setJson(SOURCE_CURSOR, emptyFeatureCollection())
        setJson(SOURCE_LINE, emptyFeatureCollection())
    }

    private fun setJson(sourceId: String, json: String) {
        if (!styleReady) return
        val source = style?.getSourceAs<GeoJsonSource>(sourceId) ?: return
        try {
            source.setGeoJson(json)
        } catch (_: Throwable) {
        }
    }

    // -----------------------------------------------------------------------------------------
    // Camera
    // -----------------------------------------------------------------------------------------

    /** Follows the cursor: keeps the current zoom, moves the target each frame. */
    private fun followCamera(point: LatLon, heading: Double?, bearingUp: Boolean, zoomOverride: Double?) {
        val currentMap = map ?: return
        try {
            val current = currentMap.cameraPosition
            var zoom = if (!centeredOnDriver) maxOf(current.zoom, zoomOverride ?: DRIVER_ZOOM) else current.zoom
            // Navigation passes an explicit zoom (dynamic AutoZoom: tighter in town, wider on big
            // roads): follow it exactly so the camera can zoom back out as well as in. Free
            // driving passes null and keeps whatever zoom the user chose.
            if (zoomOverride != null && centeredOnDriver) zoom = zoomOverride
            centeredOnDriver = true
            // Waze-style rotation: the camera bearing chases the heading with a short lag instead
            // of snapping to it. The cursor arrow is drawn at the true heading, so the arrow and
            // the map turn together while staying slightly desynchronised (the arrow leads).
            val desiredBearing = if (bearingUp && heading != null) {
                Geo.lerpAngle(current.bearing, heading, BEARING_FOLLOW_ALPHA)
            } else {
                current.bearing
            }
            navigationBearing = bearingUp
            val target = CameraPosition.Builder(current)
                .target(LatLng(point.lat, point.lon))
                .zoom(zoom)
                .bearing(desiredBearing)
                .build()
            currentMap.moveCamera(CameraUpdateFactory.newCameraPosition(target))
        } catch (_: Throwable) {
        }
    }

    /** Switches the camera to north-up again (called when navigation ends). */
    fun resetBearing() {
        navigationBearing = false
        val currentMap = map ?: return
        try {
            val current = currentMap.cameraPosition
            if (current.bearing == 0.0) return
            val target = CameraPosition.Builder(current).bearing(0.0).build()
            currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(target), 250)
        } catch (_: Throwable) {
        }
    }

    /** Centres the camera on [point] (and starts following it again). */
    fun recenter(point: LatLon, zoom: Double? = null) {
        userPanned = false
        val currentMap = map ?: return
        try {
            val current = currentMap.cameraPosition
            val targetZoom = maxOf(current.zoom, zoom ?: NAVIGATION_ZOOM.takeIf { navigationBearing } ?: DRIVER_ZOOM)
            val target = CameraPosition.Builder(current)
                .target(LatLng(point.lat, point.lon))
                .zoom(targetZoom)
                .bearing(current.bearing)
                .build()
            centeredOnDriver = true
            currentMap.animateCamera(CameraUpdateFactory.newCameraPosition(target), 280)
        } catch (_: Throwable) {
        }
    }

    /** Resets the "user panned away" latch, e.g. when follow-driver is toggled on again. */
    fun resetPanLatch() {
        userPanned = false
    }

    /** Jumps the camera to [point] at [zoom] without animation (route overview, first fix). */
    fun overview(point: LatLon, zoom: Double) {
        val currentMap = map ?: return
        try {
            val current = currentMap.cameraPosition
            val target = CameraPosition.Builder(current)
                .target(LatLng(point.lat, point.lon))
                .zoom(zoom)
                .bearing(0.0)
                .build()
            currentMap.moveCamera(CameraUpdateFactory.newCameraPosition(target))
        } catch (_: Throwable) {
        }
    }

    /** Current map camera target, or null before the map is attached. */
    fun cameraTarget(): LatLon? {
        val position = map?.cameraPosition ?: return null
        val target = position.target ?: return null
        if (!target.latitude.isFinite() || !target.longitude.isFinite()) return null
        return LatLon(target.latitude, target.longitude)
    }

    /** Current map zoom, or 0 before the map is attached. */
    fun cameraZoom(): Double = map?.cameraPosition?.zoom ?: 0.0

    private val style: Style?
        get() = map?.style
}
