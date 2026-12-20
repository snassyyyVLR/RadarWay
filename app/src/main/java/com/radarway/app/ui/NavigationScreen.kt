package com.radarway.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.AppSettings
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.nav.GeocodingClient
import com.radarway.app.nav.Place
import com.radarway.app.nav.PhotonClient
import com.radarway.app.nav.RouteCandidate
import com.radarway.app.nav.RouteException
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

/** What the last auto-routing request was computed for (used to ignore pure GPS drift). */
private data class RoutedRequest(
    val from: LatLon,
    val fromIsGps: Boolean,
    val dest: Place,
    val stops: List<Place>,
    val mode: TravelMode,
    val avoidTolls: Boolean,
    val includeRisk: Boolean,
    val revision: Int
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
    onSettingsChange: (AppSettings) -> Unit,
    onStartNavigation: (RoutePlan, RouteOption) -> Unit,
    onBack: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current

    var mode by remember { mutableStateOf(TravelMode.DRIVING) }
    var searchTarget by remember { mutableStateOf(SearchTarget.TO) }
    var editingStopIndex by remember { mutableStateOf<Int?>(null) }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var searchError by remember { mutableStateOf<String?>(null) }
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

    /** Trip start: the manually chosen address, else the GPS position. */
    val startLatLon: LatLon? = startPlace?.latLon ?: origin
    val startLabel: String = startPlace?.name ?: "Your location"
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

    fun beginTarget(target: SearchTarget, stopIndex: Int? = null) {
        searchTarget = target
        editingStopIndex = if (target == SearchTarget.STOP) stopIndex else null
        query = ""
        results = emptyList()
        searchError = null
        error = null
    }

    /** Opens the full-screen search for [target] (results sit right under the field). */
    fun openSearch(target: SearchTarget, stopIndex: Int? = null) {
        beginTarget(target, stopIndex)
        searchMode = true
    }

    fun closeSearch() {
        searchMode = false
        editingStopIndex = null
        focusManager.clearFocus()
    }

    fun pick(place: Place) {
        when (searchTarget) {
            SearchTarget.FROM -> {
                startPlace = place
                if (destination == null) searchTarget = SearchTarget.TO
            }
            SearchTarget.TO -> destination = place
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
        routeSession.lastRequest = RoutedRequest(
            from = from,
            fromIsGps = startPlace == null,
            dest = dest,
            stops = stopsSnapshot,
            mode = modeSnapshot,
            avoidTolls = avoidTolls,
            includeRisk = includeRisk,
            revision = tripRevision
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
                val routeQuery = RouteQuery(from, stops, modeSnapshot, avoidTolls)
                // HTTP + JSON parsing + risk scoring over thousands of radars all run off the main
                // thread, so planning never freezes the UI while thinking.
                val options = withContext(Dispatchers.Default) {
                    val candidates = router.route(routeQuery)
                    RouteMath.buildOptions(candidates, modeSnapshot, includeRisk, avoidTolls, riskPer100Km)
                }
                if (generation != routeSession.generation) return@launch
                if (options.isEmpty()) {
                    error = "No route found to ${dest.name}"
                } else {
                    plan = RoutePlan(from, stops, modeSnapshot, avoidTolls, options, System.currentTimeMillis())
                    selectedKind = options.first().kind
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RouteException) {
                if (generation == routeSession.generation) error = e.message ?: "Routing failed"
            } catch (e: Exception) {
                if (generation == routeSession.generation) error = "Routing failed: ${e.message ?: "network error"}"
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

    // Waze-style search-as-you-type: debounce, ask Photon (fast, addresses + POIs) and only fall
    // back to Nominatim when Photon returns nothing. Bounded by a timeout, and `searching` is
    // always cleared in `finally` so the spinner can never spin forever.
    LaunchedEffect(query, searchTarget) {
        val trimmed = query.trim().take(80)
        if (trimmed.length < 2) {
            results = emptyList()
            searching = false
            searchError = null
            return@LaunchedEffect
        }
        delay(300)
        searching = true
        searchError = null
        try {
            val near = startLatLon
            var found = withTimeoutOrNull(5_000) { photon.search(trimmed, near, 14) } ?: emptyList()
            if (found.isEmpty()) {
                found = withTimeoutOrNull(5_000) { geocoding.search(trimmed, 8) } ?: emptyList()
            }
            val deduped = found.distinctBy { place ->
                place.name.lowercase(Locale.ROOT) + "|" + (place.lat * 1000).roundToInt() + "|" + (place.lon * 1000).roundToInt()
            }
            results = if (near != null) {
                deduped.sortedBy { Geo.distanceMeters(near, it.latLon) }.take(12)
            } else {
                deduped.take(12)
            }
            if (results.isEmpty()) searchError = "Nothing found for \"$trimmed\""
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            results = emptyList()
            searchError = "Search failed: ${e.message ?: "network error"}"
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
        settings.showRiskRoute,
        tripRevision
    ) {
        val dest = destination ?: return@LaunchedEffect
        val from = startLatLon ?: return@LaunchedEffect
        delay(AUTO_ROUTE_DEBOUNCE_MS)
        val avoidTolls = settings.avoidTolls && mode == TravelMode.DRIVING
        val includeRisk = settings.showRiskRoute && mode == TravelMode.DRIVING
        val last = routeSession.lastRequest
        if (last != null &&
            last.fromIsGps && startPlace == null &&
            last.dest == dest &&
            last.stops == viaStops &&
            last.mode == mode &&
            last.avoidTolls == avoidTolls &&
            last.includeRisk == includeRisk &&
            last.revision == tripRevision &&
            Geo.distanceMeters(last.from, from) < AUTO_ROUTE_GPS_TOLERANCE_M
        ) {
            return@LaunchedEffect
        }
        launchRouting()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text("Plan a route", fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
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
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                IconButton(onClick = { closeSearch() }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search")
                                }
                                Text(
                                    text = when (searchTarget) {
                                        SearchTarget.FROM -> "Choose departure"
                                        SearchTarget.TO -> "Choose destination"
                                        SearchTarget.STOP -> "Add a stop"
                                    },
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it; searchError = null },
                                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                placeholder = { Text("Address, town or POI") },
                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                trailingIcon = {
                                    when {
                                        searching -> CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                        query.isNotEmpty() -> IconButton(onClick = { query = ""; results = emptyList() }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                            )
                            Text(
                                text = when {
                                    searching -> "Searching…"
                                    searchError != null -> searchError.orEmpty()
                                    results.isNotEmpty() -> "Closest first · ${results.size} results"
                                    query.trim().length == 1 -> "Type at least 2 characters"
                                    else -> "Addresses, towns and POIs near the trip start"
                                },
                                fontSize = 11.sp,
                                color = if (searchError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            results.forEach { place ->
                                SearchResultRow(
                                    place = place,
                                    icon = if (searchTarget == SearchTarget.TO) Icons.Filled.Flag else Icons.Filled.LocationOn,
                                    distanceMeters = startLatLon?.let { Geo.distanceMeters(it, place.latLon) },
                                    onClick = { pick(place) }
                                )
                            }
                        }
                    }
                } else {
                    // ---- trip editor: FROM / stops / TO — the whole row opens the search ------
                    item(key = "trip") {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                TripRow(
                                    markerColor = LevelColors.GREEN,
                                    caption = "FROM",
                                    title = startLabel,
                                    subtitle = startSubtitle,
                                    titleColor = if (startLatLon == null) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    trailing = {
                                        TextButton(onClick = { openSearch(SearchTarget.FROM) }) {
                                            Text(if (startPlace == null) "Change" else "Edit")
                                        }
                                    },
                                    onClick = { openSearch(SearchTarget.FROM) }
                                )
                                viaStops.forEachIndexed { index, stop ->
                                    HorizontalDivider(
                                        modifier = Modifier.padding(vertical = 6.dp),
                                        color = MaterialTheme.colorScheme.outlineVariant
                                    )
                                    TripRow(
                                        markerColor = LevelColors.YELLOW,
                                        caption = "STOP ${index + 1}",
                                        title = stop.name,
                                        subtitle = stop.displayName,
                                        trailing = {
                                            IconButton(
                                                onClick = {
                                                    viaStops = viaStops.filterIndexed { i, _ -> i != index }
                                                    onTripEdited()
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Filled.Close,
                                                    contentDescription = "Remove stop ${index + 1}",
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = { openSearch(SearchTarget.STOP, stopIndex = index) }
                                    )
                                }
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 6.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                                TripRow(
                                    markerColor = MaterialTheme.colorScheme.primary,
                                    caption = "TO",
                                    title = destination?.name ?: "Where to?",
                                    subtitle = destination?.displayName,
                                    titleColor = if (destination == null) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    trailing = {
                                        if (destination != null) {
                                            TextButton(onClick = { openSearch(SearchTarget.TO) }) { Text("Edit") }
                                        }
                                    },
                                    onClick = { openSearch(SearchTarget.TO) }
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { openSearch(SearchTarget.STOP) },
                                        enabled = viaStops.size < MAX_STOPS
                                    ) {
                                        Text(if (viaStops.size >= MAX_STOPS) "Stop limit ($MAX_STOPS)" else "+ Add a stop")
                                    }
                                    if (startPlace != null) {
                                        OutlinedButton(onClick = {
                                            startPlace = null
                                            onTripEdited()
                                        }) {
                                            Text("Use my location")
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

                    // ---- options ---------------------------------------------------------------
                    item(key = "options") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = settings.avoidTolls,
                                onClick = {
                                    onSettingsChange(settings.copy(avoidTolls = !settings.avoidTolls))
                                    onTripEdited()
                                },
                                label = { Text("Avoid tolls") }
                            )
                            if (mode == TravelMode.DRIVING) {
                                FilterChip(
                                    selected = settings.showRiskRoute,
                                    onClick = {
                                        onSettingsChange(settings.copy(showRiskRoute = !settings.showRiskRoute))
                                        onTripEdited()
                                    },
                                    label = { Text("Lowest risk route") }
                                )
                            }
                        }
                    }

                    // ---- manual routing button -------------------------------------------------
                    item(key = "action") {
                        val hasPlan = plan?.options?.isNotEmpty() == true
                        val canRoute = startLatLon != null && destination != null && !planning
                        if (hasPlan) {
                            OutlinedButton(
                                onClick = { launchRouting() },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RW.pillCorner,
                                enabled = canRoute
                            ) {
                                AppGlyph("NAVIGATE", modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Refresh routes", fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            RWPrimaryButton(
                                text = "Find routes",
                                onClick = { launchRouting() },
                                enabled = canRoute,
                                glyph = "NAVIGATE"
                            )
                        }
                    }

                    // ---- empty state -----------------------------------------------------------
                    if (destination == null && plan == null && !planning) {
                        item(key = "empty") {
                            GlassPanel(
                                modifier = Modifier.fillMaxWidth(),
                                padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)
                            ) {
                                Text(
                                    text = "Type a destination to plan a route — your speed cameras and alerts keep running while you drive.",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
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
                                            text = "Looking for the best routes…",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "Fastest · shortest · fuel saving" +
                                                (if (mode == TravelMode.DRIVING && settings.showRiskRoute) " · lowest risk" else "") +
                                                (if (mode == TravelMode.DRIVING && settings.avoidTolls) " · without tolls" else ""),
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
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RW.panelCorner,
                                color = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ) {
                                Text(
                                    text = message,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                )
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
                                RWSectionLabel("ROUTES")
                                Spacer(Modifier.weight(1f))
                                val count = currentPlan.options.size
                                Text(
                                    text = "$count option${if (count == 1) "" else "s"} · " +
                                        if (currentPlan.mode == TravelMode.WALKING) "walking" else "driving",
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
                                }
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
                                        RWSectionLabel("STEPS")
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "(${option.steps.size})",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.weight(1f))
                                        if (option.steps.isNotEmpty()) {
                                            TextButton(onClick = { showSteps = !showSteps }) {
                                                Text(if (showSteps) "Hide steps" else "Show steps")
                                            }
                                        }
                                    }
                                    if (option.steps.isEmpty()) {
                                        Text(
                                            text = "No turn-by-turn steps were returned for this route.",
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
                                    text = "Start navigation",
                                    glyph = "NAVIGATE",
                                    onClick = { onStartNavigation(currentPlan, option) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MAX_STOPS = 2
private const val MAX_VISIBLE_STEPS = 60
private const val AUTO_ROUTE_DEBOUNCE_MS = 250L
private const val AUTO_ROUTE_GPS_TOLERANCE_M = 50.0
private const val VIA_MAX_LENGTH = 32

/**
 * The pre-reskin trip row look (10 dp coloured dot, tiny caption, 15 sp title, 11 sp subtitle),
 * now clickable as a whole so tapping FROM / a stop / TO opens the search for that field.
 */
@Composable
private fun TripRow(
    markerColor: Color,
    caption: String,
    title: String,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val clickable = if (onClick != null) {
        Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = Modifier.fillMaxWidth().then(clickable),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(markerColor, CircleShape)
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = caption,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
private fun TravelModePill(mode: TravelMode, onModeChange: (TravelMode) -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RW.pillCorner,
        color = RW.glassColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = RW.glassBorder,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ModePillHalf(
                label = "Drive",
                icon = Icons.Filled.DirectionsCar,
                selected = mode == TravelMode.DRIVING,
                onClick = { onModeChange(TravelMode.DRIVING) },
                modifier = Modifier.weight(1f)
            )
            ModePillHalf(
                label = "Walk",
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
    val container = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = modifier
            .height(40.dp)
            .background(container, RW.pillCorner)
            .clip(RW.pillCorner)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = content)
        Spacer(Modifier.width(8.dp))
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = content)
    }
}

@Composable
private fun SearchResultRow(
    place: Place,
    icon: ImageVector,
    distanceMeters: Double?,
    onClick: () -> Unit
) {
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
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(34.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = place.name,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = place.displayName,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (distanceMeters != null) {
                Spacer(Modifier.width(8.dp))
                RWChip(
                    text = formatDistance(distanceMeters),
                    container = MaterialTheme.colorScheme.surfaceContainerLow,
                    content = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun RouteOptionCard(
    option: RouteOption,
    isWalking: Boolean,
    selected: Boolean,
    onClick: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val via = viaSummary(option)
    GlassPanel(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.border(2.dp, primary, RW.cardCorner) else Modifier),
        corner = RW.cardCorner,
        onClick = onClick,
        padding = PaddingValues(0.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (selected) {
                        Modifier.background(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            RW.cardCorner
                        )
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = formatDuration(option.durationSeconds),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = formatDistance(option.distanceMeters),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (via != null) {
                Text(
                    text = via,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                RWChip(
                    text = option.kind.label,
                    container = if (selected) RW.accentContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                    content = if (selected) RW.onAccentContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    emphasised = selected
                )
                if (option.hasTolls && !isWalking) {
                    val estimate = option.tollCostEur
                    val tollText = when {
                        estimate != null -> "Tolls ≈ ${TollMath.formatEur(estimate)}"
                        option.tollMeters > 0.0 -> "Tolls · ${formatDistance(option.tollMeters)}"
                        else -> "Tolls"
                    }
                    RWChip(
                        text = tollText,
                        container = RW.warningContainer,
                        content = RW.warningContent
                    )
                }
                if (option.kind == RouteKind.LOWEST_RISK) {
                    RWChip(
                        text = "Risk ${option.riskScore}/100",
                        container = RW.warningContainer,
                        content = RW.warningContent
                    )
                }
            }
        }
    }
}

@Composable
private fun StepsPanel(steps: List<RouteStep>) {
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
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(30.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ManeuverGlyph(
                            type = step.type,
                            modifier = Modifier.size(18.dp),
                            tint = if (index == 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = step.instruction.ifBlank { step.name.ifBlank { "Continue" } },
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
                text = "… and ${steps.size - MAX_VISIBLE_STEPS} more steps",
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
