package com.radarway.app.car

import android.util.Log
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import com.radarway.app.R
import androidx.car.app.Screen
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DateTimeWithZone
import androidx.car.app.model.Header
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.car.app.model.Distance
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.Destination
import androidx.car.app.navigation.model.Lane
import androidx.car.app.navigation.model.LaneDirection as CarLane
import androidx.car.app.navigation.model.Maneuver
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.navigation.model.RoutingInfo
import androidx.car.app.navigation.model.Step
import androidx.car.app.navigation.model.TravelEstimate
import androidx.car.app.navigation.model.Trip
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.radarway.app.core.LatLon
import com.radarway.app.drive.DriveEngine
import com.radarway.app.drive.NavHud
import com.radarway.app.nav.Place
import com.radarway.app.nav.RouteMath
import com.radarway.app.nav.RoutePlan
import com.radarway.app.nav.RouteQuery
import com.radarway.app.nav.TravelMode
import com.radarway.app.ui.UiText
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Root Android Auto screen: one [NavigationTemplate] driven by the app-scoped [DriveEngine].
 *
 * - **Navigating** (`engine.activeNav` set): the host gets a [RoutingInfo] with the current
 *   manoeuvre (Valhalla type → Car App [Maneuver], lanes, distance) plus the next step, an
 *   arrival [TravelEstimate], and the action strip (Stop, Search, Mute). The map surface is drawn
 *   by [CarSurfaceRenderer] (MapLibre snapshot + route / alerts / cursor / speed sign).
 * - **Idle**: the same template with a [MessageInfo] prompt ("Say or search a destination") and
 *   the map following the car; the Search action (or the action's screen) pushes [CarSearchScreen]
 *   where a destination is searched and routed with the same Valhalla pipeline as the phone.
 * - [NavigationManager] is told when navigation starts/ends (updateTrip on every HUD change), and
 *   the host's "stop navigation" callback stops the engine's navigation.
 */
class RadarWayCarScreen(
    carContext: CarContext,
    private val engine: DriveEngine?
) : Screen(carContext) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val renderDispatcher = Executors.newSingleThreadExecutor { r ->
        Thread(r, "car-map-render").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val renderScope = CoroutineScope(SupervisorJob() + renderDispatcher)

    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    @Volatile
    private var camera: CarCamera = CarCamera.FOLLOW

    /** Conflated redraw signal: at most one queued frame while the worker is drawing. */
    private val redrawSignals = Channel<Unit>(Channel.CONFLATED)
    private var frameJob: Job? = null

    /** Surface area not covered by host chrome (null until the host reports one). */
    @Volatile
    private var stableArea: android.graphics.Rect? = null
    @Volatile
    private var visibleArea: android.graphics.Rect? = null

    @Volatile
    private var frame: CarMapFrame = CarMapFrame()

    /** Interpolated car pose for the current render frame (fed by the 1 Hz fixes). */
    @Volatile
    private var pose: CarPose = CarPose(null, 0.0, null)
    private val cursor = CarCursorAnimator()
    private val markerCache = CarMarkerCache()
    private var routeTrack: RouteTrack? = null
    private var routeTrackSeen: RouteTrack? = null
    private var offRouteSeen = false
    private var lastFixTimestamp = Long.MIN_VALUE

    private var routeStartIndex = 0
    private var destinationName: String? = null
    private var templateKey: String = ""
    private var navigatingNow = false
    private var lastTripKey: String = ""
    private var planning = false
    private var planJob: Job? = null

    private val navigationManager: NavigationManager? = try {
        carContext.getCarService(NavigationManager::class.java)
    } catch (t: Throwable) {
        Log.w(TAG, "NavigationManager unavailable", t)
        null
    }

    private val renderer = CarSurfaceRenderer(carContext.applicationContext) { scheduleRedraw() }

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            val newSurface = surfaceContainer.surface ?: return
            if (surface !== newSurface) {
                surface = newSurface
                renderer.invalidateSnapshot()
            }
            surfaceWidth = surfaceContainer.width
            surfaceHeight = surfaceContainer.height
            scheduleRedraw()
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            val destroyed = surfaceContainer.surface
            if (destroyed != null && destroyed === surface) {
                surface = null
                surfaceWidth = 0
                surfaceHeight = 0
            }
        }

        override fun onVisibleAreaChanged(visibleArea: android.graphics.Rect) {
            this@RadarWayCarScreen.visibleArea = android.graphics.Rect(visibleArea)
            scheduleRedraw()
        }

        override fun onStableAreaChanged(stableArea: android.graphics.Rect) {
            this@RadarWayCarScreen.stableArea = android.graphics.Rect(stableArea)
            scheduleRedraw()
        }

        /** Finger drag: pans the map (manual camera until tapped back or the car drives off). */
        override fun onScroll(distanceX: Float, distanceY: Float) {
            val view = currentView() ?: return
            // Car App's scroll deltas are "distance scrolled": the map content moves by
            // (-distanceX, -distanceY) (official car-samples SurfaceRenderer: postTranslate(-dX, -dY)).
            camera = CarCamera.afterScroll(camera, view, -distanceX, -distanceY, frame.position)
            scheduleRedraw()
        }

        /** Pinch zoom around the finger focus (a negative focus means unavailable: use the centre). */
        override fun onScale(focusX: Float, focusY: Float, scaleFactor: Float) {
            val view = currentView() ?: return
            val area = stableArea ?: visibleArea
            val fx = if (focusX >= 0f) focusX else (area?.exactCenterX() ?: (surfaceWidth / 2f))
            val fy = if (focusY >= 0f) focusY else (area?.exactCenterY() ?: (surfaceHeight / 2f))
            camera = CarCamera.afterScale(camera, view, fx, fy, scaleFactor, frame.position)
            scheduleRedraw()
        }

        /** Tap on the map returns to the follow camera. */
        override fun onClick(x: Float, y: Float) {
            if (!camera.manual) return
            camera = CarCamera.FOLLOW
            scheduleRedraw()
        }
    }

    /** The camera view currently drawn at the surface size, or null before the first surface/size. */
    private fun currentView(): CarView? {
        val w = surfaceWidth
        val h = surfaceHeight
        if (w <= 0 || h <= 0) return null
        return CarView.resolve(
            position = pose.position ?: frame.position,
            frameHeadingDeg = if (pose.position != null) pose.headingDeg else frame.headingDeg,
            frameSpeedMps = pose.speedMps ?: frame.speedMps,
            camera = camera,
            widthPx = w.toFloat(),
            heightPx = h.toFloat()
        )
    }

    init {
        runCatching {
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        }.onFailure { Log.w(TAG, "Surface callback unavailable", it) }

        navigationManager?.let { manager ->
            manager.setNavigationManagerCallback(object : NavigationManagerCallback {
                override fun onStopNavigation() {
                    engine?.stopNavigation()
                }

                override fun onAutoDriveEnabled() = Unit
            })
        }

        val eng = engine
        if (eng == null) {
            scope.launch { invalidate() }
        } else {
            // Same as MainActivity.onStart: make sure permission is read, location updates run
            // and the foreground location service is up while the car screen is showing.
            runCatching { eng.onActivityStarted() }
            scope.launch { eng.location.collect { onEngineState() } }
            scope.launch { eng.navHud.collect { onEngineState() } }
            scope.launch { eng.activeNav.collect { onEngineState() } }
            scope.launch { eng.radars.collect { onEngineState() } }
            scope.launch { eng.sabreAlerts.collect { onEngineState() } }
            scope.launch { eng.proximityStates.collect { onEngineState() } }
            scope.launch { eng.speedLimit.collect { onEngineState() } }
            scope.launch { eng.overspeeding.collect { onEngineState() } }
            scope.launch { eng.settings.collect { onEngineState() } }
        }

        // Single render worker consuming conflated redraw signals: frames never pile up.
        renderScope.launch {
            for (ignored in redrawSignals) {
                drawCurrentFrame()
            }
        }

        lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                when (event) {
                    Lifecycle.Event.ON_START -> startFrameLoop()
                    Lifecycle.Event.ON_STOP -> {
                        frameJob?.cancel()
                        frameJob = null
                    }
                    Lifecycle.Event.ON_DESTROY -> {
                        planJob?.cancel()
                        frameJob?.cancel()
                        scope.cancel()
                        redrawSignals.close()
                        renderScope.cancel()
                        renderer.release()
                        runCatching { navigationManager?.clearNavigationManagerCallback() }
                        runCatching { carContext.getCarService(AppManager::class.java).setSurfaceCallback(null) }
                    }
                    else -> Unit
                }
            }
        })
    }

    /**
     * Continuous render loop while the screen is started: samples the interpolated cursor pose
     * and asks the render worker for a frame (~25 fps) so the map and cursor move smoothly
     * between the 1 Hz GPS fixes instead of jumping at each fix.
     */
    private fun startFrameLoop() {
        if (frameJob?.isActive == true) return
        frameJob = scope.launch {
            while (isActive) {
                pose = cursor.sample(System.currentTimeMillis())
                if (surface != null) scheduleRedraw()
                delay(FRAME_INTERVAL_MS)
            }
        }
    }

    // -- state ---------------------------------------------------------------------------------

    /** Called on the main thread whenever one of the collected engine flows emits. */
    private fun onEngineState() {
        val eng = engine ?: return
        val nav = eng.activeNav.value
        val hud = eng.navHud.value
        val location = eng.location.value

        if (nav == null || hud == null) {
            if (navigatingNow) {
                navigatingNow = false
                destinationName = null
                routeStartIndex = 0
                lastTripKey = ""
                runCatching { navigationManager?.navigationEnded() }
            }
        } else if (!navigatingNow) {
            navigatingNow = true
            // A new route always starts on the follow camera.
            camera = CarCamera.FOLLOW
            runCatching { navigationManager?.navigationStarted() }
        }

        // Route track for the cursor (rebuilt only when the route geometry changes).
        val geometry = nav?.option?.geometry
        val track: RouteTrack? = if (geometry != null && geometry.size >= 2) {
            if (routeTrack?.points === geometry) routeTrack else RouteTrack(geometry).also { routeTrack = it }
        } else {
            routeTrack = null
            null
        }
        val offRoute = hud?.offRoute == true
        if (track !== routeTrackSeen || offRoute != offRouteSeen) {
            routeTrackSeen = track
            offRouteSeen = offRoute
            cursor.onRoute(track, offRoute)
        }

        // Feed the cursor once per new GPS fix; the render loop interpolates between fixes.
        if (location != null && location.timestampMs != lastFixTimestamp) {
            lastFixTimestamp = location.timestampMs
            cursor.onFix(
                position = LatLon(location.lat, location.lon),
                headingDeg = location.headingDeg,
                speedMps = location.speedMps?.toDouble(),
                timestampMs = System.currentTimeMillis(),
                route = track,
                offRoute = offRoute
            )
            Log.d(
                TAG,
                "fix ${location.lat},${location.lon} speed=${location.speedMps} route=${track != null} offRoute=$offRoute"
            )
        }
        pose = cursor.sample(System.currentTimeMillis())

        frame = CarFrames.build(
            location = location,
            hud = hud,
            option = nav?.option,
            radars = eng.radars.value,
            alerts = eng.sabreAlerts.value,
            speedLimitKmh = eng.speedLimit.value?.limitKmh,
            overSpeed = eng.overspeeding.value,
            routeStartIndex = routeStartIndex,
            proximityStates = eng.proximityStates.value,
            markerCache = markerCache
        )
        routeStartIndex = frame.routeStartIndex
        // A panned/pinched camera returns to the follow view once the car has driven away.
        camera = CarCamera.autoRecentered(camera, frame.position)

        val key = templateSignature(eng, nav != null, hud)
        if (key != templateKey) {
            templateKey = key
            invalidate()
        }
        if (navigatingNow && hud != null) pushTrip(hud)
        scheduleRedraw()
    }

    /** Template content signature: invalidate() only when what the host shows actually changed. */
    private fun templateSignature(eng: DriveEngine, navigating: Boolean, hud: NavHud?): String {
        if (!navigating || hud == null) {
            return "idle|${eng.activeNav.value != null}|${isMuted(eng)}|$planning"
        }
        return listOf(
            "nav",
            hud.instruction,
            (hud.distanceToManeuverMeters / 10).toInt(),
            hud.remainingMeters.toInt() / 25,
            (hud.remainingSeconds / 15).toInt(),
            hud.maneuverType,
            hud.nextManeuverType,
            hud.nextInstruction,
            hud.lanes.lanes.size,
            hud.lanes.displayLanes.hashCode(),
            hud.offRoute,
            isMuted(eng),
            destinationName
        ).joinToString("|")
    }

    private fun pushTrip(hud: NavHud) {
        val manager = navigationManager ?: return
        val eng = engine ?: return
        val nav = eng.activeNav.value ?: return
        val key = listOf(
            hud.instruction, (hud.distanceToManeuverMeters / 10).toInt(),
            hud.remainingMeters.toInt() / 25, (hud.remainingSeconds / 15).toInt(), destinationName
        ).joinToString("|")
        if (key == lastTripKey) return
        val trip = try {
            val estimate = travelEstimate(hud)
            val builder = Trip.Builder()
                .addStep(stepFor(hud.instruction, hud.maneuverType, hud.distanceToManeuverMeters, hud), estimate)
                .addDestination(
                    Destination.Builder().setName(destinationName ?: "Destination").build(),
                    estimate
                )
            eng.speedLimit.value?.roadName?.takeIf { it.isNotBlank() }?.let { builder.setCurrentRoad(it) }
            builder.build()
        } catch (t: Throwable) {
            Log.w(TAG, "Trip build failed", t)
            null
        } ?: return
        lastTripKey = key
        runCatching { manager.updateTrip(trip) }
        Log.d(TAG, "trip updated for ${nav.option.kind}")
    }

    // -- template ------------------------------------------------------------------------------

    override fun onGetTemplate(): Template = try {
        buildTemplate()
    } catch (t: Throwable) {
        // Anything thrown here (a template validation error included) is reported to the host as
        // a failure response, and the head unit replaces the screen with "RadarWay has
        // encountered an unexpected error". Fall back on a template that cannot fail.
        Log.e(TAG, "template build failed", t)
        MessageTemplate.Builder(UiText.t("Navigation unavailable", "Navigation indisponible"))
            .setHeader(Header.Builder().setTitle(carContext.getString(R.string.app_name)).build())
            .addAction(
                Action.Builder()
                    .setTitle(UiText.t("Stop", "Arrêter"))
                    .setOnClickListener { engine?.stopNavigation() }
                    .build()
            )
            .build()
    }

    private fun buildTemplate(): Template {
        val eng = engine
        val nav = eng?.activeNav?.value
        val hud = eng?.navHud?.value

        val strip = ActionStrip.Builder().apply {
            if (nav != null) addAction(stopAction())
            addAction(searchAction())
            if (eng != null) addAction(muteAction(eng))
        }.build()

        if (eng == null || nav == null) {
            val info = MessageInfo.Builder(carContext.getString(R.string.app_name))
                .setText(
                    if (planning) {
                        UiText.t("Planning the route…", "Calcul de l'itinéraire…")
                    } else {
                        UiText.t("Say or search a destination", "Dites ou recherchez une destination")
                    }
                )
                .build()
            return NavigationTemplate.Builder()
                .setNavigationInfo(info)
                .setActionStrip(strip)
                .also { b -> withMapActionStrip(b) }
                .build()
        }
        if (hud == null) {
            val info = MessageInfo.Builder(carContext.getString(R.string.app_name))
                .setText(UiText.t("Starting navigation…", "Démarrage de la navigation…"))
                .build()
            return NavigationTemplate.Builder()
                .setNavigationInfo(info)
                .setActionStrip(strip)
                .also { b -> withMapActionStrip(b) }
                .build()
        }
        val builder = NavigationTemplate.Builder()
            .setNavigationInfo(routingInfo(hud))
            .setActionStrip(strip)
            .setPanModeListener { }
        // The map action strip (with Action.PAN) is what makes the host forward drag / pinch /
        // tap gestures to our SurfaceCallback; zoom and recenter buttons also give
        // rotary-controller users a way to zoom.
        withMapActionStrip(builder)
        return builder.build()
    }

    /**
     * Adds the map action strip. `setMapActionStrip` validates the strip against the library's
     * map constraints (no titled actions allowed) and throws on a violation, so the call is
     * guarded: without the strip the map stays drawn, it only loses the side buttons.
     */
    private fun withMapActionStrip(builder: NavigationTemplate.Builder) {
        val strip = try {
            mapActionStrip()
        } catch (t: Throwable) {
            Log.w(TAG, "map action strip unavailable", t)
            null
        } ?: return
        runCatching { builder.setMapActionStrip(strip) }.onFailure { Log.w(TAG, "map action strip rejected", it) }
    }

    private fun routingInfo(hud: NavHud): RoutingInfo {
        val builder = RoutingInfo.Builder()
            .setCurrentStep(
                stepFor(hud.instruction, hud.maneuverType, hud.distanceToManeuverMeters, hud),
                carDistance(hud.distanceToManeuverMeters)
            )
        val next = hud.nextInstruction?.trim().orEmpty()
        if (next.isNotEmpty()) {
            builder.setNextStep(stepFor(next, hud.nextManeuverType, Double.NaN, hud))
        }
        return builder.build()
    }

    private fun stepFor(
        instruction: String,
        maneuverType: Int,
        distanceMeters: Double,
        hud: NavHud
    ): Step {
        val cue = CarNav.stepCue(instruction, distanceMeters) ?: instruction
        val stepBuilder = Step.Builder(cue)
            .setManeuver(Maneuver.Builder(CarNav.carManeuver(maneuverType)).build())
        for (carLane in CarNav.carLanes(hud.lanes)) {
            val laneBuilder = Lane.Builder()
            for ((shape, recommended) in carLane) {
                laneBuilder.addDirection(CarLane.create(shape, recommended))
            }
            stepBuilder.addLane(laneBuilder.build())
        }
        return stepBuilder.build()
    }

    private fun travelEstimate(hud: NavHud): TravelEstimate {
        val remainingSeconds = hud.remainingSeconds.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val arrivalMs = System.currentTimeMillis() + (remainingSeconds * 1000.0).toLong()
        val arrival = DateTimeWithZone.create(arrivalMs, TimeZone.getDefault())
        val builder = TravelEstimate.Builder(carDistance(hud.remainingMeters), arrival)
        if (remainingSeconds > 0.0) builder.setRemainingTimeSeconds(remainingSeconds.toLong())
        return builder.build()
    }

    private fun carDistance(meters: Double): Distance {
        val m = if (meters.isFinite() && meters > 0.0) meters else 0.0
        return if (m >= 1000.0) {
            Distance.create(m / 1000.0, Distance.UNIT_KILOMETERS)
        } else {
            Distance.create(m, Distance.UNIT_METERS)
        }
    }

    // -- actions -------------------------------------------------------------------------------

    /**
     * Map action strip: Pan (required for gesture callbacks), zoom in/out, recenter. Icon-only
     * actions: the library's map strip constraints allow no custom titles ([CarMapActions]).
     */
    private fun mapActionStrip(): ActionStrip {
        val white = CarColor.createCustom(android.graphics.Color.WHITE, android.graphics.Color.BLACK)
        fun icon(bitmap: android.graphics.Bitmap): CarIcon =
            CarIcon.Builder(androidx.core.graphics.drawable.IconCompat.createWithBitmap(bitmap))
                .setTint(white)
                .build()
        return CarMapActions.strip(
            zoomIn = icon(CarIcons.zoomIn()),
            zoomOut = icon(CarIcons.zoomOut()),
            recenter = icon(CarIcons.recenter()),
            onZoomIn = { zoomAround(1.6f) },
            onZoomOut = { zoomAround(1f / 1.6f) },
            onRecenter = {
                camera = CarCamera.FOLLOW
                scheduleRedraw()
            }
        )
    }

    /** Zoom button: scales around the centre of the surface, like a pinch there. */
    private fun zoomAround(factor: Float) {
        val view = currentView() ?: return
        camera = CarCamera.afterScale(camera, view, view.widthPx / 2f, view.heightPx / 2f, factor, frame.position)
        scheduleRedraw()
    }

    private fun stopAction(): Action = Action.Builder()
        .setTitle(UiText.t("Stop", "Arrêter"))
        .setOnClickListener { engine?.stopNavigation() }
        .build()

    private fun searchAction(): Action = Action.Builder()
        .setTitle(UiText.t("Search", "Rechercher"))
        .setOnClickListener { openSearch() }
        .build()

    private fun muteAction(eng: DriveEngine): Action = Action.Builder()
        .setTitle(if (isMuted(eng)) UiText.t("Unmute", "Activer le son") else UiText.t("Mute", "Sourdine"))
        .setOnClickListener {
            val muted = isMuted(eng)
            eng.updateSettings(
                eng.settings.value.copy(
                    beepEnabled = muted,
                    vibrationEnabled = muted,
                    alertVoiceEnabled = muted
                )
            )
        }
        .build()

    private fun isMuted(eng: DriveEngine): Boolean = eng.settings.value.let {
        !it.beepEnabled && !it.vibrationEnabled && !it.alertVoiceEnabled
    }

    private fun openSearch() {
        val eng = engine ?: return
        screenManager.push(
            CarSearchScreen(carContext, eng) { place ->
                destinationName = place.name
                startNavigationTo(place)
            }
        )
    }

    /**
     * Plans a driving route to [place] with the phone pipeline (Valhalla → calibrated options →
     * fastest) and hands it to the engine, exactly like the phone planner's "Start".
     */
    private fun startNavigationTo(place: Place) {
        val eng = engine ?: return
        val loc = eng.location.value
        if (loc == null) {
            toast(UiText.t("Waiting for a GPS position", "En attente d'une position GPS"))
            return
        }
        planJob?.cancel()
        planning = true
        templateKey = ""
        invalidate()
        planJob = scope.launch {
            try {
                val settings = eng.settings.value
                val origin = LatLon(loc.lat, loc.lon)
                val stops = listOf(place.latLon)
                val query = RouteQuery(origin, stops, TravelMode.DRIVING, settings.avoidTolls)
                val options = withContext(Dispatchers.Default) {
                    val candidates = eng.router.route(query)
                    RouteMath.buildOptions(
                        candidates,
                        TravelMode.DRIVING,
                        includeRisk = false,
                        avoidTolls = settings.avoidTolls,
                        timeFactor = settings.etaFactor
                    ) { candidate -> eng.routeRisk(candidate) }
                }
                val best = options.firstOrNull()
                if (best == null) {
                    toast(UiText.t("No route found to ${place.name}", "Aucun itinéraire vers ${place.name}"))
                    return@launch
                }
                routeStartIndex = 0
                eng.startNavigation(
                    RoutePlan(origin, stops, TravelMode.DRIVING, settings.avoidTolls, options, System.currentTimeMillis()),
                    best
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: UiText.t("Routing failed", "Échec du calcul d'itinéraire"))
            } finally {
                planning = false
                templateKey = ""
                invalidate()
            }
        }
    }

    private fun toast(text: String) {
        runCatching {
            carContext.getCarService(AppManager::class.java).showToast(text, TOAST_SHORT)
        }.onFailure { Log.w(TAG, "toast failed", it) }
    }

    // -- surface -------------------------------------------------------------------------------

    private fun scheduleRedraw() {
        redrawSignals.trySend(Unit)
    }

    /** Runs on the single render worker, one queued frame at a time. */
    private fun drawCurrentFrame() {
        val target = surface ?: return
        val w = surfaceWidth
        val h = surfaceHeight
        if (w <= 0 || h <= 0) return
        try {
            renderer.draw(target, w, h, frame, pose, camera, stableArea ?: visibleArea)
        } catch (t: Throwable) {
            Log.w(TAG, "render failed", t)
        }
    }

    private companion object {
        const val TAG = "RadarWayCar"
        const val TOAST_SHORT = 0
        const val FRAME_INTERVAL_MS = 40L
    }
}
