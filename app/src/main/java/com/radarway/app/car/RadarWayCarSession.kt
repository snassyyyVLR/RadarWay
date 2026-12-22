package com.radarway.app.car

import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.Log
import android.view.Surface
import androidx.car.app.AppManager
import androidx.car.app.CarContext
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MessageInfo
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner

/**
 * One Car App Library session = one screen stack. RadarWay exposes a single static
 * navigation screen; the actual navigation UI stays in the phone app.
 */
class RadarWayCarSession : Session() {

    override fun onCreateScreen(intent: Intent): Screen = RadarWayCarScreen(carContext)

    override fun onNewIntent(intent: Intent) {
        // Single-screen session: nothing to route. State is re-read on the next onGetTemplate().
    }
}

/**
 * Minimal `NavigationTemplate` screen.
 *
 * - Registers a [SurfaceCallback] with the host to draw a placeholder on the map surface.
 *   Requires the `androidx.car.app.ACCESS_SURFACE` permission in the manifest; registration is
 *   wrapped so a missing permission or an unsupported host degrades to a template without a map
 *   instead of crashing.
 * - Action strip: the standard app icon plus a "Mute alerts" action (Car App 1.7.0 has no
 *   toggle action for action strips; [androidx.car.app.model.Toggle] is only attachable to list
 *   rows and to the pan-mode button).
 * - `MessageInfo` carries the "Open the app to navigate" text in the navigation info area.
 */
class RadarWayCarScreen(carContext: CarContext) : Screen(carContext) {

    private var alertsMuted = false
    private var surface: Surface? = null

    private val surfaceCallback = object : SurfaceCallback {
        override fun onSurfaceAvailable(surfaceContainer: SurfaceContainer) {
            val newSurface = surfaceContainer.surface ?: return
            if (surface !== newSurface) {
                releaseSurface()
                surface = newSurface
            }
            drawPlaceholder(surfaceContainer, newSurface)
        }

        override fun onSurfaceDestroyed(surfaceContainer: SurfaceContainer) {
            val destroyed = surfaceContainer.surface
            if (destroyed != null && destroyed === surface) {
                releaseSurface()
            } else if (destroyed != null) {
                runCatching { destroyed.release() }
            }
        }
    }

    init {
        // Best-effort: needs androidx.car.app.ACCESS_SURFACE declared by the app manifest.
        registerSurfaceCallback()
        lifecycle.addObserver(object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    releaseSurface()
                    runCatching {
                        carContext.getCarService(AppManager::class.java).setSurfaceCallback(null)
                    }.onFailure { Log.w(TAG, "Failed to clear surface callback", it) }
                }
            }
        })
    }

    override fun onGetTemplate(): Template {
        val muteAction = Action.Builder()
            .setTitle(if (alertsMuted) "Unmute alerts" else "Mute alerts")
            .setOnClickListener {
                alertsMuted = !alertsMuted
                invalidate()
            }
            .build()

        val actionStrip = ActionStrip.Builder()
            .addAction(Action.APP_ICON)
            .addAction(muteAction)
            .build()

        val info = MessageInfo.Builder("RadarWay")
            .setText(
                if (alertsMuted) "Alerts muted — open the app to navigate"
                else "Open the app to navigate"
            )
            .build()

        return NavigationTemplate.Builder()
            .setNavigationInfo(info)
            .setActionStrip(actionStrip)
            .build()
    }

    private fun registerSurfaceCallback() {
        runCatching {
            carContext.getCarService(AppManager::class.java).setSurfaceCallback(surfaceCallback)
        }.onFailure { Log.w(TAG, "Surface callback unavailable", it) }
    }

    private fun releaseSurface() {
        val current = surface ?: return
        surface = null
        runCatching { current.release() }.onFailure { Log.w(TAG, "Failed to release surface", it) }
    }

    private fun drawPlaceholder(container: SurfaceContainer, target: Surface) {
        val width = container.width
        val height = container.height
        if (!target.isValid || width <= 0 || height <= 0) return

        val canvas: Canvas = try {
            target.lockCanvas(null)
        } catch (t: Throwable) {
            Log.w(TAG, "lockCanvas failed", t)
            return
        } ?: return

        try {
            canvas.drawColor(BACKGROUND_COLOR)

            val centerX = width / 2f
            val centerY = height / 2f

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TITLE_COLOR
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
                textSize = (height * 0.075f).coerceAtLeast(24f)
            }
            canvas.drawText("RadarWay", centerX, centerY - titlePaint.textSize * 0.15f, titlePaint)

            val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = SUBTITLE_COLOR
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT
                textSize = (height * 0.045f).coerceAtLeast(16f)
            }
            canvas.drawText(
                "Open the app to navigate",
                centerX,
                centerY + subtitlePaint.textSize * 1.2f,
                subtitlePaint
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Drawing placeholder failed", t)
        } finally {
            try {
                target.unlockCanvasAndPost(canvas)
            } catch (t: Throwable) {
                Log.w(TAG, "unlockCanvasAndPost failed", t)
            }
        }
    }

    private companion object {
        const val TAG = "RadarWayCar"

        val BACKGROUND_COLOR: Int = Color.rgb(11, 27, 43)
        val TITLE_COLOR: Int = Color.WHITE
        val SUBTITLE_COLOR: Int = Color.rgb(176, 190, 203)
    }
}
