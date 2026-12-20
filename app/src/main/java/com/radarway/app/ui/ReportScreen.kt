package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.DriverLocation
import com.radarway.app.sabre.PluginInfo
import com.radarway.app.sabre.SabreStatus
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Quick reporter, Waze-style: pick a type, the report is sent **immediately** — no confirmation
 * dialog. "Opposite way" and "Test (dry run)" are compact toggles at the top that stay out of the
 * way, and every reportable SABRE type is one tap away, grouped by category.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportScreen(
    location: DriverLocation?,
    activePlugin: PluginInfo?,
    sabreStatus: SabreStatus,
    onSendReport: (AlertType, Boolean, Boolean) -> Boolean,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var opposite by remember { mutableStateOf(false) }
    var testMode by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf<AlertCategory?>(null) }
    var sentCount by remember { mutableStateOf(0) }

    val connected = sabreStatus is SabreStatus.Ready && activePlugin != null
    val canReport = connected && location != null

    val types = remember(selectedCategory) {
        val all = AlertType.reportableTypes
        val category = selectedCategory
        if (category == null) all else all.filter { it.category == category }
    }

    fun report(type: AlertType) {
        val ok = onSendReport(type, opposite, testMode)
        scope.launch {
            if (ok) {
                sentCount++
                snackbarHostState.showSnackbar(
                    (if (testMode) "Test report drawn: " else "Reported: ") + type.label
                )
            } else {
                val reason = when {
                    !connected -> "No SABRE plugin connected"
                    location == null -> "Waiting for GPS fix"
                    else -> "Report refused by the plugin"
                }
                snackbarHostState.showSnackbar("$reason — ${type.label} not sent")
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Quick report", fontWeight = FontWeight.SemiBold)
                            if (sentCount > 0) {
                                Spacer(Modifier.width(10.dp))
                                RWChip(
                                    text = "$sentCount sent",
                                    container = MaterialTheme.colorScheme.primaryContainer,
                                    content = MaterialTheme.colorScheme.onPrimaryContainer,
                                    emphasised = true
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Filled.Close, contentDescription = "Close")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground
                    )
                )
            }
        ) { innerPadding ->
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Status card at the top: connection dot + state/position line.
                item(span = { GridItemSpan(maxLineSpan) }) {
                    GlassPanel(
                        modifier = Modifier.fillMaxWidth(),
                        corner = RW.cardCorner,
                        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(
                                        if (connected) LevelColors.GREEN else LevelColors.ORANGE,
                                        CircleShape
                                    )
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    !connected -> "No SABRE plugin connected — reports will be refused"
                                    location == null -> "Connected to ${activePlugin?.name} · waiting for GPS"
                                    else -> "${activePlugin?.name} · " +
                                        String.format(Locale.ROOT, "%.5f, %.5f", location.lat, location.lon)
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                // Quick toggles.
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TogglePill(
                            label = "Opposite way",
                            selected = opposite,
                            onClick = { opposite = !opposite }
                        )
                        TogglePill(
                            label = "Test (dry run)",
                            selected = testMode,
                            onClick = { testMode = !testMode }
                        )
                    }
                }
                // Category filter chips.
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CategoryChip(
                            label = "All",
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            modifier = Modifier.weight(1f)
                        )
                        CategoryChip(
                            label = "Police",
                            selected = selectedCategory == AlertCategory.POLICE,
                            onClick = {
                                selectedCategory = if (selectedCategory == AlertCategory.POLICE) null else AlertCategory.POLICE
                            },
                            modifier = Modifier.weight(1f)
                        )
                        CategoryChip(
                            label = "Hazard",
                            selected = selectedCategory == AlertCategory.ROAD_HAZARD,
                            onClick = {
                                selectedCategory = if (selectedCategory == AlertCategory.ROAD_HAZARD) null else AlertCategory.ROAD_HAZARD
                            },
                            modifier = Modifier.weight(1f)
                        )
                        CategoryChip(
                            label = "Traffic",
                            selected = selectedCategory == AlertCategory.TRAFFIC,
                            onClick = {
                                selectedCategory = if (selectedCategory == AlertCategory.TRAFFIC) null else AlertCategory.TRAFFIC
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                // Report buttons: one tap sends, grouped by category.
                types.groupBy { it.category }.forEach { (category, categoryTypes) ->
                    item(
                        key = "header_${category.name}",
                        span = { GridItemSpan(maxLineSpan) }
                    ) {
                        Text(
                            text = category.label.uppercase(),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                    items(categoryTypes, key = { it.code }) { type ->
                        ReportButton(
                            type = type,
                            enabled = canReport,
                            onClick = { report(type) }
                        )
                    }
                }
            }
        }
    }
}

/** Pill toggle ("Opposite way", "Test (dry run)"). */
@Composable
private fun TogglePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RW.pillCorner
    Surface(
        modifier = modifier
            .height(34.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else {
            RW.glassBorder
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 14.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CategoryChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RW.chipCorner
    Surface(
        modifier = modifier
            .height(34.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        border = if (selected) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        } else {
            RW.glassBorder
        }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ReportButton(type: AlertType, enabled: Boolean, onClick: () -> Unit) {
    val accent = Color(categoryAccent(type.category))
    GlassPanel(
        modifier = Modifier.fillMaxWidth().height(94.dp),
        corner = RW.panelCorner,
        onClick = onClick,
        padding = PaddingValues(horizontal = 8.dp, vertical = 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(accent.copy(alpha = if (enabled) 0.22f else 0.08f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                IncidentIcon(
                    type = type,
                    modifier = Modifier.size(20.dp),
                    tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(5.dp))
            Text(
                text = type.label,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun categoryAccent(category: AlertCategory): Long = when (category) {
    AlertCategory.POLICE -> 0xFF1E6BFF
    AlertCategory.CAMERA -> 0xFF8E24AA
    AlertCategory.ACCIDENT -> 0xFFE53935
    AlertCategory.ROAD_HAZARD -> 0xFFFB8C00
    AlertCategory.WEATHER -> 0xFF00ACC1
    AlertCategory.TRAFFIC -> 0xFFF9A825
    AlertCategory.OTHER -> 0xFF757575
}
