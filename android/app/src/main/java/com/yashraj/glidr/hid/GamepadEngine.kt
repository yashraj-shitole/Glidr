package com.yashraj.glidr.hid

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/** Everything the touch controls are doing right now. One instance is reused, so nothing allocates while playing. */
class PadState {
    /** HID button bits, see [HidDescriptor]: bit 0 = button 1. */
    var buttons = 0

    /** D-pad bits from [HidReports]. */
    var dpad = 0
    var lx = 0f
    var ly = 0f
    var rx = 0f
    var ry = 0f
    var lt = 0f
    var rt = 0f

    /** Mouse buttons from [HidReports], for controls bound to a mouse button. */
    var mouseButtons = 0

    /** A finger is on the left stick, so tilt steering must leave it alone. */
    var leftStickHeld = false

    fun clear() {
        buttons = 0
        dpad = 0
        lx = 0f
        ly = 0f
        rx = 0f
        ry = 0f
        lt = 0f
        rt = 0f
        mouseButtons = 0
        leftStickHeld = false
    }
}

/**
 * Turns [PadState] plus motion-sensor aim into gamepad (and mouse) reports. Button, D-pad and trigger changes go out
 * at once so a quick tap is never lost; sticks and gyro are batched at ~125 Hz. A report is sent only when it differs
 * from the last one the transport accepted, so a failed send is simply retried on the next tick.
 *
 * Called from the UI thread (touch), the sensor thread (gyro) and its own sender thread; all of it is under [lock].
 */
class GamepadEngine(private val transport: HidTransport) {
    private val lock = Any()
    private val pad = ByteArray(HidDescriptor.GAMEPAD_SIZE)
    private val sent = ByteArray(HidDescriptor.GAMEPAD_SIZE)
    private val mouse = ByteArray(HidDescriptor.MOUSE_SIZE)
    private var neverSent = true

    private val touch = PadState()
    private var gyroX = 0f
    private var gyroY = 0f
    private var steer = Float.NaN
    private var mouseX = 0f
    private var mouseY = 0f
    private var sentMouseButtons = 0

    private var ticker: ScheduledFuture<*>? = null
    private val sender: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "glidr-gamepad").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
        }
    }

    /** Starts the 125 Hz sender. The first tick reports a centred pad, which also announces it to the PC. */
    fun open() {
        synchronized(lock) {
            neverSent = true
            if (ticker?.isDone == false) return
            ticker = sender.scheduleWithFixedDelay({ runCatching { flush() } }, 0, TICK_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Releases everything on the PC and stops the sender. */
    fun close() {
        synchronized(lock) {
            ticker?.cancel(false)
            ticker = null
            releaseAll()
            // If the PC did not take that report, try once more so nothing stays held there.
            sender.schedule({ runCatching { flush() } }, RETRY_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Lets go of every button, stick and trigger but keeps running. */
    fun releaseAll() {
        synchronized(lock) {
            touch.clear()
            gyroX = 0f
            gyroY = 0f
            steer = Float.NaN
            mouseX = 0f
            mouseY = 0f
            flushLocked()
        }
    }

    fun submit(s: PadState) {
        synchronized(lock) {
            val edge = s.buttons != touch.buttons || s.dpad != touch.dpad || s.mouseButtons != touch.mouseButtons ||
                isEdge(touch.lt, s.lt) || isEdge(touch.rt, s.rt)
            touch.buttons = s.buttons
            touch.dpad = s.dpad
            touch.lx = s.lx
            touch.ly = s.ly
            touch.rx = s.rx
            touch.ry = s.ry
            touch.lt = s.lt
            touch.rt = s.rt
            touch.mouseButtons = s.mouseButtons
            touch.leftStickHeld = s.leftStickHeld
            if (edge) flushLocked()
        }
    }

    /** Gyro aim as a right stick deflection, added to whatever the touch controls are doing. */
    fun setGyroStick(x: Float, y: Float) {
        synchronized(lock) {
            gyroX = x
            gyroY = y
        }
    }

    /** Tilt steering on the left stick's X axis; [Float.NaN] turns it off. */
    fun setSteer(x: Float) {
        synchronized(lock) { steer = x }
    }

    /** Relative aim as mouse counts. Fractions are kept, so slow movement is not lost. */
    fun moveMouse(dx: Float, dy: Float) {
        synchronized(lock) {
            mouseX += dx
            mouseY += dy
        }
    }

    /** One sender step. Public so tests can drive it without the thread. */
    fun flush() = synchronized(lock) { flushLocked() }

    private fun isEdge(was: Float, now: Float) = (was == 0f) != (now == 0f) || (was == 1f) != (now == 1f)

    private fun flushLocked() {
        val lx = if (!steer.isNaN() && !touch.leftStickHeld) steer else touch.lx
        HidReports.gamepad(
            pad, touch.buttons, touch.dpad, lx, touch.ly,
            touch.rx + gyroX, touch.ry + gyroY, touch.lt, touch.rt,
        )
        if (neverSent || !pad.contentEquals(sent)) {
            if (transport.sendGamepad(pad)) {
                pad.copyInto(sent)
                neverSent = false
            }
        }

        val x = mouseX.toInt().coerceIn(-127, 127)
        val y = mouseY.toInt().coerceIn(-127, 127)
        if (x != 0 || y != 0 || touch.mouseButtons != sentMouseButtons) {
            HidReports.mouse(mouse, touch.mouseButtons, x, y)
            if (transport.sendMouse(mouse)) {
                mouseX -= x
                mouseY -= y
                sentMouseButtons = touch.mouseButtons
            } else {
                // Not connected: do not let movement pile up and jump the cursor later.
                mouseX = 0f
                mouseY = 0f
            }
        }
    }

    private companion object {
        const val TICK_MS = 8L
        const val RETRY_MS = 30L
    }
}
