package com.radarway.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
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
 * "Spoken directions" bottom panel, Google-Maps style: the four verbosity modes
 * ([VoiceMode.NORMAL], [VoiceMode.LESS_CHATTY], [VoiceMode.ONLY_ALERTS], [VoiceMode.OFF]) with an
 * icon and a checkmark on the selected row, then the "CURRENT VOICE" caption and the current TTS
 * voice row that expands inline into the list of available voices.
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
    val scheme = MaterialTheme.colorScheme
    var voiceListExpanded by remember { mutableStateOf(false) }
    val panelShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = panelShape,
        color = scheme.surfaceContainerHigh,
        contentColor = scheme.onSurface,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            // Drag-handle pill at the top centre.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp, bottom = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.45f))
                )
            }

            // Header: bold title + close button.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Spoken directions",
                    modifier = Modifier.weight(1f),
                    color = scheme.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        tint = scheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Four selectable mode rows.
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

            Spacer(Modifier.height(18.dp))

            // "CURRENT VOICE" caption.
            Text(
                text = "CURRENT VOICE",
                modifier = Modifier.padding(horizontal = 20.dp),
                color = scheme.onSurfaceVariant,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp
            )

            Spacer(Modifier.height(6.dp))

            // Current voice row — taps toggle the inline voice list.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.surfaceContainerHighest)
                    .clickable(role = Role.Button) { voiceListExpanded = !voiceListExpanded }
                    .height(52.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.RecordVoiceOver,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = voiceName ?: "Automatic (best voice)",
                    modifier = Modifier.weight(1f),
                    color = scheme.onSurface,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = if (voiceListExpanded) "Hide voices" else "Show voices",
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(if (voiceListExpanded) 90f else 0f)
                )
            }

            // Inline voice list (shown when the current-voice row is tapped).
            if (voiceListExpanded) {
                Spacer(Modifier.height(8.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(scheme.surfaceContainerLow)
                        .heightIn(max = 230.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp)
                ) {
                    if (voiceOptions.isEmpty()) {
                        Text(
                            text = "No voices available",
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .alpha(0.55f),
                            color = scheme.onSurfaceVariant,
                            fontSize = 14.sp
                        )
                    } else {
                        VoiceEntryRow(
                            label = "Automatic (best voice)",
                            selected = voiceName == null,
                            onClick = {
                                onVoiceSelect(null)
                                voiceListExpanded = false
                            }
                        )
                        for (id in voiceOptions) {
                            VoiceEntryRow(
                                label = id,
                                selected = voiceName == id,
                                onClick = {
                                    onVoiceSelect(id)
                                    voiceListExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

/** One selectable spoken-directions mode row (icon, label, checkmark when selected). */
@Composable
private fun ModeOptionRow(
    mode: VoiceMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    val rowBackground = if (selected) {
        scheme.primary.copy(alpha = 0.14f)
    } else {
        scheme.surfaceContainerHighest
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(rowBackground)
            .then(if (selected) Modifier.border(1.5.dp, scheme.primary, shape) else Modifier)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = modeIcon(mode),
            contentDescription = null,
            tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = mode.label,
            modifier = Modifier.weight(1f),
            color = scheme.onSurface,
            fontSize = 16.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Selected",
                tint = scheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

/** One row of the inline voice list (label + checkmark when selected). */
@Composable
private fun VoiceEntryRow(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (selected) scheme.primary else scheme.onSurface,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Selected",
                tint = scheme.primary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/** Left-hand icon of each spoken-directions mode row. */
private fun modeIcon(mode: VoiceMode): ImageVector = when (mode) {
    VoiceMode.NORMAL -> Icons.AutoMirrored.Filled.VolumeUp
    VoiceMode.LESS_CHATTY -> Icons.AutoMirrored.Filled.VolumeDown
    VoiceMode.ONLY_ALERTS -> Icons.Filled.Notifications
    VoiceMode.OFF -> Icons.AutoMirrored.Filled.VolumeOff
}
