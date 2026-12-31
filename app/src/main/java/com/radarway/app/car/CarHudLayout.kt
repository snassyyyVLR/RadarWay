package com.radarway.app.car

import kotlin.math.min

/** Rectangle in surface pixels (pure, no Android types). */
data class CarBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Every size and anchor of the car surface HUD, derived once from the surface size and the
 * visible area (the host window: the whole surface in normal use, the app's small window in
 * multi-view). The HUD sits in the four corners of that area with one margin, matching the
 * phone's Signage plate system (ink plates, small radii, hard sign shadow, one type hierarchy).
 *
 * Pure Kotlin (no Android types), unit-tested in `CarHudLayoutTest`.
 */
data class CarHudMetrics(
    val unit: Float,
    val safeLeft: Float,
    val safeTop: Float,
    val safeRight: Float,
    val safeBottom: Float,
    val margin: Float,
    val gap: Float,
    val pad: Float,
    /** Signage corner radii: cards (turn board, ETA), inner tiles, small chips. */
    val radius: Float,
    val tileRadius: Float,
    val chipRadius: Float,
    /** Ink outline width and hard sign shadow offset. */
    val outlinePx: Float,
    val shadowPx: Float,
    /** Bottom edge of the HUD panels: above the attribution strip. */
    val contentBottom: Float,
    val tile: Float,
    val distanceText: Float,
    val instructionText: Float,
    val thenLabelText: Float,
    val thenText: Float,
    val etaDurationText: Float,
    val etaDetailText: Float,
    val turnCardMaxWidth: Float,
    val bannerHeight: Float,
    val bannerMaxWidth: Float,
    val bannerText: Float,
    val speedRadius: Float,
    val speedText: Float,
    val speedUnitText: Float,
    val speedDockWidth: Float,
    val attributionText: Float,
    val attributionBaseline: Float
) {
    val contentLeft: Float get() = safeLeft + margin
    val contentTop: Float get() = safeTop + margin
    val contentRight: Float get() = safeRight - margin
    val safeWidth: Float get() = safeRight - safeLeft
    val attributionCenterX: Float get() = (safeLeft + safeRight) / 2f
}

object CarHudLayout {

    /** Clamps the host visible area to the surface bounds (an empty or missing area = the surface). */
    fun safeArea(width: Int, height: Int, left: Int, top: Int, right: Int, bottom: Int): CarBox {
        if (width <= 0 || height <= 0) return CarBox(0f, 0f, 1f, 1f)
        val l = left.coerceIn(0, width - 1).toFloat()
        val t = top.coerceIn(0, height - 1).toFloat()
        val r = right.coerceIn(l.toInt() + 1, width).toFloat()
        val b = bottom.coerceIn(t.toInt() + 1, height).toFloat()
        return CarBox(l, t, r, b)
    }

    fun metrics(width: Int, height: Int, safeLeft: Int, safeTop: Int, safeRight: Int, safeBottom: Int): CarHudMetrics {
        val safe = safeArea(width, height, safeLeft, safeTop, safeRight, safeBottom)
        val unit = min(width, height).toFloat().coerceAtLeast(1f)
        val margin = unit * 0.026f
        val gap = unit * 0.020f
        val pad = unit * 0.020f
        val attributionText = unit * 0.018f
        val attributionBaseline = safe.bottom - unit * 0.009f
        val contentBottom = attributionBaseline - attributionText * 1.40f
        val safeWidth = safe.right - safe.left

        val etaDurationText = unit * 0.034f
        val etaDetailText = unit * 0.028f
        val turnCardMaxWidth = min(safeWidth * 0.60f, safeWidth - margin * 2f)

        val speedRadius = unit * 0.062f
        val speedDockWidth = speedRadius * 2f + unit * 0.185f
        val bannerHeight = unit * 0.104f
        val bannerMaxWidth = (safeWidth - margin * 2f - speedDockWidth - gap).coerceIn(
            unit * 0.20f, safeWidth * 0.46f
        )

        return CarHudMetrics(
            unit = unit,
            safeLeft = safe.left,
            safeTop = safe.top,
            safeRight = safe.right,
            safeBottom = safe.bottom,
            margin = margin,
            gap = gap,
            pad = pad,
            radius = unit * 0.012f,
            tileRadius = unit * 0.010f,
            chipRadius = unit * 0.008f,
            outlinePx = maxOf(2f, unit * 0.0034f),
            shadowPx = maxOf(2f, unit * 0.0045f),
            contentBottom = contentBottom,
            tile = unit * 0.150f,
            distanceText = unit * 0.074f,
            instructionText = unit * 0.038f,
            thenLabelText = unit * 0.020f,
            thenText = unit * 0.030f,
            etaDurationText = etaDurationText,
            etaDetailText = etaDetailText,
            turnCardMaxWidth = turnCardMaxWidth,
            bannerHeight = bannerHeight,
            bannerMaxWidth = bannerMaxWidth,
            bannerText = unit * 0.040f,
            speedRadius = speedRadius,
            speedText = unit * 0.078f,
            speedUnitText = unit * 0.026f,
            speedDockWidth = speedDockWidth,
            attributionText = attributionText,
            attributionBaseline = attributionBaseline
        )
    }
}

/** Vertical rows of the turn board, relative to the board's text block (top = 0). */
data class CarTurnBoardRows(
    val distanceTop: Float,
    val distanceHeight: Float,
    val instructionTop: Float,
    val instructionLineHeight: Float,
    val thenTop: Float,
    val thenHeight: Float,
    val etaTop: Float,
    val etaHeight: Float,
    val totalHeight: Float
)

/**
 * Pure vertical layout of the Signage turn board: distance chip/line, instruction lines, the
 * "then" row and the ETA row, in that order, each starting after the previous one ended.
 * Extracted so row overlap (0.26-hotfix-8's then-row / ETA-row collision) is unit-tested.
 */
object CarTurnBoardLayout {
    fun rows(
        offRoute: Boolean,
        instructionLines: Int,
        hasThen: Boolean,
        hasEta: Boolean,
        m: CarHudMetrics
    ): CarTurnBoardRows {
        val distH = if (offRoute) m.thenLabelText * 1.75f else m.distanceText * 1.08f
        val lineH = m.instructionText * 1.28f
        val instrH = instructionLines.coerceAtLeast(1) * lineH
        val thenGap = if (hasThen) m.unit * 0.020f else 0f
        val thenH = if (hasThen) maxOf(m.thenText * 1.35f, m.thenLabelText * 1.3f) else 0f
        val etaGap = if (hasEta) m.unit * 0.020f else 0f
        val etaH = if (hasEta) maxOf(m.etaDurationText, m.etaDetailText) * 1.35f else 0f
        val instrTop = distH
        val thenTop = instrTop + instrH + thenGap
        val etaTop = thenTop + thenH + etaGap
        return CarTurnBoardRows(
            distanceTop = 0f,
            distanceHeight = distH,
            instructionTop = instrTop,
            instructionLineHeight = lineH,
            thenTop = thenTop,
            thenHeight = thenH,
            etaTop = etaTop,
            etaHeight = etaH,
            totalHeight = etaTop + etaH
        )
    }
}
