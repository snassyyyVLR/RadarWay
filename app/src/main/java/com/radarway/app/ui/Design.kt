package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Shared visual tokens and building blocks of the 0.9 UI (Waze × Google Maps look).
 *
 * Everything floats on the map as a rounded "glass" panel with a hairline border: cards use
 * [cardCorner] (22 dp), inner panels/rows [panelCorner] (16 dp), chips [chipCorner] (10 dp) and
 * buttons/pills [pillCorner]. Colours always come from the Material theme (`MaterialTheme.colorScheme`)
 * so the day and night palettes both work: do not hard-code dark-only colours in new UI code.
 */
object RW {
    val cardCorner: Shape = RoundedCornerShape(22.dp)
    val panelCorner: Shape = RoundedCornerShape(16.dp)
    val chipCorner: Shape = RoundedCornerShape(10.dp)
    val pillCorner: Shape = RoundedCornerShape(28.dp)

    /** Translucent panel colour laid over the map. */
    val glassColor: Color
        @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)

    /** Hairline border of a glass panel. */
    val glassBorder: BorderStroke
        @Composable get() = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

    /** Warning/highlight container (e.g. tolls, risk) — readable on both palettes. */
    val warningContainer: Color
        @Composable get() = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)
    val warningContent: Color
        @Composable get() = MaterialTheme.colorScheme.onSurface

    /** Selected accent container (route card, chips). */
    val accentContainer: Color
        @Composable get() = MaterialTheme.colorScheme.primaryContainer
    val onAccentContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimaryContainer
}

/** Rounded glass card floating over the map (optional click). */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Shape = RW.cardCorner,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = corner
    val clickable = if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
    Surface(
        modifier = modifier.then(clickable),
        shape = shape,
        color = RW.glassColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = RW.glassBorder,
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(padding), content = content)
    }
}

/** Circular icon button floating over the map (recenter, report, settings…). */
@Composable
fun RoundGlyphButton(
    glyph: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    highlighted: Boolean = false,
    container: Color = RW.glassColor,
    content: Color = MaterialTheme.colorScheme.onSurface
) {
    val fill = if (highlighted) MaterialTheme.colorScheme.primary else container
    val tint = if (highlighted) MaterialTheme.colorScheme.onPrimary else content
    Surface(
        modifier = modifier.size(size).clip(CircleShape).clickable(onClick = onClick),
        shape = CircleShape,
        color = fill,
        contentColor = tint,
        border = RW.glassBorder,
        shadowElevation = 6.dp
    ) {
        Box(contentAlignment = Alignment.Center) {
            AppGlyph(
                name = glyph,
                modifier = Modifier.size(size * 0.46f),
                tint = tint,
                contentDescription = contentDescription
            )
        }
    }
}

/** Small pill badge ("39.5 km", "Tolls ≈ 1.3 €", "Risk 12/100"). */
@Composable
fun RWChip(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    glyph: String? = null,
    emphasised: Boolean = false
) {
    Surface(
        modifier = modifier,
        shape = RW.chipCorner,
        color = container,
        contentColor = content
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (glyph != null) {
                AppGlyph(glyph, modifier = Modifier.size(13.dp), tint = content)
                Spacer(Modifier.width(4.dp))
            }
            Text(
                text = text,
                fontSize = 11.sp,
                fontWeight = if (emphasised) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Uppercase micro-heading ("ROUTES", "STEPS", "NEARBY ALERTS"). */
@Composable
fun RWSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.2.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/** Full-width primary action button (rounded pill, optional leading glyph). */
@Composable
fun RWPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    height: Dp = 52.dp
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(height),
        enabled = enabled,
        shape = RW.pillCorner,
        contentPadding = PaddingValues(horizontal = 20.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    ) {
        if (glyph != null) {
            AppGlyph(glyph, modifier = Modifier.size(18.dp), tint = LocalContentColor.current)
            Spacer(Modifier.width(10.dp))
        }
        Text(text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

/**
 * Google-Maps-style trip row: coloured dot/pin on the left, a small caption ("FROM", "TO",
 * "STOP 1"), the place name, optional subtitle, and a trailing slot (usually the edit chevron).
 * The whole row is clickable when [onClick] is set — tapping "From", "To" or a stop opens the
 * search for that field.
 */
@Composable
fun TripFieldRow(
    markerColor: Color,
    caption: String,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    marker: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val clickable = if (onClick != null) Modifier.clip(RW.panelCorner).clickable(onClick = onClick) else Modifier
    Row(
        modifier = modifier.fillMaxWidth().then(clickable).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.Center) {
            if (marker != null) {
                marker()
            } else {
                Surface(shape = CircleShape, color = markerColor, contentColor = markerColor, modifier = Modifier.size(11.dp)) {
                    Box(Modifier.size(11.dp))
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = caption,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.2.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing?.invoke()
    }
}
