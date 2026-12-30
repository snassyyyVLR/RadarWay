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
 * Every size and anchor of the car surface HUD, derived once from the surface size and the host
 * safe area. All HUD elements share one scale ([unit] = smaller surface side), one margin, one
 * corner radius and one text hierarchy, so the layout stays coherent on landscape head units
 * and tall surfaces alike.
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
    val radius: Float,
    /** Bottom edge of the HUD panels: above the attribution strip. */
    val contentBottom: Float,
    val tile: Float,
    val distanceText: Float,
    val instructionText: Float,
    val thenText: Float,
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

    /** Clamps the host safe area to the surface bounds (an empty or missing area = the surface). */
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
        val margin = unit * 0.028f
        val gap = unit * 0.020f
        val pad = unit * 0.022f
        val attributionText = unit * 0.019f
        val attributionBaseline = safe.bottom - unit * 0.010f
        val contentBottom = attributionBaseline - attributionText * 1.35f
        val safeWidth = safe.right - safe.left

        val etaClockText = unit * 0.072f
        val etaDetailText = unit * 0.034f
        // "00:00" bold + longest detail line ("888.8 km · 88 min"), padded; the renderer ellipsizes
        // the detail text to this width, so the chip can never be wider.
        val etaMaxWidth = min(
            safeWidth * 0.34f,
            maxOf(etaClockText * 3.2f, etaDetailText * 10.4f) + pad * 2f
        )

        val borderGap = gap
        val availableForTurnCard = (safeWidth - margin * 2f - etaMaxWidth - borderGap).coerceAtLeast(unit * 0.30f)
        val turnCardMaxWidth = min(safeWidth * 0.60f, availableForTurnCard)

        val speedRadius = unit * 0.066f
        val bannerHeight = unit * 0.100f
        // Keep the alert banner clear of the speed dock: roundel + "km/h" + speed digits.
        val speedDockWidth = speedRadius * 2f + unit * 0.175f
        val bannerMaxWidth = (safeWidth - margin * 2f - speedDockWidth - gap).coerceIn(
            unit * 0.20f, safeWidth * 0.48f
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
            radius = unit * 0.030f,
            contentBottom = contentBottom,
            tile = unit * 0.145f,
            distanceText = unit * 0.072f,
            instructionText = unit * 0.040f,
            thenText = unit * 0.032f,
            etaClockText = etaClockText,
            etaDetailText = etaDetailText,
            etaMaxWidth = etaMaxWidth,
            turnCardMaxWidth = turnCardMaxWidth,
            bannerHeight = bannerHeight,
            bannerMaxWidth = bannerMaxWidth,
            bannerText = unit * 0.040f,
            speedRadius = speedRadius,
            speedText = unit * 0.082f,
            speedUnitText = unit * 0.028f,
            attributionText = attributionText,
            attributionBaseline = attributionBaseline
        )
    }
}
