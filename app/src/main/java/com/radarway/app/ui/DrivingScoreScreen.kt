package com.radarway.app.ui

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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.DriverProfile
import com.radarway.app.core.DriverProfileColors
import com.radarway.app.core.DriverProfileStats
import com.radarway.app.core.DriverScoreGrade
import com.radarway.app.core.DriverScoreStats
import com.radarway.app.core.ScoredTrip
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Body of Settings › Driving Score: opt-in switch, driver profiles (add / rename / delete / pick
 * the current driver), the A/B comparison of all-time, weekly and monthly averages and the
 * leaderboard entry point. Rendered inside the Settings category card.
 */
@Composable
fun DrivingScoreSection(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    profiles: List<DriverProfile>,
    currentProfileId: String?,
    stats: List<DriverProfileStats>,
    onAddProfile: (name: String, colorArgb: Int) -> Unit,
    onRenameProfile: (id: String, name: String) -> Unit,
    onDeleteProfile: (id: String) -> Unit,
    onSelectCurrent: (id: String?) -> Unit,
    onOpenLeaderboard: () -> Unit
) {
    val s = LocalUiStrings.current
    var showAdd by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DriverProfile?>(null) }
    var deleteTarget by remember { mutableStateOf<DriverProfile?>(null) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        DriverScoreSwitchRow(s.t("Driver Score", "Score de conduite"), enabled, onEnabledChange)

        if (enabled) {
            if (profiles.isEmpty()) {
                Text(
                    text = s.t("No drivers yet", "Aucun conducteur"),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    profiles.forEach { profile ->
                        ProfileRow(
                            profile = profile,
                            isCurrent = profile.id == currentProfileId,
                            onSelect = { onSelectCurrent(profile.id) },
                            onRename = { renameTarget = profile },
                            onDelete = { deleteTarget = profile }
                        )
                    }
                }
            }

            RWPrimaryButton(
                text = s.t("Add driver", "Ajouter un conducteur"),
                glyph = "PLUS",
                onClick = { showAdd = true },
                height = 44.dp
            )

            if (profiles.isNotEmpty()) {
                HorizontalDivider(thickness = 1.5.dp, color = MaterialTheme.colorScheme.surfaceVariant)
                ProfileComparison(profiles, currentProfileId, stats)
            }

            RWPrimaryButton(
                text = s.t("Leaderboard", "Classement"),
                glyph = "TROPHY",
                onClick = onOpenLeaderboard,
                height = 44.dp
            )
        }
    }

    if (showAdd) {
        AddProfileDialog(
            onDismiss = { showAdd = false },
            onAdd = { name, color ->
                showAdd = false
                onAddProfile(name, color)
            }
        )
    }

    renameTarget?.let { target ->
        RenameProfileDialog(
            profile = target,
            onDismiss = { renameTarget = null },
            onRename = { name ->
                renameTarget = null
                onRenameProfile(target.id, name)
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(s.t("Delete ${target.name}?", "Supprimer ${target.name} ?"), fontWeight = FontWeight.Black) },
            text = { Text(s.t("Its trips are deleted too.", "Ses trajets sont également supprimés."), fontSize = 14.sp) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    onDeleteProfile(target.id)
                }) {
                    Text(s.t("Delete", "Supprimer"), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(s.t("Cancel", "Annuler")) }
            }
        )
    }
}

/** Separate full-screen leaderboard, opened from Settings › Driving Score. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LeaderboardScreen(
    profiles: List<DriverProfile>,
    stats: List<DriverProfileStats>,
    onBack: () -> Unit
) {
    val s = LocalUiStrings.current
    val ranked = DriverScoreStats.ranked(stats, profiles)
    val profileById = profiles.associateBy { it.id }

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
                    LeaderboardBackPlate(onClick = onBack)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = s.t("Leaderboard", "Classement"),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-0.5).sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        ) { innerPadding ->
            if (profiles.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.t("No drivers yet", "Aucun conducteur"),
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(innerPadding),
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(ranked, key = { _, stat -> stat.profileId }) { index, stat ->
                        val profile = profileById[stat.profileId] ?: return@itemsIndexed
                        LeaderboardRow(rank = index + 1, profile = profile, stat = stat)
                    }
                }
            }
        }
    }
}

/**
 * End-of-trip popup: the trip's grade and summary, with Keep, "Wasn't me" (reassign to another
 * profile or discard) actions.
 */
@Composable
fun TripReviewDialog(
    trip: ScoredTrip,
    profiles: List<DriverProfile>,
    onKeep: () -> Unit,
    onReassign: (String) -> Unit,
    onDiscard: () -> Unit
) {
    val s = LocalUiStrings.current
    var reassignView by remember(trip.id) { mutableStateOf(false) }
    val others = profiles.filter { it.id != trip.profileId }

    if (!reassignView) {
        AlertDialog(
            onDismissRequest = onKeep,
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = trip.grade.toString(),
                        fontSize = 48.sp,
                        fontWeight = FontWeight.Black,
                        color = gradeColor(trip.grade)
                    )
                    Text(
                        text = "${trip.score} / 100",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${formatKm(trip.distanceMeters)} · ${formatMinutes(trip.movingSeconds)}",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    val events = harshEventSummary(trip)
                    if (events.isNotEmpty()) {
                        Text(
                            text = events,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onKeep) {
                    Text(s.t("Keep", "Garder"), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { reassignView = true }) {
                    Text(s.t("Wasn't me", "Ce n'était pas moi"))
                }
            }
        )
    } else {
        AlertDialog(
            onDismissRequest = onKeep,
            text = {
                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (others.isEmpty()) {
                        Text(
                            text = s.t("No other drivers", "Aucun autre conducteur"),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        others.forEach { profile ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RW.panelCorner)
                                    .clickable(role = Role.Button) { onReassign(profile.id) }
                                    .padding(horizontal = 4.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ProfileDot(profile.colorArgb, size = 13.dp)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = s.t("Assign to ${profile.name}", "Attribuer à ${profile.name}"),
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDiscard) {
                    Text(s.t("Discard trip", "Supprimer le trajet"), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { reassignView = false }) {
                    Text(s.t("Back", "Retour"))
                }
            }
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Section internals
// ---------------------------------------------------------------------------------------------

@Composable
private fun DriverScoreSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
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
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = MaterialTheme.colorScheme.outline,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainer,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline
            )
        )
    }
}

@Composable
private fun ProfileRow(
    profile: DriverProfile,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val s = LocalUiStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RW.panelCorner)
            .selectable(selected = isCurrent, role = Role.RadioButton, onClick = onSelect)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ProfileDot(profile.colorArgb, size = 13.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            text = profile.name,
            fontSize = 14.sp,
            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (isCurrent) {
            RWChip(
                text = s.t("CURRENT", "ACTUEL"),
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
                emphasised = true
            )
            Spacer(Modifier.width(4.dp))
        }
        RowIconButton(
            icon = Icons.Filled.Edit,
            contentDescription = s.t("Rename ${profile.name}", "Renommer ${profile.name}"),
            onClick = onRename
        )
        RowIconButton(
            icon = Icons.Filled.Delete,
            contentDescription = s.t("Delete ${profile.name}", "Supprimer ${profile.name}"),
            onClick = onDelete,
            tint = MaterialTheme.colorScheme.error
        )
    }
}

@Composable
private fun RowIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(17.dp),
            tint = tint
        )
    }
}

@Composable
private fun ProfileDot(argb: Int, size: Dp = 13.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color(argb))
            .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
    )
}

@Composable
private fun ProfileComparison(
    profiles: List<DriverProfile>,
    currentProfileId: String?,
    stats: List<DriverProfileStats>
) {
    val s = LocalUiStrings.current
    var profileAId by remember { mutableStateOf<String?>(null) }
    var profileBId by remember { mutableStateOf<String?>(null) }
    val profileA = profiles.firstOrNull { it.id == profileAId }
        ?: profiles.firstOrNull { it.id == currentProfileId }
        ?: profiles.firstOrNull()
    val profileB = profiles.firstOrNull { it.id == profileBId }
        ?: profiles.firstOrNull { it.id != profileA?.id }
        ?: profileA
    val statsById = stats.associateBy { it.profileId }
    val statsA = profileA?.let { statsById[it.id] }
    val statsB = profileB?.let { statsById[it.id] }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (profileA != null) {
                ProfileDropdown(
                    label = s.t("Profile A", "Profil A"),
                    selected = profileA,
                    profiles = profiles,
                    modifier = Modifier.weight(1f),
                    onSelect = { id ->
                        profileAId = id
                        if (profileB?.id == id) {
                            profileBId = profiles.firstOrNull { it.id != id }?.id
                        }
                    }
                )
            }
            if (profileB != null) {
                ProfileDropdown(
                    label = s.t("Profile B", "Profil B"),
                    selected = profileB,
                    profiles = profiles,
                    modifier = Modifier.weight(1f),
                    onSelect = { profileBId = it }
                )
            }
        }
        ComparisonRow(s.t("All-time", "Depuis le début"), formatAverage(statsA?.allTimeAverage), formatAverage(statsB?.allTimeAverage))
        ComparisonRow(s.t("This week", "Cette semaine"), formatAverage(statsA?.weekAverage), formatAverage(statsB?.weekAverage))
        ComparisonRow(s.t("This month", "Ce mois"), formatAverage(statsA?.monthAverage), formatAverage(statsB?.monthAverage))
    }
}

@Composable
private fun ProfileDropdown(
    label: String,
    selected: DriverProfile,
    profiles: List<DriverProfile>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    var open by remember { mutableStateOf(false) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = 1.4.sp,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
        )
        Box {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RW.chipCorner)
                    .clickable(role = Role.Button) { open = true },
                shape = RW.chipCorner,
                color = MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = RW.tagBorder
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProfileDot(selected.colorArgb, size = 10.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = selected.name,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = s.t("Choose $label", "Choisir $label"),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)
                    )
                }
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                profiles.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ProfileDot(option.colorArgb, size = 11.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(option.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        },
                        onClick = {
                            open = false
                            onSelect(option.id)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ComparisonRow(label: String, valueA: String, valueB: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1.2f)
        )
        Text(
            text = valueA,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = valueB,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Profile dialogs
// ---------------------------------------------------------------------------------------------

@Composable
private fun AddProfileDialog(
    onDismiss: () -> Unit,
    onAdd: (name: String, colorArgb: Int) -> Unit
) {
    val s = LocalUiStrings.current
    var name by remember { mutableStateOf("") }
    var color by remember { mutableStateOf(DriverProfileColors.PALETTE.first()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.t("Add driver", "Ajouter un conducteur"), fontWeight = FontWeight.Black) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(s.t("Name", "Nom")) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DriverProfileColors.PALETTE.chunked(4).forEach { rowColors ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            rowColors.forEach { argb ->
                                PaletteSwatch(
                                    argb = argb,
                                    selected = argb == color,
                                    onClick = { color = argb }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAdd(name.trim(), color) },
                enabled = name.isNotBlank()
            ) {
                Text(s.t("Add", "Ajouter"), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.t("Cancel", "Annuler")) }
        }
    )
}

@Composable
private fun PaletteSwatch(argb: Int, selected: Boolean, onClick: () -> Unit) {
    val checkTint = if (argbLuminance(argb) > 0.5f) Color.Black else Color.White
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(argb))
                .border(
                    width = if (selected) 3.dp else 1.5.dp,
                    color = if (selected) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                AppGlyph(
                    name = "CHECK",
                    modifier = Modifier.size(14.dp),
                    tint = checkTint
                )
            }
        }
    }
}

@Composable
private fun RenameProfileDialog(
    profile: DriverProfile,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit
) {
    val s = LocalUiStrings.current
    var name by remember(profile.id) { mutableStateOf(profile.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.t("Rename driver", "Renommer le conducteur"), fontWeight = FontWeight.Black) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(s.t("Name", "Nom")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onRename(name.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text(s.t("Save", "Enregistrer"), fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.t("Cancel", "Annuler")) }
        }
    )
}

// ---------------------------------------------------------------------------------------------
// Leaderboard internals
// ---------------------------------------------------------------------------------------------

@Composable
private fun LeaderboardRow(rank: Int, profile: DriverProfile, stat: DriverProfileStats) {
    val s = LocalUiStrings.current
    val top = rank == 1
    val container = if (top) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surface
    val content = if (top) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurface
    val muted = if (top) content.copy(alpha = 0.72f) else MaterialTheme.colorScheme.onSurfaceVariant
    val average = stat.allTimeAverage
    val scoreText = if (average != null) {
        "${formatAverage(average)} · ${DriverScoreGrade.gradeFor(average.roundToInt().coerceIn(0, 100))}"
    } else {
        "—"
    }
    val tripsText = when {
        stat.tripCount <= 0 -> "—"
        stat.tripCount == 1 -> s.t("1 trip", "1 trajet")
        else -> s.t("${stat.tripCount} trips", "${stat.tripCount} trajets")
    }
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        corner = RW.panelCorner,
        color = container,
        contentColor = content,
        padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = rank.toString(),
                fontSize = 17.sp,
                fontWeight = FontWeight.Black,
                color = muted,
                modifier = Modifier.width(26.dp)
            )
            ProfileDot(profile.colorArgb, size = 13.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = profile.name,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = scoreText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Black,
                    color = content
                )
                Text(
                    text = tripsText,
                    fontSize = 11.sp,
                    color = muted
                )
            }
        }
    }
}

@Composable
private fun LeaderboardBackPlate(onClick: () -> Unit) {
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

// ---------------------------------------------------------------------------------------------
// Formatting helpers
// ---------------------------------------------------------------------------------------------

private fun formatAverage(value: Double?): String =
    value?.let { "%.1f".format(Locale.ROOT, it) } ?: "—"

private fun formatKm(distanceMeters: Double): String =
    "%.1f km".format(Locale.ROOT, distanceMeters / 1000.0)

private fun formatMinutes(movingSeconds: Double): String =
    "${(movingSeconds / 60.0).roundToInt()} min"

private fun harshEventSummary(trip: ScoredTrip): String {
    val parts = buildList {
        if (trip.harshAccelerations > 0) {
            add(countLabel(trip.harshAccelerations, "harsh acceleration", "harsh accelerations", "accélération brusque", "accélérations brusques"))
        }
        if (trip.harshBrakings > 0) {
            add(countLabel(trip.harshBrakings, "harsh brake", "harsh brakes", "freinage brusque", "freinages brusques"))
        }
        if (trip.harshCorners > 0) {
            add(countLabel(trip.harshCorners, "sharp turn", "sharp turns", "virage brusque", "virages brusques"))
        }
    }
    return parts.joinToString(" · ")
}

private fun countLabel(count: Int, singular: String, plural: String, singularFr: String, pluralFr: String): String =
    UiText.t("$count ${if (count == 1) singular else plural}", "$count ${if (count == 1) singularFr else pluralFr}")

/** Grade ink: S is its own gold top tier, then the green / yellow / orange / red bands. */
private fun gradeColor(grade: Char): Color = when (grade) {
    'S' -> Color(0xFFD4A017)
    'A', 'B' -> LevelColors.GREEN
    'C' -> LevelColors.YELLOW
    'D' -> LevelColors.ORANGE
    else -> LevelColors.RED
}
