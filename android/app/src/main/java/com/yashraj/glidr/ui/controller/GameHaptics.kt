package com.yashraj.glidr.ui.controller

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.yashraj.glidr.input.Feel

/**
 * Touch feedback for the controller: a crisp click on press, a soft tick on release, light notches for stick rims,
 * D-pads and pedals, a thud for stick clicks and triggers. Effects are built once and reused so a press costs
 * nothing; composition primitives are used where the phone has them, predefined effects otherwise.
 */
class GameHaptics(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
    private val cache = arrayOfNulls<VibrationEffect>(Feel.entries.size * LEVELS)
    private var lastAt = 0L

    /** [level] 0 off, 1 light, 2 medium, 3 strong. */
    fun play(feel: Feel, level: Int) {
        val v = vibrator ?: return
        if (level <= 0 || !v.hasVibrator()) return
        val now = SystemClock.uptimeMillis()
        // Light notches never interrupt each other or a click that has only just started.
        if ((feel == Feel.Detent || feel == Feel.Release) && now - lastAt < MIN_GAP_MS) return
        lastAt = now
        val slot = feel.ordinal * LEVELS + (level.coerceAtMost(LEVELS) - 1)
        val effect = cache[slot] ?: build(v, feel, level).also { cache[slot] = it }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
        } else {
            v.vibrate(effect)
        }
    }

    private fun build(v: Vibrator, feel: Feel, level: Int): VibrationEffect {
        // Steps at least 1.4x apart so the three settings are easy to tell apart.
        val scale = when (level) {
            1 -> 0.5f
            2 -> 0.7f
            else -> 1f
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val s = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val click = VibrationEffect.Composition.PRIMITIVE_CLICK
            val tick = VibrationEffect.Composition.PRIMITIVE_TICK
            val (primitive, weight) = when (feel) {
                Feel.Press -> click to 1f
                Feel.Release -> (if (s) VibrationEffect.Composition.PRIMITIVE_LOW_TICK else tick) to 0.7f
                Feel.Detent -> tick to 0.6f
                Feel.Heavy -> (if (s) VibrationEffect.Composition.PRIMITIVE_THUD else click) to 1f
                Feel.Latch -> VibrationEffect.Composition.PRIMITIVE_QUICK_RISE to 1f
            }
            if (v.areAllPrimitivesSupported(primitive)) {
                return VibrationEffect.startComposition().addPrimitive(primitive, scale * weight).compose()
            }
        }
        val light = level == 1
        return VibrationEffect.createPredefined(
            when (feel) {
                Feel.Press -> if (light) VibrationEffect.EFFECT_TICK else VibrationEffect.EFFECT_CLICK
                Feel.Release, Feel.Detent -> VibrationEffect.EFFECT_TICK
                Feel.Heavy -> if (light) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_HEAVY_CLICK
                Feel.Latch -> VibrationEffect.EFFECT_DOUBLE_CLICK
            },
        )
    }

    private companion object {
        const val LEVELS = 3
        const val MIN_GAP_MS = 35L
    }
}
