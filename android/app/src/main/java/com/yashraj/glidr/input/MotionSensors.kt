package com.yashraj.glidr.input

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface

/** One sample in screen axes (x right, y up, z towards the player): rotation rate, the up vector, and the step. */
fun interface MotionSink {
    fun motion(wx: Float, wy: Float, wz: Float, upX: Float, upY: Float, upZ: Float, dt: Float)
}

/**
 * Gyroscope and gravity on their own thread. Gyro runs at 200 Hz, the fastest Android allows without the
 * high-sampling-rate permission. A phone without a gyroscope still delivers gravity, so tilt steering works.
 */
class MotionSensors(context: Context) : SensorEventListener {
    private val manager = context.applicationContext.getSystemService(SensorManager::class.java)
    private val gyro: Sensor? = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravity: Sensor? =
        manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    val hasGyro: Boolean get() = gyro != null
    val hasTilt: Boolean get() = gravity != null

    private var thread: HandlerThread? = null
    private var sink: MotionSink? = null
    private var rotation: () -> Int = { Surface.ROTATION_90 }
    private val up = FloatArray(3)
    private var lastNs = 0L

    /** [rotation] is the display's current [Surface] rotation, so the axes follow how the phone is held. */
    fun start(rotation: () -> Int, sink: MotionSink) {
        stop()
        val m = manager ?: return
        this.rotation = rotation
        this.sink = sink
        lastNs = 0L
        up.fill(0f)
        val t = HandlerThread("glidr-motion").apply { start() }
        thread = t
        val h = Handler(t.looper)
        gyro?.let { m.registerListener(this, it, GYRO_PERIOD_US, h) }
        gravity?.let { m.registerListener(this, it, GRAVITY_PERIOD_US, h) }
    }

    fun stop() {
        manager?.unregisterListener(this)
        sink = null
        thread?.quitSafely()
        thread = null
    }

    override fun onSensorChanged(event: SensorEvent) {
        val v = event.values
        if (event.sensor.type == Sensor.TYPE_GYROSCOPE) {
            emit(v[0], v[1], v[2], event.timestamp)
            return
        }
        // The raw accelerometer needs a low-pass filter to leave gravity; the gravity sensor is already clean.
        val k = if (event.sensor.type == Sensor.TYPE_ACCELEROMETER && up[1] != 0f) 0.12f else 1f
        for (i in 0..2) up[i] += (v[i] - up[i]) * k
        if (gyro == null) emit(0f, 0f, 0f, event.timestamp)
    }

    private fun emit(x: Float, y: Float, z: Float, timeNs: Long) {
        val dt = if (lastNs == 0L) 0f else (timeNs - lastNs) / 1_000_000_000f
        lastNs = timeNs
        val r = rotation()
        sink?.motion(
            screenX(r, x, y), screenY(r, x, y), z,
            screenX(r, up[0], up[1]), screenY(r, up[0], up[1]), up[2],
            dt,
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val GYRO_PERIOD_US = 5_000
        private const val GRAVITY_PERIOD_US = 10_000

        /** Sensor axes are fixed to the phone; these turn them into the axes of what is on screen. */
        fun screenX(rotation: Int, x: Float, y: Float): Float = when (rotation) {
            Surface.ROTATION_90 -> -y
            Surface.ROTATION_180 -> -x
            Surface.ROTATION_270 -> y
            else -> x
        }

        fun screenY(rotation: Int, x: Float, y: Float): Float = when (rotation) {
            Surface.ROTATION_90 -> x
            Surface.ROTATION_180 -> -y
            Surface.ROTATION_270 -> -x
            else -> y
        }
    }
}
