package com.radarway.app.car

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint

/**
 * Bitmap icons for the car map action strip (the Car App Library action strip only accepts
 * icon actions, and the app ships no vector drawables for zoom/recenter).
 */
internal object CarIcons {

    private const val SIZE = 96

    /** "+" for zoom in. */
    fun zoomIn(): Bitmap = icon { canvas, paint ->
        val c = SIZE / 2f
        val r = SIZE * 0.28f
        canvas.drawLine(c - r, c, c + r, c, paint)
        canvas.drawLine(c, c - r, c, c + r, paint)
    }

    /** "−" for zoom out. */
    fun zoomOut(): Bitmap = icon { canvas, paint ->
        val c = SIZE / 2f
        val r = SIZE * 0.28f
        canvas.drawLine(c - r, c, c + r, c, paint)
    }

    /** Crosshair for "recenter on the car". */
    fun recenter(): Bitmap = icon { canvas, paint ->
        val c = SIZE / 2f
        val r = SIZE * 0.24f
        canvas.drawCircle(c, c, r, paint)
        canvas.drawLine(c, c - r * 1.6f, c, c - r * 0.7f, paint)
        canvas.drawLine(c, c + r * 0.7f, c, c + r * 1.6f, paint)
        canvas.drawLine(c - r * 1.6f, c, c - r * 0.7f, c, paint)
        canvas.drawLine(c + r * 0.7f, c, c + r * 1.6f, c, paint)
        paint.style = Paint.Style.FILL
        canvas.drawCircle(c, c, SIZE * 0.06f, paint)
        paint.style = Paint.Style.STROKE
    }

    /** Magnifier for search. */
    fun search(): Bitmap = icon { canvas, paint ->
        val c = SIZE * 0.43f
        val r = SIZE * 0.23f
        canvas.drawCircle(c, c, r, paint)
        val start = c + r * 0.701f
        canvas.drawLine(start, start, SIZE * 0.82f, SIZE * 0.82f, paint)
    }

    /** Stop navigation: an X. */
    fun stop(): Bitmap = icon { canvas, paint ->
        val a = SIZE * 0.28f
        val b = SIZE * 0.72f
        canvas.drawLine(a, a, b, b, paint)
        canvas.drawLine(b, a, a, b, paint)
    }

    private fun icon(draw: (Canvas, Paint) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = SIZE * 0.09f
            strokeCap = Paint.Cap.ROUND
        }
        draw(canvas, paint)
        return bitmap
    }
}
