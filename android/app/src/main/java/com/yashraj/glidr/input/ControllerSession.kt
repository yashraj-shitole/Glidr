package com.yashraj.glidr.input

import com.yashraj.glidr.data.ControllerProfile
import com.yashraj.glidr.data.GyroMode
import com.yashraj.glidr.data.GyroWhen
import com.yashraj.glidr.hid.GamepadEngine
import kotlin.math.abs
import kotlin.math.sign

/**
 * Joins touch and motion into one controller: forwards the router's state to the [engine] and turns gyro readings
 * into right-stick, mouse or steering output, honouring when the profile says the gyro is live.
 *
 * [touched] runs on the UI thread, [motion] on the sensor thread.
 */
class ControllerSession(private val engine: GamepadEngine) {
    @Volatile
    var profile: ControllerProfile? = null

    @Volatile private var aiming = false
    @Volatile private var gyroHeld = false
    @Volatile private var gyroLatched = false

    /** Tilt angle treated as "wheel straight". */
    @Volatile private var steerCentre = 0f
    @Volatile private var recentre = false

    private val processor = GyroProcessor()
    private val shaped = FloatArray(2)

    fun touched(router: TouchRouter) {
        aiming = router.state.lt > AIM_TRIGGER
        gyroHeld = router.gyroHeld
        gyroLatched = router.gyroLatched
        if (router.mouseDx != 0f || router.mouseDy != 0f) {
            engine.moveMouse(router.mouseDx, router.mouseDy)
            router.takeAim()
        }
        engine.submit(router.state)
    }

    fun gyroLive(): Boolean {
        val p = profile ?: return false
        if (p.gyro == GyroMode.Off) return false
        return when (p.gyroWhen) {
            GyroWhen.Always -> !gyroHeld // holding the GYRO button pauses it, to re-centre your hands
            GyroWhen.WhileAiming -> aiming && !gyroHeld
            GyroWhen.WhileButton -> gyroHeld
            GyroWhen.Toggle -> gyroLatched
        }
    }

    fun calibrate() = synchronized(processor) { processor.calibrate() }

    /** The way the phone is held right now becomes "straight ahead" for tilt steering. */
    fun recentre() {
        recentre = true
    }

    /** One sensor sample in screen axes, [dt] seconds after the previous one. */
    fun motion(wx: Float, wy: Float, wz: Float, upX: Float, upY: Float, upZ: Float, dt: Float) {
        val p = profile
        synchronized(processor) { processor.process(wx, wy, wz, upX, upY, upZ, p?.smoothing ?: 0) }
        val live = gyroLive()
        if (p == null || p.gyro != GyroMode.Steer || !live) engine.setSteer(Float.NaN)
        if (p == null || p.gyro != GyroMode.Aim || !live) engine.setGyroStick(0f, 0f)
        if (p == null || !live) return
        when (p.gyro) {
            GyroMode.Aim -> aim(p, dt)
            GyroMode.Steer -> steer(p, upX, upY, upZ)
            GyroMode.Off -> Unit
        }
    }

    private fun aim(p: ControllerProfile, dt: Float) {
        val yaw = processor.yaw * (if (p.invertX) -1 else 1)
        val pitch = processor.pitch * p.gyroVertical * (if (p.invertY) -1 else 1)
        if (p.aimMouse) {
            val k = p.gyroSensitivity * COUNTS_PER_DEGREE * dt.coerceIn(0f, 0.05f)
            engine.moveMouse(yaw * k, -pitch * k)
        } else {
            val x = yaw * p.gyroSensitivity / FULL_STICK_DPS
            val y = -pitch * p.gyroSensitivity / FULL_STICK_DPS
            // Games ignore small stick movements, so the gyro starts just past that point.
            shapeStick(x, y, STICK_FLOOR, maxOf(p.antiDeadzone, GYRO_ANTI_DEADZONE), 1f, shaped)
            engine.setGyroStick(shaped[0], shaped[1])
        }
    }

    private fun steer(p: ControllerProfile, upX: Float, upY: Float, upZ: Float) {
        val roll = GyroProcessor.rollDegrees(upX, upY, upZ)
        if (recentre) {
            steerCentre = roll
            recentre = false
        }
        val angle = roll - steerCentre
        var v = ((abs(angle) - STEER_DEAD_DEGREES) / (p.steerAngle - STEER_DEAD_DEGREES)).coerceIn(0f, 1f)
        if (v > 0f) v = p.antiDeadzone + (1f - p.antiDeadzone) * v
        engine.setSteer(v * sign(angle) * (if (p.invertX) -1 else 1))
    }

    private companion object {
        const val AIM_TRIGGER = 0.2f
        const val COUNTS_PER_DEGREE = 16f
        const val FULL_STICK_DPS = 300f
        const val STICK_FLOOR = 0.004f
        const val GYRO_ANTI_DEADZONE = 0.18f
        const val STEER_DEAD_DEGREES = 1.5f
    }
}
