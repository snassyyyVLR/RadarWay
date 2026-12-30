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
    val etaLabelText: Float,
    val etaClockText: Float,
    val etaDetailText: Float,
    val etaMaxWidth: Float,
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

        val etaClockText = unit * 0.062f
        val etaDetailText = unit * 0.030f
        val etaLabelText = unit * 0.019f
        // Longest realistic content ("00:00" Black, "888.8 km · 88 min" bold), padded; the
        // renderer ellipsizes to this width so the chip can never be wider.
        val etaMaxWidth = min(
            safeWidth * 0.32f,
            maxOf(etaClockText * 3.2f, etaDetailText * 10.4f, etaLabelText * 5f) + pad * 2f
        )

        val availableForTurnCard = (safeWidth - margin * 2f - etaMaxWidth - gap).coerceAtLeast(unit * 0.30f)
        val turnCardMaxWidth = min(safeWidth * 0.58f, availableForTurnCard)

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
            etaLabelText = etaLabelText,
            etaClockText = etaClockText,
            etaDetailText = etaDetailText,
            etaMaxWidth = etaMaxWidth,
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
