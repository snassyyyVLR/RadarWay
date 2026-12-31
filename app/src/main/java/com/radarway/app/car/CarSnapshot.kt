package com.radarway.app.car

import com.radarway.app.core.Geo
import com.radarway.app.core.LatLon
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Camera specification of one rendered base-map snapshot: the ground point drawn at the bitmap
 * centre, its heading-up bearing and ground scale, the logical surface area it covers
 * ([widthPx] × [heightPx], larger than the surface by the overscan margin) and the size of the
 * bitmap MapLibre actually rendered.
 *
 * The snapshot is rendered once, then re-used for many frames: each frame blits the bitmap
 * translated / rotated / scaled so it stays aligned with the live [CarView]. A new snapshot is
 * requested early ([prefetchDue], while the current one still covers the screen) and urgently
 * only when the live view actually leaves the covered area ([needsRefresh]).
 *
 * Pure Kotlin (no Android types), unit-tested in `CarSnapshotTest`.
 */
data class CarSnapshotSpec(
    val centre: LatLon,
    val bearingDeg: Double,
    val metersPerPixel: Double,
    val widthPx: Float,
    val heightPx: Float,
    val bitmapWidth: Int,
    val bitmapHeight: Int
)

/**
 * Placement of one [CarSnapshotSpec] on the surface while the live view is [CarView]:
 * the snapshot's centre lands at ([anchorX], [anchorY]) on the surface, its pixels are rotated
 * by [rotationDeg] (clockwise, canvas convention) and scaled by [scale].
 */
data class CarSnapshotTransform(
    val anchorX: Float,
    val anchorY: Float,
    val rotationDeg: Float,
    val scale: Float
)

object CarSnapshots {
    /** Bearing drift tolerated before a new snapshot is requested. */
    const val MAX_BEARING_DRIFT_DEG = 7.0
    /** Scale drift tolerated (either way) before a new snapshot is requested. */
    const val MAX_SCALE_DRIFT = 1.22
    /** Overscan margin added on every edge in follow mode, as a fraction of the smaller surface side. */
    const val MARGIN_FRACTION = 0.16
    /**
     * Overscan margin while the user is panning / zooming: a bigger margin means a drag can run
     * for longer before the next (expensive) snapshot is needed.
     */
    const val MANUAL_MARGIN_FRACTION = 0.38
    /** Longest side of the rendered bitmap; bigger surfaces are rendered smaller and upscaled. */
    const val LONG_SIDE_CAP_PX = 1600
    /** Minimum snapshot size in pixels. */
    const val MIN_EDGE_PX = 64
    /** Fraction of the overscan margin left before a fresh snapshot is prefetched. */
    const val PREFETCH_MARGIN_FRACTION = 0.30f

    /** Overscan margin in surface pixels for a view of [width] × [height]. */
    fun marginPx(width: Int, height: Int, manual: Boolean = false): Int {
        val fraction = if (manual) MANUAL_MARGIN_FRACTION else MARGIN_FRACTION
        return max(8, (min(width, height) * fraction).roundToInt())
    }

    /** Logical area covered by the snapshot (view + overscan on every edge). */
    fun logicalSize(width: Int, height: Int, manual: Boolean = false): Pair<Float, Float> {
        val m = marginPx(width, height, manual).toFloat()
        return (width + 2f * m) to (height + 2f * m)
    }

    /**
     * W×H of the area the snapshot must cover: always the **whole surface**, so the base map
     * fills the screen even when the host reports a smaller visible area (e.g. the idle
     * NavigationTemplate message card on the left — the host paints its card over our map
     * instead of leaving half the surface blank). The visible area still anchors the view
     * centre ([CarView.viewport]) and the HUD.
     */
    private fun areaSize(view: CarView, width: Int, height: Int): Pair<Int, Int> = width to height

    /** Bitmap size of the snapshot: the logical area, capped to [LONG_SIDE_CAP_PX]. */
    fun bitmapSize(logicalWidth: Float, logicalHeight: Float): Pair<Int, Int> {
        val longSide = max(logicalWidth, logicalHeight).coerceAtLeast(1f)
        val scale = min(1f, LONG_SIDE_CAP_PX / longSide)
        val bw = max(MIN_EDGE_PX, ceil(logicalWidth * scale).toInt())
        val bh = max(MIN_EDGE_PX, ceil(logicalHeight * scale).toInt())
        return bw to bh
    }

    /**
     * Builds the spec for a new snapshot of the live [view] at a surface of [width] × [height].
     * The snapshot centre is the ground point the live projection draws at the **surface**
     * centre (not the view centre — those differ when the visible area is an offset window),
     * so the bitmap covers the whole surface no matter where the viewport anchor sits.
     */
    fun specFor(view: CarView, width: Int, height: Int, manual: Boolean = false): CarSnapshotSpec {
        val (aw, ah) = areaSize(view, width, height)
        val (lw, lh) = logicalSize(aw, ah, manual)
        val (bw, bh) = bitmapSize(lw, lh)
        val proj = CarProjection(
            view.centre, view.bearingDeg, view.metersPerPixel,
            width.toFloat(), height.toFloat(), viewport = view.viewport
        )
        val rightM = (width / 2f - proj.anchorX) * view.metersPerPixel
        val forwardM = -(height / 2f - proj.anchorY) * view.metersPerPixel
        val centre = if (rightM == 0.0 && forwardM == 0.0) {
            view.centre
        } else {
            CarProjection.offsetMeters(view.centre, view.bearingDeg, rightM, forwardM)
        }
        return CarSnapshotSpec(
            centre = centre,
            bearingDeg = view.bearingDeg,
            metersPerPixel = view.metersPerPixel,
            widthPx = lw,
            heightPx = lh,
            bitmapWidth = bw,
            bitmapHeight = bh
        )
    }

    /**
     * MapLibre zoom for the snapshot bitmap: the bitmap covers [widthPx] logical pixels at
     * [metersPerPixel], so one bitmap pixel covers `metersPerPixel * widthPx / bitmapWidth`.
     */
    fun bitmapZoom(spec: CarSnapshotSpec): Double {
        val bitmapMpp = spec.metersPerPixel * (spec.widthPx / spec.bitmapWidth.toFloat())
        return CarProjection.zoomFor(spec.centre.lat, bitmapMpp)
    }

    /**
     * Smallest distance (logical snapshot pixels) between the live area's four corners (the
     * visible viewport when set, else the whole surface) and the snapshot's edges; negative
     * when any corner is outside the snapshot.
     */
    private fun minEdgePx(spec: CarSnapshotSpec, view: CarView, width: Int, height: Int): Float {
        // Logical snapshot pixel of the live view's centre ground point.
        val eastC = (view.centre.lon - spec.centre.lon) *
            cos(Math.toRadians(spec.centre.lat)) * CarProjection.METERS_PER_DEG_LAT
        val northC = (view.centre.lat - spec.centre.lat) * CarProjection.METERS_PER_DEG_LAT
        val hs = Math.toRadians(spec.bearingDeg)
        val rightC = eastC * cos(hs) - northC * sin(hs)
        val forwardC = eastC * sin(hs) + northC * cos(hs)
        val cx = spec.widthPx / 2f + (rightC / spec.metersPerPixel).toFloat()
        val cy = spec.heightPx / 2f - (forwardC / spec.metersPerPixel).toFloat()

        val proj = CarProjection(
            view.centre, view.bearingDeg, view.metersPerPixel,
            width.toFloat(), height.toFloat(), viewport = view.viewport
        )
        // The snapshot backs the whole surface, not only the visible window.
        val delta = Math.toRadians(view.bearingDeg - spec.bearingDeg)
        val cosD = cos(delta)
        val sinD = sin(delta)
        val corners = floatArrayOf(0f, 0f, width.toFloat(), 0f, 0f, height.toFloat(), width.toFloat(), height.toFloat())
        var best = Float.MAX_VALUE
        for (i in corners.indices step 2) {
            val rightV = (corners[i] - proj.anchorX) * view.metersPerPixel
            val forwardV = -(corners[i + 1] - proj.anchorY) * view.metersPerPixel
            val rightS = rightV * cosD + forwardV * sinD
            val forwardS = -rightV * sinD + forwardV * cosD
            val bx = cx + (rightS / spec.metersPerPixel).toFloat()
            val by = cy - (forwardS / spec.metersPerPixel).toFloat()
            val edge = min(min(bx, spec.widthPx - bx), min(by, spec.heightPx - by))
            if (edge < best) best = edge
        }
        return best
    }

    /** True when [view] is still inside the area covered by [spec] (with its bearing/scale). */
    fun covers(spec: CarSnapshotSpec, view: CarView, width: Int, height: Int): Boolean =
        minEdgePx(spec, view, width, height) >= 0f

    /** True when the base map must be re-rendered for the live [view] at [width] × [height]. */
    fun needsRefresh(spec: CarSnapshotSpec?, view: CarView, width: Int, height: Int, manual: Boolean = false): Boolean {
        if (spec == null) return true
        val (aw, ah) = areaSize(view, width, height)
        val (lw, lh) = logicalSize(aw, ah, manual)
        if (abs(spec.widthPx - lw) > 1f || abs(spec.heightPx - lh) > 1f) return true
        if (abs(Geo.angleDeltaDeg(spec.bearingDeg, view.bearingDeg)) > MAX_BEARING_DRIFT_DEG) return true
        val ratio = view.metersPerPixel / spec.metersPerPixel
        if (!ratio.isFinite() || ratio > MAX_SCALE_DRIFT || ratio < 1.0 / MAX_SCALE_DRIFT) return true
        return !covers(spec, view, width, height)
    }

    /**
     * True when the current snapshot still covers the screen but is about to run out (a corner
     * is inside the last [PREFETCH_MARGIN_FRACTION] of the overscan margin, or the bearing / scale
     * moved more than half way to the refresh limit): a fresh snapshot can be requested now
     * without freezing anything, since the old bitmap stays on screen until the new one lands.
     */
    fun prefetchDue(spec: CarSnapshotSpec?, view: CarView, width: Int, height: Int, manual: Boolean = false): Boolean {
        if (spec == null) return false
        if (needsRefresh(spec, view, width, height, manual)) return false
        if (abs(Geo.angleDeltaDeg(spec.bearingDeg, view.bearingDeg)) > MAX_BEARING_DRIFT_DEG * 0.5) return true
        val ratio = view.metersPerPixel / spec.metersPerPixel
        if (!ratio.isFinite() || ratio > 1.0 + (MAX_SCALE_DRIFT - 1.0) * 0.5 ||
            ratio < 1.0 / (1.0 + (MAX_SCALE_DRIFT - 1.0) * 0.5)
        ) {
            return true
        }
        val (aw, ah) = areaSize(view, width, height)
        val band = marginPx(aw, ah, manual) * PREFETCH_MARGIN_FRACTION
        return minEdgePx(spec, view, width, height) < band
    }

    /**
     * Where to draw [spec]'s bitmap while the live view is [view]: the snapshot centre under
     * the live projection, plus the rotation and scale of the canvas transform. Drawing the
     * bitmap (logical size [CarSnapshotSpec.widthPx] × [CarSnapshotSpec.heightPx]) centred on
     * the origin after translating to ([CarSnapshotTransform.anchorX], [anchorY]), rotating by
     * [CarSnapshotTransform.rotationDeg] and scaling by [scale] maps every ground point onto
     * the same surface pixel as the live [CarProjection] does.
     */
    fun transform(spec: CarSnapshotSpec, view: CarView, width: Int, height: Int): CarSnapshotTransform {
        val proj = view.projection()
        val anchor = proj.project(spec.centre)
        return CarSnapshotTransform(
            anchorX = anchor.x,
            anchorY = anchor.y,
            rotationDeg = (spec.bearingDeg - view.bearingDeg).toFloat(),
            scale = (spec.metersPerPixel / view.metersPerPixel).toFloat()
        )
    }
}
