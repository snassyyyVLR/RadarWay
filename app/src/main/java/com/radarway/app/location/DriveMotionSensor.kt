package com.radarway.app.location

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper

/**
 * Streams linear acceleration of the device in the WORLD frame (east, north, up, m/s², gravity
 * removed) while a scored trip is running, for the Driver Score harsh-event detector.
 * Registered only while a scored trip runs — [start] when the trip starts, [stop] when it ends.
 * No Play Services: android.hardware only.
 *
 * Design notes:
 *  - **Rotation source.** [Sensor.TYPE_ROTATION_VECTOR], falling back to
 *    [Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR]. Each event fills the 3×3 rotation matrix through
 *    [SensorManager.getRotationMatrixFromVector]; the latest matrix is kept until the next event.
 *  - **Linear acceleration source.** [Sensor.TYPE_LINEAR_ACCELERATION] when present; otherwise the
 *    raw [Sensor.TYPE_ACCELEROMETER] with gravity removed by a low-pass filter.
 *  - **World frame.** The rotation vector matrix maps device coordinates to the world frame
 *    (X = east, Y = north, Z = up), with no display-rotation remap: the harsh-event detector cares
 *    about the car's direction of travel, not how the phone is held on screen.
 *  - **Defensive.** Every platform call is guarded: a missing sensor, a malformed event or a
 *    dead sensor service must never crash the app. Partial registration is rolled back.
 *
 * All public methods are expected to be called from the main thread; sensor callbacks are
 * delivered on the main looper.
 */
class DriveMotionSensor(context: Context) {

    companion object {
        /** Low-pass weights for the gravity estimate (accelerometer fallback only). */
        private const val GRAVITY_KEEP: Float = 0.8f
        private const val GRAVITY_NEW: Float = 0.2f
    }

    private val appContext: Context = context.applicationContext ?: context

    private val sensorManager: SensorManager? = try {
        appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    } catch (e: Exception) {
        null
    }

    private val rotationSensor: Sensor? =
        defaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: defaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val linearAccelerationSensor: Sensor? = defaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val accelerometerSensor: Sensor? = defaultSensor(Sensor.TYPE_ACCELEROMETER)

    /** Linear-acceleration path: the dedicated linear sensor, else the raw accelerometer. */
    private val accelerationSensor: Sensor? = linearAccelerationSensor ?: accelerometerSensor

    /** True when the device exposes both a rotation sensor and an accelerometer path. */
    val available: Boolean = rotationSensor != null && accelerationSensor != null

    /** Called on the main looper for each acceleration sample, world frame: east, north, up in m/s². */
    var onSample: ((timestampMs: Long, eastMps2: Double, northMps2: Double, upMps2: Double) -> Unit)? = null

    @Volatile
    private var running: Boolean = false
    /** True while the sensor listeners are registered. */
    val isRunning: Boolean get() = running

    // Scratch buffers reused across events (callbacks arrive on the main thread only).
    private val rotationMatrix = FloatArray(9)
    private val latestRotationMatrix = FloatArray(9)
    private var hasRotation = false
    private val gravity = FloatArray(3)
    private var hasGravity = false

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent?) {
            handleSensorEvent(event)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            // No-op: accuracy changes do not affect the world-frame acceleration output.
        }
    }

    /** Registers both sensor listeners on the main looper. Idempotent; silent no-op when unavailable. */
    fun start() {
        if (running) return
        val sm = sensorManager ?: return
        val rotation = rotationSensor ?: return
        val acceleration = accelerationSensor ?: return
        val handler = try {
            Handler(Looper.getMainLooper())
        } catch (e: Exception) {
            return
        }
        val registered = try {
            val rotationOk = sm.registerListener(
                listener,
                rotation,
                SensorManager.SENSOR_DELAY_GAME,
                handler
            )
            val accelerationOk = rotationOk && sm.registerListener(
                listener,
                acceleration,
                SensorManager.SENSOR_DELAY_GAME,
                handler
            )
            if (!accelerationOk) {
                // Undo a partial registration so start()/stop() stay consistent.
                try {
                    sm.unregisterListener(listener)
                } catch (ignored: Exception) {
                    // Nothing more we can do.
                }
            }
            accelerationOk
        } catch (e: Exception) {
            try {
                sm.unregisterListener(listener)
            } catch (ignored: Exception) {
                // Nothing more we can do.
            }
            false
        }
        if (!registered) return
        hasRotation = false
        hasGravity = false
        running = true
    }

    /** Unregisters the sensor listeners. Idempotent. */
    fun stop() {
        if (!running) return
        running = false
        hasRotation = false
        hasGravity = false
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
        if (event == null || !running) return
        try {
            val values = event.values ?: return
            if (values.size < 3) return
            when (event.sensor?.type) {
                Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> {
                    // getRotationMatrixFromVector returns void and fills rotationMatrix.
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
                    rotationMatrix.copyInto(latestRotationMatrix)
                    hasRotation = true
                }
                Sensor.TYPE_LINEAR_ACCELERATION -> emitWorldSample(values, removeGravity = false)
                Sensor.TYPE_ACCELEROMETER -> emitWorldSample(values, removeGravity = true)
                else -> Unit
            }
        } catch (e: Exception) {
            // Malformed events and dead sensor services must never crash the app.
        }
    }

    /**
     * Transforms one acceleration sample (device frame) into the world frame and calls [onSample].
     * With [removeGravity] the raw accelerometer sample is high-pass filtered against a low-pass
     * gravity estimate.
     */
    private fun emitWorldSample(values: FloatArray, removeGravity: Boolean) {
        if (!hasRotation) return
        val x: Float
        val y: Float
        val z: Float
        if (removeGravity) {
            if (!hasGravity) {
                gravity[0] = values[0]
                gravity[1] = values[1]
                gravity[2] = values[2]
                hasGravity = true
            } else {
                gravity[0] = GRAVITY_KEEP * gravity[0] + GRAVITY_NEW * values[0]
                gravity[1] = GRAVITY_KEEP * gravity[1] + GRAVITY_NEW * values[1]
                gravity[2] = GRAVITY_KEEP * gravity[2] + GRAVITY_NEW * values[2]
            }
            x = values[0] - gravity[0]
            y = values[1] - gravity[1]
            z = values[2] - gravity[2]
        } else {
            x = values[0]
            y = values[1]
            z = values[2]
        }
        val r = latestRotationMatrix
        val east = r[0] * x + r[1] * y + r[2] * z
        val north = r[3] * x + r[4] * y + r[5] * z
        val up = r[6] * x + r[7] * y + r[8] * z
        if (!east.isFinite() || !north.isFinite() || !up.isFinite()) return
        onSample?.invoke(System.currentTimeMillis(), east.toDouble(), north.toDouble(), up.toDouble())
    }
}
