package com.yashraj.glidr.input

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Gyro readings (rad/s, in screen axes: x right, y up, z towards the player) to aiming speed in degrees per second.
 * Follows the GyroWiki recommendations: player-space yaw (so it works however flat the phone is held), a small
 * soft "tightening" zone instead of a dead zone, and tiered smoothing that only touches very slow movement.
 */
class GyroProcessor {
    /** Turning speed, right positive. */
    var yaw = 0f
        private set

    /** Looking speed, up positive. */
    var pitch = 0f
        private set

    private var biasX = 0f
    private var biasY = 0f
    private var biasZ = 0f
    private var calibrationLeft = 0
    private var sumX = 0f
    private var sumY = 0f
    private var sumZ = 0f
    private val ringX = FloatArray(SMOOTH_SAMPLES)
    private val ringY = FloatArray(SMOOTH_SAMPLES)
    private var ringAt = 0

    val calibrating: Boolean get() = calibrationLeft > 0

    /** Averages the next second of readings, taken with the phone lying still, as the zero point. */
    fun calibrate(samples: Int = CALIBRATION_SAMPLES) {
        calibrationLeft = samples
        sumX = 0f
        sumY = 0f
        sumZ = 0f
        biasX = 0f
        biasY = 0f
        biasZ = 0f
    }

    /** [upX], [upY], [upZ] is the gravity sensor's vector (it points up); [smoothing] 0 off, 1 low, 2 high. */
    fun process(wx: Float, wy: Float, wz: Float, upX: Float, upY: Float, upZ: Float, smoothing: Int) {
        if (calibrationLeft > 0) {
            sumX += wx
            sumY += wy
            sumZ += wz
            biasCount++
            if (--calibrationLeft == 0) {
                biasX = sumX / biasCount
                biasY = sumY / biasCount
                biasZ = sumZ / biasCount
                biasCount = 0
            }
            yaw = 0f
            pitch = 0f
            return
        }
        val x = wx - biasX
        val y = wy - biasY
        val z = wz - biasZ

        val g = sqrt(upX * upX + upY * upY + upZ * upZ)
        var turn = -y
        if (g > 1f) {
            val world = y * (upY / g) + z * (upZ / g)
            turn = -sign(world) * min(abs(world) * YAW_RELAX, hypot(y, z))
        }
        var h = turn * DEGREES
        var v = x * DEGREES

        val magnitude = hypot(h, v)
        if (magnitude < TIGHTEN_DPS) {
            val k = magnitude / TIGHTEN_DPS
            h *= k
            v *= k
        }

        val upper = when (smoothing) {
            1 -> 5f
            2 -> 12f
            else -> 0f
        }
        if (upper > 0f) {
            val lower = upper / 2f
            val direct = ((hypot(h, v) - lower) / (upper - lower)).coerceIn(0f, 1f)
            ringX[ringAt] = h * (1f - direct)
            ringY[ringAt] = v * (1f - direct)
            ringAt = (ringAt + 1) % SMOOTH_SAMPLES
            h = h * direct + ringX.average().toFloat()
            v = v * direct + ringY.average().toFloat()
        }
        yaw = h
        pitch = v
    }

    private var biasCount = 0

    companion object {
        const val CALIBRATION_SAMPLES = 200
        private const val SMOOTH_SAMPLES = 10
        private const val YAW_RELAX = 1.41f
        private const val TIGHTEN_DPS = 1.5f
        private const val DEGREES = (180.0 / Math.PI).toFloat()

        /** How far the phone is turned like a steering wheel, in degrees, right positive, at any forward tilt. */
        fun rollDegrees(upX: Float, upY: Float, upZ: Float): Float = atan2(-upX, hypot(upY, upZ)) * DEGREES
    }
}
