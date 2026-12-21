package com.radarway.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.GeomagneticField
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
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
import androidx.core.app.NotificationManagerCompat
import com.radarway.app.audio.AlertBeeper
import com.radarway.app.audio.BeeperPolicy
import com.radarway.app.audio.ProximityEngine
import com.radarway.app.audio.ProximityState
import com.radarway.app.audio.TtsSpeaker
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertRelevance
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.OverspeedGuard
import com.radarway.app.core.OverspeedSignal
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarDatasetMeta
import com.radarway.app.core.RiskModel
import com.radarway.app.core.RiskSnapshot
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.SnapMath
import com.radarway.app.core.dedupeKey
import com.radarway.app.data.RadarRepository
import com.radarway.app.data.SettingsStore
import com.radarway.app.data.SpeedLimit
import com.radarway.app.data.SpeedLimitProvider
import com.radarway.app.data.UpdateChecker
import com.radarway.app.data.UpdateInfo
import com.radarway.app.data.isoDatePart
import com.radarway.app.data.radarDatasetLabel
import com.radarway.app.location.DeviceHeadingSensor
import com.radarway.app.location.DriverLocationProvider
import com.radarway.app.map.DriverCursorAnimator
import com.radarway.app.map.RadarWayMapController
import com.radarway.app.nav.GeocodingClient
import com.radarway.app.nav.NavMath
import com.radarway.app.nav.PhotonClient
import com.radarway.app.nav.RouteCandidate
import com.radarway.app.nav.RouteOption
import com.radarway.app.nav.RoutePlan
import com.radarway.app.nav.RouteQuery
import com.radarway.app.nav.RouteMath
import com.radarway.app.nav.TravelMode
import com.radarway.app.nav.VoiceAnnouncer
import com.radarway.app.nav.ValhallaRouter
import com.radarway.app.nav.maneuverSentence
import com.radarway.app.nav.testSentence
import com.radarway.app.sabre.AndroidPluginInventory
import com.radarway.app.sabre.AndroidPluginLauncher
import com.radarway.app.sabre.AndroidSabreTransport
import com.radarway.app.sabre.SabreHost
import com.radarway.app.sabre.SabreStatus
import com.radarway.app.service.DriveNotificationContent
import com.radarway.app.service.DriveService
import com.radarway.app.ui.AppGlyph
import com.radarway.app.ui.GlassPanel
import com.radarway.app.ui.IncidentIcon
import com.radarway.app.ui.LevelColors
import com.radarway.app.ui.ManeuverGlyph
import com.radarway.app.ui.NavigationScreen
import com.radarway.app.ui.OnboardingScreen
import com.radarway.app.ui.RW
import com.radarway.app.ui.RoundGlyphButton
import com.radarway.app.ui.RWSectionLabel
import com.radarway.app.ui.RadarWayTheme
import com.radarway.app.ui.ReportScreen
import com.radarway.app.ui.SettingsScreen
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapView

/**
 * Single-activity host of RadarWay.
 *
 *  - The MapLibre [MapView] is created once and stays composed; Settings, Report and Navigate are
 *    full-size overlays on top of it, so returning to the map never reloads the style.
 *  - The driver cursor is interpolated by [DriverCursorAnimator] and sampled at ~30 Hz, driving the
 *    cursor arrow, the heading whisker, the proximity rings and the camera.
 *  - A 500 ms loop evaluates [ProximityEngine] (levels), [BeeperPolicy] (beeps, with speed cameras
 *    muted unless the driver is over the limit), [OverspeedGuard] (overspeed → brightness + flash)
 *    and [RiskModel] (estimated risk counter).
 *  - A 1 s loop looks up the OpenStreetMap speed limit for the current road and advances the
 *    active navigation (instruction, remaining time, off-route detection, rerouting).
 */
class MainActivity : ComponentActivity() {

    private lateinit var provider: DriverLocationProvider
    private lateinit var beeper: AlertBeeper
    private lateinit var settingsStore: SettingsStore
    private var savedBrightness: Float = -1f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        MapLibre.getInstance(applicationContext)
        provider = DriverLocationProvider(applicationContext)
        beeper = AlertBeeper(applicationContext)
        settingsStore = SettingsStore(applicationContext)
        // Notification action "Stop": stop location tracking as well (the service stops itself).
        DriveService.stopListener = {
            runOnUiThread {
                try {
                    provider.stop()
                } catch (_: Throwable) {
                }
            }
        }
        setContent {
            // Theme mode: Automatic follows the system dark-mode setting, Day/Night force it.
            val appSettings by settingsStore.settings.collectAsStateWithLifecycle()
            val darkTheme = appSettings.themeMode.isDark(isSystemInDarkTheme())
            RadarWayTheme(darkTheme = darkTheme) {
                RadarWayApp(
                    provider = provider,
                    settingsStore = settingsStore,
                    beeper = beeper,
                    setBrightness = ::setScreenBrightness
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        provider.refreshPermission()
        provider.start()
        // Foreground service: keeps location, alerts and navigation alive while the app is in the
        // background, with a persistent notification carrying the current guidance.
        if (provider.permissionGranted.value) DriveService.start(applicationContext)
    }

    override fun onStop() {
        super.onStop()
        // The location provider deliberately keeps running here: the foreground service holds the
        // process alive so alerts and navigation continue in the background. The notification's
        // "Stop" action (or closing the app) ends it.
        setScreenBrightness(false)
    }

    override fun onDestroy() {
        DriveService.stopListener = null
        if (isFinishing) {
            DriveService.stop(applicationContext)
            try {
                provider.stop()
            } catch (_: Throwable) {
            }
        }
        try {
            beeper.release()
        } catch (_: Throwable) {
        }
        settingsStore.close()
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

private enum class Overlay { NONE, SETTINGS, REPORT, NAVIGATE }

/** Navigation session: the chosen route plus the plan it came from. */
private data class ActiveNavigation(
    val plan: RoutePlan,
    val option: RouteOption,
    val startedAtMs: Long
)

/** Values shown in the navigation instruction banner. */
private data class NavHud(
    val instruction: String,
    val distanceToManeuverMeters: Double,
    val remainingMeters: Double,
    val remainingSeconds: Double,
    val offRoute: Boolean,
    val maneuverType: Int = 0,
    val nextInstruction: String? = null
)

private class SessionCounters {
    var police: Int = 0
    var cameras: Int = 0
    val countedPolice = HashSet<String>()
    val countedCameras = HashSet<String>()
}

@Composable
private fun RadarWayApp(
    provider: DriverLocationProvider,
    settingsStore: SettingsStore,
    beeper: AlertBeeper,
    setBrightness: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val settings by settingsStore.settings.collectAsStateWithLifecycle()
    val driver by provider.location.collectAsStateWithLifecycle()
    val permissionGranted by provider.permissionGranted.collectAsStateWithLifecycle()
    val approximateOnly by provider.approximateOnly.collectAsStateWithLifecycle()
    val mockEnabled by provider.mockEnabled.collectAsStateWithLifecycle()
    val fixCount by provider.rawFixCount.collectAsStateWithLifecycle()

    // Night vs day style resolved from the ThemeMode setting (Automatic → system dark mode).
    val nightStyle = settings.themeMode.isDark(isSystemInDarkTheme())
    // Location backend toggle: Google Play Services fused provider (falls back on its own).
    LaunchedEffect(settings.useFusedLocation) { provider.setFusedEnabled(settings.useFusedLocation) }

    var overlay by remember { mutableStateOf(Overlay.NONE) }
    BackHandler(enabled = overlay != Overlay.NONE) { overlay = Overlay.NONE }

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
        provider.refreshPermission()
        provider.start()
    }
    LaunchedEffect(Unit) {
        if (!provider.hasPermission() && settings.onboardingDone) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        } else {
            provider.refreshPermission()
            provider.start()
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

    // --- Update check ---------------------------------------------------------------------------
    val updateChecker = remember { UpdateChecker() }
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateDismissed by remember { mutableStateOf(false) }
    var updateCheckNonce by remember { mutableStateOf(0) }
    var updateChecking by remember { mutableStateOf(false) }
    LaunchedEffect(settings.updateCheckUrl, settings.updateCheckToken, updateCheckNonce) {
        val url = settings.updateCheckUrl.trim()
        if (url.isEmpty()) {
            updateInfo = null
            updateStatus = null
            return@LaunchedEffect
        }
        if (updateCheckNonce == 0) delay(4_000L)
        updateChecking = true
        try {
            // The built-in token (read-only, one repository) covers normal users; the Settings
            // field is only an override for rotation without a new build.
            val token = settings.updateCheckToken?.takeIf { it.isNotBlank() }
                ?: com.radarway.app.BuildConfig.UPDATE_TOKEN.takeIf { it.isNotBlank() }
            val found = updateChecker.check(url, versionName, token)
            updateInfo = found
            updateStatus = if (found != null) {
                "Update available: v${found.version}"
            } else {
                "Up to date (v$versionName)"
            }
            if (found != null) updateDismissed = false
        } finally {
            updateChecking = false
        }
    }

    // --- Voice guidance (TTS, opt-in) ----------------------------------------------------------
    val ttsSpeaker = remember { TtsSpeaker(context) }
    val voiceAnnouncer = remember { VoiceAnnouncer() }
    var voiceOptions by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(settings.directionsLanguage, settings.voiceGuidanceEnabled, settings.voiceName) {
        val tag = settings.directionsLanguage.tag
        // Directions language drives both the Valhalla instructions and the spoken guidance.
        voiceAnnouncer.language = tag
        ttsSpeaker.setLanguage(tag)
        if (settings.voiceGuidanceEnabled) {
            ttsSpeaker.selectVoice(settings.voiceName)
            // The engine applies the language asynchronously; read the voice list once it settled.
            delay(400)
            voiceOptions = ttsSpeaker.availableVoiceIds()
        } else {
            ttsSpeaker.stop()
        }
    }
    DisposableEffect(Unit) { onDispose { ttsSpeaker.shutdown() } }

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
    val initialBuildings2d = remember { settingsStore.settings.value.buildings2d }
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

    // --- Official radar dataset ---------------------------------------------------------------
    val repository = remember { RadarRepository(context) }
    var radars by remember { mutableStateOf<List<Radar>>(emptyList()) }
    var datasetMeta by remember { mutableStateOf(RadarDatasetMeta()) }
    var datasetWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(Unit) {
        val result = withContext(Dispatchers.IO) { repository.load() }
        radars = result.radars
        datasetMeta = result.meta
        datasetWarnings = result.warnings
    }

    // --- SABRE host ---------------------------------------------------------------------------
    val sabreHost = remember {
        SabreHost(
            transport = AndroidSabreTransport(context),
            inventory = AndroidPluginInventory(context),
            scope = scope,
            launcher = AndroidPluginLauncher(context),
            hostPackage = context.packageName,
            hostName = "RadarWay"
        )
    }
    DisposableEffect(Unit) {
        onDispose {
            try {
                sabreHost.shutdown()
            } catch (_: Throwable) {
            }
        }
    }
    val plugins by sabreHost.plugins.collectAsStateWithLifecycle()
    val activePlugin by sabreHost.active.collectAsStateWithLifecycle()
    val sabreStatus by sabreHost.status.collectAsStateWithLifecycle()
    val lastFetchError by sabreHost.lastFetchError.collectAsStateWithLifecycle()
    var sabreAlerts by remember { mutableStateOf<List<SabreAlert>>(emptyList()) }
    var connectNonce by remember { mutableStateOf(0) }

    LaunchedEffect(settings.sabreEnabled, settings.sabrePluginPackage, connectNonce) {
        if (!settings.sabreEnabled) {
            sabreHost.disconnect()
            sabreAlerts = emptyList()
            return@LaunchedEffect
        }
        val available = sabreHost.refreshPlugins()
        val wanted = settings.sabrePluginPackage?.takeIf { it.isNotBlank() }
        val chosen = wanted ?: available.firstOrNull()?.packageName
        if (chosen != null) sabreHost.connect(chosen)
    }

    val activePackage = activePlugin?.packageName
    LaunchedEffect(settings.sabreEnabled, activePackage, settings.fetchIntervalSeconds, settings.showSabreAlerts) {
        if (!settings.sabreEnabled || activePackage == null) return@LaunchedEffect
        while (isActive) {
            val current = settingsStore.settings.value
            if (!current.sabreEnabled) break
            val loc = provider.location.value
            if (loc != null) {
                val fetched = sabreHost.fetchAlerts(
                    location = loc,
                    radiusM = FETCH_RADIUS_M,
                    sources = current.sabreEnabledSources
                )
                sabreAlerts = fetched.filter { current.isSabreSourceEnabled(it.source) }
            }
            delay(current.fetchIntervalSeconds.coerceIn(5, 300) * 1_000L)
        }
    }

    LaunchedEffect(settings.followDriver) { mapController.resetPanLatch() }

    // --- Merged alert list (official CSV radars + SABRE plugin alerts) ------------------------
    val officialAlerts = remember(radars, settings.showOfficialRadars) {
        if (settings.showOfficialRadars) radars.map { it.toRadarAlert() } else emptyList()
    }
    val allAlerts = remember(sabreAlerts, officialAlerts, settings.showSabreAlerts) {
        officialAlerts + if (settings.showSabreAlerts) sabreAlerts else emptyList()
    }
    val alertsRef = remember { AtomicReference<List<SabreAlert>>(emptyList()) }
    val radarsRef = remember { AtomicReference<List<Radar>>(emptyList()) }
    alertsRef.set(allAlerts)
    radarsRef.set(radars)

    // --- Navigation state ---------------------------------------------------------------------
    val router = remember { ValhallaRouter() }
    // Routing instructions in the user's directions language (fr-FR, en-US, de-DE, …).
    LaunchedEffect(settings.directionsLanguage) { router.language = settings.directionsLanguage.tag }
    val geocoding = remember { GeocodingClient() }
    val photon = remember { PhotonClient() }
    var activeNav by remember { mutableStateOf<ActiveNavigation?>(null) }
    var navHud by remember { mutableStateOf<NavHud?>(null) }
    var navMessage by remember { mutableStateOf<String?>(null) }

    // --- Compass heading (walking navigation) --------------------------------------------------
    // At walking pace the GPS bearing is null or noisy and the bearing-up map should follow the
    // phone in the hand. The sensor only runs while walking navigation is active.
    val headingSensor = remember { DeviceHeadingSensor(context) }
    val walkingNav = activeNav?.plan?.mode == TravelMode.WALKING
    LaunchedEffect(walkingNav) {
        if (walkingNav) headingSensor.start() else headingSensor.stop()
    }
    LaunchedEffect(driver?.lat, driver?.lon) {
        val loc = driver ?: return@LaunchedEffect
        try {
            val field = GeomagneticField(
                loc.lat.toFloat(),
                loc.lon.toFloat(),
                (loc.altitudeM ?: 0.0).toFloat(),
                System.currentTimeMillis()
            )
            headingSensor.setDeclinationDeg(field.declination.toDouble())
        } catch (_: Throwable) {
        }
    }
    DisposableEffect(Unit) { onDispose { headingSensor.stop() } }

    // --- Speed limit, speed and overspeed -----------------------------------------------------
    val speedLimitProvider = remember { SpeedLimitProvider() }
    val speedLimitRef = remember { AtomicReference<SpeedLimit?>(null) }
    var speedLimit by remember { mutableStateOf<SpeedLimit?>(null) }
    var overspeeding by remember { mutableStateOf(false) }
    var flashToken by remember { mutableStateOf(0) }
    var flashCount by remember { mutableStateOf(3) }
    val flashAlpha = remember { Animatable(0f) }
    val counters = remember { SessionCounters() }
    var riskSnapshot by remember { mutableStateOf<RiskSnapshot?>(null) }

    LaunchedEffect(Unit) {
        while (isActive) {
            val current = settingsStore.settings.value
            val loc = provider.location.value
            if (!current.speedLimitLookupEnabled) {
                speedLimitRef.set(null)
                speedLimit = null
            } else if (loc != null) {
                val limit = speedLimitProvider.lookup(LatLon(loc.lat, loc.lon))
                speedLimitRef.set(limit)
                speedLimit = limit
            }
            delay(1_000L)
        }
    }

    // --- Speed-limit prefetch ahead ------------------------------------------------------------
    // Overpass answers in seconds while a car crosses a 200 m cell in a few seconds, so the cells
    // of the upcoming road are warmed in advance: along the active route while navigating, along
    // the heading otherwise. The 1 s lookup loop then hits the cache and the limit changes with no
    // network delay when the driver enters the next section.
    LaunchedEffect(Unit) {
        while (isActive) {
            val current = settingsStore.settings.value
            val loc = provider.location.value
            if (current.speedLimitLookupEnabled && loc != null) {
                val here = LatLon(loc.lat, loc.lon)
                val nav = activeNav
                val ahead = if (nav != null) {
                    pointsAlongAhead(nav.option.geometry, here, PREFETCH_LOOKAHEAD_M, PREFETCH_STEP_M)
                } else {
                    pointsAheadByHeading(here, loc.headingDeg, PREFETCH_LOOKAHEAD_M, PREFETCH_STEP_M)
                }
                if (ahead.isNotEmpty()) speedLimitProvider.prefetch(ahead)
            }
            delay(PREFETCH_EVERY_MS)
        }
    }

    // Overspeed flash animation: triggered by the proximity loop through [flashToken].
    LaunchedEffect(flashToken) {
        if (flashToken == 0) return@LaunchedEffect
        setBrightness(true)
        try {
            repeat(flashCount.coerceIn(1, 8)) {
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
        if (navMessage == shown) navMessage = null
    }

    // --- Cursor animation loop: sample the interpolated position at ~30 Hz ---------------------
    LaunchedEffect(Unit) {
        val animator = DriverCursorAnimator()
        var lastFixTimestamp = Long.MIN_VALUE
        var lastCursorSignature = ""
        while (isActive) {
            val loc = provider.location.value
            val now = System.currentTimeMillis()
            val current = settingsStore.settings.value
            val navigating = activeNav != null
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
                    val compassHeading = if (activeNav?.plan?.mode == TravelMode.WALKING) {
                        headingSensor.heading.value
                    } else {
                        null
                    }
                    var point = state.latLon
                    var headingOut = compassHeading ?: state.headingDeg
                    if (current.snapToRoad) {
                        val nav = activeNav
                        if (nav != null) {
                            if (nav.plan.mode == TravelMode.DRIVING) {
                                val snap = SnapMath.nearestPointOnPolyline(point, nav.option.geometry, 35.0)
                                if (snap != null) {
                                    point = snap.snapped
                                    headingOut = SnapMath.alignBearing(snap.roadBearingDeg, headingOut)
                                }
                            }
                        } else {
                            val snap = SnapMath.snapToRoads(point, speedLimitProvider.roads)
                            if (snap != null) {
                                point = snap.snapped
                                headingOut = SnapMath.alignBearing(snap.roadBearingDeg, headingOut)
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
                        mapController.showCursor(
                            point = point,
                            headingDeg = headingOut,
                            focus = focus,
                            // Waze-style: bearing-up whenever there is a heading (navigating or
                            // driving freely), unless the user turned the rotation off.
                            bearingUp = navigating || current.rotateMapWithHeading,
                            zoom = if (navigating) RadarWayMapController.NAVIGATION_ZOOM else null
                        )
                    }
                    mapController.showRings(point, current)
                }
            } else if (lastCursorSignature.isNotEmpty()) {
                mapController.clearCursor()
                mapController.showRings(null, current)
                lastCursorSignature = ""
            }
            delay(FRAME_MS)
        }
    }

    // --- Proximity loop: levels, beeps, overspeed flash, risk ----------------------------------
    val engine = remember { ProximityEngine() }
    val policy = remember { BeeperPolicy() }
    val overspeedGuard = remember { OverspeedGuard() }
    var proximityStates by remember { mutableStateOf<List<ProximityState>>(emptyList()) }
    // Per-alert one-tap mute: alert key → muted *until that alert leaves the proximity list*.
    // Unlike the per-type switches in Settings, this silences one single radar/alert only.
    val mutedAlerts = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(Unit) {
        var lastAlertSignature = ""
        var lastRiskMs = 0L
        var lastNotifMs = 0L
        while (isActive) {
            val loc = provider.location.value
            val current = settingsStore.settings.value
            val alerts = alertsRef.get()
            val now = System.currentTimeMillis()
            if (loc != null) {
                val driverPoint = LatLon(loc.lat, loc.lon)
                // Relevance filter: only alerts on my road matter — on the active route while
                // navigating, on the current OSM road / in the forward cone otherwise. A hazard
                // 500 m away on an unrelated street is map noise, not an alert.
                val nav = activeNav
                val relevant = if (nav != null) {
                    AlertRelevance.forRoute(driverPoint, alerts, nav.option.geometry)
                } else {
                    AlertRelevance.forRoad(driverPoint, loc.headingDeg, alerts, speedLimitProvider.roads)
                }
                val states = engine.evaluate(driverPoint, relevant, current, now)
                proximityStates = states

                // A per-alert mute ends as soon as the alert is passed (no longer in the list).
                if (mutedAlerts.isNotEmpty()) {
                    val live = states.mapTo(HashSet()) { it.alertKey }
                    for (key in mutedAlerts.keys.filter { it !in live }) mutedAlerts.remove(key)
                }

                // Session counters: police encounters (police alert reaching orange/red) and
                // camera passes (camera alert reaching red).
                for (state in states) {
                    when {
                        state.alert.category == AlertCategory.POLICE && state.level.rank >= 2 -> {
                            if (counters.countedPolice.add(state.alertKey)) counters.police++
                        }
                        state.alert.category == AlertCategory.CAMERA && state.level == com.radarway.app.core.ProximityLevel.RED -> {
                            if (counters.countedCameras.add(state.alertKey)) counters.cameras++
                        }
                    }
                }

                // Speed, speed limit, overspeed.
                val speedKmh = speedKmhOf(loc.speedMps)
                val limitKmh = speedLimitRef.get()?.limitKmh
                val signal = overspeedGuard.update(speedKmh, limitKmh, now, current.overspeedToleranceKmh)
                val isOver = overspeedGuard.active
                overspeeding = isOver
                if (signal == OverspeedSignal.STARTED && current.overspeedFlashEnabled) {
                    flashCount = current.overspeedFlashCount
                    flashToken++
                }

                // Beeps: cameras only beep while speeding, and a per-alert muted state stays silent.
                val cameraBeepAllowed = !current.cameraBeepOnlyWhenSpeeding || isOver
                val audibleStates = if (mutedAlerts.isEmpty()) {
                    states
                } else {
                    states.filter { mutedAlerts[it.alertKey] != true }
                }
                val events = policy.onTick(audibleStates, current, cameraBeepAllowed)
                for (event in events) {
                    beeper.play(event.sound, event.level, current.vibrationEnabled)
                }

                // The risk snapshot does not need the 10 Hz beep tick: refresh it twice a second.
                if (now - lastRiskMs >= RISK_REFRESH_MS) {
                    lastRiskMs = now
                    riskSnapshot = RiskModel.nearbyRisk(
                        radars = radarsRef.get(),
                        alerts = alerts,
                        driver = driverPoint,
                        speeding = isOver,
                        policeEncounters = counters.police,
                        cameraPasses = counters.cameras
                    )
                }

                val signature = states.joinToString(",") { "${it.alertKey}:${it.level.rank}" } +
                    "|${alerts.size}|${current.redDistanceMeters}|${current.orangeDistanceMeters}|" +
                    "${current.yellowDistanceMeters}|${current.greenDistanceMeters}"
                if (signature != lastAlertSignature) {
                    lastAlertSignature = signature
                    mapController.showAlerts(alerts, driverPoint, current)
                }

                // Persistent foreground notification: current instruction / status + speed (1 Hz).
                if (now - lastNotifMs >= 1_000L) {
                    lastNotifMs = now
                    val speed = speedKmhOf(loc.speedMps)
                    val limit = speedLimitRef.get()?.limitKmh
                    val speedLine = buildString {
                        if (speed != null && speed >= 0.0) append("${speed.roundToInt()} km/h")
                        if (limit != null) {
                            if (isNotEmpty()) append(" · ")
                            append("limit $limit")
                        }
                    }.ifEmpty { null }
                    val hud = navHud
                    val content = if (hud != null) {
                        DriveNotificationContent(
                            title = hud.instruction,
                            text = "${formatDistance(hud.distanceToManeuverMeters)} · " +
                                "${formatDuration(hud.remainingSeconds)} · " +
                                "${formatDistance(hud.remainingMeters)} · ETA ${formatEta(hud.remainingSeconds)}",
                            subText = speedLine
                        )
                    } else {
                        DriveNotificationContent(
                            title = "RadarWay — watching for alerts",
                            text = if (states.isNotEmpty()) {
                                "${states.sumOf { it.groupCount }} alert${if (states.sumOf { it.groupCount } == 1) "" else "s"} nearby"
                            } else {
                                "Free driving · speed cameras and SABRE alerts on"
                            },
                            subText = speedLine
                        )
                    }
                    DriveService.update(context.applicationContext, content)
                }
            } else {
                if (proximityStates.isNotEmpty()) proximityStates = emptyList()
                if (mutedAlerts.isNotEmpty()) mutedAlerts.clear()
                if (overspeeding) overspeeding = false
                overspeedGuard.reset()
                policy.reset()
                if (lastAlertSignature.isNotEmpty()) {
                    lastAlertSignature = ""
                    mapController.showAlerts(alerts, null, current)
                }
            }
            delay(PROXIMITY_TICK_MS)
        }
    }

    // --- Navigation loop: progress, instruction, off-route detection and rerouting -------------
    LaunchedEffect(Unit) {
        var offRouteTicks = 0
        var lastRerouteMs = 0L
        var lastAnnouncedStep = -1
        while (isActive) {
            val nav = activeNav
            val loc = provider.location.value
            if (nav != null && loc != null) {
                val route = nav.option
                val progress = NavMath.progress(
                    geometry = route.geometry,
                    steps = route.steps,
                    driver = LatLon(loc.lat, loc.lon),
                    totalDistanceMeters = route.distanceMeters,
                    totalDurationSeconds = route.durationSeconds
                )
                if (progress.arrived) {
                    if (settingsStore.settings.value.voiceGuidanceEnabled) {
                        val cues = voiceAnnouncer.onProgress(
                            stepIndex = progress.currentStepIndex,
                            distanceToManeuverMeters = 0.0,
                            instruction = "",
                            maneuverType = 2,
                            arrived = true
                        )
                        for (cue in cues) ttsSpeaker.speak(cue.text)
                    }
                    navMessage = "Arrived at destination"
                    navHud = null
                    activeNav = null
                    mapController.clearRoute()
                    mapController.resetBearing()
                } else {
                    val offRoute = progress.offRouteMeters > NavMath.OFF_ROUTE_METERS
                    if (offRoute) offRouteTicks++ else offRouteTicks = 0
                    val now = System.currentTimeMillis()
                    if (offRouteTicks >= 4 && now - lastRerouteMs > 12_000L) {
                        offRouteTicks = 0
                        lastRerouteMs = now
                        navMessage = "Off route — rerouting…"
                        try {
                            val query = RouteQuery(
                                origin = LatLon(loc.lat, loc.lon),
                                stops = nav.plan.stops,
                                mode = nav.plan.mode,
                                avoidTolls = nav.plan.avoidTolls
                            )
                            val candidates = router.route(query)
                            val options = RouteMath.buildOptions(candidates, nav.plan.mode, false) { 0.0 }
                            val best = options.firstOrNull()
                            if (best != null) {
                                val newPlan = nav.plan.copy(
                                    origin = LatLon(loc.lat, loc.lon),
                                    options = options,
                                    generatedAtMs = now
                                )
                                activeNav = nav.copy(plan = newPlan, option = best)
                                mapController.showRoute(best.geometry, emptyList(), nav.plan.destination)
                                navMessage = "Route recalculated"
                                voiceAnnouncer.reset()
                            } else {
                                navMessage = "Reroute failed"
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            navMessage = "Reroute failed: ${e.message ?: "network error"}"
                        }
                    }
                    val currentStep = route.steps.getOrNull(progress.currentStepIndex)
                    val nextStep = route.steps.getOrNull(progress.currentStepIndex + 1)
                    navHud = NavHud(
                        instruction = progress.currentInstruction.ifBlank { "Continue on the route" },
                        distanceToManeuverMeters = progress.distanceToNextManeuverMeters,
                        remainingMeters = progress.remainingMeters,
                        remainingSeconds = progress.remainingSeconds,
                        offRoute = offRoute,
                        maneuverType = currentStep?.type ?: 0,
                        nextInstruction = nextStep?.instruction?.takeIf { it.isNotBlank() }
                    )
                    // Voice guidance (opt-in): the upcoming manoeuvre is the NEXT step — announce it
                    // as soon as the step becomes active (e.g. at route start / right after a turn),
                    // then again at the 450 m / 150 m / turn tiers from VoiceAnnouncer.
                    val voiceSettings = settingsStore.settings.value
                    if (voiceSettings.voiceGuidanceEnabled) {
                        val upcomingInstruction = nextStep?.instruction.orEmpty()
                        val upcomingType = nextStep?.type ?: 0
                        val stepChanged = progress.currentStepIndex != lastAnnouncedStep
                        lastAnnouncedStep = progress.currentStepIndex
                        if (stepChanged && upcomingInstruction.isNotBlank() &&
                            progress.distanceToNextManeuverMeters > VoiceAnnouncer.DEFAULT_FAR_METERS
                        ) {
                            val text = maneuverSentence(
                                progress.distanceToNextManeuverMeters,
                                upcomingInstruction,
                                voiceSettings.directionsLanguage.tag
                            )
                            if (text.isNotBlank()) ttsSpeaker.speak(text)
                        }
                        val cues = voiceAnnouncer.onProgress(
                            stepIndex = progress.currentStepIndex,
                            distanceToManeuverMeters = progress.distanceToNextManeuverMeters,
                            instruction = upcomingInstruction,
                            maneuverType = upcomingType
                        )
                        for (cue in cues) ttsSpeaker.speak(cue.text)
                    }
                }
            } else if (nav == null && navHud != null) {
                navHud = null
            }
            if (nav == null) lastAnnouncedStep = -1
            delay(1_000L)
        }
    }

    // --- Overlay actions ----------------------------------------------------------------------
    val onSetting: (AppSettings) -> Unit = { updated ->
        scope.launch { settingsStore.update { updated } }
    }
    val onSelectPlugin: (String?) -> Unit = { packageName ->
        scope.launch { settingsStore.setSabrePlugin(packageName) }
    }
    val onRefreshPlugins: () -> Unit = { scope.launch { sabreHost.refreshPlugins() } }
    val onConnectPlugin: () -> Unit = { connectNonce++ }
    val onTestBeep: (AlertSound) -> Unit = { sound ->
        beeper.play(sound, com.radarway.app.core.ProximityLevel.YELLOW, settings.vibrationEnabled)
    }
    val onSendReport: (AlertType, Boolean, Boolean) -> Boolean = { type, opposite, test ->
        val loc = provider.location.value
        if (loc == null) false else sabreHost.report(type, loc, opposite, 0, test)
    }
    val onStartNavigation: (RoutePlan, RouteOption) -> Unit = { plan, option ->
        activeNav = ActiveNavigation(plan = plan, option = option, startedAtMs = System.currentTimeMillis())
        overlay = Overlay.NONE
        navMessage = null
        voiceAnnouncer.reset()
        val alternates = plan.options.filter { it.kind != option.kind }.map { it.geometry }
        mapController.resetPanLatch()
        mapController.showRoute(option.geometry, alternates, plan.destination)
        provider.location.value?.let { loc ->
            mapController.recenter(LatLon(loc.lat, loc.lon), RadarWayMapController.NAVIGATION_ZOOM)
        }
    }
    val stopNavigation: () -> Unit = {
        activeNav = null
        navHud = null
        navMessage = null
        voiceAnnouncer.reset()
        ttsSpeaker.stop()
        mapController.clearRoute()
        mapController.resetBearing()
    }
    val onBuildRisk: (RouteCandidate) -> Double = { candidate ->
        RiskModel.routeRiskPer100Km(
            geometry = candidate.geometry,
            lengthMeters = candidate.distanceMeters,
            radars = radarsRef.get(),
            alerts = alertsRef.get()
        )
    }

    val hazard: ProximityState? = proximityStates.firstOrNull {
        it.alert.category == AlertCategory.POLICE || it.alert.category == AlertCategory.CAMERA
    }
    val speedKmh: Double? = speedKmhOf(driver?.speedMps)

    // "Here" / "Not Here" (SABRE confirm / discard) state: alertKey → true = confirmed here,
    // false = marked as not there. Buttons disappear once an alert was answered.
    val alertResponses = remember { mutableStateMapOf<String, Boolean>() }
    val canRespondTo: (SabreAlert) -> Boolean = { alert ->
        alert.origin == SabreAlert.Origin.SABRE &&
            alert.responseAccepted != false &&
            activePlugin?.confirmAction?.isNotBlank() == true &&
            provider.location.value != null
    }
    val onHere: (SabreAlert) -> Unit = { alert ->
        val loc = provider.location.value
        val ok = loc != null && sabreHost.confirm(alert, loc, false)
        if (ok) {
            alertResponses[alert.dedupeKey()] = true
            navMessage = "Here ✓ ${alert.type.label} confirmed"
        } else {
            navMessage = "Could not confirm ${alert.type.label} — no SABRE plugin or GPS"
        }
    }
    val onNotHere: (SabreAlert) -> Unit = { alert ->
        val loc = provider.location.value
        val ok = loc != null && sabreHost.discard(alert, loc, false)
        if (ok) {
            alertResponses[alert.dedupeKey()] = false
            navMessage = "Not here ✗ ${alert.type.label} reported as not there"
        } else {
            navMessage = "Could not report ${alert.type.label} — no SABRE plugin or GPS"
        }
    }
    // One-tap mute: silences ONE alert only, until it is passed. Unlike the per-type switches in
    // Settings › Per-alert behaviour, the same radar/alert type keeps beeping for other alerts.
    val onMuteAlert: (SabreAlert) -> Unit = { alert ->
        mutedAlerts[alert.dedupeKey()] = true
        navMessage = "Muted this ${alert.type.label} — it unmutes once passed"
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { view ->
                mapView.also { mv ->
                    mv.getMapAsync { map ->
                        mapController.attach(map, libertyJson, initialBuildings2d, night = initialNight)
                    }
                }
            }
        )

        // Overspeed flash overlay (white, never intercepts touches).
        val alpha = flashAlpha.value
        if (alpha > 0.001f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White.copy(alpha = alpha))
            )
        }

        // ---- top HUD -------------------------------------------------------------------------
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val pendingUpdate = updateInfo
            if (pendingUpdate != null && !updateDismissed) {
                UpdateBanner(
                    info = pendingUpdate,
                    onOpen = { openUrl(context, pendingUpdate.pageUrl ?: pendingUpdate.apkUrl) },
                    onDismiss = { updateDismissed = true }
                )
            }
            if (navHud == null) {
                GlassPanel(
                    modifier = Modifier.fillMaxWidth(),
                    corner = RW.pillCorner,
                    onClick = { overlay = Overlay.NAVIGATE },
                    padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Where to?",
                            fontSize = 15.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            navHud?.let { hud ->
                NavBanner(hud = hud, message = navMessage, onStop = stopNavigation)
            }
            if (navHud == null && navMessage != null) {
                InfoBanner(text = navMessage.orEmpty())
            }
            if (hazard != null && navHud == null) {
                HazardBanner(
                    state = hazard,
                    response = alertResponses[hazard.alert.dedupeKey()],
                    canRespond = canRespondTo(hazard.alert),
                    muted = !settings.isBeepEnabledFor(hazard.alert.type) ||
                        mutedAlerts[hazard.alert.dedupeKey()] == true,
                    onHere = { onHere(hazard.alert) },
                    onNotHere = { onNotHere(hazard.alert) },
                    onMute = { onMuteAlert(hazard.alert) }
                )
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
                        contentDescription = "Recenter on driver",
                        onClick = {
                            val point = provider.location.value?.latLon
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
                        contentDescription = "Report an alert",
                        onClick = { overlay = Overlay.REPORT },
                        highlighted = sabreStatus is SabreStatus.Ready
                    )
                    RoundGlyphButton(
                        glyph = "SETTINGS",
                        contentDescription = "Settings",
                        onClick = { overlay = Overlay.SETTINGS }
                    )
                }
            }
        }

        // ---- bottom HUD ----------------------------------------------------------------------
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (proximityStates.isNotEmpty() && overlay == Overlay.NONE) {
                ProximityPanel(
                    states = proximityStates,
                    responses = alertResponses,
                    canRespond = canRespondTo,
                    isMuted = { alert ->
                        !settings.isBeepEnabledFor(alert.type) || mutedAlerts[alert.dedupeKey()] == true
                    },
                    onHere = onHere,
                    onNotHere = onNotHere,
                    onMute = onMuteAlert
                )
            }
            SpeedHud(
                speedKmh = speedKmh,
                limitKmh = if (settings.speedLimitLookupEnabled) speedLimit?.limitKmh else null,
                limitRoad = speedLimit?.roadName,
                overspeeding = overspeeding,
                navigating = activeNav != null
            )
        }

        // ---- overlays ------------------------------------------------------------------------
        when (overlay) {
            Overlay.SETTINGS -> SettingsScreen(
                settings = settings,
                appVersion = versionName,
                sabreStatus = sabreStatus,
                plugins = plugins,
                activePlugin = activePlugin,
                datasetLabel = radarDatasetLabel(datasetMeta),
                datasetLastUpdate = isoDatePart(datasetMeta.updated)
                    .ifEmpty { isoDatePart(datasetMeta.fetchedAt) }
                    .ifEmpty { "unknown" },
                onSetting = onSetting,
                onSelectPlugin = onSelectPlugin,
                onRefreshPlugins = onRefreshPlugins,
                onConnectPlugin = onConnectPlugin,
                onTestBeep = onTestBeep,
                onBack = { overlay = Overlay.NONE },
                fusedLocationAvailable = provider.fusedAvailable,
                voiceOptions = voiceOptions,
                selectedVoice = settings.voiceName,
                onSelectVoice = { id -> onSetting(settings.copy(voiceName = id)) },
                onTestVoice = { ttsSpeaker.speak(testSentence(settings.directionsLanguage.tag)) },
                updateStatus = updateStatus,
                updateChecking = updateChecking,
                onCheckUpdate = { updateCheckNonce++ },
                updateToken = settings.updateCheckToken,
                onUpdateTokenChange = { token ->
                    onSetting(settings.copy(updateCheckToken = token.trim().takeIf { it.isNotBlank() }))
                }
            )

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
                geocoding = geocoding,
                photon = photon,
                router = router,
                riskPer100Km = onBuildRisk,
                onSettingsChange = onSetting,
                onStartNavigation = onStartNavigation,
                onBack = { overlay = Overlay.NONE }
            )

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
    }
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
    val sabreColor = when (sabreStatus) {
        is SabreStatus.Ready -> LevelColors.GREEN
        is SabreStatus.Handshaking -> LevelColors.YELLOW
        is SabreStatus.Error -> LevelColors.RED
        SabreStatus.Idle -> Color(0xFF8A94A6)
    }
    val sabreText = when (sabreStatus) {
        is SabreStatus.Ready -> "${sabreStatus.plugin.name} · $alertCount alert${if (alertCount == 1) "" else "s"}"
        is SabreStatus.Handshaking -> "SABRE connecting…"
        is SabreStatus.Error -> "SABRE: ${sabreStatus.message}"
        SabreStatus.Idle -> "SABRE off"
    }
    val sabreContent = if (sabreStatus is SabreStatus.Error) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            !permissionGranted -> StatusChip(
                text = "Location permission required — tap to grant",
                dotColor = LevelColors.ORANGE,
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
            approximateOnly -> StatusChip(
                text = "Approximate location only — tap to enable Precise location",
                dotColor = LevelColors.ORANGE,
                container = MaterialTheme.colorScheme.errorContainer,
                content = MaterialTheme.colorScheme.onErrorContainer,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
            !hasFix -> StatusChip(
                text = if (mock) "Mock GPS · waiting for fix" else "Waiting for GPS…",
                dotColor = LevelColors.YELLOW,
                onClick = onClick,
                modifier = Modifier.fillMaxWidth()
            )
            mock -> StatusChip(
                text = "MOCK · $fixCount fixes",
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
                    text = "Risk ${risk.score} · ${riskWord(risk.level)}",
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

/** Glass chip with a coloured status dot; the whole chip is tappable. */
@Composable
private fun StatusChip(
    text: String,
    dotColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    container: Color = RW.glassColor,
    content: Color = MaterialTheme.colorScheme.onSurface
) {
    Surface(
        modifier = modifier.clip(RW.chipCorner).clickable(onClick = onClick),
        shape = RW.chipCorner,
        color = container,
        contentColor = content,
        border = RW.glassBorder,
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun riskWord(level: com.radarway.app.core.ProximityLevel): String = when (level) {
    com.radarway.app.core.ProximityLevel.GREEN -> "Low"
    com.radarway.app.core.ProximityLevel.YELLOW -> "Moderate"
    com.radarway.app.core.ProximityLevel.ORANGE -> "High"
    com.radarway.app.core.ProximityLevel.RED -> "Very high"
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
    onMute: () -> Unit
) {
    val color = LevelColors.color(state.level)
    val ink = Color(0xFF0B1220)
    val isCamera = state.alert.category == AlertCategory.CAMERA
    val title = when {
        isCamera && state.alert.origin == SabreAlert.Origin.OFFICIAL_CSV -> "SPEED CAMERA"
        isCamera -> "CAMERA REPORT"
        else -> "POLICE"
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RW.cardCorner,
        color = color.copy(alpha = 0.95f),
        contentColor = ink,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(ink.copy(alpha = 0.16f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    IncidentIcon(
                        type = state.alert.type,
                        modifier = Modifier.size(26.dp),
                        tint = ink
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = listOfNotNull(
                            state.alert.type.label.takeIf { it.isNotBlank() && it != title } +
                                if (state.groupCount > 1) " ×${state.groupCount}" else "",
                            state.alert.streetName.takeIf { it.isNotBlank() }
                        ).joinToString(" · ").ifEmpty { "Ahead" },
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = formatDistance(state.distanceMeters),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black
                )
                Spacer(Modifier.width(8.dp))
                if (muted) {
                    Surface(
                        shape = RW.chipCorner,
                        color = ink.copy(alpha = 0.16f),
                        contentColor = ink
                    ) {
                        Text(
                            text = "MUTED",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                } else {
                    MuteAction(
                        container = ink.copy(alpha = 0.15f),
                        content = ink,
                        description = "Mute this ${state.alert.type.label} until passed",
                        onClick = onMute
                    )
                }
            }
            if (response != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (response) "You said it's here" else "You said it's not there",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = ink.copy(alpha = 0.85f)
                )
            } else if (canRespond) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnswerButton(
                        text = "Here",
                        glyph = "CHECK",
                        container = ink,
                        content = Color.White,
                        onClick = onHere,
                        modifier = Modifier.weight(1f)
                    )
                    AnswerButton(
                        text = "Not here",
                        glyph = "CLOSE",
                        container = Color.Transparent,
                        content = ink,
                        border = androidx.compose.foundation.BorderStroke(1.5.dp, ink.copy(alpha = 0.6f)),
                        onClick = onNotHere,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/** Tonal answer button with a small glyph ("Here" ✓ / "Not here" ✕). */
@Composable
private fun AnswerButton(
    text: String,
    glyph: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    border: androidx.compose.foundation.BorderStroke? = null,
    heightDp: Int = 36
) {
    Surface(
        modifier = modifier
            .height(heightDp.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = container,
        contentColor = content,
        border = border
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AppGlyph(
                name = glyph,
                modifier = Modifier.size(if (heightDp <= 32) 14.dp else 16.dp),
                tint = content
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = text,
                fontSize = if (heightDp <= 32) 12.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/** Small circular mute button (Lucide "volume-x"). */
@Composable
private fun MuteAction(container: Color, content: Color, description: String, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .size(34.dp)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = container,
        contentColor = content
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

/** Navigation guidance card: manoeuvre glyph, distance, instruction, next step, ETA and Stop. */
@Composable
private fun NavBanner(hud: NavHud, message: String?, onStop: () -> Unit) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                ManeuverGlyph(
                    type = hud.maneuverType,
                    modifier = Modifier.size(34.dp),
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatDistance(hud.distanceToManeuverMeters),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = hud.instruction,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            GlassPanel(
                corner = RW.pillCorner,
                onClick = onStop,
                padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Stop",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        hud.nextInstruction?.let { next ->
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "THEN",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = next,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val eta = formatEta(hud.remainingSeconds)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(hud.remainingSeconds),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "· ${formatDistance(hud.remainingMeters)} · ETA $eta",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (hud.offRoute) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RW.chipCorner,
                    color = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ) {
                    Text(
                        text = "OFF ROUTE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun InfoBanner(text: String) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.pillCorner,
        padding = PaddingValues(horizontal = 16.dp, vertical = 9.dp)
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Bottom speed HUD: current speed, road name, speed limit sign, over-limit state. */
@Composable
private fun SpeedHud(
    speedKmh: Double?,
    limitKmh: Int?,
    limitRoad: String?,
    overspeeding: Boolean,
    navigating: Boolean
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = speedKmh?.roundToInt()?.toString() ?: "—",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Black,
                        color = if (overspeeding) LevelColors.RED else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "km/h",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )
                }
                Text(
                    text = when {
                        limitKmh == null -> "Speed limit unknown"
                        limitRoad != null -> limitRoad
                        else -> ""
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (overspeeding) {
                Text(
                    text = "OVER\nLIMIT",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Black,
                    color = LevelColors.RED,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(end = 8.dp)
                )
            }
            SpeedLimitSign(limitKmh = limitKmh, highlighted = overspeeding)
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
        val ringColor = if (highlighted) LevelColors.RED else Color(0xFFD32F2F)
        Box(
            modifier = Modifier
                .size(46.dp)
                .alpha(pulseAlpha)
                .background(Color.White, CircleShape)
                .border(width = 5.dp, color = ringColor, shape = CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = limitKmh.toString(),
                fontSize = if (limitKmh >= 100) 16.sp else 20.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFF111111)
            )
        }
    }
}

@Composable
private fun ProximityPanel(
    states: List<ProximityState>,
    responses: Map<String, Boolean>,
    canRespond: (SabreAlert) -> Boolean,
    isMuted: (SabreAlert) -> Boolean,
    onHere: (SabreAlert) -> Unit,
    onNotHere: (SabreAlert) -> Unit,
    onMute: (SabreAlert) -> Unit
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
    ) {
        RWSectionLabel(text = "Nearby alerts (${states.sumOf { it.groupCount }})")
        Spacer(Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (state in states.take(3)) {
                val levelColor = LevelColors.color(state.level)
                val alert = state.alert
                val response = responses[alert.dedupeKey()]
                val muted = isMuted(alert)
                // Close alerts of the same type are merged by ProximityEngine: "×2" says so.
                val label = alert.type.label + if (state.groupCount > 1) " ×${state.groupCount}" else ""
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RW.panelCorner,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ) {
                    Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .background(
                                        if (muted) {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        } else {
                                            levelColor.copy(alpha = 0.18f)
                                        },
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                IncidentIcon(
                                    type = alert.type,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else levelColor
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = if (muted) "$label (muted)" else label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = if (muted) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = formatDistance(state.distanceMeters),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = levelColor
                            )
                            if (!muted) {
                                Spacer(Modifier.width(8.dp))
                                MuteAction(
                                    container = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                                    description = "Mute this ${alert.type.label} until passed",
                                    onClick = { onMute(alert) }
                                )
                            }
                        }
                        when {
                            response != null -> Text(
                                text = if (response) "Marked as here" else "Marked as not there",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (response) LevelColors.GREEN else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 40.dp, top = 4.dp)
                            )
                            canRespond(alert) -> Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 40.dp, top = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                AnswerButton(
                                    text = "Here",
                                    glyph = "CHECK",
                                    container = MaterialTheme.colorScheme.primaryContainer,
                                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                                    onClick = { onHere(alert) },
                                    heightDp = 30,
                                    modifier = Modifier.weight(1f)
                                )
                                AnswerButton(
                                    text = "Not here",
                                    glyph = "CLOSE",
                                    container = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    content = MaterialTheme.colorScheme.onSurfaceVariant,
                                    onClick = { onNotHere(alert) },
                                    heightDp = 30,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Formatting helpers
// ---------------------------------------------------------------------------------------------

private const val FRAME_MS: Long = 33L

/** Proximity beep tick: 100 ms so the 200 ms urgent repeat of BeeperPolicy is honoured. */
private const val PROXIMITY_TICK_MS: Long = 100L

/** How often the (heavier) risk snapshot is recomputed — every other half second. */
private const val RISK_REFRESH_MS: Long = 500L

/** Speed-limit prefetch: how far ahead of the driver the cells are warmed, in what step. */
private const val PREFETCH_LOOKAHEAD_M: Double = 1_500.0

/** 100 m: half the 200 m cache cell, so diagonal routes still hit every cell they cross. */
private const val PREFETCH_STEP_M: Double = 100.0
private const val PREFETCH_EVERY_MS: Long = 5_000L

private const val FETCH_RADIUS_M: Double = 15_000.0

/**
 * Upcoming route points (one every [stepMeters], up to [lookaheadMeters] ahead of the point of
 * [geometry] nearest to [here]) used to prefetch speed limits before the driver gets there.
 */
private fun pointsAlongAhead(
    geometry: List<LatLon>,
    here: LatLon,
    lookaheadMeters: Double,
    stepMeters: Double
): List<LatLon> {
    if (geometry.size < 2 || stepMeters <= 0.0) return emptyList()
    var nearest = 0
    var best = Double.POSITIVE_INFINITY
    for (i in geometry.indices) {
        val d = Geo.distanceMeters(here, geometry[i])
        if (d < best) {
            best = d
            nearest = i
        }
    }
    val out = ArrayList<LatLon>()
    var along = 0.0
    var nextAt = stepMeters
    var previous = geometry[nearest]
    for (i in nearest + 1 until geometry.size) {
        val point = geometry[i]
        along += Geo.distanceMeters(previous, point)
        previous = point
        while (nextAt <= lookaheadMeters && along >= nextAt) {
            out += point
            nextAt += stepMeters
        }
        if (along > lookaheadMeters) break
    }
    return out
}

/** Points straight ahead of [here] along [headingDeg] (free driving, no route), for prefetching. */
private fun pointsAheadByHeading(
    here: LatLon,
    headingDeg: Double?,
    lookaheadMeters: Double,
    stepMeters: Double
): List<LatLon> {
    val heading = headingDeg?.takeIf { it.isFinite() } ?: return emptyList()
    if (stepMeters <= 0.0) return emptyList()
    val out = ArrayList<LatLon>()
    var distance = stepMeters
    while (distance <= lookaheadMeters) {
        out += Geo.destination(here, heading, distance)
        distance += stepMeters
    }
    return out
}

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

/** Update-available banner: tap to open the release page, × to dismiss. */
@Composable
private fun UpdateBanner(info: UpdateInfo, onOpen: () -> Unit, onDismiss: () -> Unit) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        onClick = onOpen,
        padding = PaddingValues(horizontal = 12.dp, vertical = 9.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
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
                    text = "Update available: v${info.version}",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Tap to open the release page",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "Dismiss update notice",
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

/** Opens an external https URL (release page / APK) in the browser; ignores failures. */
private fun openUrl(context: Context, url: String?) {
    if (url.isNullOrBlank()) return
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

/** Converts an official fixed radar into the common alert model (origin OFFICIAL_CSV). */
private fun Radar.toRadarAlert(): SabreAlert = SabreAlert(
    source = "official_csv",
    id = id,
    type = AlertType.FIXED_CAMERA,
    rawType = kind.code.ifEmpty { "RADAR" },
    lat = lat,
    lon = lon,
    headingDeg = null,
    streetName = "",
    reportTs = 0L,
    confirmTs = null,
    nConfirmations = null,
    responseAccepted = null,
    speedLimitKmh = vmaKmh,
    origin = SabreAlert.Origin.OFFICIAL_CSV
)
