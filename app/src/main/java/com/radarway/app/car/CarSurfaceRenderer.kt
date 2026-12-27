package com.radarway.app.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.util.Log
import android.view.Surface
import com.radarway.app.core.LatLon
import com.radarway.app.map.SignageStyle
import java.util.Locale
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.snapshotter.MapSnapshotter

/**
 * Draws the Android Auto map surface: a MapLibre snapshot (the same Signage night style as the
 * phone map) as the base layer, then the route, the next manoeuvre, alert markers, the car
 * cursor and the speed-limit sign on top — all with plain [Canvas] drawing.
 *
 * Threading: every method runs on the screen's single render worker; the snapshot callback
 * ([MapSnapshotter] uses its own thread) only swaps the bitmap reference and asks the screen to
 * redraw through [onSnapshotReady]. A new snapshot is requested only when the car moved ~45 m,
 * the heading turned 15°, or the viewport/scale changed, and never while one is in flight.
 */
class CarSurfaceRenderer(
    private val context: Context,
    private val onSnapshotReady: () -> Unit
) {

    @Volatile
    private var snapshot: Bitmap? = null
    private var snapshotKey: String = ""
    private var inFlightKey: String? = null
    private var styleJson: String? = null
    private var styleFailed = false

    fun draw(surface: Surface, width: Int, height: Int, frame: CarMapFrame) {
        if (width <= 0 || height <= 0 || !surface.isValid) return
        val position = frame.position
        val mpp = CarProjection.metersPerPixelForSpeed(frame.speedMps)
        val proj = position?.let {
            CarProjection(it, frame.headingDeg, mpp, width.toFloat(), height.toFloat())
        }
        if (proj != null && position != null) ensureSnapshot(position, proj, width, height)

        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "lockCanvas failed", t)
            return
        } ?: return
        try {
            canvas.drawColor(BACKGROUND)
            snapshot?.let { bmp -> if (!bmp.isRecycled) canvas.drawBitmap(bmp, 0f, 0f, null) }
            if (proj != null) drawOverlays(canvas, proj, frame, width, height)
            drawSpeedSign(canvas, frame, width, height)
            drawAttribution(canvas, width, height)
            if (frame.position == null) drawHint(canvas, width, height, com.radarway.app.ui.UiText.t("Waiting for GPS…", "En attente du GPS…"))
        } catch (t: Throwable) {
            Log.w(TAG, "drawing the car map failed", t)
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas)
            } catch (t: Throwable) {
                Log.w(TAG, "unlockCanvasAndPost failed", t)
            }
        }
    }

    /** Drops the cached snapshot (surface size changed, screen destroyed). */
    fun invalidateSnapshot() {
        snapshotKey = ""
    }

    // -- base map -----------------------------------------------------------------------------

    private fun ensureSnapshot(center: LatLon, proj: CarProjection, width: Int, height: Int) {
        // Quantise so tiny GPS jitter does not trigger a snapshot for every fix.
        val qLat = Math.round(center.lat / SNAP_GRID_DEG) * SNAP_GRID_DEG
        val qLon = Math.round(center.lon / SNAP_GRID_DEG) * SNAP_GRID_DEG
        val qHead = Math.round(proj.headingDeg / SNAP_GRID_DEG_HEADING) * SNAP_GRID_DEG_HEADING
        val zoom = CarProjection.zoomFor(qLat, proj.metersPerPixel)
        val key = String.format(Locale.ROOT, "%.4f,%.4f,%.2f,%.0f,%dx%d", qLat, qLon, zoom, qHead, width, height)
        if (key == snapshotKey || key == inFlightKey) return
        val style = style() ?: return
        inFlightKey = key
        try {
            val options = MapSnapshotter.Options(width, height)
                .withStyleBuilder(org.maplibre.android.maps.Style.Builder().fromJson(style))
                .withPixelRatio(1f)
                .withCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(qLat, qLon))
                        .zoom(zoom)
                        .bearing(qHead)
                        .tilt(0.0)
                        .build()
                )
            MapSnapshotter(context, options).start({ snap ->
                try {
                    snapshot = snap.bitmap
                    snapshotKey = key
                } catch (t: Throwable) {
                    Log.w(TAG, "snapshot bitmap unavailable", t)
                }
                inFlightKey = null
                onSnapshotReady()
            }, { _: String ->
                inFlightKey = null
            })
        } catch (t: Throwable) {
            inFlightKey = null
            Log.w(TAG, "MapSnapshotter failed", t)
        }
    }

    /** RadarWay's Signage night style built from the bundled Liberty asset (same as the phone map). */
    private fun style(): String? {
        styleJson?.let { return it }
        if (styleFailed) return null
        return try {
            val liberty = context.assets.open("style/liberty.json").bufferedReader().use { it.readText() }
            SignageStyle.buildSignageStyleJson(liberty, buildings2d = false, night = true).also { styleJson = it }
        } catch (t: Throwable) {
            styleFailed = true
            Log.w(TAG, "style asset unavailable", t)
            null
        }
    }

    // -- overlays -----------------------------------------------------------------------------

    /**
     * Size reference for every overlay element: the SMALLER side of the surface. Head units are
     * landscape (height = smaller side, as before); on a tall/portrait surface — an Android Auto
     * surface on a phone screen — scaling by the height alone drew a giant cursor, speed sign and
     * texts. With the smaller side the overlays keep the same proportion to the map snapshot's
     * label size whatever the aspect ratio.
     */
    private fun unitPx(width: Int, height: Int): Float = minOf(width, height).toFloat()

    private fun drawOverlays(canvas: Canvas, proj: CarProjection, frame: CarMapFrame, width: Int, height: Int) {
        val unit = unitPx(width, height)
        val route = frame.route
        if (route.size >= 2) {
            val path = Path()
            val from = frame.routeStartIndex.coerceIn(0, route.size - 1)
            for (i in from until route.size) {
                val p = proj.project(route[i])
                if (i == from) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            canvas.drawPath(path, routeCasing)
            canvas.drawPath(path, routePaint)
        }

        frame.maneuverPoint?.let { point ->
            val p = proj.project(point)
            if (proj.onScreen(p, 40f)) {
                val mr = unit * 0.019f
                canvas.drawCircle(p.x, p.y, mr, markerFill)
                canvas.drawCircle(p.x, p.y, mr, maneuverRing)
            }
        }

        val r = unit * 0.016f
        for (m in frame.markers) {
            val p = proj.project(m.position)
            if (!proj.onScreen(p, r * 2f)) continue
            val paint = when (m.kind) {
                CarMarkerKind.CAMERA -> cameraFill
                CarMarkerKind.POLICE -> policeFill
                CarMarkerKind.HAZARD -> hazardFill
            }
            canvas.drawCircle(p.x, p.y, r + 2f, markerFill)
            canvas.drawCircle(p.x, p.y, r, paint)
        }

        // Car cursor: an upward-pointing arrow at the anchor (the view is heading-up).
        val ax = proj.anchorX
        val ay = proj.anchorY
        val c = unit * 0.022f
        val cursor = Path()
        cursor.moveTo(ax, ay - c)
        cursor.lineTo(ax - c * 0.72f, ay + c * 0.85f)
        cursor.lineTo(ax, ay + c * 0.45f)
        cursor.lineTo(ax + c * 0.72f, ay + c * 0.85f)
        cursor.close()
        canvas.drawPath(cursor, cursorFill)
        canvas.drawPath(cursor, cursorStroke)
    }

    private fun drawSpeedSign(canvas: Canvas, frame: CarMapFrame, width: Int, height: Int) {
        val kmh = frame.speedLimitKmh ?: return
        val radius = unitPx(width, height) * 0.062f
        val cx = radius + width * 0.03f
        val cy = height - radius - width * 0.03f
        canvas.drawCircle(cx, cy, radius, if (frame.overSpeed) overSpeedFill else signFill)
        canvas.drawCircle(cx, cy, radius, signRing)
        signText.textSize = radius * 0.92f
        signText.color = if (frame.overSpeed) Color.WHITE else SIGN_INK
        canvas.drawText(kmh.toString(), cx, cy + signText.textSize * 0.34f, signText)
    }

    private fun drawAttribution(canvas: Canvas, width: Int, height: Int) {
        chromeText.textSize = unitPx(width, height) * 0.026f
        chromeText.textAlign = Paint.Align.RIGHT
        canvas.drawText("© OpenStreetMap", width - width * 0.02f, height - height * 0.02f, chromeText)
        chromeText.textAlign = Paint.Align.LEFT
    }

    private fun drawHint(canvas: Canvas, width: Int, height: Int, text: String) {
        chromeText.textSize = unitPx(width, height) * 0.045f
        chromeText.textAlign = Paint.Align.CENTER
        canvas.drawText(text, width / 2f, height * 0.5f, chromeText)
        chromeText.textAlign = Paint.Align.LEFT
    }

    // -- paints -------------------------------------------------------------------------------

    private val routeCasing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ROUTE_CASING
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 16f
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ROUTE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 10f
    }
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val cameraFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = CAMERA }
    private val policeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = POLICE }
    private val hazardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = HAZARD }
    private val maneuverRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ROUTE
        strokeWidth = 5f
    }
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val cursorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ROUTE
        strokeWidth = 5f
        strokeJoin = Paint.Join.ROUND
    }
    private val signFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val overSpeedFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = CAMERA }
    private val signRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = CAMERA
        strokeWidth = 7f
    }
    private val signText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        color = SIGN_INK
    }
    private val chromeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 226, 232, 240)
        typeface = Typeface.DEFAULT_BOLD
    }

    private companion object {
        const val TAG = "RadarWayCar"

        val BACKGROUND: Int = Color.rgb(11, 18, 24)
        val ROUTE: Int = Color.rgb(30, 79, 216)        // Signage blue
        val ROUTE_CASING: Int = Color.rgb(8, 24, 64)
        val CAMERA: Int = Color.rgb(217, 48, 37)       // Signage red
        val POLICE: Int = Color.rgb(30, 79, 216)
        val HAZARD: Int = Color.rgb(232, 100, 27)      // Signage orange
        val SIGN_INK: Int = Color.rgb(16, 20, 24)

        /** Snapshot is refreshable only after ~45 m (latitude) / ~30 m (longitude at 48°). */
        const val SNAP_GRID_DEG = 0.0004
        const val SNAP_GRID_DEG_HEADING = 15.0
    }
}
