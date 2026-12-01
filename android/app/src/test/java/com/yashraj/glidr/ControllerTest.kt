package com.yashraj.glidr

import com.yashraj.glidr.data.ButtonMode
import com.yashraj.glidr.data.Control
import com.yashraj.glidr.data.ControlKind
import com.yashraj.glidr.data.ControllerPresets
import com.yashraj.glidr.data.ControllerProfile
import com.yashraj.glidr.data.ControllerState
import com.yashraj.glidr.data.GyroMode
import com.yashraj.glidr.data.GyroWhen
import com.yashraj.glidr.data.Output
import com.yashraj.glidr.data.ProfileCodec
import com.yashraj.glidr.hid.ConnectionState
import com.yashraj.glidr.hid.GamepadEngine
import com.yashraj.glidr.hid.HidDescriptor
import com.yashraj.glidr.hid.HidReports
import com.yashraj.glidr.hid.HidTransport
import com.yashraj.glidr.hid.PadState
import com.yashraj.glidr.hid.PcDevice
import com.yashraj.glidr.input.ControllerSession
import com.yashraj.glidr.input.Feel
import com.yashraj.glidr.input.GyroProcessor
import com.yashraj.glidr.input.TouchRouter
import com.yashraj.glidr.input.placeControls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class PadTransport : HidTransport {
    override val state: StateFlow<ConnectionState> = MutableStateFlow(ConnectionState.Connected)
    override val host: StateFlow<PcDevice?> = MutableStateFlow(null)
    val pads = ArrayList<ByteArray>()
    val mice = ArrayList<ByteArray>()
    var accept = true
    override fun start() {}
    override fun stop() {}
    override fun retry() {}
    override fun bondedHosts() = emptyList<PcDevice>()
    override fun connect(device: PcDevice) {}
    override fun disconnect() {}
    override fun sendMouse(buf: ByteArray): Boolean { if (accept) mice.add(buf.copyOf()); return accept }
    override fun sendKeyboard(buf: ByteArray) = true
    override fun sendConsumer(buf: ByteArray) = true
    override fun sendGamepad(buf: ByteArray): Boolean { if (accept) pads.add(buf.copyOf()); return accept }
}

private fun ByteArray.axis(at: Int): Int = ((this[at].toInt() and 0xFF) or (this[at + 1].toInt() shl 8))
private fun ByteArray.buttons(): Int = (this[0].toInt() and 0xFF) or ((this[1].toInt() and 0xFF) shl 8)

class ControllerTest {

    // ------------------------------------------------------------------ descriptor and reports

    /** Walks the descriptor the way a host does and adds up the input bits of each report id. */
    @Test
    fun descriptorSizesMatchTheReportBuffers() {
        val d = HidDescriptor.BYTES.map { it.toInt() and 0xFF }
        val bits = HashMap<Int, Int>()
        var i = 0
        var id = 0
        var size = 0
        var count = 0
        var depth = 0
        while (i < d.size) {
            val prefix = d[i]
            val n = intArrayOf(0, 1, 2, 4)[prefix and 3]
            var value = 0
            for (k in 0 until n) value = value or (d[i + 1 + k] shl (8 * k))
            when (prefix and 0xFC) {
                0x84 -> id = value
                0x74 -> size = value
                0x94 -> count = value
                0x80 -> bits[id] = (bits[id] ?: 0) + size * count
                0xA0 -> depth++
                0xC0 -> depth--
            }
            i += 1 + n
        }
        assertEquals("collections are balanced", 0, depth)
        assertEquals(HidDescriptor.MOUSE_SIZE * 8, bits[HidDescriptor.REPORT_ID_MOUSE])
        assertEquals(HidDescriptor.KEYBOARD_SIZE * 8, bits[HidDescriptor.REPORT_ID_KEYBOARD])
        assertEquals(HidDescriptor.CONSUMER_SIZE * 8, bits[HidDescriptor.REPORT_ID_CONSUMER])
        assertEquals(HidDescriptor.GAMEPAD_SIZE * 8, bits[HidDescriptor.REPORT_ID_GAMEPAD])
    }

    @Test
    fun gamepadReportPacksButtonsHatSticksAndTriggers() {
        val b = ByteArray(HidDescriptor.GAMEPAD_SIZE)
        HidReports.gamepad(b, 0x4001, HidReports.DPAD_UP or HidReports.DPAD_RIGHT, -1f, 1f, 0.5f, -2f, 1f, 0f)
        assertEquals(0x4001, b.buttons())
        assertEquals(1, b[2].toInt())
        assertEquals(-32767, b.axis(3))
        assertEquals(32767, b.axis(5))
        assertEquals(16383, b.axis(7))
        assertEquals(-32767, b.axis(9))
        assertEquals(255, b[11].toInt() and 0xFF)
        assertEquals(0, b[12].toInt())
    }

    @Test
    fun hatCoversEightDirectionsAndCancelsOpposites() {
        assertEquals(8, HidReports.hatValue(0))
        assertEquals(0, HidReports.hatValue(HidReports.DPAD_UP))
        assertEquals(4, HidReports.hatValue(HidReports.DPAD_DOWN))
        assertEquals(5, HidReports.hatValue(HidReports.DPAD_DOWN or HidReports.DPAD_LEFT))
        assertEquals(7, HidReports.hatValue(HidReports.DPAD_UP or HidReports.DPAD_LEFT))
        assertEquals(8, HidReports.hatValue(HidReports.DPAD_LEFT or HidReports.DPAD_RIGHT))
    }

    // ------------------------------------------------------------------ engine

    @Test
    fun buttonEdgesGoOutAtOnceAndSticksWaitForTheTick() {
        val t = PadTransport()
        val engine = GamepadEngine(t)
        val s = PadState()
        s.buttons = 1
        engine.submit(s)
        assertEquals(1, t.pads.size)
        s.lx = 0.5f
        engine.submit(s)
        assertEquals("stick movement is batched", 1, t.pads.size)
        engine.flush()
        engine.flush()
        assertEquals("an unchanged state is not resent", 2, t.pads.size)
        engine.releaseAll()
        assertEquals(0, t.pads.last().buttons())
        assertEquals(0, t.pads.last().axis(3))
    }

    @Test
    fun aFailedSendIsRetriedAndSteeringYieldsToTheStick() {
        val t = PadTransport()
        val engine = GamepadEngine(t)
        t.accept = false
        engine.submit(PadState().apply { buttons = 2 })
        t.accept = true
        engine.flush()
        assertEquals(2, t.pads.last().buttons())

        engine.setSteer(-0.5f)
        engine.flush()
        assertEquals(-16383, t.pads.last().axis(3))
        engine.submit(PadState().apply { lx = 1f; leftStickHeld = true })
        engine.flush()
        assertEquals(32767, t.pads.last().axis(3))
    }

    @Test
    fun slowMouseAimAddsUpInsteadOfBeingLost() {
        val t = PadTransport()
        val engine = GamepadEngine(t)
        // 11 x 0.3 = 3.3 counts, each step on its own below one whole count.
        repeat(11) {
            engine.moveMouse(0.3f, 0f)
            engine.flush()
        }
        assertEquals(3, t.mice.sumOf { it[1].toInt() })
    }

    // ------------------------------------------------------------------ touch routing

    private val width = 800f
    private val height = 360f

    private fun router(profile: ControllerProfile, felt: MutableList<Feel> = ArrayList()) =
        TouchRouter(profile, placeControls(profile.controls, width, height, 1f), 1f) { felt.add(it) }

    private fun TouchRouter.at(kind: ControlKind, output: Output? = null) =
        placed.first { it.control.kind == kind && (output == null || it.control.output == output) }

    @Test
    fun twoThumbsDriveAStickAndAButtonTogether() {
        val felt = ArrayList<Feel>()
        val r = router(ControllerPresets.create(ControllerPresets.STANDARD), felt)
        val stick = r.at(ControlKind.LeftStick)
        val a = r.at(ControlKind.Button, Output.A)
        r.down(1, stick.cx, stick.cy, 0)
        r.move(1, stick.cx + stick.halfW * 3, stick.cy, 16)
        r.down(2, a.cx, a.cy, 20)
        assertEquals(1f, r.state.lx, 0.01f)
        assertEquals(0f, r.state.ly, 0.01f)
        assertEquals(1 shl Output.A.bit, r.state.buttons)
        assertTrue(Feel.Press in felt)
        r.up(2, 40)
        assertEquals(0, r.state.buttons)
        assertEquals(1f, r.state.lx, 0.01f)
        assertEquals(Feel.Release, felt.last())
        r.up(1, 60)
        assertEquals(0f, r.state.lx, 0f)
    }

    @Test
    fun aThumbSlidesFromOneFaceButtonToTheNext() {
        val r = router(ControllerPresets.create(ControllerPresets.STANDARD))
        val a = r.at(ControlKind.Button, Output.A)
        val b = r.at(ControlKind.Button, Output.B)
        r.down(1, a.cx, a.cy, 0)
        r.move(1, b.cx, b.cy, 16)
        assertEquals(1 shl Output.B.bit, r.state.buttons)
        r.up(1, 32)
        assertEquals(0, r.state.buttons)
    }

    @Test
    fun dpadReportsDiagonals() {
        val r = router(ControllerPresets.create(ControllerPresets.FIGHTING))
        val d = r.at(ControlKind.Dpad)
        r.down(1, d.cx + d.halfW * 0.5f, d.cy + d.halfH * 0.5f, 0)
        assertEquals(HidReports.DPAD_RIGHT or HidReports.DPAD_DOWN, r.state.dpad)
        r.move(1, d.cx - d.halfW * 0.6f, d.cy, 16)
        assertEquals(HidReports.DPAD_LEFT, r.state.dpad)
        r.move(1, d.cx, d.cy, 32)
        assertEquals(0, r.state.dpad)
    }

    @Test
    fun pedalIsAnalogAndSprintPressesL3PastTheRing() {
        val racing = router(ControllerPresets.create(ControllerPresets.RACING))
        val gas = racing.at(ControlKind.Trigger, Output.RT)
        racing.down(1, gas.cx, gas.cy + gas.halfH * 0.05f, 0)
        assertTrue(racing.state.rt > 0.3f && racing.state.rt < 0.8f)
        racing.move(1, gas.cx, gas.cy - gas.halfH, 16)
        assertEquals(1f, racing.state.rt, 0f)

        val shooter = router(ControllerPresets.create(ControllerPresets.SHOOTER))
        val stick = shooter.at(ControlKind.LeftStick)
        shooter.down(1, stick.cx, stick.cy, 0)
        shooter.move(1, stick.cx, stick.cy - stick.halfW * 2, 16)
        assertEquals(1 shl Output.L3.bit, shooter.state.buttons)
        assertEquals(-1f, shooter.state.ly, 0.01f)
    }

    @Test
    fun toggleStaysDownAndTurboPulses() {
        val controls = listOf(
            Control(ControlKind.Button, Output.A, 0.25f, 0.5f, 80f, mode = ButtonMode.Toggle),
            Control(ControlKind.Button, Output.B, 0.75f, 0.5f, 80f, mode = ButtonMode.Turbo),
        )
        val r = router(ControllerProfile("t", "t", "standard", controls))
        r.down(1, 200f, 180f, 0)
        r.up(1, 10)
        assertEquals(1, r.state.buttons)
        r.down(2, 600f, 180f, 100)
        assertEquals(3, r.state.buttons)
        assertTrue(r.needsFrame)
        r.frame(150)
        assertEquals(1, r.state.buttons)
        r.frame(190)
        assertEquals(3, r.state.buttons)
        r.cancelAll()
        assertEquals(0, r.state.buttons)
        assertFalse(r.needsFrame)
    }

    @Test
    fun swipeAimTurnsTheStickThenRestsAndFireCanAimToo() {
        val shooter = ControllerPresets.create(ControllerPresets.SHOOTER)
        val r = router(shooter)
        val fire = r.placed.first { it.control.output == Output.RT && it.control.aims }
        r.down(1, fire.cx, fire.cy, 0)
        r.move(1, fire.cx + 20f, fire.cy, 16)
        assertEquals(1f, r.state.rt, 0f)
        assertTrue(r.state.rx > 0f)
        r.frame(100)
        assertEquals(0f, r.state.rx, 0f)

        val mouse = router(shooter.copy(aimMouse = true))
        mouse.down(1, fire.cx, fire.cy, 0)
        mouse.move(1, fire.cx - 10f, fire.cy, 16)
        assertTrue(mouse.mouseDx < 0f)
        assertEquals(0f, mouse.state.rx, 0f)
    }

    @Test
    fun placementKeepsEveryPresetOnScreenWithoutBuriedControls() {
        for (preset in ControllerPresets.all()) {
            for ((w, h) in listOf(800f to 360f, 640f to 320f, 1280f to 800f)) {
                val placed = placeControls(preset.controls, w, h, 1f)
                val solid = placed.filter { it.control.kind != ControlKind.Look }
                for (p in solid) {
                    assertTrue("${preset.name} on screen", p.cx - p.halfW >= -0.5f && p.cx + p.halfW <= w + 0.5f)
                    assertTrue("${preset.name} on screen", p.cy - p.halfH >= -0.5f && p.cy + p.halfH <= h + 0.5f)
                }
                // No control may cover the middle of another one.
                for (a in solid) for (b in solid) {
                    if (a !== b) assertTrue("${preset.name} ${w}x$h: ${a.control.output} covers ${b.control.output}", a.distance(b.cx, b.cy) > 1f)
                }
            }
        }
    }

    // ------------------------------------------------------------------ profiles

    @Test
    fun profilesSurviveSavingAndLoading() {
        val custom = ControllerPresets.create(ControllerPresets.SHOOTER).copy(
            id = "custom-1", name = "My game, = [x]", gyro = GyroMode.Steer, gyroWhen = GyroWhen.Toggle,
            aimMouse = true, gyroSensitivity = 4.5f, haptics = 3,
        )
        val all = ControllerPresets.all() + custom
        assertEquals(all, ProfileCodec.decode(ProfileCodec.encode(all)))
    }

    @Test
    fun brokenLinesAreSkippedAndWildValuesClamped() {
        val text = "garbage\n[profile]\nid=a\nopacity=9\ngyro=Nonsense\nfuture=1\nc=Button,A,2,0.5,60,1,Hold,false,false,\nc=broken\n"
        val p = ProfileCodec.decode(text).single()
        assertEquals(1f, p.opacity, 0f)
        assertEquals(GyroMode.Off, p.gyro)
        assertEquals(1f, p.controls.single().x, 0f)
        assertTrue(ProfileCodec.decode("").isEmpty())
    }

    @Test
    fun builtInLayoutsResetAndCopiesDelete() {
        var s = ControllerState().duplicate("custom-1", "Mine")
        assertEquals("Mine", s.active.name)
        s = s.replace(s.active.copy(controls = emptyList())).reset("custom-1")
        assertEquals("Mine", s.active.name)
        assertTrue(s.active.controls.isNotEmpty())
        assertEquals(s, s.delete(ControllerPresets.STANDARD))
        s = s.delete("custom-1")
        assertEquals(ControllerPresets.STANDARD, s.activeId)
        assertEquals(ControllerPresets.ids.size, s.profiles.size)
    }

    // ------------------------------------------------------------------ motion

    @Test
    fun turningRightAndTiltingUpAimThatWayHoweverThePhoneIsPitched() {
        val g = GyroProcessor()
        // Held upright: turning right is a negative rotation about screen y.
        g.process(0f, -1f, 0f, 0f, 9.8f, 0f, 0)
        assertEquals(57.3f, g.yaw, 0.5f)
        g.process(1f, 0f, 0f, 0f, 9.8f, 0f, 0)
        assertEquals(57.3f, g.pitch, 0.5f)
        // Laid back 60 degrees, the same real turn is split between y and z and still reads in full.
        g.process(0f, -0.5f, -0.866f, 0f, 4.9f, 8.49f, 0)
        assertEquals(57.3f, g.yaw, 0.5f)
    }

    @Test
    fun calibrationRemovesDriftAndSteeringReadsTheTilt() {
        val g = GyroProcessor()
        g.calibrate(10)
        repeat(10) { g.process(0.02f, -0.03f, 0f, 0f, 9.8f, 0f, 0) }
        g.process(0.02f, -0.03f, 0f, 0f, 9.8f, 0f, 0)
        assertEquals(0f, g.yaw, 0.01f)
        assertEquals(0f, g.pitch, 0.01f)
        // Turned 30 degrees like a wheel, to the right, flat or upright alike.
        assertEquals(30f, GyroProcessor.rollDegrees(-4.9f, 8.49f, 0f), 0.1f)
        assertEquals(30f, GyroProcessor.rollDegrees(-4.9f, 6f, 6f), 0.2f)
    }

    @Test
    fun gyroIsLiveOnlyWhenTheProfileSaysSo() {
        val t = PadTransport()
        val engine = GamepadEngine(t)
        val session = ControllerSession(engine)
        val profile = ControllerPresets.create(ControllerPresets.SHOOTER).copy(gyroWhen = GyroWhen.WhileAiming)
        session.profile = profile
        fun turn() {
            session.motion(0f, -3f, 0f, 0f, 9.8f, 0f, 0.005f)
            engine.flush()
        }
        turn()
        assertEquals("not aiming, so no gyro", 0, t.pads.last().axis(7))

        val r = router(profile)
        val aim = r.at(ControlKind.Button, Output.LT)
        r.down(1, aim.cx, aim.cy, 0)
        session.touched(r)
        turn()
        assertTrue(t.pads.last().axis(7) > 5000)
        r.up(1, 10)
        session.touched(r)
        turn()
        assertEquals(0, t.pads.last().axis(7))
    }
}
