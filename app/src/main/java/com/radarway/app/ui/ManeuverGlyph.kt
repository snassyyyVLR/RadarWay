package com.radarway.app.ui

import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Valhalla manoeuvre type codes (its `DirectionsType` enum), used to pick the Material Symbols
 * glyph shown in the navigation HUD and step list. The glyphs themselves are generated into
 * [ManeuverIconPaths] by `tools/icons/fetch-icons.mjs` (Material Symbols Outlined, Apache-2.0).
 */
object ManeuverType {
    const val NONE = 0
    const val START = 1
    const val START_RIGHT = 2
    const val START_LEFT = 3
    const val DESTINATION = 4
    const val DESTINATION_RIGHT = 5
    const val DESTINATION_LEFT = 6
    const val BECOMES = 7
    const val CONTINUE = 8
    const val SLIGHT_RIGHT = 9
    const val RIGHT = 10
    const val SHARP_RIGHT = 11
    const val U_TURN_RIGHT = 12
    const val U_TURN_LEFT = 13
    const val SHARP_LEFT = 14
    const val LEFT = 15
    const val SLIGHT_LEFT = 16
    const val RAMP_STRAIGHT = 17
    const val RAMP_RIGHT = 18
    const val RAMP_LEFT = 19
    const val EXIT_RIGHT = 20
    const val EXIT_LEFT = 21
    const val STAY_STRAIGHT = 22
    const val STAY_RIGHT = 23
    const val STAY_LEFT = 24
    const val MERGE = 25
    const val ROUNDABOUT_ENTER = 26
    const val ROUNDABOUT_EXIT = 27
    const val MERGE_RIGHT = 37
    const val MERGE_LEFT = 38
}

private val maneuverCache = HashMap<Int, ImageVector>()

/** Material Symbols vector for a Valhalla manoeuvre type (falls back to "straight"). */
fun maneuverImageVector(type: Int): ImageVector = synchronized(maneuverCache) {
    maneuverCache.getOrPut(type) {
        // Valhalla "depart" types (1..3: start / start right / start left) share the ring glyph
        // which reads as an empty disc in the banner: show the straight arrow instead.
        val glyphType = when (type) {
            ManeuverType.START, ManeuverType.START_RIGHT, ManeuverType.START_LEFT -> ManeuverType.NONE
            else -> type
        }
        val paths = ManeuverIconPaths.BY_TYPE[glyphType]
            ?: ManeuverIconPaths.BY_TYPE[ManeuverType.CONTINUE]
            ?: emptyList()
        buildIconVector("maneuver_$type", paths)
    }
}

/** Manoeuvre glyph (turn left/right, roundabout, merge, U-turn…) for the nav banner and steps. */
@Composable
fun ManeuverGlyph(
    type: Int,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    Icon(
        imageVector = maneuverImageVector(type),
        contentDescription = null,
        modifier = modifier,
        tint = tint
    )
}
