package com.radarway.app.drive

import android.content.Context
import android.hardware.GeomagneticField
import android.os.Build
import com.radarway.app.BuildConfig
import com.radarway.app.audio.AlertBeeper
import com.radarway.app.audio.BeeperPolicy
import com.radarway.app.audio.ProximityEngine
import com.radarway.app.audio.ProximityState
import com.radarway.app.audio.TtsSpeaker
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertRelevance
import com.radarway.app.core.AlertShadowing
import com.radarway.app.core.CarEnergy
import com.radarway.app.core.ControlZone
import com.radarway.app.core.ControlZones
import com.radarway.app.core.DirectionMath
import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverProfileStats
import com.radarway.app.core.DriverScoreMath
import com.radarway.app.core.DriverScoreStats
import com.radarway.app.core.DriverScoreTracker
import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.DriverLocation
import com.radarway.app.core.ScoredTrip
import com.radarway.app.core.HarshEventDetector
import com.radarway.app.core.HotspotCluster
import com.radarway.app.core.HotspotEvent
import com.radarway.app.core.Hotspots
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.core.OverspeedGuard
import com.radarway.app.core.OverspeedSignal
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.Radar
import com.radarway.app.core.RadarDatasetMeta
import com.radarway.app.core.RiskModel
import com.radarway.app.core.RiskSnapshot
import com.radarway.app.core.RoadLine
import com.radarway.app.core.SabreAlert
import com.radarway.app.core.TrafficData
import com.radarway.app.core.SpeedFilter
import com.radarway.app.core.ThemeMode
import com.radarway.app.core.dedupeKey
import com.radarway.app.core.isRoadClosure
import com.radarway.app.data.DriverScoreStore
import com.radarway.app.data.HotspotStore
import com.radarway.app.data.FuelPriceClient
import com.radarway.app.data.ManagedPoiIndex
import com.radarway.app.data.PoiIndexDownloadState
import com.radarway.app.data.PoiIndexManager
import com.radarway.app.data.RadarRepository
import com.radarway.app.data.SettingsStore
import com.radarway.app.data.SpeedLimit
import com.radarway.app.data.SpeedLimitProvider
import com.radarway.app.data.TrafficClient
import com.radarway.app.data.UpdateChecker
import com.radarway.app.data.UpdateDownloadState
import com.radarway.app.data.UpdateDownloader
import com.radarway.app.data.UpdateInfo
import com.radarway.app.location.DeviceHeadingSensor
import com.radarway.app.location.DriveMotionSensor
import com.radarway.app.location.DriverLocationProvider
import com.radarway.app.map.RadarWayMapController
import com.radarway.app.map.RadarWayMapController.AltRoute
import com.radarway.app.nav.EtaCalibration
import com.radarway.app.nav.GeocodingClient
import com.radarway.app.nav.NavMath
import com.radarway.app.nav.PhotonClient
import com.radarway.app.nav.PoiIndex
import com.radarway.app.nav.PoiIndexStatus
import com.radarway.app.nav.RouteCandidate
import com.radarway.app.nav.RouteOption
import com.radarway.app.nav.RoutePlan
import com.radarway.app.nav.RouteQuery
import com.radarway.app.nav.RouteMath
import com.radarway.app.nav.TravelMode
import com.radarway.app.nav.ValhallaRouter
import com.radarway.app.nav.VoiceAnnouncer
import com.radarway.app.nav.AlertVoiceAnnouncer
import com.radarway.app.nav.ClosureMath
import com.radarway.app.nav.LaneGuidanceParser
import com.radarway.app.nav.recalculatedText
import com.radarway.app.nav.reroutingText
import com.radarway.app.data.OfficialRadarParser
import com.radarway.app.data.WeatherClient
import com.radarway.app.data.WeatherSnapshot
import com.radarway.app.nav.maneuverSentence
import com.radarway.app.nav.routeStartSentence
import com.radarway.app.nav.testSentence
import com.radarway.app.sabre.AndroidPluginInventory
import com.radarway.app.sabre.AndroidPluginLauncher
import com.radarway.app.sabre.AndroidSabreTransport
import com.radarway.app.sabre.InstalledPlugin
import com.radarway.app.sabre.PluginInfo
import com.radarway.app.sabre.SabreHost
import com.radarway.app.sabre.SabreStatus
import com.radarway.app.ui.UiText
import com.radarway.app.service.DriveNotificationContent
import com.radarway.app.service.DriveService
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Application-scoped engine that owns every RadarWay background service and loop: location, SABRE
 * alerts, official radar dataset, speed limits, proximity beeps, overspeed guard, risk snapshot,
 * navigation progress/rerouting, compass heading, TTS and update checks.
 *
 * All loops run on [scope] (main dispatcher, like the Compose effects they replace) and every loop
 * body is guarded so a single exception cannot kill the scope. The UI only reads the exposed
 * [StateFlow]s and calls the action functions. [mapController] is attached by the Compose UI; all
 * map calls happen from the main thread.
 */
class DriveEngine(context: Context) {

    private val appContext: Context = context.applicationContext ?: context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // --- Owned services (formerly created in MainActivity / RadarWayApp) -------------------------
    private val settingsStore = SettingsStore(appContext)
    private val provider = DriverLocationProvider(appContext)
    private val beeper = AlertBeeper(appContext)
    private val sabreHost = SabreHost(
        transport = AndroidSabreTransport(appContext),
        inventory = AndroidPluginInventory(appContext),
        scope = scope,
        launcher = AndroidPluginLauncher(appContext),
        hostPackage = appContext.packageName,
        hostName = "RadarWay"
    )
    val router = ValhallaRouter()
    val geocoding = GeocodingClient()
    val photon = PhotonClient()
    /** Keyless client for the official French fuel-price feed (used by the pre-trip fuel popup). */
    val fuelPrices = FuelPriceClient()
    private val speedLimitProvider = SpeedLimitProvider()
    private val proximityEngine = ProximityEngine()
    private val policy = BeeperPolicy()
    private val overspeedGuard = OverspeedGuard()
    private val headingSensor = DeviceHeadingSensor(appContext)
    private val ttsSpeaker = TtsSpeaker(appContext)
    private val voiceAnnouncer = VoiceAnnouncer()
    private val alertVoiceAnnouncer = AlertVoiceAnnouncer()
    private val updateChecker = UpdateChecker()
    private val repository = RadarRepository(appContext)
    /** Shared TomTom traffic flow sheet client (Settings › Map › traffic colours). Keeps the last
     *  downloaded gzip in the app cache so a restart draws the colours right away. */
    private val trafficClient = TrafficClient(
        cacheFile = java.io.File(appContext.cacheDir, "traffic-sheet.json.gz")
    )

    // --- Driver Score (opt-in, local only) ------------------------------------------------------
    private val driverScoreStore = DriverScoreStore(appContext)

    /** Local control-hotspot log (full edition only — Serein zones are never logged). */
    private val hotspotStore = HotspotStore(appContext)
    private val driveMotionSensor = DriveMotionSensor(appContext)
    private val harshDetector = HarshEventDetector()
    /** The scored trip currently running, or null. Main-thread only (scope = Main.immediate). */
    private var activeTrip: ActiveTrip? = null

    /**
     * Legal edition: the generated road-section zones of the official radars (asset
     * `data/control-zones-fr.json`, id "zone:<radar number>"), empty in the full build or until
     * the asset is loaded.
     */
    private var zoneIndex: Map<String, ControlZone> = emptyMap()

    private val versionName: String = try {
        @Suppress("DEPRECATION")
        val info = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        info.versionName ?: "?"
    } catch (_: Throwable) {
        "?"
    }

    /** Display name of this edition ("RadarWay" in the full build, "Trajet" in the legal build). */
    private val appLabel: String = try {
        appContext.packageManager.getApplicationLabel(appContext.applicationInfo).toString()
    } catch (_: Throwable) {
        "RadarWay"
    }

    // --- Exposed state ---------------------------------------------------------------------------
    val settings: StateFlow<AppSettings> = settingsStore.settings

    val location: StateFlow<DriverLocation?> get() = provider.location
    val permissionGranted: StateFlow<Boolean> get() = provider.permissionGranted
    val approximateOnly: StateFlow<Boolean> get() = provider.approximateOnly
    val mockEnabled: StateFlow<Boolean> get() = provider.mockEnabled
    val rawFixCount: StateFlow<Int> get() = provider.rawFixCount
    private val _fusedAvailable = MutableStateFlow(provider.fusedAvailable)
    val fusedAvailable: StateFlow<Boolean> = _fusedAvailable.asStateFlow()

    /** Drivable road polylines of the latest speed-limit lookup (cursor snapping, alert filtering). */
    val roads: List<RoadLine> get() = speedLimitProvider.roads

    val sabrePlugins: StateFlow<List<InstalledPlugin>> get() = sabreHost.plugins
    val activePlugin: StateFlow<PluginInfo?> get() = sabreHost.active
    val sabreStatus: StateFlow<SabreStatus> get() = sabreHost.status
    val lastFetchError: StateFlow<String?> get() = sabreHost.lastFetchError

    private val _sabreAlerts = MutableStateFlow<List<SabreAlert>>(emptyList())
    val sabreAlerts: StateFlow<List<SabreAlert>> = _sabreAlerts.asStateFlow()

    private val _radars = MutableStateFlow<List<Radar>>(emptyList())
    val radars: StateFlow<List<Radar>> = _radars.asStateFlow()

    private val _datasetMeta = MutableStateFlow(RadarDatasetMeta())
    val datasetMeta: StateFlow<RadarDatasetMeta> = _datasetMeta.asStateFlow()

    private val _datasetWarnings = MutableStateFlow<List<String>>(emptyList())
    val datasetWarnings: StateFlow<List<String>> = _datasetWarnings.asStateFlow()

    private val _speedLimit = MutableStateFlow<SpeedLimit?>(null)
    val speedLimit: StateFlow<SpeedLimit?> = _speedLimit.asStateFlow()

    private val _proximityStates = MutableStateFlow<List<ProximityState>>(emptyList())
    val proximityStates: StateFlow<List<ProximityState>> = _proximityStates.asStateFlow()

    private val _mutedKeys = MutableStateFlow<Set<String>>(emptySet())
    val mutedKeys: StateFlow<Set<String>> = _mutedKeys.asStateFlow()

    private val _overspeeding = MutableStateFlow(false)
    val overspeeding: StateFlow<Boolean> = _overspeeding.asStateFlow()

    private val _flashToken = MutableStateFlow(0)
    val flashToken: StateFlow<Int> = _flashToken.asStateFlow()

    private val _flashCount = MutableStateFlow(3)
    val flashCount: StateFlow<Int> = _flashCount.asStateFlow()

    private val _riskSnapshot = MutableStateFlow<RiskSnapshot?>(null)
    val riskSnapshot: StateFlow<RiskSnapshot?> = _riskSnapshot.asStateFlow()

    // --- Driver Score state (collect these inside the Driving Score / leaderboard composables) --

    private val _driverProfiles = MutableStateFlow<List<DriverProfile>>(emptyList())
    val driverProfiles: StateFlow<List<DriverProfile>> = _driverProfiles.asStateFlow()

    private val _currentDriverId = MutableStateFlow<String?>(null)
    val currentDriverId: StateFlow<String?> = _currentDriverId.asStateFlow()

    private val _driverStats = MutableStateFlow<List<DriverProfileStats>>(emptyList())
    val driverStats: StateFlow<List<DriverProfileStats>> = _driverStats.asStateFlow()

    /** The trip that just ended and waits for the user's keep / reassign / discard, or null. */
    private val _tripReview = MutableStateFlow<ScoredTrip?>(null)
    val tripReview: StateFlow<ScoredTrip?> = _tripReview.asStateFlow()

    // --- Local control-hotspot log (full edition; see core/Hotspots) ------------------------------

    /** Every SABRE police / camera report kept locally so far (empty in the legal edition). */
    val hotspotEvents: StateFlow<List<HotspotEvent>> get() = hotspotStore.events

    /** The logged reports clustered into spots with weekday × hour histograms. */
    val hotspotClusters: StateFlow<List<HotspotCluster>> =
        hotspotStore.events.map { Hotspots.clusters(it) }
            .stateIn(scope, SharingStarted.Eagerly, emptyList())

    // --- Fuel prices on the map (toggle `AppSettings.fuelPriceOnMap`) ------------------------------

    /** Stations around the driver that feed the map price labels (empty while the toggle is off). */
    private val _fuelMapStations = MutableStateFlow<List<FuelStation>>(emptyList())
    val fuelMapStations: StateFlow<List<FuelStation>> = _fuelMapStations.asStateFlow()

    /**
     * Traffic segments currently drawn by the phone map (the same [TrafficData.near] selection
     * as `RadarWayMapController.showTraffic`): empty while `AppSettings.trafficColoursOnMap` is
     * off or no flow sheet is loaded. Read by the Android Auto surface to draw the same colours.
     */
    private val _trafficMapSegments = MutableStateFlow<List<com.radarway.app.core.TrafficSegment>>(emptyList())
    val trafficMapSegments: StateFlow<List<com.radarway.app.core.TrafficSegment>> =
        _trafficMapSegments.asStateFlow()

    /** Where the last map fuel fetch was made, and when — throttles the feed (move + interval). */
    private var fuelFetchPoint: LatLon? = null
    private var fuelFetchAtMs: Long = 0L

    private val _activeNav = MutableStateFlow<ActiveNavigation?>(null)
    val activeNav: StateFlow<ActiveNavigation?> = _activeNav.asStateFlow()

    private val _navHud = MutableStateFlow<NavHud?>(null)
    val navHud: StateFlow<NavHud?> = _navHud.asStateFlow()

    private val _navMessage = MutableStateFlow<String?>(null)
    val navMessage: StateFlow<String?> = _navMessage.asStateFlow()

    private val _voiceOptions = MutableStateFlow<List<String>>(emptyList())
    val voiceOptions: StateFlow<List<String>> = _voiceOptions.asStateFlow()

    /** True-north compass heading for walking navigation, or null until the first sensor event. */
    val compassHeading: StateFlow<Double?> get() = headingSensor.heading

    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo.asStateFlow()

    private val _updateStatus = MutableStateFlow<String?>(null)
    val updateStatus: StateFlow<String?> = _updateStatus.asStateFlow()

    private val _updateChecking = MutableStateFlow(false)
    val updateChecking: StateFlow<Boolean> = _updateChecking.asStateFlow()

    /**
     * Incremented every time an update check finds a newer release, so the UI can un-dismiss its
     * update banner (same reset the old Compose effect did with `updateDismissed = false`).
     */
    private val _updateBannerToken = MutableStateFlow(0)
    val updateBannerToken: StateFlow<Int> = _updateBannerToken.asStateFlow()

    /** In-app APK download state (idle / downloading with progress / ready to install / failed). */
    private val _updateDownload = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val updateDownload: StateFlow<UpdateDownloadState> = _updateDownload.asStateFlow()
    private val updateDownloader = UpdateDownloader()
    private var updateDownloadJob: Job? = null

    // --- On-device POI index (offline category search) -------------------------------------------
    private val poiIndexManager = PoiIndexManager(appContext.filesDir, appContext.cacheDir, updateDownloader)
    /** Kept in sync with the index file on disk (re-opens after a download / delete). */
    val poiIndex: PoiIndex = ManagedPoiIndex(poiIndexManager.dbFile)
    /** Availability + provenance of the on-device POI index (Settings, status line). */
    val poiIndexStatus: StateFlow<PoiIndexStatus> get() = poiIndexManager.status
    /** Progress of the POI-index download/install. */
    val poiIndexDownload: StateFlow<PoiIndexDownloadState> get() = poiIndexManager.download
    private var poiIndexJob: Job? = null

    fun refreshPoiIndexStatus() {
        poiIndexManager.refreshStatus()
    }

    /**
     * Looks up the newest published POI index (`poi-fr-*` release) and downloads + installs it.
     * The current database is kept until the new one is validated; the result is published on
     * [poiIndexDownload].
     */
    fun downloadPoiIndex() {
        if (poiIndexManager.download.value is PoiIndexDownloadState.Downloading) return
        val token = settingsStore.settings.value.updateCheckToken?.takeIf { it.isNotBlank() }
            ?: BuildConfig.UPDATE_TOKEN.takeIf { it.isNotBlank() }
        poiIndexJob?.cancel()
        poiIndexJob = scope.launch {
            val release = poiIndexManager.latestRelease(token)
            if (release == null) {
                poiIndexManager.markFailed("no index release found")
                return@launch
            }
            poiIndexManager.downloadAndInstall(release, token)
        }
    }

    /** Removes the on-device POI index (search falls back to the online path immediately). */
    fun deletePoiIndex() {
        poiIndexManager.deleteIndex()
    }

    private val weatherClient = WeatherClient()

    private val _weather = MutableStateFlow<WeatherSnapshot?>(null)
    /** Latest weather at the driver's position (for the Dynamic theme), refreshed every 15 min. */
    val weather: StateFlow<WeatherSnapshot?> = _weather.asStateFlow()

    // --- Internal plumbing -----------------------------------------------------------------------
    private val reconnectNonce = MutableStateFlow(0)
    private val updateCheckNonce = MutableStateFlow(0)

    @Volatile
    private var mapController: RadarWayMapController? = null

    @Volatile
    private var allAlertsSnapshot: List<SabreAlert> = emptyList()

    private data class SabreFetchKey(
        val enabled: Boolean,
        val activePackage: String?,
        val intervalSeconds: Int,
        val showSabreAlerts: Boolean
    )

    init {
        poiIndexManager.refreshStatus()
        startLoops()
        scope.launch {
            while (true) {
                try {
                    // Battery: weather only feeds the Dynamic (weather & time) theme — do not
                    // poll Open-Meteo for users on the other themes.
                    if (settingsStore.settings.value.themeMode == ThemeMode.DYNAMIC) {
                        val loc = provider.location.value
                        if (loc != null) {
                            val snap = weatherClient.current(loc.lat, loc.lon)
                            if (snap != null) _weather.value = snap
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(15 * 60_000L)
            }
        }
    }

    // --- Lifecycle / actions ---------------------------------------------------------------------

    /** Starts location tracking (idempotent). Called by [DriveService.onCreate]. */
    fun start() {
        try {
            provider.refreshPermission()
        } catch (_: Throwable) {
        }
        try {
            provider.start()
        } catch (_: Throwable) {
        }
    }

    /** Stops location tracking (notification "Stop" action / app closed). */
    fun stopLocation() {
        finalizeTrip()
        try {
            provider.stop()
        } catch (_: Throwable) {
        }
    }

    /** Called by [DriveService.onDestroy]: a trip still running when the service dies is finalised. */
    fun onServiceDestroyed() {
        finalizeTrip()
    }

    /** Called from `MainActivity.onStart`: refresh permission, start location and the service. */
    fun onActivityStarted() {
        start()
        try {
            if (provider.permissionGranted.value) DriveService.start(appContext)
        } catch (_: Throwable) {
        }
    }

    /** Re-reads the permission and (re)starts location, e.g. after the permission dialog. */
    fun refreshLocation() {
        start()
    }

    fun hasPermission(): Boolean = try {
        provider.hasPermission()
    } catch (_: Throwable) {
        false
    }

    /** Attaches/detaches the Compose-owned map controller; replays route and alerts when attached. */
    fun attachMapController(controller: RadarWayMapController?) {
        mapController = controller
        if (controller == null) return
        try {
            controller.onAlternativeTap = { kindName -> onAlternativeTapped(kindName) }
            val nav = _activeNav.value
            if (nav != null) {
                val alternates = nav.plan.options
                    .filter { it.kind != nav.option.kind }
                    .map { AltRoute(it.kind.name, it.geometry) }
                controller.showRoute(nav.option.geometry, alternates, nav.plan.destination)
            }
            val loc = provider.location.value
            val current = settingsStore.settings.value
            controller.showAlerts(allAlertsSnapshot, loc?.let { LatLon(it.lat, it.lon) }, current)
            controller.showZones(allAlertsSnapshot)
            controller.showFuelPrices(
                _fuelMapStations.value,
                CarEnergy.orderedFuels(current.fuelTypesEnabled, current.carEnergy),
                loc?.let { LatLon(it.lat, it.lon) }
            )
        } catch (_: Throwable) {
        }
    }

    fun detachMapController(controller: RadarWayMapController) {
        if (mapController === controller) mapController = null
    }

    fun updateSettings(updated: AppSettings) {
        scope.launch {
            try {
                settingsStore.update { updated }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    // --- Driver Score actions ---------------------------------------------------------------------

    fun addDriverProfile(name: String, colorArgb: Int) {
        scope.launch {
            try {
                driverScoreStore.addProfile(name, colorArgb)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    fun renameDriverProfile(id: String, name: String) {
        scope.launch {
            try {
                driverScoreStore.renameProfile(id, name)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    fun deleteDriverProfile(id: String) {
        scope.launch {
            try {
                driverScoreStore.deleteProfile(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    fun setCurrentDriver(id: String?) {
        scope.launch {
            try {
                driverScoreStore.setCurrentProfile(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    /** Recomputes the week / month averages against the current clock (called when Settings opens). */
    fun refreshDriverStats() {
        try {
            val data = driverScoreStore.data.value
            _driverStats.value = DriverScoreStats.compute(data.trips, data.profiles, System.currentTimeMillis())
        } catch (_: Throwable) {
        }
    }

    /** Trip-end popup: keep the trip for the profile it was recorded under. */
    fun dismissTripReview() {
        _tripReview.value = null
    }

    /** Trip-end popup: move the trip to another profile ("wasn't me"). */
    fun reassignTripReview(profileId: String) {
        val trip = _tripReview.value ?: return
        scope.launch {
            try {
                driverScoreStore.reassignTrip(trip.id, profileId)
                _tripReview.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    /** Trip-end popup: delete the trip ("wasn't me", discard). */
    fun discardTripReview() {
        val trip = _tripReview.value ?: return
        scope.launch {
            try {
                driverScoreStore.deleteTrip(trip.id)
                _tripReview.value = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    fun selectSabrePlugin(packageName: String?) {
        scope.launch {
            try {
                settingsStore.setSabrePlugin(packageName)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    fun refreshPlugins() {
        scope.launch {
            try {
                sabreHost.refreshPlugins()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    fun reconnectSabre() {
        reconnectNonce.value = reconnectNonce.value + 1
    }

    fun testBeep(sound: AlertSound) {
        try {
            beeper.play(sound, ProximityLevel.YELLOW, settingsStore.settings.value.vibrationEnabled)
        } catch (_: Throwable) {
        }
    }

    fun testVoice() {
        try {
            ttsSpeaker.speak(testSentence(settingsStore.settings.value.directionsLanguage.tag))
        } catch (_: Throwable) {
        }
    }

    fun startNavigation(plan: RoutePlan, option: RouteOption) {
        _activeNav.value = ActiveNavigation(
            plan = plan,
            option = option,
            startedAtMs = System.currentTimeMillis()
        )
        _navMessage.value = null
        voiceAnnouncer.reset()
        alertVoiceAnnouncer.reset()
        // Driver Score: a driving navigation starts a scored trip right away (walking never does).
        if (plan.mode == TravelMode.DRIVING) startTrip(navigating = true)
        val alternates = plan.options
            .filter { it.kind != option.kind }
            .map { AltRoute(it.kind.name, it.geometry) }
        val ctrl = mapController
        ctrl?.resetPanLatch()
        ctrl?.showRoute(option.geometry, alternates, plan.destination)
        provider.location.value?.let { loc ->
            ctrl?.recenter(LatLon(loc.lat, loc.lon), RadarWayMapController.NAVIGATION_ZOOM)
        }
    }

    /** Tapping an alternative line on the map switches the active route to that option. */
    private fun onAlternativeTapped(kindName: String) {
        val nav = _activeNav.value ?: return
        val option = nav.plan.options.firstOrNull { it.kind.name == kindName } ?: return
        if (option.kind == nav.option.kind) return
        startNavigation(nav.plan, option)
        _navMessage.value = UiText.t("Route switched", "Itinéraire modifié") + " · ${option.kind.label}"
    }

    fun stopNavigation() {
        // Driver Score: stopping a navigated drive ends (and saves) its trip.
        if (activeTrip?.navigating == true) finalizeTrip()
        _activeNav.value = null
        _navHud.value = null
        _navMessage.value = null
        voiceAnnouncer.reset()
        alertVoiceAnnouncer.reset()
        try {
            ttsSpeaker.stop()
        } catch (_: Throwable) {
        }
        mapController?.clearRoute()
        mapController?.resetBearing()
    }

    fun confirmAlert(alert: SabreAlert): Boolean {
        val loc = provider.location.value
        val ok = loc != null && sabreHost.confirm(alert, loc, false)
        _navMessage.value = if (ok) {
            "Here ✓ ${alert.type.label} confirmed"
        } else {
            "Could not confirm ${alert.type.label} — no SABRE plugin or GPS"
        }
        return ok
    }

    fun discardAlert(alert: SabreAlert): Boolean {
        val loc = provider.location.value
        val ok = loc != null && sabreHost.discard(alert, loc, false)
        _navMessage.value = if (ok) {
            "Not here ✗ ${alert.type.label} reported as not there"
        } else {
            "Could not report ${alert.type.label} — no SABRE plugin or GPS"
        }
        return ok
    }

    fun reportAlert(type: AlertType, opposite: Boolean, test: Boolean): Boolean {
        // Legal edition: MOBILE_CAMERA reports are not offered (nor sent), even if asked directly.
        if (BuildConfig.LEGAL_ZONES && type == AlertType.MOBILE_CAMERA) return false
        val loc = provider.location.value
        return loc != null && sabreHost.report(type, loc, opposite, 0, test)
    }

    fun muteAlert(alert: SabreAlert) {
        _mutedKeys.update { it + alert.dedupeKey() }
        _navMessage.value = UiText.t("Muted this", "Sourdine") + " — ${alert.type.label}"
    }

    fun clearNavMessage() {
        _navMessage.value = null
    }

    fun checkForUpdatesNow() {
        updateCheckNonce.value = updateCheckNonce.value + 1
    }

    /**
     * Downloads the newest release's APK matching this device's ABI into the app cache, using
     * the built-in (or overridden) update token — users never open GitHub. Progress and result
     * are exposed on [updateDownload]; the UI hands the finished file to the system installer.
     * No-op while a download is already running or when no update is known.
     */
    fun downloadUpdate() {
        val info = _updateInfo.value ?: return
        if (_updateDownload.value is UpdateDownloadState.Downloading) return
        val abis = try {
            Build.SUPPORTED_ABIS.toList()
        } catch (_: Throwable) {
            emptyList()
        }
        val asset = info.pickApk(abis, legal = BuildConfig.LEGAL_ZONES) ?: return
        val url = asset.downloadUrl ?: return
        val version = info.version
        val expected = asset.sizeBytes ?: -1L
        val target = File(UpdateDownloader.apkDir(appContext.cacheDir), UpdateDownloader.apkFileName(version))
        // A complete download from an earlier attempt/session is reused as-is.
        if (target.exists() && target.length() > 0L && (expected <= 0L || target.length() == expected)) {
            _updateDownload.value = UpdateDownloadState.Ready(target, version)
            return
        }
        val current = settingsStore.settings.value
        val token = current.updateCheckToken?.takeIf { it.isNotBlank() }
            ?: BuildConfig.UPDATE_TOKEN.takeIf { it.isNotBlank() }
        _updateDownload.value = UpdateDownloadState.Downloading(0L, expected)
        updateDownloadJob?.cancel()
        updateDownloadJob = scope.launch {
            try {
                updateDownloader.downloadTo(
                    file = target,
                    url = url,
                    token = token,
                    expectedSizeBytes = expected,
                    onProgress = { done, total ->
                        _updateDownload.value = UpdateDownloadState.Downloading(done, total)
                    }
                )
                _updateDownload.value = UpdateDownloadState.Ready(target, version)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _updateDownload.value = UpdateDownloadState.Failed(e.message ?: "network error")
            }
        }
    }

    /** Cancels a running download and forgets its state (e.g. a newer release was found). */
    private fun resetUpdateDownload() {
        try {
            updateDownloadJob?.cancel()
        } catch (_: Throwable) {
        }
        updateDownloadJob = null
        if (_updateDownload.value !is UpdateDownloadState.Idle) {
            _updateDownload.value = UpdateDownloadState.Idle
        }
    }

    /** Current road-closure alert positions (road closures, lane closures, roadworks). */
    private fun closurePoints(): List<LatLon> = allAlertsSnapshot
        .filter { it.type.isRoadClosure && it.lat.isFinite() && it.lon.isFinite() }
        .map { LatLon(it.lat, it.lon) }

    /** The alert currently shown on the map with [key] (its dedupe key), or null when it is gone. */
    fun alertByKey(key: String): SabreAlert? = allAlertsSnapshot.firstOrNull { it.dedupeKey() == key }

    /**
     * Re-computes the active route from the driver's current position to the plan's destination
     * (same stops, mode and avoid-tolls), optionally excluding [excludeLocations] (road closures).
     * Among the returned options the first one clear of [clearOf] points wins (else the best
     * option). Updates the active navigation and the map, resets the voice announcers; returns
     * true when a new route was applied. Messages/announcements are left to the caller.
     */
    private suspend fun rerouteActive(
        nav: ActiveNavigation,
        loc: DriverLocation,
        excludeLocations: List<LatLon> = emptyList(),
        clearOf: List<LatLon> = emptyList()
    ): Boolean {
        val origin = LatLon(loc.lat, loc.lon)
        val query = RouteQuery(
            origin = origin,
            stops = nav.plan.stops,
            mode = nav.plan.mode,
            avoidTolls = nav.plan.avoidTolls,
            excludeLocations = excludeLocations
        )
        val candidates = router.route(query)
        val options = RouteMath.buildOptions(
            candidates,
            nav.plan.mode,
            false,
            timeFactor = settingsStore.settings.value.etaFactor
        ) { 0.0 }
        val preferred = if (clearOf.isEmpty()) {
            emptyList()
        } else {
            options.filter { ClosureMath.closuresOnPath(clearOf, it.geometry).isEmpty() }
        }
        val best = preferred.firstOrNull() ?: options.firstOrNull() ?: return false
        val newPlan = nav.plan.copy(
            origin = origin,
            options = options,
            generatedAtMs = System.currentTimeMillis()
        )
        _activeNav.value = nav.copy(plan = newPlan, option = best)
        mapController?.showRoute(best.geometry, emptyList(), nav.plan.destination)
        voiceAnnouncer.reset()
        alertVoiceAnnouncer.reset()
        return true
    }

    /** Risk per 100 km of [candidate] against the current official radars and SABRE alerts. */
    fun routeRisk(candidate: RouteCandidate): Double = RiskModel.routeRiskPer100Km(
        geometry = candidate.geometry,
        lengthMeters = candidate.distanceMeters,
        radars = riskRadars(),
        alerts = allAlertsSnapshot.filter { !it.hidden },
        hotspots = riskHotspots(),
        slot = hotspotSlotNow()
    )

    /**
     * Positions of the radars and SABRE police alerts a candidate route passes (the same hits
     * [routeRisk] counts), plus the control hotspots active at this weekday × hour (full edition)
     * so the lowest-risk planner can re-route around them too.
     */
    fun riskPointsOn(candidate: RouteCandidate): List<LatLon> {
        val hits = RiskModel.routeHits(
            geometry = candidate.geometry,
            lengthMeters = candidate.distanceMeters,
            radars = riskRadars(),
            alerts = allAlertsSnapshot.filter { !it.hidden }
        )
        val hotspots = RiskModel.routeHotspotHits(
            geometry = candidate.geometry,
            lengthMeters = candidate.distanceMeters,
            hotspots = riskHotspots(),
            slot = hotspotSlotNow()
        )
        return hits.locations + hotspots.map { it.latLon }
    }

    /**
     * Official radars feeding the risk score: none in the legal edition — their effect comes from
     * the generic "Zone de contrôle" alerts instead (no camera point anywhere in that build).
     */
    private fun riskRadars(): List<Radar> = if (BuildConfig.LEGAL_ZONES) emptyList() else _radars.value

    /** Local control hotspots feed the risk model in the full edition only (Serein stays generic). */
    private fun riskHotspots(): List<HotspotCluster> =
        if (BuildConfig.LEGAL_ZONES) emptyList() else hotspotClusters.value

    /** Current weekday × hour slot for the time-aware risk, or -1 in the legal edition. */
    private fun hotspotSlotNow(): Int =
        if (BuildConfig.LEGAL_ZONES) -1 else Hotspots.slotOf(System.currentTimeMillis())

    /** Deletes the local control-hotspot log (the heatmap screen's clear action). */
    suspend fun clearHotspots() {
        hotspotStore.clear()
    }

    // --- Driver Score trip lifecycle -------------------------------------------------------------

    /**
     * Starts a scored trip for the current driver profile when the opt-in is on. A driving
     * navigation starts one immediately; free driving starts one as soon as the vehicle moves
     * ([DriverScoreMath.MOVING_KMH], checked by the proximity loop). Idempotent: a running trip is
     * just upgraded to "navigating" when navigation starts in the middle of it.
     */
    private fun startTrip(navigating: Boolean) {
        val running = activeTrip
        if (running != null) {
            if (navigating) running.navigating = true
            return
        }
        val current = settingsStore.settings.value
        if (!current.driverScoreEnabled) return
        val profileId = driverScoreStore.data.value.currentProfileId ?: return
        val trip = ActiveTrip(
            profileId = profileId,
            startedAtMs = System.currentTimeMillis(),
            tracker = DriverScoreTracker(current.overspeedToleranceKmh),
            navigating = navigating
        )
        activeTrip = trip
        harshDetector.reset()
        driveMotionSensor.onSample = sample@{ timestampMs, east, north, up ->
            // Only count harsh events while this trip runs; speed/course come from the latest fix.
            val live = activeTrip ?: return@sample
            val loc = provider.location.value
            try {
                val event = harshDetector.onSample(
                    timestampMs,
                    east,
                    north,
                    up,
                    loc?.headingDeg,
                    speedKmhOf(loc?.speedMps)
                )
                if (event != null) live.tracker.onHarshEvent(event)
            } catch (_: Throwable) {
            }
        }
        try {
            driveMotionSensor.start()
        } catch (_: Throwable) {
        }
    }

    /**
     * Feeds one location fix (each fix once) to the running trip. Free-driving trips end on their
     * own once the car has been stationary for [TRIP_STATIONARY_END_MS]; navigated trips end on
     * arrival or when navigation is stopped.
     */
    private fun feedTrip(loc: DriverLocation, speedKmh: Double?, limitKmh: Int?, now: Long) {
        val trip = activeTrip ?: return
        if (loc.timestampMs <= trip.lastFixMs) return
        val point = LatLon(loc.lat, loc.lon)
        val delta = trip.lastPoint?.let { Geo.distanceMeters(it, point) } ?: 0.0
        try {
            trip.tracker.onFix(loc.timestampMs, speedKmh, limitKmh, delta)
        } catch (_: Throwable) {
        }
        trip.lastFixMs = loc.timestampMs
        trip.lastPoint = point
        if (trip.navigating) return
        if (speedKmh != null && speedKmh >= TRIP_STATIONARY_KMH) {
            trip.stationarySinceMs = null
        } else {
            val since = trip.stationarySinceMs
            if (since == null) {
                trip.stationarySinceMs = now
            } else if (now - since >= TRIP_STATIONARY_END_MS) {
                finalizeTrip()
            }
        }
    }

    /**
     * Ends the running trip: unregisters the motion sensor, scores the accumulators and, when the
     * trip is worth saving, writes ONE summary to the store and raises the trip-review popup.
     * Idempotent.
     */
    private fun finalizeTrip() {
        val trip = activeTrip ?: return
        activeTrip = null
        driveMotionSensor.onSample = null
        try {
            driveMotionSensor.stop()
        } catch (_: Throwable) {
        }
        harshDetector.reset()
        val now = System.currentTimeMillis()
        val score = try {
            trip.tracker.finish(now)
        } catch (_: Throwable) {
            return
        }
        if (!DriverScoreMath.isWorthSaving(score)) return
        if (driverScoreStore.data.value.profiles.none { it.id == trip.profileId }) return
        val scored = ScoredTrip.from(
            profileId = trip.profileId,
            startedAtMs = trip.startedAtMs,
            endedAtMs = now,
            score = score
        )
        _tripReview.value = scored
        scope.launch {
            try {
                driverScoreStore.addTrip(scored)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    // --- Background loops (copied from the former Compose LaunchedEffects) ------------------------

    private fun startLoops() {
        // Driver Score store: profiles, the current driver and the per-profile averages.
        scope.launch {
            try {
                driverScoreStore.data.collect { data ->
                    _driverProfiles.value = data.profiles
                    _currentDriverId.value = data.currentProfileId
                    _driverStats.value = DriverScoreStats.compute(
                        data.trips,
                        data.profiles,
                        System.currentTimeMillis()
                    )
                    // A trip review whose trip is gone (profile deleted, trip discarded) closes.
                    val review = _tripReview.value
                    if (review != null && data.trips.none { it.id == review.id }) {
                        _tripReview.value = null
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Driver Score opt-out: turning the switch off ends a running trip (and saves it).
        scope.launch {
            try {
                settingsStore.settings
                    .map { it.driverScoreEnabled }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        if (!enabled) finalizeTrip()
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Fuel prices on the map (toggle): nearby stations around the driver, fetched at most
        // every [FUEL_MAP_MIN_INTERVAL_MS] and only after [FUEL_MAP_MOVE_METERS] of travel. Nothing
        // is fetched while the switch is off (or the car is electric), and the labels are cleared.
        scope.launch {
            while (isActive) {
                try {
                    val current = settingsStore.settings.value
                    val loc = provider.location.value
                    val onMap = current.fuelPriceOnMap &&
                        CarEnergy.fromCode(current.carEnergy).usesFuelPrices
                    if (!onMap) {
                        if (_fuelMapStations.value.isNotEmpty()) {
                            _fuelMapStations.value = emptyList()
                            fuelFetchPoint = null
                            mapController?.showFuelPrices(emptyList(), emptyList(), null)
                        }
                    } else if (loc != null) {
                        val here = LatLon(loc.lat, loc.lon)
                        val last = fuelFetchPoint
                        val now = System.currentTimeMillis()
                        val moved = last == null || Geo.distanceMeters(last, here) >= FUEL_MAP_MOVE_METERS
                        if (moved && now - fuelFetchAtMs >= FUEL_MAP_MIN_INTERVAL_MS) {
                            fuelFetchAtMs = now
                            fuelFetchPoint = here
                            val stations = fuelPrices.nearby(
                                loc.lat,
                                loc.lon,
                                radiusKm = FUEL_MAP_RADIUS_KM,
                                limit = 100
                            )
                            _fuelMapStations.value = stations
                            mapController?.showFuelPrices(
                                stations,
                                CarEnergy.orderedFuels(current.fuelTypesEnabled, current.carEnergy),
                                here
                            )
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(FUEL_MAP_POLL_MS)
            }
        }

        // Fuel settings: switching the map layer off (or choosing an electric car) clears the labels
        // at once; changing the enabled fuels / My Car repaints the labels and schedules one fresh fetch.
        scope.launch {
            try {
                settingsStore.settings
                    .map {
                        FuelMapKey(
                            onMap = it.fuelPriceOnMap &&
                                CarEnergy.fromCode(it.carEnergy).usesFuelPrices,
                            fuels = it.fuelTypesEnabled,
                            carEnergy = it.carEnergy
                        )
                    }
                    .distinctUntilChanged()
                    .collect { key ->
                        try {
                            if (!key.onMap) {
                                _fuelMapStations.value = emptyList()
                                fuelFetchPoint = null
                                mapController?.showFuelPrices(emptyList(), emptyList(), null)
                            } else {
                                fuelFetchPoint = null
                                val loc = provider.location.value
                                if (loc != null) {
                                    mapController?.showFuelPrices(
                                        _fuelMapStations.value,
                                        CarEnergy.orderedFuels(key.fuels, key.carEnergy),
                                        LatLon(loc.lat, loc.lon)
                                    )
                                }
                            }
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Traffic colours on the map (Settings › Map): shared TomTom flow sheet. The tiny manifest
        // is polled every [TRAFFIC_POLL_MS]; the sheet itself (~6 MB gz, parsed off-stream on the IO
        // dispatcher into flat arrays) is only downloaded when its generated_at changed AND at most
        // every [TRAFFIC_REFRESH_MS], so driving does not pull it every 2 minutes. The sheet cached
        // by the previous run is drawn first (no waiting on the network); without one the loop
        // retries every [TRAFFIC_BOOT_TICK_MS] / [TRAFFIC_BOOT_POLL_MS] until data arrives, so the
        // colours appear while stationary too. The segments within [TRAFFIC_RADIUS_M] of the driver
        // (nearest first, at most [TRAFFIC_MAX_SEGMENTS]) are drawn and only re-selected after
        // [TRAFFIC_REFILTER_METERS] of travel.
        scope.launch {
            var sheetAt = -1L
            var sheet = TrafficData.EMPTY
            var drawnCenter: LatLon? = null
            var lastPollMs = 0L
            var lastSheetMs = 0L
            var drewAnything = false
            var cacheChecked = false
            while (isActive) {
                try {
                    val current = settingsStore.settings.value
                    val loc = provider.location.value
                    if (!current.trafficColoursOnMap) {
                        if (drewAnything) {
                            drewAnything = false
                            sheet = TrafficData.EMPTY
                            drawnCenter = null
                            sheetAt = -1L
                            lastSheetMs = 0L
                            mapController?.showTraffic(emptyList())
                            _trafficMapSegments.value = emptyList()
                        }
                        cacheChecked = false
                        lastPollMs = 0L
                    } else if (loc != null) {
                        val here = LatLon(loc.lat, loc.lon)
                        val now = System.currentTimeMillis()
                        // Instant start: draw the sheet kept from the previous run first.
                        if (!cacheChecked && sheet.segmentCount == 0) {
                            cacheChecked = true
                            val cached = trafficClient.cachedSheet()
                            if (cached != null && cached.segmentCount > 0) {
                                sheet = cached
                                sheetAt = cached.generatedAt
                                lastSheetMs = 0L
                                lastPollMs = 0L
                            }
                        }
                        var refreshed = false
                        val pollEvery = if (sheet.segmentCount == 0) TRAFFIC_BOOT_POLL_MS else TRAFFIC_POLL_MS
                        if (now - lastPollMs >= pollEvery) {
                            lastPollMs = now
                            val generated = trafficClient.manifestGeneratedAt()
                            if (generated != null && generated != sheetAt &&
                                now - lastSheetMs >= TRAFFIC_REFRESH_MS
                            ) {
                                val fresh = trafficClient.sheet()
                                if (fresh != null && fresh.segmentCount > 0) {
                                    sheet = fresh
                                    sheetAt = generated
                                    lastSheetMs = now
                                    refreshed = true
                                }
                            }
                        }
                        val moved = drawnCenter == null ||
                            Geo.distanceMeters(drawnCenter!!, here) >= TRAFFIC_REFILTER_METERS
                        if (sheet.segmentCount > 0 && (moved || refreshed)) {
                            drawnCenter = here
                            val near = withContext(Dispatchers.IO) {
                                sheet.near(here, TRAFFIC_RADIUS_M, TRAFFIC_MAX_SEGMENTS)
                            }
                            mapController?.showTraffic(near)
                            _trafficMapSegments.value = near
                            drewAnything = true
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(if (sheet.segmentCount > 0) TRAFFIC_TICK_MS else TRAFFIC_BOOT_TICK_MS)
            }
        }

        // Merged alert list (official CSV radars + SABRE plugin alerts), kept as a snapshot.
        scope.launch {
            try {
                combine(_radars, _sabreAlerts, settingsStore.settings) { radarList, sabreList, currentSettings ->
                    if (BuildConfig.LEGAL_ZONES) {
                        // Legal edition: every camera (official CSV radars and camera-category SABRE
                        // reports) becomes ONE generic "Zone de contrôle" area — no camera point, no
                        // camera kind, no speed limit. Police alerts and other hazards stay as-is.
                        val officialZones = if (currentSettings.showOfficialRadars) {
                            radarList.mapNotNull { ControlZones.zoneForRadar(it, zoneIndex) }
                        } else {
                            emptyList()
                        }
                        val sabreZones = if (currentSettings.showSabreAlerts) {
                            sabreList.mapNotNull { ControlZones.fromCameraAlert(it) }
                        } else {
                            emptyList()
                        }
                        val zones = officialZones + sabreZones
                        val sabre = if (currentSettings.showSabreAlerts) {
                            // Duplicate police reports around an official radar stay hidden (same
                            // shadowing rule as the full build); camera reports are zones above.
                            val nonCamera = sabreList.filter { it.category != AlertCategory.CAMERA }
                            val shownRadars = if (currentSettings.showOfficialRadars) radarList else emptyList()
                            AlertShadowing.markHidden(shownRadars, nonCamera)
                        } else {
                            emptyList()
                        }
                        zones.map { ControlZones.toAlert(it) } + sabre
                    } else {
                        val official = if (currentSettings.showOfficialRadars) {
                            radarList.map { it.toRadarAlert() }
                        } else {
                            emptyList()
                        }
                        val sabre = if (currentSettings.showSabreAlerts) {
                            // SABRE police / camera reports next to an official radar duplicate it:
                            // flagged hidden — grey on the map, ignored by banner, beeper and risk.
                            val shownRadars = if (currentSettings.showOfficialRadars) radarList else emptyList()
                            AlertShadowing.markHidden(shownRadars, sabreList)
                        } else {
                            emptyList()
                        }
                        official + sabre
                    }
                }.collect { alerts ->
                    allAlertsSnapshot = alerts
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Official radar dataset.
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { repository.load() }
                _radars.value = result.radars
                _datasetMeta.value = result.meta
                _datasetWarnings.value = result.warnings
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Legal edition: the road-section zones of the official radars (generated from OSM roads
        // by tools/zones/build_control_zones.py, shipped in the legal flavour's assets only).
        if (BuildConfig.LEGAL_ZONES) {
            scope.launch {
                try {
                    val zones = withContext(Dispatchers.IO) {
                        val text = try {
                            appContext.assets.open("data/control-zones-fr.json")
                                .bufferedReader(Charsets.UTF_8)
                                .use { it.readText() }
                        } catch (_: Throwable) {
                            null
                        }
                        ControlZones.parseZones(text)
                    }
                    zoneIndex = zones.associateBy { it.id }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
            }
        }

        // Location backend toggle: Google Play Services fused provider (falls back on its own).
        scope.launch {
            try {
                settingsStore.settings
                    .map { it.useFusedLocation }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        try {
                            provider.setFusedEnabled(enabled)
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Routing instructions in the user's directions language.
        scope.launch {
            try {
                settingsStore.settings
                    .map { it.directionsLanguage }
                    .distinctUntilChanged()
                    .collect { language ->
                        try {
                            router.language = language.tag
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Traffic-aware (time-dependent) routing: the Settings switch decides whether driving
        // requests send date_time so Valhalla can apply predicted / live speeds for that time.
        scope.launch {
            try {
                settingsStore.settings
                    .map { it.trafficAwareRouting }
                    .distinctUntilChanged()
                    .collect { enabled ->
                        try {
                            router.trafficAware = enabled
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Vehicle profile (Settings › Vehicle): car → auto costing, van/truck → truck costing with
        // the vehicle dimensions, bus → bus costing. Applied to every driving route request.
        scope.launch {
            try {
                settingsStore.settings
                    .map { it.vehicleProfile }
                    .distinctUntilChanged()
                    .collect { profile ->
                        try {
                            router.vehicle = profile
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Voice guidance (TTS, opt-in).
        scope.launch {
            try {
                settingsStore.settings
                    .map { Triple(it.directionsLanguage, it.voiceGuidanceEnabled, it.voiceName) }
                    .distinctUntilChanged()
                    .collectLatest { (language, enabled, voiceName) ->
                        try {
                            val tag = language.tag
                            voiceAnnouncer.language = tag
                            ttsSpeaker.setLanguage(tag)
                            if (enabled) {
                                ttsSpeaker.selectVoice(voiceName)
                                // The engine applies the language asynchronously; read the voice list once it settled.
                                delay(400)
                                _voiceOptions.value = ttsSpeaker.availableVoiceIds()
                            } else {
                                ttsSpeaker.stop()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // SABRE connect / plugin selection.
        scope.launch {
            try {
                combine(settingsStore.settings, reconnectNonce) { currentSettings, nonce ->
                    Triple(currentSettings.sabreEnabled, currentSettings.sabrePluginPackage, nonce)
                }.distinctUntilChanged().collectLatest { (enabled, pluginPackage, _) ->
                    try {
                        if (!enabled) {
                            sabreHost.disconnect()
                            _sabreAlerts.value = emptyList()
                            return@collectLatest
                        }
                        val available = sabreHost.refreshPlugins()
                        val wanted = pluginPackage?.takeIf { it.isNotBlank() }
                        val chosen = wanted ?: available.firstOrNull()?.packageName
                        if (chosen != null) sabreHost.connect(chosen)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // SABRE alert-fetch loop.
        scope.launch {
            try {
                combine(settingsStore.settings, sabreHost.active) { currentSettings, active ->
                    SabreFetchKey(
                        enabled = currentSettings.sabreEnabled,
                        activePackage = active?.packageName,
                        intervalSeconds = currentSettings.fetchIntervalSeconds,
                        showSabreAlerts = currentSettings.showSabreAlerts
                    )
                }.distinctUntilChanged().collectLatest { key ->
                    if (!key.enabled || key.activePackage == null) return@collectLatest
                    while (isActive) {
                        var intervalSeconds = 30
                        try {
                            val current = settingsStore.settings.value
                            if (!current.sabreEnabled) break
                            intervalSeconds = current.fetchIntervalSeconds
                            val loc = provider.location.value
                            if (loc != null) {
                                val fetched = sabreHost.fetchAlerts(
                                    location = loc,
                                    radiusM = FETCH_RADIUS_M,
                                    sources = current.sabreEnabledSources
                                )
                                _sabreAlerts.value = fetched.filter { current.isSabreSourceEnabled(it.source) }
                                // Local control-hotspot log (full edition only): every police /
                                // camera report received is kept on this phone, nothing uploaded.
                                if (!BuildConfig.LEGAL_ZONES) {
                                    val now = System.currentTimeMillis()
                                    val events = fetched.mapNotNull { Hotspots.eventFromAlert(it, now) }
                                    if (events.isNotEmpty()) hotspotStore.add(events)
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                        }
                        delay(intervalSeconds.coerceIn(5, 300) * 1_000L)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Compass heading sensor for walking navigation.
        scope.launch {
            try {
                _activeNav
                    .map { it?.plan?.mode == TravelMode.WALKING }
                    .distinctUntilChanged()
                    .collect { walkingNav ->
                        try {
                            if (walkingNav) headingSensor.start() else headingSensor.stop()
                        } catch (_: Throwable) {
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Magnetic declination for the compass heading.
        scope.launch {
            try {
                provider.location
                    .map { loc -> loc?.let { it.lat to it.lon } }
                    .distinctUntilChanged()
                    .collect { pair ->
                        if (pair == null) return@collect
                        val loc = provider.location.value ?: return@collect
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
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }

        // Speed-limit lookup loop (1 s). Skipped while navigating on foot: a pedestrian has no
        // speed limit to follow, and the lookup would only cost network and battery.
        scope.launch {
            while (isActive) {
                try {
                    val current = settingsStore.settings.value
                    val loc = provider.location.value
                    val walking = _activeNav.value?.plan?.mode == TravelMode.WALKING
                    if (!current.speedLimitLookupEnabled || walking) {
                        _speedLimit.value = null
                    } else if (loc != null) {
                        val limit = speedLimitProvider.lookup(
                            LatLon(loc.lat, loc.lon), current.vehicleProfile
                        )
                        _speedLimit.value = limit
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(1_000L)
            }
        }

        // Speed-limit prefetch ahead (5 s): along the route while navigating, along the heading otherwise.
        scope.launch {
            while (isActive) {
                try {
                    val current = settingsStore.settings.value
                    val loc = provider.location.value
                    val walking = _activeNav.value?.plan?.mode == TravelMode.WALKING
                    if (current.speedLimitLookupEnabled && loc != null && !walking) {
                        val here = LatLon(loc.lat, loc.lon)
                        val nav = _activeNav.value
                        val ahead = if (nav != null) {
                            pointsAlongAhead(nav.option.geometry, here, PREFETCH_LOOKAHEAD_M, PREFETCH_STEP_M)
                        } else {
                            pointsAheadByHeading(here, loc.headingDeg, PREFETCH_LOOKAHEAD_M, PREFETCH_STEP_M)
                        }
                        if (ahead.isNotEmpty()) speedLimitProvider.prefetch(ahead)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(PREFETCH_EVERY_MS)
            }
        }

        // Proximity loop (100 ms): levels, beeps, overspeed flash, risk, map alerts, notification.
        scope.launch {
            var lastAlertSignature = ""
            var lastRiskMs = 0L
            var lastNotifMs = 0L
            var lastNotifContent: DriveNotificationContent? = null
            val speedFilter = SpeedFilter()
            val counters = SessionCounters()
            // Relevance-filter cache: the filter projects the whole national alert list on the
            // route/current road, which is far too heavy for the 100 ms tick. It is recomputed
            // only when its inputs change: driver moved [RELEVANCE_REFRESH_METERS] metres, the
            // free-driving heading turned [RELEVANCE_HEADING_TURN_DEG] degrees, or the alert /
            // route / road lists changed.
            var relevant: List<SabreAlert> = emptyList()
            var relevanceDriver: LatLon? = null
            var relevanceAlerts: List<SabreAlert>? = null
            var relevanceRoute: List<LatLon>? = null
            var relevanceRoads: List<RoadLine>? = null
            var relevanceHeading: Double? = null
            var riskDriver: LatLon? = null
            var riskSpeeding = false
            var riskRadars: List<Radar>? = null
            var riskAlerts: List<SabreAlert>? = null
            while (isActive) {
                try {
                    val loc = provider.location.value
                    val current = settingsStore.settings.value
                    val alerts = allAlertsSnapshot
                    val now = System.currentTimeMillis()
                    if (loc != null) {
                        val driverPoint = LatLon(loc.lat, loc.lon)
                        // Relevance filter: only alerts on my road matter (cached, see above).
                        val nav = _activeNav.value
                        val route = nav?.option?.geometry
                        val roads = speedLimitProvider.roads
                        val heading = loc.headingDeg
                        val movedForRelevance = relevanceDriver == null ||
                            Geo.distanceMeters(relevanceDriver!!, driverPoint) >= RELEVANCE_REFRESH_METERS
                        val turnedForRelevance = route == null && relevanceHeadingTurned(relevanceHeading, heading)
                        if (movedForRelevance || turnedForRelevance ||
                            relevanceAlerts !== alerts || relevanceRoute !== route || relevanceRoads !== roads
                        ) {
                            relevant = (if (nav != null && route != null) {
                                AlertRelevance.forRoute(driverPoint, alerts, route)
                            } else {
                                AlertRelevance.forRoad(driverPoint, heading, alerts, roads)
                            }).filter { !it.hidden }
                            relevanceDriver = driverPoint
                            relevanceAlerts = alerts
                            relevanceRoute = route
                            relevanceRoads = roads
                            relevanceHeading = heading
                        }
                        // Opposite direction: drop alerts that clearly belong to the other
                        // carriageway / behind the driver — SABRE heading when the alert declares
                        // one, otherwise the bearing from the driver while moving (see DirectionMath).
                        // On foot the alerts are not evaluated at all: no beeps, no voice, no
                        // proximity plate, no zone chime — a pedestrian is not subject to them.
                        val walking = nav?.plan?.mode == TravelMode.WALKING
                        val directedRelevant = DirectionMath.filterRelevant(driverPoint, heading, loc.speedMps, relevant)
                        val states = if (walking) emptyList() else proximityEngine.evaluate(driverPoint, directedRelevant, current, now)
                        _proximityStates.value = states

                        // A per-alert mute ends as soon as the alert is passed (no longer in the list).
                        if (_mutedKeys.value.isNotEmpty()) {
                            val live = states.mapTo(HashSet()) { it.alertKey }
                            _mutedKeys.update { keys -> keys.filterTo(HashSet()) { it in live } }
                        }

                        // Session counters: police encounters and camera passes.
                        for (state in states) {
                            when {
                                state.alert.category == AlertCategory.POLICE && state.level.rank >= 2 -> {
                                    if (counters.countedPolice.add(state.alertKey)) counters.police++
                                }
                                state.alert.category == AlertCategory.CAMERA && state.level == ProximityLevel.RED -> {
                                    if (counters.countedCameras.add(state.alertKey)) counters.cameras++
                                }
                            }
                        }

                        // Speed, speed limit, overspeed. The raw GPS speed is filtered: single-fix
                        // spikes (e.g. 40 → 100 km/h for one second) are rejected as impossible
                        // accelerations and the last samples are median-smoothed, so the overspeed
                        // flash no longer fires randomly while under the limit.
                        val rawSpeedKmh = speedKmhOf(loc.speedMps)
                        val speedKmh = speedFilter.update(rawSpeedKmh, now)
                        // Location always runs at full cadence (1 s / high accuracy): slowing it down
                        // when "stopped" broke re-inserting into traffic after a turn and at the
                        // start of a route (gates, parking…), so no low-power location mode here.
                        val limitKmh = if (walking) null else _speedLimit.value?.limitKmh
                        val signal = overspeedGuard.update(speedKmh, limitKmh, now, current.overspeedToleranceKmh)
                        val isOver = overspeedGuard.active
                        _overspeeding.value = isOver
                        if (signal == OverspeedSignal.STARTED && current.overspeedFlashEnabled) {
                            _flashCount.value = current.overspeedFlashCount
                            _flashToken.value = _flashToken.value + 1
                        }

                        // Driver Score: free driving starts a trip once the car moves; every new
                        // location fix feeds the running trip (no extra location requests, no
                        // per-fix writes — the summary is stored once at trip end). Walking is
                        // never scored.
                        if (!walking) {
                            if (activeTrip == null) {
                                if (speedKmh != null && speedKmh >= DriverScoreMath.MOVING_KMH) {
                                    startTrip(navigating = _activeNav.value?.plan?.mode == TravelMode.DRIVING)
                                }
                            }
                            if (activeTrip != null) feedTrip(loc, speedKmh, limitKmh, now)
                        }

                        // Beeps: a per-alert muted state stays silent; radars & police only beep
                        // close to their speed limit (BeeperPolicy gates them by speedKmh/limitKmh).
                        val muted = _mutedKeys.value
                        val audibleStates = if (muted.isEmpty()) {
                            states
                        } else {
                            states.filter { muted.contains(it.alertKey).not() }
                        }
                        val events = policy.onTick(audibleStates, current, speedKmh, limitKmh)
                        for (event in events) {
                            beeper.play(event.sound, event.level, current.vibrationEnabled)
                        }

                        // Spoken alerts (opt-in): cameras & police, announced once when they reach
                        // the YELLOW proximity threshold (the Yellow distance setting); also when
                        // not navigating if the user opted in.
                        if (current.alertVoiceEnabled &&
                            (_activeNav.value != null || current.alertVoiceOutsideNavigation)
                        ) {
                            alertVoiceAnnouncer.language = current.directionsLanguage.tag
                            val cues = alertVoiceAnnouncer.onStates(
                                audibleStates,
                                current.yellowDistanceMeters.toDouble()
                            )
                            for (cue in cues) ttsSpeaker.speak(cue.text)
                        }

                        // The risk snapshot does not need the 10 Hz beep tick, and its scan of every
                        // radar is skipped while parked: refresh at most twice a second, and only
                        // when the driver moved [RISK_MIN_MOVE_METERS] metres or the inputs changed.
                        val riskInputsChanged = riskDriver == null || riskAlerts !== alerts ||
                            riskRadars !== _radars.value || riskSpeeding != isOver
                        val riskMoved = riskDriver != null &&
                            Geo.distanceMeters(riskDriver!!, driverPoint) >= RISK_MIN_MOVE_METERS
                        if (now - lastRiskMs >= RISK_REFRESH_MS && (riskInputsChanged || riskMoved)) {
                            lastRiskMs = now
                            riskDriver = driverPoint
                            riskAlerts = alerts
                            riskRadars = _radars.value
                            riskSpeeding = isOver
                            _riskSnapshot.value = RiskModel.nearbyRisk(
                                radars = riskRadars(),
                                alerts = alerts.filter { !it.hidden },
                                driver = driverPoint,
                                speeding = isOver,
                                policeEncounters = counters.police,
                                cameraPasses = counters.cameras
                            )
                        }

                        val signature = states.joinToString(",") { "${it.alertKey}:${it.level.rank}" } +
                            "|${alerts.size}|${alerts.count { it.hidden }}|" +
                            "${current.redDistanceMeters}|${current.orangeDistanceMeters}|" +
                            "${current.yellowDistanceMeters}|${current.greenDistanceMeters}"
                        if (signature != lastAlertSignature) {
                            lastAlertSignature = signature
                            mapController?.showAlerts(alerts, driverPoint, current)
                            mapController?.showZones(alerts)
                        }

                        // Persistent foreground notification: current instruction / status + speed (1 Hz).
                        if (now - lastNotifMs >= 1_000L) {
                            lastNotifMs = now
                            val speed = speedKmh
                            val limit = _speedLimit.value?.limitKmh
                            val speedLine = buildString {
                                if (speed != null && speed >= 0.0) append("${speed.roundToInt()} km/h")
                                if (limit != null) {
                                    if (isNotEmpty()) append(" · ")
                                    append("limit $limit")
                                }
                            }.ifEmpty { null }
                            val hud = _navHud.value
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
                                    title = "$appLabel — watching for alerts",
                                    text = if (states.isNotEmpty()) {
                                        "${states.sumOf { it.groupCount }} alert${if (states.sumOf { it.groupCount } == 1) "" else "s"} nearby"
                                    } else {
                                        "Free driving · speed cameras and SABRE alerts on"
                                    },
                                    subText = speedLine
                                )
                            }
                            if (content != lastNotifContent) {
                                lastNotifContent = content
                                DriveService.update(appContext, content)
                            }
                        }
                    } else {
                        if (_proximityStates.value.isNotEmpty()) _proximityStates.value = emptyList()
                        if (_mutedKeys.value.isNotEmpty()) _mutedKeys.value = emptySet()
                        if (_overspeeding.value) _overspeeding.value = false
                        overspeedGuard.reset()
                        policy.reset()
                        if (lastAlertSignature.isNotEmpty()) {
                            lastAlertSignature = ""
                            mapController?.showAlerts(alerts, null, current)
                            mapController?.showZones(alerts)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(PROXIMITY_TICK_MS)
            }
        }

        // Navigation loop (1 s): progress, instruction, off-route detection and rerouting.
        scope.launch {
            var offRouteTicks = 0
            var lastRerouteMs = 0L
            var lastAnnouncedStep = -1
            var routeStartSpoken = false
            var lastClosureRerouteMs = 0L
            var lastClosureRerouteKeys = ""
            var lastClosureAttemptAt: LatLon? = null
            while (isActive) {
                try {
                    val nav = _activeNav.value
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
                            _navMessage.value = UiText.t("Arrived at destination", "Destination atteinte")
                            // Driver Score: arrival ends (and saves) the trip.
                            finalizeTrip()
                            // ETA calibration: learn from the completed trip — the real elapsed
                            // time versus the estimate the user departed with (already includes
                            // DRIVING_TIME_FACTOR and the learned etaFactor).
                            try {
                                val cal = EtaCalibration(
                                    initialFactor = settingsStore.settings.value.etaFactor,
                                    initialSamples = settingsStore.settings.value.etaSamples
                                )
                                val actualSeconds = (System.currentTimeMillis() - nav.startedAtMs) / 1000.0
                                if (cal.record(nav.option.durationSeconds, actualSeconds)) {
                                    updateSettings(
                                        settingsStore.settings.value.copy(
                                            etaFactor = cal.factor,
                                            etaSamples = cal.samples
                                        )
                                    )
                                }
                            } catch (_: Throwable) {
                            }
                            _navHud.value = null
                            _activeNav.value = null
                            mapController?.clearRoute()
                            mapController?.resetBearing()
                        } else {
                            val offRoute = progress.offRouteMeters > NavMath.OFF_ROUTE_METERS
                            if (offRoute) offRouteTicks++ else offRouteTicks = 0
                            val now = System.currentTimeMillis()
                            val rrSettings = settingsStore.settings.value
                            if (offRouteTicks >= 4 && now - lastRerouteMs > 12_000L) {
                                offRouteTicks = 0
                                lastRerouteMs = now
                                _navMessage.value = UiText.t("Off route — rerouting…", "Hors itinéraire — recalcul…")
                                if (rrSettings.voiceGuidanceEnabled) {
                                    try {
                                        ttsSpeaker.speak(reroutingText(rrSettings.directionsLanguage.tag))
                                    } catch (_: Throwable) {
                                    }
                                }
                                try {
                                    val closures = if (rrSettings.avoidRoadClosures && nav.plan.mode == TravelMode.DRIVING) {
                                        closurePoints()
                                    } else {
                                        emptyList()
                                    }
                                    val ok = rerouteActive(nav, loc, excludeLocations = closures, clearOf = closures)
                                    if (ok) {
                                        _navMessage.value = UiText.t("Route recalculated", "Itinéraire recalculé")
                                        if (rrSettings.voiceGuidanceEnabled) {
                                            try {
                                                ttsSpeaker.speak(recalculatedText(rrSettings.directionsLanguage.tag))
                                            } catch (_: Throwable) {
                                            }
                                        }
                                    } else {
                                        _navMessage.value = UiText.t("Reroute failed", "Échec du recalcul")
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    _navMessage.value = UiText.t("Reroute failed", "Échec du recalcul") + ": ${e.message ?: UiText.t("network error", "erreur réseau")}"
                                }
                            }
                            // Road closure on the active route: re-route around it automatically
                            // (when "Avoid road closures" is on, driving only).
                            if (rrSettings.avoidRoadClosures && nav.plan.mode == TravelMode.DRIVING) {
                                val closureAlerts = allAlertsSnapshot.filter {
                                    it.type.isRoadClosure && it.lat.isFinite() && it.lon.isFinite()
                                }
                                if (closureAlerts.isNotEmpty()) {
                                    val points = closureAlerts.map { LatLon(it.lat, it.lon) }
                                    val onPath = ClosureMath.closuresAhead(points, route.geometry, progress.nearestIndex)
                                    if (onPath.isNotEmpty()) {
                                        // Stable signature of the closures blocking the remaining route.
                                        val signature = closureAlerts
                                            .filter { a -> onPath.any { p -> p.lat == a.lat && p.lon == a.lon } }
                                            .map { it.dedupeKey() }
                                            .sorted()
                                            .joinToString("|")
                                        val driverNow = LatLon(loc.lat, loc.lon)
                                        val movedEnough = lastClosureAttemptAt == null ||
                                            Geo.distanceMeters(lastClosureAttemptAt!!, driverNow) >= CLOSURE_REROUTE_MIN_MOVE_METERS
                                        val canTry = signature != lastClosureRerouteKeys ||
                                            now - lastClosureRerouteMs >= CLOSURE_REROUTE_COOLDOWN_MS
                                        if (movedEnough && canTry) {
                                            lastClosureRerouteMs = now
                                            lastClosureRerouteKeys = signature
                                            lastClosureAttemptAt = driverNow
                                            _navMessage.value = UiText.t("Road closure ahead — rerouting…", "Fermeture de route devant — recalcul…")
                                            if (rrSettings.voiceGuidanceEnabled) {
                                                try {
                                                    ttsSpeaker.speak(reroutingText(rrSettings.directionsLanguage.tag))
                                                } catch (_: Throwable) {
                                                }
                                            }
                                            try {
                                                val ok = rerouteActive(
                                                    nav,
                                                    loc,
                                                    excludeLocations = points,
                                                    clearOf = points
                                                )
                                                if (ok) {
                                                    _navMessage.value = UiText.t("Road closure ahead — route recalculated", "Fermeture de route devant — itinéraire recalculé")
                                                    if (rrSettings.voiceGuidanceEnabled) {
                                                        try {
                                                            ttsSpeaker.speak(recalculatedText(rrSettings.directionsLanguage.tag))
                                                        } catch (_: Throwable) {
                                                        }
                                                    }
                                                } else {
                                                    _navMessage.value = UiText.t("Road closure ahead — reroute failed", "Fermeture de route devant — échec du recalcul")
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (e: Exception) {
                                                _navMessage.value = UiText.t("Road closure reroute failed", "Échec du recalcul (fermeture)") + ": ${e.message ?: UiText.t("network error", "erreur réseau")}"
                                            }
                                        }
                                    }
                                }
                            }
                            val currentStep = route.steps.getOrNull(progress.currentStepIndex)
                            // The banner shows the manoeuvre its distance counts down to: the NEXT
                            // step (so instruction, arrow and distance always match). On the last
                            // leg (no next step) it falls back to the current step's instruction.
                            val nextStep = route.steps.getOrNull(progress.currentStepIndex + 1)
                            val afterNextStep = route.steps.getOrNull(progress.currentStepIndex + 2)
                            val bannerStep = nextStep ?: currentStep
                            val guidance = bannerStep?.laneGuidance ?: com.radarway.app.nav.LaneGuidance()
                            val rotation = nextStep?.beginIndex?.let { idx ->
                                com.radarway.app.nav.TurnArrowMath.approachHeadingDeg(route.geometry, idx)
                            } ?: 0.0
                            _navHud.value = NavHud(
                                instruction = bannerStep?.instruction?.takeIf { it.isNotBlank() }
                                    ?: progress.currentInstruction.ifBlank { "Continue on the route" },
                                distanceToManeuverMeters = progress.distanceToNextManeuverMeters,
                                remainingMeters = progress.remainingMeters,
                                remainingSeconds = progress.remainingSeconds,
                                offRoute = offRoute,
                                maneuverType = bannerStep?.type ?: 0,
                                nextManeuverType = afterNextStep?.type ?: 0,
                                nextInstruction = afterNextStep?.instruction?.takeIf { it.isNotBlank() },
                                lanes = guidance,
                                laneSign = if (guidance.isEmpty) {
                                    null
                                } else {
                                    LaneGuidanceParser.signText(guidance, settingsStore.settings.value.directionsLanguage.tag)
                                },
                                maneuverPoint = nextStep
                                    ?.let { st -> route.geometry.getOrNull(st.beginIndex) },
                                maneuverRotationDeg = rotation,
                                maneuverIndex = nextStep?.beginIndex ?: -1
                            )
                            // Voice guidance (opt-in).
                            val voiceSettings = settingsStore.settings.value
                            if (voiceSettings.voiceGuidanceEnabled) {
                                val upcomingInstruction = nextStep?.instruction.orEmpty()
                                val upcomingType = nextStep?.type ?: 0
                                val stepChanged = progress.currentStepIndex != lastAnnouncedStep
                                lastAnnouncedStep = progress.currentStepIndex
                                var spokenThisTick = false
                                if (stepChanged && upcomingInstruction.isNotBlank() &&
                                    progress.distanceToNextManeuverMeters > VoiceAnnouncer.DEFAULT_FAR_METERS &&
                                    !voiceSettings.voiceLessChatty
                                ) {
                                    val text = maneuverSentence(
                                        progress.distanceToNextManeuverMeters,
                                        upcomingInstruction,
                                        voiceSettings.directionsLanguage.tag
                                    )
                                    if (text.isNotBlank()) {
                                        ttsSpeaker.speak(text)
                                        spokenThisTick = true
                                    }
                                }
                                val cues = voiceAnnouncer.onProgress(
                                    stepIndex = progress.currentStepIndex,
                                    distanceToManeuverMeters = progress.distanceToNextManeuverMeters,
                                    instruction = upcomingInstruction,
                                    maneuverType = upcomingType,
                                    lessChatty = voiceSettings.voiceLessChatty
                                )
                                for (cue in cues) {
                                    ttsSpeaker.speak(cue.text)
                                    spokenThisTick = true
                                }
                                // Route start: when the first tick has nothing more urgent to say,
                                // announce the total distance and duration (the "far" tier only
                                // speaks from 450 m on, so a long first leg used to start silent).
                                if (!routeStartSpoken) {
                                    routeStartSpoken = true
                                    if (!spokenThisTick && !voiceSettings.voiceLessChatty) {
                                        val summary = routeStartSentence(
                                            route.distanceMeters,
                                            progress.remainingSeconds,
                                            voiceSettings.directionsLanguage.tag
                                        )
                                        if (summary.isNotBlank()) ttsSpeaker.speak(summary)
                                    }
                                }
                            }
                        }
                    } else if (nav == null && _navHud.value != null) {
                        _navHud.value = null
                    }
                    if (nav == null) {
                        lastAnnouncedStep = -1
                        routeStartSpoken = false
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                }
                delay(1_000L)
            }
        }

        // Update check.
        scope.launch {
            try {
                combine(settingsStore.settings, updateCheckNonce) { currentSettings, nonce ->
                    Triple(currentSettings.updateCheckUrl, currentSettings.updateCheckToken, nonce)
                }.distinctUntilChanged().collectLatest { (urlRaw, tokenOverride, nonce) ->
                    try {
                        val url = urlRaw.trim()
                        if (url.isEmpty()) {
                            _updateInfo.value = null
                            _updateStatus.value = null
                            return@collectLatest
                        }
                        if (nonce == 0) delay(4_000L)
                        _updateChecking.value = true
                        try {
                            // The built-in token covers normal users; the Settings field is only an override.
                            val token = tokenOverride?.takeIf { it.isNotBlank() }
                                ?: BuildConfig.UPDATE_TOKEN.takeIf { it.isNotBlank() }
                            val found = updateChecker.check(url, versionName, token)
                            if (found?.version != _updateInfo.value?.version) {
                                resetUpdateDownload()
                            }
                            _updateInfo.value = found
                            _updateStatus.value = if (found != null) {
                                "Update available: v${found.version}"
                            } else {
                                "Up to date (v$versionName)"
                            }
                            if (found != null) _updateBannerToken.value = _updateBannerToken.value + 1
                        } finally {
                            _updateChecking.value = false
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        _updateChecking.value = false
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }
}

private class SessionCounters {
    var police: Int = 0
    var cameras: Int = 0
    val countedPolice = HashSet<String>()
    val countedCameras = HashSet<String>()
}

/** Fuel-map settings snapshot that decides whether labels show and in which fuel order. */
private data class FuelMapKey(
    val onMap: Boolean,
    val fuels: Set<String>,
    val carEnergy: String
)

/** One scored trip in progress: the accumulators, the profile it belongs to and its last fix. */private class ActiveTrip(
    val profileId: String,
    val startedAtMs: Long,
    val tracker: DriverScoreTracker,
    /** True while a driving navigation owns the trip (arrival / stop navigation end it). */
    var navigating: Boolean
) {
    var lastFixMs: Long = 0L
    var lastPoint: LatLon? = null
    var stationarySinceMs: Long? = null
}

/** Below this speed the car counts as stationary for the free-driving trip auto-end. */
private const val TRIP_STATIONARY_KMH: Double = 5.0
/** A free-driving trip ends after this long below [TRIP_STATIONARY_KMH] (3 min). */
private const val TRIP_STATIONARY_END_MS: Long = 180_000L

// ---------------------------------------------------------------------------------------------
// Constants & pure helpers (moved from MainActivity.kt)
// ---------------------------------------------------------------------------------------------

/** Proximity beep tick: 100 ms so the 200 ms urgent repeat of BeeperPolicy is honoured. */
private const val PROXIMITY_TICK_MS: Long = 100L

/** How often the (heavier) risk snapshot is recomputed — every other half second. */
private const val RISK_REFRESH_MS: Long = 500L

/** Risk snapshot is only recomputed after the driver moved this many metres (or inputs changed). */
private const val RISK_MIN_MOVE_METERS: Double = 25.0

/** Relevance filter is recomputed after the driver moved this many metres (not on every tick). */
private const val RELEVANCE_REFRESH_METERS: Double = 20.0

/** Free-driving relevance is also recomputed when the heading turned by this many degrees. */
private const val RELEVANCE_HEADING_TURN_DEG: Double = 20.0

/** Cooldown between automatic "road closure on the route" re-routes (milliseconds). */
private const val CLOSURE_REROUTE_COOLDOWN_MS = 45_000L

/** A closure re-route is only retried once the driver moved this many metres since the last try. */
private const val CLOSURE_REROUTE_MIN_MOVE_METERS = 300.0

/** True when a free-driving heading changed enough to require a new relevance filter pass. */
private fun relevanceHeadingTurned(previous: Double?, current: Double?): Boolean {
    if (current == null || !current.isFinite()) return false
    if (previous == null || !previous.isFinite()) return true
    return kotlin.math.abs(Geo.angleDeltaDeg(previous, current)) >= RELEVANCE_HEADING_TURN_DEG
}

/** Speed-limit prefetch: how far ahead of the driver the cells are warmed, in what step. */
private const val PREFETCH_LOOKAHEAD_M: Double = 1_500.0

/** 100 m: half the 200 m cache cell, so diagonal routes still hit every cell they cross. */
private const val PREFETCH_STEP_M: Double = 100.0
private const val PREFETCH_EVERY_MS: Long = 5_000L

/** Fuel prices on the map: fetch when the driver moved this far, never more often than the interval, poll every tick. */
private const val FUEL_MAP_MOVE_METERS: Double = 2_500.0
private const val FUEL_MAP_MIN_INTERVAL_MS: Long = 45_000L
private const val FUEL_MAP_POLL_MS: Long = 10_000L
private const val FUEL_MAP_RADIUS_KM: Double = 10.0

/** Traffic colours on the map: poll cadence, refilter distance, drawn radius and segment cap. */
private const val TRAFFIC_TICK_MS: Long = 20_000L
/** Loop cadence while no traffic sheet is loaded yet (fast first load, no movement needed). */
private const val TRAFFIC_BOOT_TICK_MS: Long = 3_000L
private const val TRAFFIC_POLL_MS: Long = 120_000L
/** Manifest poll cadence while no traffic sheet is loaded yet. */
private const val TRAFFIC_BOOT_POLL_MS: Long = 15_000L
/** Minimum delay between two sheet downloads (the manifest changes every ~2 min; the colours do not need that). */
private const val TRAFFIC_REFRESH_MS: Long = 300_000L
private const val TRAFFIC_REFILTER_METERS: Double = 5_000.0
private const val TRAFFIC_RADIUS_M: Double = 30_000.0
private const val TRAFFIC_MAX_SEGMENTS: Int = 1_500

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
    type = OfficialRadarParser.alertTypeFor(this),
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
