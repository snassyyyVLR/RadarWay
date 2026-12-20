package com.radarway.app.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.radarway.app.core.CompassMath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Streams the phone-compass heading as a true-north [StateFlow] for walking navigation.
 *
 * Why the compass: at walking pace the GPS bearing in [DriverLocationProvider] is unreliable or
 * absent — a standing or slow-moving fix carries no usable bearing, and the bearing between fixes
 * only a few metres apart is dominated by GPS noise. The phone's own compass gives an immediate,
 * continuous direction instead, so the map can rotate with the phone in the user's hand while
 * walking.
 *
 * Design notes:
 *  - **No Google Play Services.** Only `android.hardware` is used, so the app runs on de-Googled
 *    phones and emulators.
 *  - **Sensor fallback.** [Sensor.TYPE_ROTATION_VECTOR] when present, then
 *    [Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR], and finally raw accelerometer + magnetic field
 *    combined through [SensorManager.getRotationMatrix]. [available] reports whether any of these
 *    paths exists; when none does (e.g. an emulator without sensors) [start] is a silent no-op.
 *  - **Display orientation.** The rotation matrix is remapped for the current display rotation so
 *    +Y of the remapped matrix always points along the top of the screen, in portrait and
 *    landscape alike, before [CompassMath.headingFromRotationMatrix] blends the "phone top" (+Y)
 *    and "phone back" (−Z) axes.
 *  - **Smoothing.** Raw headings are low-pass filtered with [CompassMath.lowPass] (shortest arc,
 *    alpha 0.25) so hand jitter and magnetometer noise do not spin the map.
 *  - **Declination.** [setDeclinationDeg] adds the magnetic declination (east positive) to obtain
 *    true north; the value is remembered across [start]/[stop].
 *  - **Defensive.** Every platform call is guarded: a missing sensor, a malformed event or a
 *    failing display lookup must never crash the app.
 *  - **No staleness logic.** [stop] keeps the last [heading]; the caller decides when it is stale.
 *
 * All public methods are expected to be called from the main thread; sensor callbacks are
 * delivered on the main looper.
 */
class DeviceHeadingSensor(context: Context) {

    companion object {
        /** Per-sample low-pass factor for the shortest-arc heading filter. */
        private const val SMOOTHING_ALPHA: Double = 0.25
    }

    private enum class Mode { ROTATION_VECTOR, ACCELEROMETER_MAGNETIC, NONE }

    private val appContext: Context = context.applicationContext ?: context

    private val sensorManager: SensorManager? = try {
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    } catch (e: Exception) {
        null
    }

    private val rotationVectorSensor: Sensor? = defaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val geomagneticRotationVectorSensor: Sensor? = defaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val accelerometer: Sensor? = defaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magnetometer: Sensor? = defaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val mode: Mode = when {
        rotationVectorSensor != null -> Mode.ROTATION_VECTOR
        geomagneticRotationVectorSensor != null -> Mode.ROTATION_VECTOR
        accelerometer != null && magnetometer != null -> Mode.ACCELEROMETER_MAGNETIC
        else -> Mode.NONE
    }

    /** True when this device exposes a sensor path the compass can use. */
    val available: Boolean = mode != Mode.NONE

    private val _heading = MutableStateFlow<Double?>(null)
    /** Latest true-north heading in [0, 360), or null until the first valid sensor event. */
    val heading: StateFlow<Double?> = _heading.asStateFlow()

    @Volatile
    private var declinationDeg: Double = 0.0

    @Volatile
    private var running: Boolean = false
    /** True while sensor listeners are registered. */
    val isRunning: Boolean get() = running

    // Scratch buffers reused across events (callbacks arrive on the main thread only).
    private val deviceRotationMatrix = FloatArray(9)
    private val remappedRotationMatrix = FloatArray(9)
    private val gravityValues = FloatArray(3)
    private val magneticValues = FloatArray(3)
    private var hasGravity = false
    private var hasMagnetic = false

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            handleSensorEvent(event)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            // No-op: accuracy changes (e.g. an uncalibrated magnetometer) are already damped by
            // the low-pass filter in handleSensorEvent.
        }
    }

    // --- configuration ----------------------------------------------------------------------

    /**
     * Sets the magnetic declination in degrees, east positive (magnetic heading plus declination
     * gives the true-north heading). Non-finite values are ignored. The last value is kept across
     * [start] and [stop].
     */
    fun setDeclinationDeg(degrees: Double) {
        if (degrees.isFinite()) declinationDeg = degrees
    }

    // --- lifecycle --------------------------------------------------------------------------

    /**
     * Registers the compass sensor listeners on the main looper. Idempotent. Does nothing when
     * [available] is false or the sensor service is missing.
     */
    fun start() {
        if (running) return
        val sm = sensorManager ?: return
        if (mode == Mode.NONE) return
        val handler = try {
            Handler(Looper.getMainLooper())
        } catch (e: Exception) {
            return
        }
        val registered = try {
            when (mode) {
                Mode.ROTATION_VECTOR -> {
                    val sensor = rotationVectorSensor ?: geomagneticRotationVectorSensor
                    sensor != null &&
                        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI, handler)
                }
                Mode.ACCELEROMETER_MAGNETIC -> {
                    val accel = accelerometer
                    val mag = magnetometer
                    if (accel == null || mag == null) {
                        false
                    } else {
                        val accelOk = sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_UI, handler)
                        val magOk = accelOk &&
                            sm.registerListener(listener, mag, SensorManager.SENSOR_DELAY_UI, handler)
                        if (!magOk) {
                            // Undo a partial registration so start()/stop() stay consistent.
                            try {
                                sm.unregisterListener(listener)
                            } catch (ignored: Exception) {
                                // Nothing more we can do.
                            }
                        }
                        magOk
                    }
                }
                Mode.NONE -> false
            }
        } catch (e: Exception) {
            try {
                sm.unregisterListener(listener)
            } catch (ignored: Exception) {
                // Nothing more we can do.
            }
            false
        }
        if (!registered) return
        hasGravity = false
        hasMagnetic = false
        running = true
    }

    /**
     * Unregisters the compass sensor listeners. Idempotent. The last [heading] is kept; the
     * caller decides when it is stale.
     */
    fun stop() {
        if (!running) return
        running = false
        hasGravity = false
        hasMagnetic = false
        try {
            sensorManager?.unregisterListener(listener)
        } catch (e: Exception) {
            // The sensor service may be gone; there is nothing left to unregister.
        }
    }

    // --- internals --------------------------------------------------------------------------

    private fun defaultSensor(type: Int): Sensor? = try {
        sensorManager?.getDefaultSensor(type)
    } catch (e: Exception) {
        null
    }

    private fun handleSensorEvent(event: SensorEvent?) {
        if (event == null) return
        if (mode == Mode.NONE) return
        try {
            val values = event.values ?: return
            val ready: Boolean = when (mode) {
                Mode.ROTATION_VECTOR -> {
                    if (values.size < 3) {
                        false
                    } else {
                        // getRotationMatrixFromVector returns void and fills deviceRotationMatrix.
                        SensorManager.getRotationMatrixFromVector(deviceRotationMatrix, values)
                        true
                    }
                }
                Mode.ACCELEROMETER_MAGNETIC -> buildFromAccelerometerAndMagnetometer(event)
                Mode.NONE -> false
            }
            if (!ready) return
            remapForDisplay(currentDisplayRotation())
            val measured = CompassMath.headingFromRotationMatrix(remappedRotationMatrix, declinationDeg) ?: return
            _heading.value = CompassMath.lowPass(_heading.value, measured, SMOOTHING_ALPHA)
        } catch (e: Exception) {
            // Malformed events and dead sensor services must never crash the app.
        }
    }

    /** Updates the fallback accel/mag buffers and builds a rotation matrix once both have data. */
    private fun buildFromAccelerometerAndMagnetometer(event: SensorEvent): Boolean {
        val values = event.values ?: return false
        if (values.size < 3) return false
        when (event.sensor?.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                gravityValues[0] = values[0]
                gravityValues[1] = values[1]
                gravityValues[2] = values[2]
                hasGravity = true
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                magneticValues[0] = values[0]
                magneticValues[1] = values[1]
                magneticValues[2] = values[2]
                hasMagnetic = true
            }
            else -> return false
        }
        if (!hasGravity || !hasMagnetic) return false
        return SensorManager.getRotationMatrix(deviceRotationMatrix, null, gravityValues, magneticValues)
    }

    /** Current rotation of the default display, or [Surface.ROTATION_0] when it cannot be read. */
    private fun currentDisplayRotation(): Int {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
                val display = displayManager?.getDisplay(Display.DEFAULT_DISPLAY)
                display?.rotation ?: Surface.ROTATION_0
            } else {
                legacyDisplayRotation()
            }
        } catch (e: Exception) {
            Surface.ROTATION_0
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyDisplayRotation(): Int {
        return try {
            val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        } catch (e: Exception) {
            Surface.ROTATION_0
        }
    }

    /**
     * Copies [deviceRotationMatrix] into [remappedRotationMatrix] with +Y pointing along the top
     * of the screen for [displayRotation] (see [Surface.ROTATION_0] and friends). On failure the
     * unremapped matrix is copied so a heading is still produced.
     */
    private fun remapForDisplay(displayRotation: Int) {
        val axisX: Int
        val axisY: Int
        when (displayRotation) {
            Surface.ROTATION_90 -> {
                axisX = SensorManager.AXIS_Y
                axisY = SensorManager.AXIS_X
            }
            Surface.ROTATION_180 -> {
                axisX = SensorManager.AXIS_MINUS_X
                axisY = SensorManager.AXIS_MINUS_Y
            }
            Surface.ROTATION_270 -> {
                axisX = SensorManager.AXIS_MINUS_Y
                axisY = SensorManager.AXIS_MINUS_X
            }
            else -> {
                axisX = SensorManager.AXIS_X
                axisY = SensorManager.AXIS_Y
            }
        }
        val remapped = try {
            SensorManager.remapCoordinateSystem(deviceRotationMatrix, axisX, axisY, remappedRotationMatrix)
        } catch (e: Exception) {
            false
        }
        if (!remapped) {
            deviceRotationMatrix.copyInto(remappedRotationMatrix)
        }
    }
}
