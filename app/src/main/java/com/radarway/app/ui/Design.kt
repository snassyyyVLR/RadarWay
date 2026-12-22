package com.radarway.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
 * Shared visual tokens and building blocks of the 0.15 "Signage" theme (UI candidate C).
 *
 * The look is a road sign, not glass: solid plates (white in daylight, ink in the night variant)
 * with a 2 dp ink outline, a hard ink copy offset 3 dp to the bottom-right (no blur, no
 * translucency) and small corner radii — cards [RW.cardCorner] (10 dp), inner panels
 * [RW.panelCorner] (8 dp), tags [RW.chipCorner] (6 dp), buttons [RW.pillCorner] (8 dp).
 *
 * Colours always come from the Material theme (`MaterialTheme.colorScheme`) so the daylight and
 * night Signage palettes both work: do not hard-code light-only colours in new UI code.
 * `outline` IS the ink colour of the theme (near-black ink by day, cream by night).
 */
object RW {
    val cardCorner: Shape = RoundedCornerShape(10.dp)
    val panelCorner: Shape = RoundedCornerShape(8.dp)
    val chipCorner: Shape = RoundedCornerShape(6.dp)
    val pillCorner: Shape = RoundedCornerShape(8.dp)

    /** Hard offset of the sign shadow under a plate. */
    val plateShadow: Dp = 3.dp

    /** Plate fill: sign white in daylight, dark plate in the night variant. */
    val plate: Color
        @Composable get() = MaterialTheme.colorScheme.surface

    /** Ink colour used for outlines, hard shadows and glyphs (near-black by day, cream by night). */
    val ink: Color
        @Composable get() = MaterialTheme.colorScheme.outline

    /** 2 dp ink outline of a plate. */
    val plateBorder: BorderStroke
        @Composable get() = BorderStroke(2.dp, ink)

    /** Thin ink outline for small tags. */
    val tagBorder: BorderStroke
        @Composable get() = BorderStroke(1.5.dp, ink)

    /** Kept for the call sites written for the 0.9 "glass" UI: a Signage plate replaces the glass. */
    val glassColor: Color
        @Composable get() = plate

    /** Kept for the 0.9 call sites: the glass hairline is now the 2 dp ink plate outline. */
    val glassBorder: BorderStroke
        @Composable get() = plateBorder

    /** Warning/highlight container (e.g. tolls, risk) — sign yellow plate. */
    val warningContainer: Color
        @Composable get() = MaterialTheme.colorScheme.tertiaryContainer
    val warningContent: Color
        @Composable get() = MaterialTheme.colorScheme.onTertiaryContainer

    /** Selected accent container (route card, chips) — sign blue. */
    val accentContainer: Color
        @Composable get() = MaterialTheme.colorScheme.primary
    val onAccentContainer: Color
        @Composable get() = MaterialTheme.colorScheme.onPrimary
}

/**
 * Wraps [content] in a Box that draws the hard sign shadow first: an ink copy of [shape] offset by
 * [offset] px to the bottom-right. The plate drawn by [content] must be the box's normal child
 * (not `matchParentSize`) so the box sizes itself from it.
 */
@Composable
fun SignShadowBox(
    modifier: Modifier = Modifier,
    shape: Shape = RW.cardCorner,
    offset: Dp = RW.plateShadow,
    content: @Composable BoxScope.() -> Unit
) {
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = modifier, propagateMinConstraints = true) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = offset, y = offset)
                .background(ink, shape)
        )
        content()
    }
}

/**
 * Sign plate floating over the map (optional click): solid surface, 2 dp ink outline, hard ink
 * shadow. Pass `color = MaterialTheme.colorScheme.primary` / `contentColor = onPrimary` for a
 * sign-blue board (navigation instruction, primary action areas).
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Shape = RW.cardCorner,
    onClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(0.dp),
    color: Color = MaterialTheme.colorScheme.surface,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    border: BorderStroke = RW.plateBorder,
    shadow: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = corner
    val clickable = if (onClick != null) Modifier.clip(shape).clickable(onClick = onClick) else Modifier
    val ink = MaterialTheme.colorScheme.outline
    val plate: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.then(clickable),
            shape = shape,
            color = color,
            contentColor = contentColor,
            border = border,
            shadowElevation = 0.dp
        ) {
            Column(modifier = Modifier.padding(padding), content = content)
        }
    }
    if (shadow) {
        Box(modifier = modifier, propagateMinConstraints = true) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .offset(x = RW.plateShadow, y = RW.plateShadow)
                    .background(ink, shape)
            )
            plate()
        }
    } else {
        Box(modifier = modifier, propagateMinConstraints = true) { plate() }
    }
}

/** Square sign tile floating over the map (recenter, report, sound, settings…), 46 dp by default. */
@Composable
fun RoundGlyphButton(
    glyph: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    highlighted: Boolean = false,
    container: Color = RW.plate,
    content: Color = MaterialTheme.colorScheme.onSurface
) {
    val fill = if (highlighted) MaterialTheme.colorScheme.primary else container
    val tint = if (highlighted) MaterialTheme.colorScheme.onPrimary else content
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
                .clickable(onClick = onClick),
            shape = shape,
            color = fill,
            contentColor = tint,
            border = RW.plateBorder,
            shadowElevation = 0.dp
        ) {
            Box(contentAlignment = Alignment.Center) {
                AppGlyph(
                    name = glyph,
                    modifier = Modifier.size(size * 0.48f),
                    tint = tint,
                    contentDescription = contentDescription
                )
            }
        }
    }
}

/** Small uppercase sign tag ("39.5 km", "Tolls ≈ 1.3 €", "Risk 12/100"). */
@Composable
fun RWChip(
    text: String,
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surface,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    glyph: String? = null,
    emphasised: Boolean = false
) {
    val shape = RW.chipCorner
    val ink = MaterialTheme.colorScheme.outline
    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 2.dp, y = 2.dp)
                .background(ink, shape)
        )
        Surface(
            shape = shape,
            color = container,
            contentColor = content,
            border = RW.tagBorder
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
                    fontWeight = if (emphasised) FontWeight.Black else FontWeight.Bold,
                    letterSpacing = 0.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Uppercase micro-heading ("DRIVING", "ROUTES", "NEARBY ALERTS"). */
@Composable
fun RWSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        modifier = modifier,
        fontSize = 11.sp,
        fontWeight = FontWeight.Black,
        letterSpacing = 1.6.sp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
    )
}

/** Full-width primary action button: sign-blue plate, ink outline, hard shadow, uppercase label. */
@Composable
fun RWPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    glyph: String? = null,
    height: Dp = 52.dp,
    container: Color = MaterialTheme.colorScheme.primary,
    content: Color = MaterialTheme.colorScheme.onPrimary
) {
    val shape = RW.pillCorner
    val ink = MaterialTheme.colorScheme.outline
    val fill = if (enabled) container else MaterialTheme.colorScheme.surfaceContainerHighest
    val tint = if (enabled) content else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .offset(x = 3.dp, y = 3.dp)
                .background(ink, shape)
        )
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxSize().clip(shape),
            enabled = enabled,
            shape = shape,
            contentPadding = PaddingValues(horizontal = 16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = fill,
                contentColor = tint,
                disabledContainerColor = fill,
                disabledContentColor = tint
            ),
            border = BorderStroke(2.dp, ink)
        ) {
            if (glyph != null) {
                AppGlyph(glyph, modifier = Modifier.size(18.dp), tint = LocalContentColor.current)
                Spacer(Modifier.width(8.dp))
            }
            Text(text.uppercase(), fontWeight = FontWeight.Black, fontSize = 14.sp, letterSpacing = 0.6.sp)
        }
    }
}

/**
 * Trip row: pin on the left, a small caption ("FROM", "TO", "STOP 1"), the place name, optional
 * subtitle, and a trailing slot (usually the edit chevron). The whole row is clickable when
 * [onClick] is set — tapping "From", "To" or a stop opens the search for that field.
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
                Surface(
                    shape = CircleShape,
                    color = markerColor,
                    contentColor = markerColor,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(11.dp)
                ) {
                    Box(Modifier.size(11.dp))
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = caption,
                fontSize = 10.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 1.4.sp,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.62f)
            )
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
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
