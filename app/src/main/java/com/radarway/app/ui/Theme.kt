package com.radarway.app.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.radarway.app.core.DayPhase
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.Season
import com.radarway.app.data.WeatherKind
import kotlin.math.pow

/**
 * RadarWay "Signage" palette (the 0.15 theme, from UI candidate C).
 *
 * Daylight: paper map, white sign plates with ink outlines, signage blue / yellow / red / green.
 * Night: the same plate language inverted — ink surfaces, cream outlines and text, the same accents.
 */
object LevelColors {
    /** Very close (≤ red threshold) — signage red. */
    val RED: Color = Color(0xFFD93025)

    /** Close (≤ orange threshold). */
    val ORANGE: Color = Color(0xFFE8641B)

    /** Approaching (≤ yellow threshold). */
    val YELLOW: Color = Color(0xFFE9B100)

    /** In the outer ring (≤ green threshold) — signage green. */
    val GREEN: Color = Color(0xFF1E8E4E)

    /** Colour of a proximity [level]; neutral grey when there is no level. */
    fun color(level: ProximityLevel?): Color = when (level) {
        ProximityLevel.RED -> RED
        ProximityLevel.ORANGE -> ORANGE
        ProximityLevel.YELLOW -> YELLOW
        ProximityLevel.GREEN -> GREEN
        null -> Color(0xFF8C8577)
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

/** Signage night (inverted): ink surfaces, cream outlines/text, blue #6E9BFF accent, sign yellow/red. */
private val RadarWayDarkColors = darkColorScheme(
    primary = Color(0xFF6E9BFF),
    onPrimary = Color(0xFF04123A),
    primaryContainer = Color(0xFF1B2C63),
    onPrimaryContainer = Color(0xFFDCE6FF),
    secondary = Color(0xFFCFC7B5),
    onSecondary = Color(0xFF1A1812),
    secondaryContainer = Color(0xFF2A2620),
    onSecondaryContainer = Color(0xFFEDE6D6),
    tertiary = Color(0xFFFFD23F),
    onTertiary = Color(0xFF1F1600),
    tertiaryContainer = Color(0xFF4A3C10),
    onTertiaryContainer = Color(0xFFFFEDB0),
    background = Color(0xFF0F1214),
    onBackground = Color(0xFFF2ECDD),
    surface = Color(0xFF171B1F),
    onSurface = Color(0xFFF2ECDD),
    surfaceVariant = Color(0xFF1F2429),
    onSurfaceVariant = Color(0xFFB9AF9C),
    surfaceContainerLowest = Color(0xFF0B0D0F),
    surfaceContainerLow = Color(0xFF121518),
    surfaceContainer = Color(0xFF171B1F),
    surfaceContainerHigh = Color(0xFF1E2328),
    surfaceContainerHighest = Color(0xFF252B31),
    outline = Color(0xFFEDE6D6),
    outlineVariant = Color(0xFF3A4148),
    error = Color(0xFFF26D5E),
    onError = Color(0xFF2A0703),
    errorContainer = Color(0xFF5C1B14),
    onErrorContainer = Color(0xFFFFDAD5),
    scrim = Color(0xCC000000)
)

/** Signage daylight: paper #EAE6DC, white plates, ink #101418 outline/text, blue #1E4FD8 accent. */
private val RadarWayLightColors = lightColorScheme(
    primary = Color(0xFF1E4FD8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0A1F5C),
    secondary = Color(0xFF2F3742),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE4DFD2),
    onSecondaryContainer = Color(0xFF101418),
    tertiary = Color(0xFFFFD23F),
    onTertiary = Color(0xFF1F1600),
    tertiaryContainer = Color(0xFFFFEDB0),
    onTertiaryContainer = Color(0xFF221900),
    background = Color(0xFFEAE6DC),
    onBackground = Color(0xFF101418),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101418),
    surfaceVariant = Color(0xFFDFD9CB),
    onSurfaceVariant = Color(0xFF5D646D),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F4EC),
    surfaceContainer = Color(0xFFF0ECE1),
    surfaceContainerHigh = Color(0xFFE8E3D6),
    surfaceContainerHighest = Color(0xFFDFD9CB),
    outline = Color(0xFF101418),
    outlineVariant = Color(0xFFC6BFAC),
    error = Color(0xFFD93025),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE0DC),
    onErrorContainer = Color(0xFF5C0F0A),
    scrim = Color(0x99000000)
)

/**
 * Blends each RGB channel of [argb] toward [target] by [amount] (0 = unchanged, 1 = target).
 * The alpha channel of [argb] is preserved. Pure ARGB maths, no Compose dependency.
 */
internal fun tint(argb: Int, target: Int, amount: Float): Int {
    val a = amount.coerceIn(0f, 1f)
    val alpha = (argb ushr 24) and 0xFF
    val r = blendChannel((argb ushr 16) and 0xFF, (target ushr 16) and 0xFF, a)
    val g = blendChannel((argb ushr 8) and 0xFF, (target ushr 8) and 0xFF, a)
    val b = blendChannel(argb and 0xFF, target and 0xFF, a)
    return (alpha shl 24) or (r shl 16) or (g shl 8) or b
}

private fun blendChannel(from: Int, to: Int, a: Float): Int =
    (from + (to - from) * a + 0.5f).toInt().coerceIn(0, 255)

/** WCAG relative luminance (0 = black, 1 = white) of an ARGB colour. Pure maths. */
internal fun argbLuminance(argb: Int): Float {
    fun linear(c: Int): Float {
        val s = c / 255f
        return if (s <= 0.03928f) s / 12.92f else ((s + 0.055f) / 1.055f).pow(2.4f)
    }
    val r = linear((argb ushr 16) and 0xFF)
    val g = linear((argb ushr 8) and 0xFF)
    val b = linear(argb and 0xFF)
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
}

/** Desaturates [argb] by blending it toward its own luma grey by [amount]. */
private fun desaturate(argb: Int, amount: Float): Int {
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    val luma = (0.299f * r + 0.587f * g + 0.114f * b + 0.5f).toInt().coerceIn(0, 255)
    val grey = (0xFF shl 24) or (luma shl 16) or (luma shl 8) or luma
    return tint(argb, grey, amount)
}

/** Multiplies the RGB channels of [argb] by [factor] (darkens when < 1, brightens when > 1). */
private fun scaleRgb(argb: Int, factor: Float): Int {
    val alpha = (argb ushr 24) and 0xFF
    val r = (((argb ushr 16) and 0xFF) * factor + 0.5f).toInt().coerceIn(0, 255)
    val g = (((argb ushr 8) and 0xFF) * factor + 0.5f).toInt().coerceIn(0, 255)
    val b = ((argb and 0xFF) * factor + 0.5f).toInt().coerceIn(0, 255)
    return (alpha shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Dynamic "time + weather" palette: tints the scheme from the day phase and the current weather.
 *
 * Starts from the static [RadarWayDarkColors] (night) or [RadarWayLightColors] (day) role colours,
 * shifts backgrounds/surfaces toward a phase hue (DAWN warm pink/amber, DAY neutral cool, DUSK
 * orange-violet, NIGHT deep blue) then applies the weather mood (RAIN/STORM cooler, desaturated
 * and darker; SNOW brighter cool; FOG grey; CLOUDY slightly muted; CLEAR base). Accent roles
 * (primary, tertiary, error) and all on* roles are kept from the base scheme so contrast stays
 * readable. Pure ARGB maths — callable from unit tests.
 */
object DynamicTheme {

    // Phase tint targets (ARGB).
    private val DAWN_TINT = 0xFFE8A08C.toInt()   // warm pinkish amber
    private val DAY_TINT = 0xFFB8D4E8.toInt()    // neutral cool
    private val DUSK_TINT = 0xFFB4708C.toInt()   // orange-violet
    private val NIGHT_TINT = 0xFF1B3A78.toInt()  // deep blue

    // Seasonal tint targets (applied after the phase tint, scaled by `strength`).
    private val SPRING_TINT = 0xFF9FD6A4.toInt()  // fresh green
    private val SUMMER_TINT = 0xFFE9C46A.toInt()  // warm sunlight
    private val AUTUMN_TINT = 0xFFD98E4B.toInt()  // amber / rust
    private val WINTER_TINT = 0xFFA9C4E4.toInt()  // icy blue

    private val WEATHER_COOL = 0xFF4F6D8C.toInt()
    private val WEATHER_COOL_NIGHT = 0xFF22354B.toInt()
    private val WEATHER_STORM = 0xFF35465F.toInt()
    private val WEATHER_STORM_NIGHT = 0xFF1E2D42.toInt()
    private val WEATHER_SNOW = 0xFFDCEBFF.toInt()
    private val WEATHER_GREY = 0xFF8E99A8.toInt()
    private val WEATHER_FOG_NIGHT = 0xFF8E97A3.toInt()
    private val WEATHER_FOG_DAY = 0xFFA9B2BD.toInt()

    /** Returns a Material3 ColorScheme for the given night flag, phase, weather and optional season. Pure maths on ARGB. */
    fun colorScheme(
        night: Boolean,
        phase: DayPhase,
        weather: WeatherKind,
        season: Season? = null
    ): ColorScheme {
        val base = if (night) RadarWayDarkColors else RadarWayLightColors
        fun shifted(c: Color, strength: Float = 1f): Color =
            Color(transform(c.toArgb(), night, phase, weather, strength, season))

        // Surfaces/backgrounds take the full tint.
        val background = shifted(base.background)
        val surface = shifted(base.surface)
        val surfaceVariant = shifted(base.surfaceVariant)
        val surfaceContainerLowest = shifted(base.surfaceContainerLowest)
        val surfaceContainerLow = shifted(base.surfaceContainerLow)
        val surfaceContainer = shifted(base.surfaceContainer)
        val surfaceContainerHigh = shifted(base.surfaceContainerHigh)
        val surfaceContainerHighest = shifted(base.surfaceContainerHighest)
        // Containers and outlines: lighter tint so accents stay recognisable.
        val primaryContainer = shifted(base.primaryContainer, 0.55f)
        val secondaryContainer = shifted(base.secondaryContainer, 0.65f)
        val outline = shifted(base.outline, 0.5f)
        val outlineVariant = shifted(base.outlineVariant, 0.5f)
        // primary/tertiary/error and every on* role stay from the base scheme (legible contrast).

        // Built with the same builder calls as the static schemes (Material3 1.4 has no ColorScheme.copy).
        return if (night) darkColorScheme(
            primary = base.primary,
            onPrimary = base.onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = base.onPrimaryContainer,
            secondary = base.secondary,
            onSecondary = base.onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = base.onSecondaryContainer,
            tertiary = base.tertiary,
            onTertiary = base.onTertiary,
            background = background,
            onBackground = base.onBackground,
            surface = surface,
            onSurface = base.onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = base.onSurfaceVariant,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            outline = outline,
            outlineVariant = outlineVariant,
            error = base.error,
            onError = base.onError,
            errorContainer = base.errorContainer,
            onErrorContainer = base.onErrorContainer,
            scrim = base.scrim
        ) else lightColorScheme(
            primary = base.primary,
            onPrimary = base.onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = base.onPrimaryContainer,
            secondary = base.secondary,
            onSecondary = base.onSecondary,
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = base.onSecondaryContainer,
            tertiary = base.tertiary,
            onTertiary = base.onTertiary,
            background = background,
            onBackground = base.onBackground,
            surface = surface,
            onSurface = base.onSurface,
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = base.onSurfaceVariant,
            surfaceContainerLowest = surfaceContainerLowest,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            outline = outline,
            outlineVariant = outlineVariant,
            error = base.error,
            onError = base.onError,
            errorContainer = base.errorContainer,
            onErrorContainer = base.onErrorContainer,
            scrim = base.scrim
        )
    }

    /**
     * Applies the phase + season + weather tint to one base ARGB colour. [strength] scales the
     * effect (1 = full surfaces, lower for mixed roles such as containers/outlines).
     */
    internal fun transform(
        baseArgb: Int,
        night: Boolean,
        phase: DayPhase,
        weather: WeatherKind,
        strength: Float = 1f,
        season: Season? = null
    ): Int {
        val (phaseTarget, phaseAmount) = when (phase) {
            DayPhase.DAWN -> DAWN_TINT to (if (night) 0.20f else 0.14f)
            DayPhase.DAY -> DAY_TINT to (if (night) 0.10f else 0.05f)
            DayPhase.DUSK -> DUSK_TINT to (if (night) 0.16f else 0.11f)
            DayPhase.NIGHT -> NIGHT_TINT to (if (night) 0.26f else 0.09f)
        }
        var c = tint(baseArgb, phaseTarget, phaseAmount * strength)
        if (season != null) {
            val (seasonTarget, seasonAmount) = when (season) {
                Season.SPRING -> SPRING_TINT to (if (night) 0.10f else 0.06f)
                Season.SUMMER -> SUMMER_TINT to (if (night) 0.08f else 0.06f)
                Season.AUTUMN -> AUTUMN_TINT to (if (night) 0.10f else 0.07f)
                Season.WINTER -> WINTER_TINT to (if (night) 0.12f else 0.08f)
            }
            c = tint(c, seasonTarget, seasonAmount * strength)
        }
        c = when (weather) {
            WeatherKind.CLEAR, WeatherKind.UNKNOWN -> c
            WeatherKind.PARTLY_CLOUDY -> {
                c = desaturate(c, 0.06f * strength)
                tint(c, WEATHER_GREY, 0.03f * strength)
            }
            WeatherKind.CLOUDY -> {
                c = desaturate(c, 0.16f * strength)
                tint(c, WEATHER_GREY, 0.06f * strength)
            }
            WeatherKind.FOG -> {
                c = desaturate(c, 0.50f * strength)
                tint(c, if (night) WEATHER_FOG_NIGHT else WEATHER_FOG_DAY, 0.14f * strength)
            }
            WeatherKind.RAIN -> {
                c = desaturate(c, 0.22f * strength)
                c = if (night) tint(c, WEATHER_COOL_NIGHT, 0.14f * strength)
                // Daylight Signage paper (#EAE6DC) is a mid-light tone: keep the day weather tint
                // gentle so the paper never drops out of the "light background" range.
                else tint(c, WEATHER_COOL, 0.10f * strength)
                scaleRgb(c, if (night) 0.84f else 0.98f)
            }
            WeatherKind.STORM -> {
                c = desaturate(c, 0.30f * strength)
                c = tint(c, if (night) WEATHER_STORM_NIGHT else WEATHER_STORM, if (night) 0.18f * strength else 0.14f * strength)
                scaleRgb(c, if (night) 0.80f else 0.96f)
            }
            WeatherKind.SNOW -> {
                c = tint(c, WEATHER_SNOW, 0.14f * strength)
                scaleRgb(c, if (night) 1.06f else 1.0f)
            }
        }
        return c
    }
}

/**
 * Theme wrapper for every RadarWay screen.
 *
 * @param darkTheme true → night palette, false → daylight palette. Used when [dynamicScheme] is
 *   null; the caller resolves the ThemeMode setting (Automatic → [com.radarway.app.core.SunMath.isNight]).
 * @param dynamicScheme optional palette from [DynamicTheme.colorScheme] (time + weather); when
 *   non-null it replaces the static scheme. Existing `RadarWayTheme(darkTheme) { … }` calls keep working.
 */
@Composable
fun RadarWayTheme(
    darkTheme: Boolean = true,
    dynamicScheme: ColorScheme? = null,
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = dynamicScheme ?: if (darkTheme) RadarWayDarkColors else RadarWayLightColors,
        content = content
    )
}
