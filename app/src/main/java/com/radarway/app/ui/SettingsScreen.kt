package com.radarway.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertSound
import com.radarway.app.core.AlertType
import com.radarway.app.core.AppSettings
import com.radarway.app.core.CarEnergy
import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverProfileStats
import com.radarway.app.core.FuelType
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.VehicleProfile
import com.radarway.app.core.VehicleType
import com.radarway.app.data.FUEL_LONG_TRIP_MAX_HOURS
import com.radarway.app.data.FUEL_LONG_TRIP_MIN_HOURS
import com.radarway.app.data.PoiIndexDownloadState
import com.radarway.app.data.UpdateDownloadState
import com.radarway.app.data.UpdateInfo
import com.radarway.app.nav.PoiIndexStatus
import com.radarway.app.sabre.InstalledPlugin
import com.radarway.app.sabre.PluginInfo
import com.radarway.app.sabre.SabreStatus
import java.util.Locale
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
 * [onSelectPlugin] or [onRefreshPlugins]. Driver Score profiles, the current driver and their
 * statistics are passed in separately; changes go through the `on*Driver*` callbacks and
 * [onOpenLeaderboard]. The only local state is the text being edited in the proximity distance
 * fields, keyed on the incoming setting so external changes always win, and which category cards
 * are expanded.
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
    onOpenNotificationAccess: () -> Unit = {},
    poiIndexStatus: PoiIndexStatus = PoiIndexStatus(),
    poiIndexDownload: PoiIndexDownloadState = PoiIndexDownloadState.Idle,
    onDownloadPoiIndex: () -> Unit = {},
    onDeletePoiIndex: () -> Unit = {},
    driverProfiles: List<DriverProfile> = emptyList(),
    currentDriverId: String? = null,
    driverStats: List<DriverProfileStats> = emptyList(),
    onAddDriverProfile: (String, Int) -> Unit = { _, _ -> },
    onRenameDriverProfile: (String, String) -> Unit = { _, _ -> },
    onDeleteDriverProfile: (String) -> Unit = {},
    onSetCurrentDriver: (String?) -> Unit = {},
    onOpenLeaderboard: () -> Unit = {}
) {
    val alertsByCategory = remember { reportableByCategory() }
    val expanded = remember {
        mutableStateMapOf(
            "alerts" to false,
            "driving" to false,
            "drivingScore" to false,
            "fuel" to false,
            "myCar" to false,
            "vehicle" to false,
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .statusBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BackPlateButton(onClick = onBack)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "Settings",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        ) { innerPadding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Each category is one collapsible sign plate: header row + expanded body.
                item(key = "alerts") {
                    SettingsCategoryCard(
                        title = "Alerts & beeps",
                        subtitle = "Beeper, levels, test beep",
                        glyph = "BELL",
                        expanded = expanded["alerts"] == true,
                        onToggle = { toggle("alerts") },
                        container = MaterialTheme.colorScheme.primaryContainer,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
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
                        onToggle = { toggle("driving") },
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    ) {
                        DrivingSection(settings, onSetting)
                    }
                }

                item(key = "drivingScore") {
                    SettingsCategoryCard(
                        title = "Driving Score",
                        subtitle = "Profiles, trip grades, comparison",
                        glyph = "TROPHY",
                        expanded = expanded["drivingScore"] == true,
                        onToggle = { toggle("drivingScore") },
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    ) {
                        DrivingScoreSection(
                            enabled = settings.driverScoreEnabled,
                            onEnabledChange = { onSetting(settings.copy(driverScoreEnabled = it)) },
                            profiles = driverProfiles,
                            currentProfileId = currentDriverId,
                            stats = driverStats,
                            onAddProfile = onAddDriverProfile,
                            onRenameProfile = onRenameDriverProfile,
                            onDeleteProfile = onDeleteDriverProfile,
                            onSelectCurrent = onSetCurrentDriver,
                            onOpenLeaderboard = onOpenLeaderboard
                        )
                    }
                }

                item(key = "fuel") {
                    SettingsCategoryCard(
                        title = "Fuel prices",
                        subtitle = "Fuel types, map prices, long trips",
                        glyph = "FUEL",
                        expanded = expanded["fuel"] == true,
                        onToggle = { toggle("fuel") },
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        FuelPriceSection(settings, onSetting)
                    }
                }

                item(key = "myCar") {
                    SettingsCategoryCard(
                        title = "My Car",
                        subtitle = "Primary fuel",
                        glyph = "CAR",
                        expanded = expanded["myCar"] == true,
                        onToggle = { toggle("myCar") },
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
                    ) {
                        MyCarSection(settings, onSetting)
                    }
                }

                item(key = "vehicle") {
                    SettingsCategoryCard(
                        title = "Vehicle",
                        subtitle = "Truck & bus routing profile",
                        glyph = "TRUCK",
                        expanded = expanded["vehicle"] == true,
                        onToggle = { toggle("vehicle") },
                        container = MaterialTheme.colorScheme.primaryContainer,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    ) {
                        VehicleSection(settings, onSetting)
                    }
                }

                item(key = "nav") {
                    SettingsCategoryCard(
                        title = "Navigation",
                        subtitle = "Tolls, risk route, language, voice",
                        glyph = "ROUTE",
                        expanded = expanded["nav"] == true,
                        onToggle = { toggle("nav") },
                        container = MaterialTheme.colorScheme.primaryContainer,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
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
                        onToggle = { toggle("music") },
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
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
                        onToggle = { toggle("location") },
                        container = MaterialTheme.colorScheme.errorContainer,
                        tint = MaterialTheme.colorScheme.onErrorContainer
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
                        onToggle = { toggle("map") },
                        container = MaterialTheme.colorScheme.primaryContainer,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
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
                        onToggle = { toggle("sabre") },
                        container = MaterialTheme.colorScheme.primaryContainer,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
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
                        onToggle = { toggle("perAlert") },
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer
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
                        onToggle = { toggle("about") },
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    ) {
                        AboutSection(
                            appVersion, datasetLabel, datasetLastUpdate,
                            updateStatus, updateChecking, onCheckUpdate,
                            updateToken, onUpdateTokenChange,
                            updateInfo, updateDownload, onDownloadUpdate, onInstallUpdate,
                            offlinePoiIndexEnabled = settings.offlinePoiIndexEnabled,
                            onOfflinePoiIndexEnabledChange = { onSetting(settings.copy(offlinePoiIndexEnabled = it)) },
                            poiIndexStatus = poiIndexStatus,
                            poiIndexDownload = poiIndexDownload,
                            onDownloadPoiIndex = onDownloadPoiIndex,
                            onDeletePoiIndex = onDeletePoiIndex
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

/** Collapsible category card: header row with glyph tile + chevron, body inside the same plate. */
@Composable
private fun SettingsCategoryCard(
    title: String,
    subtitle: String,
    glyph: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    container: Color = MaterialTheme.colorScheme.primaryContainer,
    tint: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    val ink = MaterialTheme.colorScheme.outline
    GlassPanel(modifier = Modifier.fillMaxWidth(), corner = RW.cardCorner) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SignIconTile(glyph = glyph, container = container, tint = tint)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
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
                modifier = Modifier.size(22.dp).rotate(chevronRotation),
                tint = ink.copy(alpha = 0.55f)
            )
        }
        if (expanded) {
            HorizontalDivider(thickness = 1.5.dp, color = MaterialTheme.colorScheme.surfaceVariant)
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content
            )
        }
    }
}

/** 36 dp square sign tile: pale container fill, 1.5 dp ink border, centred glyph. */
@Composable
private fun SignIconTile(
    glyph: String,
    container: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(container)
            .border(1.5.dp, MaterialTheme.colorScheme.outline, shape),
        contentAlignment = Alignment.Center
    ) {
        AppGlyph(
            name = glyph,
            modifier = Modifier.size(size * 0.5f),
            tint = tint
        )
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
    onInstallUpdate: () -> Unit = {},
    offlinePoiIndexEnabled: Boolean = true,
    onOfflinePoiIndexEnabledChange: (Boolean) -> Unit = {},
    poiIndexStatus: PoiIndexStatus = PoiIndexStatus(),
    poiIndexDownload: PoiIndexDownloadState = PoiIndexDownloadState.Idle,
    onDownloadPoiIndex: () -> Unit = {},
    onDeletePoiIndex: () -> Unit = {}
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SectionCaption("Version")
            Text(
                text = "RadarWay $appVersion",
                fontSize = 20.sp,
                fontWeight = FontWeight.Black,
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
                PlateActionButton(
                    text = if (updateChecking) "Checking…" else "Check for updates",
                    glyph = null,
                    filled = true,
                    enabled = !updateChecking,
                    onClick = onCheckUpdate,
                    height = 40.dp
                )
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
                                modifier = Modifier.fillMaxWidth().height(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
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
                        ready != null -> PlateActionButton(
                            text = "Install v${ready.version}",
                            glyph = "CHECK",
                            filled = true,
                            onClick = onInstallUpdate,
                            height = 40.dp
                        )
                        else -> PlateActionButton(
                            text = if (failed != null) "Retry download v${updateInfo.version}"
                            else "Download & install v${updateInfo.version}",
                            glyph = null,
                            filled = true,
                            onClick = onDownloadUpdate,
                            height = 40.dp
                        )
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
            SignTextField(
                value = updateToken.orEmpty(),
                onValueChange = { onUpdateTokenChange(it) },
                label = "Update token override (optional)",
                modifier = Modifier.fillMaxWidth(),
                placeholder = "github_pat_…",
                visualTransformation = PasswordVisualTransformation(),
                textStyle = TextStyle(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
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
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionCaption("Offline places index")
            SwitchRow("Use the offline index", offlinePoiIndexEnabled, onOfflinePoiIndexEnabledChange)
            Text(
                text = if (poiIndexStatus.available) {
                    "Installed · data ${poiIndexStatus.dataDate ?: "date unknown"} · " +
                        "${poiIndexStatus.poiCount} places"
                } else {
                    "Not installed — category searches use the online fallback"
                },
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val poiDownloading = poiIndexDownload as? PoiIndexDownloadState.Downloading
            val poiFailed = poiIndexDownload as? PoiIndexDownloadState.Failed
            when {
                poiDownloading != null -> {
                    val fraction = poiDownloading.fraction
                    LinearProgressIndicator(
                        progress = { if (fraction >= 0f) fraction else 0f },
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                    Text(
                        text = if (fraction >= 0f) {
                            "Downloading the index… ${(fraction * 100).roundToInt()}%"
                        } else {
                            "Downloading the index…"
                        },
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                poiIndexDownload is PoiIndexDownloadState.Installing -> Text(
                    text = "Installing the index…",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                else -> Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    PlateActionButton(
                        text = if (poiIndexStatus.available) "Update index" else "Download index",
                        glyph = null,
                        filled = true,
                        onClick = onDownloadPoiIndex,
                        height = 40.dp
                    )
                    if (poiIndexStatus.available) {
                        PlateActionButton(
                            text = "Delete index",
                            glyph = null,
                            filled = false,
                            onClick = onDeletePoiIndex,
                            height = 40.dp
                        )
                    }
                }
            }
            if (poiFailed != null && poiDownloading == null) {
                Text(
                    text = "Index download failed: ${poiFailed.message}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Text(
                text = "Category searches (\"station service\", \"pharmacie\"…) are answered from " +
                    "this local OpenStreetMap extract without a network call; place names and " +
                    "addresses still use the online geocoder.",
                fontSize = 11.sp,
                lineHeight = 15.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = datasetLabel.ifBlank { "No radar dataset" },
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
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
        PlateActionButton(
            text = "Test beep",
            glyph = "BELL",
            filled = false,
            onClick = { onTestBeep(AlertSound.CLASSIC_BEEP) },
            height = 38.dp
        )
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
            PlateActionButton(
                text = "Refresh plugins",
                glyph = "REFRESH",
                filled = false,
                onClick = onRefreshPlugins,
                modifier = Modifier.weight(1f),
                height = 42.dp
            )
            PlateActionButton(
                text = "Start / connect",
                glyph = "SIREN",
                filled = true,
                onClick = onConnectPlugin,
                modifier = Modifier.weight(1f),
                height = 42.dp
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
                    SignChip(
                        text = source,
                        selected = settings.isSabreSourceEnabled(source),
                        onClick = {
                            val updated = toggledSources(
                                settings.sabreEnabledSources,
                                activePlugin.supportedSources,
                                source
                            )
                            onSetting(settings.copy(sabreEnabledSources = updated))
                        }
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
        SwitchRow("Beep radars & police only near the speed limit", settings.cameraBeepOnlyWhenSpeeding) {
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

/** Fuel types, map price labels and the along-route station list threshold. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FuelPriceSection(settings: AppSettings, onSetting: (AppSettings) -> Unit) {
    Section(title = "Fuel types") {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FuelType.entries.forEach { fuel ->
                val enabled = fuel.code in settings.fuelTypesEnabled
                SignChip(
                    text = fuel.label,
                    selected = enabled,
                    onClick = {
                        val next = if (enabled) {
                            settings.fuelTypesEnabled - fuel.code
                        } else {
                            settings.fuelTypesEnabled + fuel.code
                        }
                        onSetting(settings.copy(fuelTypesEnabled = next))
                    }
                )
            }
        }
    }
    Section(title = "Map") {
        SwitchRow("Prices on the map", settings.fuelPriceOnMap) {
            onSetting(settings.copy(fuelPriceOnMap = it))
        }
    }
    Section(title = "Long trips") {
        StepperRow(
            label = "Along-route stations from",
            valueText = "${settings.fuelLongTripHours} h",
            canDecrement = settings.fuelLongTripHours > FUEL_LONG_TRIP_MIN_HOURS,
            canIncrement = settings.fuelLongTripHours < FUEL_LONG_TRIP_MAX_HOURS,
            onDecrement = {
                onSetting(
                    settings.copy(
                        fuelLongTripHours = (settings.fuelLongTripHours - 1)
                            .coerceAtLeast(FUEL_LONG_TRIP_MIN_HOURS)
                    )
                )
            },
            onIncrement = {
                onSetting(
                    settings.copy(
                        fuelLongTripHours = (settings.fuelLongTripHours + 1)
                            .coerceAtMost(FUEL_LONG_TRIP_MAX_HOURS)
                    )
                )
            }
        )
    }
}

/** Car energy: its primary fuel is listed first in the pre-trip fuel popup. */
@Composable
private fun MyCarSection(settings: AppSettings, onSetting: (AppSettings) -> Unit) {
    val selected = CarEnergy.fromCode(settings.carEnergy)
    Section(title = "Energy") {
        CarEnergy.entries.forEach { energy ->
            RadioOptionRow(
                label = energy.label,
                selected = energy == selected,
                onClick = { onSetting(settings.copy(carEnergy = energy.code)) }
            )
        }
    }
}

/**
 * Routing profile: vehicle type, then the truck dimensions and hazmat flag for the types whose
 * costing (truck) actually takes them: van and truck. Choosing a type applies its preset.
 */
@Composable
private fun VehicleSection(settings: AppSettings, onSetting: (AppSettings) -> Unit) {
    val current = VehicleType.fromCode(settings.vehicleType)
    Section(title = "Vehicle type") {
        VehicleType.entries.forEach { type ->
            RadioOptionRow(
                label = type.label,
                selected = current == type,
                onClick = {
                    if (type != current) {
                        val preset = VehicleProfile.preset(type)
                        onSetting(
                            settings.copy(
                                vehicleType = type.code,
                                vehicleHeightM = preset.heightM,
                                vehicleWidthM = preset.widthM,
                                vehicleLengthM = preset.lengthM,
                                vehicleWeightT = preset.weightT,
                                vehicleAxleLoadT = preset.axleLoadT,
                                vehicleAxleCount = preset.axleCount,
                                vehicleHazmat = if (type == VehicleType.VAN || type == VehicleType.TRUCK) {
                                    settings.vehicleHazmat
                                } else {
                                    false
                                }
                            )
                        )
                    }
                }
            )
        }
    }
    if (current == VehicleType.VAN || current == VehicleType.TRUCK) {
        Section(title = "Dimensions") {
            VehicleDimensionRow(
                label = "Height",
                value = settings.vehicleHeightM,
                step = VehicleProfile.HEIGHT_STEP_M,
                min = VehicleProfile.MIN_HEIGHT_M,
                max = VehicleProfile.MAX_HEIGHT_M,
                format = "%.1f m",
                onValueChange = { onSetting(settings.copy(vehicleHeightM = it)) }
            )
            VehicleDimensionRow(
                label = "Width",
                value = settings.vehicleWidthM,
                step = VehicleProfile.WIDTH_STEP_M,
                min = VehicleProfile.MIN_WIDTH_M,
                max = VehicleProfile.MAX_WIDTH_M,
                format = "%.2f m",
                onValueChange = { onSetting(settings.copy(vehicleWidthM = it)) }
            )
            VehicleDimensionRow(
                label = "Length",
                value = settings.vehicleLengthM,
                step = VehicleProfile.LENGTH_STEP_M,
                min = VehicleProfile.MIN_LENGTH_M,
                max = VehicleProfile.MAX_LENGTH_M,
                format = "%.1f m",
                onValueChange = { onSetting(settings.copy(vehicleLengthM = it)) }
            )
            VehicleDimensionRow(
                label = "Weight",
                value = settings.vehicleWeightT,
                step = VehicleProfile.WEIGHT_STEP_T,
                min = VehicleProfile.MIN_WEIGHT_T,
                max = VehicleProfile.MAX_WEIGHT_T,
                format = "%.1f t",
                onValueChange = { onSetting(settings.copy(vehicleWeightT = it)) }
            )
            VehicleDimensionRow(
                label = "Axle load",
                value = settings.vehicleAxleLoadT,
                step = VehicleProfile.AXLE_LOAD_STEP_T,
                min = VehicleProfile.MIN_AXLE_LOAD_T,
                max = VehicleProfile.MAX_AXLE_LOAD_T,
                format = "%.1f t",
                onValueChange = { onSetting(settings.copy(vehicleAxleLoadT = it)) }
            )
            StepperRow(
                label = "Axles",
                valueText = "${settings.vehicleAxleCount}",
                canDecrement = settings.vehicleAxleCount > VehicleProfile.MIN_AXLE_COUNT,
                canIncrement = settings.vehicleAxleCount < VehicleProfile.MAX_AXLE_COUNT,
                onDecrement = {
                    onSetting(
                        settings.copy(
                            vehicleAxleCount = (settings.vehicleAxleCount - 1)
                                .coerceIn(VehicleProfile.MIN_AXLE_COUNT, VehicleProfile.MAX_AXLE_COUNT)
                        )
                    )
                },
                onIncrement = {
                    onSetting(
                        settings.copy(
                            vehicleAxleCount = (settings.vehicleAxleCount + 1)
                                .coerceIn(VehicleProfile.MIN_AXLE_COUNT, VehicleProfile.MAX_AXLE_COUNT)
                        )
                    )
                }
            )
        }
        Section(title = "Load") {
            SwitchRow("Hazmat", settings.vehicleHazmat) {
                onSetting(settings.copy(vehicleHazmat = it))
            }
        }
    }
}

/** [StepperRow] for a stepped double setting: snaps onto the step grid and stays in bounds. */
@Composable
private fun VehicleDimensionRow(
    label: String,
    value: Double,
    step: Double,
    min: Double,
    max: Double,
    format: String,
    onValueChange: (Double) -> Unit
) {
    val stepBy: (Double) -> Unit = { delta ->
        if (value.isFinite()) {
            val next = VehicleProfile.snap(value + delta, step).coerceIn(min, max)
            if (next.isFinite()) onValueChange(next)
        }
    }
    StepperRow(
        label = label,
        valueText = String.format(Locale.ROOT, format, value),
        canDecrement = value > min + 1e-9,
        canIncrement = value < max - 1e-9,
        onDecrement = { stepBy(-step) },
        onIncrement = { stepBy(step) }
    )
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
        SwitchRow("Traffic-aware routing", settings.trafficAwareRouting) {
            onSetting(settings.copy(trafficAwareRouting = it))
        }
        HintText("Sends the departure time with every route request so ETA and route choice follow the time of day — live / predicted traffic is used whenever the routing data has it. Off = plain free-flow estimates.")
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
                        fontWeight = FontWeight.Medium,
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
                    PlateActionButton(
                        text = if (voiceOptions.isEmpty()) "No voices" else "Choose",
                        glyph = null,
                        filled = false,
                        enabled = voiceOptions.isNotEmpty(),
                        onClick = { voiceMenuOpen = true },
                        height = 36.dp
                    )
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
            PlateActionButton(
                text = "Test voice",
                glyph = "SOUND",
                filled = false,
                onClick = onTestVoice,
                height = 38.dp
            )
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
            PlateActionButton(
                text = if (notificationAccessGranted) "Change" else "Allow",
                glyph = null,
                filled = !notificationAccessGranted,
                onClick = onOpenNotificationAccess,
                height = 36.dp
            )
        }
        if (!notificationAccessGranted) {
            HintText("Android only lets an app see which track is playing once it is enabled under Notification access. Tap Allow and switch RadarWay on in the list.")
        }
    }
}


@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RWSectionLabel(title.uppercase())
        HorizontalDivider(thickness = 1.5.dp, color = MaterialTheme.colorScheme.surfaceVariant)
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
    RWSectionLabel(text)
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
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 12.dp)
        )
        SignSwitch(checked = checked, onCheckedChange = null)
    }
}

/** Signage toggle: 44x26 ink-bordered track, sign blue + white knob when on, pale neutral + ink knob when off. */
@Composable
private fun SignSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val ink = MaterialTheme.colorScheme.outline
    val trackShape = RoundedCornerShape(13.dp)
    val track = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer
    val knob = if (checked) MaterialTheme.colorScheme.onPrimary else ink
    Row(
        modifier = modifier
            .size(width = 44.dp, height = 26.dp)
            .clip(trackShape)
            .background(track)
            .border(2.dp, ink, trackShape)
            .then(
                if (onCheckedChange != null) {
                    Modifier.toggleable(
                        value = checked,
                        enabled = enabled,
                        role = Role.Switch,
                        onValueChange = onCheckedChange
                    )
                } else {
                    Modifier
                }
            )
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (checked) Arrangement.End else Arrangement.Start
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(knob)
                .border(1.5.dp, ink, CircleShape)
        )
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
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = 8.dp)
        )
        StepPlateButton(
            icon = Icons.Filled.Remove,
            contentDescription = "Decrease $label",
            enabled = canDecrement,
            onClick = onDecrement
        )
        Spacer(Modifier.width(8.dp))
        RWChip(
            text = valueText,
            container = MaterialTheme.colorScheme.primaryContainer,
            content = MaterialTheme.colorScheme.onPrimaryContainer,
            emphasised = true
        )
        Spacer(Modifier.width(8.dp))
        StepPlateButton(
            icon = Icons.Filled.Add,
            contentDescription = "Increase $label",
            enabled = canIncrement,
            onClick = onIncrement
        )
    }
}

/** Square sign-plate −/+ button for a [StepperRow]: ink border, hard shadow, ink chevrons. */
@Composable
private fun StepPlateButton(
    icon: ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    }
    val fill = if (enabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainer
    val borderColor = if (enabled) ink else MaterialTheme.colorScheme.outlineVariant
    Box(modifier = Modifier.size(34.dp), propagateMinConstraints = true) {
        if (enabled) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(x = 2.dp, y = 2.dp)
                    .background(ink, shape)
            )
        }
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = tint,
            border = BorderStroke(2.dp, borderColor)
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
}

/** Small square glyph plate (per-alert sound preview). */
@Composable
private fun SmallGlyphButton(
    glyph: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp
) {
    val shape = RoundedCornerShape(8.dp)
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = modifier.size(size), propagateMinConstraints = true) {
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
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            border = BorderStroke(1.5.dp, ink)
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
}

/** Compact sign-plate action ("Refresh plugins", "Start / connect", "Check for updates"…). */
@Composable
private fun PlateActionButton(
    text: String,
    glyph: String?,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp? = null
) {
    val shape = RW.pillCorner
    val ink = MaterialTheme.colorScheme.outline
    val container = when {
        !enabled -> MaterialTheme.colorScheme.surfaceContainerHighest
        filled -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surface
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        filled -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val heightModifier = if (height != null) Modifier.height(height) else Modifier
    SignShadowBox(modifier = modifier.then(heightModifier), shape = shape, offset = 2.dp) {
        Surface(
            modifier = Modifier
                .clip(shape)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            shape = shape,
            color = container,
            contentColor = contentColor,
            border = BorderStroke(2.dp, if (enabled) ink else MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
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
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.3.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Square ink-outlined back plate tile used in the Settings header. */
@Composable
private fun BackPlateButton(onClick: () -> Unit) {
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
                    contentDescription = "Back",
                    modifier = Modifier.size(20.dp),
                    tint = ink
                )
            }
        }
    }
}

/** Selectable source chip: blue plate when on, white plate when off, ink border + hard shadow. */
@Composable
private fun SignChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RW.chipCorner
    val container = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface
    val content = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    SignShadowBox(shape = shape, offset = 2.dp) {
        Surface(
            modifier = Modifier
                .clip(shape)
                .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onClick() }),
            shape = shape,
            color = container,
            contentColor = content,
            border = RW.tagBorder
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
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
 * visible (flagged with [SignTextField]'s error border) while the user is typing and reverts to the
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

    SignTextField(
        value = text,
        onValueChange = { raw ->
            val digits = raw.filter { it in '0'..'9' }.take(MAX_DISTANCE_DIGITS)
            if (digits.isEmpty()) {
                text = ""
                return@SignTextField
            }
            val parsed = digits.toIntOrNull() ?: return@SignTextField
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
        label = label,
        modifier = modifier,
        labelColor = accent,
        isError = belowMin,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        fieldModifier = Modifier.onFocusChanged { focusState ->
            if (!focusState.isFocused && text.toIntOrNull() != value) {
                text = value.toString()
            }
        }
    )
}

/**
 * Signage text input: caption label above a white plate with a 2 dp ink border, 8 dp corners,
 * ink text and muted placeholder.
 */
@Composable
private fun SignTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    isError: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    textStyle: TextStyle = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Bold
    ),
    labelColor: Color? = null,
    fieldModifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(8.dp)
    val borderColor = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
    val resolvedLabelColor = labelColor ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    val resolvedTextStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface)
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.4.sp,
            color = resolvedLabelColor
        )
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier
                .fillMaxWidth()
                .clip(shape)
                .background(MaterialTheme.colorScheme.surface)
                .border(2.dp, borderColor, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            singleLine = true,
            textStyle = resolvedTextStyle,
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            visualTransformation = visualTransformation,
            keyboardOptions = keyboardOptions,
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder != null) {
                        Text(
                            text = placeholder,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    innerTextField()
                }
            }
        )
    }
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
                fontWeight = FontWeight.SemiBold,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box {
                    Surface(
                        modifier = Modifier.clip(RW.chipCorner).clickable { soundMenuOpen = true },
                        shape = RW.chipCorner,
                        color = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = RW.tagBorder
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = settings.soundFor(type).label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = "Choose sound for ${type.label}",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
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
        SignSwitch(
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
    val shape = RW.panelCorner
    val ink = MaterialTheme.colorScheme.outline
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
            )
            .then(if (selected) Modifier.border(1.5.dp, ink, shape) else Modifier)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = MaterialTheme.colorScheme.primary,
                unselectedColor = ink
            )
        )
        Column(Modifier.padding(start = 6.dp)) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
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
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(color)
                .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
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
