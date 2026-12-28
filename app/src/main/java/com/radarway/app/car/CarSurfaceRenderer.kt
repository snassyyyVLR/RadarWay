package com.radarway.app.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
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

    /** The exactly-specified view of the base map: the snapshot's camera and the overlay projection. */
    private data class MapView(val center: LatLon, val headingDeg: Double, val zoom: Double) {
        fun projection(width: Int, height: Int): CarProjection = CarProjection(
            center = center,
            headingDeg = headingDeg,
            metersPerPixel = CarProjection.metersPerPixelForZoom(center.lat, zoom),
            widthPx = width.toFloat(),
            heightPx = height.toFloat()
        )
    }

    @Volatile
    private var snapshot: Bitmap? = null
    @Volatile
    private var snapshotKey: String = ""
    @Volatile
    private var inFlightKey: String? = null
    private var styleJson: String? = null
    private var styleFailed = false

    /** MapLibre's MapSnapshotter only accepts being constructed and started on the main thread. */
    private val mainHandler = Handler(Looper.getMainLooper())

    fun draw(surface: Surface, width: Int, height: Int, frame: CarMapFrame) {
        if (width <= 0 || height <= 0 || !surface.isValid) return
        val position = frame.position
        val view = position?.let { quantisedView(it, frame.headingDeg, frame.speedMps) }
        if (view != null) ensureSnapshot(view, width, height)
        // The overlays are projected with the SAME quantised centre / heading / zoom the snapshot
        // is rendered with, so the route, the markers and the cursor sit exactly on the map.
        val proj = view?.projection(width, height)

        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "lockCanvas failed", t)
            return
        } ?: return
        try {
            canvas.drawColor(BACKGROUND)
            snapshot?.let { bmp -> if (!bmp.isRecycled) canvas.drawBitmap(bmp, 0f, 0f, null) }
            if (proj != null && position != null) drawOverlays(canvas, proj, frame, position, width, height)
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

    /**
     * Quantises the camera so a snapshot is only requested after ~45 m of travel, a 15° heading
     * change or a quarter zoom level: GPS jitter and small speed changes never re-render the map.
     */
    private fun quantisedView(position: LatLon, headingDeg: Double, speedMps: Double?): MapView {
        val qLat = Math.round(position.lat / SNAP_GRID_DEG) * SNAP_GRID_DEG
        val qLon = Math.round(position.lon / SNAP_GRID_DEG) * SNAP_GRID_DEG
        val qHead = Math.round(headingDeg / SNAP_GRID_DEG_HEADING) * SNAP_GRID_DEG_HEADING
        val rawZoom = CarProjection.zoomFor(qLat, CarProjection.metersPerPixelForSpeed(speedMps))
        val qZoom = Math.round(rawZoom / ZOOM_GRID) * ZOOM_GRID
        return MapView(LatLon(qLat, qLon), qHead, qZoom)
    }

    private fun ensureSnapshot(view: MapView, width: Int, height: Int) {
        val key = String.format(
            Locale.ROOT, "%.5f,%.5f,%.2f,%.0f,%dx%d",
            view.center.lat, view.center.lon, view.zoom, view.headingDeg, width, height
        )
        if (key == snapshotKey || key == inFlightKey) return
        inFlightKey = key
        // CarSurfaceRenderer.draw runs on the render worker, but MapLibre's MapSnapshotter
        // enforces the main thread (ThreadUtils.checkThread -> "Mbgl-MapSnapshotter must be
        // called from the main thread"): constructing or starting it here threw, the bitmap was
        // never produced and the car map stayed on the background colour. Post it to the main
        // looper; the bitmap swap calls back through onSnapshotReady.
        mainHandler.post { startSnapshot(key, view, width, height) }
    }

    private fun startSnapshot(key: String, view: MapView, width: Int, height: Int) {
        if (key != inFlightKey) return
        val style = style()
        if (style == null) {
            inFlightKey = null
            return
        }
        try {
            val options = MapSnapshotter.Options(width, height)
                .withStyleBuilder(org.maplibre.android.maps.Style.Builder().fromJson(style))
                .withPixelRatio(1f)
                .withCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(view.center.lat, view.center.lon))
                        .zoom(view.zoom)
                        .bearing(view.headingDeg)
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
            }, { error: String ->
                Log.w(TAG, "snapshot failed: $error")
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

    private fun drawOverlays(
        canvas: Canvas,
        proj: CarProjection,
        frame: CarMapFrame,
        driver: LatLon,
        width: Int,
        height: Int
    ) {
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

        // Car cursor: an upward-pointing arrow at the driver's projected position (the view is
        // heading-up, centred on the quantised snapshot point — which is not always the same as
        // the raw GPS point, so the cursor is projected like every other overlay).
        val anchor = proj.project(driver)
        val ax = anchor.x
        val ay = anchor.y
        val c = unit * 0.036f
        val cursor = Path()
        cursor.moveTo(ax, ay - c)
        cursor.lineTo(ax - c * 0.72f, ay + c * 0.85f)
        cursor.lineTo(ax, ay + c * 0.45f)
        cursor.lineTo(ax + c * 0.72f, ay + c * 0.85f)
        cursor.close()
        canvas.drawPath(cursor, cursorFill)
        canvas.drawPath(cursor, cursorStroke)
    }

    /**
     * Bottom-left HUD, like the phone's dock: the speed-limit roundel and the current speed
     * ("53 km/h"); the speed turns red while over the limit.
     */
    private fun drawSpeedSign(canvas: Canvas, frame: CarMapFrame, width: Int, height: Int) {
        val unit = unitPx(width, height)
        val radius = unit * 0.062f
        val margin = unit * 0.03f
        val cy = height - radius - margin
        val cx = margin + radius
        val kmh = frame.speedLimitKmh
        var nextX = margin
        if (kmh != null) {
            canvas.drawCircle(cx, cy, radius, if (frame.overSpeed) overSpeedFill else signFill)
            canvas.drawCircle(cx, cy, radius, signRing)
            signText.textSize = radius * 0.92f
            signText.color = if (frame.overSpeed) Color.WHITE else SIGN_INK
            canvas.drawText(kmh.toString(), cx, cy + signText.textSize * 0.34f, signText)
            nextX = cx + radius + margin * 0.8f
        }
        val speed = frame.speedMps
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { Math.round(it * 3.6).toInt() }
        if (speed != null) {
            speedText.textSize = radius * 1.35f
            speedText.color = if (frame.overSpeed) CAMERA else Color.WHITE
            val label = speed.toString()
            canvas.drawText(label, nextX, cy + speedText.textSize * 0.3f, speedText)
            unitText.textSize = radius * 0.5f
            unitText.color = Color.argb(200, 226, 232, 240)
            canvas.drawText("km/h", nextX + speedText.measureText(label) + radius * 0.12f, cy + speedText.textSize * 0.3f, unitText)
        }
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
    private val speedText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
    }
    private val unitText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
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

        /** Zoom is quantised to a quarter level so small speed changes do not re-render the map. */
        const val ZOOM_GRID = 0.25
    }
}
