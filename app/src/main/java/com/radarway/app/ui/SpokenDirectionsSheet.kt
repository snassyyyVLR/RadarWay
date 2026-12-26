package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.VoiceMode

/**
 * "Spoken directions" sign plate panel (UI candidate C): the four verbosity modes
 * ([VoiceMode.NORMAL], [VoiceMode.LESS_CHATTY], [VoiceMode.ONLY_ALERTS], [VoiceMode.OFF]) as ink
 * bordered plates (the selected one is a sign-blue plate), then the "CURRENT VOICE" section label
 * and the current TTS voice plate that expands inline into the list of available voices.
 *
 * Self-contained and stateless apart from the inline voice-list expand state: the caller places it
 * inside its own overlay container (e.g. a scrim [Box] aligned to the bottom) and owns dismiss /
 * persistence. No ModalBottomSheet, no experimental APIs.
 *
 * @param mode currently selected spoken-directions mode.
 * @param voiceName chosen TTS voice id, or null for the automatic best voice.
 * @param voiceOptions selectable TTS voice ids (raw `android.speech.tts.Voice.name` strings).
 * @param onModeSelect called with the mode of the tapped option row.
 * @param onVoiceSelect called with the chosen voice id, or null for "Automatic (best voice)".
 * @param onDismiss called by the close button in the header (the caller's scrim handles tap-outside).
 */
@Composable
fun SpokenDirectionsPanel(
    mode: VoiceMode,
    voiceName: String?,
    voiceOptions: List<String>,
    onModeSelect: (VoiceMode) -> Unit,
    onVoiceSelect: (String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    var voiceListExpanded by remember { mutableStateOf(false) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
    ) {
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            corner = RW.cardCorner,
            padding = PaddingValues(bottom = 16.dp)
        ) {
            // Header: uppercase black title + close button.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = s.t("Spoken directions", "Directions vocales").uppercase(),
                    modifier = Modifier.weight(1f),
                    color = scheme.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = s.t("Close", "Fermer"),
                        tint = scheme.outline
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Four selectable mode plates.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (option in VoiceMode.entries) {
                    ModeOptionRow(
                        mode = option,
                        selected = option == mode,
                        onClick = { onModeSelect(option) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // "CURRENT VOICE" section label.
            RWSectionLabel(
                text = s.t("CURRENT VOICE", "VOIX ACTUELLE"),
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            Spacer(Modifier.height(8.dp))

            // Current voice plate — taps toggle the inline voice list.
            CurrentVoiceRow(
                label = voiceName ?: s.t("Automatic (best voice)", "Automatique (meilleure voix)"),
                expanded = voiceListExpanded,
                onClick = { voiceListExpanded = !voiceListExpanded },
                modifier = Modifier.padding(horizontal = 16.dp)
            )

            // Inline voice list (shown when the current-voice plate is tapped).
            if (voiceListExpanded) {
                Spacer(Modifier.height(8.dp))
                VoiceListPlate(
                    voiceName = voiceName,
                    voiceOptions = voiceOptions,
                    onPick = { id ->
                        onVoiceSelect(id)
                        voiceListExpanded = false
                    },
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        }
    }
}

/** One selectable spoken-directions mode plate: icon tile, label, checkmark when selected. */
@Composable
private fun ModeOptionRow(
    mode: VoiceMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.outline
    val shape = RW.panelCorner
    val fill = if (selected) scheme.primary else scheme.surface
    val content = if (selected) scheme.onPrimary else scheme.onSurface
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .clickable(role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = fill,
        contentColor = content,
        border = BorderStroke(2.dp, ink),
        shadowElevation = 0.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Small sign tile (pale blue when unselected, inverse plate when selected).
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RW.chipCorner)
                    .background(if (selected) scheme.surface else scheme.primaryContainer)
                    .border(1.5.dp, ink, RW.chipCorner),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = modeIcon(mode),
                    contentDescription = null,
                    tint = if (selected) scheme.onSurface else scheme.onPrimaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = mode.label,
                modifier = Modifier.weight(1f),
                color = content,
                fontSize = 15.sp,
                fontWeight = if (selected) FontWeight.Black else FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = s.t("Selected", "Sélectionné"),
                    tint = content,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** Current-voice plate: voice icon tile, voice name and a rotating chevron. */
@Composable
private fun CurrentVoiceRow(
    label: String,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.outline
    val shape = RW.panelCorner
    Box(modifier = modifier.fillMaxWidth().height(54.dp)) {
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
            color = scheme.surface,
            contentColor = scheme.onSurface,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RW.chipCorner)
                        .background(scheme.primaryContainer)
                        .border(1.5.dp, ink, RW.chipCorner),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.RecordVoiceOver,
                        contentDescription = null,
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = label,
                    modifier = Modifier.weight(1f),
                    color = scheme.onSurface,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = if (expanded) s.t("Hide voices", "Masquer les voix") else s.t("Show voices", "Afficher les voix"),
                    tint = ink,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(if (expanded) 90f else 0f)
                )
            }
        }
    }
}

/** Inline voice list plate: ink hairline-separated rows, selected row on a pale-blue band. */
@Composable
private fun VoiceListPlate(
    voiceName: String?,
    voiceOptions: List<String>,
    onPick: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val shape = RW.panelCorner
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 230.dp),
        shape = shape,
        color = scheme.surfaceContainerLow,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.5.dp, scheme.outline),
        shadowElevation = 0.dp
    ) {
        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
            if (voiceOptions.isEmpty()) {
                Text(
                    text = s.t("No voices available", "Aucune voix disponible"),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 12.dp),
                    color = scheme.onSurfaceVariant,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            } else {
                VoiceEntryRow(
                    label = s.t("Automatic (best voice)", "Automatique (meilleure voix)"),
                    selected = voiceName == null,
                    onClick = { onPick(null) }
                )
                for (id in voiceOptions) {
                    VoiceEntryRow(
                        label = id,
                        selected = voiceName == id,
                        onClick = { onPick(id) }
                    )
                }
            }
        }
    }
}

/** One row of the inline voice list (label + checkmark when selected), followed by a hairline. */
@Composable
private fun VoiceEntryRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .then(
                if (selected) Modifier.background(scheme.primaryContainer) else Modifier
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Black else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = s.t("Selected", "Sélectionné"),
                tint = scheme.onPrimaryContainer,
                modifier = Modifier.size(18.dp)
            )
        }
    }
    HorizontalDivider(thickness = 1.dp, color = scheme.outlineVariant)
}

/** Left-hand icon of each spoken-directions mode row. */
private fun modeIcon(mode: VoiceMode): ImageVector = when (mode) {
    VoiceMode.NORMAL -> Icons.AutoMirrored.Filled.VolumeUp
    VoiceMode.LESS_CHATTY -> Icons.AutoMirrored.Filled.VolumeDown
    VoiceMode.ONLY_ALERTS -> Icons.Filled.Notifications
    VoiceMode.OFF -> Icons.AutoMirrored.Filled.VolumeOff
}
