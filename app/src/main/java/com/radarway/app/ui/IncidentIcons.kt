package com.radarway.app.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import com.radarway.app.core.AlertType

/** Builds an [ImageVector] (24×24 viewport) from icon path ops; coloured black so `Icon` tint applies. */
internal fun buildIconVector(name: String, paths: List<IconPath>): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    )
    for (iconPath in paths) {
        val nodes: List<PathNode> = try {
            addPathNodes(iconPath.data)
        } catch (_: Throwable) {
            continue
        }
        builder.addPath(
            pathData = nodes,
            fill = if (iconPath.filled) SolidColor(Color.Black) else null,
            stroke = if (iconPath.filled) null else SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        )
    }
    return builder.build()
}

private val iconCache = HashMap<String, ImageVector>()

/** Vector for an incident type (Lucide icon, ISC licence — see `design/incident-icons`). */
fun incidentImageVector(type: AlertType): ImageVector = synchronized(iconCache) {
    iconCache.getOrPut("incident_${type.name}") {
        val paths = IncidentIconPaths.BY_TYPE[type] ?: IncidentIconPaths.BY_TYPE.getValue(AlertType.UNKNOWN)
        buildIconVector("incident_${type.code.lowercase()}", paths)
    }
}

/** Vector for a named UI glyph (Lucide): NAVIGATE, SETTINGS, RECENTER, REPORT, BELL, GAUGE… */
fun appGlyphImageVector(name: String): ImageVector = synchronized(iconCache) {
    iconCache.getOrPut("glyph_$name") {
        buildIconVector("glyph_${name.lowercase()}", AppGlyphPaths.BY_NAME[name] ?: emptyList())
    }
}

/** Incident-type icon, tinted (defaults to the current content colour). */
@Composable
fun IncidentIcon(
    type: AlertType,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Icon(
        imageVector = incidentImageVector(type),
        contentDescription = type.label,
        modifier = modifier,
        tint = tint
    )
}

/** Named UI glyph (Lucide) rendered like a Material icon. */
@Composable
fun AppGlyph(
    name: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    contentDescription: String? = null
) {
    Icon(
        imageVector = appGlyphImageVector(name),
        contentDescription = contentDescription,
        modifier = modifier,
        tint = tint
    )
}
