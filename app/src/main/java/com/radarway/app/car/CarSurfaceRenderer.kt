package com.radarway.app.car

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.map.SignageStyle
import com.radarway.app.ui.UiText
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter

/**
 * Draws the Android Auto map surface: a MapLibre snapshot (the Signage night style, without the
 * library's baked-in logo/attribution banner) as the base layer, then — with plain [Canvas]
 * drawing — traffic-coloured road segments, fuel price plates, the route, markers, the animated
 * car cursor, and the app's own Signage HUD.
 *
 * **Base map pipeline.** One [MapSnapshotter] is created on the main thread and re-used for the
 * whole session ([CarSnapshots]); each snapshot covers the surface plus an overscan margin
 * (bigger while the user is panning) and is rendered at most [CarSnapshots.LONG_SIDE_CAP_PX]
 * pixels on its long side. Every frame the bitmap is blitted translated / rotated / scaled to
 * the live view; the next snapshot is *prefetched* before the current one runs out
 * ([CarSnapshots.prefetchDue]) so drags rarely wait on a render, and the old bitmap stays on
 * screen until the new one lands.
 *
 * **HUD.** The phone's Signage plate language on the map surface: ink plates (#171B1F) with a
 * cream outline + hard offset shadow, the sign-blue instruction board (#6E9BFF, ink #04123A),
 * level colours (red D93025 / orange E8641B / yellow E9B100 / green 1E8E4E) and one type
 * hierarchy. Anchored to the four corners of the host's visible area: top-left turn board
 * (manoeuvre tile, distance, instruction, "then …" row), top-right ETA plate (ETA label, arrival
 * clock, distance · duration), bottom-left proximity alert banner, bottom-right speed dock
 * (speed, km/h, speed-limit roundel), attribution strip.
 *
 * Text measuring/wrapping and the card layouts are cached between frames (keys change only when
 * the text or the surface metrics change), Path/Rect objects are reused, and draw() logs its
 * per-stage timings when a frame is slow or every 40 frames.
 */
class CarSurfaceRenderer(
    private val context: Context,
    private val onSnapshotReady: () -> Unit
) {

    @Volatile
    private var snapshot: Bitmap? = null
    @Volatile
    private var snapshotSpec: CarSnapshotSpec? = null

    // Only touched on the main thread.
    private var snapshotter: MapSnapshotter? = null
    private var snapshotterPxW = 0
    private var snapshotterPxH = 0

    private val lock = Any()
    private var inFlight = false
    private var pendingSpec: CarSnapshotSpec? = null
    @Volatile
    private var retryAfterMs = 0L
    private var styleJson: String? = null
    private var styleFailed = false

    /** MapLibre's MapSnapshotter only accepts being constructed and started on the main thread. */
    private val mainHandler = Handler(Looper.getMainLooper())

    private var frameCounter = 0L

    /** True while a snapshot request is in flight (the screen keeps redrawing to pick it up). */
    fun snapshotPending(): Boolean = synchronized(lock) { inFlight }

    /**
     * Draws one frame. [visibleArea] is the host's visible area of the surface (null = the whole
     * surface); [viewport] the same area as a clamped [CarBox] used to anchor the projection and
     * the HUD (multi-view windows, insets). [pose] is the interpolated car pose, [camera] the
     * user's pan/zoom.
     */
    fun draw(
        surface: Surface,
        width: Int,
        height: Int,
        frame: CarMapFrame,
        pose: CarPose,
        camera: CarCamera,
        visibleArea: Rect?,
        viewport: CarBox?
    ) {
        if (width <= 0 || height <= 0 || !surface.isValid) return
        val posePosition = pose.position ?: frame.position
        val view = CarView.resolve(
            position = posePosition,
            frameHeadingDeg = if (pose.position != null) pose.headingDeg else frame.headingDeg,
            frameSpeedMps = pose.speedMps ?: frame.speedMps,
            camera = camera,
            widthPx = width.toFloat(),
            heightPx = height.toFloat(),
            viewport = viewport
        )
        val manual = camera.manual
        if (view != null) ensureSnapshot(view, width, height, manual)
        val proj = view?.projection()
        val metrics = CarHudLayout.metrics(
            width, height,
            visibleArea?.left ?: 0, visibleArea?.top ?: 0,
            visibleArea?.right ?: width, visibleArea?.bottom ?: height
        )
        fuelChipRadius = metrics.chipRadius

        val t0 = System.nanoTime()
        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "lockCanvas failed", t)
            return
        } ?: return
        val t1 = System.nanoTime()
        var t2 = t1
        var t3 = t1
        var t4 = t1
        try {
            canvas.drawColor(BACKGROUND)
            val spec = snapshotSpec
            val bmp = snapshot
            if (view != null && proj != null && spec != null && bmp != null && !bmp.isRecycled) {
                drawBaseMap(canvas, bmp, spec, view, width, height)
            }
            t2 = System.nanoTime()
            if (proj != null && posePosition != null) {
                drawOverlays(canvas, proj, frame, pose, width, height, metrics.unit)
            }
            t3 = System.nanoTime()
            if (posePosition == null) {
                drawHint(canvas, metrics, UiText.t("Waiting for GPS…", "En attente du GPS…"))
            }
            drawHud(canvas, frame, metrics)
            t4 = System.nanoTime()
        } catch (t: Throwable) {
            Log.w(TAG, "drawing the car map failed", t)
        } finally {
            try {
                surface.unlockCanvasAndPost(canvas)
            } catch (t: Throwable) {
                Log.w(TAG, "unlockCanvasAndPost failed", t)
            }
        }
        val t5 = System.nanoTime()
        frameCounter++
        val totalMs = (t5 - t0) / 1_000_000.0
        if (totalMs > SLOW_FRAME_MS || frameCounter % TIMING_EVERY_FRAMES == 0L) {
            Log.d(
                TAG,
                String.format(
                    Locale.ROOT,
                    "frame %dx%d lock=%.1f blit=%.1f overlays=%.1f hud=%.1f post=%.1f total=%.1f ms",
                    width, height,
                    (t1 - t0) / 1e6, (t2 - t1) / 1e6, (t3 - t2) / 1e6,
                    (t4 - t3) / 1e6, (t5 - t4) / 1e6, totalMs
                )
            )
        }
    }

    /** Drops the displayed snapshot (surface size changed, screen re-created). */
    fun invalidateSnapshot() {
        snapshotSpec = null
        snapshot = null
    }

    /** Cancels the snapshotter and drops all state (screen destroyed). Main thread only. */
    fun release() {
        mainHandler.post {
            runCatching { snapshotter?.cancel() }.onFailure { Log.w(TAG, "snapshotter cancel failed", it) }
            snapshotter = null
            snapshotterPxW = 0
            snapshotterPxH = 0
            invalidateSnapshot()
            synchronized(lock) {
                inFlight = false
                pendingSpec = null
            }
        }
    }

    // -- base map -----------------------------------------------------------------------------

    private fun drawBaseMap(
        canvas: Canvas,
        bmp: Bitmap,
        spec: CarSnapshotSpec,
        view: CarView,
        width: Int,
        height: Int
    ) {
        val t = CarSnapshots.transform(spec, view, width, height)
        canvas.save()
        val vp = view.viewport
        if (vp != null) {
            canvas.clipRect(vp.left, vp.top, vp.right, vp.bottom)
        } else {
            canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        }
        canvas.translate(t.anchorX, t.anchorY)
        if (t.rotationDeg != 0f) canvas.rotate(t.rotationDeg)
        if (t.scale != 1f) canvas.scale(t.scale, t.scale)
        mapDst.set(-spec.widthPx / 2f, -spec.heightPx / 2f, spec.widthPx / 2f, spec.heightPx / 2f)
        canvas.drawBitmap(bmp, null, mapDst, mapPaint)
        canvas.restore()
    }

    /**
     * Requests a fresh snapshot when the current one ran out (urgent) or is about to
     * ([CarSnapshots.prefetchDue] — requested while the old bitmap still covers the screen).
     */
    private fun ensureSnapshot(view: CarView, width: Int, height: Int, manual: Boolean) {
        val current = snapshotSpec
        val urgent = CarSnapshots.needsRefresh(current, view, width, height, manual)
        if (!urgent && !CarSnapshots.prefetchDue(current, view, width, height, manual)) return
        if (SystemClock.elapsedRealtime() < retryAfterMs) return
        val spec = CarSnapshots.specFor(view, width, height, manual)
        synchronized(lock) {
            if (inFlight) return
            inFlight = true
            pendingSpec = spec
        }
        // [draw] runs on the render worker; MapSnapshotter must be constructed/started on the main thread.
        mainHandler.post { startSnapshot(spec) }
    }

    /** Main thread: starts (or re-starts) the single reusable snapshotter for [spec]. */
    private fun startSnapshot(spec: CarSnapshotSpec) {
        if (!stillPending(spec)) return
        val style = style()
        if (style == null) {
            clearInFlight(spec)
            retryAfterMs = SystemClock.elapsedRealtime() + RETRY_BACKOFF_MS
            return
        }
        val position = CameraPosition.Builder()
            .target(LatLng(spec.centre.lat, spec.centre.lon))
            .zoom(CarSnapshots.bitmapZoom(spec))
            .bearing(spec.bearingDeg)
            .tilt(0.0)
            .build()
        val startedAt = SystemClock.elapsedRealtime()
        try {
            val existing = snapshotter
            val snap: MapSnapshotter
            if (existing != null && snapshotterPxW == spec.bitmapWidth && snapshotterPxH == spec.bitmapHeight) {
                // Reuse: the style is already parsed and the native map is warm.
                existing.setCameraPosition(position)
                snap = existing
            } else {
                runCatching { existing?.cancel() }.onFailure { Log.w(TAG, "old snapshotter cancel failed", it) }
                val options = MapSnapshotter.Options(spec.bitmapWidth, spec.bitmapHeight)
                    .withStyleBuilder(Style.Builder().fromJson(style))
                    .withPixelRatio(1f)
                    // No MapLibre logo / attribution pill baked into the bitmap: they sat on top
                    // of the app's own HUD text in the bottom corners.
                    .withLogo(false)
                    .withAttribution(false)
                    .withCameraPosition(position)
                snapshotter = MapSnapshotter(context, options)
                snapshotterPxW = spec.bitmapWidth
                snapshotterPxH = spec.bitmapHeight
                snap = snapshotter!!
            }
            snap.start({ ready ->
                var accepted = false
                try {
                    val bmp = ready.bitmap
                    synchronized(lock) {
                        if (pendingSpec === spec) {
                            snapshot = bmp
                            snapshotSpec = spec
                            pendingSpec = null
                            inFlight = false
                            accepted = true
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "snapshot bitmap unavailable", t)
                }
                if (accepted) {
                    Log.d(
                        TAG,
                        "snapshot ${spec.bitmapWidth}x${spec.bitmapHeight} ready in " +
                            "${SystemClock.elapsedRealtime() - startedAt} ms"
                    )
                    onSnapshotReady()
                } else {
                    clearInFlight(spec)
                }
            }, { error ->
                Log.w(TAG, "snapshot failed: $error")
                retryAfterMs = SystemClock.elapsedRealtime() + RETRY_BACKOFF_MS
                clearInFlight(spec)
            })
        } catch (t: Throwable) {
            Log.w(TAG, "MapSnapshotter failed", t)
            retryAfterMs = SystemClock.elapsedRealtime() + RETRY_BACKOFF_MS
            clearInFlight(spec)
        }
    }

    private fun stillPending(spec: CarSnapshotSpec): Boolean = synchronized(lock) { pendingSpec === spec && inFlight }

    private fun clearInFlight(spec: CarSnapshotSpec) {
        synchronized(lock) {
            if (pendingSpec === spec) {
                pendingSpec = null
                inFlight = false
            }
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

    // -- map overlays -------------------------------------------------------------------------

    private fun drawOverlays(
        canvas: Canvas,
        proj: CarProjection,
        frame: CarMapFrame,
        pose: CarPose,
        width: Int,
        height: Int,
        unit: Float
    ) {
        // Traffic colours first: under the route, markers and fuel plates (like the phone map).
        if (frame.traffic.isNotEmpty()) {
            val radiusM = Math.hypot(width.toDouble(), height.toDouble()) * 0.5 * proj.metersPerPixel
            trafficPaint.strokeWidth = unit * 0.011f
            for (segment in frame.traffic) {
                if (!CarMapLayers.segmentNear(segment, proj.center, radiusM)) continue
                val pts = segment.points
                if (pts.size < 2) continue
                trafficPath.reset()
                for (i in pts.indices) {
                    val p = proj.project(pts[i])
                    if (i == 0) trafficPath.moveTo(p.x, p.y) else trafficPath.lineTo(p.x, p.y)
                }
                trafficPaint.color = CarMapLayers.trafficColor(segment.level)
                canvas.drawPath(trafficPath, trafficPaint)
            }
        }

        val route = frame.route
        if (route.size >= 2) {
            routePath.reset()
            val from = frame.routeStartIndex.coerceIn(0, route.size - 1)
            for (i in from until route.size) {
                val p = proj.project(route[i])
                if (i == from) routePath.moveTo(p.x, p.y) else routePath.lineTo(p.x, p.y)
            }
            routeCasing.strokeWidth = unit * 0.026f
            routePaint.strokeWidth = unit * 0.015f
            canvas.drawPath(routePath, routeCasing)
            canvas.drawPath(routePath, routePaint)

            // Destination: the last route point, a blue disc with a white ring, like the phone map.
            val dest = proj.project(route.last())
            if (proj.onScreen(dest, unit * 0.04f)) {
                canvas.drawCircle(dest.x, dest.y, unit * 0.016f, markerFill)
                canvas.drawCircle(dest.x, dest.y, unit * 0.011f, destFill)
            }
        }

        frame.maneuverPoint?.let { point ->
            val p = proj.project(point)
            if (proj.onScreen(p, unit * 0.05f)) {
                val mr = unit * 0.014f
                canvas.drawCircle(p.x, p.y, mr, markerFill)
                maneuverRing.strokeWidth = unit * 0.007f
                canvas.drawCircle(p.x, p.y, mr, maneuverRing)
            }
        }

        // Markers: every camera/alert of the visible viewport (the frame carries a 20 km
        // neighbourhood; the cull here is what keeps only what the camera actually shows).
        val r = unit * 0.0125f
        for (m in frame.markers) {
            val p = proj.project(m.position)
            if (!proj.onScreen(p, r * 2f)) continue
            val fill = when (m.kind) {
                CarMarkerKind.CAMERA -> cameraFill
                CarMarkerKind.POLICE -> policeFill
                CarMarkerKind.HAZARD -> hazardFill
            }
            canvas.drawCircle(p.x, p.y, r + unit * 0.004f, markerFill)
            canvas.drawCircle(p.x, p.y, r, fill)
            when (m.kind) {
                CarMarkerKind.CAMERA -> canvas.drawCircle(p.x, p.y, r * 0.36f, markerFill)
                CarMarkerKind.POLICE -> canvas.drawCircle(p.x, p.y, r * 0.36f, markerFill)
                CarMarkerKind.HAZARD -> {
                    val bw = r * 0.17f
                    canvas.drawRect(p.x - bw, p.y - r * 0.52f, p.x + bw, p.y + r * 0.14f, markerFill)
                    canvas.drawCircle(p.x, p.y + r * 0.42f, bw * 1.1f, markerFill)
                }
            }
        }

        // Fuel price plates: Signage chips ("Gazole 1.879") beside a small station dot.
        if (frame.fuel.isNotEmpty()) drawFuelPlates(canvas, proj, frame, unit)

        // Ring around the alerting marker, coloured by the proximity level.
        frame.alert?.let { alert ->
            val colour = when (alert.level) {
                ProximityLevel.RED -> LEVEL_RED
                ProximityLevel.ORANGE -> LEVEL_ORANGE
                ProximityLevel.YELLOW -> LEVEL_YELLOW
                ProximityLevel.GREEN -> LEVEL_GREEN
            }
            val p = proj.project(alert.position)
            if (proj.onScreen(p, unit * 0.06f)) {
                alertRing.color = colour
                alertRing.strokeWidth = unit * 0.006f
                canvas.drawCircle(p.x, p.y, unit * 0.036f, alertRing)
            }
        }

        // Car cursor: an upward-pointing arrow at the animated (interpolated) position.
        val anchor = proj.project(pose.position ?: frame.position ?: return)
        val c = unit * 0.028f
        cursorPath.reset()
        cursorPath.moveTo(anchor.x, anchor.y - c)
        cursorPath.lineTo(anchor.x - c * 0.72f, anchor.y + c * 0.85f)
        cursorPath.lineTo(anchor.x, anchor.y + c * 0.45f)
        cursorPath.lineTo(anchor.x + c * 0.72f, anchor.y + c * 0.85f)
        cursorPath.close()
        cursorStroke.strokeWidth = unit * 0.010f
        canvas.drawPath(cursorPath, cursorStroke)
        canvas.drawPath(cursorPath, cursorFill)
    }

    private fun drawFuelPlates(canvas: Canvas, proj: CarProjection, frame: CarMapFrame, unit: Float) {
        val textSize = unit * 0.026f
        fuelText.textSize = textSize
        val padX = unit * 0.012f
        val padY = unit * 0.007f
        val dot = unit * 0.0065f
        val plateH = textSize * 1.15f + padY * 2f
        val outline = max(1.5f, unit * 0.0022f)
        val shadow = max(1.5f, unit * 0.003f)
        for (fm in frame.fuel) {
            val p = proj.project(fm.position)
            if (!proj.onScreen(p, unit * 0.14f)) continue
            val textW = fuelText.measureText(fm.label)
            val w = textW + padX * 2f
            // Anchor the chip above-right of the station dot.
            val left = p.x + unit * 0.009f
            val bottom = p.y - unit * 0.009f
            val top = bottom - plateH
            val right = left + w
            // Dot with ink ring.
            canvas.drawCircle(p.x, p.y, dot + outline, inkFill)
            canvas.drawCircle(p.x, p.y, dot, fuelDotFill)
            // Chip: dark plate, ink outline, small hard shadow.
            plateShadow.color = SIGN_INK
            canvas.drawRoundRect(left + shadow, top + shadow, right + shadow, bottom + shadow, fuelChipRadius, fuelChipRadius, plateShadow)
            plateFill.color = PLATE_2
            canvas.drawRoundRect(left, top, right, bottom, fuelChipRadius, fuelChipRadius, plateFill)
            plateStroke.color = INK
            plateStroke.strokeWidth = outline
            canvas.drawRoundRect(left, top, right, bottom, fuelChipRadius, fuelChipRadius, plateStroke)
            fuelText.color = TEXT
            canvas.drawText(fm.label, left + padX, bottom - padY - textSize * 0.18f, fuelText)
        }
    }

    // -- HUD ------------------------------------------------------------------------------------

    private fun drawHud(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics) {
        val navigating = frame.navigating && (frame.instruction.isNotBlank() || frame.offRoute)
        val eta = if (navigating) drawEtaChip(canvas, frame, m) else null
        if (navigating) {
            val limitRight = eta?.left ?: m.contentRight
            val cardMaxW = min(m.turnCardMaxWidth, (limitRight - m.gap - m.contentLeft).coerceAtLeast(m.unit * 0.20f))
            drawTurnCard(canvas, frame, m, cardMaxW)
        }
        frame.alert?.let { drawAlertBanner(canvas, it, m) }
        drawSpeedDock(canvas, frame, m)
        drawAttribution(canvas, m)
    }

    /** Signage plate: hard ink shadow, solid fill, ink outline with the shared small radius. */
    private fun drawPlate(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, fill: Int, radius: Float, m: CarHudMetrics) {
        plateShadow.color = SIGN_INK
        canvas.drawRoundRect(left + m.shadowPx, top + m.shadowPx, right + m.shadowPx, bottom + m.shadowPx, radius, radius, plateShadow)
        plateFill.color = fill
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, plateFill)
        if (fill != SIGN_INK) {
            plateStroke.color = INK
            plateStroke.strokeWidth = m.outlinePx
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, plateStroke)
        }
    }

    // -- turn board ----------------------------------------------------------------------------

    private data class TurnCardKey(
        val instruction: String,
        val next: String,
        val distanceTenths: Int,
        val maneuverType: Int,
        val nextType: Int,
        val offRoute: Boolean,
        val thenLabel: String,
        val maxWidth: Int,
        val unit: Int
    )

    private class TurnCardLayout(
        val distance: String,
        val offRouteChip: String,
        val lines: List<String>,
        val thenText: String,
        val instrW: Float,
        val thenW: Float,
        val cardW: Float,
        val cardH: Float
    )

    private var turnCardKey: TurnCardKey? = null
    private var turnCardLayout: TurnCardLayout? = null

    private fun turnCardLayout(frame: CarMapFrame, m: CarHudMetrics, maxWidth: Float): TurnCardLayout {
        val instruction = frame.instruction
        val next = frame.nextInstruction?.trim().orEmpty()
        val key = TurnCardKey(
            instruction, next, Math.round(frame.distanceToManeuverMeters * 10).toInt().coerceIn(-1, 1_000_000),
            frame.maneuverType, frame.nextManeuverType, frame.offRoute, frame.thenLabel,
            maxWidth.toInt(), m.unit.toInt()
        )
        turnCardKey?.let { if (it == key) turnCardLayout?.let { cached -> return cached } }

        val pad = m.pad
        val gap = m.gap
        val tile = m.tile
        val contentMax = (maxWidth - pad * 2f - tile - gap).coerceAtLeast(m.unit * 0.10f)
        val off = frame.offRoute
        distancePaint.textSize = m.distanceText
        instructionPaint.textSize = m.instructionText
        thenPaint.textSize = m.thenText
        thenLabelPaint.textSize = m.thenLabelText
        val distance = CarNav.formatDistance(frame.distanceToManeuverMeters)
        val lines = if (off) {
            listOf(UiText.t("Off route — rerouting…", "Hors itinéraire — recalcul…"))
        } else {
            wrapLines(instruction, instructionPaint, contentMax, 2)
        }
        val thenPresent = next.isNotEmpty() && !off
        val thenGlyph = m.thenText * 1.30f
        val thenGapX = m.unit * 0.010f
        val labelW = thenLabelPaint.measureText(thenLabel(frame.thenLabel))
        val thenLabelGap = m.unit * 0.012f
        val thenText = if (thenPresent) {
            val textMax = (contentMax - labelW - thenLabelGap - thenGlyph - thenGapX * 2f).coerceAtLeast(m.unit * 0.05f)
            ellipsize(next, thenPaint, textMax)
        } else ""
        val thenW = if (thenPresent) {
            labelW + thenLabelGap + thenGlyph + thenGapX + thenPaint.measureText(thenText)
        } else 0f
        val instrW = lines.maxOfOrNull { instructionPaint.measureText(it) } ?: 0f
        val chipText = offRouteChip()
        offRouteChipPaint.textSize = m.thenLabelText
        val chipW = offRouteChipPaint.measureText(chipText) + m.unit * 0.028f
        val distW = if (off) chipW else distancePaint.measureText(distance)
        val contentW = maxOf(distW, instrW, thenW)
        val cardW = (pad * 2f + tile + gap + contentW).coerceAtMost(maxWidth)

        val distLineH = if (off) m.thenLabelText * 1.75f else m.distanceText * 1.08f
        val instrLineH = m.instructionText * 1.28f
        val thenRowH = if (thenPresent) maxOf(m.thenText * 1.35f, m.thenLabelText * 1.3f) else 0f
        val thenBlockGap = if (thenPresent) m.unit * 0.020f else 0f
        val textH = distLineH + lines.size * instrLineH + thenBlockGap + thenRowH
        val cardH = pad * 2f + maxOf(tile, textH)

        val layout = TurnCardLayout(
            distance = distance,
            offRouteChip = chipText,
            lines = lines,
            thenText = thenText,
            instrW = instrW,
            thenW = thenW,
            cardW = cardW,
            cardH = cardH
        )
        turnCardKey = key
        turnCardLayout = layout
        return layout
    }

    private fun thenLabel(word: String): String = word.uppercase(Locale.ROOT)

    private fun offRouteChip(): String = UiText.t("OFF ROUTE", "HORS ITINÉRAIRE")

    /**
     * Top-left navigation board (Signage): sign-blue board, dark manoeuvre tile with the cream
     * glyph, distance + instruction, and the "THEN / PUIS" row with the next manoeuvre's glyph
     * and text inside the same plate.
     */
    private fun drawTurnCard(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics, maxWidth: Float) {
        val layout = turnCardLayout(frame, m, maxWidth)
        val left = m.contentLeft
        val top = m.contentTop
        val cardW = layout.cardW
        val cardH = layout.cardH
        drawPlate(canvas, left, top, left + cardW, top + cardH, BOARD, m.radius, m)

        // Manoeuvre tile: dark plate, cream outline + cream shadow, cream glyph.
        val tile = m.tile
        val tileLeft = left + m.pad
        val tileTop = top + (cardH - tile) / 2f
        tileShadow.color = SIGN_INK
        canvas.drawRoundRect(
            tileLeft + m.shadowPx * 0.6f, tileTop + m.shadowPx * 0.6f,
            tileLeft + tile + m.shadowPx * 0.6f, tileTop + tile + m.shadowPx * 0.6f,
            m.tileRadius, m.tileRadius, tileShadow
        )
        tileFill.color = ON_BOARD
        canvas.drawRoundRect(tileLeft, tileTop, tileLeft + tile, tileTop + tile, m.tileRadius, m.tileRadius, tileFill)
        tileStroke.color = INK
        tileStroke.strokeWidth = m.outlinePx
        canvas.drawRoundRect(tileLeft, tileTop, tileLeft + tile, tileTop + tile, m.tileRadius, m.tileRadius, tileStroke)
        drawManeuverGlyph(canvas, frame.maneuverType, tileLeft + tile / 2f, tileTop + tile / 2f, tile * 0.62f, INK)

        val pad = m.pad
        val textLeft = tileLeft + tile + m.gap
        val textRight = left + cardW - pad
        val distLineH = if (frame.offRoute) m.thenLabelText * 1.75f else m.distanceText * 1.08f
        val instrLineH = m.instructionText * 1.28f
        val thenRowH = if (layout.thenText.isNotEmpty()) maxOf(m.thenText * 1.35f, m.thenLabelText * 1.3f) else 0f
        val thenBlockGap = if (layout.thenText.isNotEmpty()) m.unit * 0.020f else 0f
        val textH = distLineH + layout.lines.size * instrLineH + thenBlockGap + thenRowH
        var y = top + (cardH - textH) / 2f

        if (frame.offRoute) {
            // Error chip instead of the distance.
            offRouteChipPaint.textSize = m.thenLabelText
            val chipW = offRouteChipPaint.measureText(layout.offRouteChip) + m.unit * 0.028f
            val chipH = m.thenLabelText * 1.55f
            val chipTop = y + (distLineH - chipH) / 2f
            drawPlate(canvas, textLeft, chipTop, textLeft + chipW, chipTop + chipH, ERROR, m.chipRadius, m)
            offRouteChipPaint.color = ON_ERROR
            canvas.drawText(
                layout.offRouteChip, textLeft + m.unit * 0.014f,
                chipTop + chipH / 2f + m.thenLabelText * 0.34f, offRouteChipPaint
            )
            y += distLineH
        } else {
            distancePaint.color = ON_BOARD
            canvas.drawText(layout.distance, textLeft, y + m.distanceText * 0.86f, distancePaint)
            y += distLineH
        }

        instructionPaint.color = ON_BOARD
        for (line in layout.lines) {
            canvas.drawText(line, textLeft, y + m.instructionText * 0.92f, instructionPaint)
            y += instrLineH
        }

        if (layout.thenText.isNotEmpty()) {
            val divY = y + thenBlockGap * 0.45f
            dividerPaint.color = withAlpha(ON_BOARD, 0x59)
            canvas.drawRect(textLeft, divY, textRight, divY + max(1f, m.unit * 0.0016f), dividerPaint)
            y += thenBlockGap
            val rowCy = y + thenRowH / 2f
            val dim = withAlpha(ON_BOARD, 0xD1)
            thenLabelPaint.color = dim
            canvas.drawText(thenLabel(frame.thenLabel), textLeft, rowCy + m.thenLabelText * 0.35f, thenLabelPaint)
            val labelW = thenLabelPaint.measureText(thenLabel(frame.thenLabel))
            val glyph = m.thenText * 1.30f
            val glyphCx = textLeft + labelW + m.unit * 0.012f + glyph / 2f
            drawManeuverGlyph(canvas, frame.nextManeuverType, glyphCx, rowCy, glyph, dim)
            thenPaint.color = dim
            canvas.drawText(
                layout.thenText,
                textLeft + labelW + m.unit * 0.012f + glyph + m.unit * 0.010f,
                rowCy + m.thenText * 0.35f,
                thenPaint
            )
        }
    }

    // -- ETA chip ------------------------------------------------------------------------------

    private data class EtaKey(val clock: String?, val detail: String, val unit: Int, val maxW: Int)
    private class EtaLayout(val clock: String?, val detail: String, val chipW: Float, val chipH: Float)
    private var etaKey: EtaKey? = null
    private var etaLayout: EtaLayout? = null

    private fun etaLayout(frame: CarMapFrame, m: CarHudMetrics): EtaLayout {
        val hasTime = frame.remainingSeconds.isFinite() && frame.remainingSeconds > 0.0
        val clock = if (hasTime) CarNav.arrivalClock(System.currentTimeMillis(), frame.remainingSeconds) else null
        val detailParts = ArrayList<String>(2)
        detailParts += CarNav.formatDistance(frame.remainingMeters)
        if (hasTime) detailParts += CarNav.formatDuration(frame.remainingSeconds)
        val rawDetail = detailParts.joinToString(" · ")
        val key = EtaKey(clock, rawDetail, m.unit.toInt(), m.etaMaxWidth.toInt())
        etaKey?.let { if (it == key) etaLayout?.let { cached -> return cached } }

        etaDetailPaint.textSize = m.etaDetailText
        etaClockPaint.textSize = m.etaClockText
        etaLabelPaint.textSize = m.etaLabelText
        val contentMax = (m.etaMaxWidth - m.pad * 2f).coerceAtLeast(m.unit * 0.10f)
        val detail = ellipsize(rawDetail, etaDetailPaint, contentMax)
        val labelW = etaLabelPaint.measureText(etaLabel())
        val clockW = clock?.let { etaClockPaint.measureText(it) } ?: 0f
        val detailW = etaDetailPaint.measureText(detail)
        val contentW = maxOf(labelW, clockW, detailW).coerceAtMost(contentMax)
        val padY = m.unit * 0.014f
        val lineGap = m.unit * 0.002f
        val labelH = m.etaLabelText * 1.25f
        val clockH = if (clock != null) m.etaClockText * 1.0f else 0f
        val detailH = m.etaDetailText * 1.10f
        val chipW = contentW + m.pad * 2f
        val chipH = padY * 2f + labelH + clockH + detailH + (if (clock != null) lineGap else 0f)
        val layout = EtaLayout(clock, detail, chipW, chipH)
        etaKey = key
        etaLayout = layout
        return layout
    }

    private fun etaLabel(): String = UiText.t("ETA", "ARRIVÉE")

    /** Top-right ETA plate: "ETA / ARRIVÉE" label, arrival clock, "8.6 km · 10 min". */
    private fun drawEtaChip(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics): CarBox? {
        if (!frame.remainingMeters.isFinite()) return null
        val layout = etaLayout(frame, m)
        val right = m.contentRight
        val top = m.contentTop
        val left = right - layout.chipW
        val bottom = top + layout.chipH
        drawPlate(canvas, left, top, right, bottom, PLATE, m.radius, m)

        val padY = m.unit * 0.014f
        val lineGap = m.unit * 0.002f
        val labelH = m.etaLabelText * 1.25f
        val clockH = if (layout.clock != null) m.etaClockText * 1.0f else 0f
        val x = left + m.pad
        var blockTop = top + padY
        etaLabelPaint.color = TEXT_DIM
        canvas.drawText(etaLabel(), x, blockTop + m.etaLabelText * 0.95f, etaLabelPaint)
        blockTop += labelH
        if (layout.clock != null) {
            etaClockPaint.color = TEXT
            canvas.drawText(layout.clock, x, blockTop + m.etaClockText * 0.88f, etaClockPaint)
            blockTop += clockH + lineGap
        }
        etaDetailPaint.color = TEXT_DIM
        canvas.drawText(layout.detail, x, blockTop + m.etaDetailText * 0.88f, etaDetailPaint)
        return CarBox(left, top, right, bottom)
    }

    // -- alert banner --------------------------------------------------------------------------

    /** Bottom-left proximity banner (Signage): ink plate, level-coloured glyph tile, title + distance. */
    private fun drawAlertBanner(canvas: Canvas, alert: CarAlert, m: CarHudMetrics) {
        val levelColour = when (alert.level) {
            ProximityLevel.RED -> LEVEL_RED
            ProximityLevel.ORANGE -> LEVEL_ORANGE
            ProximityLevel.YELLOW -> LEVEL_YELLOW
            ProximityLevel.GREEN -> LEVEL_GREEN
        }
        val tileInk = if (alert.level == ProximityLevel.RED || alert.level == ProximityLevel.ORANGE) Color.WHITE else SIGN_INK
        val h = m.bannerHeight
        val padX = m.unit * 0.018f
        val gap = m.unit * 0.016f
        val tile = h * 0.62f
        val distance = CarNav.formatDistance(alert.distanceMeters)
        val title = alert.title.uppercase(Locale.ROOT)
        distancePaint.textSize = m.bannerText * 1.05f
        bannerTitlePaint.textSize = m.bannerText
        val distW = distancePaint.measureText(distance)
        val maxTitleW = (m.bannerMaxWidth - padX * 2f - tile - gap * 2f - distW).coerceAtLeast(m.unit * 0.06f)
        val fitted = ellipsize(title, bannerTitlePaint, maxTitleW)
        val titleW = bannerTitlePaint.measureText(fitted)
        val w = (padX * 2f + tile + gap + titleW + gap + distW).coerceAtMost(m.bannerMaxWidth)
        val left = m.contentLeft
        val bottom = m.contentBottom
        val top = bottom - h
        drawPlate(canvas, left, top, left + w, bottom, PLATE, m.radius, m)

        // Level-coloured tile with ink outline + small hard shadow.
        val tileLeft = left + padX
        val tileTop = top + (h - tile) / 2f
        tileShadow.color = SIGN_INK
        canvas.drawRoundRect(
            tileLeft + m.shadowPx * 0.5f, tileTop + m.shadowPx * 0.5f,
            tileLeft + tile + m.shadowPx * 0.5f, tileTop + tile + m.shadowPx * 0.5f,
            m.tileRadius, m.tileRadius, tileShadow
        )
        tileFill.color = levelColour
        canvas.drawRoundRect(tileLeft, tileTop, tileLeft + tile, tileTop + tile, m.tileRadius, m.tileRadius, tileFill)
        tileStroke.color = INK
        tileStroke.strokeWidth = m.outlinePx
        canvas.drawRoundRect(tileLeft, tileTop, tileLeft + tile, tileTop + tile, m.tileRadius, m.tileRadius, tileStroke)
        drawAlertGlyph(canvas, alert.kind, tileLeft + tile / 2f, tileTop + tile / 2f, tile * 0.78f, tileInk, levelColour)

        bannerTitlePaint.color = TEXT
        val baseline = top + h / 2f + bannerTitlePaint.textSize * 0.35f
        canvas.drawText(fitted, tileLeft + tile + gap, baseline, bannerTitlePaint)
        distancePaint.color = TEXT
        canvas.drawText(distance, left + w - padX - distW, top + h / 2f + distancePaint.textSize * 0.35f, distancePaint)
    }

    // -- speed dock ----------------------------------------------------------------------------

    private data class SpeedKey(val speed: Int?, val limit: Int?, val over: Boolean, val unit: Int)
    private class SpeedLayout(val speedText: String, val plateW: Float, val plateH: Float)
    private var speedKey: SpeedKey? = null
    private var speedLayout: SpeedLayout? = null

    private fun speedLayout(frame: CarMapFrame, m: CarHudMetrics): SpeedLayout {
        val speed = frame.speedMps
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { Math.round(it * 3.6).toInt() }
        val key = SpeedKey(speed, frame.speedLimitKmh, frame.overSpeed, m.unit.toInt())
        speedKey?.let { if (it == key) speedLayout?.let { cached -> return cached } }
        speedPaint.textSize = m.speedText
        unitPaint.textSize = m.speedUnitText
        val speedText = speed?.toString() ?: "—"
        val speedW = speedPaint.measureText(speedText)
        val unitW = unitPaint.measureText("km/h")
        val padX = m.unit * 0.016f
        val padY = m.unit * 0.012f
        val contentH = maxOf(m.speedRadius * 2f, m.speedText * 1.0f)
        val plateW = padX * 2f + speedW + m.unit * 0.008f + unitW + m.unit * 0.016f + m.speedRadius * 2f
        val plateH = contentH + padY * 2f
        val layout = SpeedLayout(speedText, plateW, plateH)
        speedKey = key
        speedLayout = layout
        return layout
    }

    /**
     * Bottom-right speed dock (Signage plate): current speed + "km/h", then the round European
     * speed-limit sign (white disc, red ring, ink number; "—" plate when unknown) like the phone.
     */
    private fun drawSpeedDock(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics) {
        val layout = speedLayout(frame, m)
        val padX = m.unit * 0.016f
        val padY = m.unit * 0.012f
        val right = m.contentRight
        val bottom = m.contentBottom
        val left = right - layout.plateW
        val top = bottom - layout.plateH
        drawPlate(canvas, left, top, right, bottom, PLATE, m.radius, m)

        val cy = (top + bottom) / 2f
        val radius = m.speedRadius
        val cx = right - padX - radius

        // Roundel.
        val limit = frame.speedLimitKmh
        if (limit != null) {
            signFill.color = Color.WHITE
            canvas.drawCircle(cx, cy, radius, signFill)
            signRing.color = LEVEL_RED
            signRing.strokeWidth = radius * 0.20f
            canvas.drawCircle(cx, cy, radius - signRing.strokeWidth / 2f, signRing)
            signText.textSize = radius * (if (limit >= 100) 0.86f else 0.98f)
            signText.color = SIGN_INK
            canvas.drawText(limit.toString(), cx, cy + signText.textSize * 0.35f, signText)
        } else {
            signFill.color = SURFACE_HIGH
            canvas.drawCircle(cx, cy, radius, signFill)
            signRing.color = OUTLINE_VARIANT
            signRing.strokeWidth = radius * 0.16f
            canvas.drawCircle(cx, cy, radius - signRing.strokeWidth / 2f, signRing)
            signText.textSize = radius * 0.86f
            signText.color = TEXT_DIM
            canvas.drawText("—", cx, cy + signText.textSize * 0.35f, signText)
        }

        // "km/h" then the speed number, right-aligned to the roundel.
        val unitW = unitPaint.measureText("km/h")
        val unitRight = cx - radius - m.unit * 0.016f
        unitPaint.color = TEXT_DIM
        val unitBaseline = cy + m.speedUnitText * 0.35f
        canvas.drawText("km/h", unitRight - unitW, unitBaseline, unitPaint)

        speedPaint.color = if (frame.overSpeed) LEVEL_RED else TEXT
        val speedW = speedPaint.measureText(layout.speedText)
        canvas.drawText(layout.speedText, unitRight - unitW - m.unit * 0.008f - speedW, cy + m.speedText * 0.35f, speedPaint)
    }

    private fun drawAttribution(canvas: Canvas, m: CarHudMetrics) {
        chromeText.textSize = m.attributionText
        chromeText.textAlign = Paint.Align.CENTER
        canvas.drawText("© OpenStreetMap · OpenFreeMap", m.attributionCenterX, m.attributionBaseline, chromeText)
        chromeText.textAlign = Paint.Align.LEFT
    }

    private fun drawHint(canvas: Canvas, m: CarHudMetrics, text: String) {
        chromeText.textSize = m.unit * 0.045f
        chromeText.textAlign = Paint.Align.CENTER
        canvas.drawText(
            text,
            (m.safeLeft + m.safeRight) / 2f,
            (m.safeTop + m.safeBottom) / 2f,
            chromeText
        )
        chromeText.textAlign = Paint.Align.LEFT
    }

    private fun withAlpha(argb: Int, alpha: Int): Int = (alpha shl 24) or (argb and 0x00FFFFFF)

    /** Word-wraps [text] to [maxWidth], at most [maxLines]; the last line is ellipsized. */
    private fun wrapLines(text: String, paint: Paint, maxWidth: Float, maxLines: Int): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val lines = ArrayList<String>(maxLines)
        val current = StringBuilder()
        var i = 0
        while (i < words.size) {
            val word = words[i]
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (current.isEmpty() || paint.measureText(candidate) <= maxWidth) {
                current.setLength(0)
                current.append(candidate)
                i++
                continue
            }
            lines += current.toString()
            current.setLength(0)
            if (lines.size == maxLines) {
                lines[lines.lastIndex] = ellipsize(lines.last() + " …", paint, maxWidth)
                return lines
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines.map { ellipsize(it, paint, maxWidth) }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var cut = text
        while (cut.length > 1 && paint.measureText("$cut…") > maxWidth) {
            cut = cut.dropLast(1)
        }
        return cut.trimEnd() + "…"
    }

    // -- glyphs ---------------------------------------------------------------------------------

    /** Manoeuvre arrow glyph, Valhalla DirectionsType codes, drawn in [colour]. */
    private fun drawManeuverGlyph(canvas: Canvas, type: Int, cx: Float, cy: Float, size: Float, colour: Int) {
        val s = size
        val p = glyphPaint
        p.color = colour
        p.strokeWidth = s * 0.14f
        val path = Path()
        val right = Path()
        fun head(target: Path, tipX: Float, tipY: Float, dirX: Float, dirY: Float) {
            val len = Math.hypot(dirX.toDouble(), dirY.toDouble()).takeIf { it > 1e-6 } ?: 1.0
            val ux = (dirX / len).toFloat()
            val uy = (dirY / len).toFloat()
            val px = -uy
            val py = ux
            val l = s * 0.27f
            val spread = s * 0.25f
            target.moveTo(tipX - ux * l + px * spread, tipY - uy * l + py * spread)
            target.lineTo(tipX, tipY)
            target.lineTo(tipX - ux * l - px * spread, tipY - uy * l - py * spread)
        }
        fun straight(target: Path) {
            target.moveTo(cx, cy + s * 0.42f)
            target.lineTo(cx, cy - s * 0.28f)
            head(target, cx, cy - s * 0.40f, 0f, -1f)
        }
        fun bend(target: Path, dir: Int, angle: Int) {
            val sg = dir.toFloat()
            when (angle) {
                0 -> { // slight
                    val stemX = cx - s * 0.12f * sg
                    target.moveTo(stemX, cy + s * 0.42f)
                    target.lineTo(stemX, cy + s * 0.14f)
                    target.lineTo(cx + s * 0.24f * sg, cy - s * 0.24f)
                    head(target, cx + s * 0.34f * sg, cy - s * 0.34f, sg * 0.707f, -0.707f)
                }
                2 -> { // sharp
                    val stemX = cx - s * 0.24f * sg
                    target.moveTo(stemX, cy + s * 0.42f)
                    target.lineTo(stemX, cy + s * 0.02f)
                    target.lineTo(cx + s * 0.10f * sg, cy + s * 0.02f)
                    head(target, cx + s * 0.30f * sg, cy + s * 0.18f, sg * 0.8f, 0.6f)
                }
                else -> { // normal
                    val stemX = cx - s * 0.22f * sg
                    target.moveTo(stemX, cy + s * 0.42f)
                    target.lineTo(stemX, cy - s * 0.02f)
                    target.lineTo(cx + s * 0.20f * sg, cy - s * 0.02f)
                    head(target, cx + s * 0.34f * sg, cy - s * 0.02f, sg, 0f)
                }
            }
        }
        fun uTurn(target: Path, dir: Int) {
            val sg = dir.toFloat()
            val x = cx + s * 0.16f * sg
            target.moveTo(x, cy + s * 0.42f)
            target.lineTo(x, cy - s * 0.04f)
            target.quadTo(x, cy - s * 0.30f, cx, cy - s * 0.30f)
            target.quadTo(x - s * 0.32f * sg, cy - s * 0.30f, x - s * 0.32f * sg, cy - s * 0.04f)
            target.lineTo(x - s * 0.32f * sg, cy + s * 0.18f)
            head(target, x - s * 0.32f * sg, cy + s * 0.30f, 0f, 1f)
        }
        val target = when (type) {
            // Destination (4, 5, 6): flag.
            4, 5, 6 -> {
                path.moveTo(cx - s * 0.18f, cy + s * 0.42f)
                path.lineTo(cx - s * 0.18f, cy - s * 0.34f)
                path.lineTo(cx + s * 0.26f, cy - s * 0.20f)
                path.lineTo(cx - s * 0.18f, cy - s * 0.04f)
                path
            }
            12 -> { uTurn(right, 1); right }
            13 -> { uTurn(right, -1); right }
            // Roundabout enter / exit (26, 27): circle + arrow out.
            26, 27 -> {
                path.addCircle(cx, cy, s * 0.24f, Path.Direction.CW)
                path.moveTo(cx, cy + s * 0.44f)
                path.lineTo(cx, cy + s * 0.24f)
                head(path, cx + s * 0.02f, cy - s * 0.42f, 0f, -1f)
                path
            }
            // Slight right / keep right.
            9, 23 -> { bend(path, 1, 0); path }
            // Normal right / on-ramp right / exit right / merge right.
            10, 18, 20, 37 -> { bend(path, 1, 1); path }
            11 -> { bend(path, 1, 2); path }
            // Slight left / keep left.
            16, 24 -> { bend(path, -1, 0); path }
            // Normal left / on-ramp left / exit left / merge left.
            15, 19, 21, 38 -> { bend(path, -1, 1); path }
            14 -> { bend(path, -1, 2); path }
            // Straight / depart / continue / ramp straight / stay straight / becomes / ferry.
            else -> { straight(path); path }
        }
        canvas.drawPath(target, p)
    }

    /** Banner glyph in [fillColour], cut-outs in [cutColour]: camera / shield / warning triangle. */
    private fun drawAlertGlyph(
        canvas: Canvas,
        kind: CarMarkerKind,
        cx: Float,
        cy: Float,
        size: Float,
        fillColour: Int,
        cutColour: Int
    ) {
        val s = size
        glyphFillPaint.color = fillColour
        glyphCutPaint.color = cutColour
        when (kind) {
            CarMarkerKind.CAMERA -> {
                val w = s * 0.72f
                val h = s * 0.50f
                val bodyTop = cy - h / 2f + s * 0.06f
                val bodyBottom = cy + h / 2f + s * 0.06f
                canvas.drawRoundRect(cx - w / 2f, bodyTop, cx + w / 2f, bodyBottom, s * 0.10f, s * 0.10f, glyphFillPaint)
                canvas.drawRect(cx - w * 0.22f, cy - h * 0.5f - s * 0.02f, cx + w * 0.10f, cy - h * 0.5f + s * 0.10f, glyphFillPaint)
                val bodyCy = (bodyTop + bodyBottom) / 2f
                canvas.drawCircle(cx, bodyCy, s * 0.17f, glyphCutPaint)
                canvas.drawCircle(cx, bodyCy, s * 0.07f, glyphFillPaint)
            }
            CarMarkerKind.POLICE -> {
                val path = Path()
                path.moveTo(cx, cy - s * 0.36f)
                path.lineTo(cx + s * 0.30f, cy - s * 0.22f)
                path.lineTo(cx + s * 0.26f, cy + s * 0.10f)
                path.lineTo(cx, cy + s * 0.38f)
                path.lineTo(cx - s * 0.26f, cy + s * 0.10f)
                path.lineTo(cx - s * 0.30f, cy - s * 0.22f)
                path.close()
                canvas.drawPath(path, glyphFillPaint)
            }
            CarMarkerKind.HAZARD -> {
                val path = Path()
                path.moveTo(cx, cy - s * 0.36f)
                path.lineTo(cx + s * 0.36f, cy + s * 0.32f)
                path.lineTo(cx - s * 0.36f, cy + s * 0.32f)
                path.close()
                canvas.drawPath(path, glyphFillPaint)
                canvas.drawRect(cx - s * 0.045f, cy - s * 0.14f, cx + s * 0.045f, cy + s * 0.10f, glyphCutPaint)
                canvas.drawCircle(cx, cy + s * 0.21f, s * 0.05f, glyphCutPaint)
            }
        }
    }

    // -- paints -------------------------------------------------------------------------------

    private val mapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val mapDst = RectF()
    private val routePath = Path()
    private val trafficPath = Path()
    private val cursorPath = Path()

    private val black = Typeface.create("sans-serif-black", Typeface.BOLD)
    private val regularBold = Typeface.create("sans-serif", Typeface.BOLD)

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
    private val trafficPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 10f
    }
    private val markerFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val destFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = ROUTE }
    private val cameraFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = LEVEL_RED }
    private val policeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.rgb(59, 130, 246) }
    private val hazardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = LEVEL_ORANGE }
    private val alertRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val maneuverRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ROUTE
        strokeWidth = 5f
    }
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val cursorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = SIGN_INK
        strokeWidth = 5f
        strokeJoin = Paint.Join.ROUND
    }
    private val plateFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val plateShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val plateStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val tileFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tileShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tileStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = INK
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glyphFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glyphCutPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val inkFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = SIGN_INK }
    private val fuelDotFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = LEVEL_YELLOW }
    private var fuelChipRadius = 6f
    private val fuelText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = regularBold
        color = TEXT
    }
    private val distancePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        color = TEXT
    }
    private val instructionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = regularBold
        color = TEXT
    }
    private val thenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = regularBold
        color = TEXT_DIM
    }
    private val thenLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        letterSpacing = 0.12f
        color = TEXT_DIM
    }
    private val offRouteChipPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        letterSpacing = 0.10f
        color = ON_ERROR
    }
    private val etaLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        letterSpacing = 0.12f
        color = TEXT_DIM
    }
    private val etaClockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        color = TEXT
    }
    private val etaDetailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = regularBold
        color = TEXT_DIM
    }
    private val bannerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        letterSpacing = 0.06f
        color = TEXT
    }
    private val signFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val signRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = LEVEL_RED
        strokeWidth = 7f
    }
    private val signText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = black
        color = SIGN_INK
    }
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = black
        color = TEXT
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = regularBold
        color = TEXT_DIM
    }
    private val chromeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT_DIM
        typeface = regularBold
    }

    companion object {
        const val TAG = "RadarWayCar"
        const val RETRY_BACKOFF_MS = 3_000L
        const val SLOW_FRAME_MS = 14.0
        const val TIMING_EVERY_FRAMES = 40L

        val BACKGROUND: Int = Color.rgb(11, 18, 24)

        // Signage palette tokens (ui/Theme.kt, night scheme).
        val PLATE: Int = Color.rgb(0x17, 0x1B, 0x1F)        // surface
        val PLATE_2: Int = Color.rgb(0x1F, 0x24, 0x29)      // surfaceVariant
        val SURFACE_HIGH: Int = Color.rgb(0x25, 0x2B, 0x31) // surfaceContainerHighest
        val INK: Int = Color.rgb(0xED, 0xE6, 0xD6)          // outline (cream ink)
        val TEXT: Int = Color.rgb(0xF2, 0xEC, 0xDD)         // onSurface
        val TEXT_DIM: Int = Color.rgb(0xB9, 0xAF, 0x9C)     // onSurfaceVariant
        val BOARD: Int = Color.rgb(0x6E, 0x9B, 0xFF)        // primary (sign blue board)
        val ON_BOARD: Int = Color.rgb(0x04, 0x12, 0x3A)     // onPrimary (ink on the board)
        val ERROR: Int = Color.rgb(0xF2, 0x6D, 0x5E)        // error
        val ON_ERROR: Int = Color.rgb(0x2A, 0x07, 0x03)     // onError
        val OUTLINE_VARIANT: Int = Color.rgb(0x3A, 0x41, 0x48)
        val LEVEL_RED: Int = Color.rgb(0xD9, 0x30, 0x25)
        val LEVEL_ORANGE: Int = Color.rgb(0xE8, 0x64, 0x1B)
        val LEVEL_YELLOW: Int = Color.rgb(0xE9, 0xB1, 0x00)
        val LEVEL_GREEN: Int = Color.rgb(0x1E, 0x8E, 0x4E)
        val SIGN_INK: Int = Color.rgb(0x10, 0x14, 0x18)     // sign plate ink / hard shadow

        val ROUTE: Int = Color.rgb(110, 155, 255)           // Signage night route blue
        val ROUTE_CASING: Int = Color.rgb(8, 11, 14)
    }
}
