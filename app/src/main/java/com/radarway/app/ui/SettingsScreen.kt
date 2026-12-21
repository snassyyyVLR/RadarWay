package com.radarway.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.ProximityLevel
import com.radarway.app.data.UpdateDownloadState
import com.radarway.app.data.UpdateInfo
import com.radarway.app.sabre.InstalledPlugin
import com.radarway.app.sabre.PluginInfo
import com.radarway.app.sabre.SabreStatus
import kotlin.math.roundToInt

private const val MIN_BEEP_DISTANCE_M = 50
private const val MAX_BEEP_DISTANCE_M = 5000
private const val BEEP_DISTANCE_STEP_M = 50
private const val MIN_BEEP_REPEAT_S = 2
private const val MAX_BEEP_REPEAT_S = 60
private const val MIN_FETCH_INTERVAL_S = 5
private const val MAX_FETCH_INTERVAL_S = 300
private const val FETCH_INTERVAL_STEP_S = 5
private const val MIN_RED_M = 1
private const val MAX_GREEN_M = 10_000
private const val MAX_DISTANCE_DIGITS = 5
private const val MIN_FLASH_COUNT = 1
private const val MAX_FLASH_COUNT = 6
private const val MIN_TOLERANCE_KMH = 0
private const val MAX_TOLERANCE_KMH = 40
private const val TOLERANCE_STEP_KMH = 5

/**
 * RadarWay settings screen.
 *
 * Business data is read only from the parameters; every change is reported through [onSetting],
 * [onSelectPlugin] or [onRefreshPlugins]. The only local state is the text being edited in the
 * proximity distance fields, keyed on the incoming setting so external changes always win.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    appVersion: String,
    sabreStatus: SabreStatus,
    plugins: List<InstalledPlugin>,
    activePlugin: PluginInfo?,
    datasetLabel: String,
    datasetLastUpdate: String,
    onSetting: (AppSettings) -> Unit,
    onSelectPlugin: (String?) -> Unit,
    onRefreshPlugins: () -> Unit,
    onConnectPlugin: () -> Unit,
    onTestBeep: (AlertSound) -> Unit,
    onBack: () -> Unit,
    fusedLocationAvailable: Boolean = false,
    voiceOptions: List<String> = emptyList(),
    selectedVoice: String? = null,
    onSelectVoice: (String?) -> Unit = {},
    onTestVoice: () -> Unit = {},
    updateStatus: String? = null,
    updateChecking: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    updateToken: String? = null,
    onUpdateTokenChange: (String) -> Unit = {},
    updateInfo: UpdateInfo? = null,
    updateDownload: UpdateDownloadState = UpdateDownloadState.Idle,
    onDownloadUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {},
    notificationAccessGranted: Boolean = false,
    onOpenNotificationAccess: () -> Unit = {}
) {
    val alertsByCategory = remember { reportableByCategory() }
    val expanded = remember {
        mutableStateMapOf(
            "alerts" to false,
            "driving" to false,
            "nav" to false,
            "music" to false,
            "location" to false,
            "map" to false,
            "sabre" to false,
            "perAlert" to false,
            "about" to true
        )
    }
    fun toggle(key: String) {
        expanded[key] = !(expanded[key] ?: false)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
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
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Each category is one collapsible glass card: header row + expanded body.
                item(key = "alerts") {
                    SettingsCategoryCard(
                        title = "Alerts & beeps",
                        subtitle = "Beeper, levels, test beep",
                        glyph = "BELL",
                        expanded = expanded["alerts"] == true,
                        onToggle = { toggle("alerts") }
                    ) {
                        BeeperSection(settings, onSetting, onTestBeep)
                        ProximitySection(settings, onSetting)
                    }
                }

                item(key = "driving") {
                    SettingsCategoryCard(
                        title = "Driving aids",
                        subtitle = "Speed limits, overspeed alert",
                        glyph = "GAUGE",
                        expanded = expanded["driving"] == true,
                        onToggle = { toggle("driving") }
                    ) {
                        DrivingSection(settings, onSetting)
                    }
                }

                item(key = "nav") {
                    SettingsCategoryCard(
                        title = "Navigation",
                        subtitle = "Tolls, risk route, language, voice",
                        glyph = "ROUTE",
                        expanded = expanded["nav"] == true,
                        onToggle = { toggle("nav") }
                    ) {
                        NavigationSection(
                            settings, onSetting, voiceOptions, selectedVoice, onSelectVoice, onTestVoice
                        )
                    }
                }

                item(key = "music") {
                    SettingsCategoryCard(
                        title = "Music",
                        subtitle = "Now Playing banner & controls",
                        glyph = "SOUND",
                        expanded = expanded["music"] == true,
                        onToggle = { toggle("music") }
                    ) {
                        MusicSection(settings, onSetting, notificationAccessGranted, onOpenNotificationAccess)
                    }
                }

                item(key = "location") {
                    SettingsCategoryCard(
                        title = "Location",
                        subtitle = if (fusedLocationAvailable) {
                            "Google Play Services location available"
                        } else {
                            "Platform GPS (no Play Services on this device)"
                        },
                        glyph = "RECENTER",
                        expanded = expanded["location"] == true,
                        onToggle = { toggle("location") }
                    ) {
                        LocationSection(settings, onSetting, fusedLocationAvailable)
                    }
                }

                item(key = "map") {
                    SettingsCategoryCard(
                        title = "Map & display",
                        subtitle = "Theme, follow, rings, buildings, radars",
                        glyph = "MAP",
                        expanded = expanded["map"] == true,
                        onToggle = { toggle("map") }
                    ) {
                        MapSection(settings, onSetting)
                    }
                }

                item(key = "sabre") {
                    SettingsCategoryCard(
                        title = "SABRE plugins",
                        subtitle = sabreSubtitle(sabreStatus, plugins.size),
                        glyph = "SIREN",
                        expanded = expanded["sabre"] == true,
                        onToggle = { toggle("sabre") }
                    ) {
                        SabreSection(
                            settings, sabreStatus, plugins, activePlugin,
                            onSetting, onSelectPlugin, onRefreshPlugins, onConnectPlugin
                        )
                    }
                }

                item(key = "perAlert") {
                    SettingsCategoryCard(
                        title = "Per-alert behaviour",
                        subtitle = "Beep switch and sound for each of the ${alertsByCategory.sumOf { it.second.size }} alert types",
                        glyph = "SLIDERS",
                        expanded = expanded["perAlert"] == true,
                        onToggle = { toggle("perAlert") }
                    ) {
                        alertsByCategory.forEach { (category, types) ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CategoryHeader(category, types.size)
                                types.forEach { type ->
                                    AlertBehaviorRow(type, settings, onSetting, onTestBeep)
                                }
                            }
                        }
                    }
                }

                item(key = "about") {
                    SettingsCategoryCard(
                        title = "About & licences",
                        subtitle = "Version $appVersion, radar dataset, attributions",
                        glyph = "INFO",
                        expanded = expanded["about"] == true,
                        onToggle = { toggle("about") }
                    ) {
                        AboutSection(
                            appVersion, datasetLabel, datasetLastUpdate,
                            updateStatus, updateChecking, onCheckUpdate,
                            updateToken, onUpdateTokenChange,
                            updateInfo, updateDownload, onDownloadUpdate, onInstallUpdate
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Category card
// ---------------------------------------------------------------------------------------------

/** Collapsible category card: header row with glyph badge + chevron, body inside the same card. */
@Composable
private fun SettingsCategoryCard(
    title: String,
    subtitle: String,
    glyph: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    GlassPanel(modifier = Modifier.fillMaxWidth(), corner = RW.cardCorner) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                AppGlyph(
                    name = glyph,
                    modifier = Modifier.size(21.dp),
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            val chevronRotation by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                label = "categoryChevron"
            )
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse $title" else "Expand $title",
                modifier = Modifier.size(24.dp).rotate(chevronRotation),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (expanded) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = content
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sections
// ---------------------------------------------------------------------------------------------

@Composable
private fun AboutSection(
    appVersion: String,
    datasetLabel: String,
    datasetLastUpdate: String,
    updateStatus: String? = null,
    updateChecking: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    updateToken: String? = null,
    onUpdateTokenChange: (String) -> Unit = {},
    updateInfo: UpdateInfo? = null,
    updateDownload: UpdateDownloadState = UpdateDownloadState.Idle,
    onDownloadUpdate: () -> Unit = {},
    onInstallUpdate: () -> Unit = {}
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SectionCaption("Version")
            Text(
                text = "RadarWay $appVersion",
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionCaption("Updates")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCheckUpdate,
                    enabled = !updateChecking,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (updateChecking) "Checking…" else "Check for updates")
                }
                if (!updateStatus.isNullOrBlank()) {
                    Text(
                        text = updateStatus,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (updateInfo != null) {
                val downloading = updateDownload as? UpdateDownloadState.Downloading
                val ready = updateDownload as? UpdateDownloadState.Ready
                val failed = updateDownload as? UpdateDownloadState.Failed
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    when {
                        downloading != null -> {
                            val fraction = downloading.fraction
                            LinearProgressIndicator(
                                progress = { if (fraction >= 0f) fraction else 0f },
                                modifier = Modifier.fillMaxWidth().height(4.dp)
                            )
                            Text(
                                text = if (fraction >= 0f) {
                                    "Downloading v${updateInfo.version}… ${(fraction * 100).roundToInt()}%"
                                } else {
                                    "Downloading v${updateInfo.version}…"
                                },
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        ready != null -> OutlinedButton(
                            onClick = onInstallUpdate,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Install v${ready.version}")
                        }
                        else -> OutlinedButton(
                            onClick = onDownloadUpdate,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                if (failed != null) "Retry download v${updateInfo.version}"
                                else "Download & install v${updateInfo.version}"
                            )
                        }
                    }
                    if (failed != null && downloading == null) {
                        Text(
                            text = "Download failed: ${failed.message}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
            OutlinedTextField(
                value = updateToken.orEmpty(),
                onValueChange = { onUpdateTokenChange(it) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                label = { Text("Update token override (optional)") },
                placeholder = { Text("github_pat_…") },
                visualTransformation = PasswordVisualTransformation(),
                textStyle = MaterialTheme.typography.bodySmall
            )
            Text(
                text = "A read-only token for the release repository is built into the app, so " +
                    "updates are found automatically. Fill this only to override that token " +
                    "(e.g. after a rotation) without installing a new build. Stored on this " +
                    "phone only, sent only to api.github.com.",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = datasetLabel.ifBlank { "No radar dataset" },
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Last updated: $datasetLastUpdate",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SectionCaption("Attributions & licences")
            for (line in ATTRIBUTION_LINES) {
                Text(
                    text = line,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Legal credits — kept off the map/navigation UI and shown here instead. */
private val ATTRIBUTION_LINES = listOf(
    "Map data © OpenStreetMap contributors (ODbL)",
    "Vector tiles: OpenFreeMap / OpenMapTiles © OpenStreetMap contributors",
    "Radar dataset: Ministère de l'Intérieur / data.gouv.fr — Licence Ouverte 2.0",
    "Icons: Lucide (ISC licence) · Material Symbols (Apache-2.0)",
    "Routing: Valhalla · Search: Photon (komoot), Nominatim · OSM data",
    "Crowd alerts via SABRE plugins (e.g. WzSabre, Waze source)"
)

@Composable
private fun BeeperSection(
    settings: AppSettings,
    onSetting: (AppSettings) -> Unit,
    onTestBeep: (AlertSound) -> Unit
) {
    Section(title = "Beeper") {
        SwitchRow("Proximity beeping", settings.beepEnabled) { onSetting(settings.copy(beepEnabled = it)) }
        SwitchRow("Vibrate", settings.vibrationEnabled) { onSetting(settings.copy(vibrationEnabled = it)) }
        OutlinedButton(
            onClick = { onTestBeep(AlertSound.CLASSIC_BEEP) },
            shape = RW.pillCorner,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
        ) {
            AppGlyph(
                name = "BELL",
                modifier = Modifier.size(15.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.width(6.dp))
            Text("Test beep", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        StepperRow(
            label = "Beep distance",
            valueText = "${settings.beepDistanceMeters} m",
            canDecrement = settings.beepDistanceMeters > MIN_BEEP_DISTANCE_M,
            canIncrement = settings.beepDistanceMeters < MAX_BEEP_DISTANCE_M,
            onDecrement = {
                val next = (settings.beepDistanceMeters - BEEP_DISTANCE_STEP_M).coerceAtLeast(MIN_BEEP_DISTANCE_M)
                onSetting(settings.copy(beepDistanceMeters = next))
            },
            onIncrement = {
                val next = (settings.beepDistanceMeters + BEEP_DISTANCE_STEP_M).coerceAtMost(MAX_BEEP_DISTANCE_M)
                onSetting(settings.copy(beepDistanceMeters = next))
            }
        )
        StepperRow(
            label = "Repeat interval",
            valueText = "${settings.beepRepeatSeconds} s",
            canDecrement = settings.beepRepeatSeconds > MIN_BEEP_REPEAT_S,
            canIncrement = settings.beepRepeatSeconds < MAX_BEEP_REPEAT_S,
            onDecrement = {
                val next = (settings.beepRepeatSeconds - 1).coerceAtLeast(MIN_BEEP_REPEAT_S)
                onSetting(settings.copy(beepRepeatSeconds = next))
            },
            onIncrement = {
                val next = (settings.beepRepeatSeconds + 1).coerceAtMost(MAX_BEEP_REPEAT_S)
                onSetting(settings.copy(beepRepeatSeconds = next))
            }
        )
    }
}

@Composable
private fun ProximitySection(settings: AppSettings, onSetting: (AppSettings) -> Unit) {
    val redMin = MIN_RED_M
    val redMax = (settings.orangeDistanceMeters - 1).coerceAtLeast(redMin)
    val orangeMin = settings.redDistanceMeters + 1
    val orangeMax = (settings.yellowDistanceMeters - 1).coerceAtLeast(orangeMin)
    val yellowMin = settings.orangeDistanceMeters + 1
    val yellowMax = (settings.greenDistanceMeters - 1).coerceAtLeast(yellowMin)
    val greenMin = settings.yellowDistanceMeters + 1
    val greenMax = MAX_GREEN_M.coerceAtLeast(greenMin)

    Section(title = "Proximity levels") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DistanceField(
                "Red (m)", ProximityLevel.RED, settings.redDistanceMeters, redMin, redMax,
                onCommit = { onSetting(settings.copy(redDistanceMeters = it)) },
                modifier = Modifier.weight(1f)
            )
            DistanceField(
                "Orange (m)", ProximityLevel.ORANGE, settings.orangeDistanceMeters, orangeMin, orangeMax,
                onCommit = { onSetting(settings.copy(orangeDistanceMeters = it)) },
                modifier = Modifier.weight(1f)
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DistanceField(
                "Yellow (m)", ProximityLevel.YELLOW, settings.yellowDistanceMeters, yellowMin, yellowMax,
                onCommit = { onSetting(settings.copy(yellowDistanceMeters = it)) },
                modifier = Modifier.weight(1f)
            )
            DistanceField(
                "Green (m)", ProximityLevel.GREEN, settings.greenDistanceMeters, greenMin, greenMax,
                onCommit = { onSetting(settings.copy(greenDistanceMeters = it)) },
                modifier = Modifier.weight(1f)
            )
        }
        HintText(
            "An alert is RED at ≤ ${settings.redDistanceMeters} m, ORANGE at ≤ ${settings.orangeDistanceMeters} m, " +
                "YELLOW at ≤ ${settings.yellowDistanceMeters} m, GREEN at ≤ ${settings.greenDistanceMeters} m."
        )
        HintText("Red must stay below orange, orange below yellow and yellow below green.")
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SabreSection(
    settings: AppSettings,
    sabreStatus: SabreStatus,
    plugins: List<InstalledPlugin>,
    activePlugin: PluginInfo?,
    onSetting: (AppSettings) -> Unit,
    onSelectPlugin: (String?) -> Unit,
    onRefreshPlugins: () -> Unit,
    onConnectPlugin: () -> Unit
) {
    Section(title = "SABRE") {
        SwitchRow("SABRE integration", settings.sabreEnabled) { onSetting(settings.copy(sabreEnabled = it)) }
        SabreStatusLine(sabreStatus)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PillActionButton(
                text = "Refresh plugins",
                glyph = "REFRESH",
                filled = false,
                onClick = onRefreshPlugins,
                modifier = Modifier.weight(1f)
            )
            PillActionButton(
                text = "Start / connect",
                glyph = "SIREN",
                filled = true,
                onClick = onConnectPlugin,
                modifier = Modifier.weight(1f)
            )
        }
        SectionCaption("Plugin")
        RadioOptionRow("None", selected = settings.sabrePluginPackage == null, onClick = { onSelectPlugin(null) })
        plugins.forEach { plugin ->
            val version = plugin.versionName?.takeIf { it.isNotBlank() }
            val subtitle = if (version != null) "${plugin.packageName} · $version" else plugin.packageName
            RadioOptionRow(
                label = plugin.label,
                selected = settings.sabrePluginPackage == plugin.packageName,
                onClick = { onSelectPlugin(plugin.packageName) },
                subtitle = subtitle
            )
        }
        if (plugins.isEmpty()) {
            HintText("No SABRE plugins found on this device.")
        }
        if (activePlugin != null && activePlugin.supportedSources.isNotEmpty()) {
            SectionCaption("Alert sources (${activePlugin.name})")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                activePlugin.supportedSources.forEach { source ->
                    FilterChip(
                        selected = settings.isSabreSourceEnabled(source),
                        onClick = {
                            val updated = toggledSources(
                                settings.sabreEnabledSources,
                                activePlugin.supportedSources,
                                source
                            )
                            onSetting(settings.copy(sabreEnabledSources = updated))
                        },
                        label = { Text(source) }
                    )
                }
            }
        }
        StepperRow(
            label = "Fetch every",
            valueText = "${settings.fetchIntervalSeconds} s",
            canDecrement = settings.fetchIntervalSeconds > MIN_FETCH_INTERVAL_S,
            canIncrement = settings.fetchIntervalSeconds < MAX_FETCH_INTERVAL_S,
            onDecrement = {
                val next = (settings.fetchIntervalSeconds - FETCH_INTERVAL_STEP_S).coerceAtLeast(MIN_FETCH_INTERVAL_S)
                onSetting(settings.copy(fetchIntervalSeconds = next))
            },
            onIncrement = {
                val next = (settings.fetchIntervalSeconds + FETCH_INTERVAL_STEP_S).coerceAtMost(MAX_FETCH_INTERVAL_S)
                onSetting(settings.copy(fetchIntervalSeconds = next))
            }
        )
    }
}

/**
 * Location backend: the Google Play Services fused provider (GPS + Wi-Fi + sensors, the one that
 * keeps a walking fix alive) versus the plain platform LocationManager. The switch has no effect
 * on devices without Play Services — the provider then falls back to the platform GPS silently.
 */
@Composable
private fun LocationSection(
    settings: AppSettings,
    onSetting: (AppSettings) -> Unit,
    fusedAvailable: Boolean
) {
    Section(title = "Location") {
        SwitchRow(
            title = "Google Play Services location (fused)",
            checked = settings.useFusedLocation && fusedAvailable,
            onCheckedChange = { onSetting(settings.copy(useFusedLocation = it)) }
        )
        HintText(
            if (fusedAvailable) {
                "Uses GPS, Wi-Fi and motion sensors together: smoother fixes at walking pace. " +
                    "Turn off to use only the system GPS."
            } else {
                "Google Play Services is not installed on this device: the system GPS is used."
            }
        )
    }
}

@Composable
private fun MapSection(settings: AppSettings, onSetting: (AppSettings) -> Unit) {
    Section(title = "Map") {
        StepperRow(
            label = "Day / night theme",
            valueText = settings.themeMode.label,
            canDecrement = true,
            canIncrement = true,
            onDecrement = { onSetting(settings.copy(themeMode = settings.themeMode.previous())) },
            onIncrement = { onSetting(settings.copy(themeMode = settings.themeMode.next())) }
        )
        SwitchRow("Keep screen on while the app is open", settings.keepScreenOn) {
            onSetting(settings.copy(keepScreenOn = it))
        }
        SwitchRow("Dim screen at night", settings.nightDimmingEnabled) {
            onSetting(settings.copy(nightDimmingEnabled = it))
        }
        SwitchRow("Follow driver", settings.followDriver) { onSetting(settings.copy(followDriver = it)) }
        SwitchRow("Rotate map with heading (Waze-style)", settings.rotateMapWithHeading) {
            onSetting(settings.copy(rotateMapWithHeading = it))
        }
        SwitchRow("Show proximity rings", settings.showProximityRings) {
            onSetting(settings.copy(showProximityRings = it))
        }
        SwitchRow("Always use 2D buildings", settings.buildings2d) {
            onSetting(settings.copy(buildings2d = it))
        }
        SwitchRow("Snap to road (driving)", settings.snapToRoad) {
            onSetting(settings.copy(snapToRoad = it))
        }
        SwitchRow("Show risk counter", settings.showRiskCounter) {
            onSetting(settings.copy(showRiskCounter = it))
        }
        SwitchRow("Show official radars", settings.showOfficialRadars) {
            onSetting(settings.copy(showOfficialRadars = it))
        }
        SwitchRow("Show SABRE alerts", settings.showSabreAlerts) {
            onSetting(settings.copy(showSabreAlerts = it))
        }
    }
}

/** Speed-limit lookup, camera beeping rule and the overspeed screen flash. */
@Composable
private fun DrivingSection(settings: AppSettings, onSetting: (AppSettings) -> Unit) {
    Section(title = "Driving aids") {
        SwitchRow("Speed-limit lookup (OpenStreetMap)", settings.speedLimitLookupEnabled) {
            onSetting(settings.copy(speedLimitLookupEnabled = it))
        }
        SwitchRow("Cameras beep only when speeding", settings.cameraBeepOnlyWhenSpeeding) {
            onSetting(settings.copy(cameraBeepOnlyWhenSpeeding = it))
        }
        SwitchRow("Overspeed: max brightness + screen flash", settings.overspeedFlashEnabled) {
            onSetting(settings.copy(overspeedFlashEnabled = it))
        }
        StepperRow(
            label = "Overspeed flashes",
            valueText = "${settings.overspeedFlashCount}×",
            canDecrement = settings.overspeedFlashCount > MIN_FLASH_COUNT,
            canIncrement = settings.overspeedFlashCount < MAX_FLASH_COUNT,
            onDecrement = {
                onSetting(settings.copy(overspeedFlashCount = (settings.overspeedFlashCount - 1).coerceAtLeast(MIN_FLASH_COUNT)))
            },
            onIncrement = {
                onSetting(settings.copy(overspeedFlashCount = (settings.overspeedFlashCount + 1).coerceAtMost(MAX_FLASH_COUNT)))
            }
        )
        StepperRow(
            label = "Overspeed tolerance",
            valueText = "${settings.overspeedToleranceKmh} km/h",
            canDecrement = settings.overspeedToleranceKmh > MIN_TOLERANCE_KMH,
            canIncrement = settings.overspeedToleranceKmh < MAX_TOLERANCE_KMH,
            onDecrement = {
                onSetting(settings.copy(overspeedToleranceKmh = (settings.overspeedToleranceKmh - TOLERANCE_STEP_KMH).coerceAtLeast(MIN_TOLERANCE_KMH)))
            },
            onIncrement = {
                onSetting(settings.copy(overspeedToleranceKmh = (settings.overspeedToleranceKmh + TOLERANCE_STEP_KMH).coerceAtMost(MAX_TOLERANCE_KMH)))
            }
        )
    }
}

/** Route-planning defaults also editable from the Navigate screen. */
@Composable
private fun NavigationSection(
    settings: AppSettings,
    onSetting: (AppSettings) -> Unit,
    voiceOptions: List<String> = emptyList(),
    selectedVoice: String? = null,
    onSelectVoice: (String?) -> Unit = {},
    onTestVoice: () -> Unit = {}
) {
    Section(title = "Navigation") {
        SwitchRow("Avoid tolls", settings.avoidTolls) { onSetting(settings.copy(avoidTolls = it)) }
        SwitchRow("Avoid road closures", settings.avoidRoadClosures) {
            onSetting(settings.copy(avoidRoadClosures = it))
        }
        HintText("Routes around reported road closures that sit on your path, and re-routes automatically while navigating when a closure is detected on the active route.")
        SwitchRow("Lowest police/radar risk route", settings.showRiskRoute) {
            onSetting(settings.copy(showRiskRoute = it))
        }
        StepperRow(
            label = "Directions language",
            valueText = settings.directionsLanguage.label,
            canDecrement = true,
            canIncrement = true,
            onDecrement = {
                onSetting(settings.copy(directionsLanguage = settings.directionsLanguage.previous()))
            },
            onIncrement = {
                onSetting(settings.copy(directionsLanguage = settings.directionsLanguage.next()))
            }
        )
        HintText("Routing instructions (banner, steps, voice) are fetched in this language. The app UI stays English for now.")
        SwitchRow("Voice guidance (TTS)", settings.voiceGuidanceEnabled) {
            onSetting(settings.copy(voiceGuidanceEnabled = it))
        }
        if (settings.voiceGuidanceEnabled) {
            var voiceMenuOpen by remember { mutableStateOf(false) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voice",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = selectedVoice ?: "Automatic (highest-quality ${settings.directionsLanguage.label} voice)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box {
                    TextButton(
                        onClick = { voiceMenuOpen = true },
                        enabled = voiceOptions.isNotEmpty()
                    ) {
                        Text(if (voiceOptions.isEmpty()) "No voices" else "Choose")
                    }
                    DropdownMenu(expanded = voiceMenuOpen, onDismissRequest = { voiceMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Automatic (best voice)") },
                            onClick = { voiceMenuOpen = false; onSelectVoice(null) }
                        )
                        for (id in voiceOptions) {
                            DropdownMenuItem(
                                text = { Text(id) },
                                onClick = { voiceMenuOpen = false; onSelectVoice(id) }
                            )
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = onTestVoice,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Test voice")
            }
            HintText("Announces the manoeuvre about 450 m before it, again at 150 m, and at the turn. Uses the installed voice with the highest quality in the directions language (network voices win when they sound better; offline ones when equal).")
        }
        SwitchRow("Voice alerts (cameras & police)", settings.alertVoiceEnabled) {
            onSetting(settings.copy(alertVoiceEnabled = it))
        }
        if (settings.alertVoiceEnabled) {
            SwitchRow("Also announce outside navigation", settings.alertVoiceOutsideNavigation) {
                onSetting(settings.copy(alertVoiceOutsideNavigation = it))
            }
            HintText("Spoken once per alert, when it enters the Yellow proximity ring (Yellow distance in Alerts & beeps — currently ${settings.yellowDistanceMeters} m), with the speed limit of the camera's section when known.")
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Building blocks
// ---------------------------------------------------------------------------------------------

/**
 * Music: the "Now Playing" banner shown over the map whenever the track changes, with
 * previous / play-pause / next controls. Uses Android's media session, so it works with any music
 * app; the app must be allowed under Android's "Notification access" settings.
 */
@Composable
private fun MusicSection(
    settings: AppSettings,
    onSetting: (AppSettings) -> Unit,
    notificationAccessGranted: Boolean,
    onOpenNotificationAccess: () -> Unit
) {
    Section(title = "Now Playing") {
        SwitchRow("Show the Now Playing banner", settings.nowPlayingBanner) {
            onSetting(settings.copy(nowPlayingBanner = it))
        }
        HintText("When the track changes, a small banner shows the title and artist with play/pause, previous and next buttons. It reads Android's media session, so it works with any music app (YouTube Music, YT Music Morphe, Spotify…).")
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = if (notificationAccessGranted) {
                    "Notification access: granted"
                } else {
                    "Notification access: required"
                },
                fontSize = 12.sp,
                color = if (notificationAccessGranted) {
                    LevelColors.GREEN
                } else {
                    LevelColors.YELLOW
                },
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onOpenNotificationAccess,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (notificationAccessGranted) "Change" else "Allow")
            }
        }
        if (!notificationAccessGranted) {
            HintText("Android only lets an app see which track is playing once it is enabled under Notification access. Tap Allow and switch RadarWay on in the list.")
        }
    }
}


@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionCaption(title.uppercase())
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Column(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content
        )
    }
}

/** One-line SABRE status for the collapsed "SABRE plugins" header. */
private fun sabreSubtitle(status: SabreStatus, pluginCount: Int): String = when (status) {
    is SabreStatus.Ready -> "Connected · ${status.plugin.name}"
    is SabreStatus.Handshaking -> "Connecting…"
    is SabreStatus.Error -> "Not connected — open to see the error"
    SabreStatus.Idle -> if (pluginCount > 0) {
        "$pluginCount plugin${if (pluginCount == 1) "" else "s"} installed"
    } else {
        "No plugin connected"
    }
}

@Composable
private fun SectionCaption(text: String) {
    Text(
        text = text,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.1.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun HintText(text: String) {
    Text(
        text = text,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun SwitchRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RW.panelCorner)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun StepperRow(
    label: String,
    valueText: String,
    canDecrement: Boolean,
    canIncrement: Boolean,
    onDecrement: () -> Unit,
    onIncrement: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        RoundStepButton(
            icon = Icons.Filled.Remove,
            contentDescription = "Decrease $label",
            enabled = canDecrement,
            onClick = onDecrement
        )
        Spacer(Modifier.width(6.dp))
        RWChip(
            text = valueText,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
            emphasised = true
        )
        Spacer(Modifier.width(6.dp))
        RoundStepButton(
            icon = Icons.Filled.Add,
            contentDescription = "Increase $label",
            enabled = canIncrement,
            onClick = onIncrement
        )
    }
}

/** Small round −/+ button for a [StepperRow]. */
@Composable
private fun RoundStepButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    val fill = if (enabled) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    Surface(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = CircleShape,
        color = fill,
        contentColor = tint
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(18.dp),
                tint = tint
            )
        }
    }
}

/** Small circular glyph action (per-alert sound preview). */
@Composable
private fun SmallGlyphButton(
    glyph: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    Surface(
        modifier = modifier.size(size).clip(CircleShape).clickable(onClick = onClick),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    ) {
        Box(contentAlignment = Alignment.Center) {
            AppGlyph(
                name = glyph,
                modifier = Modifier.size(size * 0.5f),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                contentDescription = contentDescription
            )
        }
    }
}

/** Compact pill action ("Refresh plugins", "Start / connect"). */
@Composable
private fun PillActionButton(
    text: String,
    glyph: String?,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val container = if (filled) MaterialTheme.colorScheme.primary else Color.Transparent
    val contentColor = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary
    val border = if (filled) {
        null
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
    }
    Surface(
        modifier = modifier.height(40.dp).clip(RW.pillCorner).clickable(onClick = onClick),
        shape = RW.pillCorner,
        color = container,
        contentColor = contentColor,
        border = border
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (glyph != null) {
                AppGlyph(name = glyph, modifier = Modifier.size(15.dp), tint = contentColor)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Numeric threshold field for one proximity level.
 *
 * Only digits are accepted. An in-range value is committed on every change; a value above the next
 * level's threshold is clamped and committed; a value below the previous level's threshold stays
 * visible (flagged with [OutlinedTextField.isError]) while the user is typing and reverts to the
 * stored value on focus loss. The text is keyed on [value], so external changes always win.
 */
@Composable
private fun DistanceField(
    label: String,
    level: ProximityLevel,
    value: Int,
    minValue: Int,
    maxValue: Int,
    onCommit: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = LevelColors.color(level)
    var text by remember(value) { mutableStateOf(value.toString()) }
    val typed = text.toIntOrNull()
    val belowMin = typed != null && typed < minValue

    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it in '0'..'9' }.take(MAX_DISTANCE_DIGITS)
            if (digits.isEmpty()) {
                text = ""
                return@OutlinedTextField
            }
            val parsed = digits.toIntOrNull() ?: return@OutlinedTextField
            when {
                parsed > maxValue -> {
                    val clamped = if (maxValue >= minValue) maxValue else minValue
                    text = clamped.toString()
                    if (clamped != value) onCommit(clamped)
                }
                parsed < minValue -> text = parsed.toString()
                else -> {
                    text = parsed.toString()
                    if (parsed != value) onCommit(parsed)
                }
            }
        },
        modifier = modifier.onFocusChanged { focusState ->
            if (!focusState.isFocused && text.toIntOrNull() != value) {
                text = value.toString()
            }
        },
        label = { Text(label) },
        singleLine = true,
        isError = belowMin,
        shape = RW.chipCorner,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = MaterialTheme.colorScheme.onSurface,
            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
            focusedBorderColor = accent,
            unfocusedBorderColor = accent,
            focusedLabelColor = accent,
            unfocusedLabelColor = accent,
            cursorColor = accent
        )
    )
}

@Composable
private fun CategoryHeader(category: AlertCategory, count: Int) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SectionCaption(category.label.uppercase())
        Spacer(Modifier.width(8.dp))
        RWChip(
            text = "$count",
            container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

@Composable
private fun AlertBehaviorRow(
    type: AlertType,
    settings: AppSettings,
    onSetting: (AppSettings) -> Unit,
    onTestBeep: (AlertSound) -> Unit
) {
    var soundMenuOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f).padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = type.label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = type.code,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box {
                    Surface(
                        modifier = Modifier.clip(RW.chipCorner).clickable { soundMenuOpen = true },
                        shape = RW.chipCorner,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = settings.soundFor(type).label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "Choose sound for ${type.label}",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    DropdownMenu(expanded = soundMenuOpen, onDismissRequest = { soundMenuOpen = false }) {
                        AlertSound.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(option.label, style = MaterialTheme.typography.bodyLarge)
                                        Text(
                                            text = option.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                },
                                onClick = {
                                    soundMenuOpen = false
                                    onSetting(
                                        settings.copy(perAlertSound = settings.perAlertSound + (type.code to option))
                                    )
                                }
                            )
                        }
                    }
                }
                // Test button sits beside the picker (never on top of it).
                SmallGlyphButton(
                    glyph = "SOUND",
                    contentDescription = "Test sound for ${type.label}",
                    onClick = { onTestBeep(settings.soundFor(type)) },
                    size = 30.dp
                )
            }
        }
        Switch(
            checked = settings.isBeepEnabledFor(type),
            onCheckedChange = { enabled ->
                val updated = if (enabled) {
                    settings.perAlertBeep - type.code
                } else {
                    settings.perAlertBeep + (type.code to false)
                }
                onSetting(settings.copy(perAlertBeep = updated))
            }
        )
    }
}

@Composable
private fun RadioOptionRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    subtitle: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RW.panelCorner)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else Color.Transparent
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 6.dp)) {
            Text(label, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SabreStatusLine(sabreStatus: SabreStatus) {
    val (text, color) = when (sabreStatus) {
        SabreStatus.Idle -> "Not connected" to MaterialTheme.colorScheme.onSurfaceVariant
        is SabreStatus.Handshaking -> "Connecting…" to LevelColors.YELLOW
        is SabreStatus.Ready ->
            "Connected: ${sabreStatus.plugin.name} (${sabreStatus.plugin.packageName})" to LevelColors.GREEN
        is SabreStatus.Error -> "Error: ${sabreStatus.message}" to MaterialTheme.colorScheme.error
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            color = color,
            modifier = Modifier.weight(1f)
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Pure helpers
// ---------------------------------------------------------------------------------------------

/** Reportable alert types grouped by category, in enum order; empty categories are omitted. */
private fun reportableByCategory(): List<Pair<AlertCategory, List<AlertType>>> {
    val grouped = AlertType.reportableTypes.groupBy { it.category }
    return AlertCategory.entries.mapNotNull { category ->
        val types = grouped[category].orEmpty()
        if (types.isEmpty()) null else category to types
    }
}

/**
 * Toggles [tapped] in the enabled-source set. An empty stored set means "all sources enabled", so
 * the effective set starts from all of [allSources]; when the result covers every source it is
 * normalised back to an empty set.
 */
private fun toggledSources(
    current: Set<String>,
    allSources: List<String>,
    tapped: String
): Set<String> {
    val all = allSources.toSet()
    val effective = if (current.isEmpty()) all else current
    val updated = if (tapped in effective) effective - tapped else effective + tapped
    return if (updated == all) emptySet() else updated
}
