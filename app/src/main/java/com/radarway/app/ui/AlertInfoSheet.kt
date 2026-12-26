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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
 * Signage "hazard sheet": a floating sign plate for a tapped map alert (UI candidate C). Sign-yellow
 * category tile, uppercase black title, muted location / meta line and the big distance on the
 * right, then the optional "Still there" / "Not there" / "Mute" action plates (primary = sign-blue
 * plate, outline = white plate / ink text; all with ink border + hard ink shadow). The caller
 * places it inside its own scrim overlay; this composable only renders the plate and has no
 * internal state.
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
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val ink = scheme.outline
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

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, bottom = 14.dp)
    ) {
        GlassPanel(
            modifier = Modifier.fillMaxWidth(),
            corner = RW.cardCorner,
            padding = PaddingValues(16.dp)
        ) {
            // Drag bar (centred) + close button (top-right).
            Box(modifier = Modifier.fillMaxWidth().height(28.dp)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(scheme.onSurfaceVariant.copy(alpha = 0.4f))
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.CenterEnd).size(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = s.t("Close", "Fermer"),
                        modifier = Modifier.size(20.dp),
                        tint = ink
                    )
                }
            }

            // Header: sign-yellow category tile, uppercase title + location / meta, big distance.
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(46.dp)
                        .clip(RW.panelCorner)
                        .background(scheme.tertiary)
                        .border(2.dp, ink, RW.panelCorner),
                    contentAlignment = Alignment.Center
                ) {
                    IncidentIcon(
                        type = info.alertType,
                        modifier = Modifier.size(26.dp),
                        tint = scheme.onTertiary
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = info.title.uppercase(),
                        fontSize = 20.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.4.sp,
                        color = scheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (location != null) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = location,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (meta.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = meta,
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (distance != null) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = distance,
                        fontSize = 30.sp,
                        lineHeight = 34.sp,
                        fontWeight = FontWeight.Black,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Meta row: source caption + speed-limit tag on the left, confirmation plate on the right.
            if (sourceLabel != null || speedLimit != null || confirmCount != null) {
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (sourceLabel != null) {
                            Text(
                                text = sourceLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (speedLimit != null) {
                            if (sourceLabel != null) Spacer(Modifier.height(6.dp))
                            RWChip(text = s.t("Limit $speedLimit km/h", "Limite $speedLimit km/h"), emphasised = true)
                        }
                    }
                    if (confirmCount != null) {
                        Spacer(Modifier.width(12.dp))
                        ConfirmationPill(count = confirmCount, onClick = onConfirm)
                    }
                }
            }

            // Action plates: blue "Still there", outline "Not there" / "Mute".
            if (hasActions) {
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onConfirm != null) {
                        SheetActionButton(
                            text = s.t("Still there", "Toujours là"),
                            onClick = onConfirm,
                            primary = true,
                            icon = Icons.Filled.ThumbUp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (onNotHere != null) {
                        SheetActionButton(
                            text = s.t("Not there", "Plus là"),
                            onClick = onNotHere,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (onMute != null) {
                        val solo = onConfirm == null && onNotHere == null
                        SheetActionButton(
                            text = s.t("Mute", "Sourdine"),
                            onClick = onMute,
                            modifier = if (solo) Modifier.weight(1f) else Modifier.width(76.dp)
                        )
                    }
                }
            }
        }
    }
}

/** Signage action plate (54 dp high): blue primary plate or white outline plate, ink border + shadow. */
@Composable
private fun SheetActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    icon: ImageVector? = null
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RW.panelCorner
    val ink = scheme.outline
    val fill = if (primary) scheme.primary else scheme.surface
    val content = if (primary) scheme.onPrimary else scheme.onSurface
    Box(modifier = modifier.height(54.dp)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 3.dp, y = 3.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .clickable(onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = content,
            border = BorderStroke(2.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = text.uppercase(),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Thumbs-up confirmation plate with the confirmation count; clickable (= confirm) when [onClick] is set. */
@Composable
private fun ConfirmationPill(count: Int, onClick: (() -> Unit)?) {
    val s = LocalUiStrings.current
    val scheme = MaterialTheme.colorScheme
    val shape = RW.chipCorner
    val ink = scheme.outline
    val clickModifier =
        if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
    Box {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            modifier = clickModifier,
            shape = shape,
            color = scheme.secondaryContainer,
            contentColor = scheme.onSecondaryContainer,
            border = BorderStroke(1.5.dp, ink),
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.ThumbUp,
                    contentDescription = s.t("Confirmations", "Confirmations"),
                    modifier = Modifier.size(15.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = count.toString(),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Black,
                    maxLines = 1
                )
            }
        }
    }
}
