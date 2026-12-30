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
 * only requested when the live view drifts out of the covered area, or when the bearing / scale
 * moved far enough that rotating / scaling the old bitmap would get too soft
 * ([CarSnapshots.needsRefresh]).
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
    /** Overscan margin added on every edge, as a fraction of the smaller surface side. */
    const val MARGIN_FRACTION = 0.16
    /** Longest side of the rendered bitmap; bigger surfaces are rendered smaller and upscaled. */
    const val LONG_SIDE_CAP_PX = 1600
    /** Minimum snapshot size in pixels. */
    const val MIN_EDGE_PX = 64

    /** Overscan margin in surface pixels for a surface of [width] × [height]. */
    fun marginPx(width: Int, height: Int): Int =
        max(8, (min(width, height) * MARGIN_FRACTION).roundToInt())

    /** Logical area covered by the snapshot (surface + overscan on every edge). */
    fun logicalSize(width: Int, height: Int): Pair<Float, Float> {
        val m = marginPx(width, height).toFloat()
        return (width + 2f * m) to (height + 2f * m)
    }

    /** Bitmap size of the snapshot: the logical area, capped to [LONG_SIDE_CAP_PX]. */
    fun bitmapSize(logicalWidth: Float, logicalHeight: Float): Pair<Int, Int> {
        val longSide = max(logicalWidth, logicalHeight).coerceAtLeast(1f)
        val scale = min(1f, LONG_SIDE_CAP_PX / longSide)
        val bw = max(MIN_EDGE_PX, ceil(logicalWidth * scale).toInt())
        val bh = max(MIN_EDGE_PX, ceil(logicalHeight * scale).toInt())
        return bw to bh
    }

    /** Builds the spec for a new snapshot of the live [view] at a surface of [width] × [height]. */
    fun specFor(view: CarView, width: Int, height: Int): CarSnapshotSpec {
        val (lw, lh) = logicalSize(width, height)
        val (bw, bh) = bitmapSize(lw, lh)
        return CarSnapshotSpec(
            centre = view.centre,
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

    /** True when [view] is still inside the area covered by [spec] (with its bearing/scale). */
    fun covers(spec: CarSnapshotSpec, view: CarView, width: Int, height: Int): Boolean {
        // Logical snapshot pixel of the live view's centre.
        val eastC = (view.centre.lon - spec.centre.lon) *
            cos(Math.toRadians(spec.centre.lat)) * CarProjection.METERS_PER_DEG_LAT
        val northC = (view.centre.lat - spec.centre.lat) * CarProjection.METERS_PER_DEG_LAT
        val hs = Math.toRadians(spec.bearingDeg)
        val rightC = eastC * cos(hs) - northC * sin(hs)
        val forwardC = eastC * sin(hs) + northC * cos(hs)
        val cx = spec.widthPx / 2f + (rightC / spec.metersPerPixel).toFloat()
        val cy = spec.heightPx / 2f - (forwardC / spec.metersPerPixel).toFloat()

        val delta = Math.toRadians(view.bearingDeg - spec.bearingDeg)
        val cosD = cos(delta)
        val sinD = sin(delta)
        val halfW = width / 2f
        val halfH = height / 2f
        val corners = floatArrayOf(
            -halfW, -halfH,
            halfW, -halfH,
            -halfW, halfH,
            halfW, halfH
        )
        for (i in corners.indices step 2) {
            val rightV = corners[i] * view.metersPerPixel
            val forwardV = -corners[i + 1] * view.metersPerPixel
            val rightS = rightV * cosD + forwardV * sinD
            val forwardS = -rightV * sinD + forwardV * cosD
            val bx = cx + (rightS / spec.metersPerPixel).toFloat()
            val by = cy - (forwardS / spec.metersPerPixel).toFloat()
            if (bx < 0f || by < 0f || bx > spec.widthPx || by > spec.heightPx) return false
        }
        return true
    }

    /** True when the base map must be re-rendered for the live [view] at [width] × [height]. */
    fun needsRefresh(spec: CarSnapshotSpec?, view: CarView, width: Int, height: Int): Boolean {
        if (spec == null) return true
        val (lw, lh) = logicalSize(width, height)
        if (abs(spec.widthPx - lw) > 1f || abs(spec.heightPx - lh) > 1f) return true
        if (abs(Geo.angleDeltaDeg(spec.bearingDeg, view.bearingDeg)) > MAX_BEARING_DRIFT_DEG) return true
        val ratio = view.metersPerPixel / spec.metersPerPixel
        if (!ratio.isFinite() || ratio > MAX_SCALE_DRIFT || ratio < 1.0 / MAX_SCALE_DRIFT) return true
        return !covers(spec, view, width, height)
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
        val proj = CarProjection(view.centre, view.bearingDeg, view.metersPerPixel, width.toFloat(), height.toFloat())
        val anchor = proj.project(spec.centre)
        return CarSnapshotTransform(
            anchorX = anchor.x,
            anchorY = anchor.y,
            rotationDeg = (spec.bearingDeg - view.bearingDeg).toFloat(),
            scale = (spec.metersPerPixel / view.metersPerPixel).toFloat()
        )
    }
}
