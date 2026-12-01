package com.yashraj.glidr.ui.controller

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.yashraj.glidr.R
import com.yashraj.glidr.data.ButtonMode
import com.yashraj.glidr.data.Control
import com.yashraj.glidr.data.ControlKind
import com.yashraj.glidr.hid.HidReports
import com.yashraj.glidr.input.Placed
import com.yashraj.glidr.input.TouchRouter
import com.yashraj.glidr.ui.Label
import com.yashraj.glidr.ui.theme.Glidr
import com.yashraj.glidr.ui.theme.GlidrColors
import com.yashraj.glidr.ui.theme.Radius
import kotlin.math.roundToInt

/** What TalkBack, and the UI tests, call a control. */
@Composable
fun controlName(c: Control): String {
    val base = when (c.kind) {
        ControlKind.Button -> c.output.label
        ControlKind.Trigger -> stringResource(R.string.pad_pedal, c.output.label)
        ControlKind.LeftStick -> stringResource(R.string.pad_left_stick)
        ControlKind.RightStick -> stringResource(R.string.pad_right_stick)
        ControlKind.Dpad -> stringResource(R.string.pad_dpad)
        ControlKind.Look -> stringResource(R.string.pad_swipe_area)
    }
    return if (c.caption.isEmpty()) base else "$base, ${c.caption}"
}

/**
 * One control, drawn. It takes no touches itself: the surface's router owns every finger. [frame] is read while
 * drawing so a moving stick redraws without recomposing.
 */
@Composable
fun ControlView(
    index: Int,
    placed: Placed,
    pressed: Boolean,
    router: TouchRouter?,
    frame: () -> Int,
    opacity: Float,
    selected: Boolean = false,
) {
    val c = Glidr.colors
    val control = placed.control
    val name = controlName(control)
    val d = LocalDensity.current
    val width = with(d) { (placed.halfW * 2).toDp() }
    val height = with(d) { (placed.halfH * 2).toDp() }
    val knob = FloatArray(4)
    Box(
        Modifier
            .offset { IntOffset((placed.cx - placed.halfW).roundToInt(), (placed.cy - placed.halfH).roundToInt()) }
            .requiredSize(width, height)
            .clearAndSetSemantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.requiredSize(width, height)) {
            frame()
            val stroke = Stroke((if (selected) 3.dp else 1.5.dp).toPx())
            val edge = if (selected) c.accent else c.text.copy(alpha = 0.22f * opacity)
            val fill = if (pressed) c.accent.copy(alpha = opacity) else c.s3.copy(alpha = 0.75f * opacity)
            when (control.kind) {
                ControlKind.Button -> shape(placed, fill, edge, stroke)
                ControlKind.Trigger -> {
                    val r = CornerRadius(Radius.control.toPx())
                    drawRoundRect(c.s3.copy(alpha = 0.6f * opacity), cornerRadius = r)
                    val level = router?.valueAt(index) ?: 0f
                    if (level > 0f) {
                        val h = size.height * (0.1f + 0.75f * level)
                        drawRoundRect(c.accent.copy(alpha = opacity), Offset(0f, size.height - h), Size(size.width, h), r)
                    }
                    drawRoundRect(edge, cornerRadius = r, style = stroke)
                }
                ControlKind.LeftStick, ControlKind.RightStick -> {
                    var dx = 0f
                    var dy = 0f
                    var base = center
                    if (router != null) {
                        router.knob(index, knob)
                        dx = knob[0]
                        dy = knob[1]
                        // A floating stick's base sits where the thumb landed, which may be outside this box.
                        base = Offset(knob[2] - placed.cx + center.x, knob[3] - placed.cy + center.y)
                    }
                    val radius = size.minDimension / 2
                    drawCircle(c.s2.copy(alpha = 0.7f * opacity), radius, base)
                    drawCircle(edge, radius, base, style = stroke)
                    drawCircle(
                        if (pressed) c.accent.copy(alpha = opacity) else c.text.copy(alpha = 0.35f * opacity),
                        radius * 0.46f, base + Offset(dx, dy),
                    )
                }
                ControlKind.Dpad -> dpad(c, router?.dpadAt(index) ?: 0, edge, stroke, opacity)
                ControlKind.Look -> {
                    val r = CornerRadius(Radius.pad.toPx())
                    drawRoundRect(c.text.copy(alpha = if (pressed) 0.06f else 0.025f), cornerRadius = r)
                    if (selected) drawRoundRect(c.accent, cornerRadius = r, style = stroke)
                }
            }
        }
        val ink = if (pressed && control.kind == ControlKind.Button) c.ink else c.text.copy(alpha = opacity.coerceAtLeast(0.5f))
        when (control.kind) {
            ControlKind.Button, ControlKind.Trigger -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val big = placed.halfH * 2 >= with(d) { 56.dp.toPx() } && control.output.label.length <= 2
                Label(control.output.label, color = ink, style = if (big) Glidr.type.heading else Glidr.type.label, maxLines = 1)
                val tag = when (control.mode) {
                    ButtonMode.Hold -> control.caption
                    ButtonMode.Toggle -> stringResource(R.string.pad_mode_toggle)
                    ButtonMode.Turbo -> stringResource(R.string.pad_mode_turbo)
                }
                if (tag.isNotEmpty()) Label(tag, color = ink, style = Glidr.type.small, maxLines = 1)
            }
            ControlKind.Look -> if (!pressed) Label(stringResource(R.string.pad_swipe_area), color = c.dim.copy(alpha = 0.6f * opacity), style = Glidr.type.small)
            else -> Unit
        }
    }
}

private fun DrawScope.shape(p: Placed, fill: androidx.compose.ui.graphics.Color, edge: androidx.compose.ui.graphics.Color, stroke: Stroke) {
    if (p.round) {
        drawCircle(fill)
        drawCircle(edge, style = stroke)
    } else {
        val r = CornerRadius(Radius.chip.toPx())
        drawRoundRect(fill, cornerRadius = r)
        drawRoundRect(edge, cornerRadius = r, style = stroke)
    }
}

/** A plus-shaped pad; the arms being pressed light up. */
private fun DrawScope.dpad(c: GlidrColors, dir: Int, edge: androidx.compose.ui.graphics.Color, stroke: Stroke, opacity: Float) {
    val s = size.minDimension
    val a = s * 0.33f // arm width
    val lo = (s - a) / 2
    val hi = lo + a
    val cross = Path().apply {
        moveTo(lo, 0f); lineTo(hi, 0f); lineTo(hi, lo); lineTo(s, lo); lineTo(s, hi); lineTo(hi, hi)
        lineTo(hi, s); lineTo(lo, s); lineTo(lo, hi); lineTo(0f, hi); lineTo(0f, lo); lineTo(lo, lo); close()
    }
    drawPath(cross, c.s3.copy(alpha = 0.75f * opacity))
    val on = c.accent.copy(alpha = opacity)
    if (dir and HidReports.DPAD_UP != 0) drawRect(on, Offset(lo, 0f), Size(a, lo))
    if (dir and HidReports.DPAD_DOWN != 0) drawRect(on, Offset(lo, hi), Size(a, lo))
    if (dir and HidReports.DPAD_LEFT != 0) drawRect(on, Offset(0f, lo), Size(lo, a))
    if (dir and HidReports.DPAD_RIGHT != 0) drawRect(on, Offset(hi, lo), Size(lo, a))
    drawPath(cross, edge, style = stroke)
    // Arrow heads.
    val t = c.text.copy(alpha = 0.55f * opacity)
    val k = a * 0.18f
    val mid = s / 2
    for ((tip, left, right) in listOf(
        Triple(Offset(mid, k), Offset(mid - k, 2 * k), Offset(mid + k, 2 * k)),
        Triple(Offset(mid, s - k), Offset(mid - k, s - 2 * k), Offset(mid + k, s - 2 * k)),
        Triple(Offset(k, mid), Offset(2 * k, mid - k), Offset(2 * k, mid + k)),
        Triple(Offset(s - k, mid), Offset(s - 2 * k, mid - k), Offset(s - 2 * k, mid + k)),
    )) {
        drawPath(Path().apply { moveTo(tip.x, tip.y); lineTo(left.x, left.y); lineTo(right.x, right.y); close() }, t)
    }
}
