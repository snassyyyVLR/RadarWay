package com.radarway.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertInfoFormat
import com.radarway.app.core.AlertType

/** Everything the alert info card shows; all optional parts are hidden when null. */
data class AlertCardInfo(
    val alertType: AlertType,          // drives the icon + category colour
    val title: String,                 // e.g. "Pothole" / "Fixed speed camera"
    val distanceMeters: Double?,       // distance from the driver, null when unknown
    val locationLine: String?,         // e.g. "Rue du Chemin Vert, Évry" — null/blank hides it
    val ageText: String?,              // e.g. "3 days ago"
    val reporterText: String?,         // e.g. "by anonymous" — null hides it
    val confirmations: Int?,           // thumbs-up count; null or <= 0 hides the pill
    val sourceLabel: String? = null,   // e.g. "Waze · SABRE" or "Official radar" — small caption, optional
    val speedLimitKmh: Int? = null     // camera speed limit when known — optional small chip/line
)

/**
 * Bottom-sheet styled info card for a tapped map alert (Google Maps / Waze look): title, big
 * distance, location line and a circular category badge on top; age/reporter meta with a
 * thumbs-up confirmation pill below; then the optional "Still there" / "Not there" / "Mute"
 * actions. The caller places it inside its own scrim overlay; this composable only renders the
 * card and has no internal state.
 */
@Composable
fun AlertInfoSheet(
    info: AlertCardInfo,
    onDismiss: () -> Unit,
    onConfirm: (() -> Unit)? = null,
    onNotHere: (() -> Unit)? = null,
    onMute: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val distance = AlertInfoFormat.distanceText(info.distanceMeters)
    val location = info.locationLine?.takeIf { it.isNotBlank() }
    val meta = listOfNotNull(
        info.ageText?.takeIf { it.isNotBlank() },
        info.reporterText?.takeIf { it.isNotBlank() }
    ).joinToString(" · ")
    val confirmCount = info.confirmations?.takeIf { it > 0 }
    val sourceLabel = info.sourceLabel?.takeIf { it.isNotBlank() }
    val speedLimit = info.speedLimitKmh?.takeIf { it > 0 }
    val hasActions = onConfirm != null || onNotHere != null || onMute != null

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 12.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 18.dp, end = 18.dp, bottom = 16.dp)
        ) {
            // Drag handle (centred) + close button (top-right).
            Box(modifier = Modifier.fillMaxWidth().height(36.dp)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.CenterEnd).size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close",
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(4.dp))

            // Left: title, big distance, location line. Right: round category badge.
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = info.title,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (distance != null) {
                        Text(
                            text = distance,
                            fontSize = 30.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (location != null) {
                        Text(
                            text = location,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                AlertCategoryBadge(type = info.alertType, diameter = 88.dp)
            }

            Spacer(Modifier.height(14.dp))

            // Meta line (age · reporter), optional source caption and speed-limit chip on the
            // left; thumbs-up confirmation pill on the right.
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (sourceLabel != null) {
                        Text(
                            text = sourceLabel,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (speedLimit != null) {
                        Spacer(Modifier.height(6.dp))
                        RWChip(text = "Limit $speedLimit km/h", emphasised = true)
                    }
                }
                if (confirmCount != null) {
                    Spacer(Modifier.width(12.dp))
                    ConfirmationPill(count = confirmCount, onClick = onConfirm)
                }
            }

            if (hasActions) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onConfirm != null) {
                        FilledTonalButton(
                            onClick = onConfirm,
                            shape = RW.pillCorner,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ThumbUp,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Still there", maxLines = 1, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onNotHere != null) {
                        OutlinedButton(
                            onClick = onNotHere,
                            shape = RW.pillCorner,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text("Not there", maxLines = 1, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (onMute != null) {
                        TextButton(
                            onClick = onMute,
                            shape = RW.pillCorner,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Text("Mute", maxLines = 1, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

/** Big circular category badge: category fill + white incident icon. */
@Composable
private fun AlertCategoryBadge(type: AlertType, diameter: Dp) {
    Box(
        modifier = Modifier
            .size(diameter)
            .clip(CircleShape)
            .background(alertCategoryColor(type.category)),
        contentAlignment = Alignment.Center
    ) {
        IncidentIcon(
            type = type,
            modifier = Modifier.size(44.dp),
            tint = Color.White
        )
    }
}

/** Thumbs-up pill with the confirmation count; clickable (= confirm) when [onClick] is set. */
@Composable
private fun ConfirmationPill(count: Int, onClick: (() -> Unit)?) {
    val clickModifier =
        if (onClick != null) Modifier.clip(RW.pillCorner).clickable(onClick = onClick) else Modifier
    Surface(
        modifier = clickModifier,
        shape = RW.pillCorner,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.ThumbUp,
                contentDescription = "Confirmations",
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = count.toString(),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

/** Badge fill per alert category — mirrors the map marker colours in `map/MapSymbols.kt`. */
private fun alertCategoryColor(category: AlertCategory): Color = when (category) {
    AlertCategory.POLICE -> Color(0xFF1E6BFF)
    AlertCategory.CAMERA -> Color(0xFF8E24AA)
    AlertCategory.ACCIDENT -> Color(0xFFE53935)
    AlertCategory.ROAD_HAZARD -> Color(0xFFFB8C00)
    AlertCategory.WEATHER -> Color(0xFF00ACC1)
    AlertCategory.TRAFFIC -> Color(0xFFF9A825)
    AlertCategory.OTHER -> Color(0xFF757575)
}
