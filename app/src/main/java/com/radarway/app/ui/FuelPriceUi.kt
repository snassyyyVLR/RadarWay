package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.FuelPrices
import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import com.radarway.app.data.FuelPriceClient
import com.radarway.app.nav.RouteOption
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** A station shown in a popup section with its distance text ("6.7 km", "124 km"). */
private data class StationEntry(val station: FuelStation, val distanceText: String)

/** How many stations a popup section lists at most. */
private const val MAX_SECTION_STATIONS = 3

/** Nearby stations searched around the departure. */
private const val NEAR_RADIUS_KM = 10.0

/** Stations kept within this distance of the route. */
private const val ROUTE_CORRIDOR_M = 3_000.0

/**
 * Pre-start fuel popup shown before a driving navigation starts — a Signage bottom sheet (plate
 * with ink outline and hard shadow, like the other RadarWay panels).
 *
 * Loads in the background:
 *  - **Destination station**: [destinationStation] (resolved by the route screen from the
 *    destination place) with ALL enabled fuel prices (a fuel it does not sell shows "—");
 *  - **Along the route**, for trips whose estimate is ≥ [longTripHours]: the cheapest stations
 *    ranked by the car's primary fuel ([FuelPrices], first entry of [enabledFuels]), up to
 *    three, each showing every enabled fuel ("—" when not sold);
 *  - **Near you**: the nearest stations within 10 km of the departure that sell an enabled fuel
 *    (up to three, nearest first), each with every enabled fuel price.
 *
 * The departure position is captured once when the sheet opens: a moving GPS fix never restarts
 * the fetch, so the content does not flicker. Start stays enabled while loading or offline.
 */
@Composable
fun FuelTripDialog(
    option: RouteOption,
    origin: LatLon?,
    destinationStation: FuelStation?,
    enabledFuels: List<FuelType>,
    longTripHours: Int,
    client: FuelPriceClient,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Fixed at open time: the live GPS position changes every second and must not re-key the fetch.
    val from = remember(option) { origin }
    val longTrip = option.durationSeconds / 3600.0 >= longTripHours
    val fuels = remember(option) { enabledFuels }
    var loading by remember(option) { mutableStateOf(true) }
    var routeStations by remember(option) { mutableStateOf<List<StationEntry>>(emptyList()) }
    var nearStations by remember(option) { mutableStateOf<List<StationEntry>>(emptyList()) }
    var failed by remember(option) { mutableStateOf(false) }

    LaunchedEffect(option) {
        var anySuccess = false
        coroutineScope {
            val routeJob = async {
                if (!longTrip || fuels.isEmpty()) return@async false
                try {
                    val stations = client.alongRoute(option.geometry, corridorMeters = ROUTE_CORRIDOR_M)
                    routeStations = FuelPrices.cheapestAlongRoute(
                        stations,
                        option.geometry,
                        ROUTE_CORRIDOR_M,
                        fuels.take(1),
                        limitPerFuel = MAX_SECTION_STATIONS
                    ).map { offer ->
                        StationEntry(offer.station, formatAlongRouteKm(offer.alongRouteMeters))
                    }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
            }
            val nearJob = async {
                val start = from
                if (start == null || fuels.isEmpty()) return@async false
                try {
                    val stations = client.nearby(start.lat, start.lon, radiusKm = NEAR_RADIUS_KM, limit = 100)
                    nearStations = stations
                        .filter { s -> fuels.any { s.price(it) != null } }
                        .map { s -> s to Geo.distanceMeters(start, s.latLon) }
                        .sortedBy { (_, distance) -> distance }
                        .take(MAX_SECTION_STATIONS)
                        .map { (s, distance) ->
                            StationEntry(s, String.format(Locale.ROOT, "%.1f km", distance / 1000.0))
                        }
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
            }
            anySuccess = routeJob.await() || nearJob.await()
        }
        failed = !anySuccess
        loading = false
    }

    val dest = destinationStation
    val destSellsEnabled = dest != null && fuels.any { dest.price(it) != null }
    val destId = dest?.id
    val routeCards = routeStations.filter { it.station.id != destId }
    val nearCards = nearStations.filter { it.station.id != destId }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onCancel
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        val listMaxHeight = maxHeight * 0.62f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            GlassPanel(
                modifier = Modifier.fillMaxWidth(),
                corner = RW.cardCorner,
                padding = PaddingValues(bottom = 14.dp)
            ) {
                // Header: uppercase black title + close button (same as the Spoken directions sheet).
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Fuel prices".uppercase(),
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.4.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = onCancel) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.outline
                        )
                    }
                }
                if (loading) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .height(3.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = listMaxHeight)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (dest != null && destSellsEnabled) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RWSectionLabel("DESTINATION STATION")
                            FuelStationCard(
                                station = dest,
                                enabledFuels = fuels,
                                distanceText = null
                            )
                        }
                    }
                    if (longTrip && routeCards.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RWSectionLabel("ALONG THE ROUTE")
                            routeCards.forEach { entry ->
                                FuelStationCard(
                                    station = entry.station,
                                    enabledFuels = fuels,
                                    distanceText = entry.distanceText
                                )
                            }
                        }
                    }
                    if (nearCards.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            RWSectionLabel("NEAR YOU")
                            nearCards.forEach { entry ->
                                FuelStationCard(
                                    station = entry.station,
                                    enabledFuels = fuels,
                                    distanceText = entry.distanceText
                                )
                            }
                        }
                    }
                    if (!loading && failed && dest == null && routeCards.isEmpty() &&
                        nearCards.isEmpty()
                    ) {
                        Text(
                            text = "Fuel prices unavailable",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SecondaryPlateButton(
                        text = "Cancel",
                        onClick = onCancel,
                        modifier = Modifier.weight(1f)
                    )
                    RWPrimaryButton(
                        text = "Start",
                        glyph = "NAVIGATE",
                        onClick = onStart,
                        modifier = Modifier.weight(1f),
                        height = 48.dp
                    )
                }
            }
        }
    }
}

/**
 * Sign plate card of one filling station: fuel sign tile, the place, an optional distance chip
 * and a price board with EVERY enabled fuel in order — a fuel the station does not sell shows
 * "—" instead of another station's price.
 */
@Composable
private fun FuelStationCard(
    station: FuelStation,
    enabledFuels: List<FuelType>,
    distanceText: String?,
    modifier: Modifier = Modifier
) {
    val place = FuelPrices.stationPlaceText(station).ifBlank { "Fuel station" }
    GlassPanel(
        modifier = modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        padding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FuelTile()
            Spacer(Modifier.width(10.dp))
            Text(
                text = place,
                modifier = Modifier.weight(1f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (distanceText != null) {
                Spacer(Modifier.width(8.dp))
                RWChip(text = distanceText)
            }
        }
        Spacer(Modifier.height(6.dp))
        enabledFuels.forEach { fuel ->
            val price = station.price(fuel)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = fuel.label,
                    modifier = Modifier.weight(1f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (price != null) FuelPrices.formatPrice(price) else "—",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    color = if (price != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    }
                )
            }
        }
    }
}

/** Secondary action plate ("CANCEL"): sign plate look, ink text, pill corners. */
@Composable
private fun SecondaryPlateButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    GlassPanel(
        modifier = modifier.height(48.dp),
        corner = RW.pillCorner,
        onClick = onClick,
        padding = PaddingValues(horizontal = 12.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = text.uppercase(),
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.6.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Compact Signage card showing a destination fuel station's prices for every enabled fuel
 * ("—" when the station does not sell it). Used on the route planner.
 */
@Composable
fun FuelStationPricesRow(
    station: FuelStation,
    enabledFuels: List<FuelType>,
    modifier: Modifier = Modifier
) {
    FuelStationCard(station = station, enabledFuels = enabledFuels, distanceText = null, modifier = modifier)
}

/** Along-route distance: one decimal below 10 km, whole kilometres above. */
private fun formatAlongRouteKm(meters: Double): String {
    val km = meters / 1000.0
    return if (km < 10.0) {
        String.format(Locale.ROOT, "%.1f km", km)
    } else {
        String.format(Locale.ROOT, "%.0f km", km)
    }
}

/** 34 dp fuel sign tile (pale blue plate, thin ink outline). */
@Composable
private fun FuelTile() {
    Surface(
        modifier = Modifier.size(34.dp),
        shape = RW.panelCorner,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
        shadowElevation = 0.dp
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            AppGlyph(
                name = "FUEL",
                modifier = Modifier.size(17.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}
