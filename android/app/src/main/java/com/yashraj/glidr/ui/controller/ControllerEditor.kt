package com.yashraj.glidr.ui.controller

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.yashraj.glidr.R
import com.yashraj.glidr.data.ButtonMode
import com.yashraj.glidr.data.Control
import com.yashraj.glidr.data.ControlKind
import com.yashraj.glidr.data.ControllerProfile
import com.yashraj.glidr.data.Output
import com.yashraj.glidr.input.Placed
import com.yashraj.glidr.input.placeControls
import com.yashraj.glidr.ui.Label
import com.yashraj.glidr.ui.Scrim
import com.yashraj.glidr.ui.appear
import com.yashraj.glidr.ui.theme.Glidr
import com.yashraj.glidr.ui.theme.MAX_DIALOG_WIDTH
import com.yashraj.glidr.ui.theme.MAX_SHEET_WIDTH
import com.yashraj.glidr.ui.theme.Radius
import com.yashraj.glidr.ui.theme.Space

private enum class Picker { None, Add, Sends }

/**
 * Drag controls where your thumbs are; tap one to resize it, change what it sends or how it behaves, or remove it.
 * Changes are saved as they are made.
 */
@Composable
fun ControllerEditor(profile: ControllerProfile, save: (ControllerProfile) -> Unit, onDone: () -> Unit) {
    val c = Glidr.colors
    val density = LocalDensity.current.density
    // Edited locally so dragging does not wait for storage; every finished change is written back.
    var controls by remember(profile.id) { mutableStateOf(profile.controls) }
    var selected by remember(profile.id) { mutableIntStateOf(-1) }
    var picker by remember { mutableStateOf(Picker.None) }

    fun commit(next: List<Control>) {
        controls = next
        save(profile.copy(controls = next))
    }
    fun change(block: (Control) -> Control) {
        val i = selected
        if (i in controls.indices) commit(controls.mapIndexed { j, it -> if (j == i) block(it) else it })
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val placed = placeControls(controls, width, height, density)
        val current by rememberUpdatedState(placed)

        Box(
            Modifier.fillMaxSize().pointerInput(width, height) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val i = pick(current, down.position.x, down.position.y)
                    selected = i
                    if (i < 0) return@awaitEachGesture
                    var x = current[i].cx
                    var y = current[i].cy
                    var moved = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val d = change.positionChange()
                        if (d.x != 0f || d.y != 0f) {
                            x += d.x
                            y += d.y
                            moved = true
                            val nx = (x / width).coerceIn(0f, 1f)
                            val ny = (y / height).coerceIn(0f, 1f)
                            controls = controls.mapIndexed { j, it -> if (j == i) it.copy(x = nx, y = ny) else it }
                        }
                        change.consume()
                    }
                    if (moved) save(profile.copy(controls = controls))
                }
            },
        ) {
            placed.forEachIndexed { i, p -> ControlView(i, p, false, null, { 0 }, 1f, selected = i == selected) }
        }

        // The tool bar keeps to the half of the screen the selected control is not in.
        val control = controls.getOrNull(selected)
        val atTop = control != null && control.y > 0.5f
        Column(
            // Narrow enough that the corners, where shoulders and triggers live, stay in reach.
            Modifier.align(if (atTop) Alignment.TopCenter else Alignment.BottomCenter).padding(Space.sm)
                .widthIn(max = MAX_DIALOG_WIDTH).clip(RoundedCornerShape(Radius.card)).background(c.s1).padding(Space.sm),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            if (control == null) {
                Label(stringResource(R.string.pad_edit_hint), color = c.dim, style = Glidr.type.small)
            } else {
                Label(controlName(control), color = c.text, style = Glidr.type.small)
                ChipRow {
                    Chip(stringResource(R.string.pad_smaller)) { change { it.copy(size = (it.size / STEP).coerceAtLeast(36f)) } }
                    Chip(stringResource(R.string.pad_bigger)) { change { it.copy(size = (it.size * STEP).coerceAtMost(460f)) } }
                    if (control.kind == ControlKind.Button || control.kind == ControlKind.Trigger) {
                        Chip(stringResource(R.string.pad_sends, control.output.label)) { picker = Picker.Sends }
                    }
                    if (control.kind == ControlKind.Button) {
                        val mode = when (control.mode) {
                            ButtonMode.Hold -> R.string.pad_mode_hold
                            ButtonMode.Toggle -> R.string.pad_mode_toggle
                            ButtonMode.Turbo -> R.string.pad_mode_turbo
                        }
                        Chip(stringResource(mode)) {
                            change { it.copy(mode = ButtonMode.entries[(it.mode.ordinal + 1) % ButtonMode.entries.size]) }
                        }
                        Chip(stringResource(R.string.pad_drag_aims), on = control.aims) { change { it.copy(aims = !it.aims) } }
                    }
                    if (control.output == Output.LT || control.output == Output.RT) {
                        val analog = control.kind == ControlKind.Trigger
                        Chip(stringResource(R.string.pad_analog), on = analog) {
                            change {
                                if (analog) it.copy(kind = ControlKind.Button, aspect = 1f)
                                else it.copy(kind = ControlKind.Trigger, aspect = 1.9f, mode = ButtonMode.Hold, aims = false)
                            }
                        }
                    }
                    if (control.kind == ControlKind.LeftStick || control.kind == ControlKind.RightStick) {
                        Chip(stringResource(R.string.pad_floating), on = control.floating) { change { it.copy(floating = !it.floating) } }
                    }
                    Chip(stringResource(R.string.pad_remove)) {
                        val i = selected
                        selected = -1
                        commit(controls.filterIndexed { j, _ -> j != i })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Chip(stringResource(R.string.pad_add)) { picker = Picker.Add }
                Chip(stringResource(R.string.pad_done), on = true, onClick = onDone)
            }
        }

        when (picker) {
            Picker.None -> Unit
            Picker.Sends -> PickerSheet(stringResource(R.string.pad_pick_sends), { picker = Picker.None }) {
                val analog = control?.kind == ControlKind.Trigger
                val options = if (analog) listOf(Output.LT, Output.RT) else Output.entries
                options.chunked(5).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        for (o in row) {
                            Chip(o.label, Modifier.weight(1f), on = o == control?.output) {
                                // The old caption described the old action, so it goes with it.
                                change { it.copy(output = o, caption = "") }
                                picker = Picker.None
                            }
                        }
                        repeat(5 - row.size) { Box(Modifier.weight(1f)) }
                    }
                }
            }
            Picker.Add -> PickerSheet(stringResource(R.string.pad_pick_add), { picker = Picker.None }) {
                val choices = listOf(
                    stringResource(R.string.pad_button) to Control(ControlKind.Button, Output.A, 0.5f, 0.5f, 60f),
                    stringResource(R.string.pad_left_stick) to Control(ControlKind.LeftStick, Output.L3, 0.5f, 0.5f, 120f),
                    stringResource(R.string.pad_right_stick) to Control(ControlKind.RightStick, Output.R3, 0.5f, 0.5f, 112f),
                    stringResource(R.string.pad_dpad) to Control(ControlKind.Dpad, Output.A, 0.5f, 0.5f, 120f),
                    stringResource(R.string.pad_pedal, "LT") to Control(ControlKind.Trigger, Output.LT, 0.5f, 0.5f, 84f, 1.9f),
                    stringResource(R.string.pad_pedal, "RT") to Control(ControlKind.Trigger, Output.RT, 0.5f, 0.5f, 84f, 1.9f),
                    stringResource(R.string.pad_swipe_area) to Control(ControlKind.Look, Output.R3, 0.5f, 0.5f, 300f, 0.65f),
                )
                for ((name, fresh) in choices) {
                    Chip(name, Modifier.fillMaxWidth()) {
                        // Swipe areas go underneath everything; the rest lands on top, ready to drag.
                        if (fresh.kind == ControlKind.Look) {
                            commit(listOf(fresh) + controls)
                            selected = 0
                        } else {
                            commit(controls + fresh)
                            selected = controls.lastIndex
                        }
                        picker = Picker.None
                    }
                }
            }
        }
    }
}

/** The control under the finger: the closest one, with swipe areas only when nothing else is there. */
private fun pick(placed: List<Placed>, x: Float, y: Float): Int {
    var best = -1
    var distance = 1.2f
    for (i in placed.indices) {
        if (placed[i].control.kind == ControlKind.Look) continue
        val d = placed[i].distance(x, y)
        if (d <= distance) {
            best = i
            distance = d
        }
    }
    return if (best >= 0) best else placed.indexOfFirst { it.control.kind == ControlKind.Look && it.distance(x, y) <= 1f }
}

@Composable
private fun PickerSheet(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    val c = Glidr.colors
    Box(Modifier.fillMaxSize().appear().background(Scrim).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(Space.lg).widthIn(max = MAX_SHEET_WIDTH).fillMaxWidth().clip(RoundedCornerShape(Radius.sheet))
                .background(c.s1).clickable(enabled = false) {}.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            Label(title, color = c.text, style = Glidr.type.heading)
            content()
        }
    }
}

private const val STEP = 1.12f
