package com.radarway.app.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.PathParser
import com.radarway.app.core.AlertCategory
import com.radarway.app.core.AlertType
import com.radarway.app.core.ProximityLevel
import com.radarway.app.core.RadarKind
import com.radarway.app.ui.IconPath
import com.radarway.app.ui.IncidentIconPaths
import org.maplibre.android.maps.Style

/**
 * Hand-drawn marker bitmaps for the map layers.
 *
 * All icons are 96×96 ARGB bitmaps drawn with plain `android.graphics` so the app has no image
 * assets to ship and every marker stays in sync with the alert colour scheme. The layers scale them
 * down with `iconSize` (see [SymbolSizes]), which keeps one crisp source bitmap per id.
 *
 * The icons are deterministic functions of their arguments — no static caches — so calling a
 * factory twice is cheap enough (they are only built when images are registered, once per style
 * load).
 *
 * This file touches `android.graphics`, which returns default values on the JVM unit-test runtime,
 * so it is intentionally kept out of the unit tests; only the pure id helpers in `MapMarkers.kt`
 * are tested.
 */
object MapSymbols {
    /** Side length in pixels of every marker bitmap. */
    const val SIZE: Int = 96

    /** Side length in pixels of the upcoming-manoeuvre arrow bitmaps (chunky, road-wide arrows). */
    const val MANEUVER_SIZE: Int = 96

    /**
     * Stroke width (bitmap pixels) of the on-road turn arrow. The map layer sizes the icon so this
     * stroke renders exactly as wide as the route line it is painted over.
     */
    const val MANEUVER_STROKE_PX: Float = 30f

    /** Fill colour of the upcoming-manoeuvre arrow disc (Signage sign blue). */
    const val COLOR_MANEUVER: Int = 0xFF1E4FD8.toInt()

    /** Halo behind the Signage on-road turn arrow (day: sign white; night has its own). */
    const val COLOR_MANEUVER_OUTLINE: Int = 0xFFFFFFFF.toInt()

    // Signage marker palette (mirrors ui/Theme.kt + SignageStyle.kt).
    const val COLOR_INK: Int = 0xFF101418.toInt()
    const val COLOR_OUTLINE_NIGHT: Int = 0xFF0B0D0F.toInt()
    const val COLOR_CREAM: Int = 0xFFF2ECDD.toInt()
    const val COLOR_SIGN_BLUE: Int = 0xFF1E4FD8.toInt()
    const val COLOR_NIGHT_BLUE: Int = 0xFF6E9BFF.toInt()

    // Cursor roundel: cream/white disc, ink ring, sign-blue arrow.
    const val COLOR_CURSOR_DISC_DAY: Int = 0xFFFFFFFF.toInt()
    const val COLOR_CURSOR_DISC_NIGHT: Int = COLOR_CREAM
    const val COLOR_CURSOR_RING_DAY: Int = COLOR_INK
    const val COLOR_CURSOR_RING_NIGHT: Int = COLOR_OUTLINE_NIGHT
    const val COLOR_CURSOR_ARROW: Int = COLOR_SIGN_BLUE

    // Destination pin.
    const val COLOR_DESTINATION_DAY: Int = COLOR_SIGN_BLUE
    const val COLOR_DESTINATION_NIGHT: Int = COLOR_NIGHT_BLUE

    // Radar badge: ink plate, sign-yellow glyph by day / cream by night.
    const val COLOR_RADAR_FILL: Int = COLOR_INK
    const val COLOR_RADAR_GLYPH_DAY: Int = 0xFFFFD23F.toInt()
    const val COLOR_RADAR_GLYPH_NIGHT: Int = COLOR_CREAM

    // On-road / upcoming turn arrow.
    const val COLOR_TURN_ARROW_DAY: Int = COLOR_SIGN_BLUE
    const val COLOR_TURN_ARROW_NIGHT: Int = COLOR_NIGHT_BLUE
    const val COLOR_TURN_OUTLINE_DAY: Int = 0xFFFFFFFF.toInt()
    const val COLOR_TURN_OUTLINE_NIGHT: Int = COLOR_OUTLINE_NIGHT

    // Category fill colours.
    const val COLOR_POLICE: Int = 0xFF1E6BFF.toInt()
    const val COLOR_CAMERA: Int = 0xFF8E24AA.toInt()
    const val COLOR_ACCIDENT: Int = 0xFFE53935.toInt()
    const val COLOR_ROAD_HAZARD: Int = 0xFFFB8C00.toInt()
    const val COLOR_WEATHER: Int = 0xFF00ACC1.toInt()
    const val COLOR_TRAFFIC: Int = 0xFFF9A825.toInt()
    const val COLOR_OTHER: Int = 0xFF757575.toInt()

    // Proximity ring colours — the Signage LevelColors (ui/Theme.kt).
    const val COLOR_LEVEL_RED: Int = 0xFFD93025.toInt()
    const val COLOR_LEVEL_ORANGE: Int = 0xFFE8641B.toInt()
    const val COLOR_LEVEL_YELLOW: Int = 0xFFE9B100.toInt()
    const val COLOR_LEVEL_GREEN: Int = 0xFF1E8E4E.toInt()

    // Cursor (kept for source compatibility; the Signage cursor uses COLOR_CURSOR_ARROW).
    const val COLOR_CURSOR: Int = COLOR_SIGN_BLUE
    const val COLOR_CURSOR_GLOW: Int = COLOR_SIGN_BLUE

    // Radar badge colours by kind code.
    const val COLOR_RADAR_ETF: Int = 0xFF1565C0.toInt()
    const val COLOR_RADAR_ETD: Int = 0xFF283593.toInt()
    const val COLOR_RADAR_ETT: Int = 0xFF00838F.toInt()
    const val COLOR_RADAR_ETU: Int = 0xFF2E7D32.toInt()
    const val COLOR_RADAR_ETVM: Int = 0xFFEF6C00.toInt()
    const val COLOR_RADAR_ETFR: Int = 0xFFC62828.toInt()
    const val COLOR_RADAR_ETPN: Int = 0xFF5D4037.toInt()
    const val COLOR_RADAR_OTHER: Int = 0xFF616161.toInt()

    const val WHITE: Int = 0xFFFFFFFF.toInt()

    /** Grey roundel of a hidden alert (a SABRE duplicate of an official radar). */
    const val COLOR_HIDDEN: Int = 0xFF9AA0A6.toInt()

    // Fuel price plate: signage plate, white by day / dark ink-grey by night.
    const val COLOR_FUEL_NIGHT_PLATE: Int = 0xFF1B2026.toInt()
    const val COLOR_FUEL_LABEL_DAY: Int = 0xFF4A5560.toInt()
    const val COLOR_FUEL_LABEL_NIGHT: Int = 0xCCF2ECDD.toInt() // cream at 80 %

    /** Fixed width/height (px) of the fuel price plate bitmap (not square: wider than tall). */
    const val FUEL_ICON_WIDTH: Int = 208
    const val FUEL_ICON_HEIGHT: Int = 104

    /** Longest fuel label drawn on the plate, in characters. */
    const val FUEL_LABEL_MAX_CHARS: Int = 12

    /** Fill colour for an alert category. */
    fun categoryColor(category: AlertCategory): Int = when (category) {
        AlertCategory.POLICE -> COLOR_POLICE
        AlertCategory.CAMERA -> COLOR_CAMERA
        AlertCategory.ACCIDENT -> COLOR_ACCIDENT
        AlertCategory.ROAD_HAZARD -> COLOR_ROAD_HAZARD
        AlertCategory.WEATHER -> COLOR_WEATHER
        AlertCategory.TRAFFIC -> COLOR_TRAFFIC
        AlertCategory.OTHER -> COLOR_OTHER
    }

    /** Ring colour for a proximity level, or null when no ring should be drawn. */
    fun levelColor(level: ProximityLevel?): Int? = when (level) {
        ProximityLevel.RED -> COLOR_LEVEL_RED
        ProximityLevel.ORANGE -> COLOR_LEVEL_ORANGE
        ProximityLevel.YELLOW -> COLOR_LEVEL_YELLOW
        ProximityLevel.GREEN -> COLOR_LEVEL_GREEN
        null -> null
    }

    /** Single glyph drawn on the alert disc. */
    fun glyphFor(category: AlertCategory): String = when (category) {
        AlertCategory.POLICE -> "P"
        AlertCategory.CAMERA -> "C"
        AlertCategory.ACCIDENT -> "!"
        AlertCategory.ROAD_HAZARD -> "H"
        AlertCategory.WEATHER -> "W"
        AlertCategory.TRAFFIC -> "T"
        AlertCategory.OTHER -> "?"
    }

    /** Badge colour for an official radar kind. */
    fun radarColor(kind: RadarKind): Int = when (kind) {
        RadarKind.ETF -> COLOR_RADAR_ETF
        RadarKind.ETD -> COLOR_RADAR_ETD
        RadarKind.ETT -> COLOR_RADAR_ETT
        RadarKind.ETU -> COLOR_RADAR_ETU
        RadarKind.ETVM -> COLOR_RADAR_ETVM
        RadarKind.ETFR -> COLOR_RADAR_ETFR
        RadarKind.ETPN -> COLOR_RADAR_ETPN
        RadarKind.OTHER -> COLOR_RADAR_OTHER
    }

    /** Badge colour looked up from a raw kind code (case-insensitive); unknown codes are grey. */
    fun radarColorForCode(kindCode: String?): Int = when (kindCode?.trim()?.uppercase().orEmpty()) {
        "ETF" -> COLOR_RADAR_ETF
        "ETD" -> COLOR_RADAR_ETD
        "ETT" -> COLOR_RADAR_ETT
        "ETU" -> COLOR_RADAR_ETU
        "ETVM" -> COLOR_RADAR_ETVM
        "ETFR" -> COLOR_RADAR_ETFR
        "ETPN" -> COLOR_RADAR_ETPN
        else -> COLOR_RADAR_OTHER
    }

    // --- factories -------------------------------------------------------------------------

    /**
     * Circular alert marker: category fill, white inner ring, and — when the alert has a proximity
     * level — an outer ring in the level colour (red/orange/yellow/green).
     *
     * [type] selects the category (and therefore the glyph and colour); [level] may be null.
     * [context] is accepted for API stability (density could later be used to pick a bitmap size).
     */
    @Suppress("UNUSED_PARAMETER")
    fun createMarkerIcon(context: android.content.Context, type: AlertType, level: ProximityLevel?): Bitmap =
        createIncidentMarkerIcon(type, level, night = false)

    /**
     * Signage incident marker: a roundel filled with the proximity level colour (or the category
     * colour when there is no level), a 2 dp ink outline and the type's Lucide icon drawn in ink —
     * white when the fill is dark.
     */
    fun createIncidentMarkerIcon(type: AlertType, level: ProximityLevel?): Bitmap =
        createIncidentMarkerIcon(type, level, night = false)

    fun createIncidentMarkerIcon(type: AlertType, level: ProximityLevel?, night: Boolean): Bitmap =
        createIncidentMarkerIcon(type, level, night, hidden = false)

    /**
     * Same roundel for a hidden alert (a SABRE duplicate of an official radar): grey fill with a
     * white glyph, never a proximity-level colour.
     */
    fun createIncidentMarkerIcon(
        type: AlertType,
        level: ProximityLevel?,
        night: Boolean,
        hidden: Boolean
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = SIZE / 2f
        val cy = SIZE / 2f
        val fill = if (hidden) COLOR_HIDDEN else (levelColor(level) ?: categoryColor(type.category))
        drawMarkerDisc(canvas, fill, cx, cy)
        val paths = IncidentIconPaths.BY_TYPE[type] ?: IncidentIconPaths.BY_TYPE.getValue(AlertType.UNKNOWN)
        drawIconGlyph(canvas, paths, if (hidden) WHITE else glyphColorForFill(fill), cx, cy, 40f)
        return bitmap
    }

    /** Category letter marker, kept for the generic `rw_alert_<category>` fallback images. */
    fun createCategoryMarkerIcon(category: AlertCategory, level: ProximityLevel?): Bitmap =
        createCategoryMarkerIcon(category, level, night = false)

    fun createCategoryMarkerIcon(category: AlertCategory, level: ProximityLevel?, night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = SIZE / 2f
        val cy = SIZE / 2f
        val fill = levelColor(level) ?: categoryColor(category)
        drawMarkerDisc(canvas, fill, cx, cy)

        // Glyph.
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setColor(glyphColorForFill(fill))
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 48f
        }
        val glyph = glyphFor(category)
        val baseline = cy - (glyphPaint.descent() + glyphPaint.ascent()) / 2f
        canvas.drawText(glyph, cx, baseline, glyphPaint)
        return bitmap
    }

    /** Signage roundel: solid disc + 2 dp ink outline shared by the alert markers. */
    private fun drawMarkerDisc(canvas: Canvas, fill: Int, cx: Float, cy: Float) {
        val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(fill)
        }
        val discRadius = 42f
        canvas.drawCircle(cx, cy, discRadius, discPaint)
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(COLOR_INK)
            strokeWidth = 2f
        }
        canvas.drawCircle(cx, cy, discRadius, outlinePaint)
    }

    /** Ink glyph on light fills, white glyph on dark fills so the symbol keeps contrast. */
    private fun glyphColorForFill(fill: Int): Int {
        val r = ((fill ushr 16) and 0xFF) / 255f
        val g = ((fill ushr 8) and 0xFF) / 255f
        val b = (fill and 0xFF) / 255f
        val luminance = 0.2126f * r + 0.7152f * g + 0.0722f * b
        return if (luminance < 0.42f) WHITE else COLOR_INK
    }

    /**
     * Draws icon paths (24×24 viewport) centred on ([centerX], [centerY]) scaled into a [box]-sized
     * square. Stroke paths are drawn with a 2-unit round-capped stroke, filled paths filled.
     */
    internal fun drawIconGlyph(
        canvas: Canvas,
        paths: List<IconPath>,
        color: Int,
        centerX: Float,
        centerY: Float,
        box: Float
    ) {
        val scale = box / 24f
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(color)
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(color)
        }
        canvas.save()
        canvas.translate(centerX - box / 2f, centerY - box / 2f)
        canvas.scale(scale, scale)
        for (iconPath in paths) {
            val path = try {
                PathParser.createPathFromPathData(iconPath.data)
            } catch (_: Throwable) {
                null
            } ?: continue
            canvas.drawPath(path, if (iconPath.filled) fillPaint else strokePaint)
        }
        canvas.restore()
    }

    /**
     * Signage driver cursor: a cream/white disc with an ink ring and the Lucide "navigation" arrow
     * (ISC licence) in sign blue, rotated so its tip points up (heading 0 = north; the map layer
     * rotates it to the driver's heading).
     */
    fun createCursorIcon(): Bitmap = createCursorIcon(night = false)

    fun createCursorIcon(night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val discColor = if (night) COLOR_CURSOR_DISC_NIGHT else COLOR_CURSOR_DISC_DAY
        val ringColor = if (night) COLOR_CURSOR_RING_NIGHT else COLOR_CURSOR_RING_DAY

        // Cream/white disc with the ink ring.
        val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(discColor)
        }
        canvas.drawCircle(SIZE / 2f, SIZE / 2f, 44f, disc)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(ringColor)
            strokeWidth = 3f
        }
        canvas.drawCircle(SIZE / 2f, SIZE / 2f, 44f, ring)

        val paths = com.radarway.app.ui.AppGlyphPaths.BY_NAME["NAVIGATE"]
        if (paths.isNullOrEmpty()) return bitmap
        val box = 52f
        val scale = box / 24f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(COLOR_CURSOR_ARROW)
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(ringColor)
            strokeWidth = 2.2f
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
        canvas.save()
        canvas.translate(SIZE / 2f, SIZE / 2f)
        // Lucide "navigation" points up-right; bring the tip to the top (north).
        canvas.rotate(-45f)
        canvas.translate(-box / 2f, -box / 2f)
        canvas.scale(scale, scale)
        for (iconPath in paths) {
            val path = try {
                PathParser.createPathFromPathData(iconPath.data)
            } catch (_: Throwable) {
                null
            } ?: continue
            canvas.drawPath(path, fill)
            canvas.drawPath(path, stroke)
        }
        canvas.restore()
        return bitmap
    }

    /**
     * Signage radar badge: ink plate with the kind code and a camera glyph in sign yellow (day) or
     * cream (night). Unknown codes get the "?" label on the same ink plate.
     */
    fun createRadarIcon(kindCode: String?): Bitmap = createRadarIcon(kindCode, night = false)

    fun createRadarIcon(kindCode: String?, night: Boolean): Bitmap {
        val code = kindCode?.trim()?.uppercase().orEmpty()
        return createRadarIconWithLabel(code.ifEmpty { "?" }, radarColorForCode(code), night)
    }

    /** Ink badge with arbitrary label text; used for the radar markers. */
    fun createRadarIconWithLabel(text: String, color: Int): Bitmap =
        createRadarIconWithLabel(text, color, night = false)

    @Suppress("UNUSED_PARAMETER")
    fun createRadarIconWithLabel(text: String, color: Int, night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val glyphColor = if (night) COLOR_RADAR_GLYPH_NIGHT else COLOR_RADAR_GLYPH_DAY
        val rect = RectF(14f, 14f, SIZE - 14f, SIZE - 14f)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(COLOR_RADAR_FILL)
        }
        canvas.drawRoundRect(rect, 18f, 18f, fill)
        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(glyphColor)
            strokeWidth = 4f
        }
        canvas.drawRoundRect(rect, 18f, 18f, border)

        // Camera glyph (Lucide "cctv") in the upper half.
        drawIconGlyph(
            canvas,
            IncidentIconPaths.BY_TYPE[AlertType.FIXED_CAMERA] ?: emptyList(),
            glyphColor,
            centerX = 48f,
            centerY = 38f,
            box = 36f
        )

        // Kind label underneath.
        val label = text.uppercase().take(4)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = glyphColor
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (label.length <= 2) 26f else 18f
        }
        canvas.drawText(label, 48f, 72f, textPaint)
        return bitmap
    }

    /** Signage destination pin: sign-blue pin with ink outline and a cream/white centre dot. */
    fun createDestinationIcon(): Bitmap = createDestinationIcon(night = false)

    fun createDestinationIcon(night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val pinColor = if (night) COLOR_DESTINATION_NIGHT else COLOR_DESTINATION_DAY
        val outlineColor = if (night) COLOR_OUTLINE_NIGHT else COLOR_INK
        val dotColor = if (night) COLOR_CURSOR_DISC_NIGHT else COLOR_CURSOR_DISC_DAY
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(pinColor)
        }
        canvas.drawCircle(48f, 82f, 12f, fill)
        val pin = Path().apply {
            moveTo(48f, 8f)
            cubicTo(66f, 8f, 78f, 22f, 78f, 40f)
            cubicTo(78f, 58f, 62f, 72f, 48f, 90f)
            cubicTo(34f, 72f, 18f, 58f, 18f, 40f)
            cubicTo(18f, 22f, 30f, 8f, 48f, 8f)
            close()
        }
        canvas.drawPath(pin, fill)
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(outlineColor)
            strokeWidth = 5f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(pin, outline)
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(dotColor)
        }
        canvas.drawCircle(48f, 40f, 11f, dot)
        return bitmap
    }

    // --- fuel price plate ------------------------------------------------------------------

    /**
     * Signage price plate for a fuel station: solid plate (white by day, ink by night, using the same
     * palette as the other markers), 2 dp ink outline, a hard ink copy offset bottom-right, the
     * station's price in big bold ink text ("1.852") and the fuel name in small uppercase above it
     * ("GAZOLE"). Not square: the width follows the text up to a cap.
     *
     * The bitmap keeps a fixed size ([FUEL_ICON_WIDTH] × [FUEL_ICON_HEIGHT]) with the content
     * centred so the map layer's `iconSize` zoom stops behave predictably whatever the text length.
     */
    fun createFuelPriceIcon(fuelLabel: String, priceText: String, night: Boolean = false): Bitmap {
        val bitmap = Bitmap.createBitmap(FUEL_ICON_WIDTH, FUEL_ICON_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val plate = RectF(8f, 8f, 194f, 92f)
        val radius = 18f
        val cx = plate.centerX()

        // Hard shadow: solid ink copy offset bottom-right behind the plate.
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(if (night) COLOR_OUTLINE_NIGHT else COLOR_INK)
        }
        val shadowRect = RectF(plate.left + 5f, plate.top + 5f, plate.right + 5f, plate.bottom + 5f)
        canvas.drawRoundRect(shadowRect, radius, radius, shadow)

        // Plate: white by day, dark ink-grey by night, with a 5 px ink / cream outline.
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(if (night) COLOR_FUEL_NIGHT_PLATE else WHITE)
        }
        canvas.drawRoundRect(plate, radius, radius, fill)
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(if (night) COLOR_CREAM else COLOR_INK)
            strokeWidth = 5f
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawRoundRect(plate, radius, radius, outline)

        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

        // Fuel name: small uppercase bold above the price.
        val label = fuelLabel.trim().uppercase().take(FUEL_LABEL_MAX_CHARS)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (night) COLOR_FUEL_LABEL_NIGHT else COLOR_FUEL_LABEL_DAY
            textAlign = Paint.Align.CENTER
            typeface = bold
            textSize = 17f
        }
        val labelCy = 25f
        val labelBaseline = labelCy - (labelPaint.ascent() + labelPaint.descent()) / 2f
        canvas.drawText(label, cx, labelBaseline, labelPaint)

        // Price: big bold ink (day) / cream (night), centred in the lower part of the plate.
        val pricePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (night) COLOR_CREAM else COLOR_INK
            textAlign = Paint.Align.CENTER
            typeface = bold
            textSize = 42f
        }
        val priceCy = 61f
        val priceBaseline = priceCy - (pricePaint.ascent() + pricePaint.descent()) / 2f
        canvas.drawText(priceText.trim(), cx, priceBaseline, pricePaint)
        return bitmap
    }

    // --- upcoming manoeuvre ----------------------------------------------------------------

    /**
     * Marker image id for a Valhalla maneuver [type]: 0/1-3/7/8/17/22 straight, 9/23-24 slight
     * turns, 10-16 turns/U-turns, 18-21 ramp/exit left-right, 25/37/38 merge, 26-27 roundabout;
     * anything else is drawn straight.
     */
    fun markerIconId(type: Int): String = when (type) {
        9, 23 -> MarkerImages.MANEUVER_SLIGHT_RIGHT
        10, 18, 20 -> MarkerImages.MANEUVER_RIGHT
        11 -> MarkerImages.MANEUVER_SHARP_RIGHT
        12, 13 -> MarkerImages.MANEUVER_UTURN
        14 -> MarkerImages.MANEUVER_SHARP_LEFT
        15, 19, 21 -> MarkerImages.MANEUVER_LEFT
        16, 24 -> MarkerImages.MANEUVER_SLIGHT_LEFT
        25, 37, 38 -> MarkerImages.MANEUVER_MERGE
        26, 27 -> MarkerImages.MANEUVER_ROUNDABOUT
        else -> MarkerImages.MANEUVER_STRAIGHT
    }

    /**
     * Upcoming-manoeuvre marker: a chunky Signage turn arrow painted over the route, as wide as the
     * route line itself (see [MANEUVER_STROKE_PX] — the map layer sizes the icon so the stroke
     * matches the line width), transparent background with a thin outline. [kind] is the suffix
     * of `rw_maneuver_<kind>`; unknown kinds draw the straight arrow. The map layer rotates it to
     * the approach road's heading (`rotation` property), so the stem follows the road being
     * driven and the head shows the turn.
     */
    fun createManeuverIcon(kind: String): Bitmap = createManeuverIcon(kind, night = false)

    fun createManeuverIcon(kind: String, night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(MANEUVER_SIZE, MANEUVER_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fillColor = if (night) COLOR_TURN_ARROW_NIGHT else COLOR_TURN_ARROW_DAY
        val outlineColor = if (night) COLOR_TURN_OUTLINE_NIGHT else COLOR_TURN_OUTLINE_DAY
        // Thin outline (route casing colour) slightly wider than the arrow, then the fill on top.
        drawArrow(canvas, kind, outlineColor, MANEUVER_STROKE_PX + 7f)
        drawArrow(canvas, kind, fillColor, MANEUVER_STROKE_PX)
        return bitmap
    }

    /** Draws the chunky arrow glyph for [kind] on the 96 px manoeuvre canvas with [strokeWidth]. */
    private fun drawArrow(canvas: Canvas, kind: String, color: Int, strokeWidth: Float) {
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(color)
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(color)
        }
        // Arrowhead a little wider and longer than the stem so it reads as an arrow at a glance.
        val headLen = strokeWidth * 1.25f
        val headHalf = strokeWidth * 0.95f
        when (kind) {
            "left" -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(70f, 96f, 70f, 54f, 8f, 54f), headLen, headHalf)
            "right" -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(26f, 96f, 26f, 54f, 88f, 54f), headLen, headHalf)
            "slight_left" -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(66f, 96f, 66f, 72f, 30f, 34f), headLen, headHalf)
            "slight_right" -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(30f, 96f, 30f, 72f, 66f, 34f), headLen, headHalf)
            "sharp_left" -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(70f, 96f, 70f, 62f, 16f, 46f), headLen, headHalf)
            "sharp_right" -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(26f, 96f, 26f, 62f, 80f, 46f), headLen, headHalf)
            "uturn" -> drawUturnArrow(canvas, stroke, fill, strokeWidth, headLen, headHalf)
            "roundabout" -> drawRoundaboutArrow(canvas, stroke, fill, strokeWidth, headLen, headHalf)
            "merge" -> drawMergeArrow(canvas, stroke, fill, strokeWidth, headLen, headHalf)
            else -> drawArrowPolyline(canvas, stroke, fill, floatArrayOf(48f, 96f, 48f, 8f), headLen, headHalf)
        }
    }

    /** Polyline `[x0, y0, x1, y1, …]` stroked in white with a filled arrowhead at its last point. */
    private fun drawArrowPolyline(
        canvas: Canvas,
        stroke: Paint,
        fill: Paint,
        pts: FloatArray,
        headLen: Float,
        headHalf: Float
    ) {
        val n = pts.size / 2
        if (n < 2) return
        val tipX = pts[(n - 1) * 2]
        val tipY = pts[(n - 1) * 2 + 1]
        val prevX = pts[(n - 2) * 2]
        val prevY = pts[(n - 2) * 2 + 1]
        var dx = tipX - prevX
        var dy = tipY - prevY
        val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len < 0.001f) return
        dx /= len
        dy /= len
        // End the stroke inside the arrowhead so the round cap never pokes past the tip.
        val baseX = tipX - dx * headLen * 0.8f
        val baseY = tipY - dy * headLen * 0.8f
        val path = Path()
        path.moveTo(pts[0], pts[1])
        for (i in 1 until n - 1) path.lineTo(pts[i * 2], pts[i * 2 + 1])
        path.lineTo(baseX, baseY)
        canvas.drawPath(path, stroke)
        drawArrowHead(canvas, fill, tipX, tipY, dx, dy, headLen, headHalf)
    }

    /** Filled triangular arrowhead with its tip at ([tipX], [tipY]) pointing along ([dirX], [dirY]). */
    private fun drawArrowHead(
        canvas: Canvas,
        fill: Paint,
        tipX: Float,
        tipY: Float,
        dirX: Float,
        dirY: Float,
        length: Float,
        halfWidth: Float
    ) {
        val len = kotlin.math.hypot(dirX.toDouble(), dirY.toDouble()).toFloat()
        if (len < 0.0001f) return
        val ux = dirX / len
        val uy = dirY / len
        val baseX = tipX - ux * length
        val baseY = tipY - uy * length
        val head = Path()
        head.moveTo(tipX, tipY)
        head.lineTo(baseX - uy * halfWidth, baseY + ux * halfWidth)
        head.lineTo(baseX + uy * halfWidth, baseY - ux * halfWidth)
        head.close()
        canvas.drawPath(head, fill)
    }

    private fun drawUturnArrow(
        canvas: Canvas,
        stroke: Paint,
        fill: Paint,
        strokeWidth: Float,
        headLen: Float,
        headHalf: Float
    ) {
        // Chunky U: up the left leg, across the top, down the right leg into the arrowhead.
        val left = 38f
        val right = 62f
        val top = 36f
        val path = Path().apply {
            moveTo(left, 96f)
            lineTo(left, top)
            lineTo(right, top)
            lineTo(right, 68f)
        }
        canvas.drawPath(path, stroke)
        drawArrowHead(canvas, fill, right, 94f, 0f, 1f, headLen, headHalf.coerceAtMost(27f))
    }

    private fun drawRoundaboutArrow(
        canvas: Canvas,
        stroke: Paint,
        fill: Paint,
        strokeWidth: Float,
        headLen: Float,
        headHalf: Float
    ) {
        // Entry stem from the bottom, then a ring with an arrowhead at its end.
        canvas.drawLine(48f, 96f, 48f, 74f, stroke)
        val ring = Path()
        ring.addArc(RectF(24f, 20f, 72f, 68f), 150f, 250f)
        canvas.drawPath(ring, stroke)
        // End of the arc at 40° (bottom-right of the ring); tangent points down-left.
        val angle = Math.toRadians(40.0)
        val ex = (48f + 24f * Math.cos(angle)).toFloat()
        val ey = (44f + 24f * Math.sin(angle)).toFloat()
        val tx = (-Math.sin(angle)).toFloat()
        val ty = Math.cos(angle).toFloat()
        drawArrowHead(
            canvas, fill,
            ex + tx * headLen * 0.55f, ey + ty * headLen * 0.55f,
            tx, ty, headLen, headHalf.coerceAtMost(28f)
        )
    }

    private fun drawMergeArrow(
        canvas: Canvas,
        stroke: Paint,
        fill: Paint,
        strokeWidth: Float,
        headLen: Float,
        headHalf: Float
    ) {
        // Two thinner side lanes converging into the straight-ahead arrow.
        val thin = Paint(stroke).apply { this.strokeWidth = strokeWidth * 0.42f }
        canvas.drawLine(20f, 92f, 38f, 48f, thin)
        canvas.drawLine(76f, 92f, 58f, 48f, thin)
        drawArrowPolyline(canvas, stroke, fill, floatArrayOf(48f, 96f, 48f, 14f), headLen, headHalf)
    }

    /** Generic fallback alert marker (signage roundel with "?"). */
    fun createFallbackAlertIcon(): Bitmap = createFallbackAlertIcon(night = false)

    @Suppress("UNUSED_PARAMETER")
    fun createFallbackAlertIcon(night: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            setColor(COLOR_OTHER)
        }
        canvas.drawCircle(48f, 48f, 42f, fill)
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            setColor(COLOR_INK)
            strokeWidth = 2f
        }
        canvas.drawCircle(48f, 48f, 42f, ring)
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            setColor(glyphColorForFill(COLOR_OTHER))
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 50f
        }
        val baseline = 48f - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("?", 48f, baseline, textPaint)
        return bitmap
    }

    // --- registration ----------------------------------------------------------------------

    /**
     * Registers every marker image id in [MarkerImages.ALL_IDS] on [style] for the Signage day
     * palette. See the night-aware overload for the inverted-ink variant.
     */
    fun registerMarkerImages(style: Style) = registerMarkerImages(style, night = false)

    /**
     * Registers every marker image id in [MarkerImages.ALL_IDS] on [style], using the Signage
     * daylight marker palette when [night] is false and the night variant when true.
     *
     * Safe to call more than once: a failed `addImage` for an id that already exists is ignored so
     * a style reload can never crash the map.
     */
    fun registerMarkerImages(style: Style, night: Boolean) {
        for (id in MarkerImages.ALL_IDS) {
            val bitmap = bitmapForId(id, night) ?: continue
            try {
                style.addImage(id, bitmap)
            } catch (t: Throwable) {
                // Duplicate id or a style that went away mid-registration: not fatal.
            }
        }
    }

    /** Builds the bitmap backing [id] with the day marker palette, or null when unknown. */
    fun bitmapForId(id: String): Bitmap? = bitmapForId(id, night = false)

    /** Builds the bitmap backing [id] with the day/night Signage marker palette, or null when unknown. */
    fun bitmapForId(id: String, night: Boolean): Bitmap? {
        if (id == MarkerImages.CURSOR) return createCursorIcon(night)
        if (id == MarkerImages.DESTINATION) return createDestinationIcon(night)
        if (id == MarkerImages.ALERT_FALLBACK) return createFallbackAlertIcon(night)
        if (id.startsWith(MarkerImages.TYPE_PREFIX)) {
            return typeBitmapForId(id, night)
        }
        if (id.startsWith(MarkerImages.ALERT_PREFIX)) {
            return alertBitmapForId(id, night)
        }
        if (id.startsWith(MarkerImages.RADAR_PREFIX)) {
            val code = id.removePrefix(MarkerImages.RADAR_PREFIX)
            return createRadarIcon(code, night)
        }
        if (id.startsWith(MarkerImages.MANEUVER_PREFIX)) {
            return createManeuverIcon(id.removePrefix(MarkerImages.MANEUVER_PREFIX), night)
        }
        return null
    }

    /** `rw_type_<alert type code>[_<level>|_hidden]` → incident marker with the type's icon. */
    private fun typeBitmapForId(id: String, night: Boolean): Bitmap? {
        val rest = id.removePrefix(MarkerImages.TYPE_PREFIX)
        if (rest.endsWith(MarkerImages.TYPE_HIDDEN_SUFFIX)) {
            val code = rest.removeSuffix(MarkerImages.TYPE_HIDDEN_SUFFIX)
            val type = AlertType.entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: return null
            return createIncidentMarkerIcon(type, null, night, hidden = true)
        }
        var code = rest
        var level: ProximityLevel? = null
        for (candidate in ProximityLevel.entries) {
            val suffix = "_" + candidate.name.lowercase()
            if (rest.endsWith(suffix)) {
                code = rest.removeSuffix(suffix)
                level = candidate
                break
            }
        }
        val type = AlertType.entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: return null
        return createIncidentMarkerIcon(type, level, night)
    }

    private fun alertBitmapForId(id: String, night: Boolean): Bitmap? {
        val rest = id.removePrefix(MarkerImages.ALERT_PREFIX) // e.g. "road_hazard_orange"
        // Strip the optional trailing level suffix.
        var categoryName = rest
        var level: ProximityLevel? = null
        for (candidate in ProximityLevel.entries) {
            val suffix = "_" + candidate.name.lowercase()
            if (rest.endsWith(suffix)) {
                categoryName = rest.removeSuffix(suffix)
                level = candidate
                break
            }
        }
        val category = AlertCategory.entries.firstOrNull { it.name.lowercase() == categoryName }
            ?: return null
        return createCategoryMarkerIcon(category, level, night)
    }
}

/**
 * Image ids registered by [MapSymbols.registerMarkerImages].
 *
 * Alert ids: `rw_alert_<category>` and `rw_alert_<category>_<level>` for all 7 categories
 * (`police`, `camera`, `accident`, `road_hazard`, `weather`, `traffic`, `other`) × 5 level states
 * (no suffix, `_green`, `_yellow`, `_orange`, `_red`). Radar ids: `rw_radar_<kindcode>` for the 7
 * coded kinds plus `rw_radar_other`. Plus `rw_cursor` and the generic `rw_alert` fallback.
 */
object MarkerImages {
    const val CURSOR: String = "rw_cursor"
    const val DESTINATION: String = "rw_dest"
    const val ALERT_PREFIX: String = "rw_alert_"
    const val ALERT_FALLBACK: String = "rw_alert"
    /** Per-incident-type markers: `rw_type_<type code>[_<level>]` (icon = Lucide incident glyph). */
    const val TYPE_PREFIX: String = "rw_type_"
    /** Greyed-out duplicate markers: `rw_type_<type code>_hidden`. */
    const val TYPE_HIDDEN_SUFFIX: String = "_hidden"
    const val RADAR_PREFIX: String = "rw_radar_"
    const val RADAR_FALLBACK: String = "rw_radar_other"

    /** Upcoming-manoeuvre arrow ids: `rw_maneuver_<kind>`. */
    const val MANEUVER_PREFIX: String = "rw_maneuver_"

    /**
     * Fuel price plate ids: `rw_fuel_<fuel code>_<price digits>` (e.g. `rw_fuel_gazole_1852`).
     * Registered at runtime by the map controller from [fuelIconSpecs] — never in [ALL_IDS].
     */
    const val FUEL_PREFIX: String = "rw_fuel_"
    const val MANEUVER_STRAIGHT: String = MANEUVER_PREFIX + "straight"
    const val MANEUVER_LEFT: String = MANEUVER_PREFIX + "left"
    const val MANEUVER_RIGHT: String = MANEUVER_PREFIX + "right"
    const val MANEUVER_SLIGHT_LEFT: String = MANEUVER_PREFIX + "slight_left"
    const val MANEUVER_SLIGHT_RIGHT: String = MANEUVER_PREFIX + "slight_right"
    const val MANEUVER_SHARP_LEFT: String = MANEUVER_PREFIX + "sharp_left"
    const val MANEUVER_SHARP_RIGHT: String = MANEUVER_PREFIX + "sharp_right"
    const val MANEUVER_UTURN: String = MANEUVER_PREFIX + "uturn"
    const val MANEUVER_ROUNDABOUT: String = MANEUVER_PREFIX + "roundabout"
    const val MANEUVER_MERGE: String = MANEUVER_PREFIX + "merge"

    /** Every manoeuvre arrow id registered by [MapSymbols.registerMarkerImages]. */
    val MANEUVER_IDS: List<String> = listOf(
        MANEUVER_STRAIGHT,
        MANEUVER_LEFT,
        MANEUVER_RIGHT,
        MANEUVER_SLIGHT_LEFT,
        MANEUVER_SLIGHT_RIGHT,
        MANEUVER_SHARP_LEFT,
        MANEUVER_SHARP_RIGHT,
        MANEUVER_UTURN,
        MANEUVER_ROUNDABOUT,
        MANEUVER_MERGE
    )

    /** `rw_type_<code>[_<level>|_hidden]` for every [AlertType] × level combination (31 types + UNKNOWN). */
    val TYPE_IDS: List<String> = buildList {
        for (type in AlertType.entries) {
            val code = type.code.lowercase()
            add(TYPE_PREFIX + code)
            add(TYPE_PREFIX + code + TYPE_HIDDEN_SUFFIX)
            for (level in ProximityLevel.entries) {
                add(TYPE_PREFIX + code + "_" + level.name.lowercase())
            }
        }
    }

    /** `rw_alert_<category>[_<level>]` for every category × level combination. */
    val ALERT_IDS: List<String> = buildList {
        for (category in AlertCategory.entries) {
            val name = category.name.lowercase()
            add(ALERT_PREFIX + name)
            for (level in ProximityLevel.entries) {
                add(ALERT_PREFIX + name + "_" + level.name.lowercase())
            }
        }
    }

    /** `rw_radar_<kindcode>` for every coded kind plus `rw_radar_other`. */
    val RADAR_IDS: List<String> = buildList {
        for (kind in RadarKind.entries) {
            val code = kind.code.trim().lowercase()
            add(if (code.isEmpty()) RADAR_FALLBACK else RADAR_PREFIX + code)
        }
        add(RADAR_FALLBACK) // dedupe below
    }.distinct()

    /** Every id registered by [MapSymbols.registerMarkerImages], in registration order. */
    val ALL_IDS: List<String> = buildList {
        add(CURSOR)
        add(DESTINATION)
        addAll(TYPE_IDS)
        addAll(ALERT_IDS)
        add(ALERT_FALLBACK)
        addAll(RADAR_IDS)
        addAll(MANEUVER_IDS)
    }.distinct()
}

/** `iconSize` values used by the RadarWayMap layers for the 96 px marker bitmaps. */
object SymbolSizes {
    const val CURSOR: Float = 0.46f
    const val ALERT: Float = 0.42f
    const val RADAR: Float = 0.36f
}
