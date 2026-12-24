package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.FuelOffer
import com.radarway.app.core.FuelPrices
import com.radarway.app.core.FuelStation
import com.radarway.app.core.FuelType
import com.radarway.app.core.LatLon
import com.radarway.app.data.FuelPriceClient
import com.radarway.app.nav.RouteOption
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * Pre-start fuel popup shown before a driving navigation starts. Loads, in the background:
 *  - the fuel station the trip is going to (when the destination is a fuel station: nearest
 *    station within 250 m of the destination) → its prices for the enabled fuels;
 *  - for trips whose estimated duration ≥ [longTripHours]: the cheapest station per enabled fuel
 *    along the route ([FuelPriceClient.alongRoute] + [FuelPrices.cheapestAlongRoute], 3 km corridor);
 *  - always: the cheapest station per enabled fuel within 10 km of [origin].
 * Buttons: Start (calls [onStart]) / Cancel ([onCancel]); Start stays enabled while loading or
 * when the API fails.
 */
@Composable
fun FuelTripDialog(
    option: RouteOption,
    origin: LatLon?,
    destination: LatLon?,
    enabledFuels: List<FuelType>,
    longTripHours: Int,
    client: FuelPriceClient,
    onStart: () -> Unit,
    onCancel: () -> Unit
) {
    var loading by remember { mutableStateOf(true) }
    var destStation by remember { mutableStateOf<FuelStation?>(null) }
    var routeOffers by remember { mutableStateOf<List<FuelOffer>>(emptyList()) }
    var nearOffers by remember { mutableStateOf<List<FuelOffer>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(option.geometry, origin, destination, enabledFuels, longTripHours) {
        loading = true
        failed = false
        destStation = null
        routeOffers = emptyList()
        nearOffers = emptyList()
        var anySuccess = false
        coroutineScope {
            val destJob = async {
                val dest = destination ?: return@async false
                try {
                    val list = client.nearby(dest.lat, dest.lon, radiusKm = 1.0, limit = 25)
                    destStation = FuelPrices.nearestStation(list, dest, 250.0)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
            }
            val routeJob = async {
                val longTrip = option.durationSeconds / 3600.0 >= longTripHours
                if (!longTrip) return@async false
                try {
                    val stations = client.alongRoute(option.geometry, corridorMeters = 3_000.0)
                    routeOffers = FuelPrices.cheapestAlongRoute(
                        stations, option.geometry, 3_000.0, enabledFuels, limitPerFuel = 1
                    )
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
            }
            val nearJob = async {
                val from = origin ?: return@async false
                try {
                    val stations = client.nearby(from.lat, from.lon, radiusKm = 10.0, limit = 100)
                    nearOffers = FuelPrices.cheapest(stations, enabledFuels, limitPerFuel = 1, near = from)
                    true
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    false
                }
            }
            anySuccess = destJob.await() || routeJob.await() || nearJob.await()
        }
        failed = !anySuccess
        loading = false
    }

    val longTrip = option.durationSeconds / 3600.0 >= longTripHours
    val station = destStation
    val destRows = station?.let { s ->
        enabledFuels.mapNotNull { fuel -> s.price(fuel)?.let { fuel to it } }
    }.orEmpty()

    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                text = "Fuel prices",
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
                if (station != null && destRows.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RWSectionLabel("DESTINATION STATION")
                        destRows.forEach { (fuel, price) ->
                            FuelPriceLine(fuel.label, FuelPrices.formatPrice(price))
                        }
                        val place = FuelPrices.stationPlaceText(station)
                        if (place.isNotBlank()) {
                            Text(
                                text = place,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (longTrip && routeOffers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RWSectionLabel("ALONG THE ROUTE")
                        routeOffers.forEach { offer ->
                            FuelOfferLine(offer, formatAlongRouteKm(offer.alongRouteMeters))
                        }
                    }
                }
                if (nearOffers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        RWSectionLabel("NEAR YOU")
                        nearOffers.forEach { offer ->
                            FuelOfferLine(
                                offer,
                                String.format(Locale.ROOT, "%.1f km", offer.distanceMeters / 1000.0)
                            )
                        }
                    }
                }
                if (!loading && failed && station == null && routeOffers.isEmpty() && nearOffers.isEmpty()) {
                    Text(
                        text = "Fuel prices unavailable",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onStart) {
                Text("Start", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel")
            }
        }
    )
}

/** `Gazole  1.879 €/L` — fuel label left, bold price right in the theme accent colour. */
@Composable
private fun FuelPriceLine(label: String, priceText: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = priceText,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

/** One offer: the price line plus `place · distance` underneath. */
@Composable
private fun FuelOfferLine(offer: FuelOffer, distanceText: String) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
        FuelPriceLine(offer.fuel.label, FuelPrices.formatPrice(offer.priceEur))
        val place = FuelPrices.stationPlaceText(offer.station)
        Text(
            text = if (place.isBlank()) distanceText else "$place · $distanceText",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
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

/** Compact row(s) showing a station's prices for the enabled fuels (used for a fuel-station destination on the route screen). */
@Composable
fun FuelStationPricesRow(station: FuelStation, enabledFuels: List<FuelType>, modifier: Modifier = Modifier) {
    val prices = enabledFuels.mapNotNull { fuel -> station.price(fuel)?.let { fuel to it } }
    val place = FuelPrices.stationPlaceText(station).ifBlank { "Fuel station" }
    GlassPanel(
        modifier = modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FuelTile()
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = place,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (prices.isNotEmpty()) {
                    Text(
                        text = prices.joinToString(" · ") { (fuel, price) ->
                            "${fuel.label} ${FuelPrices.formatPrice(price)}"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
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
