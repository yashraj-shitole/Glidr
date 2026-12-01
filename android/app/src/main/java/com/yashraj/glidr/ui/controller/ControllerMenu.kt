package com.yashraj.glidr.ui.controller

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.yashraj.glidr.R
import com.yashraj.glidr.data.ControllerPresets
import com.yashraj.glidr.data.ControllerProfile
import com.yashraj.glidr.data.ControllerState
import com.yashraj.glidr.data.GyroMode
import com.yashraj.glidr.data.GyroWhen
import com.yashraj.glidr.data.StickCurve
import com.yashraj.glidr.data.VolumeKeys
import com.yashraj.glidr.input.Feel
import com.yashraj.glidr.input.MotionSensors
import com.yashraj.glidr.ui.Gap
import com.yashraj.glidr.ui.Label
import com.yashraj.glidr.ui.PressBox
import com.yashraj.glidr.ui.Scrim
import com.yashraj.glidr.ui.Segmented
import com.yashraj.glidr.ui.Slider
import com.yashraj.glidr.ui.SwitchRow
import com.yashraj.glidr.ui.appear
import com.yashraj.glidr.ui.theme.Glidr
import com.yashraj.glidr.ui.theme.MAX_CONTENT_WIDTH
import com.yashraj.glidr.ui.theme.Radius
import com.yashraj.glidr.ui.theme.Space
import kotlin.math.roundToInt

/** Layout picker and every option of the layout in use. */
@Composable
fun ControllerMenu(
    state: ControllerState,
    update: ((ControllerState) -> ControllerState) -> Unit,
    sensors: MotionSensors,
    haptics: GameHaptics,
    connected: Boolean,
    connectionText: String,
    onPickPc: () -> Unit,
    onCalibrate: () -> Unit,
    onRecentre: () -> Unit,
    onEdit: () -> Unit,
    onResume: () -> Unit,
    onExit: () -> Unit,
) {
    val c = Glidr.colors
    val profile = state.active
    var renaming by remember(profile.id) { mutableStateOf(false) }
    var deleting by remember(profile.id) { mutableStateOf(false) }
    fun edit(block: (ControllerProfile) -> ControllerProfile) = update { s -> s.replace(block(s.active)) }

    Box(Modifier.fillMaxSize().appear().background(Scrim).clickable(onClick = onResume), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier.widthIn(max = MAX_CONTENT_WIDTH).fillMaxWidth().fillMaxHeight()
                .background(c.s1).clickable(enabled = false) {}.verticalScroll(rememberScrollState()).padding(Space.lg),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Label(stringResource(R.string.controller), Modifier.weight(1f), color = c.text, style = Glidr.type.title)
                Chip(stringResource(R.string.pad_exit), onClick = onExit)
                Chip(stringResource(R.string.pad_resume), on = true, onClick = onResume)
            }
            Gap(Space.md)
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
                Label(connectionText, Modifier.weight(1f), color = if (connected) c.accentText else c.dim, style = Glidr.type.body)
                Chip(stringResource(R.string.choose_pc), onClick = onPickPc)
            }

            Heading(stringResource(R.string.pad_layouts))
            ChipRow {
                for (p in state.profiles) Chip(p.name, on = p.id == profile.id) { update { it.select(p.id) } }
            }
            Gap(Space.sm)
            ChipRow {
                val copyName = stringResource(R.string.pad_copy_name, profile.name)
                Chip(stringResource(R.string.pad_edit_layout), onClick = onEdit)
                Chip(stringResource(R.string.pad_copy)) {
                    update { it.duplicate("custom-${System.currentTimeMillis()}", copyName) }
                }
                if (profile.id !in ControllerPresets.ids) {
                    Chip(stringResource(R.string.pad_rename), on = renaming) { renaming = !renaming }
                    Chip(stringResource(if (deleting) R.string.pad_delete_confirm else R.string.pad_delete)) {
                        if (deleting) update { it.delete(profile.id) } else deleting = true
                    }
                }
                Chip(stringResource(R.string.pad_reset)) { update { it.reset(profile.id) } }
            }
            if (renaming) {
                Gap(Space.sm)
                NameField(profile.name) { name ->
                    if (name.isNotBlank()) edit { it.copy(name = name.trim()) }
                    renaming = false
                }
            }

            Heading(stringResource(R.string.pad_motion))
            if (!sensors.hasTilt) {
                Label(stringResource(R.string.pad_no_sensor), color = c.dim, style = Glidr.type.body)
            } else {
                Segmented(
                    listOf(stringResource(R.string.off), stringResource(R.string.pad_gyro_aim), stringResource(R.string.pad_gyro_steer)),
                    profile.gyro.ordinal,
                    { i -> edit { it.copy(gyro = GyroMode.entries[i]) } },
                )
                if (profile.gyro == GyroMode.Aim && !sensors.hasGyro) {
                    Gap(Space.sm)
                    Label(stringResource(R.string.pad_no_gyro), color = c.danger, style = Glidr.type.small)
                }
                if (profile.gyro != GyroMode.Off) {
                    Option(stringResource(R.string.pad_gyro_when)) {
                        Segmented(
                            listOf(
                                stringResource(R.string.pad_when_always), stringResource(R.string.pad_when_aim),
                                stringResource(R.string.pad_when_hold), stringResource(R.string.pad_when_toggle),
                            ),
                            profile.gyroWhen.ordinal,
                            { i -> edit { it.copy(gyroWhen = GyroWhen.entries[i]) } },
                        )
                        Label(stringResource(R.string.pad_gyro_when_sub), color = c.dim, style = Glidr.type.small)
                    }
                }
                if (profile.gyro == GyroMode.Aim) {
                    SliderOption(stringResource(R.string.pad_gyro_speed), "%.1f×".format(profile.gyroSensitivity), profile.gyroSensitivity, 0.5f..10f, 0.5f) { v ->
                        edit { it.copy(gyroSensitivity = v) }
                    }
                    SliderOption(stringResource(R.string.pad_gyro_vertical), "%.1f×".format(profile.gyroVertical), profile.gyroVertical, 0.2f..2f, 0.1f) { v ->
                        edit { it.copy(gyroVertical = v) }
                    }
                    Option(stringResource(R.string.pad_smoothing)) {
                        Segmented(
                            listOf(stringResource(R.string.off), stringResource(R.string.accel_low), stringResource(R.string.accel_high)),
                            profile.smoothing, { i -> edit { it.copy(smoothing = i) } },
                        )
                    }
                }
                if (profile.gyro == GyroMode.Steer) {
                    SliderOption(stringResource(R.string.pad_steer_angle), "${profile.steerAngle.roundToInt()}°", profile.steerAngle, 15f..90f, 5f) { v ->
                        edit { it.copy(steerAngle = v) }
                    }
                }
                if (profile.gyro != GyroMode.Off) {
                    Gap(Space.sm)
                    ChipRow {
                        if (profile.gyro == GyroMode.Aim) Chip(stringResource(R.string.pad_calibrate), onClick = onCalibrate)
                        if (profile.gyro == GyroMode.Steer) Chip(stringResource(R.string.pad_centre_wheel), onClick = onRecentre)
                    }
                    Label(
                        stringResource(if (profile.gyro == GyroMode.Aim) R.string.pad_calibrate_sub else R.string.pad_centre_wheel_sub),
                        color = c.dim, style = Glidr.type.small,
                    )
                }
            }

            Heading(stringResource(R.string.pad_aim))
            Segmented(
                listOf(stringResource(R.string.pad_aim_stick), stringResource(R.string.pad_aim_mouse)),
                if (profile.aimMouse) 1 else 0, { i -> edit { it.copy(aimMouse = i == 1) } },
            )
            Label(stringResource(R.string.pad_aim_sub), color = c.dim, style = Glidr.type.small)
            SliderOption(stringResource(R.string.pad_swipe_speed), "%.1f×".format(profile.lookSensitivity), profile.lookSensitivity, 0.3f..4f, 0.1f) { v ->
                edit { it.copy(lookSensitivity = v) }
            }
            SwitchRow(stringResource(R.string.pad_invert_x), stringResource(R.string.pad_invert_sub), profile.invertX) { v -> edit { it.copy(invertX = v) } }
            SwitchRow(stringResource(R.string.pad_invert_y), stringResource(R.string.pad_invert_sub), profile.invertY) { v -> edit { it.copy(invertY = v) } }

            Heading(stringResource(R.string.pad_sticks))
            SliderOption(stringResource(R.string.pad_deadzone), percent(profile.deadzone), profile.deadzone, 0f..0.4f, 0.02f) { v ->
                edit { it.copy(deadzone = v) }
            }
            SliderOption(stringResource(R.string.pad_anti_deadzone), percent(profile.antiDeadzone), profile.antiDeadzone, 0f..0.4f, 0.02f) { v ->
                edit { it.copy(antiDeadzone = v) }
            }
            Option(stringResource(R.string.pad_curve)) {
                Segmented(
                    listOf(stringResource(R.string.pad_curve_linear), stringResource(R.string.pad_curve_precise), stringResource(R.string.pad_curve_quick)),
                    profile.curve.ordinal, { i -> edit { it.copy(curve = StickCurve.entries[i]) } },
                )
            }
            SwitchRow(stringResource(R.string.pad_sprint), stringResource(R.string.pad_sprint_sub), profile.sprintOnPush) { v -> edit { it.copy(sprintOnPush = v) } }

            Heading(stringResource(R.string.pad_feel))
            Segmented(
                listOf(stringResource(R.string.off), stringResource(R.string.pad_haptic_light), stringResource(R.string.accel_med), stringResource(R.string.pad_haptic_strong)),
                profile.haptics,
                { i ->
                    edit { it.copy(haptics = i) }
                    haptics.play(Feel.Press, i)
                },
            )
            SwitchRow(stringResource(R.string.pad_release_tick), stringResource(R.string.pad_release_tick_sub), profile.releaseTick) { v -> edit { it.copy(releaseTick = v) } }
            SliderOption(stringResource(R.string.pad_opacity), percent(profile.opacity), profile.opacity, 0.2f..1f, 0.05f) { v ->
                edit { it.copy(opacity = v) }
            }
            Option(stringResource(R.string.pad_volume_keys)) {
                Segmented(
                    listOf(stringResource(R.string.off), "LB / RB", "LT / RT"),
                    profile.volumeKeys.ordinal, { i -> edit { it.copy(volumeKeys = VolumeKeys.entries[i]) } },
                )
                Label(stringResource(R.string.pad_volume_keys_sub), color = c.dim, style = Glidr.type.small)
            }

            Heading(stringResource(R.string.pad_setup_title))
            Label(stringResource(R.string.pad_setup_pair), color = c.text, style = Glidr.type.small)
            Gap(Space.sm)
            Label(stringResource(R.string.pad_setup_check), color = c.dim, style = Glidr.type.small)
            Gap(Space.sm)
            Label(stringResource(R.string.pad_setup_steam), color = c.dim, style = Glidr.type.small)
            Gap(Space.sm)
            Label(stringResource(R.string.pad_no_rumble), color = c.dim, style = Glidr.type.small)
        }
    }
}

private fun percent(v: Float) = "${(v * 100).roundToInt()}%"

@Composable
private fun Heading(text: String) {
    Gap(Space.xl)
    Label(text, color = Glidr.colors.dim)
    Gap(Space.md)
}

@Composable
private fun Option(title: String, content: @Composable () -> Unit) {
    Gap(Space.lg)
    Label(title, color = Glidr.colors.text, style = Glidr.type.body)
    Gap(Space.md)
    content()
}

@Composable
private fun SliderOption(
    title: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>, step: Float, onChange: (Float) -> Unit,
) {
    val c = Glidr.colors
    Gap(Space.md)
    Row {
        Label(title, Modifier.weight(1f), color = c.text, style = Glidr.type.body)
        Label(value, color = c.dim, style = Glidr.type.mono)
    }
    Slider(current, range, onChange, title, step = step)
}

@Composable
internal fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.sm)) { content() }
}

/** A pill button, accent filled while [on]. */
@Composable
internal fun Chip(text: String, modifier: Modifier = Modifier, on: Boolean = false, description: String? = null, onClick: () -> Unit) {
    val c = Glidr.colors
    PressBox(
        onClick, modifier.height(48.dp).semantics { selected = on }, description, RoundedCornerShape(Radius.chip),
        background = if (on) c.accent else c.s2, border = !on,
    ) { Label(text, Modifier.padding(horizontal = Space.lg), color = if (on) c.ink else c.text, maxLines = 1) }
}

@Composable
private fun NameField(initial: String, onDone: (String) -> Unit) {
    val c = Glidr.colors
    var text by remember { mutableStateOf(initial) }
    val label = stringResource(R.string.pad_name_field)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            text, { text = it.take(32) },
            Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(Radius.chip)).background(c.s2)
                .border(1.dp, c.line, RoundedCornerShape(Radius.chip)).padding(horizontal = Space.lg)
                .semantics { contentDescription = label },
            textStyle = Glidr.type.body.copy(color = c.text),
            singleLine = true,
            cursorBrush = SolidColor(c.accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onDone(text) }),
            decorationBox = { field -> Box(contentAlignment = Alignment.CenterStart) { field() } },
        )
        Chip(stringResource(R.string.pad_save)) { onDone(text) }
    }
}
