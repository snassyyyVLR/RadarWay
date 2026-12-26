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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
 * Top-level reporting group shown on the three-card landing view. Every [AlertCategory] belongs
 * to exactly one group, so every reportable [AlertType] is reachable from exactly one card.
 */
private data class ReportGroup(
    val title: String,
    val titleFr: String,
    val subtitle: String,
    val subtitleFr: String,
    val categories: Set<AlertCategory>,
    val accentCategory: AlertCategory,
    val iconType: AlertType
)

private val REPORT_GROUPS = listOf(
    ReportGroup(
        title = "Police",
        titleFr = "Police",
        subtitle = "Police visible · Police hiding",
        subtitleFr = "Police visible · Police cachée",
        categories = setOf(AlertCategory.POLICE),
        accentCategory = AlertCategory.POLICE,
        iconType = AlertType.POLICE_VISIBLE
    ),
    ReportGroup(
        title = "Accidents & hazards",
        titleFr = "Accidents et dangers",
        subtitle = "Accidents, potholes, weather, traffic…",
        subtitleFr = "Accidents, nids-de-poule, météo, trafic…",
        categories = setOf(
            AlertCategory.ACCIDENT,
            AlertCategory.ROAD_HAZARD,
            AlertCategory.WEATHER,
            AlertCategory.TRAFFIC,
            AlertCategory.OTHER
        ),
        accentCategory = AlertCategory.ACCIDENT,
        iconType = AlertType.ACCIDENT_MAJOR
    ),
    ReportGroup(
        title = "Cameras",
        titleFr = "Radars",
        subtitle = "Fixed speed camera · Mobile speed camera",
        subtitleFr = "Radar fixe · Radar mobile",
        categories = setOf(AlertCategory.CAMERA),
        accentCategory = AlertCategory.CAMERA,
        iconType = AlertType.FIXED_CAMERA
    )
)

/**
 * Quick reporter, Waze-style: three big category cards first, then a 2-column type grid for the
 * chosen category. Picking a type sends the report **immediately** — no confirmation dialog —
 * and an accepted report closes the screen to save the extra tap back to the map. "Opposite way"
 * and "Test (dry run)" are compact toggles at the top.
 */
@Composable
fun ReportScreen(
    location: DriverLocation?,
    activePlugin: PluginInfo?,
    sabreStatus: SabreStatus,
    onSendReport: (AlertType, Boolean, Boolean) -> Boolean,
    onBack: () -> Unit
) {
    val s = LocalUiStrings.current
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var opposite by remember { mutableStateOf(false) }
    var testMode by remember { mutableStateOf(false) }
    // null = landing view (3 category cards); otherwise the index of the open group in REPORT_GROUPS.
    var expandedGroup by remember { mutableStateOf<Int?>(null) }
    var sentCount by remember { mutableStateOf(0) }

    val connected = sabreStatus is SabreStatus.Ready && activePlugin != null
    val canReport = connected && location != null

    val groups = remember {
        // Legal edition: MOBILE_CAMERA reports are not offered at all.
        val reportable = AlertType.reportableTypes.filter { type ->
            !(com.radarway.app.BuildConfig.LEGAL_ZONES && type == AlertType.MOBILE_CAMERA)
        }
        REPORT_GROUPS.map { group -> group to reportable.filter { it.category in group.categories } }
    }

    fun report(type: AlertType) {
        val ok = onSendReport(type, opposite, testMode)
        if (ok) {
            sentCount++
            // Report accepted: leave the reporting UI right away so the map is back on screen.
            onBack()
        } else {
            scope.launch {
                val reason = when {
                    !connected -> s.t("No SABRE plugin connected", "Aucun plugin SABRE connecté")
                    location == null -> s.t("Waiting for GPS fix", "En attente du signal GPS")
                    else -> s.t("Report refused by the plugin", "Signalement refusé par le plugin")
                }
                snackbarHostState.showSnackbar(s.t("$reason — ${type.label} not sent", "$reason — ${type.label} non envoyé"))
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SignHeaderTile(
                        icon = Icons.Filled.Close,
                        contentDescription = s.t("Close", "Fermer"),
                        onClick = onBack
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = s.t("Quick report", "Signalement rapide"),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (sentCount > 0) {
                        Spacer(Modifier.width(10.dp))
                        RWChip(
                            text = s.t("$sentCount sent", "$sentCount envoyé" + if (sentCount > 1) "s" else ""),
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                            emphasised = true
                        )
                    }
                }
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
                            Surface(
                                modifier = Modifier.size(10.dp),
                                shape = CircleShape,
                                color = if (connected) LevelColors.GREEN else LevelColors.ORANGE,
                                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
                            ) {}
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    !connected -> s.t("No SABRE plugin connected — reports will be refused", "Aucun plugin SABRE connecté — les signalements seront refusés")
                                    location == null -> s.t("Connected to ${activePlugin?.name} · waiting for GPS", "Connecté à ${activePlugin?.name} · en attente du GPS")
                                    else -> "${activePlugin?.name} · " +
                                        String.format(Locale.ROOT, "%.5f, %.5f", location.lat, location.lon)
                                },
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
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
                        ToggleTag(
                            label = s.t("Opposite way", "Sens opposé"),
                            selected = opposite,
                            onClick = { opposite = !opposite }
                        )
                        ToggleTag(
                            label = s.t("Test (dry run)", "Test (à blanc)"),
                            selected = testMode,
                            onClick = { testMode = !testMode },
                            selectedContainer = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedContent = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }

                val openGroup = expandedGroup?.let { index -> groups.getOrNull(index) }
                if (openGroup == null) {
                    // Landing view: three category cards only.
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        RWSectionLabel(
                            text = s.t("WHAT DO YOU WANT TO REPORT?", "QUE VOULEZ-VOUS SIGNALER ?"),
                            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 2.dp)
                        )
                    }
                    groups.forEachIndexed { index, (group, _) ->
                        item(
                            key = "category_${group.title}",
                            span = { GridItemSpan(maxLineSpan) }
                        ) {
                            CategoryCard(
                                group = group,
                                onClick = { expandedGroup = index }
                            )
                        }
                    }
                } else {
                    val (group, groupTypes) = openGroup
                    // Back to the three category cards.
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SignButton(
                                text = s.t("Categories", "Catégories"),
                                onClick = { expandedGroup = null },
                                icon = Icons.AutoMirrored.Filled.ArrowBack,
                                height = 34.dp,
                                fontSize = 11,
                                horizontalPadding = 10.dp
                            )
                            Spacer(Modifier.weight(1f))
                            RWSectionLabel(
                                text = s.t(group.title, group.titleFr).uppercase(),
                                modifier = Modifier.padding(end = 4.dp)
                            )
                        }
                    }
                    // Report buttons: one tap sends and closes the screen on success.
                    items(groupTypes, key = { it.code }) { type ->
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

/** Big category card: square tinted ink-outlined icon tile, title + example types, trailing chevron. */
@Composable
private fun CategoryCard(
    group: ReportGroup,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val accent = categoryAccent(group.accentCategory)
    GlassPanel(
        modifier = modifier.fillMaxWidth().height(80.dp),
        corner = RW.cardCorner,
        onClick = onClick,
        padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SignTile(size = 44.dp, container = accent.copy(alpha = 0.18f), contentColor = accent) {
                IncidentIcon(
                    type = group.iconType,
                    modifier = Modifier.size(24.dp),
                    tint = accent
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.t(group.title, group.titleFr).uppercase(),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = s.t(group.subtitle, group.subtitleFr),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/** Sign toggle tag ("Opposite way", "Test (dry run)"): selected plate or white ink-bordered plate. */
@Composable
private fun ToggleTag(
    label: String,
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
            modifier = Modifier
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = content,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = label.uppercase(),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ReportButton(type: AlertType, enabled: Boolean, onClick: () -> Unit) {
    val accent = categoryAccent(type.category)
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
            SignTile(
                size = 36.dp,
                container = accent.copy(alpha = if (enabled) 0.18f else 0.08f),
                contentColor = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant
            ) {
                IncidentIcon(
                    type = type,
                    modifier = Modifier.size(20.dp),
                    tint = if (enabled) accent else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = type.label.uppercase(),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.3.sp,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Category accent from the Signage palette (sign blue / red / orange / muted), never a hard-coded hex. */
@Composable
private fun categoryAccent(category: AlertCategory): Color = when (category) {
    AlertCategory.POLICE -> MaterialTheme.colorScheme.primary
    AlertCategory.CAMERA -> MaterialTheme.colorScheme.error
    AlertCategory.ACCIDENT -> MaterialTheme.colorScheme.error
    AlertCategory.ROAD_HAZARD -> LevelColors.ORANGE
    AlertCategory.WEATHER -> MaterialTheme.colorScheme.primary
    AlertCategory.TRAFFIC -> LevelColors.ORANGE
    AlertCategory.OTHER -> MaterialTheme.colorScheme.onSurfaceVariant
}

// ---------------------------------------------------------------------------------------------
// Signage building blocks local to the report screen (the shared ones live in ui/Design.kt).
// ---------------------------------------------------------------------------------------------

/** Square ink-outlined sign tile used for the header close action. */
@Composable
private fun SignHeaderTile(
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

/** Small square icon tile (thin ink outline, tinted plate) — sign plates are never circles. */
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

/** Outline sign-plate button: white plate, 2 dp ink border, hard ink shadow, uppercase Black label. */
@Composable
private fun SignButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    height: Dp = 40.dp,
    fontSize: Int = 11,
    horizontalPadding: Dp = 12.dp
) {
    val shape = RW.pillCorner
    val ink = MaterialTheme.colorScheme.outline
    val fill = if (enabled) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHighest
    val tint = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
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
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        tint = tint
                    )
                    Spacer(Modifier.width(5.dp))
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
