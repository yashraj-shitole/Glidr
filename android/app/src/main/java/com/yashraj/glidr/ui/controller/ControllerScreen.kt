package com.yashraj.glidr.ui.controller

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangedIgnoreConsumed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.yashraj.glidr.R
import com.yashraj.glidr.data.ControllerProfile
import com.yashraj.glidr.data.ControllerState
import com.yashraj.glidr.data.GyroMode
import com.yashraj.glidr.data.GyroWhen
import com.yashraj.glidr.data.VolumeKeys
import com.yashraj.glidr.hid.GamepadEngine
import com.yashraj.glidr.input.ControllerSession
import com.yashraj.glidr.input.MotionSensors
import com.yashraj.glidr.input.TouchRouter
import com.yashraj.glidr.input.placeControls
import com.yashraj.glidr.ui.Label
import com.yashraj.glidr.ui.PressBox
import com.yashraj.glidr.ui.Scrim
import com.yashraj.glidr.ui.appear
import com.yashraj.glidr.ui.theme.Glidr
import com.yashraj.glidr.ui.theme.MAX_DIALOG_WIDTH
import com.yashraj.glidr.ui.theme.Radius
import com.yashraj.glidr.ui.theme.Space
import kotlinx.coroutines.delay

/** Receives the phone's volume keys while a profile uses them as extra buttons. */
fun interface VolumeKeySink {
    fun key(up: Boolean, down: Boolean)
}

private enum class Mode { Play, Menu, Edit }

/**
 * Controller mode: a full-screen, landscape gamepad. The PC sees a Bluetooth game controller; while this screen is
 * open, touches (and optionally the gyroscope) drive it.
 */
@Composable
fun ControllerScreen(
    state: ControllerState,
    update: ((ControllerState) -> ControllerState) -> Unit,
    gamepad: GamepadEngine,
    connected: Boolean,
    connectionText: String,
    onPickPc: () -> Unit,
    onExit: () -> Unit,
    setVolumeSink: (VolumeKeySink?) -> Unit = {},
    /** False while something is drawn over this screen and Back belongs to it. */
    backEnabled: Boolean = true,
) {
    val c = Glidr.colors
    val ctx = LocalContext.current
    val view = LocalView.current
    var mode by rememberSaveable { mutableStateOf(Mode.Play) }
    val profile = state.active
    val session = remember(gamepad) { ControllerSession(gamepad) }
    val sensors = remember { MotionSensors(ctx) }
    val haptics = remember { GameHaptics(ctx) }
    val playing = mode == Mode.Play && state.setupSeen

    // The sensors only drive the PC while the pad itself is up, not behind the menu.
    SideEffect { session.profile = profile.takeIf { playing } }

    DisposableEffect(gamepad) {
        gamepad.open()
        onDispose {
            session.profile = null
            gamepad.close()
        }
    }
    LaunchedEffect(playing) { if (!playing) gamepad.releaseAll() }

    // Landscape, no system bars, screen stays on. All of it is undone on the way out.
    DisposableEffect(Unit) {
        val activity = ctx.findActivity()
        val window = activity?.window
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars?.show(WindowInsetsCompat.Type.systemBars())
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // Sensors are off whenever the app is not in front or the profile does not use motion.
    val wantsMotion = profile.gyro != GyroMode.Off
    LifecycleResumeEffect(wantsMotion, session) {
        if (wantsMotion) {
            sensors.start({ view.display?.rotation ?: Surface.ROTATION_90 }, session::motion)
        }
        onPauseOrDispose {
            sensors.stop()
            gamepad.releaseAll()
        }
    }

    BackHandler(enabled = backEnabled) { mode = if (mode == Mode.Play) Mode.Menu else Mode.Play }

    Box(Modifier.fillMaxSize().background(c.bg)) {
        when (mode) {
            Mode.Edit -> ControllerEditor(profile, { next -> update { it.replace(next) } }, { mode = Mode.Menu })
            else -> {
                key(profile.id) { PlaySurface(profile, session, haptics, playing, setVolumeSink) }
                PlayBar(profile, connected, connectionText, onMenu = { mode = Mode.Menu }, Modifier.align(Alignment.BottomCenter))
                if (mode == Mode.Menu) {
                    ControllerMenu(
                        state, update, sensors, haptics, connected, connectionText, onPickPc,
                        onCalibrate = session::calibrate,
                        onRecentre = session::recentre,
                        onEdit = { mode = Mode.Edit },
                        onResume = { mode = Mode.Play },
                        onExit = onExit,
                    )
                }
            }
        }
        if (!state.setupSeen) SetupCard { update { it.copy(setupSeen = true) } }
    }
}

/** The controls and the one gesture detector behind all of them. */
@Composable
private fun PlaySurface(
    profile: ControllerProfile,
    session: ControllerSession,
    haptics: GameHaptics,
    active: Boolean,
    setVolumeSink: (VolumeKeySink?) -> Unit,
) {
    val density = LocalDensity.current.density
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val placed = remember(profile.controls, width, height, density) { placeControls(profile.controls, width, height, density) }
        val router = remember(profile, placed) { TouchRouter(profile, placed, density) { haptics.play(it, profile.haptics) } }
        var frame by remember(router) { mutableIntStateOf(0) }
        var timed by remember(router) { mutableStateOf(false) }
        val changed = remember(router) {
            {
                session.touched(router)
                timed = router.needsFrame
                frame++
            }
        }

        DisposableEffect(router) {
            onDispose {
                router.cancelAll()
                session.touched(router)
            }
        }
        LaunchedEffect(router, active) {
            if (!active) {
                router.cancelAll()
                changed()
            }
        }
        // Turbo buttons and swipe aim change with time, not only with touches.
        LaunchedEffect(router, timed) {
            while (timed) {
                delay(FRAME_MS)
                router.frame(SystemClock.uptimeMillis())
                changed()
            }
        }
        val usesVolume = active && profile.volumeKeys != VolumeKeys.Off
        DisposableEffect(router, usesVolume) {
            if (usesVolume) {
                setVolumeSink { up, down ->
                    router.volumeKey(up, down)
                    changed()
                }
            }
            onDispose { setVolumeSink(null) }
        }

        Box(
            Modifier.fillMaxSize().systemGestureExclusion().pointerInput(router, active) {
                if (!active) return@pointerInput
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        for (change in event.changes) {
                            val id = change.id.value
                            val at = change.position
                            when {
                                change.changedToDownIgnoreConsumed() -> router.down(id, at.x, at.y, change.uptimeMillis)
                                change.changedToUpIgnoreConsumed() -> router.up(id, change.uptimeMillis)
                                change.pressed && change.positionChangedIgnoreConsumed() -> router.move(id, at.x, at.y, change.uptimeMillis)
                            }
                            change.consume()
                        }
                        changed()
                    }
                }
            },
        ) {
            placed.forEachIndexed { i, p ->
                val pressed by remember(router) { derivedStateOf { frame.let { router.isPressed(i) } } }
                ControlView(i, p, pressed, router, { frame }, profile.opacity)
            }
        }
    }
}

/** The one piece of chrome while playing: which layout, whether a PC is listening, and the way into the menu. */
@Composable
private fun PlayBar(profile: ControllerProfile, connected: Boolean, connectionText: String, onMenu: () -> Unit, modifier: Modifier = Modifier) {
    val c = Glidr.colors
    val label = if (connected) profile.name else connectionText
    val hint = when {
        profile.gyro == GyroMode.Off -> null
        profile.gyro == GyroMode.Steer -> stringResource(R.string.pad_tilt_on)
        profile.gyroWhen == GyroWhen.WhileAiming -> stringResource(R.string.pad_gyro_aiming)
        profile.gyroWhen == GyroWhen.WhileButton -> stringResource(R.string.pad_gyro_hold)
        profile.gyroWhen == GyroWhen.Toggle -> stringResource(R.string.pad_gyro_toggle)
        else -> stringResource(R.string.pad_gyro_on)
    }
    Column(modifier.padding(bottom = Space.sm), horizontalAlignment = Alignment.CenterHorizontally) {
        if (hint != null) Label(hint, color = c.dim, style = Glidr.type.small, maxLines = 1)
        PressBox(onMenu, Modifier.height(48.dp), stringResource(R.string.pad_menu), RoundedCornerShape(Radius.card)) {
            Row(
                Modifier.padding(horizontal = Space.lg), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm),
            ) {
                Box(Modifier.size(Space.sm).clip(CircleShape).background(if (connected) c.accent else c.danger))
                Label(label, Modifier.widthIn(max = 120.dp), maxLines = 1)
            }
        }
    }
}

/** Shown once: the PC cached the old description of the phone, so it has to be paired again. */
@Composable
private fun SetupCard(onDone: () -> Unit) {
    val c = Glidr.colors
    Box(Modifier.fillMaxSize().appear().background(Scrim).clickable(enabled = false) {}, contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(Space.lg).widthIn(max = MAX_DIALOG_WIDTH).fillMaxWidth().clip(RoundedCornerShape(Radius.sheet))
                .background(c.s1).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(Space.md),
        ) {
            Label(stringResource(R.string.pad_setup_title), color = c.text, style = Glidr.type.heading)
            Label(stringResource(R.string.pad_setup_pair), color = c.text, style = Glidr.type.body)
            Label(stringResource(R.string.pad_setup_check), color = c.dim, style = Glidr.type.body)
            Label(stringResource(R.string.pad_setup_steam), color = c.dim, style = Glidr.type.body)
            PressBox(onDone, Modifier.fillMaxWidth().height(52.dp), background = c.accent, border = false) {
                Label(stringResource(R.string.pad_setup_done), color = c.ink)
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private const val FRAME_MS = 16L
