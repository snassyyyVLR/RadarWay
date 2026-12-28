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
import android.util.Log
import android.view.Surface
import com.radarway.app.core.LatLon
import com.radarway.app.core.ProximityLevel
import com.radarway.app.map.SignageStyle
import com.radarway.app.ui.UiText
import java.util.Locale
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.snapshotter.MapSnapshotter

/**
 * Draws the Android Auto map surface: a MapLibre snapshot (the Signage night style, without the
 * library's baked-in logo/attribution banner) as the base layer, then — with plain [Canvas]
 * drawing — the route, markers, the car cursor, and the app's own HUD.
 *
 * The HUD is drawn on the surface because this head unit does not render the Car App Library
 * navigation card or action strip in navigation mode: top-left turn card (manoeuvre arrow,
 * distance, instruction), top-right ETA chip ("18:56 · 8.6 km · 10 min") with the "then" line,
 * bottom-left proximity alert banner, bottom-right speed-limit roundel + current speed, and a
 * small attribution line. Everything is laid out inside the surface's safe area
 * ([SurfaceCallback.onVisibleAreaChanged]-style [Rect]) so host chrome never covers it.
 *
 * Threading: [draw] runs on the screen's single render worker; the snapshot callback (MapLibre
 * uses its own thread) only swaps the bitmap reference and asks the screen to redraw through
 * [onSnapshotReady]. The snapshot is requested on the main thread — MapLibre's MapSnapshotter
 * refuses to be constructed or started anywhere else. A new snapshot is requested only when the
 * camera moved ~20 px of ground, the bearing turned 2° or the zoom changed 0.05; while it is in
 * flight the overlays stay projected with the snapshot currently on screen so they never drift.
 */
class CarSurfaceRenderer(
    private val context: Context,
    private val onSnapshotReady: () -> Unit
) {

    /** The exactly-specified camera of one snapshot: its target, bearing and zoom. */
    internal data class MapView(val centre: LatLon, val headingDeg: Double, val zoom: Double) {
        fun metersPerPixel(): Double = CarProjection.metersPerPixelForZoom(centre.lat, zoom)
        fun projection(width: Int, height: Int): CarProjection =
            CarProjection(centre, headingDeg, metersPerPixel(), width.toFloat(), height.toFloat())
        fun key(width: Int, height: Int): String = String.format(
            Locale.ROOT, "%.5f,%.5f,%.3f,%.2f,%dx%d",
            centre.lat, centre.lon, zoom, headingDeg, width, height
        )
    }

    @Volatile
    private var snapshot: Bitmap? = null
    /** The view the bitmap in [snapshot] was rendered with; overlays are projected with it. */
    @Volatile
    private var snapshotView: MapView? = null
    @Volatile
    private var snapshotKey: String = ""
    @Volatile
    private var inFlightKey: String? = null
    private var styleJson: String? = null
    private var styleFailed = false

    /** MapLibre's MapSnapshotter only accepts being constructed and started on the main thread. */
    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * Draws one frame. [safe] is the part of the surface not covered by host chrome (null or
     * empty = the whole surface). [frame] carries the engine state, [camera] the user's pan/zoom.
     */
    fun draw(surface: Surface, width: Int, height: Int, frame: CarMapFrame, camera: CarCamera, safe: Rect?) {
        if (width <= 0 || height <= 0 || !surface.isValid) return
        val view = CarView.resolve(
            position = frame.position,
            frameHeadingDeg = frame.headingDeg,
            frameSpeedMps = frame.speedMps,
            camera = camera,
            widthPx = width.toFloat(),
            heightPx = height.toFloat()
        )
        val target = view?.let { quantise(it, camera.manual) }
        if (target != null) ensureSnapshot(target, width, height)

        // Project the overlays with the view of the snapshot actually on screen; before the
        // first snapshot arrives fall back on the target view.
        val shown = if (snapshot != null) snapshotView ?: target else target
        val proj = shown?.projection(width, height)

        val canvas: Canvas = try {
            surface.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "lockCanvas failed", t)
            return
        } ?: return
        try {
            canvas.drawColor(BACKGROUND)
            snapshot?.let { bmp ->
                if (!bmp.isRecycled && bmp.width == width && bmp.height == height) {
                    canvas.drawBitmap(bmp, 0f, 0f, null)
                }
            }
            if (proj != null && frame.position != null) {
                drawOverlays(canvas, proj, frame, width, height)
            }
            val area = safeArea(width, height, safe)
            if (frame.position == null) {
                drawHint(canvas, area, UiText.t("Waiting for GPS…", "En attente du GPS…"))
            }
            drawHud(canvas, frame, width, height, area)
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
        snapshotView = null
        snapshot = null
    }

    // -- base map -----------------------------------------------------------------------------

    /**
     * Snaps the view to a render grid so a snapshot is only requested after a visible move:
     * ~20 px of ground in follow mode (about 25 m at 1.8 m/px), 6 px while the user drags the
     * map (smooth panning), 2° of bearing and 0.05 zoom levels.
     */
    private fun quantise(view: CarView, manual: Boolean): MapView {
        val mpp = view.metersPerPixel
        val gridPx = if (manual) MANUAL_GRID_PX else FOLLOW_GRID_PX
        val gridDeg = maxOf(MIN_GRID_DEG, gridPx * mpp / CarProjection.METERS_PER_DEG_LAT)
        val qLat = Math.round(view.centre.lat / gridDeg) * gridDeg
        val qLon = Math.round(view.centre.lon / gridDeg) * gridDeg
        val qHeading = Math.round(view.bearingDeg / HEADING_STEP_DEG) * HEADING_STEP_DEG
        val qZoom = Math.round(view.zoom() / ZOOM_STEP) * ZOOM_STEP
        return MapView(LatLon(qLat, qLon), qHeading, qZoom)
    }

    private fun ensureSnapshot(view: MapView, width: Int, height: Int) {
        val key = view.key(width, height)
        if (key == snapshotKey || key == inFlightKey) return
        inFlightKey = key
        // [draw] runs on the render worker, but MapLibre's MapSnapshotter enforces the main
        // thread (ThreadUtils.checkThread -> "Mbgl-MapSnapshotter must be called from the main
        // thread"); post it to the main looper.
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
                // No MapLibre "MapLibre" logo and no attribution pill baked into the bitmap:
                // they sat on top of the app's own HUD text in the bottom corners.
                .withLogo(false)
                .withAttribution(false)
                .withCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(view.centre.lat, view.centre.lon))
                        .zoom(view.zoom)
                        .bearing(view.headingDeg)
                        .tilt(0.0)
                        .build()
                )
            MapSnapshotter(context, options).start({ snap ->
                try {
                    snapshot = snap.bitmap
                    snapshotView = view
                    snapshotKey = key
                } catch (t: Throwable) {
                    Log.w(TAG, "snapshot bitmap unavailable", t)
                }
                // Only the request that is still the latest clears the in-flight marker: a stale
                // callback must not let a newer request start twice.
                if (inFlightKey == key) inFlightKey = null
                onSnapshotReady()
            }, { error: String ->
                Log.w(TAG, "snapshot failed: $error")
                if (inFlightKey == key) inFlightKey = null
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

    // -- map overlays -------------------------------------------------------------------------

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

        // Car cursor: an upward-pointing arrow at the driver's projected position.
        val anchor = proj.project(frame.position ?: return)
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

    private fun safeArea(width: Int, height: Int, safe: Rect?): Rect {
        if (safe == null || safe.isEmpty) return Rect(0, 0, width, height)
        val left = safe.left.coerceIn(0, width - 1)
        val top = safe.top.coerceIn(0, height - 1)
        val right = safe.right.coerceIn(left + 1, width)
        val bottom = safe.bottom.coerceIn(top + 1, height)
        return Rect(left, top, right, bottom)
    }

    private fun drawHud(canvas: Canvas, frame: CarMapFrame, width: Int, height: Int, area: Rect) {
        val unit = unitPx(width, height)
        val m = unit * MARGIN_FRACTION
        val navigating = frame.navigating && frame.instruction.isNotBlank()
        var turnCardBottom = area.top + m
        if (navigating) {
            turnCardBottom = drawTurnCard(canvas, frame, area, unit, m)
            drawEtaChip(canvas, frame, area, unit, m, turnCardBottom)
        }
        frame.alert?.let { drawAlertBanner(canvas, it, area, unit, m) }
        drawSpeedDock(canvas, frame, area, unit, m)
        drawAttribution(canvas, area, unit, m)
    }

    /**
     * Top-left turn card: arrow tile, distance ("350 m") and the instruction on up to two lines.
     * Drawn left-aligned in the safe area; returns the bottom y of the card.
     */
    private fun drawTurnCard(canvas: Canvas, frame: CarMapFrame, area: Rect, unit: Float, m: Float): Float {
        val pad = unit * 0.020f
        val tile = unit * 0.150f
        val gap = unit * 0.022f
        val maxCardW = (area.width() * 0.44f)
        val maxTextW = (maxCardW - pad * 2 - tile - gap).coerceAtLeast(unit * 0.10f)

        val distance = CarNav.formatDistance(frame.distanceToManeuverMeters)
        distancePaint.textSize = unit * 0.072f
        val lines = if (frame.offRoute) {
            listOf(UiText.t("Off route — rerouting…", "Hors itinéraire — recalcul…"))
        } else {
            wrapLines(frame.instruction, instructionPaint.apply { textSize = unit * 0.038f }, maxTextW, 2)
        }
        instructionPaint.textSize = unit * 0.038f
        val distW = distancePaint.measureText(distance)
        val textW = maxOf(distW, lines.maxOfOrNull { instructionPaint.measureText(it) } ?: 0f)
        val lineH = unit * 0.048f
        val textH = unit * 0.086f + lineH * lines.size
        val cardW = pad * 2 + tile + gap + textW
        val cardH = pad * 2 + maxOf(tile, textH)
        val left = area.left + m
        val top = area.top + m
        val card = RectF(left, top, left + cardW, top + cardH)
        canvas.drawRoundRect(card, unit * 0.030f, unit * 0.030f, panelFill)

        // Arrow tile.
        val tileLeft = left + pad
        val tileTop = top + (cardH - tile) / 2f
        val tileRect = RectF(tileLeft, tileTop, tileLeft + tile, tileTop + tile)
        canvas.drawRoundRect(tileRect, unit * 0.026f, unit * 0.026f, tileFill)
        drawManeuverGlyph(canvas, frame.maneuverType, tileRect.centerX(), tileRect.centerY(), tile * 0.72f)

        // Distance + instruction.
        val textLeft = tileLeft + tile + gap
        val textTop = top + pad
        distancePaint.color = if (frame.offRoute) HAZARD else Color.WHITE
        val distBaseline = textTop + distancePaint.textSize * 0.86f
        canvas.drawText(distance, textLeft, distBaseline, distancePaint)
        instructionPaint.color = if (frame.offRoute) HAZARD else Color.argb(235, 226, 232, 240)
        var y = textTop + unit * 0.086f + unit * 0.032f
        for (line in lines) {
            canvas.drawText(line, textLeft, y, instructionPaint)
            y += lineH
        }
        return top + cardH
    }

    /**
     * Top-right ETA pill ("18:56 · 8.6 km · 10 min") and, under it, the "then" line for the
     * manoeuvre after the current one.
     */
    private fun drawEtaChip(canvas: Canvas, frame: CarMapFrame, area: Rect, unit: Float, m: Float, turnCardBottom: Float) {
        if (!frame.remainingMeters.isFinite()) return
        val parts = ArrayList<String>(3)
        if (frame.remainingSeconds.isFinite() && frame.remainingSeconds > 0.0) {
            parts += CarNav.arrivalClock(System.currentTimeMillis(), frame.remainingSeconds)
        }
        parts += CarNav.formatDistance(frame.remainingMeters)
        if (frame.remainingSeconds.isFinite() && frame.remainingSeconds > 0.0) {
            parts += CarNav.formatDuration(frame.remainingSeconds)
        }
        val text = parts.joinToString(" · ")
        etaPaint.textSize = unit * 0.040f
        val padX = unit * 0.020f
        val padY = unit * 0.014f
        val chipW = etaPaint.measureText(text) + padX * 2
        val chipH = unit * 0.040f + padY * 2
        val right = area.right - m
        val top = area.top + m
        val chip = RectF(right - chipW, top, right, top + chipH)
        canvas.drawRoundRect(chip, chipH / 2f, chipH / 2f, panelFill)
        canvas.drawText(text, chip.left + padX, chip.top + padY + etaPaint.textSize * 0.84f, etaPaint)

        val next = frame.nextInstruction?.trim().orEmpty()
        if (next.isEmpty()) return
        val then = UiText.t("then", "puis")
        nextPaint.textSize = unit * 0.030f
        val nextText = ellipsize("$then $next", nextPaint, area.width() * 0.38f)
        val nw = nextPaint.measureText(nextText) + padX * 1.6f
        val nh = unit * 0.030f + padY * 1.6f
        val nTop = maxOf(top + chipH + unit * 0.012f, turnCardBottom + unit * 0.012f)
        val nChip = RectF(right - nw, nTop, right, nTop + nh)
        canvas.drawRoundRect(nChip, nh / 2f, nh / 2f, panelSoft)
        canvas.drawText(nextText, nChip.left + padX * 0.8f, nChip.top + padY * 0.8f + nextPaint.textSize * 0.84f, nextPaint)
    }

    /** Bottom-left proximity banner: coloured by kind, white glyph + title + distance. */
    private fun drawAlertBanner(canvas: Canvas, alert: CarAlert, area: Rect, unit: Float, m: Float) {
        val colour = when (alert.kind) {
            CarMarkerKind.CAMERA -> CAMERA
            CarMarkerKind.POLICE -> POLICE_BANNER
            CarMarkerKind.HAZARD -> HAZARD
        }
        val h = unit * 0.104f
        val padX = unit * 0.020f
        val gap = unit * 0.018f
        val tile = h * 0.64f
        val distance = CarNav.formatDistance(alert.distanceMeters)
        distancePaint.textSize = unit * 0.044f
        bannerTitlePaint.textSize = unit * 0.042f
        val distW = distancePaint.measureText(distance)
        val maxTitleW = (area.width() * 0.42f - padX * 2 - tile - gap * 2 - distW).coerceAtLeast(unit * 0.08f)
        val title = ellipsize(alert.title, bannerTitlePaint, maxTitleW)
        val titleW = bannerTitlePaint.measureText(title)
        val w = padX * 2 + tile + gap + titleW + gap + distW
        val left = area.left + m
        val bottom = area.bottom - m
        val banner = RectF(left, bottom - h, left + w, bottom)
        bannerPaint.color = colour
        canvas.drawRoundRect(banner, unit * 0.026f, unit * 0.026f, bannerPaint)

        // Glyph tile (white glyph on the coloured banner).
        val tileCx = left + padX + tile / 2f
        val tileCy = banner.centerY()
        drawAlertGlyph(canvas, alert.kind, tileCx, tileCy, tile * 0.86f)

        bannerTitlePaint.color = Color.WHITE
        val baseline = tileCy + bannerTitlePaint.textSize * 0.36f
        canvas.drawText(title, left + padX + tile + gap, baseline, bannerTitlePaint)
        distancePaint.color = Color.WHITE
        canvas.drawText(distance, banner.right - padX - distW, tileCy + distancePaint.textSize * 0.36f, distancePaint)
    }

    /**
     * Bottom-right speed dock: the speed-limit roundel and the current speed ("53 km/h", red
     * while over the limit), compact like the phone dock.
     */
    private fun drawSpeedDock(canvas: Canvas, frame: CarMapFrame, area: Rect, unit: Float, m: Float) {
        val radius = unit * 0.068f
        val cx = area.right - m - radius
        val cy = area.bottom - m - radius
        val kmh = frame.speedLimitKmh
        var rightEdge = area.right - m
        if (kmh != null) {
            canvas.drawCircle(cx, cy, radius, if (frame.overSpeed) overSpeedFill else signFill)
            signRing.strokeWidth = radius * 0.17f
            canvas.drawCircle(cx, cy, radius - signRing.strokeWidth / 2f, signRing)
            signText.textSize = radius * 0.95f
            signText.color = if (frame.overSpeed) Color.WHITE else SIGN_INK
            canvas.drawText(kmh.toString(), cx, cy + signText.textSize * 0.35f, signText)
            rightEdge = cx - radius - unit * 0.018f
        }
        val speed = frame.speedMps
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { Math.round(it * 3.6).toInt() }
        if (speed != null) {
            unitPaint.textSize = unit * 0.028f
            val unitW = unitPaint.measureText("km/h")
            val unitRight = rightEdge
            unitPaint.color = Color.argb(220, 226, 232, 240)
            val baseline = cy + unitPaint.textSize * 0.35f
            val unitLeft = unitRight - unitW
            drawOutlinedText(canvas, "km/h", unitLeft, baseline, unitPaint, unitOutline)
            speedPaint.textSize = unit * 0.078f
            speedPaint.color = if (frame.overSpeed) CAMERA else Color.WHITE
            val label = speed.toString()
            val speedRight = unitLeft - unit * 0.012f
            drawOutlinedText(canvas, label, speedRight - speedPaint.measureText(label), cy + speedPaint.textSize * 0.35f, speedPaint, speedOutline)
        }
    }

    private fun drawAttribution(canvas: Canvas, area: Rect, unit: Float, m: Float) {
        chromeText.textSize = unit * 0.020f
        chromeText.textAlign = Paint.Align.CENTER
        canvas.drawText("© OpenStreetMap · OpenFreeMap", (area.left + area.right) / 2f, area.bottom - m * 0.35f, chromeText)
        chromeText.textAlign = Paint.Align.LEFT
    }

    private fun drawHint(canvas: Canvas, area: Rect, text: String) {
        chromeText.textSize = unitPx(area.width(), area.height()) * 0.045f
        chromeText.textAlign = Paint.Align.CENTER
        canvas.drawText(text, area.exactCenterX(), area.exactCenterY(), chromeText)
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

    /** Manoeuvre arrow of the turn card (white strokes), Valhalla DirectionsType codes. */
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
                // viewfinder bump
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

    /**
     * Size reference for every overlay element: the SMALLER side of the surface, so the HUD keeps
     * the same proportion on landscape head units and on a tall phone-projection surface.
     */
    private fun unitPx(width: Int, height: Int): Float = minOf(width, height).toFloat()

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
    private val panelSoft = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = PANEL_SOFT }
    private val tileFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = TILE }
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
    private val etaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
    }
    private val nextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.DEFAULT
        color = Color.argb(235, 226, 232, 240)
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
        val PANEL_SOFT: Int = Color.argb(160, 13, 17, 23)
        val TILE: Int = Color.rgb(46, 98, 233)

        const val MARGIN_FRACTION = 0.026f
        const val FOLLOW_GRID_PX = 20.0
        const val MANUAL_GRID_PX = 6.0
        const val MIN_GRID_DEG = 0.00004
        const val HEADING_STEP_DEG = 2.0
        const val ZOOM_STEP = 0.05
    }
}
