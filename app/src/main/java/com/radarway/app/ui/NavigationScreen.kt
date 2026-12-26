package com.radarway.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.radarway.app.core.AppSettings
import com.radarway.app.core.CarEnergy
import com.radarway.app.core.FuelPrices
import com.radarway.app.core.FuelStation
import com.radarway.app.core.Geo
import com.radarway.app.core.Hotspots
import com.radarway.app.core.LatLon
import com.radarway.app.core.OpeningHours
import com.radarway.app.data.FuelPriceClient
import com.radarway.app.data.RecentPlacesStore
import com.radarway.app.nav.ClosureMath
import com.radarway.app.nav.GeocodingClient
import com.radarway.app.nav.NoPoiIndex
import com.radarway.app.nav.Place
import com.radarway.app.nav.PlaceSearch
import com.radarway.app.nav.PhotonClient
import com.radarway.app.nav.PoiIndex
import com.radarway.app.nav.RouteCandidate
import com.radarway.app.nav.RouteException
import com.radarway.app.nav.RiskRoute
import com.radarway.app.nav.RouteKind
import com.radarway.app.nav.RouteMath
import com.radarway.app.nav.RouteOption
import com.radarway.app.nav.RoutePlan
import com.radarway.app.nav.RouteQuery
import com.radarway.app.nav.RouteStep
import com.radarway.app.nav.TollMath
import com.radarway.app.nav.TravelMode
import com.radarway.app.nav.ValhallaRouter
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Which trip field the search view is currently filling. */
private enum class SearchTarget { FROM, TO, STOP }

/** A saved shortcut the search view can (re)assign when picking a place. */
private enum class ShortcutSlot { HOME, WORK }

/** What the last auto-routing request was computed for (used to ignore pure GPS drift). */
private data class RoutedRequest(
    val from: LatLon,
    val fromIsGps: Boolean,
    val dest: Place,
    val stops: List<Place>,
    val mode: TravelMode,
    val avoidTolls: Boolean,
    val includeRisk: Boolean,
    val revision: Int,
    val closures: List<LatLon> = emptyList()
)

/** Mutable holder for the in-flight routing job and the last request, without recomposing. */
private class RouteSession {
    var generation: Int = 0
    var job: Job? = null
    var lastRequest: RoutedRequest? = null
}

/**
 * Route planner, Waze × Google Maps style.
 *
 * Trip model: FROM (defaults to "Your location" = GPS, or any address picked via search), any
 * number of intermediate STOPS (up to [MAX_STOPS]) and a TO destination. The trip card is the
 * editor: tapping FROM, TO or a stop opens the search for that field (editing a stop replaces it,
 * adding a stop appends one). Search is debounced as you type, asks Photon first and falls back to
 * Nominatim, nearest first with the distance from the trip start.
 *
 * Routes are computed automatically whenever the trip changes (250 ms debounce) and the button
 * lets the user re-run the request manually. Valhalla candidates are classified into the RadarWay
 * flavours (fastest, shortest, fuel saving, lowest police/radar risk).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavigationScreen(
    origin: LatLon?,
    settings: AppSettings,
    geocoding: GeocodingClient,
    photon: PhotonClient,
    router: ValhallaRouter,
    riskPer100Km: (RouteCandidate) -> Double,
    /** Positions of the radars / police alerts on a candidate (excluded when re-routing for the lowest-risk option). */
    riskPointsOn: (RouteCandidate) -> List<LatLon> = { emptyList() },
    onSettingsChange: (AppSettings) -> Unit,
    onStartNavigation: (RoutePlan, RouteOption) -> Unit,
    onBack: () -> Unit,
    /** Reported road-closure positions (SABRE road-closed / lane-closed / roadworks), for "Avoid road closures". */
    roadClosures: List<LatLon> = emptyList(),
    /** On-device POI index: category searches are answered locally when it is installed. */
    poiIndex: PoiIndex = NoPoiIndex,
    /** Fuel price API client: pre-start fuel popup and fuel-station destination prices. */
    fuelPrices: FuelPriceClient,
    /** Local control hotspots (full edition): time-of-day hint on the selected route. */
    hotspotClusters: List<com.radarway.app.core.HotspotCluster> = emptyList()
) {
    val s = LocalUiStrings.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var mode by remember { mutableStateOf(TravelMode.DRIVING) }
    var searchTarget by remember { mutableStateOf(SearchTarget.TO) }
    var editingStopIndex by remember { mutableStateOf<Int?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
    // Bumped by the Retry button so the search LaunchedEffect re-runs for the same query.
    var searchNonce by remember { mutableStateOf(0) }
    // Non-null while the search view is picking a new address for Home or Work.
    var savingShortcut by remember { mutableStateOf<ShortcutSlot?>(null) }
    // Short confirmation shown after saving a search result as Home / Work.
    var shortcutNotice by remember { mutableStateOf<String?>(null) }
    var startPlace by remember { mutableStateOf<Place?>(null) }
    var destination by remember { mutableStateOf<Place?>(null) }
    var viaStops by remember { mutableStateOf<List<Place>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var planning by remember { mutableStateOf(false) }
    var plan by remember { mutableStateOf<RoutePlan?>(null) }
    var selectedKind by remember { mutableStateOf<RouteKind?>(null) }
    var showSteps by remember { mutableStateOf(false) }
    var searchMode by remember { mutableStateOf(false) }
    // Bumped by every explicit trip edit so the auto-router re-runs even when the new value is
    // equal to the old one (e.g. picking the same destination again, toggling a chip twice).
    var tripRevision by remember { mutableStateOf(0) }
    val focusRequester = remember { FocusRequester() }
    val routeSession = remember { RouteSession() }
    val placeSearch = remember(photon, geocoding, poiIndex, settings.offlinePoiIndexEnabled) {
        PlaceSearch(
            photon,
            geocoding,
            if (settings.offlinePoiIndexEnabled) poiIndex else NoPoiIndex
        )
    }

    val context = LocalContext.current
    val recentsStore = remember(context) { RecentPlacesStore(context.applicationContext) }
    val recents by recentsStore.recents.collectAsStateWithLifecycle(initialValue = emptyList())
    val homePlace by recentsStore.home.collectAsStateWithLifecycle(initialValue = null)
    val workPlace by recentsStore.work.collectAsStateWithLifecycle(initialValue = null)
    var corridorUsed by remember { mutableStateOf(false) }
    // Plan + option waiting for the pre-start fuel popup (driving trips only).
    var fuelPrompt by remember { mutableStateOf<Pair<RoutePlan, RouteOption>?>(null) }
    // Station the destination points at, when the destination is a fuel station.
    var destFuelStation by remember { mutableStateOf<FuelStation?>(null) }
    var destOpeningHours by remember { mutableStateOf<String?>(null) }

    /** Trip start: the manually chosen address, else the GPS position. */
    val startLatLon: LatLon? = startPlace?.latLon ?: origin
    val startLabel: String = startPlace?.name ?: s.t("Your location", "Votre position")
    val startSubtitle: String? = startPlace?.displayName ?: if (origin != null) {
        String.format(Locale.ROOT, "GPS · %.4f, %.4f", origin.lat, origin.lon)
    } else {
        null
    }
    val selected: RouteOption? = plan?.options?.firstOrNull { it.kind == selectedKind } ?: plan?.options?.firstOrNull()

    fun invalidatePlan() {
        plan = null
        selectedKind = null
        showSteps = false
    }

    /** An explicit trip edit: drop the old plan and ask the auto-router to run again. */
    fun onTripEdited() {
        invalidatePlan()
        tripRevision += 1
    }

    /** Picks a saved Home / Work shortcut as the trip destination (never added to recents). */
    fun chooseDestination(place: Place) {
        destination = place
        onTripEdited()
    }

    fun beginTarget(target: SearchTarget, stopIndex: Int? = null) {
        searchTarget = target
        editingStopIndex = if (target == SearchTarget.STOP) stopIndex else null
        query = ""
        results = emptyList()
        searchError = null
        error = null
        savingShortcut = null
        shortcutNotice = null
    }

    /** Opens the full-screen search for [target] (results sit right under the field). */
    fun openSearch(target: SearchTarget, stopIndex: Int? = null) {
        beginTarget(target, stopIndex)
        searchMode = true
    }

    fun closeSearch() {
        searchMode = false
        editingStopIndex = null
        savingShortcut = null
        shortcutNotice = null
        focusManager.clearFocus()
    }

    /** Starts picking a new address for the Home or Work shortcut from the search view. */
    fun editShortcut(slot: ShortcutSlot) {
        savingShortcut = slot
        query = ""
        results = emptyList()
        searchError = null
        shortcutNotice = null
        try {
            focusRequester.requestFocus()
        } catch (_: Throwable) {
        }
    }

    /** Saves [place] as Home or Work from the live search results (stays in the search view). */
    fun saveShortcut(slot: ShortcutSlot, place: Place) {
        scope.launch {
            when (slot) {
                ShortcutSlot.HOME -> recentsStore.setHome(place)
                ShortcutSlot.WORK -> recentsStore.setWork(place)
            }
        }
        val slotEn = if (slot == ShortcutSlot.HOME) "Home" else "Work"
        val slotFr = if (slot == ShortcutSlot.HOME) "Domicile" else "Travail"
        shortcutNotice = s.t("Saved \"${place.name}\" as $slotEn", "« ${place.name} » enregistré comme $slotFr")
    }

    fun pick(place: Place, rememberAsRecent: Boolean = true) {
        val shortcutSlot = savingShortcut
        if (shortcutSlot != null) {
            // Picking while editing a shortcut assigns Home/Work and returns to the trip editor
            // without touching the trip destination.
            savingShortcut = null
            scope.launch {
                when (shortcutSlot) {
                    ShortcutSlot.HOME -> recentsStore.setHome(place)
                    ShortcutSlot.WORK -> recentsStore.setWork(place)
                }
            }
            editingStopIndex = null
            query = ""
            results = emptyList()
            searchError = null
            shortcutNotice = null
            searchMode = false
            focusManager.clearFocus()
            return
        }
        when (searchTarget) {
            SearchTarget.FROM -> {
                startPlace = place
                if (destination == null) searchTarget = SearchTarget.TO
            }
            SearchTarget.TO -> {
                destination = place
                if (rememberAsRecent) scope.launch { recentsStore.addRecent(place) }
            }
            SearchTarget.STOP -> {
                val editIndex = editingStopIndex
                if (editIndex != null && editIndex in viaStops.indices) {
                    viaStops = viaStops.toMutableList().also { it[editIndex] = place }
                } else if (viaStops.size < MAX_STOPS) {
                    viaStops = viaStops + place
                }
            }
        }
        editingStopIndex = null
        query = ""
        results = emptyList()
        searchError = null
        shortcutNotice = null
        searchMode = false
        onTripEdited()
        focusManager.clearFocus()
    }

    /**
     * Asks Valhalla for candidates and classifies them into route options. Called both by the
     * auto-routing effect (after the debounce) and directly by the "Find routes" / "Refresh
     * routes" button. A newer call always supersedes the previous one, so a stale answer can
     * never overwrite a fresher plan.
     */
    fun launchRouting() {
        val from = startLatLon ?: return
        val dest = destination ?: return
        val stopsSnapshot = viaStops
        val modeSnapshot = mode
        val avoidTolls = settings.avoidTolls && modeSnapshot == TravelMode.DRIVING
        val includeRisk = settings.showRiskRoute && modeSnapshot == TravelMode.DRIVING
        val avoidClosures = settings.avoidRoadClosures && modeSnapshot == TravelMode.DRIVING
        val closures = if (avoidClosures) roadClosures else emptyList()
        routeSession.lastRequest = RoutedRequest(
            from = from,
            fromIsGps = startPlace == null,
            dest = dest,
            stops = stopsSnapshot,
            mode = modeSnapshot,
            avoidTolls = avoidTolls,
            includeRisk = includeRisk,
            revision = tripRevision,
            closures = closures
        )
        routeSession.generation += 1
        val generation = routeSession.generation
        routeSession.job?.cancel()
        routeSession.job = scope.launch {
            planning = true
            error = null
            invalidatePlan()
            try {
                val stops = stopsSnapshot.map { it.latLon } + dest.latLon
                // "Avoid road closures": Valhalla excludes the road at every closure point on the
                // way (closures off the path have no effect on the route).
                val routeQuery = RouteQuery(from, stops, modeSnapshot, avoidTolls, excludeLocations = closures)
                // HTTP + JSON parsing + risk scoring over thousands of radars all run off the main
                // thread, so planning never freezes the UI while thinking.
                val options = withContext(Dispatchers.Default) {
                    val candidates = router.route(routeQuery)
                    // A closure may still sit on a candidate (the router could not avoid it, or
                    // the report is slightly off the road): prefer the options that are clear of
                    // closures, falling back to all candidates when every one is blocked.
                    val clean = if (closures.isEmpty()) {
                        candidates
                    } else {
                        candidates.filter { ClosureMath.closuresOnPath(closures, it.geometry).isEmpty() }
                    }
                    val usable = if (clean.isNotEmpty()) clean else candidates
                    // Valhalla's alternatives all follow the same corridor: if they pass a radar,
                    // "lowest risk" would still hand the driver that radar. Re-route with the hit
                    // points excluded so a risk-free detour becomes a candidate too.
                    val pool = if (includeRisk) {
                        RiskRoute.improve(
                            baseQuery = routeQuery,
                            baseCandidates = usable,
                            riskOf = riskPer100Km,
                            riskPoints = riskPointsOn,
                            request = { next -> router.route(next) }
                        )
                    } else {
                        usable
                    }
                    RouteMath.buildOptions(
                        pool,
                        modeSnapshot,
                        includeRisk,
                        avoidTolls,
                        timeFactor = settings.etaFactor,
                        riskPer100Km = riskPer100Km
                    )
                }
                if (generation != routeSession.generation) return@launch
                if (options.isEmpty()) {
                    error = s.t("No route found to ${dest.name}", "Aucun itinéraire vers ${dest.name}")
                } else {
                    plan = RoutePlan(from, stops, modeSnapshot, avoidTolls, options, System.currentTimeMillis())
                    selectedKind = options.first().kind
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RouteException) {
                if (generation == routeSession.generation) error = e.message ?: s.t("Routing failed", "Échec du calcul d'itinéraire")
            } catch (e: Exception) {
                if (generation == routeSession.generation) error = s.t(
                    "Routing failed: ${e.message ?: "network error"}",
                    "Échec du calcul d'itinéraire : ${e.message ?: "erreur réseau"}"
                )
            } finally {
                if (generation == routeSession.generation) planning = false
            }
        }
    }

    BackHandler(enabled = searchMode) { closeSearch() }

    LaunchedEffect(searchMode) {
        if (searchMode) {
            delay(180)
            try {
                focusRequester.requestFocus()
            } catch (_: Throwable) {
            }
        }
    }

    // Waze-style search-as-you-type: debounce, then query Photon + Nominatim + Overpass
    // concurrently (PlaceSearch, which retries each source once) and rank the merged results
    // (towns first for a town name, POIs near the trip start for generic queries). The outer
    // timeout covers two 6 s source attempts plus the retry delay. `searchNonce` lets the Retry
    // button re-run the same query. `searching` is always cleared in `finally`.
    LaunchedEffect(query, searchTarget, searchNonce) {
        val trimmed = query.trim().take(80)
        if (trimmed.length < 2) {
            results = emptyList()
            searching = false
            searchError = null
            corridorUsed = false
            return@LaunchedEffect
        }
        delay(300)
        searching = true
        searchError = null
        shortcutNotice = null
        try {
            val near = startLatLon
            // When a route is already planned, search POIs along that route instead of only
            // around the trip start (selected option's geometry, else the first option's).
            val corridor: List<LatLon>? =
                (plan?.options?.firstOrNull { it.kind == selectedKind } ?: plan?.options?.firstOrNull())?.geometry
            corridorUsed = !corridor.isNullOrEmpty()
            val outcome = withTimeoutOrNull(20_000) { placeSearch.search(trimmed, near, 12, corridor) }
            if (outcome == null || outcome.allSourcesFailed) {
                results = emptyList()
                searchError = s.t("Search failed — check your connection", "Échec de la recherche — vérifiez votre connexion")
            } else {
                // Opening hours: Photon and Nominatim do not ship them, the on-device POI index
                // does (`opening_hours` tag). Every result without hours gets those of the
                // nearest indexed POI at the same spot (within OPENING_HOURS_MATCH_METERS).
                val enriched = if (settings.offlinePoiIndexEnabled && poiIndex.status().available) {
                    outcome.places.map { place ->
                        if (place.openingHours != null) {
                            place
                        } else {
                            val hours = try {
                                poiIndex.openingHoursNear(place.latLon, OPENING_HOURS_MATCH_METERS)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            if (hours != null) place.copy(openingHours = hours) else place
                        }
                    }
                } else {
                    outcome.places
                }
                results = enriched
                if (outcome.places.isEmpty()) searchError = s.t(
                    "Nothing found for \"$trimmed\"",
                    "Aucun résultat pour « $trimmed »"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results = emptyList()
            searchError = s.t(
                "Search failed: ${e.message ?: "network error"}",
                "Échec de la recherche : ${e.message ?: "erreur réseau"}"
            )
        } finally {
            searching = false
        }
    }

    // Auto-routing: as soon as a destination is set and the trip is valid, look for routes after a
    // short debounce so picking a field does not fire a request per recomposition. Every explicit
    // edit bumps `tripRevision`; pure GPS drift of "Your location" is ignored until the driver has
    // really moved, otherwise the live one-per-second GPS fix would re-route continuously.
    LaunchedEffect(
        destination?.lat,
        destination?.lon,
        startLatLon?.lat,
        startLatLon?.lon,
        viaStops,
        mode,
        settings.avoidTolls,
        settings.avoidRoadClosures,
        settings.showRiskRoute,
        roadClosures.hashCode(),
        tripRevision
    ) {
        val dest = destination ?: return@LaunchedEffect
        val from = startLatLon ?: return@LaunchedEffect
        delay(AUTO_ROUTE_DEBOUNCE_MS)
        val avoidTolls = settings.avoidTolls && mode == TravelMode.DRIVING
        val includeRisk = settings.showRiskRoute && mode == TravelMode.DRIVING
        val closures = if (settings.avoidRoadClosures && mode == TravelMode.DRIVING) roadClosures else emptyList()
        val last = routeSession.lastRequest
        if (last != null &&
            last.fromIsGps && startPlace == null &&
            last.dest == dest &&
            last.stops == viaStops &&
            last.mode == mode &&
            last.avoidTolls == avoidTolls &&
            last.includeRisk == includeRisk &&
            last.closures == closures &&
            last.revision == tripRevision &&
            Geo.distanceMeters(last.from, from) < AUTO_ROUTE_GPS_TOLERANCE_M
        ) {
            return@LaunchedEffect
        }
        launchRouting()
    }

    LaunchedEffect(destination?.lat, destination?.lon, fuelPrices) {
        destFuelStation = null
        val dest = destination ?: return@LaunchedEffect
        // Only a destination that IS a filling station (name = station / fuel / brand) gets the
        // destination-station prices: a bakery that happens to sit next to a station does not.
        if (!FuelPrices.looksLikeFuelPlace(dest.name, dest.displayName)) return@LaunchedEffect
        try {
            // OSM places the station a few hundred metres from its feed record: 1.5 km radius.
            val list = fuelPrices.nearby(dest.lat, dest.lon, radiusKm = 1.5, limit = 100)
            destFuelStation = FuelPrices.nearestStation(list, dest.latLon, FUEL_PLACE_MATCH_METERS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    // Destination opening hours: a search result picked from the POI index already carries
    // them; otherwise the nearest indexed POI at the destination spot provides them (the remote
    // geocoders do not ship opening_hours). Shown as a Signage card, like the destination fuel
    // prices.
    LaunchedEffect(destination?.lat, destination?.lon, settings.offlinePoiIndexEnabled) {
        destOpeningHours = null
        val dest = destination ?: return@LaunchedEffect
        if (!settings.offlinePoiIndexEnabled) return@LaunchedEffect
        val direct = dest.openingHours
        if (direct != null) {
            destOpeningHours = direct
            return@LaunchedEffect
        }
        if (!poiIndex.status().available) return@LaunchedEffect
        destOpeningHours = try {
            poiIndex.openingHoursNear(dest.latLon, DESTINATION_OPENING_HOURS_METERS)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                SignHeader(
                    title = s.t("Plan a route", "Planifier un trajet"),
                    backContentDescription = s.t("Back", "Retour"),
                    onBack = onBack
                )
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).imePadding(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (searchMode) {
                    // ---- full-screen search: only search UI in the list, so results sit right
                    // under the field and stay visible above the keyboard -----------------------
                    item(key = "search") {
                        val trimmedQuery = query.trim()
                        val editingShortcut = savingShortcut != null
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                SignTileButton(
                                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = s.t("Close search", "Fermer la recherche"),
                                    onClick = { closeSearch() },
                                    size = 40.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = when (savingShortcut) {
                                        ShortcutSlot.HOME -> s.t("Set Home address", "Définir l'adresse du domicile")
                                        ShortcutSlot.WORK -> s.t("Set Work address", "Définir l'adresse du travail")
                                        null -> when (searchTarget) {
                                            SearchTarget.FROM -> s.t("Choose departure", "Choisir le départ")
                                            SearchTarget.TO -> s.t("Choose destination", "Choisir la destination")
                                            SearchTarget.STOP -> s.t("Add a stop", "Ajouter un arrêt")
                                        }
                                    },
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = (-0.3).sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            SignShadowBox(modifier = Modifier.fillMaxWidth(), shape = RW.panelCorner) {
                                OutlinedTextField(
                                    value = query,
                                    onValueChange = { query = it; searchError = null; shortcutNotice = null },
                                    modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                                    singleLine = true,
                                    shape = RW.panelCorner,
                                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    ),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        focusedContainerColor = MaterialTheme.colorScheme.surface,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                        cursorColor = MaterialTheme.colorScheme.primary,
                                        focusedBorderColor = MaterialTheme.colorScheme.outline,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                                        focusedLeadingIconColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        focusedTrailingIconColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedTrailingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    placeholder = {
                                        Text(
                                            when (savingShortcut) {
                                                ShortcutSlot.HOME -> s.t("New Home address", "Nouvelle adresse du domicile")
                                                ShortcutSlot.WORK -> s.t("New Work address", "Nouvelle adresse du travail")
                                                null -> s.t("Address, town or POI", "Adresse, ville ou lieu")
                                            }
                                        )
                                    },
                                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                    trailingIcon = {
                                        when {
                                            searching -> CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp
                                            )
                                            query.isNotEmpty() -> IconButton(onClick = {
                                                query = ""
                                                results = emptyList()
                                                searchError = null
                                                shortcutNotice = null
                                            }) {
                                                Icon(Icons.Filled.Close, contentDescription = s.t("Clear search", "Effacer la recherche"))
                                            }
                                        }
                                    },
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        searching -> s.t("Searching…", "Recherche…")
                                        searchError != null -> searchError.orEmpty()
                                        shortcutNotice != null -> shortcutNotice.orEmpty()
                                        results.isNotEmpty() -> s.t(
                                            "Closest first · ${results.size} results" +
                                                if (corridorUsed) " · along route" else "",
                                            "Les plus proches d'abord · ${results.size} résultat${if (results.size > 1) "s" else ""}" +
                                                if (corridorUsed) " · le long du trajet" else ""
                                        )
                                        query.trim().length == 1 -> s.t("Type at least 2 characters", "Saisissez au moins 2 caractères")
                                        editingShortcut -> s.t(
                                            "Search for the new address, or pick a recent search",
                                            "Recherchez la nouvelle adresse ou choisissez une recherche récente"
                                        )
                                        else -> s.t(
                                            "Addresses, towns and POIs near the trip start",
                                            "Adresses, villes et lieux près du départ"
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    fontSize = 11.sp,
                                    color = when {
                                        searchError != null -> MaterialTheme.colorScheme.error
                                        shortcutNotice != null && !searching -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                if (searchError != null && !searching) {
                                    SignButton(
                                        text = s.t("Retry", "Réessayer"),
                                        onClick = { searchNonce += 1 },
                                        height = 32.dp,
                                        fontSize = 11,
                                        horizontalPadding = 10.dp
                                    )
                                }
                            }
                            if (trimmedQuery.length < 2) {
                                // ---- no live search yet: saved shortcuts + recent searches -----
                                if (editingShortcut) {
                                    Text(
                                        text = if (savingShortcut == ShortcutSlot.HOME) {
                                            s.t(
                                                "Pick the new Home address from the results, or from your recent searches.",
                                                "Choisissez la nouvelle adresse du domicile dans les résultats ou vos recherches récentes."
                                            )
                                        } else {
                                            s.t(
                                                "Pick the new Work address from the results, or from your recent searches.",
                                                "Choisissez la nouvelle adresse du travail dans les résultats ou vos recherches récentes."
                                            )
                                        },
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    RWSectionLabel(s.t("SAVED PLACES", "LIEUX ENREGISTRÉS"))
                                    SavedPlaceRow(
                                        label = s.t("Home", "Domicile"),
                                        icon = Icons.Filled.Home,
                                        place = homePlace,
                                        placeholder = s.t("Not set", "Non défini"),
                                        onUse = { homePlace?.let { pick(it, rememberAsRecent = false) } },
                                        onChange = { editShortcut(ShortcutSlot.HOME) },
                                        onClear = { scope.launch { recentsStore.setHome(null) } }
                                    )
                                    SavedPlaceRow(
                                        label = s.t("Work", "Travail"),
                                        icon = Icons.Filled.Work,
                                        place = workPlace,
                                        placeholder = s.t("Not set", "Non défini"),
                                        onUse = { workPlace?.let { pick(it, rememberAsRecent = false) } },
                                        onChange = { editShortcut(ShortcutSlot.WORK) },
                                        onClear = { scope.launch { recentsStore.setWork(null) } }
                                    )
                                }
                                if (recents.isNotEmpty()) {
                                    RWSectionLabel(s.t("RECENT SEARCHES", "RECHERCHES RÉCENTES"))
                                    recents.forEach { place ->
                                        SearchResultRow(
                                            place = place,
                                            icon = Icons.Filled.History,
                                            distanceMeters = startLatLon?.let { Geo.distanceMeters(it, place.latLon) },
                                            onClick = { pick(place) }
                                        )
                                    }
                                }
                            } else {
                                // ---- live results: tap to pick, trailing icons save Home / Work -
                                results.forEach { place ->
                                    SearchResultRow(
                                        place = place,
                                        icon = when {
                                            savingShortcut == ShortcutSlot.HOME -> Icons.Filled.Home
                                            savingShortcut == ShortcutSlot.WORK -> Icons.Filled.Work
                                            searchTarget == SearchTarget.TO -> Icons.Filled.Flag
                                            else -> Icons.Filled.LocationOn
                                        },
                                        distanceMeters = startLatLon?.let { Geo.distanceMeters(it, place.latLon) },
                                        onClick = { pick(place) },
                                        onSaveHome = if (editingShortcut) null else ({ saveShortcut(ShortcutSlot.HOME, place) }),
                                        onSaveWork = if (editingShortcut) null else ({ saveShortcut(ShortcutSlot.WORK, place) })
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // ---- trip editor: FROM / stops / TO — tapping a row opens the search ------
                    item(key = "trip") {
                        GlassPanel(
                            modifier = Modifier.fillMaxWidth(),
                            padding = PaddingValues(vertical = 6.dp)
                        ) {
                            TripFieldRow(
                                markerColor = MaterialTheme.colorScheme.primary,
                                caption = s.t("FROM", "DÉPART"),
                                title = startLabel,
                                subtitle = startSubtitle,
                                titleColor = if (startLatLon == null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                trailing = { FieldChevron() },
                                onClick = { openSearch(SearchTarget.FROM) }
                            )
                            TripDivider()
                            viaStops.forEachIndexed { index, stop ->
                                TripFieldRow(
                                    markerColor = LevelColors.YELLOW,
                                    caption = s.t("STOP ${index + 1}", "ARRÊT ${index + 1}"),
                                    title = stop.name,
                                    subtitle = stop.displayName,
                                    trailing = {
                                        SignTileButton(
                                            icon = Icons.Filled.Close,
                                            contentDescription = s.t("Remove stop ${index + 1}", "Supprimer l'arrêt ${index + 1}"),
                                            onClick = {
                                                viaStops = viaStops.filterIndexed { i, _ -> i != index }
                                                onTripEdited()
                                            },
                                            size = 34.dp
                                        )
                                    },
                                    onClick = { openSearch(SearchTarget.STOP, stopIndex = index) }
                                )
                                TripDivider()
                            }
                            TripFieldRow(
                                markerColor = LevelColors.RED,
                                caption = s.t("TO", "ARRIVÉE"),
                                title = destination?.name ?: s.t("Where to?", "Où aller ?"),
                                subtitle = destination?.displayName,
                                titleColor = if (destination == null) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                marker = {
                                    Icon(
                                        Icons.Filled.LocationOn,
                                        contentDescription = null,
                                        tint = LevelColors.RED,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailing = { FieldChevron() },
                                onClick = { openSearch(SearchTarget.TO) }
                            )
                            TripDivider()
                            // "Add a stop": sign-plate buttons at the foot of the trip card.
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val canAddStop = viaStops.size < MAX_STOPS
                                SignButton(
                                    text = if (canAddStop) s.t("Add a stop", "Ajouter un arrêt") else s.t("Stop limit ($MAX_STOPS)", "Limite d'arrêts ($MAX_STOPS)"),
                                    onClick = { openSearch(SearchTarget.STOP) },
                                    enabled = canAddStop,
                                    icon = Icons.Filled.Add,
                                    height = 36.dp,
                                    fontSize = 11,
                                    horizontalPadding = 12.dp
                                )
                                Spacer(Modifier.weight(1f))
                                if (startPlace != null) {
                                    SignButton(
                                        text = s.t("Use my location", "Utiliser ma position"),
                                        onClick = {
                                            startPlace = null
                                            onTripEdited()
                                        },
                                        height = 36.dp,
                                        fontSize = 11,
                                        horizontalPadding = 12.dp
                                    )
                                }
                            }
                        }
                    }

                    // ---- saved Home / Work shortcuts (recents live only in the search view) ----
                    if (homePlace != null || workPlace != null || destination != null) {
                        item(key = "shortcuts") {
                            val home = homePlace
                            val work = workPlace
                            val dest = destination
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                RWSectionLabel(s.t("SAVED PLACES", "LIEUX ENREGISTRÉS"))
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (home != null) {
                                        QuickPlaceChip(
                                            text = s.t("Home", "Domicile"),
                                            icon = Icons.Filled.Home,
                                            subtitle = chipLabel(home.displayName.ifBlank { home.name })
                                        ) { chooseDestination(home) }
                                    } else if (dest != null) {
                                        QuickPlaceChip(text = s.t("Set Home", "Définir le domicile"), icon = Icons.Filled.Home) {
                                            scope.launch { recentsStore.setHome(dest) }
                                        }
                                    }
                                    if (work != null) {
                                        QuickPlaceChip(
                                            text = s.t("Work", "Travail"),
                                            icon = Icons.Filled.Work,
                                            subtitle = chipLabel(work.displayName.ifBlank { work.name })
                                        ) { chooseDestination(work) }
                                    } else if (dest != null) {
                                        QuickPlaceChip(text = s.t("Set Work", "Définir le travail"), icon = Icons.Filled.Work) {
                                            scope.launch { recentsStore.setWork(dest) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ---- travel mode segmented pill ---------------------------------------------
                    item(key = "mode") {
                        TravelModePill(
                            mode = mode,
                            onModeChange = { next ->
                                if (next != mode) {
                                    mode = next
                                    onTripEdited()
                                }
                            }
                        )
                    }

                    // ---- options: sign toggle tags (yellow for tolls, blue for risk) -----------
                    item(key = "options") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SignToggleTag(
                                text = s.t("Avoid tolls", "Éviter les péages"),
                                selected = settings.avoidTolls,
                                onClick = {
                                    onSettingsChange(settings.copy(avoidTolls = !settings.avoidTolls))
                                    onTripEdited()
                                },
                                selectedContainer = MaterialTheme.colorScheme.tertiaryContainer,
                                selectedContent = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            if (mode == TravelMode.DRIVING) {
                                SignToggleTag(
                                    text = s.t("Lowest risk route", "Itinéraire le moins risqué"),
                                    selected = settings.showRiskRoute,
                                    onClick = {
                                        onSettingsChange(settings.copy(showRiskRoute = !settings.showRiskRoute))
                                        onTripEdited()
                                    }
                                )
                            }
                        }
                    }

                    // ---- manual routing button -------------------------------------------------
                    item(key = "action") {
                        val hasPlan = plan?.options?.isNotEmpty() == true
                        val canRoute = startLatLon != null && destination != null && !planning
                        if (hasPlan) {
                            SignButton(
                                text = s.t("Refresh routes", "Rafraîchir l'itinéraire"),
                                onClick = { launchRouting() },
                                modifier = Modifier.fillMaxWidth(),
                                enabled = canRoute,
                                glyph = "NAVIGATE",
                                height = 48.dp,
                                fontSize = 13
                            )
                        } else {
                            RWPrimaryButton(
                                text = s.t("Find routes", "Trouver un itinéraire"),
                                onClick = { launchRouting() },
                                enabled = canRoute,
                                glyph = "NAVIGATE"
                            )
                        }
                    }

                    // ---- loading card ----------------------------------------------------------
                    if (planning) {
                        item(key = "loading") {
                            GlassPanel(
                                modifier = Modifier.fillMaxWidth(),
                                padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = s.t("Looking for the best routes…", "Recherche des meilleurs itinéraires…"),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = s.t(
                                                "Fastest · shortest · fuel saving" +
                                                    (if (mode == TravelMode.DRIVING && settings.showRiskRoute) " · lowest risk" else "") +
                                                    (if (mode == TravelMode.DRIVING && settings.avoidTolls) " · without tolls" else ""),
                                                "Le plus rapide · le plus court · économie de carburant" +
                                                    (if (mode == TravelMode.DRIVING && settings.showRiskRoute) " · le moins risqué" else "") +
                                                    (if (mode == TravelMode.DRIVING && settings.avoidTolls) " · sans péages" else "")
                                            ),
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ---- error -----------------------------------------------------------------
                    error?.let { message ->
                        item(key = "error") {
                            SignShadowBox(modifier = Modifier.fillMaxWidth(), shape = RW.panelCorner) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RW.panelCorner,
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                    border = RW.plateBorder
                                ) {
                                    Text(
                                        text = message,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }

                    // ---- route options ---------------------------------------------------------
                    if (plan != null) {
                        item(key = "routes-header") {
                            val currentPlan = plan ?: return@item
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RWSectionLabel(s.t("ROUTES", "ITINÉRAIRES"))
                                Spacer(Modifier.weight(1f))
                                val vehicleLabel = if (currentPlan.mode == TravelMode.DRIVING) {
                                    settings.vehicleProfile.summaryLabel()
                                } else {
                                    null
                                }
                                if (vehicleLabel != null) {
                                    RWChip(
                                        text = vehicleLabel,
                                        container = MaterialTheme.colorScheme.tertiaryContainer,
                                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                                        emphasised = true
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                val count = currentPlan.options.size
                                val modeEn = if (currentPlan.mode == TravelMode.WALKING) "walking" else "driving"
                                val modeFr = if (currentPlan.mode == TravelMode.WALKING) "à pied" else "en voiture"
                                Text(
                                    text = s.t(
                                        "$count option${if (count == 1) "" else "s"} · $modeEn",
                                        "$count option${if (count > 1) "s" else ""} · $modeFr"
                                    ),
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        val station = destFuelStation
                            ?.takeIf { CarEnergy.fromCode(settings.carEnergy).usesFuelPrices }
                        if (station != null) {
                            item(key = "fuel-dest") {
                                FuelStationPricesRow(
                                    station = station,
                                    enabledFuels = CarEnergy.orderedFuels(
                                        settings.fuelTypesEnabled,
                                        settings.carEnergy
                                    )
                                )
                            }
                        }
                        val openingHoursText = destOpeningHours?.let {
                            OpeningHours.format(it, s.language == "fr")
                        }
                        if (openingHoursText != null) {
                            item(key = "hours-dest") {
                                OpeningHoursCard(hoursText = openingHoursText)
                            }
                        }
                        // Time-of-day control hint (full edition): the first spot on the selected
                        // route that is frequently controlled around the current weekday × hour.
                        item(key = "hotspot-hint") {
                            val optionForHint = plan?.options?.firstOrNull { it.kind == selectedKind }
                                ?: plan?.options?.firstOrNull()
                            val geometry = optionForHint?.geometry
                            val hint = if (geometry != null && hotspotClusters.isNotEmpty()) {
                                val now = System.currentTimeMillis()
                                Hotspots.routeHint(hotspotClusters, geometry, Hotspots.slotOf(now))
                            } else {
                                null
                            }
                            if (hint != null) {
                                HotspotRouteHintCard(hint = hint)
                            }
                        }
                        items(plan?.options.orEmpty(), key = { it.kind.name }) { option ->
                            RouteOptionCard(
                                option = option,
                                isWalking = plan?.mode == TravelMode.WALKING,
                                selected = option.kind == selected?.kind,
                                onClick = {
                                    selectedKind = option.kind
                                    showSteps = false
                                },
                                fastestDurationSeconds = plan?.options?.minOfOrNull { it.durationSeconds }
                                    ?: option.durationSeconds
                            )
                        }
                    }

                    // ---- steps of the selected route -------------------------------------------
                    if (plan != null && selected != null) {
                        item(key = "steps") {
                            val option = selected
                            if (option != null) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RWSectionLabel(s.t("STEPS", "ÉTAPES"))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "(${option.steps.size})",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.weight(1f))
                                        if (option.steps.isNotEmpty()) {
                                            SignButton(
                                                text = if (showSteps) s.t("Hide steps", "Masquer les étapes") else s.t("Show steps", "Afficher les étapes"),
                                                onClick = { showSteps = !showSteps },
                                                height = 32.dp,
                                                fontSize = 11,
                                                horizontalPadding = 10.dp
                                            )
                                        }
                                    }
                                    if (option.steps.isEmpty()) {
                                        Text(
                                            text = s.t(
                                                "No turn-by-turn steps were returned for this route.",
                                                "Aucune étape détaillée pour cet itinéraire."
                                            ),
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else if (showSteps) {
                                        StepsPanel(option.steps)
                                    }
                                }
                            }
                        }
                    }

                    // ---- start navigation ------------------------------------------------------
                    if (plan != null && selected != null) {
                        item(key = "start") {
                            val currentPlan = plan
                            val option = selected
                            if (currentPlan != null && option != null) {
                                RWPrimaryButton(
                                    text = s.t("Start navigation", "Démarrer la navigation"),
                                    glyph = "NAVIGATE",
                                    onClick = {
                                        val usesFuel = CarEnergy.fromCode(settings.carEnergy).usesFuelPrices
                                        val longTrip = option.durationSeconds / 3600.0 >=
                                            settings.fuelLongTripHours
                                        // The fuel popup only appears when it has something to say:
                                        // a fuel-station destination or a long trip.
                                        val wantsFuel = currentPlan.mode == TravelMode.DRIVING &&
                                            usesFuel && (destFuelStation != null || longTrip)
                                        if (wantsFuel) {
                                            fuelPrompt = currentPlan to option
                                        } else {
                                            destination?.let { dest ->
                                                scope.launch { recentsStore.addRecent(dest) }
                                            }
                                            onStartNavigation(currentPlan, option)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fuelPrompt?.let { (promptPlan, promptOption) ->
        FuelTripDialog(
            option = promptOption,
            destinationStation = destFuelStation
                ?.takeIf { CarEnergy.fromCode(settings.carEnergy).usesFuelPrices },
            enabledFuels = CarEnergy.orderedFuels(settings.fuelTypesEnabled, settings.carEnergy),
            longTripHours = settings.fuelLongTripHours,
            client = fuelPrices,
            onStart = {
                fuelPrompt = null
                destination?.let { dest -> scope.launch { recentsStore.addRecent(dest) } }
                onStartNavigation(promptPlan, promptOption)
            },
            onCancel = { fuelPrompt = null }
        )
    }
}

/** Destination station match radius for a destination that looks like a fuel station (OSM/feed offsets). */
private const val FUEL_PLACE_MATCH_METERS = 1_500.0

/** Radius around a geocoded search result within which the indexed POI is that same place. */
private const val OPENING_HOURS_MATCH_METERS = 60.0

/** Radius around the chosen destination for its opening-hours lookup in the POI index. */
private const val DESTINATION_OPENING_HOURS_METERS = 80.0

private const val MAX_STOPS = 2
private const val MAX_VISIBLE_STEPS = 60
private const val AUTO_ROUTE_DEBOUNCE_MS = 250L
private const val AUTO_ROUTE_GPS_TOLERANCE_M = 50.0
private const val VIA_MAX_LENGTH = 32

/** Hairline divider between the rows of the trip editor card. */
@Composable
private fun TripDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 12.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

/** Small sign tag for a saved Home / Work shortcut under the trip card (white plate, ink border, hard shadow). */
@Composable
private fun QuickPlaceChip(
    text: String,
    icon: ImageVector? = null,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    val shape = RW.chipCorner
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = Modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier.clip(shape).clickable(onClick = onClick),
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = RW.tagBorder,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Column {
                    Text(
                        text = text.uppercase(),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Row of the search view's "SAVED PLACES" section: a Home / Work shortcut with its address, a
 * Change (or Set) button and, when set, a remove button. Tapping the row picks it for the field
 * the search was opened for.
 */
@Composable
private fun SavedPlaceRow(
    label: String,
    icon: ImageVector,
    place: Place?,
    placeholder: String,
    onUse: () -> Unit,
    onChange: () -> Unit,
    onClear: () -> Unit
) {
    val s = LocalUiStrings.current
    val address = place?.let { p ->
        if (p.displayName.isBlank() || p.displayName.equals(p.name, ignoreCase = true)) {
            p.name
        } else {
            "${p.name} · ${p.displayName}"
        }
    } ?: placeholder
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        onClick = if (place != null) onUse else null,
        padding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SignTile(size = 34.dp) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = address,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            SignButton(
                text = if (place == null) {
                    s.t("Set $label", "Définir le ${label.lowercase()}")
                } else {
                    s.t("Change $label", "Modifier le ${label.lowercase()}")
                },
                onClick = onChange,
                height = 34.dp,
                fontSize = 10,
                horizontalPadding = 10.dp
            )
            if (place != null) {
                Spacer(Modifier.width(6.dp))
                SignTileButton(
                    icon = Icons.Filled.Close,
                    contentDescription = s.t("Remove $label", "Supprimer le ${label.lowercase()}"),
                    onClick = onClear,
                    size = 30.dp
                )
            }
        }
    }
}

/** Recent-place chip label, shortened to 18 characters. */
private fun chipLabel(name: String): String {
    val trimmed = name.trim()
    return if (trimmed.length > 18) trimmed.take(17).trimEnd() + "…" else trimmed
}

/** Trailing chevron that hints a trip row is tappable. */
@Composable
private fun FieldChevron() {
    Icon(
        Icons.Filled.ChevronRight,
        contentDescription = null,
        modifier = Modifier.size(20.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun TravelModePill(mode: TravelMode, onModeChange: (TravelMode) -> Unit) {
    val s = LocalUiStrings.current
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        padding = PaddingValues(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ModePillHalf(
                label = s.t("Drive", "Voiture"),
                icon = Icons.Filled.DirectionsCar,
                selected = mode == TravelMode.DRIVING,
                onClick = { onModeChange(TravelMode.DRIVING) },
                modifier = Modifier.weight(1f)
            )
            ModePillHalf(
                label = s.t("Walk", "À pied"),
                icon = Icons.Filled.DirectionsWalk,
                selected = mode == TravelMode.WALKING,
                onClick = { onModeChange(TravelMode.WALKING) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ModePillHalf(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RW.chipCorner
    val ink = MaterialTheme.colorScheme.outline
    val container = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .height(40.dp)
            .background(container, shape)
            .border(1.5.dp, ink, shape)
            .clip(shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = content)
        Spacer(Modifier.width(8.dp))
        Text(
            text = label.uppercase(),
            fontWeight = FontWeight.Black,
            fontSize = 13.sp,
            letterSpacing = 0.6.sp,
            color = content
        )
    }
}

@Composable
private fun SearchResultRow(
    place: Place,
    icon: ImageVector,
    distanceMeters: Double?,
    onClick: () -> Unit,
    onSaveHome: (() -> Unit)? = null,
    onSaveWork: (() -> Unit)? = null
) {
    val s = LocalUiStrings.current
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        onClick = onClick,
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SignTile(size = 34.dp) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = place.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = place.displayName,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                com.radarway.app.core.OpeningHours.format(place.openingHours, s.language == "fr")?.let { hours ->
                    Text(
                        text = hours,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (distanceMeters != null) {
                Spacer(Modifier.width(6.dp))
                RWChip(
                    text = formatDistance(distanceMeters),
                    container = MaterialTheme.colorScheme.surfaceContainerLow,
                    content = MaterialTheme.colorScheme.primary
                )
            }
            if (onSaveHome != null) {
                Spacer(Modifier.width(4.dp))
                SignTileButton(
                    icon = Icons.Filled.Home,
                    contentDescription = s.t("Save \"${place.name}\" as Home", "Enregistrer « ${place.name} » comme domicile"),
                    onClick = onSaveHome,
                    size = 30.dp
                )
            }
            if (onSaveWork != null) {
                Spacer(Modifier.width(4.dp))
                SignTileButton(
                    icon = Icons.Filled.Work,
                    contentDescription = s.t("Save \"${place.name}\" as Work", "Enregistrer « ${place.name} » comme travail"),
                    onClick = onSaveWork,
                    size = 30.dp
                )
            }
        }
    }
}

/**
 * Route option card — a Signage plate: selected = sign-blue board with onPrimary text, unselected
 * = white plate with ink border. Square accent tile, kind label + description, duration on the
 * right, then the sign-tag badges row (distance, risk, tolls).
 */
@Composable
private fun RouteOptionCard(
    option: RouteOption,
    isWalking: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    fastestDurationSeconds: Double = option.durationSeconds
) {
    val s = LocalUiStrings.current
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    val muted = if (selected) {
        MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.78f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        padding = PaddingValues(14.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SignTile(
                    size = 38.dp,
                    container = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer
                ) {
                    Icon(
                        imageVector = routeIcon(option.kind),
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.t(
                            option.kind.label,
                            when (option.kind) {
                                RouteKind.FASTEST -> "Le plus rapide"
                                RouteKind.SHORTEST -> "Le plus court"
                                RouteKind.FUEL_SAVING -> "Économie de carburant"
                                RouteKind.LOWEST_RISK -> "Le moins risqué"
                            }
                        ).uppercase(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.4.sp,
                        color = content
                    )
                    Text(
                        text = s.t(
                            option.kind.description,
                            when (option.kind) {
                                RouteKind.FASTEST -> "Temps de trajet le plus court"
                                RouteKind.SHORTEST -> "Le moins de kilomètres"
                                RouteKind.FUEL_SAVING -> "Consommation estimée la plus faible"
                                RouteKind.LOWEST_RISK -> "Le moins de radars et de signalements de police"
                            }
                        ),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = muted
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = formatDuration(option.durationSeconds),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        color = content
                    )
                    // Compared ETA against the fastest route: "+5 min", "−2 min" or "similar ETA".
                    val deltaMin = ((option.durationSeconds - fastestDurationSeconds) / 60.0).roundToInt()
                    val deltaText = when {
                        deltaMin >= 1 -> "+$deltaMin min"
                        deltaMin <= -1 -> "-${-deltaMin} min"
                        else -> s.t("similar ETA", "ETA similaire")
                    }
                    Text(
                        text = deltaText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            selected -> muted
                            deltaMin >= 1 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                RWChip(
                    text = formatDistance(option.distanceMeters),
                    container = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerLow,
                    content = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (option.kind == RouteKind.LOWEST_RISK) {
                    RWChip(
                        text = s.t("Risk ${option.riskScore}/100", "Risque ${option.riskScore}/100"),
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                if (option.hasTolls && !isWalking) {
                    val estimate = option.tollCostEur
                    val tollText = when {
                        estimate != null -> s.t("Tolls ≈ ${TollMath.formatEur(estimate)}", "Péages ≈ ${TollMath.formatEur(estimate)}")
                        option.tollMeters > 0.0 -> s.t("Tolls · ${formatDistance(option.tollMeters)}", "Péages · ${formatDistance(option.tollMeters)}")
                        else -> s.t("Tolls", "Péages")
                    }
                    RWChip(
                        text = tollText,
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    }
}

private fun routeIcon(kind: RouteKind): ImageVector = when (kind) {
    RouteKind.FASTEST -> Icons.Filled.Bolt
    RouteKind.SHORTEST -> Icons.Filled.Straighten
    RouteKind.FUEL_SAVING -> Icons.Filled.LocalGasStation
    RouteKind.LOWEST_RISK -> Icons.Filled.Shield
}

@Composable
private fun StepsPanel(steps: List<RouteStep>) {
    val s = LocalUiStrings.current
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        padding = PaddingValues(vertical = 6.dp)
    ) {
        val visible = steps.take(MAX_VISIBLE_STEPS)
        visible.forEachIndexed { index, step ->
            if (index > 0) {
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SignTile(
                    size = 30.dp,
                    container = if (index == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    contentColor = if (index == 0) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                ) {
                    ManeuverGlyph(
                        type = step.type,
                        modifier = Modifier.size(17.dp),
                        tint = if (index == 0) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = step.instruction.ifBlank { step.name.ifBlank { s.t("Continue", "Continuer") } },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = listOf(
                            formatDistance(step.distanceMeters),
                            formatDuration(step.durationSeconds),
                            step.name.takeIf { it.isNotBlank() }
                        ).filterNotNull().joinToString(" · "),
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        if (steps.size > MAX_VISIBLE_STEPS) {
            Text(
                text = s.t(
                    "… and ${steps.size - MAX_VISIBLE_STEPS} more steps",
                    "… et ${steps.size - MAX_VISIBLE_STEPS} étapes de plus"
                ),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}

/** "via …" line: the longest named step of the route, shortened to fit on one line. */
private fun viaSummary(option: RouteOption): String? {
    val longest = option.steps
        .filter { it.name.isNotBlank() }
        .maxByOrNull { it.distanceMeters }
        ?: return null
    val name = longest.name.trim()
    if (name.isEmpty()) return null
    val shortened = if (name.length > VIA_MAX_LENGTH) {
        name.take(VIA_MAX_LENGTH - 1).trimEnd() + "…"
    } else {
        name
    }
    return "via $shortened"
}

private fun formatDistance(meters: Double): String {
    if (!meters.isFinite() || meters < 0.0) return "—"
    return if (meters >= 1000.0) {
        String.format(Locale.ROOT, "%.1f km", meters / 1000.0)
    } else {
        "${meters.roundToInt()} m"
    }
}

private fun formatDuration(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0.0) return "—"
    val totalMinutes = (seconds / 60.0).roundToInt().coerceAtLeast(1)
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return if (hours <= 0) "$minutes min" else "$hours h $minutes"
}

// ---------------------------------------------------------------------------------------------
// Signage building blocks local to the planner (the shared ones live in ui/Design.kt).
// ---------------------------------------------------------------------------------------------

/** Screen header: square ink-outlined back tile + 30 sp Black title on the paper background. */
@Composable
private fun SignHeader(
    title: String,
    backContentDescription: String,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SignTileButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = backContentDescription,
            onClick = onBack,
            size = 44.dp
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = title,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.5).sp,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Small square sign tile button (back, close, remove, save): white plate, ink border, hard shadow. */
@Composable
private fun SignTileButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp
) {
    val shape = RW.panelCorner
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = modifier.size(size)) {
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
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = RW.plateBorder,
            shadowElevation = 0.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    modifier = Modifier.size(size * 0.46f),
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

/** Small square icon tile (pale blue plate, thin ink outline) — sign plates are never circles. */
@Composable
private fun SignTile(
    modifier: Modifier = Modifier,
    size: Dp = 34.dp,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.size(size),
        shape = RW.panelCorner,
        color = container,
        contentColor = contentColor,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

/**
 * Outline sign-plate button: white plate, 2 dp ink border, hard ink shadow, uppercase Black label.
 * [primary] switches to the sign-blue plate; [enabled] = false greys it out.
 */
@Composable
private fun SignButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    icon: ImageVector? = null,
    primary: Boolean = false,
    height: Dp = 46.dp,
    fontSize: Int = 12,
    horizontalPadding: Dp = 14.dp
) {
    val shape = RW.pillCorner
    val ink = MaterialTheme.colorScheme.outline
    val fill = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest
        primary -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surface
    }
    val tint = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
        primary -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    // propagateMinConstraints + wrap-content Surface: inside a Row the plate hugs its label
    // (a fillMaxSize Surface would swallow the whole row and squeeze the siblings to zero width).
    Box(modifier = modifier.height(height), propagateMinConstraints = true) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .clip(shape)
                .clickable(enabled = enabled, onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = tint,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = horizontalPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (glyph != null) {
                    AppGlyph(glyph, modifier = Modifier.size(16.dp), tint = tint)
                    Spacer(Modifier.width(6.dp))
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = tint
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = text.uppercase(),
                    fontSize = fontSize.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Sign toggle tag (option chips): selected plate in [selectedContainer], white ink-bordered plate when off. */
@Composable
private fun SignToggleTag(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectedContainer: Color = MaterialTheme.colorScheme.primary,
    selectedContent: Color = MaterialTheme.colorScheme.onPrimary
) {
    val shape = RW.chipCorner
    val ink = MaterialTheme.colorScheme.outline
    val fill = if (selected) selectedContainer else MaterialTheme.colorScheme.surface
    val content = if (selected) selectedContent else MaterialTheme.colorScheme.onSurface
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
            color = fill,
            contentColor = content,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Text(
                text = text.uppercase(),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                fontSize = 11.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
