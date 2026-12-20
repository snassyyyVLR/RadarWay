package com.radarway.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.radarway.app.core.ProximityLevel

/**
 * RadarWay colour palette. Two schemes share the same accents (cyan primary, amber tertiary):
 * a dark, high-contrast night palette (navy background) and a daylight palette for the day mode
 * chosen in Settings › Map & display (Automatic follows the system dark-mode setting).
 */
object LevelColors {
    /** Very close (≤ red threshold). */
    val RED: Color = Color(0xFFFF1744)

    /** Close (≤ orange threshold). */
    val ORANGE: Color = Color(0xFFFF9100)

    /** Approaching (≤ yellow threshold). */
    val YELLOW: Color = Color(0xFFFFD600)

    /** In the outer ring (≤ green threshold). */
    val GREEN: Color = Color(0xFF00E676)

    /** Colour of a proximity [level]; neutral grey when there is no level. */
    fun color(level: ProximityLevel?): Color = when (level) {
        ProximityLevel.RED -> RED
        ProximityLevel.ORANGE -> ORANGE
        ProximityLevel.YELLOW -> YELLOW
        ProximityLevel.GREEN -> GREEN
        null -> Color(0xFF8A94A6)
    }

    /** Short uppercase label used on the proximity cards. */
    fun label(level: ProximityLevel?): String = when (level) {
        ProximityLevel.RED -> "RED"
        ProximityLevel.ORANGE -> "ORANGE"
        ProximityLevel.YELLOW -> "YELLOW"
        ProximityLevel.GREEN -> "GREEN"
        null -> "—"
    }
}

private val RadarWayDarkColors = darkColorScheme(
    primary = Color(0xFF00B0FF),
    onPrimary = Color(0xFF00131F),
    primaryContainer = Color(0xFF00344D),
    onPrimaryContainer = Color(0xFFBDE9FF),
    secondary = Color(0xFF8FA8C8),
    onSecondary = Color(0xFF10243A),
    secondaryContainer = Color(0xFF1C2740),
    onSecondaryContainer = Color(0xFFE6EDF7),
    tertiary = Color(0xFFFFD600),
    onTertiary = Color(0xFF2A2200),
    background = Color(0xFF0B1220),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF131C2E),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF1C2740),
    onSurfaceVariant = Color(0xFFB8C4D9),
    surfaceContainerLowest = Color(0xFF080D17),
    surfaceContainerLow = Color(0xFF0F1728),
    surfaceContainer = Color(0xFF131C2E),
    surfaceContainerHigh = Color(0xFF18233A),
    surfaceContainerHighest = Color(0xFF1C2740),
    outline = Color(0xFF3A4864),
    outlineVariant = Color(0xFF26324A),
    error = Color(0xFFFF5252),
    onError = Color(0xFF2A0000),
    errorContainer = Color(0xFF5C1414),
    onErrorContainer = Color(0xFFFFDAD6),
    scrim = Color(0xCC000000)
)

/** Daylight scheme: paper-white surfaces, dark ink, the same cyan/amber accents as the night one. */
private val RadarWayLightColors = lightColorScheme(
    primary = Color(0xFF0068A8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCBE6FF),
    onPrimaryContainer = Color(0xFF001D33),
    secondary = Color(0xFF4A6179),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD8E6F7),
    onSecondaryContainer = Color(0xFF0B1B2B),
    tertiary = Color(0xFF7A5C00),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F7FB),
    onBackground = Color(0xFF0B1220),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0B1220),
    surfaceVariant = Color(0xFFE3EAF3),
    onSurfaceVariant = Color(0xFF44526A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F5FA),
    surfaceContainer = Color(0xFFEBF0F7),
    surfaceContainerHigh = Color(0xFFE4EBF4),
    surfaceContainerHighest = Color(0xFFDBE4F0),
    outline = Color(0xFF7C8BA3),
    outlineVariant = Color(0xFFC5D0DF),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    scrim = Color(0x66000000)
)

/**
 * Theme wrapper for every RadarWay screen.
 *
 * @param darkTheme true → night palette, false → daylight palette. The caller resolves the
 *   [com.radarway.app.core.ThemeMode] setting (Automatic → system dark mode).
 */
@Composable
fun RadarWayTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) RadarWayDarkColors else RadarWayLightColors,
        content = content
    )
}
