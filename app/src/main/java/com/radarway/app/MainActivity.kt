package com.radarway.app

import android.Manifest
import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.radarway.app.audio.ProximityState
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertInfoFormat
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverProfileStats
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.RiskSnapshot
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.SnapMath
import com.radarway.app.core.SunMath
import com.radarway.app.core.ThemeMode
import com.radarway.app.core.VoiceMode
import com.radarway.app.core.dedupeKey
import com.radarway.app.core.isRoadClosure
import com.radarway.app.data.UpdateDownloadState
import com.radarway.app.data.UpdateInfo
import com.radarway.app.data.WeatherKind
import com.radarway.app.nav.LaneDirection
import com.radarway.app.ui.DynamicTheme
import com.radarway.app.ui.LocalUiStrings
import com.radarway.app.ui.UiStrings
import com.radarway.app.ui.UiText
import com.radarway.app.ui.ManeuverType
import com.radarway.app.data.isoDatePart
import com.radarway.app.data.radarDatasetLabel
import com.radarway.app.drive.DriveEngine
import com.radarway.app.drive.NavHud
import com.radarway.app.map.AutoZoom
import com.radarway.app.map.DriverCursorAnimator
import com.radarway.app.media.MediaSessionHub
import com.radarway.app.map.RadarWayMapController
import com.radarway.app.nav.RouteCandidate
import com.radarway.app.nav.RouteOption
import com.radarway.app.nav.RoutePlan
import com.radarway.app.nav.TravelMode
import com.radarway.app.sabre.SabreStatus
import com.radarway.app.service.DriveService
import com.radarway.app.ui.AppGlyph
import com.radarway.app.ui.AlertCardInfo
import com.radarway.app.ui.AlertInfoSheet
import com.radarway.app.ui.GlassPanel
import com.radarway.app.ui.HotspotScreen
import com.radarway.app.ui.IncidentIcon
import com.radarway.app.ui.LeaderboardScreen
import com.radarway.app.ui.LevelColors
import com.radarway.app.ui.ManeuverGlyph
import com.radarway.app.ui.NavigationScreen
import com.radarway.app.ui.NowPlayingBanner
import com.radarway.app.ui.NowPlayingHandle
import com.radarway.app.ui.OnboardingScreen
import com.radarway.app.ui.RW
import com.radarway.app.ui.RoundGlyphButton
import com.radarway.app.ui.RWSectionLabel
import com.radarway.app.ui.RadarWayTheme
import com.radarway.app.ui.ReportScreen
import com.radarway.app.ui.SettingsScreen
import com.radarway.app.ui.SpokenDirectionsPanel
import com.radarway.app.ui.TripReviewDialog
import com.radarway.app.update.ApkInstaller
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.maplibre.android.maps.MapView

/**
 * Single-activity host of RadarWay.
 *
 *  - The MapLibre [MapView] is created once and stays composed; Settings, Report and Navigate are
 *    full-size overlays on top of it, so returning to the map never reloads the style.
 *  - The driver cursor is interpolated by [DriverCursorAnimator] and sampled at ~30 Hz, driving the
 *    cursor arrow, the heading whisker, the proximity rings and the camera.
 *  - The background work (location, SABRE, dataset, speed limits, proximity loop, navigation
 *    progress, TTS, update check) lives in the application-scoped DriveEngine; this activity only
 *    collects its StateFlows and keeps UI-only state (overlays, flash animation, cursor animator).
 */
class MainActivity : ComponentActivity() {

    private lateinit var engine: DriveEngine
    private var savedBrightness: Float = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        engine = (application as RadarWayApplication).engine
        setContent {
            // Theme (dark/light + dynamic palette) is resolved inside RadarWayApp from the
            // collected driver position, settings and weather, so the Compose palette and the map
            // style are always derived from the same night flag (see RadarWayTheme there).
            RadarWayApp(
                engine = engine,
                setBrightness = ::setScreenBrightness,
                pip = isInPip
            )
        }
    }

    /** True while the activity is shown in a picture-in-picture window (HUD hidden, map kept). */
    private var isInPip by mutableStateOf(false)

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Home while navigating → minimize the map into a picture-in-picture window so the cursor,
        // map and engine (alerts, voice) keep running while another app is in front.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !isInPip &&
                engine.activeNav.value != null &&
                packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
            ) {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(android.util.Rational(16, 9))
                        .build()
                )
            }
        } catch (_: Throwable) {
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPip = isInPictureInPictureMode
    }

    override fun onStart() {
        super.onStart()
        engine.onActivityStarted()
        // Pick up newly granted (or revoked) Notification access for the Now Playing banner.
        try {
            MediaSessionHub.refresh(applicationContext)
        } catch (_: Throwable) {
        }
    }

    override fun onStop() {
        super.onStop()
        // The application-scoped engine (and the foreground service) keeps location running in
        // the background so alerts and navigation continue when the activity is destroyed.
        setScreenBrightness(false)
    }

    override fun onDestroy() {
        if (isFinishing) {
            DriveService.stop(applicationContext)
            engine.stopLocation()
        }
        super.onDestroy()
    }

    /** Window brightness override used by the overspeed flash: [max] true = full brightness, false = restore. */
    private fun setScreenBrightness(max: Boolean) {
        try {
            val w = window ?: return
            val attrs = w.attributes
            if (max) {
                if (attrs.screenBrightness != 1f) {
                    if (savedBrightness < 0f) savedBrightness = attrs.screenBrightness
                    attrs.screenBrightness = 1f
                    w.attributes = attrs
                }
            } else {
                val restore = if (savedBrightness < 0f) {
                    WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                } else {
                    savedBrightness
                }
                savedBrightness = -1f
                if (attrs.screenBrightness != restore) {
                    attrs.screenBrightness = restore
                    w.attributes = attrs
                }
            }
        } catch (_: Throwable) {
        }
    }
}

private enum class Overlay { NONE, SETTINGS, REPORT, NAVIGATE, LEADERBOARD, HOTSPOTS }

@Composable
private fun RadarWayApp(
    engine: DriveEngine,
    setBrightness: (Boolean) -> Unit,
    pip: Boolean = false
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by engine.settings.collectAsStateWithLifecycle()
    val driver by engine.location.collectAsStateWithLifecycle()
    val permissionGranted by engine.permissionGranted.collectAsStateWithLifecycle()
    val approximateOnly by engine.approximateOnly.collectAsStateWithLifecycle()
    val mockEnabled by engine.mockEnabled.collectAsStateWithLifecycle()
    val fixCount by engine.rawFixCount.collectAsStateWithLifecycle()
    val fusedAvailable by engine.fusedAvailable.collectAsStateWithLifecycle()
    val plugins by engine.sabrePlugins.collectAsStateWithLifecycle()
    val activePlugin by engine.activePlugin.collectAsStateWithLifecycle()
    val sabreStatus by engine.sabreStatus.collectAsStateWithLifecycle()
    val lastFetchError by engine.lastFetchError.collectAsStateWithLifecycle()
    val sabreAlerts by engine.sabreAlerts.collectAsStateWithLifecycle()
    val datasetMeta by engine.datasetMeta.collectAsStateWithLifecycle()
    val speedLimit by engine.speedLimit.collectAsStateWithLifecycle()
    val proximityStates by engine.proximityStates.collectAsStateWithLifecycle()
    val mutedKeys by engine.mutedKeys.collectAsStateWithLifecycle()
    val overspeeding by engine.overspeeding.collectAsStateWithLifecycle()
    val flashToken by engine.flashToken.collectAsStateWithLifecycle()
    val riskSnapshot by engine.riskSnapshot.collectAsStateWithLifecycle()
    val activeNav by engine.activeNav.collectAsStateWithLifecycle()
    val navHud by engine.navHud.collectAsStateWithLifecycle()
    val navMessage by engine.navMessage.collectAsStateWithLifecycle()
    // Local control-hotspot log (full edition): empty in the legal edition.
    val hotspotEvents by engine.hotspotEvents.collectAsStateWithLifecycle()
    val hotspotClusters by engine.hotspotClusters.collectAsStateWithLifecycle()
    val voiceOptions by engine.voiceOptions.collectAsStateWithLifecycle()
    val updateInfo by engine.updateInfo.collectAsStateWithLifecycle()
    val updateStatus by engine.updateStatus.collectAsStateWithLifecycle()
    val updateChecking by engine.updateChecking.collectAsStateWithLifecycle()
    val updateBannerToken by engine.updateBannerToken.collectAsStateWithLifecycle()
    val updateDownload by engine.updateDownload.collectAsStateWithLifecycle()
    val poiIndexStatus by engine.poiIndexStatus.collectAsStateWithLifecycle()
    val poiIndexDownload by engine.poiIndexDownload.collectAsStateWithLifecycle()
    val nowPlaying by MediaSessionHub.nowPlaying.collectAsStateWithLifecycle()
    val nowPlayingToken by MediaSessionHub.bannerToken.collectAsStateWithLifecycle()
    val notificationAccessGranted by MediaSessionHub.accessGranted.collectAsStateWithLifecycle()

    // Night vs day style resolved ONCE from the ThemeMode setting, the collected driver position
    // and the weather: the Compose palette (RadarWayTheme below) and the map style always agree.
    // (The palette used to read engine.location.value un-collected in setContent, so before the
    // first fix it fell back to system dark mode and the UI could switch to dark while the map —
    // driven by this collected flag — stayed rightfully light until the next minute tick.)
    var sunTick by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            sunTick = System.currentTimeMillis()
            kotlinx.coroutines.delay(60_000L)
        }
    }
    val sunIsNight = driver?.let { SunMath.isNight(it.lat, it.lon, sunTick) }
    val nightStyle = settings.themeMode.isDark(isSystemInDarkTheme(), sunIsNight)
    val weatherState by engine.weather.collectAsStateWithLifecycle()
    val driverNow = driver
    val dynamicScheme = if (settings.themeMode == ThemeMode.DYNAMIC && driverNow != null) {
        DynamicTheme.colorScheme(
            night = nightStyle,
            phase = SunMath.phase(driverNow.lat, driverNow.lon, sunTick),
            weather = weatherState?.kind ?: WeatherKind.UNKNOWN,
            season = SunMath.season(driverNow.lat, sunTick)
        )
    } else {
        null
    }

    // Signage daylight sits on a paper background, so the system bars need dark icons by day and
    // light icons in the night variant (the theme used to be dark-only: white icons everywhere).
    val composeView = LocalView.current
    SideEffect {
        val window = (composeView.context as? Activity)?.window ?: return@SideEffect
        val bars = WindowInsetsControllerCompat(window, composeView)
        bars.isAppearanceLightStatusBars = !nightStyle
        bars.isAppearanceLightNavigationBars = !nightStyle
    }

    var overlay by remember { mutableStateOf(Overlay.NONE) }
    BackHandler(enabled = overlay != Overlay.NONE) {
        overlay = if (overlay == Overlay.LEADERBOARD) Overlay.SETTINGS else Overlay.NONE
    }
    // Map overlays: the "Spoken directions" sheet, and the info card of a tapped alert marker.
    var showVoiceSheet by remember { mutableStateOf(false) }
    var selectedAlertKey by remember { mutableStateOf<String?>(null) }
    // "Now Playing" toast: shown for a few seconds each time the music track changes, or pinned
    // open by tapping the small handle above the bottom HUD.
    var nowPlayingVisible by remember { mutableStateOf(false) }
    var nowPlayingPinned by remember { mutableStateOf(false) }
    LaunchedEffect(nowPlayingToken) {
        if (nowPlayingToken == 0 || !settings.nowPlayingBanner) {
            nowPlayingVisible = false
            return@LaunchedEffect
        }
        nowPlayingVisible = true
        delay(5_000L)
        nowPlayingVisible = false
    }

    val versionName: String = remember {
        try {
            @Suppress("DEPRECATION")
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "?"
        } catch (_: Throwable) {
            "?"
        }
    }

    // --- Location permission ------------------------------------------------------------------
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        engine.refreshLocation()
    }
    LaunchedEffect(Unit) {
        if (!engine.hasPermission() && settings.onboardingDone) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            engine.refreshLocation()
        }
    }

    // --- Onboarding / notifications / battery --------------------------------------------------
    val notificationsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    var notificationsGranted by remember { mutableStateOf(true) }
    var batteryUnrestricted by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        // Re-read on every resume: the user may be coming back from the system settings.
        notificationsGranted = notificationsEnabled(context)
        batteryUnrestricted = ignoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    // --- Keep the screen on while the app is in front -----------------------------------------
    LaunchedEffect(settings.keepScreenOn) {
        try {
            val activity = context as? Activity
            if (activity != null) {
                if (settings.keepScreenOn) {
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        } catch (_: Throwable) {
        }
    }

    // --- Update check (runs in the engine; state collected above) ---------------------------------
    var updateDismissed by remember { mutableStateOf(false) }
    // Version the startup prompt was answered for ("Download" / "Later"); null until asked.
    var promptedUpdateVersion by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(updateBannerToken) {
        if (updateBannerToken != 0) updateDismissed = false
    }

    // --- Map ----------------------------------------------------------------------------------
    val mapController = remember { RadarWayMapController() }
    val mapView = remember { MapView(context).also { it.onCreate(null) } }
    val libertyJson = remember {
        try {
            context.assets.open("style/liberty.json").bufferedReader().use { it.readText() }
        } catch (_: Throwable) {
            ""
        }
    }
    val initialBuildings2d = remember { engine.settings.value.buildings2d }
    val initialNight = remember { nightStyle }

    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        // The first composition usually happens after the activity is already STARTED/RESUMED.
        try {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                mapView.onStart()
                mapView.onResume()
            } else if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                mapView.onStart()
            }
        } catch (_: Throwable) {
        }
        onDispose {
            lifecycle.removeObserver(observer)
            try {
                mapView.onPause()
                mapView.onStop()
            } catch (_: Throwable) {
            }
        }
    }
    LaunchedEffect(settings.buildings2d) { mapController.setBuildings2d(settings.buildings2d) }
    LaunchedEffect(nightStyle) { mapController.setNightMode(nightStyle) }
    DisposableEffect(mapController) {
        engine.attachMapController(mapController)
        // Tap on an alert/radar marker → show its info card (dedupe key from the marker feature).
        mapController.onAlertTap = { key -> selectedAlertKey = key }
        onDispose {
            mapController.onAlertTap = null
            engine.detachMapController(mapController)
        }
    }

    LaunchedEffect(settings.followDriver) { mapController.resetPanLatch() }

    // --- Navigation state (owned by the engine; collected above) ------------------------------

    // --- Speed limit, speed and overspeed (owned by the engine; collected above) ---------------
    val flashAlpha = remember { Animatable(0f) }

    // Overspeed flash animation: triggered by the engine proximity loop through [flashToken].
    LaunchedEffect(flashToken) {
        if (flashToken == 0) return@LaunchedEffect
        setBrightness(true)
        try {
            repeat(engine.flashCount.value.coerceIn(1, 8)) {
                flashAlpha.animateTo(0.55f, tween(90))
                flashAlpha.animateTo(0f, tween(120))
            }
        } finally {
            flashAlpha.snapTo(0f)
            setBrightness(false)
        }
    }
    DisposableEffect(Unit) { onDispose { setBrightness(false) } }

    LaunchedEffect(navMessage) {
        val shown = navMessage ?: return@LaunchedEffect
        delay(4_000L)
        if (engine.navMessage.value == shown) engine.clearNavMessage()
    }

    // --- Cursor animation loop: sample the interpolated position at ~30 Hz ---------------------
    LaunchedEffect(Unit) {
        val animator = DriverCursorAnimator()
        var lastFixTimestamp = Long.MIN_VALUE
        var lastCursorSignature = ""
        // Dynamic driving zoom (navigation): eases towards the zoom of the current road class —
        // zoomed in inside built-up areas, wider on bigger roads to see further ahead.
        var navZoom: Double? = null
        // Battery: this 30 Hz loop (map sources, camera follow, snapping) only runs while the UI
        // is at least STARTED — foreground or the PiP window — and pauses when the screen is off
        // or the app is hidden (the engine/service keeps tracking alerts meanwhile).
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (isActive) {
            val loc = engine.location.value
            val now = System.currentTimeMillis()
            val current = engine.settings.value
            val nav = engine.activeNav.value
            val navigating = nav != null
            if (loc != null) {
                if (loc.timestampMs != lastFixTimestamp) {
                    lastFixTimestamp = loc.timestampMs
                    animator.onFix(LatLon(loc.lat, loc.lon), loc.headingDeg, loc.speedMps?.toDouble(), now)
                }
                if (animator.hasPosition) {
                    val state = animator.sample(now)
                    // Optional map-matching: snap the interpolated position (and heading) onto the
                    // active route while driving, or onto the nearest OSM road when free-driving.
                    // Walking navigation is never snapped, and its heading comes from the compass
                    // (phone rotation) instead of the GPS bearing.
                    val compassHeading = if (nav?.plan?.mode == TravelMode.WALKING) {
                        engine.compassHeading.value
                    } else {
                        null
                    }
                    var point = state.latLon
                    var headingOut = compassHeading ?: state.headingDeg
                    // Snapping runs over the whole route / road polylines, so skip it while parked
                    // (the raw interpolated position is already right when not moving) and on foot:
                    // below driving speed (free walk with no navigation) the cursor stays on the
                    // real GPS position instead of jumping onto the nearest road.
                    val atWalkingPace = (speedKmhOf(loc.speedMps) ?: 0.0) < MIN_SNAP_SPEED_KMH
                    if (current.snapToRoad && state.isMoving) {
                        if (nav != null) {
                            if (nav.plan.mode == TravelMode.DRIVING) {
                                val snap = SnapMath.nearestPointOnPolyline(point, nav.option.geometry, 35.0)
                                if (snap != null) {
                                    point = snap.snapped
                                    headingOut = SnapMath.alignBearing(snap.roadBearingDeg, headingOut)
                                }
                            }
                        } else if (!atWalkingPace) {
                            // Free roam: only a road that runs in the driver's direction can be
                            // snapped to (never the crossing street at an intersection).
                            val snap = SnapMath.snapToRoads(point, engine.roads, headingDeg = headingOut)
                            if (snap != null) {
                                point = snap.snapped
                                // The snap moves the cursor onto the road; the heading stays the
                                // driver's own — the road only supplies one when none is known.
                                if (headingOut == null) {
                                    headingOut = SnapMath.alignBearing(snap.roadBearingDeg, null)
                                }
                            }
                        }
                    }
                    val signature = String.format(
                        Locale.ROOT,
                        "%.7f,%.7f,%.2f,%b,%b",
                        point.lat,
                        point.lon,
                        headingOut ?: -999.0,
                        navigating,
                        mapController.userPanned
                    )
                    if (signature != lastCursorSignature) {
                        lastCursorSignature = signature
                        val focus = if (navigating) {
                            !mapController.userPanned
                        } else {
                            current.followDriver && !mapController.userPanned
                        }
                        var navigationZoom: Double? = null
                        if (navigating) {
                            if (nav?.plan?.mode == TravelMode.WALKING) {
                                // On foot: a fixed, close zoom instead of the road-class driving zoom.
                                navZoom = WALKING_ZOOM
                                navigationZoom = WALKING_ZOOM
                            } else {
                                val limitKmh = if (current.speedLimitLookupEnabled) {
                                    engine.speedLimit.value?.limitKmh
                                } else {
                                    null
                                }
                                val target = AutoZoom.targetZoom(speedKmhOf(loc.speedMps), limitKmh)
                                navZoom = navZoom?.let { AutoZoom.approach(it, target) } ?: target
                                navigationZoom = navZoom
                            }
                        } else {
                            navZoom = null
                        }
                        mapController.showCursor(
                            point = point,
                            headingDeg = headingOut,
                            focus = focus,
                            // Waze-style: bearing-up whenever there is a heading (navigating or
                            // driving freely), unless the user turned the rotation off.
                            bearingUp = navigating || current.rotateMapWithHeading,
                            zoom = navigationZoom
                        )
                    }
                    // Legal edition: no proximity rings around the driver (no radar-warning
                    // furniture — the zones are the only speed-check information).
                    if (!BuildConfig.LEGAL_ZONES) mapController.showRings(point, current)
                    // White turn arrow painted ON the route at the upcoming manoeuvre: a polygon
                    // built from the active route geometry, so it follows the road around the bend
                    // whatever the map rotation/zoom. Read live from the engine (a value captured
                    // from the first composition would stay stale inside this LaunchedEffect).
                    val hudNow = engine.navHud.value
                    val activeRoute = nav?.option?.geometry
                    val arrowZoom = navZoom ?: RadarWayMapController.NAVIGATION_ZOOM
                    if (navigating && activeRoute != null && hudNow != null && hudNow.maneuverIndex >= 0) {
                        mapController.showTurnArrow(activeRoute, hudNow.maneuverIndex, arrowZoom)
                    } else {
                        mapController.showTurnArrow(emptyList(), -1, arrowZoom)
                    }
                }
            } else if (lastCursorSignature.isNotEmpty()) {
                mapController.clearCursor()
                mapController.showRings(null, current)
                mapController.showTurnArrow(emptyList(), -1, 0.0)
                lastCursorSignature = ""
            }
            delay(FRAME_MS)
        }
        }
    }

    // --- Overlay actions ----------------------------------------------------------------------
    val onSetting: (AppSettings) -> Unit = { updated ->
        engine.updateSettings(updated)
    }
    val onSelectPlugin: (String?) -> Unit = { packageName ->
        engine.selectSabrePlugin(packageName)
    }
    val onRefreshPlugins: () -> Unit = { engine.refreshPlugins() }
    val onConnectPlugin: () -> Unit = { engine.reconnectSabre() }
    val onTestBeep: (AlertSound) -> Unit = { sound ->
        engine.testBeep(sound)
    }
    val onSendReport: (AlertType, Boolean, Boolean) -> Boolean = { type, opposite, test ->
        engine.reportAlert(type, opposite, test)
    }
    val onStartNavigation: (RoutePlan, RouteOption) -> Unit = { plan, option ->
        engine.startNavigation(plan, option)
        overlay = Overlay.NONE
    }
    val stopNavigation: () -> Unit = {
        engine.stopNavigation()
    }
    val onBuildRisk: (RouteCandidate) -> Double = { candidate ->
        engine.routeRisk(candidate)
    }

    val hazard: ProximityState? = proximityStates.firstOrNull {
        it.alert.category == AlertCategory.POLICE || it.alert.category == AlertCategory.CAMERA
    }
    // Hazard spotlight: the big banner appears for ~6 s when the nearest hazard changes (free
    // driving) or when the compact side chip is tapped, then collapses to that chip so hazards
    // never pile up on screen.
    val hazardKey = hazard?.alertKey
    var hazardBannerKey by remember { mutableStateOf<String?>(null) }
    var hazardChipOpen by remember { mutableStateOf(false) }
    LaunchedEffect(hazardKey) {
        if (hazardKey == null) {
            hazardBannerKey = null
            hazardChipOpen = false
            return@LaunchedEffect
        }
        hazardChipOpen = false
        hazardBannerKey = hazardKey
        delay(6_000L)
        if (hazardBannerKey == hazardKey) hazardBannerKey = null
    }
    LaunchedEffect(hazardChipOpen) {
        if (!hazardChipOpen) return@LaunchedEffect
        delay(8_000L)
        hazardChipOpen = false
    }
    val hazardBannerShown = hazard != null &&
        (hazardChipOpen || (hazardBannerKey == hazardKey && navHud == null))
    val speedKmh: Double? = speedKmhOf(driver?.speedMps)

    // "Here" / "Not Here" (SABRE confirm / discard) state: alertKey → true = confirmed here,
    // false = marked as not there. Buttons disappear once an alert was answered. Both lambdas
    // return true when the plugin accepted the answer, so the alert info card can close itself
    // right away instead of asking for a second tap on the scrim.
    val alertResponses = remember { mutableStateMapOf<String, Boolean>() }
    val canRespondTo: (SabreAlert) -> Boolean = { alert ->
        alert.origin == SabreAlert.Origin.SABRE &&
            alert.responseAccepted != false &&
            activePlugin?.confirmAction?.isNotBlank() == true &&
            engine.location.value != null
    }
    val onHere: (SabreAlert) -> Boolean = { alert ->
        val accepted = engine.confirmAlert(alert)
        if (accepted) {
            alertResponses[alert.dedupeKey()] = true
        }
        accepted
    }
    val onNotHere: (SabreAlert) -> Boolean = { alert ->
        val accepted = engine.discardAlert(alert)
        if (accepted) {
            alertResponses[alert.dedupeKey()] = false
        }
        accepted
    }
    // One-tap mute: silences ONE alert only, until it is passed. Unlike the per-type switches in
    // Settings › Per-alert behaviour, the same radar/alert type keeps beeping for other alerts.
    val onMuteAlert: (SabreAlert) -> Unit = { alert ->
        engine.muteAlert(alert)
    }

    // UI language (Settings › Interface language): resolved once, provided to every composable
    // through LocalUiStrings and mirrored in UiText.languageCode for engine/service strings.
    val uiLanguageCode = remember(settings.uiLanguage) { UiText.resolve(settings.uiLanguage) }
    SideEffect { UiText.languageCode = uiLanguageCode }

    RadarWayTheme(darkTheme = nightStyle, dynamicScheme = dynamicScheme) {
    CompositionLocalProvider(LocalUiStrings provides remember(uiLanguageCode) { UiStrings(uiLanguageCode) }) {
    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { view ->
                mapView.also { mv ->
                    mv.getMapAsync { map ->
                        mapController.attach(
                            map,
                            libertyJson,
                            initialBuildings2d,
                            night = initialNight,
                            density = context.resources.displayMetrics.density
                        )
                    }
                }
            }
        )

        // Night dimming: translucent veil over the map (below the HUD) when enabled and dark.
        if (nightStyle && settings.nightDimmingEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            )
        }

        // Overspeed flash overlay (white, never intercepts touches).
        val alpha = flashAlpha.value
        if (alpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = alpha))
            )
        }

        // In picture-in-picture only the map + cursor are shown; the HUD is hidden.
        if (!pip) {
        // ---- top HUD -------------------------------------------------------------------------
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val s = LocalUiStrings.current
            val pendingUpdate = updateInfo
            if (pendingUpdate != null && pendingUpdate.version != promptedUpdateVersion) {
                AlertDialog(
                    onDismissRequest = { promptedUpdateVersion = pendingUpdate.version },
                    title = { Text(s.t("Update available — v${pendingUpdate.version}", "Mise à jour disponible — v${pendingUpdate.version}")) },
                    text = {
                        Text(
                            pendingUpdate.notes?.takeIf { it.isNotBlank() }
                                ?: s.t("A newer RadarWay version is available.", "Une nouvelle version de RadarWay est disponible.")
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = {
                            promptedUpdateVersion = pendingUpdate.version
                            engine.downloadUpdate()
                        }) { Text(s.t("Download", "Télécharger")) }
                    },
                    dismissButton = {
                        TextButton(onClick = { promptedUpdateVersion = pendingUpdate.version }) {
                            Text(s.t("Later", "Plus tard"))
                        }
                    }
                )
            }
            if (pendingUpdate != null && !updateDismissed) {
                UpdateBanner(
                    info = pendingUpdate,
                    state = updateDownload,
                    onDownload = { engine.downloadUpdate() },
                    onInstall = {
                        val ready = updateDownload as? UpdateDownloadState.Ready
                        if (ready != null) {
                            // Opens the system installer, or the "install unknown apps" settings
                            // page once when the permission is still missing.
                            ApkInstaller.install(context, ready.apkFile)
                        } else {
                            engine.downloadUpdate()
                        }
                    },
                    onDismiss = { updateDismissed = true }
                )
            }
            navHud?.let { hud ->
                NavBanner(hud = hud, message = navMessage, onStop = stopNavigation)
            }
            if (navHud == null && navMessage != null) {
                InfoBanner(text = navMessage.orEmpty())
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusChips(
                    modifier = Modifier.weight(1f),
                    permissionGranted = permissionGranted,
                    approximateOnly = approximateOnly,
                    hasFix = driver != null,
                    mock = mockEnabled,
                    fixCount = fixCount,
                    sabreStatus = sabreStatus,
                    sabreError = lastFetchError,
                    alertCount = sabreAlerts.size,
                    risk = if (settings.showRiskCounter) riskSnapshot else null,
                    onClick = {
                        when {
                            !permissionGranted -> permissionLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                            // Only approximate location: GPS speed/heading need "Precise location".
                            approximateOnly -> {
                                try {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            android.net.Uri.fromParts("package", context.packageName, null)
                                        )
                                    )
                                } catch (_: Throwable) {
                                }
                            }
                            else -> overlay = Overlay.SETTINGS
                        }
                    }
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundGlyphButton(
                        glyph = "RECENTER",
                        contentDescription = s.t("Recenter on driver", "Recentrer sur le véhicule"),
                        onClick = {
                            val point = engine.location.value?.latLon
                            if (point != null) {
                                mapController.recenter(
                                    point,
                                    if (activeNav != null) RadarWayMapController.NAVIGATION_ZOOM else null
                                )
                            }
                        }
                    )
                    RoundGlyphButton(
                        glyph = "REPORT",
                        contentDescription = s.t("Report an alert", "Signaler une alerte"),
                        onClick = { overlay = Overlay.REPORT },
                        highlighted = sabreStatus is SabreStatus.Ready
                    )
                    RoundGlyphButton(
                        glyph = "SOUND",
                        contentDescription = s.t("Spoken directions", "Indications vocales"),
                        onClick = { showVoiceSheet = true },
                        highlighted = settings.voiceMode != VoiceMode.OFF
                    )
                    // Control-hotspot heatmap: full edition only (Serein zones stay generic).
                    if (!BuildConfig.LEGAL_ZONES) {
                        RoundGlyphButton(
                            glyph = "SIREN",
                            contentDescription = s.t("Control hotspots", "Contrôles fréquents"),
                            onClick = { overlay = Overlay.HOTSPOTS },
                            highlighted = hotspotClusters.isNotEmpty()
                        )
                    }
                    RoundGlyphButton(
                        glyph = "SETTINGS",
                        contentDescription = s.t("Settings", "Réglages"),
                        onClick = { overlay = Overlay.SETTINGS }
                    )
                }
            }
        }

        // ---- compact hazard chip on the left edge (shown while the banner is collapsed) ----------
        if (hazard != null && !hazardBannerShown && overlay == Overlay.NONE && !pip) {
            HazardSideChip(
                state = hazard,
                onClick = { hazardChipOpen = true },
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 8.dp)
            )
        }

        // ---- bottom HUD: music, hazard card, nearby alerts, speed dock -------------------------
        // Everything the driver taps lives in this bottom stack. The overlays (Settings, Report,
        // Navigate), the onboarding, the spoken-directions sheet, the alert sheet and their scrims
        // are composed AFTER this block, so the Now Playing banner/handle belongs to the map HUD
        // only and can never paint over a panel or a sheet.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val playingNow = nowPlaying
            if ((nowPlayingVisible || nowPlayingPinned) && playingNow != null && settings.nowPlayingBanner) {
                NowPlayingBanner(
                    item = playingNow,
                    onPrevious = { MediaSessionHub.previous() },
                    onPlayPause = { MediaSessionHub.playPause() },
                    onNext = { MediaSessionHub.next() },
                    onCollapse = {
                        nowPlayingPinned = false
                        nowPlayingVisible = false
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (playingNow != null && settings.nowPlayingBanner) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    NowPlayingHandle(
                        onClick = {
                            nowPlayingPinned = true
                            nowPlayingVisible = true
                        }
                    )
                }
            }
            if (overlay == Overlay.NONE && hazard != null && hazardBannerShown) {
                HazardBanner(
                    state = hazard,
                    response = alertResponses[hazard.alert.dedupeKey()],
                    canRespond = canRespondTo(hazard.alert),
                    muted = !settings.isBeepEnabledFor(hazard.alert.type) ||
                        mutedKeys.contains(hazard.alert.dedupeKey()),
                    onHere = { onHere(hazard.alert) },
                    onNotHere = { onNotHere(hazard.alert) },
                    onMute = { onMuteAlert(hazard.alert) },
                    confirmedAgo = alertAgeText(hazard.alert, LocalUiStrings.current)
                )
            }
            if (proximityStates.isNotEmpty() && overlay == Overlay.NONE) {
                ProximityPanel(
                    states = proximityStates,
                    isMuted = { alert ->
                        !settings.isBeepEnabledFor(alert.type) || mutedKeys.contains(alert.dedupeKey())
                    },
                    onMute = onMuteAlert,
                    onOpen = { alert -> selectedAlertKey = alert.dedupeKey() }
                )
            }
            SpeedHud(
                speedKmh = speedKmh,
                limitKmh = if (settings.speedLimitLookupEnabled) speedLimit?.limitKmh else null,
                limitRoad = speedLimit?.roadName,
                overspeeding = overspeeding,
                navigating = activeNav != null,
                etaText = navHud?.let { formatEta(it.remainingSeconds) },
                walking = activeNav?.plan?.mode == TravelMode.WALKING,
                remainingText = navHud?.let { formatDistance(it.remainingMeters) },
                onSearch = if (navHud == null && overlay == Overlay.NONE) {
                    { overlay = Overlay.NAVIGATE }
                } else {
                    null
                }
            )
        }

        // ---- overlays ------------------------------------------------------------------------
        when (overlay) {
            Overlay.SETTINGS -> DriverStateHost(engine) { driverProfiles, currentDriverId, driverStats ->
                SettingsScreen(
                    settings = settings,
                    appVersion = versionName,
                    sabreStatus = sabreStatus,
                    plugins = plugins,
                    activePlugin = activePlugin,
                    datasetLabel = radarDatasetLabel(datasetMeta),
                datasetLastUpdate = isoDatePart(datasetMeta.updated)
                    .ifEmpty { isoDatePart(datasetMeta.fetchedAt) }
                    .ifEmpty { LocalUiStrings.current.t("unknown", "inconnu") },
                onSetting = onSetting,
                onSelectPlugin = onSelectPlugin,
                onRefreshPlugins = onRefreshPlugins,
                onConnectPlugin = onConnectPlugin,
                onTestBeep = onTestBeep,
                onBack = { overlay = Overlay.NONE },
                fusedLocationAvailable = fusedAvailable,
                voiceOptions = voiceOptions,
                selectedVoice = settings.voiceName,
                onSelectVoice = { id -> onSetting(settings.copy(voiceName = id)) },
                onTestVoice = { engine.testVoice() },
                updateStatus = updateStatus,
                updateChecking = updateChecking,
                onCheckUpdate = { engine.checkForUpdatesNow() },
                updateInfo = updateInfo,
                updateDownload = updateDownload,
                onDownloadUpdate = { engine.downloadUpdate() },
                onInstallUpdate = {
                    val ready = updateDownload as? UpdateDownloadState.Ready
                    if (ready != null) ApkInstaller.install(context, ready.apkFile)
                },
                updateToken = settings.updateCheckToken,
                onUpdateTokenChange = { token ->
                    onSetting(settings.copy(updateCheckToken = token.trim().takeIf { it.isNotBlank() }))
                },
                poiIndexStatus = poiIndexStatus,
                poiIndexDownload = poiIndexDownload,
                onDownloadPoiIndex = { engine.downloadPoiIndex() },
                onDeletePoiIndex = { engine.deletePoiIndex() },
                notificationAccessGranted = notificationAccessGranted,
                onOpenNotificationAccess = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Throwable) {
                    }
                },
                driverProfiles = driverProfiles,
                currentDriverId = currentDriverId,
                driverStats = driverStats,
                onAddDriverProfile = { name, color -> engine.addDriverProfile(name, color) },
                onRenameDriverProfile = { id, name -> engine.renameDriverProfile(id, name) },
                onDeleteDriverProfile = { id -> engine.deleteDriverProfile(id) },
                onSetCurrentDriver = { id -> engine.setCurrentDriver(id) },
                onOpenLeaderboard = { overlay = Overlay.LEADERBOARD }
            )
            }

            Overlay.LEADERBOARD -> DriverStateHost(engine) { driverProfiles, _, driverStats ->
                LeaderboardScreen(
                    profiles = driverProfiles,
                    stats = driverStats,
                    onBack = { overlay = Overlay.SETTINGS }
                )
            }

            Overlay.REPORT -> ReportScreen(
                location = driver,
                activePlugin = activePlugin,
                sabreStatus = sabreStatus,
                onSendReport = onSendReport,
                onBack = { overlay = Overlay.NONE }
            )

            Overlay.NAVIGATE -> NavigationScreen(
                origin = driver?.let { LatLon(it.lat, it.lon) },
                settings = settings,
                geocoding = engine.geocoding,
                photon = engine.photon,
                router = engine.router,
                poiIndex = engine.poiIndex,
                fuelPrices = engine.fuelPrices,
                riskPer100Km = onBuildRisk,
                riskPointsOn = { candidate -> engine.riskPointsOn(candidate) },
                hotspotClusters = if (BuildConfig.LEGAL_ZONES) emptyList() else hotspotClusters,
                onSettingsChange = onSetting,
                onStartNavigation = onStartNavigation,
                onBack = { overlay = Overlay.NONE },
                roadClosures = sabreAlerts
                    .filter { it.type.isRoadClosure && it.lat.isFinite() && it.lon.isFinite() }
                    .map { LatLon(it.lat, it.lon) }
            )

            Overlay.HOTSPOTS -> {
                val uiScope = rememberCoroutineScope()
                HotspotScreen(
                    events = hotspotEvents,
                    clusters = hotspotClusters,
                    driver = driver?.let { LatLon(it.lat, it.lon) },
                    onBack = { overlay = Overlay.NONE },
                    onClear = { uiScope.launch { engine.clearHotspots() } }
                )
            }

            Overlay.NONE -> Unit
        }

        // ---- first-run onboarding / permissions -------------------------------------------------
        if (!settings.onboardingDone) {
            OnboardingScreen(
                appVersion = versionName,
                locationGranted = permissionGranted,
                preciseLocation = permissionGranted && !approximateOnly,
                notificationsGranted = notificationsGranted,
                batteryOptimizationIgnored = batteryUnrestricted,
                onRequestLocation = {
                    permissionLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                },
                onRequestNotifications = {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationsLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    } catch (_: Throwable) {
                    }
                },
                onOpenBatterySettings = {
                    try {
                        context.startActivity(
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Throwable) {
                    }
                },
                onDone = { onSetting(settings.copy(onboardingDone = true)) }
            )
        }

        // ---- Spoken directions sheet (map screen) ----------------------------------------------
        if (showVoiceSheet && !pip) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { showVoiceSheet = false }
            )
            Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                SpokenDirectionsPanel(
                    mode = settings.voiceMode,
                    voiceName = settings.voiceName,
                    voiceOptions = voiceOptions,
                    onModeSelect = { mode -> onSetting(settings.withVoiceMode(mode)) },
                    onVoiceSelect = { id -> onSetting(settings.copy(voiceName = id?.trim()?.takeIf { it.isNotBlank() })) },
                    onDismiss = { showVoiceSheet = false }
                )
            }
        }

        // ---- Alert info card (tap on a map marker) ---------------------------------------------
        val tappedAlert = selectedAlertKey?.let { key -> engine.alertByKey(key) }
        if (tappedAlert != null && !pip) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    .clickable { selectedAlertKey = null }
            )
            Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                val fromSabre = tappedAlert.origin == SabreAlert.Origin.SABRE
                AlertInfoSheet(
                    info = alertCardInfo(tappedAlert, driver, LocalUiStrings.current),
                    onDismiss = { selectedAlertKey = null },
                    // One less tap while driving: an accepted "here" / "not here" closes the card.
                    onConfirm = if (fromSabre && canRespondTo(tappedAlert)) ({
                        if (onHere(tappedAlert)) selectedAlertKey = null
                    }) else null,
                    onNotHere = if (fromSabre) ({
                        if (onNotHere(tappedAlert)) selectedAlertKey = null
                    }) else null,
                    onMute = { onMuteAlert(tappedAlert) }
                )
            }
        }
        } // !pip

        // ---- Driver Score trip-end popup --------------------------------------------------------
        if (!pip) TripReviewHost(engine)
    }
    }
    } // RadarWayTheme
}

// ---------------------------------------------------------------------------------------------
// Driver Score hosts (collect the score flows here, never in the RadarWayApp root)
// ---------------------------------------------------------------------------------------------

/**
 * Collects the Driver Score store flows (profiles, current driver, averages) and hands them to
 * [content]: only the Driving Score panel and the leaderboard subscribe, so the map HUD and the
 * rest of the root never recompose when the store changes.
 */
@Composable
private fun DriverStateHost(
    engine: DriveEngine,
    content: @Composable (
        profiles: List<DriverProfile>,
        currentId: String?,
        stats: List<DriverProfileStats>
    ) -> Unit
) {
    val profiles by engine.driverProfiles.collectAsStateWithLifecycle()
    val currentId by engine.currentDriverId.collectAsStateWithLifecycle()
    val stats by engine.driverStats.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { engine.refreshDriverStats() }
    content(profiles, currentId, stats)
}

/** End-of-trip popup host: shows the review dialog whenever the engine has a finished trip. */
@Composable
private fun TripReviewHost(engine: DriveEngine) {
    val review by engine.tripReview.collectAsStateWithLifecycle()
    val profiles by engine.driverProfiles.collectAsStateWithLifecycle()
    val trip = review ?: return
    TripReviewDialog(
        trip = trip,
        profiles = profiles,
        onKeep = { engine.dismissTripReview() },
        onReassign = { profileId -> engine.reassignTripReview(profileId) },
        onDiscard = { engine.discardTripReview() }
    )
}

// ---------------------------------------------------------------------------------------------
// HUD building blocks
// ---------------------------------------------------------------------------------------------

/**
 * Compact row of glass status chips (SABRE link, risk, GPS state). Tapping any chip runs the same
 * action as the old status strip: grant the permission, open the app's system settings page for
 * Precise location, or open RadarWay settings.
 */
@Composable
private fun StatusChips(
    permissionGranted: Boolean,
    approximateOnly: Boolean,
    hasFix: Boolean,
    mock: Boolean,
    fixCount: Int,
    sabreStatus: SabreStatus,
    sabreError: String?,
    alertCount: Int,
    risk: RiskSnapshot?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val sabreColor = when (sabreStatus) {
        is SabreStatus.Ready -> LevelColors.GREEN
        is SabreStatus.Handshaking -> LevelColors.YELLOW
        is SabreStatus.Error -> LevelColors.RED
        SabreStatus.Idle -> Color(0xFF8C8577)
    }
    val sabreText = when (sabreStatus) {
        is SabreStatus.Ready -> s.t(
            "${sabreStatus.plugin.name} · $alertCount alert${if (alertCount == 1) "" else "s"}",
            "${sabreStatus.plugin.name} · $alertCount alerte${if (alertCount > 1) "s" else ""}"
        )
        is SabreStatus.Handshaking -> s.t("SABRE connecting…", "Connexion SABRE…")
        is SabreStatus.Error -> "SABRE: ${sabreStatus.message}"
        SabreStatus.Idle -> s.t("SABRE off", "SABRE désactivé")
    }
    val sabreContent = if (sabreStatus is SabreStatus.Error) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            !permissionGranted -> StatusChip(
                text = s.t(
                    "Location permission required — tap to grant",
                    "Autorisation de localisation requise — appuyez pour l'accorder"
                ),
                dotColor = LevelColors.ORANGE,
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
            approximateOnly -> StatusChip(
                text = s.t(
                    "Approximate location only — tap to enable Precise location",
                    "Localisation approximative — appuyez pour activer la localisation précise"
                ),
                dotColor = LevelColors.ORANGE,
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
            !hasFix -> StatusChip(
                text = if (mock) {
                    s.t("Mock GPS · waiting for fix", "GPS simulé · en attente du signal")
                } else {
                    s.t("Waiting for GPS…", "En attente du GPS…")
                },
                dotColor = LevelColors.YELLOW,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
            mock -> StatusChip(
                text = s.t("MOCK · $fixCount fixes", "SIMULÉ · $fixCount positions"),
                dotColor = LevelColors.YELLOW,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusChip(
                text = sabreText,
                dotColor = sabreColor,
                content = sabreContent,
                onClick = onClick,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (risk != null) {
                StatusChip(
                    text = s.t(
                        "Risk ${risk.score} · ${riskWord(risk.level, s)}",
                        "Risque ${risk.score} · ${riskWord(risk.level, s)}"
                    ),
                    dotColor = LevelColors.color(risk.level),
                    onClick = onClick
                )
            }
        }
        if (!sabreError.isNullOrBlank()) {
            StatusChip(
                text = sabreError,
                dotColor = MaterialTheme.colorScheme.error,
                content = MaterialTheme.colorScheme.error,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/**
 * Sign tag with a coloured status dot; the whole tag is tappable. Signage style: white plate with
 * a 6 dp corner, 1.5 dp ink outline and a 2 dp hard ink shadow.
 */
@Composable
private fun StatusChip(
    text: String,
    dotColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = RW.plate,
    content: Color = MaterialTheme.colorScheme.onSurface
) {
    val shape = RW.chipCorner
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier.clip(shape).clickable(onClick = onClick),
            shape = shape,
            color = container,
            contentColor = content,
            border = RW.tagBorder
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(dotColor, CircleShape)
                        .border(1.5.dp, ink, CircleShape)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun riskWord(level: com.radarway.app.core.ProximityLevel, s: UiStrings): String = when (level) {
    com.radarway.app.core.ProximityLevel.GREEN -> s.t("Low", "Faible")
    com.radarway.app.core.ProximityLevel.YELLOW -> s.t("Moderate", "Modéré")
    com.radarway.app.core.ProximityLevel.ORANGE -> s.t("High", "Élevé")
    com.radarway.app.core.ProximityLevel.RED -> s.t("Very high", "Très élevé")
}

/** "Confirmed 5 min ago" / "Reported 2 h ago" for the alert banner, or null without timestamps. */
private fun alertAgeText(alert: SabreAlert, s: UiStrings, nowMs: Long = System.currentTimeMillis()): String? {
    val ts = alert.confirmTs ?: alert.reportTs
    if (ts <= 0L) return null
    val ageMin = ((nowMs - ts) / 60_000L).coerceAtLeast(0L)
    val label = if (alert.confirmTs != null) s.t("Confirmed", "Confirmé") else s.t("Reported", "Signalé")
    return when {
        ageMin < 1 -> s.t("$label just now", "$label à l'instant")
        ageMin < 60 -> s.t("$label $ageMin min ago", "$label il y a $ageMin min")
        ageMin < 60 * 24 -> s.t("$label ${ageMin / 60} h ago", "$label il y a ${ageMin / 60} h")
        else -> s.t("$label ${ageMin / (60 * 24)} d ago", "$label il y a ${ageMin / (60 * 24)} j")
    }
}

/**
 * Big banner when a police report or a speed camera is inside the proximity rings, with clean
 * "Here" (SABRE confirm) / "Not here" (SABRE discard) answers and a one-tap mute for the alert
 * type (Highway Radar style).
 */
@Composable
private fun HazardBanner(
    state: ProximityState,
    response: Boolean?,
    canRespond: Boolean,
    muted: Boolean,
    onHere: () -> Unit,
    onNotHere: () -> Unit,
    onMute: () -> Unit,
    confirmedAgo: String? = null
) {
    val s = LocalUiStrings.current
    val color = LevelColors.color(state.level)
    val isCamera = state.alert.category == AlertCategory.CAMERA
    val title = when {
        isCamera && state.alert.origin == SabreAlert.Origin.OFFICIAL_CSV -> s.t("SPEED CAMERA", "RADAR FIXE")
        isCamera -> s.t("CAMERA REPORT", "RADAR SIGNALÉ")
        else -> s.t("POLICE", "POLICE")
    }
    val tileShape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    val tileInk = if (state.level == com.radarway.app.core.ProximityLevel.RED ||
        state.level == com.radarway.app.core.ProximityLevel.ORANGE
    ) {
        Color.White
    } else {
        Color(0xFF101418)
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Sign-yellow / level-coloured square tile with an ink outline.
            Box(modifier = Modifier.size(46.dp)) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = 2.dp, y = 2.dp)
                        .background(ink, tileShape)
                )
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = tileShape,
                    color = color,
                    contentColor = tileInk,
                    border = RW.plateBorder,
                    shadowElevation = 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        IncidentIcon(
                            type = state.alert.type,
                            modifier = Modifier.size(26.dp),
                            tint = tileInk
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOfNotNull(
                        state.alert.type.label.takeIf { it.isNotBlank() && it != title } +
                            if (state.groupCount > 1) " ×${state.groupCount}" else "",
                        state.alert.streetName.takeIf { it.isNotBlank() }
                    ).joinToString(" · ").ifEmpty { s.t("Ahead", "Devant") },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!confirmedAgo.isNullOrBlank()) {
                    Text(
                        text = confirmedAgo,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatDistance(state.distanceMeters),
                fontSize = 26.sp,
                fontWeight = FontWeight.Black
            )
            Spacer(Modifier.width(8.dp))
            if (muted) {
                Surface(
                    shape = RW.chipCorner,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    border = RW.tagBorder
                ) {
                    Text(
                        text = s.t("MUTED", "SOURDINE"),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                    )
                }
            } else {
                MuteAction(
                    container = MaterialTheme.colorScheme.surfaceContainerHighest,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                    description = s.t(
                        "Mute this ${state.alert.type.label} until passed",
                        "Mettre ${state.alert.type.label} en sourdine jusqu'au passage"
                    ),
                    onClick = onMute
                )
            }
        }
        if (response != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = if (response) {
                    s.t("You said it's here", "Vous avez répondu : ici")
                } else {
                    s.t("You said it's not there", "Vous avez répondu : pas là")
                },
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
            )
        } else if (canRespond) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AnswerButton(
                    text = s.t("Here", "Ici"),
                    glyph = "CHECK",
                    container = MaterialTheme.colorScheme.primary,
                    content = MaterialTheme.colorScheme.onPrimary,
                    onClick = onHere,
                    modifier = Modifier.weight(1f),
                    heightDp = 52
                )
                AnswerButton(
                    text = s.t("Not here", "Pas là"),
                    glyph = "CLOSE",
                    container = MaterialTheme.colorScheme.surface,
                    content = MaterialTheme.colorScheme.onSurface,
                    border = RW.plateBorder,
                    onClick = onNotHere,
                    modifier = Modifier.weight(1f),
                    heightDp = 52
                )
            }
        }
    }
}

/** Sign-plate answer button with a small glyph ("Here" ✓ / "Not here" ✕): ink outline + hard shadow. */
@Composable
private fun AnswerButton(
    text: String,
    glyph: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    heightDp: Int = 36
) {
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    val fill = if (container == Color.Transparent) MaterialTheme.colorScheme.surface else container
    Box(modifier = modifier.height(heightDp.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = content,
            border = border ?: RW.plateBorder,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                AppGlyph(
                    name = glyph,
                    modifier = Modifier.size(if (heightDp <= 32) 14.dp else 17.dp),
                    tint = content
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = text.uppercase(),
                    fontSize = if (heightDp <= 32) 12.sp else 14.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    maxLines = 1
                )
            }
        }
    }
}

/** Small square mute plate (Lucide "volume-x"). */
@Composable
private fun MuteAction(container: Color, content: Color, description: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = Modifier.size(38.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = container,
            contentColor = content,
            border = RW.tagBorder,
            shadowElevation = 0.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                AppGlyph(
                    name = "MUTE",
                    modifier = Modifier.size(17.dp),
                    tint = content,
                    contentDescription = description
                )
            }
        }
    }
}

/** Valhalla-style glyph code for a lane direction, drawn with the shared manoeuvre glyphs. */
private fun laneGlyphType(direction: LaneDirection): Int = when (direction) {
    LaneDirection.LEFT, LaneDirection.SHARP_LEFT -> ManeuverType.LEFT
    LaneDirection.SLIGHT_LEFT -> ManeuverType.SLIGHT_LEFT
    LaneDirection.SLIGHT_RIGHT -> ManeuverType.SLIGHT_RIGHT
    LaneDirection.RIGHT, LaneDirection.SHARP_RIGHT -> ManeuverType.RIGHT
    LaneDirection.U_TURN -> ManeuverType.U_TURN_LEFT
    LaneDirection.MERGE -> ManeuverType.MERGE
    else -> ManeuverType.CONTINUE
}

/**
 * Navigation guidance board (sign blue): white manoeuvre tile with ink glyph, distance, instruction,
 * optional THEN row + lanes, remaining time / ETA and the Stop plate.
 */
@Composable
private fun NavBanner(hud: NavHud, message: String?, onStop: () -> Unit) {
    val s = LocalUiStrings.current
    val board = MaterialTheme.colorScheme.primary
    val onBoard = MaterialTheme.colorScheme.onPrimary
    val ink = MaterialTheme.colorScheme.outline
    val tileShape = RoundedCornerShape(8.dp)
    val dim = onBoard.copy(alpha = 0.82f)
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        color = board,
        contentColor = onBoard,
        padding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            // Sign tile: white in daylight (glyph in ink), inverted in the night variant.
            Box(modifier = Modifier.size(62.dp)) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .offset(x = 2.dp, y = 2.dp)
                        .background(ink, tileShape)
                )
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    shape = tileShape,
                    color = onBoard,
                    contentColor = ink,
                    border = RW.plateBorder,
                    shadowElevation = 0.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        ManeuverGlyph(
                            type = hud.maneuverType,
                            modifier = Modifier.size(36.dp),
                            tint = ink
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatDistance(hud.distanceToManeuverMeters),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Black,
                    color = onBoard
                )
                Text(
                    text = hud.instruction,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = onBoard,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            NavStopButton(onClick = onStop)
        }
        hud.nextInstruction?.let { next ->
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.5.dp).background(onBoard.copy(alpha = 0.35f)))
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = s.t("THEN", "PUIS"),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 1.2.sp,
                    color = dim
                )
                Spacer(Modifier.width(8.dp))
                ManeuverGlyph(
                    type = hud.nextManeuverType,
                    modifier = Modifier.size(18.dp),
                    tint = onBoard
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = next,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = dim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        val displayLanes = hud.lanes.displayLanes
        if (displayLanes.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for (lane in displayLanes.take(6)) {
                    val tint = if (lane.active) onBoard else onBoard.copy(alpha = 0.45f)
                    ManeuverGlyph(
                        type = laneGlyphType(lane.directions.firstOrNull() ?: LaneDirection.STRAIGHT),
                        modifier = Modifier.size(22.dp),
                        tint = tint
                    )
                }
                if (!hud.laneSign.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = hud.laneSign.orEmpty(),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = onBoard,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.5.dp).background(onBoard.copy(alpha = 0.35f)))
        Spacer(Modifier.height(8.dp))
        val eta = formatEta(hud.remainingSeconds)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(hud.remainingSeconds),
                fontSize = 16.sp,
                fontWeight = FontWeight.Black,
                color = onBoard
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = s.t("· ${formatDistance(hud.remainingMeters)} · ETA $eta", "· ${formatDistance(hud.remainingMeters)} · arrivée $eta"),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (hud.offRoute) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RW.chipCorner,
                    color = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                    border = BorderStroke(1.5.dp, ink)
                ) {
                    Text(
                        text = s.t("OFF ROUTE", "HORS ITINÉRAIRE"),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.6.sp,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
        if (!message.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = message,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = dim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** "STOP" plate on the navigation board: onPrimary plate, ink outline, hard shadow, uppercase label. */
@Composable
private fun NavStopButton(onClick: () -> Unit) {
    val s = LocalUiStrings.current
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    val fill = MaterialTheme.colorScheme.onPrimary
    Box(modifier = Modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            shape = shape,
            color = fill,
            contentColor = ink,
            border = RW.tagBorder,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    tint = ink,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = s.t("STOP", "ARRÊTER"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                    color = ink
                )
            }
        }
    }
}

/** Sign plate carrying the neutral navigation message ("Calculating route…", errors, hints). */
@Composable
private fun InfoBanner(text: String) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Bottom dock plate: big speed + road name, the speed-limit roundel, then either the sign-blue
 * "WHERE TO?" plate (free driving: the search lives in the thumb zone) or the ETA block (navigation).
 * On foot ([walking]): remaining distance + "on foot" instead of the speedometer, no speed-limit
 * roundel, no over-limit flag.
 */
@Composable
private fun SpeedHud(
    speedKmh: Double?,
    limitKmh: Int?,
    limitRoad: String?,
    overspeeding: Boolean,
    navigating: Boolean,
    etaText: String?,
    onSearch: (() -> Unit)?,
    walking: Boolean = false,
    remainingText: String? = null
) {
    val s = LocalUiStrings.current
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = when {
                            walking -> remainingText ?: "—"
                            else -> speedKmh?.roundToInt()?.toString() ?: "—"
                        },
                        fontSize = if (walking) 30.sp else 38.sp,
                        fontWeight = FontWeight.Black,
                        color = if (!walking && overspeeding) LevelColors.RED else MaterialTheme.colorScheme.onSurface
                    )
                    if (!walking) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "km/h",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }
                }
                Text(
                    text = when {
                        walking -> s.t("On foot", "À pied")
                        limitKmh == null -> s.t("Speed limit unknown", "Limite inconnue")
                        limitRoad != null -> limitRoad
                        else -> ""
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!walking && overspeeding) {
                Text(
                    text = s.t("OVER\nLIMIT", "EXCÈS\nDE VITESSE"),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = LevelColors.RED,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            if (!walking) SpeedLimitSign(limitKmh = limitKmh, highlighted = overspeeding)
            if (onSearch != null) {
                Spacer(Modifier.width(12.dp))
                DockSearchButton(onClick = onSearch)
            } else if (etaText != null) {
                Spacer(Modifier.width(14.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = etaText,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = s.t("ETA", "ARRIVÉE"),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.4.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** Sign-blue "WHERE TO?" plate on the bottom dock: opens the route planner. */
@Composable
private fun DockSearchButton(onClick: () -> Unit) {
    val s = LocalUiStrings.current
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = Modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 3.dp, y = 3.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            border = RW.plateBorder,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s.t("WHERE TO?", "OÙ ALLER ?"),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                )
            }
        }
    }
}

/** Round European speed-limit sign: white disc, red ring, black number (grey dash when unknown). */
@Composable
private fun SpeedLimitSign(limitKmh: Int?, highlighted: Boolean) {
    val transition = rememberInfiniteTransition(label = "limitPulse")
    val pulse by transition.animateFloat(
        initialValue = 0.72f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 520),
            repeatMode = RepeatMode.Reverse
        ),
        label = "limitPulseAlpha"
    )
    val pulseAlpha = if (highlighted) pulse else 1f
    if (limitKmh == null) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .alpha(pulseAlpha)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
                .border(width = 4.dp, color = MaterialTheme.colorScheme.outlineVariant, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "—",
                fontSize = 18.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        val ringColor = LevelColors.RED
        Box(
            modifier = Modifier
                .size(48.dp)
                .alpha(pulseAlpha)
                .background(Color.White, CircleShape)
                .border(width = 5.dp, color = ringColor, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = limitKmh.toString(),
                fontSize = if (limitKmh >= 100) 16.sp else 20.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFF101418)
            )
        }
    }
}

/**
 * Compact "Nearby alerts" sign plate above the speed dock: nearest alert (square icon tile, label,
 * distance, one-tap mute) and the total count. Tapping the plate opens the full alert info card.
 */
@Composable
private fun ProximityPanel(
    states: List<ProximityState>,
    isMuted: (SabreAlert) -> Boolean,
    onMute: (SabreAlert) -> Unit,
    onOpen: (SabreAlert) -> Unit
) {
    val s = LocalUiStrings.current
    val nearest = states.firstOrNull() ?: return
    val alert = nearest.alert
    val levelColor = LevelColors.color(nearest.level)
    val muted = isMuted(alert)
    val total = states.sumOf { it.groupCount }
    val tileShape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    val glyphInk = when {
        muted -> MaterialTheme.colorScheme.onSurfaceVariant
        nearest.level == ProximityLevel.RED || nearest.level == ProximityLevel.ORANGE -> Color.White
        else -> Color(0xFF101418)
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        onClick = { onOpen(alert) },
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        if (muted) MaterialTheme.colorScheme.surfaceContainerHighest else levelColor,
                        tileShape
                    )
                    .border(2.dp, ink, tileShape),
                contentAlignment = Alignment.Center
            ) {
                IncidentIcon(
                    type = alert.type,
                    modifier = Modifier.size(20.dp),
                    tint = glyphInk
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = alert.type.label +
                        (if (nearest.groupCount > 1) " ×${nearest.groupCount}" else "") +
                        (if (muted) s.t(" (muted)", " (sourdine)") else ""),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = if (muted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = s.t("Nearby alerts ($total)", "Alertes à proximité ($total)"),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatDistance(nearest.distanceMeters),
                fontSize = 15.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (!muted) {
                Spacer(Modifier.width(8.dp))
                MuteAction(
                    container = MaterialTheme.colorScheme.surfaceContainerHighest,
                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                    description = s.t(
                        "Mute this ${alert.type.label} until passed",
                        "Mettre ${alert.type.label} en sourdine jusqu'au passage"
                    ),
                    onClick = { onMute(alert) }
                )
            }
        }
    }
}

/**
 * Diamond hazard chip on the left edge once the hazard card has collapsed: a rotated
 * level-coloured (sign yellow / blue…) diamond with 2 dp ink outline and the distance plate
 * beneath it. Tapping it re-opens the hazard card for a few seconds.
 */
@Composable
private fun HazardSideChip(
    state: ProximityState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val color = LevelColors.color(state.level)
    val ink = MaterialTheme.colorScheme.outline
    val diamond = RoundedCornerShape(4.dp)
    val glyphInk = if (state.level == ProximityLevel.RED || state.level == ProximityLevel.ORANGE) {
        Color.White
    } else {
        Color(0xFF101418)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .offset(x = 2.dp, y = 2.dp)
                    .rotate(45f)
                    .background(ink, diamond)
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .rotate(45f)
                    .background(color, diamond)
                    .border(2.dp, ink, diamond),
                contentAlignment = Alignment.Center
            ) {
                Box(modifier = Modifier.rotate(-45f), contentAlignment = Alignment.Center) {
                    IncidentIcon(
                        type = state.alert.type,
                        modifier = Modifier.size(20.dp),
                        tint = glyphInk
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Surface(
            shape = RW.chipCorner,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = RW.tagBorder,
            shadowElevation = 0.dp
        ) {
            Text(
                text = formatDistance(state.distanceMeters) +
                    (if (state.groupCount > 1) " ×${state.groupCount}" else ""),
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.4.sp,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
// ---------------------------------------------------------------------------------------------
// Formatting helpers
// ---------------------------------------------------------------------------------------------

private const val FRAME_MS: Long = 33L

/** Fixed map zoom while navigating on foot (close enough to read street names, no driving zoom). */
private const val WALKING_ZOOM: Double = 17.2

/** Below this speed the free-mode cursor is not snapped to the road (walking pace). */
private const val MIN_SNAP_SPEED_KMH: Double = 12.0

private fun speedKmhOf(speedMps: Float?): Double? {
    val value = speedMps ?: return null
    if (!value.isFinite() || value < 0f || value > 120f) return null
    return value * 3.6
}

private fun formatDistance(meters: Double): String {
    if (!meters.isFinite()) return "—"
    return if (meters >= 1000.0) {
        String.format(Locale.ROOT, "%.1f km", meters / 1000.0)
    } else {
        "${meters.roundToInt()} m"
    }
}

private fun formatDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return "0 min"
    val totalMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours <= 0) "$minutes min" else "$hours h $minutes min"
}

/**
 * Update-available banner: tap to download the newer APK inside the app (progress shown), then
 * tap again when it is downloaded to open the system installer; × dismisses the notice.
 */
@Composable
private fun UpdateBanner(
    info: UpdateInfo,
    state: UpdateDownloadState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onDismiss: () -> Unit
) {
    val downloading = state as? UpdateDownloadState.Downloading
    val ready = state as? UpdateDownloadState.Ready
    val failed = state as? UpdateDownloadState.Failed
    val s = LocalUiStrings.current
    val subtitle = when {
        downloading != null -> {
            val fraction = downloading.fraction
            if (fraction >= 0f) {
                s.t(
                    "Downloading v${info.version}… ${(fraction * 100).roundToInt()}%",
                    "Téléchargement de la v${info.version}… ${(fraction * 100).roundToInt()} %"
                )
            } else {
                s.t("Downloading v${info.version}…", "Téléchargement de la v${info.version}…")
            }
        }
        ready != null -> s.t(
            "Downloaded — tap to install v${ready.version}",
            "Téléchargé — appuyez pour installer la v${ready.version}"
        )
        failed != null -> s.t("Download failed — tap to retry", "Échec du téléchargement — appuyez pour réessayer")
        else -> s.t("Tap to download & install v${info.version}", "Appuyez pour télécharger et installer la v${info.version}")
    }
    val onClick: (() -> Unit)? = when {
        downloading != null -> null
        ready != null -> onInstall
        else -> onDownload
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        onClick = onClick,
        padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(8.dp))
                    .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                AppGlyph(
                    name = "REFRESH",
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.t("Update available: v${info.version}", "Mise à jour disponible : v${info.version}"),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (downloading != null) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { if (downloading.fraction >= 0f) downloading.fraction else 0f },
                        modifier = Modifier.fillMaxWidth().height(4.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = if (failed != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = s.t("Dismiss update notice", "Ignorer l'avis de mise à jour"),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onDismiss)
            )
        }
    }
}

/** True when notifications are enabled for the app (always true below API 33 unless blocked). */
private fun notificationsEnabled(context: Context): Boolean = try {
    NotificationManagerCompat.from(context).areNotificationsEnabled()
} catch (_: Throwable) {
    true
}

/** True when the app is exempt from battery optimisation (or the check is unavailable). */
private fun ignoringBatteryOptimizations(context: Context): Boolean = try {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
} catch (_: Throwable) {
    true
}

/**
 * Builds the map-alert info card model for [alert] seen from [driver]: title from the alert type,
 * live distance, street name, report age / reporter, confirmation (thumbs-up) count, source label
 * and the camera speed limit when known.
 */
private fun alertCardInfo(alert: SabreAlert, driver: DriverLocation?, s: UiStrings): AlertCardInfo {
    val now = System.currentTimeMillis()
    val distance = driver?.let {
        Geo.distanceMeters(LatLon(it.lat, it.lon), LatLon(alert.lat, alert.lon))
    }
    val street = alert.streetName.trim().takeIf { it.isNotEmpty() }
    val fromSabre = alert.origin == SabreAlert.Origin.SABRE
    return AlertCardInfo(
        alertType = alert.type,
        title = alert.type.label,
        distanceMeters = distance,
        locationLine = street,
        ageText = AlertInfoFormat.ageText(alert.reportTs, now),
        reporterText = if (fromSabre) AlertInfoFormat.reporterText(null) else null,
        confirmations = alert.nConfirmations,
        sourceLabel = when (alert.origin) {
            SabreAlert.Origin.SABRE -> if (alert.source.isBlank()) "SABRE" else "${alert.source} · SABRE"
            SabreAlert.Origin.OFFICIAL_CSV ->
                if (alert.type == AlertType.ZONE_CONTROL) {
                    s.t("Official dataset", "Jeu de données officiel")
                } else {
                    s.t("Official radar", "Radar officiel")
                }
            SabreAlert.Origin.LOCAL_REPORT -> s.t("Your report", "Votre signalement")
        },
        speedLimitKmh = alert.speedLimitKmh
    )
}

/** Opens an external https URL (release page / APK) in the browser; ignores failures. */
private fun openUrl(context: Context, url: String?) {    if (url.isNullOrBlank()) return
    try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    } catch (_: Throwable) {
    }
}

private fun formatEta(remainingSeconds: Double): String {
    if (!remainingSeconds.isFinite() || remainingSeconds <= 0.0) return "--:--"
    return try {
        SimpleDateFormat("HH:mm", Locale.getDefault())
            .format(Date(System.currentTimeMillis() + (remainingSeconds * 1000.0).toLong()))
    } catch (_: Throwable) {
        "--:--"
    }
}
