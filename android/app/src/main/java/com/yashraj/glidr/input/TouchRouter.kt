package com.yashraj.glidr.input

import com.yashraj.glidr.data.ButtonMode
import com.yashraj.glidr.data.Control
import com.yashraj.glidr.data.ControlKind
import com.yashraj.glidr.data.ControllerProfile
import com.yashraj.glidr.data.GyroWhen
import com.yashraj.glidr.data.Output
import com.yashraj.glidr.hid.HidReports
import com.yashraj.glidr.hid.PadState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/** A control placed on the screen, in pixels: centre and half size. */
class Placed(val control: Control, val cx: Float, val cy: Float, val halfW: Float, val halfH: Float) {
    val round: Boolean get() = abs(halfW - halfH) < 0.5f && control.kind != ControlKind.Look

    /** 0 at the centre, 1 on the edge of the control. */
    fun distance(x: Float, y: Float): Float =
        if (round) hypot(x - cx, y - cy) / halfW else maxOf(abs(x - cx) / halfW, abs(y - cy) / halfH)
}

/** Places a profile's controls on a [width] x [height] px play area. Short screens shrink everything a little. */
fun placeControls(controls: List<Control>, width: Float, height: Float, density: Float): List<Placed> {
    val scale = (min(width, height) / density / DESIGN_HEIGHT_DP).coerceIn(0.7f, 1f)
    return controls.map { c ->
        val w = min(c.size * density * scale, width)
        val h = min(w * c.aspect, height)
        Placed(c, (c.x * width).coerceIn(w / 2, width - w / 2), (c.y * height).coerceIn(h / 2, height - h / 2), w / 2, h / 2)
    }
}

private const val DESIGN_HEIGHT_DP = 360f

/** What a touch change should feel like. */
enum class Feel { Press, Release, Detent, Heavy, Latch }

/**
 * Radial dead zone, response curve and anti-dead zone for a stick deflection ([x], [y] in radius units).
 * Writes the shaped -1..1 result into [out].
 */
fun shapeStick(x: Float, y: Float, deadzone: Float, antiDeadzone: Float, exponent: Float, out: FloatArray) {
    val m = hypot(x, y)
    if (m <= deadzone || m == 0f) {
        out[0] = 0f
        out[1] = 0f
        return
    }
    var v = min(1f, (m - deadzone) / (1f - deadzone))
    if (exponent != 1f) v = Math.pow(v.toDouble(), exponent.toDouble()).toFloat()
    v = antiDeadzone + (1f - antiDeadzone) * v
    out[0] = x / m * v
    out[1] = y / m * v
}

/**
 * The whole play surface's multi-touch, as plain logic: pointers go in, [state] comes out. One router owns all
 * fingers, so a thumb can slide from one button to the next, a stick can follow the finger outside its ring, and
 * a fire button can aim while it is held.
 */
class TouchRouter(
    private val profile: ControllerProfile,
    val placed: List<Placed>,
    private val density: Float,
    private val onHaptic: (Feel) -> Unit = {},
) {
    private class Pointer(var index: Int, var x: Float, var y: Float, var time: Long) {
        var baseX = 0f
        var baseY = 0f
        var pressedAt = time
        var dir = 0
        var value = 0f
        var atRim = false
        var sprinting = false
    }

    val state = PadState()

    /** Mouse movement from swipe aiming, in counts, waiting to be taken by [takeAim]. */
    var mouseDx = 0f
        private set
    var mouseDy = 0f
        private set

    /** A GYRO button is being held. */
    var gyroHeld = false
        private set

    /** Flipped by each press of a GYRO button in toggle mode. */
    var gyroLatched = false
        private set

    private val pointers = LinkedHashMap<Long, Pointer>()
    private val toggled = BooleanArray(placed.size)
    private val pressed = BooleanArray(placed.size)
    private val shaped = FloatArray(2)
    private var lookX = 0f
    private var lookY = 0f
    private var lookAt = 0L
    private var now = 0L
    private var volumeUp = false
    private var volumeDown = false

    private val exponent = when (profile.curve) {
        com.yashraj.glidr.data.StickCurve.Linear -> 1f
        com.yashraj.glidr.data.StickCurve.Precise -> 1.7f
        com.yashraj.glidr.data.StickCurve.Quick -> 0.65f
    }

    /** True while time alone can change [state] (turbo buttons, swipe aim coming to rest), so [frame] must run. */
    val needsFrame: Boolean
        get() = lookX != 0f || lookY != 0f ||
            pointers.values.any { it.index >= 0 && placed[it.index].control.mode == ButtonMode.Turbo }

    fun isPressed(index: Int): Boolean = pressed.getOrElse(index) { false }

    /** Knob offset from the stick's base in pixels, or the D-pad bits / trigger value through [dpadAt] / [valueAt]. */
    fun knob(index: Int, out: FloatArray) {
        val p = pointers.values.lastOrNull { it.index == index }
        val c = placed[index]
        if (p == null) {
            out[0] = 0f
            out[1] = 0f
            out[2] = c.cx
            out[3] = c.cy
            return
        }
        var dx = p.x - p.baseX
        var dy = p.y - p.baseY
        val m = hypot(dx, dy)
        if (m > c.halfW) {
            dx *= c.halfW / m
            dy *= c.halfW / m
        }
        out[0] = dx
        out[1] = dy
        out[2] = p.baseX
        out[3] = p.baseY
    }

    fun dpadAt(index: Int): Int = pointers.values.lastOrNull { it.index == index }?.dir ?: 0

    fun valueAt(index: Int): Float = pointers.values.filter { it.index == index }.maxOfOrNull { it.value } ?: 0f

    // ------------------------------------------------------------------ input

    fun down(id: Long, x: Float, y: Float, time: Long) {
        now = time
        val index = hit(x, y)
        val p = Pointer(index, x, y, time)
        pointers[id] = p
        if (index >= 0) begin(p, index, x, y)
        recompute()
    }

    fun move(id: Long, x: Float, y: Float, time: Long) {
        val p = pointers[id] ?: return
        now = time
        val dx = x - p.x
        val dy = y - p.y
        val dt = (time - p.time).coerceAtLeast(MIN_SAMPLE_MS)
        p.x = x
        p.y = y
        p.time = time
        val index = p.index
        if (index < 0) return
        val c = placed[index]
        when (c.control.kind) {
            ControlKind.Button -> if (c.control.aims) aim(dx, dy, dt) else slide(p, x, y)
            ControlKind.Trigger -> trigger(p, c, y)
            ControlKind.LeftStick, ControlKind.RightStick -> stick(p, c)
            ControlKind.Dpad -> dpad(p, c)
            ControlKind.Look -> aim(dx, dy, dt)
        }
        recompute()
    }

    fun up(id: Long, time: Long) {
        val p = pointers.remove(id) ?: return
        now = time
        val index = p.index
        if (index >= 0) {
            val c = placed[index].control
            val digital = c.kind == ControlKind.Button && c.mode != ButtonMode.Toggle
            if (digital && profile.releaseTick) onHaptic(Feel.Release)
        }
        recompute()
    }

    /** Lets go of everything, including toggled buttons. */
    fun cancelAll() {
        pointers.clear()
        toggled.fill(false)
        lookX = 0f
        lookY = 0f
        mouseDx = 0f
        mouseDy = 0f
        volumeUp = false
        volumeDown = false
        gyroLatched = false
        recompute()
    }

    /** Advances time-based behaviour; call every frame while [needsFrame]. */
    fun frame(time: Long) {
        now = time
        if (time - lookAt > LOOK_REST_MS) {
            lookX = 0f
            lookY = 0f
        }
        recompute()
    }

    /** The phone's volume keys as extra physical buttons, if the profile asks for that. */
    fun volumeKey(up: Boolean, down: Boolean) {
        val was = if (up) volumeUp else volumeDown
        if (was == down) return
        if (up) volumeUp = down else volumeDown = down
        if (down) onHaptic(Feel.Press)
        recompute()
    }

    /** Clears the pending swipe-aim mouse movement after the caller has sent it. */
    fun takeAim() {
        mouseDx = 0f
        mouseDy = 0f
    }

    // ------------------------------------------------------------------ routing

    /** Direct hits first (closest wins), then the wider catch zone of floating sticks, then look areas. */
    private fun hit(x: Float, y: Float): Int {
        var best = -1
        var bestDistance = HIT_SLOP
        for (i in placed.indices) {
            val c = placed[i]
            if (c.control.kind == ControlKind.Look) continue
            val d = c.distance(x, y)
            if (d <= bestDistance) {
                best = i
                bestDistance = d
            }
        }
        if (best >= 0) return best
        for (i in placed.indices) {
            val c = placed[i]
            if (c.control.floating && isStick(c.control.kind) && c.distance(x, y) <= FLOAT_ZONE) return i
        }
        return placed.indexOfFirst { it.control.kind == ControlKind.Look && it.distance(x, y) <= 1f }
    }

    private fun isStick(k: ControlKind) = k == ControlKind.LeftStick || k == ControlKind.RightStick

    private fun begin(p: Pointer, index: Int, x: Float, y: Float) {
        val placedControl = placed[index]
        val c = placedControl.control
        when (c.kind) {
            ControlKind.Button -> when {
                c.output == Output.GYRO && profile.gyroWhen == GyroWhen.Toggle -> {
                    gyroLatched = !gyroLatched
                    onHaptic(Feel.Latch)
                }
                c.mode == ButtonMode.Toggle -> {
                    toggled[index] = !toggled[index]
                    onHaptic(Feel.Latch)
                }
                else -> onHaptic(pressFeel(c.output))
            }
            ControlKind.Trigger -> {
                onHaptic(Feel.Press)
                trigger(p, placedControl, y)
            }
            ControlKind.LeftStick, ControlKind.RightStick -> {
                p.baseX = if (c.floating) x else placedControl.cx
                p.baseY = if (c.floating) y else placedControl.cy
                onHaptic(Feel.Detent)
                stick(p, placedControl)
            }
            ControlKind.Dpad -> dpad(p, placedControl)
            ControlKind.Look -> Unit
        }
    }

    private fun pressFeel(o: Output) = when (o) {
        Output.L3, Output.R3, Output.LT, Output.RT -> Feel.Heavy
        else -> Feel.Press
    }

    /** A thumb rolling from one face button onto the next presses the new one without lifting. */
    private fun slide(p: Pointer, x: Float, y: Float) {
        val current = placed[p.index].control
        if (current.mode == ButtonMode.Toggle || current.output == Output.GYRO) return
        for (i in placed.indices) {
            val c = placed[i]
            val other = c.control
            if (i == p.index || other.kind != ControlKind.Button || other.aims) continue
            if (other.mode == ButtonMode.Toggle || other.output == Output.GYRO) continue
            if (c.distance(x, y) <= 1f) {
                p.index = i
                p.pressedAt = now
                onHaptic(pressFeel(other.output))
                return
            }
        }
    }

    private fun trigger(p: Pointer, c: Placed, y: Float) {
        // Bottom 10% is released, the top 15% is fully pulled, linear in between.
        val up = (c.cy + c.halfH - y) / (2 * c.halfH)
        val v = ((up - TRIGGER_LOW) / (TRIGGER_HIGH - TRIGGER_LOW)).coerceIn(0f, 1f)
        if (v == 1f && p.value < 1f && p.value > 0f) onHaptic(Feel.Heavy)
        // Tenth steps are felt as notches, like a pedal.
        else if ((v * 4).toInt() != (p.value * 4).toInt() && v > 0f) onHaptic(Feel.Detent)
        p.value = v
    }

    private fun stick(p: Pointer, c: Placed) {
        val m = hypot(p.x - p.baseX, p.y - p.baseY) / c.halfW
        val rim = m >= 1f
        if (rim && !p.atRim) onHaptic(Feel.Detent)
        p.atRim = rim
        val sprint = profile.sprintOnPush && c.control.kind == ControlKind.LeftStick && m > SPRINT_AT
        if (sprint && !p.sprinting) onHaptic(Feel.Heavy)
        p.sprinting = sprint
    }

    private fun dpad(p: Pointer, c: Placed) {
        val dx = p.x - c.cx
        val dy = p.y - c.cy
        var dir = 0
        if (hypot(dx, dy) > c.halfW * DPAD_DEAD) {
            // Eight 45 degree sectors, counted clockwise from right (screen y grows downwards).
            val sector = ((Math.toDegrees(atan2(dy, dx).toDouble()) + 360.0) / 45.0).roundToInt() % 8
            dir = when (sector) {
                0 -> HidReports.DPAD_RIGHT
                1 -> HidReports.DPAD_RIGHT or HidReports.DPAD_DOWN
                2 -> HidReports.DPAD_DOWN
                3 -> HidReports.DPAD_DOWN or HidReports.DPAD_LEFT
                4 -> HidReports.DPAD_LEFT
                5 -> HidReports.DPAD_LEFT or HidReports.DPAD_UP
                6 -> HidReports.DPAD_UP
                else -> HidReports.DPAD_UP or HidReports.DPAD_RIGHT
            }
        }
        if (dir != p.dir && dir != 0) onHaptic(Feel.Press)
        p.dir = dir
    }

    private fun aim(dxPx: Float, dyPx: Float, dtMs: Long) {
        val dx = dxPx / density * profile.lookSensitivity
        var dy = dyPx / density * profile.lookSensitivity
        var x = dx
        if (profile.invertX) x = -x
        if (profile.invertY) dy = -dy
        if (profile.aimMouse) {
            mouseDx += x * MOUSE_PER_DP
            mouseDy += dy * MOUSE_PER_DP
        } else {
            // A stick sets a turning speed, so the finger's speed is what counts, lightly smoothed.
            lookX = (lookX + x * 1000f / dtMs / LOOK_FULL_DP_S) / 2f
            lookY = (lookY + dy * 1000f / dtMs / LOOK_FULL_DP_S) / 2f
            lookAt = now
        }
    }

    // ------------------------------------------------------------------ output

    private fun recompute() {
        state.clear()
        pressed.fill(false)
        gyroHeld = false
        for (i in placed.indices) {
            if (toggled[i]) {
                pressed[i] = true
                apply(placed[i].control.output)
            }
        }
        for (p in pointers.values) {
            val index = p.index
            if (index < 0) continue
            val c = placed[index]
            val control = c.control
            when (control.kind) {
                ControlKind.Button -> {
                    if (control.output == Output.GYRO) gyroHeld = true
                    if (control.mode == ButtonMode.Toggle) continue
                    pressed[index] = true
                    val on = control.mode != ButtonMode.Turbo || ((now - p.pressedAt) / TURBO_HALF_MS) % 2L == 0L
                    if (on) apply(control.output)
                }
                ControlKind.Trigger -> {
                    pressed[index] = true
                    if (control.output == Output.LT) state.lt = maxOf(state.lt, p.value) else state.rt = maxOf(state.rt, p.value)
                }
                ControlKind.LeftStick, ControlKind.RightStick -> {
                    pressed[index] = true
                    shapeStick(
                        (p.x - p.baseX) / c.halfW, (p.y - p.baseY) / c.halfW,
                        profile.deadzone, profile.antiDeadzone, exponent, shaped,
                    )
                    if (control.kind == ControlKind.LeftStick) {
                        state.lx = shaped[0]
                        state.ly = shaped[1]
                        state.leftStickHeld = true
                        if (p.sprinting) state.buttons = state.buttons or (1 shl Output.L3.bit)
                    } else {
                        state.rx = shaped[0]
                        state.ry = shaped[1]
                    }
                }
                ControlKind.Dpad -> {
                    pressed[index] = p.dir != 0
                    state.dpad = state.dpad or p.dir
                }
                ControlKind.Look -> pressed[index] = true
            }
        }
        if (volumeUp) apply(if (profile.volumeKeys == com.yashraj.glidr.data.VolumeKeys.Triggers) Output.RT else Output.RB)
        if (volumeDown) apply(if (profile.volumeKeys == com.yashraj.glidr.data.VolumeKeys.Triggers) Output.LT else Output.LB)
        if (lookX != 0f || lookY != 0f) {
            shapeStick(lookX, lookY, LOOK_DEAD, profile.antiDeadzone, 1f, shaped)
            state.rx = (state.rx + shaped[0]).coerceIn(-1f, 1f)
            state.ry = (state.ry + shaped[1]).coerceIn(-1f, 1f)
        }
    }

    private fun apply(o: Output) {
        when (o) {
            Output.LT -> state.lt = 1f
            Output.RT -> state.rt = 1f
            Output.LMB -> state.mouseButtons = state.mouseButtons or HidReports.BUTTON_LEFT
            Output.RMB -> state.mouseButtons = state.mouseButtons or HidReports.BUTTON_RIGHT
            Output.MMB -> state.mouseButtons = state.mouseButtons or HidReports.BUTTON_MIDDLE
            Output.GYRO -> Unit
            else -> state.buttons = state.buttons or (1 shl o.bit)
        }
    }

    private companion object {
        const val HIT_SLOP = 1.15f
        const val FLOAT_ZONE = 1.8f
        const val SPRINT_AT = 1.4f
        const val DPAD_DEAD = 0.2f
        const val TRIGGER_LOW = 0.10f
        const val TRIGGER_HIGH = 0.85f
        const val TURBO_HALF_MS = 40L // about 12 presses a second
        const val MIN_SAMPLE_MS = 4L
        const val LOOK_REST_MS = 40L
        const val LOOK_FULL_DP_S = 900f
        const val LOOK_DEAD = 0.02f
        const val MOUSE_PER_DP = 2.4f
    }
}
