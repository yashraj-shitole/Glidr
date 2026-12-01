package com.yashraj.glidr.data

/** What a control sends. [bit] is its gamepad button (bit 0 = button 1), or -1 for outputs that are not buttons. */
enum class Output(val label: String, val bit: Int) {
    A("A", 0), B("B", 1), X("X", 2), Y("Y", 3),
    LB("LB", 4), RB("RB", 5),
    BACK("View", 6), START("Menu", 7),
    L3("L3", 8), R3("R3", 9),
    GUIDE("Home", 10),
    M1("M1", 11), M2("M2", 12), M3("M3", 13), M4("M4", 14),
    LT("LT", -1), RT("RT", -1),
    LMB("LMB", -1), RMB("RMB", -1), MMB("MMB", -1),
    GYRO("Gyro", -1),
}

enum class ControlKind {
    /** Digital button. With output LT or RT it pulls that trigger fully. */
    Button,

    /** Analog trigger or pedal: slide up for more. Output LT or RT. */
    Trigger,
    LeftStick, RightStick, Dpad,

    /** An invisible-until-touched area where swiping aims, like a trackpad. */
    Look,
}

enum class ButtonMode { Hold, Toggle, Turbo }

/**
 * One on-screen control. [x], [y] are the centre as fractions of the play area; [size] is its width in dp (before the
 * small-screen scale) and [aspect] its height divided by width. [floating] sticks re-centre under the thumb;
 * [aims] buttons also aim while the finger drags (fire and keep looking).
 */
data class Control(
    val kind: ControlKind,
    val output: Output,
    val x: Float,
    val y: Float,
    val size: Float,
    val aspect: Float = 1f,
    val mode: ButtonMode = ButtonMode.Hold,
    val floating: Boolean = false,
    val aims: Boolean = false,
    val caption: String = "",
)

enum class GyroMode { Off, Aim, Steer }
enum class GyroWhen { Always, WhileAiming, WhileButton, Toggle }
enum class StickCurve { Linear, Precise, Quick }
enum class VolumeKeys { Off, Bumpers, Triggers }

data class ControllerProfile(
    val id: String,
    val name: String,
    /** Which built-in layout this started from, so Reset knows what to go back to. */
    val preset: String,
    val controls: List<Control>,
    val opacity: Float = 0.85f,
    val haptics: Int = 2, // 0 off, 1 light, 2 medium, 3 strong
    val releaseTick: Boolean = true,
    val deadzone: Float = 0.06f,
    /** Added to any stick movement so it clears the game's own dead zone. */
    val antiDeadzone: Float = 0.12f,
    val curve: StickCurve = StickCurve.Linear,
    /** Pushing the left stick past its ring also presses L3 (sprint in most games). */
    val sprintOnPush: Boolean = false,
    val gyro: GyroMode = GyroMode.Off,
    val gyroWhen: GyroWhen = GyroWhen.Always,
    /** Aim (gyro and swipe areas) moves the mouse instead of the right stick. */
    val aimMouse: Boolean = false,
    val gyroSensitivity: Float = 2.5f,
    /** Vertical gyro speed relative to horizontal. */
    val gyroVertical: Float = 1f,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    /** 0 off, 1 low, 2 high. */
    val smoothing: Int = 1,
    /** Degrees of tilt for full steering lock. */
    val steerAngle: Float = 35f,
    val lookSensitivity: Float = 1f,
    val volumeKeys: VolumeKeys = VolumeKeys.Off,
)

/** Built-in layouts, one per kind of game. Positions assume landscape. */
object ControllerPresets {
    const val STANDARD = "standard"
    const val SHOOTER = "shooter"
    const val RACING = "racing"
    const val FIGHTING = "fighting"
    const val PLATFORMER = "platformer"
    const val ACTION = "action"
    const val RETRO = "retro"

    val ids = listOf(STANDARD, SHOOTER, RACING, FIGHTING, PLATFORMER, ACTION, RETRO)

    private fun button(o: Output, x: Float, y: Float, size: Float, caption: String = "", aims: Boolean = false, aspect: Float = 1f) =
        Control(ControlKind.Button, o, x, y, size, aspect, aims = aims, caption = caption)

    private fun stick(kind: ControlKind, x: Float, y: Float, size: Float, floating: Boolean = false) =
        Control(kind, if (kind == ControlKind.LeftStick) Output.L3 else Output.R3, x, y, size, floating = floating)

    private fun dpad(x: Float, y: Float, size: Float) = Control(ControlKind.Dpad, Output.A, x, y, size)

    /** Bumpers, triggers and the three system buttons along the top, shared by most layouts. */
    private fun shoulders(triggers: Boolean = true, bumpers: Boolean = true) = buildList {
        if (triggers) {
            add(button(Output.LT, 0.07f, 0.11f, 76f, aspect = 0.62f))
            add(button(Output.RT, 0.93f, 0.11f, 76f, aspect = 0.62f))
        }
        if (bumpers) {
            add(button(Output.LB, 0.19f, 0.11f, 76f, aspect = 0.62f))
            add(button(Output.RB, 0.81f, 0.11f, 76f, aspect = 0.62f))
        }
    }

    private fun system(guide: Boolean = true) = buildList {
        add(button(Output.BACK, 0.40f, 0.10f, 48f))
        if (guide) add(button(Output.GUIDE, 0.50f, 0.10f, 48f))
        add(button(Output.START, 0.60f, 0.10f, 48f))
    }

    private fun face(cx: Float = 0.86f, cy: Float = 0.52f, size: Float = 58f, dx: Float = 0.072f, dy: Float = 0.165f) = listOf(
        button(Output.A, cx, cy + dy, size),
        button(Output.B, cx + dx, cy, size),
        button(Output.X, cx - dx, cy, size),
        button(Output.Y, cx, cy - dy, size),
    )

    fun create(preset: String): ControllerProfile = when (preset) {
        SHOOTER -> ControllerProfile(
            SHOOTER, "Shooter", SHOOTER,
            // The look area comes first so it is drawn underneath everything it overlaps.
            listOf(
                Control(ControlKind.Look, Output.R3, 0.70f, 0.56f, 340f, 0.68f),
                stick(ControlKind.LeftStick, 0.16f, 0.62f, 136f, floating = true),
                dpad(0.34f, 0.80f, 100f),
                button(Output.LB, 0.08f, 0.11f, 76f, "Grenade", aspect = 0.62f),
                button(Output.RT, 0.08f, 0.32f, 60f, "Fire"),
                button(Output.RB, 0.92f, 0.11f, 76f, aspect = 0.62f),
                button(Output.LT, 0.93f, 0.42f, 66f, "Aim", aims = true),
                button(Output.RT, 0.82f, 0.62f, 86f, "Fire", aims = true),
                button(Output.A, 0.93f, 0.68f, 64f, "Jump", aims = true),
                button(Output.B, 0.85f, 0.87f, 58f, "Crouch"),
                button(Output.X, 0.72f, 0.80f, 56f, "Reload"),
                button(Output.Y, 0.78f, 0.34f, 52f, "Swap"),
                button(Output.R3, 0.62f, 0.87f, 52f, "Melee"),
                button(Output.GYRO, 0.69f, 0.12f, 48f),
            ) + system(guide = false),
            gyro = GyroMode.Aim, gyroWhen = GyroWhen.WhileAiming, sprintOnPush = true,
        )
        RACING -> ControllerProfile(
            RACING, "Racing", RACING,
            listOf(
                Control(ControlKind.Trigger, Output.LT, 0.09f, 0.62f, 92f, 1.9f, caption = "Brake"),
                Control(ControlKind.Trigger, Output.RT, 0.90f, 0.60f, 92f, 2.1f, caption = "Gas"),
                stick(ControlKind.LeftStick, 0.26f, 0.58f, 108f),
                dpad(0.38f, 0.80f, 96f),
                button(Output.LB, 0.09f, 0.13f, 84f, "Gear -", aspect = 0.62f),
                button(Output.RB, 0.91f, 0.13f, 84f, "Gear +", aspect = 0.62f),
                button(Output.A, 0.75f, 0.80f, 72f, "Handbrake"),
                button(Output.B, 0.76f, 0.54f, 60f, "Nitro"),
                button(Output.X, 0.64f, 0.68f, 56f, "Rewind"),
                button(Output.Y, 0.65f, 0.40f, 52f, "Camera"),
            ) + system(),
            gyro = GyroMode.Steer, gyroWhen = GyroWhen.Always, antiDeadzone = 0.08f,
        )
        FIGHTING -> ControllerProfile(
            FIGHTING, "Fighting", FIGHTING,
            listOf(
                dpad(0.17f, 0.62f, 176f),
                button(Output.X, 0.68f, 0.52f, 66f),
                button(Output.Y, 0.79f, 0.45f, 66f),
                button(Output.RB, 0.90f, 0.47f, 66f),
                button(Output.A, 0.68f, 0.78f, 66f),
                button(Output.B, 0.79f, 0.71f, 66f),
                button(Output.RT, 0.90f, 0.73f, 66f),
                button(Output.LB, 0.19f, 0.11f, 76f, aspect = 0.62f),
                button(Output.LT, 0.07f, 0.11f, 76f, aspect = 0.62f),
            ) + system(),
            releaseTick = false,
        )
        PLATFORMER -> ControllerProfile(
            PLATFORMER, "Platformer", PLATFORMER,
            listOf(
                dpad(0.17f, 0.62f, 170f),
                button(Output.A, 0.86f, 0.74f, 86f, "Jump"),
                button(Output.X, 0.73f, 0.62f, 68f, "Action"),
                button(Output.B, 0.94f, 0.49f, 62f),
                button(Output.Y, 0.80f, 0.40f, 58f),
            ) + shoulders() + system(),
        )
        ACTION -> ControllerProfile(
            ACTION, "Action RPG", ACTION,
            listOf(
                stick(ControlKind.LeftStick, 0.15f, 0.54f, 128f, floating = true),
                dpad(0.30f, 0.81f, 100f),
                stick(ControlKind.RightStick, 0.66f, 0.70f, 108f, floating = true),
                button(Output.LT, 0.07f, 0.11f, 76f, "Skill", aspect = 0.62f),
                button(Output.LB, 0.19f, 0.11f, 76f, "Block", aspect = 0.62f),
                button(Output.L3, 0.28f, 0.34f, 48f),
                button(Output.RB, 0.89f, 0.60f, 72f, "Light"),
                button(Output.RT, 0.92f, 0.34f, 70f, "Heavy"),
                button(Output.B, 0.87f, 0.86f, 70f, "Dodge"),
                button(Output.A, 0.77f, 0.76f, 56f, "Use"),
                button(Output.X, 0.78f, 0.47f, 56f, "Item"),
                button(Output.Y, 0.81f, 0.18f, 52f),
                button(Output.R3, 0.68f, 0.40f, 52f, "Lock on"),
            ) + system(),
        )
        RETRO -> ControllerProfile(
            RETRO, "Retro", RETRO,
            listOf(
                dpad(0.18f, 0.58f, 180f),
                button(Output.B, 0.76f, 0.68f, 82f),
                button(Output.A, 0.89f, 0.54f, 82f),
                button(Output.BACK, 0.42f, 0.12f, 64f, aspect = 0.62f),
                button(Output.START, 0.58f, 0.12f, 64f, aspect = 0.62f),
            ),
        )
        else -> ControllerProfile(
            STANDARD, "Standard", STANDARD,
            listOf(
                stick(ControlKind.LeftStick, 0.14f, 0.50f, 128f),
                dpad(0.29f, 0.79f, 108f),
                stick(ControlKind.RightStick, 0.68f, 0.76f, 112f),
                button(Output.L3, 0.28f, 0.38f, 48f),
                button(Output.R3, 0.70f, 0.38f, 48f),
            ) + face() + shoulders() + system(),
        )
    }

    fun all(): List<ControllerProfile> = ids.map(::create)
}

/**
 * Plain-text form of the saved profiles: a `[profile]` header, `key=value` lines and one `c=` line per control.
 * Unknown keys and broken lines are skipped, so an older or newer file never stops the screen from opening.
 */
object ProfileCodec {
    fun encode(profiles: List<ControllerProfile>): String = buildString {
        for (p in profiles) {
            appendLine("[profile]")
            appendLine("id=${clean(p.id)}")
            appendLine("name=${clean(p.name)}")
            appendLine("preset=${clean(p.preset)}")
            appendLine("opacity=${p.opacity}")
            appendLine("haptics=${p.haptics}")
            appendLine("releaseTick=${p.releaseTick}")
            appendLine("deadzone=${p.deadzone}")
            appendLine("antiDeadzone=${p.antiDeadzone}")
            appendLine("curve=${p.curve.name}")
            appendLine("sprint=${p.sprintOnPush}")
            appendLine("gyro=${p.gyro.name}")
            appendLine("gyroWhen=${p.gyroWhen.name}")
            appendLine("aimMouse=${p.aimMouse}")
            appendLine("gyroSens=${p.gyroSensitivity}")
            appendLine("gyroVertical=${p.gyroVertical}")
            appendLine("invertX=${p.invertX}")
            appendLine("invertY=${p.invertY}")
            appendLine("smoothing=${p.smoothing}")
            appendLine("steerAngle=${p.steerAngle}")
            appendLine("lookSens=${p.lookSensitivity}")
            appendLine("volumeKeys=${p.volumeKeys.name}")
            for (c in p.controls) {
                appendLine("c=${c.kind.name},${c.output.name},${c.x},${c.y},${c.size},${c.aspect},${c.mode.name},${c.floating},${c.aims},${clean(c.caption)}")
            }
        }
    }

    private fun clean(s: String) = s.replace('\n', ' ').replace('\r', ' ')

    fun decode(text: String): List<ControllerProfile> {
        val out = ArrayList<ControllerProfile>()
        var values = HashMap<String, String>()
        var controls = ArrayList<Control>()
        var open = false
        fun finish() {
            if (open) build(values, controls)?.let(out::add)
            values = HashMap()
            controls = ArrayList()
        }
        for (line in text.lineSequence()) {
            if (line == "[profile]") {
                finish()
                open = true
                continue
            }
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq)
            val value = line.substring(eq + 1)
            if (key == "c") control(value)?.let(controls::add) else values[key] = value
        }
        finish()
        return out.distinctBy { it.id }
    }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: fallback

    private fun number(s: String?, fallback: Float, min: Float, max: Float): Float =
        s?.toFloatOrNull()?.takeIf { !it.isNaN() }?.coerceIn(min, max) ?: fallback

    private fun control(line: String): Control? {
        val f = line.split(',', limit = 10)
        if (f.size < 10) return null
        val kind = enumValues<ControlKind>().firstOrNull { it.name == f[0] } ?: return null
        val output = enumValues<Output>().firstOrNull { it.name == f[1] } ?: return null
        val x = f[2].toFloatOrNull() ?: return null
        val y = f[3].toFloatOrNull() ?: return null
        if (x.isNaN() || y.isNaN()) return null
        return Control(
            kind, output, x.coerceIn(0f, 1f), y.coerceIn(0f, 1f),
            number(f[4], 60f, 32f, 480f), number(f[5], 1f, 0.3f, 3f),
            enumOr(f[6], ButtonMode.Hold), f[7].toBoolean(), f[8].toBoolean(), f[9],
        )
    }

    private fun build(v: Map<String, String>, controls: List<Control>): ControllerProfile? {
        val id = v["id"]?.takeIf { it.isNotBlank() } ?: return null
        val d = ControllerProfile(id, "", "", emptyList())
        return ControllerProfile(
            id = id,
            name = v["name"]?.takeIf { it.isNotBlank() } ?: id,
            preset = v["preset"] ?: ControllerPresets.STANDARD,
            controls = controls,
            opacity = number(v["opacity"], d.opacity, 0.2f, 1f),
            haptics = v["haptics"]?.toIntOrNull()?.coerceIn(0, 3) ?: d.haptics,
            releaseTick = v["releaseTick"]?.toBoolean() ?: d.releaseTick,
            deadzone = number(v["deadzone"], d.deadzone, 0f, 0.4f),
            antiDeadzone = number(v["antiDeadzone"], d.antiDeadzone, 0f, 0.4f),
            curve = enumOr(v["curve"], d.curve),
            sprintOnPush = v["sprint"]?.toBoolean() ?: d.sprintOnPush,
            gyro = enumOr(v["gyro"], d.gyro),
            gyroWhen = enumOr(v["gyroWhen"], d.gyroWhen),
            aimMouse = v["aimMouse"]?.toBoolean() ?: d.aimMouse,
            gyroSensitivity = number(v["gyroSens"], d.gyroSensitivity, 0.5f, 10f),
            gyroVertical = number(v["gyroVertical"], d.gyroVertical, 0.2f, 2f),
            invertX = v["invertX"]?.toBoolean() ?: d.invertX,
            invertY = v["invertY"]?.toBoolean() ?: d.invertY,
            smoothing = v["smoothing"]?.toIntOrNull()?.coerceIn(0, 2) ?: d.smoothing,
            steerAngle = number(v["steerAngle"], d.steerAngle, 15f, 90f),
            lookSensitivity = number(v["lookSens"], d.lookSensitivity, 0.3f, 4f),
            volumeKeys = enumOr(v["volumeKeys"], d.volumeKeys),
        )
    }
}
