package com.yashraj.glidr

import android.app.UiAutomation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yashraj.glidr.data.ControllerPresets
import com.yashraj.glidr.data.ControllerState
import com.yashraj.glidr.hid.ConnectionState
import com.yashraj.glidr.hid.GamepadEngine
import com.yashraj.glidr.hid.HidTransport
import com.yashraj.glidr.hid.PcDevice
import com.yashraj.glidr.ui.controller.ControllerScreen
import com.yashraj.glidr.ui.theme.GlidrTheme
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/** The controller screen against a transport that only records reports; it says nothing about Bluetooth. */
@RunWith(AndroidJUnit4::class)
class ControllerUiTest {
    /**
     * The screen asks for landscape, which would recreate the bare test activity and lose its content. (The app's
     * own activity handles rotation itself.) So the device is turned before the activity starts.
     */
    @get:Rule(order = 0)
    val landscape = object : ExternalResource() {
        override fun before() = turn(UiAutomation.ROTATION_FREEZE_90)
        override fun after() = turn(UiAutomation.ROTATION_UNFREEZE)

        private fun turn(rotation: Int) {
            InstrumentationRegistry.getInstrumentation().uiAutomation.setRotation(rotation)
            Thread.sleep(800)
        }
    }

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private class Recording : HidTransport {
        override val state = MutableStateFlow(ConnectionState.Connected)
        override val host = MutableStateFlow<PcDevice?>(PcDevice("Test PC", "00:00:00:00:00:00"))
        val pads = CopyOnWriteArrayList<ByteArray>()
        override fun start() = Unit
        override fun stop() = Unit
        override fun retry() = Unit
        override fun bondedHosts() = emptyList<PcDevice>()
        override fun connect(device: PcDevice) = Unit
        override fun disconnect() = Unit
        override fun sendMouse(buf: ByteArray) = true
        override fun sendKeyboard(buf: ByteArray) = true
        override fun sendConsumer(buf: ByteArray) = true
        override fun sendGamepad(buf: ByteArray): Boolean = pads.add(buf.copyOf())
    }

    private val transport = Recording()
    private var state by mutableStateOf(ControllerState(setupSeen = true))

    private fun show() = rule.setContent {
        GlidrTheme(light = false, accent = 0, reduceMotion = true) {
            ControllerScreen(
                state, { state = it(state) }, GamepadEngine(transport),
                connected = true, connectionText = "Test PC", onPickPc = {}, onExit = {},
            )
        }
    }

    private fun buttons(report: ByteArray) = report[0].toInt() and 0xFF

    @Test
    fun pressingAButtonReportsItAndLettingGoClearsIt() {
        show()
        val a = rule.onNodeWithContentDescription("A").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { down(a) }
        rule.waitForIdle()
        assertEquals(1, buttons(transport.pads.last()))
        rule.onRoot().performTouchInput { up() }
        rule.waitForIdle()
        assertEquals(0, buttons(transport.pads.last()))
    }

    @Test
    fun menuSwitchesLayoutAndDuplicatesIt() {
        show()
        rule.onNodeWithContentDescription("Controller menu").performClick()
        rule.onNodeWithText("Racing").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(ControllerPresets.RACING, state.activeId)
        rule.onNodeWithText("Duplicate").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("Racing copy", state.active.name)
        rule.onNodeWithText("Resume").performScrollTo().performClick()
        rule.onNodeWithContentDescription("RT pedal, Gas").assertExists()
    }

    @Test
    fun editorMovesAControlAndRemovesIt() {
        show()
        rule.onNodeWithContentDescription("Controller menu").performClick()
        rule.onNodeWithText("Edit layout").performScrollTo().performClick()
        val before = state.active.controls.size
        val a = rule.onNodeWithContentDescription("A").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput {
            down(a)
            moveBy(Offset(-60f, -40f))
            moveBy(Offset(-60f, -40f))
            up()
        }
        rule.waitForIdle()
        val moved = rule.onNodeWithContentDescription("A").fetchSemanticsNode().boundsInRoot.center
        assertTrue(moved.x < a.x)
        rule.onNodeWithText("Remove").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(before - 1, state.active.controls.size)
        rule.onNodeWithText("Done").performClick()
    }
}
