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
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocalGasStation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Which trip field the search box is currently filling. */
private enum class SearchTarget { FROM, TO, STOP }

/**
 * Route planner.
 *
 * Trip model: FROM (defaults to "Your location" = GPS, or any address picked via search), any
 * number of intermediate STOPS (up to [MAX_STOPS]) and a TO destination. Search is Waze-style
 * (debounced, as you type, Nominatim addresses + Overpass POIs merged, nearest first with the
 * distance from the trip start), and the search box is always visible with a target selector so
 * FROM, TO and stops can all be edited without hunting for buttons.
 *
 * "Find routes" asks Valhalla for candidates and classifies them into the four RadarWay flavours
 * (fastest, shortest, fuel saving, lowest police/radar risk).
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
    val focusRequester = remember { FocusRequester() }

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

    fun beginTarget(target: SearchTarget) {
        searchTarget = target
        query = ""
        results = emptyList()
        searchError = null
        error = null
    }

    /** Opens the full-screen Waze-style search for [target] (results sit right under the field). */
    fun openSearch(target: SearchTarget) {
        beginTarget(target)
        searchMode = true
    }

    fun closeSearch() {
        searchMode = false
        focusManager.clearFocus()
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

    fun pick(place: Place) {
        when (searchTarget) {
            SearchTarget.FROM -> {
                startPlace = place
                if (destination == null) searchTarget = SearchTarget.TO
            }
            SearchTarget.TO -> destination = place
            SearchTarget.STOP -> if (viaStops.size < MAX_STOPS) viaStops = viaStops + place
        }
        query = ""
        results = emptyList()
        searchError = null
        searchMode = false
        invalidatePlan()
        focusManager.clearFocus()
    }

    fun findRoutes() {
        val from = startLatLon ?: return
        val dest = destination ?: return
        if (planning) return
        scope.launch {
            planning = true
            error = null
            invalidatePlan()
            try {
                val stops = viaStops.map { it.latLon } + dest.latLon
                val avoidTolls = settings.avoidTolls && mode == TravelMode.DRIVING
                val includeRisk = settings.showRiskRoute && mode == TravelMode.DRIVING
                val query = RouteQuery(from, stops, mode, avoidTolls)
                // HTTP + JSON parsing + risk scoring over thousands of radars all run off the main
                // thread, so "Find routes" never freezes the UI while thinking.
                val options = withContext(Dispatchers.Default) {
                    val candidates = router.route(query)
                    RouteMath.buildOptions(candidates, mode, includeRisk, avoidTolls, riskPer100Km)
                }
                if (options.isEmpty()) {
                    error = "No route found to ${dest.name}"
                } else {
                    plan = RoutePlan(from, stops, mode, avoidTolls, options, System.currentTimeMillis())
                    selectedKind = options.first().kind
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: RouteException) {
                error = e.message ?: "Routing failed"
            } catch (e: Exception) {
                error = "Routing failed: ${e.message ?: "network error"}"
            } finally {
                planning = false
            }
        }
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
                    // ---- Waze-style full-screen search: only search UI in the list, so results are
                    // right under the field and stay visible above the keyboard -----------------
                    item(key = "search") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TargetChip(
                                    label = "From",
                                    selected = searchTarget == SearchTarget.FROM,
                                    onClick = { beginTarget(SearchTarget.FROM); focusRequester.requestFocus() },
                                    modifier = Modifier.weight(1f)
                                )
                                TargetChip(
                                    label = "Stop",
                                    selected = searchTarget == SearchTarget.STOP,
                                    onClick = { beginTarget(SearchTarget.STOP); focusRequester.requestFocus() },
                                    enabled = viaStops.size < MAX_STOPS,
                                    modifier = Modifier.weight(1f)
                                )
                                TargetChip(
                                    label = "To",
                                    selected = searchTarget == SearchTarget.TO,
                                    onClick = { beginTarget(SearchTarget.TO); focusRequester.requestFocus() },
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { closeSearch() }) { Text("Done") }
                            }
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it; searchError = null },
                                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                label = {
                                    Text(
                                        when (searchTarget) {
                                            SearchTarget.FROM -> "Departure address"
                                            SearchTarget.TO -> "Destination"
                                            SearchTarget.STOP -> "Stop ${viaStops.size + 1}"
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
                                        query.isNotEmpty() -> IconButton(onClick = { query = ""; results = emptyList() }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                        }
                                    }
                                },
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() })
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when {
                                        searching -> "Searching…"
                                        searchError != null -> searchError.orEmpty()
                                        results.isNotEmpty() -> "Closest first · ${results.size} results"
                                        query.trim().length in 1..1 -> "Type at least 2 characters"
                                        else -> "Addresses, towns and POIs near the trip start"
                                    },
                                    fontSize = 11.sp,
                                    color = if (searchError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            results.forEach { place ->
                                SearchResultRow(
                                    place = place,
                                    distanceMeters = startLatLon?.let { Geo.distanceMeters(it, place.latLon) },
                                    onClick = { pick(place) }
                                )
                            }
                        }
                    }
                } else {
                // ---- travel mode --------------------------------------------------------------
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ModeChip(
                            label = "Drive",
                            icon = Icons.Filled.DirectionsCar,
                            selected = mode == TravelMode.DRIVING,
                            onClick = { mode = TravelMode.DRIVING; invalidatePlan() },
                            modifier = Modifier.weight(1f)
                        )
                        ModeChip(
                            label = "Walk",
                            icon = Icons.Filled.DirectionsWalk,
                            selected = mode == TravelMode.WALKING,
                            onClick = { mode = TravelMode.WALKING; invalidatePlan() },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // ---- trip card: FROM / stops / TO ---------------------------------------------
                item {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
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
                                }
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
                                        IconButton(onClick = {
                                            viaStops = viaStops.filterIndexed { i, _ -> i != index }
                                            invalidatePlan()
                                        }) {
                                            Icon(
                                                Icons.Filled.Close,
                                                contentDescription = "Remove stop ${index + 1}",
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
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
                                }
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
                                    OutlinedButton(onClick = { startPlace = null; invalidatePlan() }) {
                                        Text("Use my location")
                                    }
                                }
                            }
                        }
                    }
                }

                // ---- search launcher -----------------------------------------------------------
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth().clickable { openSearch(SearchTarget.TO) },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Search an address, town or POI…",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 14.sp
                            )
                        }
                    }
                }

                // ---- options ------------------------------------------------------------------
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = settings.avoidTolls,
                            onClick = { onSettingsChange(settings.copy(avoidTolls = !settings.avoidTolls)); invalidatePlan() },
                            label = { Text("Avoid tolls") }
                        )
                        if (mode == TravelMode.DRIVING) {
                            FilterChip(
                                selected = settings.showRiskRoute,
                                onClick = {
                                    onSettingsChange(settings.copy(showRiskRoute = !settings.showRiskRoute))
                                    invalidatePlan()
                                },
                                label = { Text("Lowest risk route") }
                            )
                        }
                    }
                }

                // ---- find routes --------------------------------------------------------------
                item {
                    Button(
                        onClick = { findRoutes() },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        enabled = startLatLon != null && destination != null && !planning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        if (planning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Looking for routes…", fontWeight = FontWeight.SemiBold)
                        } else {
                            AppGlyph("NAVIGATE", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = when {
                                    startLatLon == null -> "Pick a departure address"
                                    destination == null -> "Choose a destination"
                                    else -> "Find routes"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                // ---- loading card (visible while routing, the list stays scrollable) -----------
                if (planning) {
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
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

                // ---- error --------------------------------------------------------------------
                error?.let { message ->
                    item {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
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

                // ---- route options ------------------------------------------------------------
                if (plan != null) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Text(
                                text = "ROUTES",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = "${plan!!.options.size} option${if (plan!!.options.size == 1) "" else "s"} · " +
                                    if (plan!!.mode == TravelMode.WALKING) "walking" else "driving",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(plan!!.options, key = { it.kind.name }) { option ->
                        RouteOptionCard(
                            option = option,
                            isWalking = plan!!.mode == TravelMode.WALKING,
                            selected = option.kind == selected?.kind,
                            onClick = { selectedKind = option.kind; showSteps = false }
                        )
                    }
                }

                // ---- steps of the selected route ----------------------------------------------
                if (plan != null && plan!!.options.isNotEmpty() && selected != null) {
                    item {
                        val option = selected ?: return@item
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Steps (${option.steps.size})",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.2.sp,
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
                            }
                            if (showSteps) {
                                StepsCard(option.steps)
                            }
                        }
                    }
                }

                // ---- start --------------------------------------------------------------------
                if (plan != null && plan!!.options.isNotEmpty() && selected != null) {
                    item {
                        Button(
                            onClick = {
                                val p = plan ?: return@Button
                                val o = selected ?: return@Button
                                onStartNavigation(p, o)
                            },
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            AppGlyph("NAVIGATE", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(10.dp))
                            Text("Start navigation", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                    }
                }
                }
            }
        }
    }
}

private const val MAX_STOPS = 2

@Composable
private fun TargetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Surface(
        modifier = modifier.height(32.dp).clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = when {
            !enabled -> MaterialTheme.colorScheme.surfaceContainer
            selected -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = when {
            !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
            selected -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ModeChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .height(46.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}

@Composable
private fun TripRow(
    markerColor: Color,
    caption: String,
    title: String,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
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
private fun SearchResultRow(place: Place, distanceMeters: Double?, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Flag,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(place.name, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    place.displayName,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (distanceMeters != null) {
                Spacer(Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    contentColor = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = formatDistance(distanceMeters),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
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
    val accent = routeAccent(option.kind)
    val borderColor = if (selected) accent else MaterialTheme.colorScheme.outlineVariant
    val container = if (selected) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = container)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(accent.copy(alpha = 0.18f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = routeIcon(option.kind),
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = option.kind.label,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = option.kind.description,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = formatDuration(option.durationSeconds),
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Black,
                    color = if (selected) accent else MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(formatDistance(option.distanceMeters))
                if (option.kind == RouteKind.LOWEST_RISK) {
                    Badge("Risk ${option.riskScore}/100")
                }
                if (option.hasTolls && !isWalking) {
                    val estimate = option.tollCostEur
                    val tollText = when {
                        estimate != null -> "Tolls ≈ ${TollMath.formatEur(estimate)}"
                        option.tollMeters > 0.0 -> "Tolls · ${formatDistance(option.tollMeters)}"
                        else -> "Tolls"
                    }
                    Badge(tollText, color = LevelColors.YELLOW, container = Color(0xFF3A2F00))
                }
            }
        }
    }
}

@Composable
private fun Badge(
    text: String,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = container,
        contentColor = color
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
    Spacer(Modifier.width(6.dp))
}

@Composable
private fun StepsCard(steps: List<RouteStep>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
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
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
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
}

private const val MAX_VISIBLE_STEPS = 60

private fun routeIcon(kind: RouteKind): ImageVector = when (kind) {
    RouteKind.FASTEST -> Icons.Filled.Bolt
    RouteKind.SHORTEST -> Icons.Filled.Straighten
    RouteKind.FUEL_SAVING -> Icons.Filled.LocalGasStation
    RouteKind.LOWEST_RISK -> Icons.Filled.Shield
}

private fun routeAccent(kind: RouteKind): Color = when (kind) {
    RouteKind.FASTEST -> Color(0xFF00B0FF)
    RouteKind.SHORTEST -> Color(0xFF9CCC65)
    RouteKind.FUEL_SAVING -> Color(0xFF4DB6AC)
    RouteKind.LOWEST_RISK -> Color(0xFFFFB300)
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
