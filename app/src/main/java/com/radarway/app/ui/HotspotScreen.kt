package com.radarway.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.Geo
import com.radarway.app.core.HotspotCluster
import com.radarway.app.core.HotspotEvent
import com.radarway.app.core.Hotspots
import com.radarway.app.core.LatLon
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Control-hotspots screen (full edition only): the local log of SABRE police / camera reports as
 * a density heatmap — how often each spot is controlled, by weekday × hour.
 *
 *  - header: number of logged reports + first report date, clear action;
 *  - 7 × 24 heat grid of the whole log (Monday…Sunday × 0…23 h);
 *  - hotspot rows nearest-first: road, distance from the driver, report counts and the cluster's
 *    own week strip with its busiest window.
 */
@Composable
fun HotspotScreen(
    events: List<HotspotEvent>,
    clusters: List<HotspotCluster>,
    driver: LatLon?,
    onBack: () -> Unit,
    onClear: () -> Unit
) {
    val s = LocalUiStrings.current
    val french = s.language == "fr"
    var confirmClear by remember { mutableStateOf(false) }
    val aggregate = remember(clusters) { Hotspots.aggregate(clusters) }
    val sorted = remember(clusters, driver) {
        if (driver == null) {
            clusters.sortedWith(compareByDescending<HotspotCluster> { it.total }.thenBy { it.lat })
        } else {
            clusters.sortedWith(
                compareBy<HotspotCluster> { Geo.distanceMeters(driver, it.latLon) }
                    .thenByDescending { it.total }
            )
        }
    }
    val firstTs = remember(events) { events.minOfOrNull { it.reportTsMs } ?: 0L }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HotspotBackPlate(onClick = onBack)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = s.t("Control hotspots", "Contrôles fréquents"),
                        modifier = Modifier.weight(1f),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        ) { innerPadding ->
            if (events.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.t(
                            "No report logged yet. Police and speed-camera reports received while driving are counted here — on this phone only.",
                            "Aucun signalement enregistré. Les signalements police et radars reçus en conduisant sont comptés ici — sur ce téléphone uniquement."
                        ),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "summary") {
                        GlassPanel(
                            modifier = Modifier.fillMaxWidth(),
                            corner = RW.cardCorner,
                            padding = PaddingValues(14.dp)
                        ) {
                            val count = events.size
                            Text(
                                text = s.t(
                                    "$count report${if (count == 1) "" else "s"} logged",
                                    "$count signalement${if (count == 1) "" else "s"} enregistré${if (count == 1) "" else "s"}"
                                ),
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            if (firstTs > 0L) {
                                val date = remember(firstTs) {
                                    SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(Date(firstTs))
                                }
                                Text(
                                    text = s.t("since $date", "depuis le $date"),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            HeatGrid(hourly = aggregate, french = french, cell = 7.dp, showLabels = true)
                            Spacer(Modifier.height(6.dp))
                            TextButton(onClick = { confirmClear = true }) {
                                Text(
                                    text = s.t("Clear history", "Effacer l'historique"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    item(key = "spots-label") {
                        RWSectionLabel(s.t("Control spots · ${clusters.size}", "Points de contrôle · ${clusters.size}"))
                    }
                    items(sorted, key = { "${it.lat},${it.lon}" }) { cluster ->
                        HotspotRow(cluster = cluster, driver = driver, french = french)
                    }
                }
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(s.t("Clear history?", "Effacer l'historique ?")) },
            text = {
                Text(
                    s.t(
                        "The logged control reports will be deleted from this phone.",
                        "Les signalements enregistrés seront supprimés de ce téléphone."
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    onClear()
                }) { Text(s.t("Clear", "Effacer")) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(s.t("Cancel", "Annuler"))
                }
            }
        )
    }
}

/** One hotspot row: road, distance, counts, week strip and busiest window. */
@Composable
private fun HotspotRow(cluster: HotspotCluster, driver: LatLon?, french: Boolean) {
    val s = LocalUiStrings.current
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.cardCorner,
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = cluster.road ?: s.t("Control spot", "Point de contrôle"),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val parts = ArrayList<String>(2)
                if (driver != null) parts += formatDistance(Geo.distanceMeters(driver, cluster.latLon), french)
                parts += if (cluster.cameras == 0) {
                    s.t("${cluster.police} police", "${cluster.police} police")
                } else if (cluster.police == 0) {
                    s.t(
                        "${cluster.cameras} camera${if (cluster.cameras == 1) "" else "s"}",
                        "${cluster.cameras} radar${if (cluster.cameras == 1) "" else "s"}"
                    )
                } else {
                    s.t(
                        "${cluster.police} police · ${cluster.cameras} camera${if (cluster.cameras == 1) "" else "s"}",
                        "${cluster.police} police · ${cluster.cameras} radar${if (cluster.cameras == 1) "" else "s"}"
                    )
                }
                Text(
                    text = parts.joinToString(" · "),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            RWChip(text = cluster.total.toString(), emphasised = true)
        }
        Spacer(Modifier.height(8.dp))
        val peak = remember(cluster) { cluster.weeklyPeak() }
        if (peak != null) {
            Text(
                text = s.t(
                    "Often controlled ${weekdayShort(peak.weekday, false)} ${hourRange(peak.startHour, peak.endHour, false)}",
                    "Souvent contrôlé ${weekdayShort(peak.weekday, true)} ${hourRange(peak.startHour, peak.endHour, true)}"
                ),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(6.dp))
        }
        HeatGrid(hourly = cluster.histogram(), french = french, cell = 4.dp, showLabels = false)
    }
}

/**
 * 7 × 24 weekday × hour density grid (Monday…Sunday rows, 0…23 h columns). Empty slots are the
 * neutral surface colour, busy ones fade from a soft to the full accent colour.
 */
@Composable
private fun HeatGrid(hourly: IntArray, french: Boolean, cell: Dp, showLabels: Boolean) {
    val max = remember(hourly) { hourly.maxOrNull() ?: 0 }
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val accent = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (day in 0 until 7) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (showLabels) {
                    Text(
                        text = weekdayShort(day, french),
                        modifier = Modifier.width(30.dp),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                    for (hour in 0 until 24) {
                        val count = hourly.getOrElse(Hotspots.slot(day, hour)) { 0 }
                        val color: Color = if (count <= 0 || max <= 0) {
                            empty
                        } else {
                            accent.copy(alpha = 0.25f + 0.75f * (count.toFloat() / max.toFloat()))
                        }
                        Box(
                            modifier = Modifier
                                .size(cell)
                                .background(color, RoundedCornerShape(1.dp))
                        )
                    }
                }
            }
        }
        if (showLabels) {
            Row(modifier = Modifier.padding(start = 30.dp)) {
                Text(
                    text = "0 h",
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "12 h",
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "23 h",
                    fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Compact Signage card for the route planner: a spot on the selected route that is frequently
 * controlled around the current weekday × hour ("Often controlled ~7–9 · D 606").
 */
@Composable
fun HotspotRouteHintCard(hint: Hotspots.RouteHint, modifier: Modifier = Modifier) {
    val s = LocalUiStrings.current
    val french = s.language == "fr"
    val window = hourRange(hint.window.startHour, hint.window.endHour, french)
    val road = hint.cluster.road?.takeIf { it.isNotBlank() }
    GlassPanel(
        modifier = modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        padding = PaddingValues(horizontal = 10.dp, vertical = 9.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                modifier = Modifier.size(34.dp),
                shape = RW.panelCorner,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                border = RW.plateBorder,
                shadowElevation = 0.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    AppGlyph(
                        name = "SIREN",
                        modifier = Modifier.size(17.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (road != null) {
                        s.t("Often controlled ~$window · $road", "Contrôles fréquents ~$window · $road")
                    } else {
                        s.t("Often controlled ~$window", "Contrôles fréquents ~$window")
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = s.t(
                        "In ${formatDistance(hint.alongRouteM, false)} along this route",
                        "À ${formatDistance(hint.alongRouteM, true)} sur cet itinéraire"
                    ),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HotspotBackPlate(onClick: () -> Unit) {
    val s = LocalUiStrings.current
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = Modifier.size(40.dp), propagateMinConstraints = true) {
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
                .clickable(role = Role.Button, onClick = onClick),
            shape = shape,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = RW.plateBorder
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = s.t("Back", "Retour"),
                    modifier = Modifier.size(20.dp),
                    tint = ink
                )
            }
        }
    }
}

/** Short weekday name, Monday = 0. */
private fun weekdayShort(weekday: Int, french: Boolean): String {
    val en = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    val fr = listOf("Lun", "Mar", "Mer", "Jeu", "Ven", "Sam", "Dim")
    return (if (french) fr else en)[weekday.coerceIn(0, 6)]
}

/** Hour window label: "7–9" (English) or "7–9 h" (French). */
private fun hourRange(startHour: Int, endHour: Int, french: Boolean): String =
    if (french) "$startHour–$endHour h" else "$startHour–$endHour"

/** Distance text: metres under 1 km, one decimal above (French comma when [french]). */
private fun formatDistance(meters: Double, french: Boolean): String {
    if (!meters.isFinite() || meters < 0.0) return "—"
    return if (meters < 1000.0) {
        "${meters.toInt()} m"
    } else {
        String.format(if (french) Locale.FRANCE else Locale.US, "%.1f km", meters / 1000.0)
    }
}
