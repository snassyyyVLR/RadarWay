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
import kotlin.math.min
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.Style
import org.maplibre.android.snapshotter.MapSnapshotter

/**
 * Draws the Android Auto map surface: a MapLibre snapshot (the Signage night style, without the
 * library's baked-in logo/attribution banner) as the base layer, then — with plain [Canvas]
 * drawing — the route, markers, the animated car cursor, and the app's own HUD.
 *
 * **Base map pipeline.** One [MapSnapshotter] is created on the main thread and re-used for the
 * whole session (MapLibre's supported reuse pattern: `setCameraPosition` + `start` again; the
 * style is parsed once). Each snapshot covers the surface plus an overscan margin
 * ([CarSnapshots]) and is rendered at most [CarSnapshots.LONG_SIDE_CAP_PX] pixels on its long
 * side. Every frame the bitmap is drawn translated / rotated / scaled so it stays aligned with
 * the live view ([CarSnapshots.transform]); a fresh snapshot is requested only when the view
 * leaves the covered area or the bearing/scale drifted too far, i.e. every few seconds of
 * driving instead of on every GPS fix — so the base map moves smoothly between snapshots and
 * there is no per-fix snapshotter/bitmap churn. Overlays are projected with the live
 * [CarView] itself, so they are exact and interpolated (the screen samples [CarPose] at the
 * render loop rate).
 *
 * **HUD.** Drawn on the surface because this head unit renders no Car App navigation card or
 * action strip: top-left turn card (manoeuvre tile, distance, instruction, and the "then …"
 * next manoeuvre as a second line of the same card), top-right ETA chip (arrival clock +
 * distance · duration), bottom-left proximity alert banner, bottom-right speed-limit roundel +
 * current speed, and one small attribution line. All geometry comes from [CarHudMetrics] so
 * the layout scales coherently with the surface and stays inside the host safe area.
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

    @Volatile
    private var lastSurfaceLog = ""

    /**
     * Draws one frame. [safe] is the part of the surface not covered by host chrome (null or
     * empty = the whole surface). [frame] carries the engine state, [pose] the interpolated car
     * pose for this frame, [camera] the user's pan/zoom.
     */
    fun draw(
        surface: Surface,
        width: Int,
        height: Int,
        frame: CarMapFrame,
        pose: CarPose,
        camera: CarCamera,
        safe: Rect?
    ) {
        if (width <= 0 || height <= 0 || !surface.isValid) return
        val posePosition = pose.position ?: frame.position
        val view = CarView.resolve(
            position = posePosition,
            frameHeadingDeg = if (pose.position != null) pose.headingDeg else frame.headingDeg,
            frameSpeedMps = pose.speedMps ?: frame.speedMps,
            camera = camera,
            widthPx = width.toFloat(),
            heightPx = height.toFloat()
        )
        if (view != null) ensureSnapshot(view, width, height)
        val proj = view?.projection()
        val metrics = CarHudLayout.metrics(
            width, height,
            safe?.left ?: 0, safe?.top ?: 0, safe?.right ?: width, safe?.bottom ?: height
        )

        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "lockCanvas failed", t)
            return
        } ?: return
        try {
            canvas.drawColor(BACKGROUND)
            val spec = snapshotSpec
            val bmp = snapshot
            if (view != null && proj != null && spec != null && bmp != null && !bmp.isRecycled) {
                drawBaseMap(canvas, bmp, spec, view, proj, width, height)
            }
            if (proj != null && posePosition != null) {
                drawOverlays(canvas, proj, frame, pose, width, height, metrics.unit)
            }
            if (posePosition == null) {
                drawHint(canvas, metrics, UiText.t("Waiting for GPS…", "En attente du GPS…"))
            }
            drawHud(canvas, frame, metrics)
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
        proj: CarProjection,
        width: Int,
        height: Int
    ) {
        val t = CarSnapshots.transform(spec, view, width, height)
        canvas.save()
        canvas.clipRect(0f, 0f, width.toFloat(), height.toFloat())
        canvas.translate(t.anchorX, t.anchorY)
        if (t.rotationDeg != 0f) canvas.rotate(t.rotationDeg)
        if (t.scale != 1f) canvas.scale(t.scale, t.scale)
        mapDst.set(-spec.widthPx / 2f, -spec.heightPx / 2f, spec.widthPx / 2f, spec.heightPx / 2f)
        canvas.drawBitmap(bmp, null, mapDst, mapPaint)
        canvas.restore()
        if (Log.isLoggable(TAG, Log.VERBOSE)) {
            val log = "${width}x$height spec=${spec.bitmapWidth}x${spec.bitmapHeight}"
            if (log != lastSurfaceLog) {
                lastSurfaceLog = log
                Log.d(TAG, "drawing base map $log rot=${t.rotationDeg} scale=${t.scale}")
            }
        }
    }

    /** Requests a fresh snapshot when the live view left the covered area (never while one is in flight). */
    private fun ensureSnapshot(view: CarView, width: Int, height: Int) {
        val current = snapshotSpec
        if (!CarSnapshots.needsRefresh(current, view, width, height)) return
        if (SystemClock.elapsedRealtime() < retryAfterMs) return
        val spec = CarSnapshots.specFor(view, width, height)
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
        val route = frame.route
        if (route.size >= 2) {
            val path = Path()
            val from = frame.routeStartIndex.coerceIn(0, route.size - 1)
            for (i in from until route.size) {
                val p = proj.project(route[i])
                if (i == from) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            routeCasing.strokeWidth = unit * 0.026f
            routePaint.strokeWidth = unit * 0.015f
            canvas.drawPath(path, routeCasing)
            canvas.drawPath(path, routePaint)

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

        // Ring around the alerting marker, coloured by the proximity level.
        frame.alert?.let { alert ->
            val colour = when (alert.level) {
                ProximityLevel.RED -> CAMERA
                ProximityLevel.ORANGE -> HAZARD
                ProximityLevel.YELLOW -> YELLOW
                ProximityLevel.GREEN -> 0
            }
            if (colour != 0) {
                val p = proj.project(alert.position)
                if (proj.onScreen(p, unit * 0.06f)) {
                    alertRing.color = colour
                    alertRing.strokeWidth = unit * 0.006f
                    canvas.drawCircle(p.x, p.y, unit * 0.036f, alertRing)
                }
            }
        }

        // Car cursor: an upward-pointing arrow at the animated (interpolated) position.
        val anchor = proj.project(pose.position ?: frame.position ?: return)
        val c = unit * 0.028f
        val cursor = Path()
        cursor.moveTo(anchor.x, anchor.y - c)
        cursor.lineTo(anchor.x - c * 0.72f, anchor.y + c * 0.85f)
        cursor.lineTo(anchor.x, anchor.y + c * 0.45f)
        cursor.lineTo(anchor.x + c * 0.72f, anchor.y + c * 0.85f)
        cursor.close()
        cursorStroke.strokeWidth = unit * 0.010f
        canvas.drawPath(cursor, cursorStroke)
        canvas.drawPath(cursor, cursorFill)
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

    /**
     * Top-left turn card: manoeuvre tile, distance and instruction, and — inside the same card
     * as its second line — the next manoeuvre ("then …") with its own small glyph.
     */
    private fun drawTurnCard(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics, maxWidth: Float) {
        val pad = m.pad
        val tile = m.tile
        val gap = m.gap
        val off = frame.offRoute
        val contentMax = (maxWidth - pad * 2f - tile - gap).coerceAtLeast(m.unit * 0.10f)

        distancePaint.textSize = m.distanceText
        instructionPaint.textSize = m.instructionText
        val distance = CarNav.formatDistance(frame.distanceToManeuverMeters)
        val lines = if (off) {
            listOf(UiText.t("Off route — rerouting…", "Hors itinéraire — recalcul…"))
        } else {
            wrapLines(frame.instruction, instructionPaint, contentMax, 2)
        }

        val next = frame.nextInstruction?.trim().orEmpty()
        val thenPresent = next.isNotEmpty() && !off
        val thenGlyph = m.thenText * 1.45f
        val thenGapX = m.unit * 0.012f
        thenPaint.textSize = m.thenText
        val thenText = if (thenPresent) {
            val label = UiText.t("then", "puis")
            ellipsize("$label $next", thenPaint, (contentMax - thenGlyph - thenGapX).coerceAtLeast(m.unit * 0.05f))
        } else ""

        val distW = if (off) 0f else distancePaint.measureText(distance)
        val instrW = lines.maxOfOrNull { instructionPaint.measureText(it) } ?: 0f
        val thenW = if (thenPresent) thenGlyph + thenGapX + thenPaint.measureText(thenText) else 0f
        val contentW = maxOf(distW, instrW, thenW)
        val cardW = (pad * 2f + tile + gap + contentW).coerceAtMost(maxWidth)

        val distLineH = if (off) 0f else m.distanceText * 1.08f
        val instrLineH = m.instructionText * 1.28f
        val thenRowH = if (thenPresent) m.thenText * 1.35f else 0f
        val thenBlockGap = if (thenPresent) m.unit * 0.020f else 0f
        val textH = distLineH + lines.size * instrLineH + thenBlockGap + thenRowH
        val cardH = pad * 2f + maxOf(tile, textH)

        val left = m.contentLeft
        val top = m.contentTop
        val card = CarBox(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(RectF(card.left, card.top, card.right, card.bottom), m.radius, m.radius, panelFill)

        val tileLeft = left + pad
        val tileTop = top + (cardH - tile) / 2f
        val tileRect = RectF(tileLeft, tileTop, tileLeft + tile, tileTop + tile)
        canvas.drawRoundRect(tileRect, m.radius * 0.85f, m.radius * 0.85f, tileFill)
        drawManeuverGlyph(canvas, frame.maneuverType, tileRect.centerX(), tileRect.centerY(), tile * 0.70f)

        val textLeft = tileLeft + tile + gap
        var y = top + (cardH - textH) / 2f
        if (!off) {
            distancePaint.color = Color.WHITE
            canvas.drawText(distance, textLeft, y + m.distanceText * 0.88f, distancePaint)
            y += distLineH
        }
        instructionPaint.color = if (off) HAZARD else Color.argb(235, 226, 232, 240)
        for (line in lines) {
            canvas.drawText(line, textLeft, y + m.instructionText * 0.92f, instructionPaint)
            y += instrLineH
        }
        if (thenPresent) {
            val divY = y + thenBlockGap * 0.45f
            dividerPaint.color = Color.argb(40, 255, 255, 255)
            canvas.drawRect(textLeft, divY, card.right - pad, divY + maxOf(1f, m.unit * 0.0016f), dividerPaint)
            y += thenBlockGap
            val rowCy = y + thenRowH / 2f
            drawManeuverGlyph(canvas, frame.nextManeuverType, textLeft + thenGlyph / 2f, rowCy, thenGlyph)
            thenPaint.color = Color.argb(225, 226, 232, 240)
            canvas.drawText(thenText, textLeft + thenGlyph + thenGapX, rowCy + m.thenText * 0.35f, thenPaint)
        }
    }

    /**
     * Top-right ETA chip: arrival clock ("18:56") over "8.6 km · 10 min". Returns its box so the
     * turn card can stop short of it.
     */
    private fun drawEtaChip(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics): CarBox? {
        if (!frame.remainingMeters.isFinite()) return null
        val hasTime = frame.remainingSeconds.isFinite() && frame.remainingSeconds > 0.0
        val clock = if (hasTime) CarNav.arrivalClock(System.currentTimeMillis(), frame.remainingSeconds) else null
        val detailParts = ArrayList<String>(2)
        detailParts += CarNav.formatDistance(frame.remainingMeters)
        if (hasTime) detailParts += CarNav.formatDuration(frame.remainingSeconds)

        val padX = m.pad
        val padY = m.unit * 0.016f
        val lineGap = m.unit * 0.004f
        val contentMax = (m.etaMaxWidth - padX * 2f).coerceAtLeast(m.unit * 0.10f)
        etaDetailPaint.textSize = m.etaDetailText
        etaClockPaint.textSize = m.etaClockText
        val detail = ellipsize(detailParts.joinToString(" · "), etaDetailPaint, contentMax)
        val clockW = clock?.let { etaClockPaint.measureText(it) } ?: 0f
        val detailW = etaDetailPaint.measureText(detail)
        val contentW = maxOf(clockW, detailW).coerceAtMost(contentMax)
        val clockH = if (clock != null) m.etaClockText * 1.0f else 0f
        val detailH = m.etaDetailText * 1.08f
        val chipW = contentW + padX * 2f
        val chipH = padY * 2f + clockH + (if (clock != null) lineGap else 0f) + detailH
        val right = m.contentRight
        val top = m.contentTop
        val box = CarBox(right - chipW, top, right, top + chipH)
        canvas.drawRoundRect(RectF(box.left, box.top, box.right, box.bottom), m.radius, m.radius, panelFill)

        val textX = box.left + padX
        var baseline = top + padY + m.etaDetailText * 0.87f
        if (clock != null) {
            canvas.drawText(clock, textX, top + padY + m.etaClockText * 0.87f, etaClockPaint)
            baseline = top + padY + clockH + lineGap + m.etaDetailText * 0.87f
        }
        canvas.drawText(detail, textX, baseline, etaDetailPaint)
        return box
    }

    /** Bottom-left proximity banner: coloured by kind, white glyph + title + distance. */
    private fun drawAlertBanner(canvas: Canvas, alert: CarAlert, m: CarHudMetrics) {
        val colour = when (alert.kind) {
            CarMarkerKind.CAMERA -> CAMERA
            CarMarkerKind.POLICE -> POLICE_BANNER
            CarMarkerKind.HAZARD -> HAZARD
        }
        val h = m.bannerHeight
        val padX = m.unit * 0.020f
        val gap = m.unit * 0.016f
        val tile = h * 0.62f
        val distance = CarNav.formatDistance(alert.distanceMeters)
        distancePaint.textSize = m.bannerText * 1.05f
        bannerTitlePaint.textSize = m.bannerText
        val distW = distancePaint.measureText(distance)
        val maxTitleW = (m.bannerMaxWidth - padX * 2f - tile - gap * 2f - distW).coerceAtLeast(m.unit * 0.06f)
        val title = ellipsize(alert.title, bannerTitlePaint, maxTitleW)
        val titleW = bannerTitlePaint.measureText(title)
        val w = (padX * 2f + tile + gap + titleW + gap + distW).coerceAtMost(m.bannerMaxWidth)
        val left = m.contentLeft
        val bottom = m.contentBottom
        val banner = RectF(left, bottom - h, left + w, bottom)
        bannerPaint.color = colour
        canvas.drawRoundRect(banner, m.radius, m.radius, bannerPaint)

        drawAlertGlyph(canvas, alert.kind, left + padX + tile / 2f, banner.centerY(), tile * 0.86f)

        bannerTitlePaint.color = Color.WHITE
        val baseline = banner.centerY() + bannerTitlePaint.textSize * 0.35f
        canvas.drawText(title, banner.left + padX + tile + gap, baseline, bannerTitlePaint)
        distancePaint.color = Color.WHITE
        canvas.drawText(distance, banner.right - padX - distW, banner.centerY() + distancePaint.textSize * 0.35f, distancePaint)
    }

    /**
     * Bottom-right speed dock: the speed-limit roundel and the current speed ("53 km/h", red
     * while over the limit), compact like the phone dock.
     */
    private fun drawSpeedDock(canvas: Canvas, frame: CarMapFrame, m: CarHudMetrics) {
        val radius = m.speedRadius
        val cx = m.contentRight - radius
        val cy = m.contentBottom - radius
        val kmh = frame.speedLimitKmh
        var rightEdge = m.contentRight
        if (kmh != null) {
            canvas.drawCircle(cx, cy, radius, if (frame.overSpeed) overSpeedFill else signFill)
            signRing.strokeWidth = radius * 0.17f
            canvas.drawCircle(cx, cy, radius - signRing.strokeWidth / 2f, signRing)
            signText.textSize = radius * 0.95f
            signText.color = if (frame.overSpeed) Color.WHITE else SIGN_INK
            canvas.drawText(kmh.toString(), cx, cy + signText.textSize * 0.35f, signText)
            rightEdge = cx - radius - m.unit * 0.018f
        }
        val speed = frame.speedMps
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { Math.round(it * 3.6).toInt() }
        if (speed != null) {
            unitPaint.textSize = m.speedUnitText
            val unitLabel = "km/h"
            val unitW = unitPaint.measureText(unitLabel)
            unitPaint.color = Color.argb(220, 226, 232, 240)
            val baseline = cy + unitPaint.textSize * 0.35f
            val unitLeft = rightEdge - unitW
            drawOutlinedText(canvas, unitLabel, unitLeft, baseline, unitPaint, unitOutline)
            speedPaint.textSize = m.speedText
            speedPaint.color = if (frame.overSpeed) CAMERA else Color.WHITE
            val label = speed.toString()
            val speedRight = unitLeft - m.unit * 0.012f
            drawOutlinedText(
                canvas, label, speedRight - speedPaint.measureText(label),
                cy + speedPaint.textSize * 0.35f, speedPaint, speedOutline
            )
        }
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

    /** Text with a dark outline so it stays readable over bright roads (speed, km/h). */
    private fun drawOutlinedText(canvas: Canvas, text: String, x: Float, baseline: Float, fill: Paint, outline: Paint) {
        outline.textSize = fill.textSize
        outline.textAlign = fill.textAlign
        outline.strokeWidth = fill.textSize * 0.14f
        canvas.drawText(text, x, baseline, outline)
        canvas.drawText(text, x, baseline, fill)
    }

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

    /** Manoeuvre arrow glyph, Valhalla DirectionsType codes (white strokes). */
    private fun drawManeuverGlyph(canvas: Canvas, type: Int, cx: Float, cy: Float, size: Float) {
        val s = size
        val p = glyphPaint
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

    /** Banner glyph: white camera / shield / warning triangle. */
    private fun drawAlertGlyph(canvas: Canvas, kind: CarMarkerKind, cx: Float, cy: Float, size: Float) {
        val s = size
        when (kind) {
            CarMarkerKind.CAMERA -> {
                val w = s * 0.72f
                val h = s * 0.50f
                val body = RectF(cx - w / 2f, cy - h / 2f + s * 0.06f, cx + w / 2f, cy + h / 2f + s * 0.06f)
                canvas.drawRoundRect(body, s * 0.10f, s * 0.10f, glyphFill)
                canvas.drawRect(cx - w * 0.22f, cy - h * 0.5f - s * 0.02f, cx + w * 0.10f, cy - h * 0.5f + s * 0.10f, glyphFill)
                glyphCut.color = bannerPaint.color
                canvas.drawCircle(cx, body.centerY(), s * 0.17f, glyphCut)
                canvas.drawCircle(cx, body.centerY(), s * 0.07f, glyphFill)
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
                canvas.drawPath(path, glyphFill)
            }
            CarMarkerKind.HAZARD -> {
                val path = Path()
                path.moveTo(cx, cy - s * 0.36f)
                path.lineTo(cx + s * 0.36f, cy + s * 0.32f)
                path.lineTo(cx - s * 0.36f, cy + s * 0.32f)
                path.close()
                canvas.drawPath(path, glyphFill)
                glyphCut.color = bannerPaint.color
                canvas.drawRect(cx - s * 0.045f, cy - s * 0.14f, cx + s * 0.045f, cy + s * 0.10f, glyphCut)
                canvas.drawCircle(cx, cy + s * 0.21f, s * 0.05f, glyphCut)
            }
        }
    }

    // -- paints -------------------------------------------------------------------------------

    private val mapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    private val mapDst = RectF()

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
    private val destFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = ROUTE }
    private val cameraFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = CAMERA }
    private val policeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = POLICE }
    private val hazardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = HAZARD }
    private val alertRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val maneuverRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = ROUTE
        strokeWidth = 5f
    }
    private val cursorFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val cursorStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = CURSOR_INK
        strokeWidth = 5f
        strokeJoin = Paint.Join.ROUND
    }
    private val panelFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = PANEL }
    private val tileFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = TILE }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val glyphFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val glyphCut = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val distancePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
    }
    private val instructionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT
        color = Color.argb(235, 226, 232, 240)
    }
    private val etaClockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
    }
    private val etaDetailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT
        color = Color.argb(225, 226, 232, 240)
    }
    private val thenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT
        color = Color.argb(225, 226, 232, 240)
    }
    private val bannerTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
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
    private val speedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
    }
    private val unitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.argb(220, 226, 232, 240)
    }
    private val speedOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE
        color = OUTLINE
    }
    private val unitOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        style = Paint.Style.STROKE
        color = OUTLINE
    }
    private val chromeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(150, 226, 232, 240)
        typeface = Typeface.DEFAULT_BOLD
    }

    companion object {
        const val TAG = "RadarWayCar"
        const val RETRY_BACKOFF_MS = 3_000L

        val BACKGROUND: Int = Color.rgb(11, 18, 24)
        val ROUTE: Int = Color.rgb(110, 155, 255)       // Signage night route blue
        val ROUTE_CASING: Int = Color.rgb(8, 11, 14)
        val CAMERA: Int = Color.rgb(217, 48, 37)        // Signage red
        val POLICE: Int = Color.rgb(59, 130, 246)       // readable blue on the night map
        val POLICE_BANNER: Int = Color.rgb(37, 99, 235)
        val HAZARD: Int = Color.rgb(232, 100, 27)       // Signage orange
        val YELLOW: Int = Color.rgb(255, 214, 10)
        val SIGN_INK: Int = Color.rgb(16, 20, 24)
        val CURSOR_INK: Int = Color.rgb(8, 11, 14)
        val OUTLINE: Int = Color.rgb(10, 14, 18)
        val PANEL: Int = Color.argb(214, 13, 17, 23)
        val TILE: Int = Color.rgb(46, 98, 233)
    }
}
