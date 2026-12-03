@file:Suppress("TooManyFunctions")

package com.alraad.feature.player.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.provider.OpenableColumns
import android.view.View
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import androidx.media3.ui.TrackSelectionDialogBuilder
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.core.designsystem.theme.AlRaadShapes
import com.alraad.feature.player.impl.Media3PlayerController
import com.alraad.feature.player.impl.externalSubtitleTrack
import com.alraad.feature.player.impl.isActiveRequest
import com.alraad.feature.player.impl.switchSource

private val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private const val SEEK_STEP_MS = 10_000L

// Overlay fade: enter 250ms, exit 150ms (better-motion: exits run shorter than enters).
private const val CONTROLS_FADE_IN_MS = 250
private const val CONTROLS_FADE_OUT_MS = 150

/**
 * Double-tap seek target. Media3 reports C.TIME_UNSET for unknown duration, so the
 * upper clamp applies only when the duration is known; the lower bound always holds.
 */
internal fun seekTarget(
    positionMs: Long,
    deltaMs: Long,
    durationMs: Long,
): Long {
    val raw = positionMs + deltaMs
    return if (durationMs == C.TIME_UNSET) raw.coerceAtLeast(0L) else raw.coerceIn(0L, durationMs)
}

/**
 * RTL player screen (Issue #8, part B). Renders the controller's ExoPlayer via
 * Media3 PlayerView with its standard controls, adds double-tap seek (+-10s,
 * direction-aware under RTL) and a 0.5x-2x playback-speed menu. Releases the
 * player when the screen leaves composition.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    controller: Media3PlayerController,
    playbackRequest: PlaybackRequest,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val gestures = rememberPlayerGestureController()
    var speed by remember { mutableFloatStateOf(1.0f) }
    var fullscreen by remember { mutableStateOf(false) }
    // Compose-observable handle: currentPlayer() is a plain field, so the player
    // created (or replaced) by play() is captured into state here, which schedules
    // the recomposition that rebinds PlayerView in AndroidView.update.
    var player by remember { mutableStateOf<Player?>(null) }
    val playbackError by controller.playbackError.collectAsState()

    FullscreenOrientationEffect(fullscreen)
    PauseOnStopEffect(controller)
    var fillScreen by rememberFillScreenState()
    // The custom overlay follows the Media3 controller: visible and hidden together,
    // so the subtitle/quality rows never stay on screen alone.
    val controllerVisible = remember { mutableStateOf(true) }

    PlayRequestEffect(controller, playbackRequest) { player = it }

    Box(modifier = modifier.fillMaxSize().background(Color.Black)) {
        PlayerSurface(player = player, gestures = gestures, isRtl = isRtl, speed = speed, fillScreen = fillScreen) {
            controllerVisible.value = it
        }
        AnimatedVisibility(
            visible = controllerVisible.value,
            enter = fadeIn(animationSpec = tween(CONTROLS_FADE_IN_MS, easing = FastOutSlowInEasing)),
            exit = fadeOut(animationSpec = tween(CONTROLS_FADE_OUT_MS, easing = FastOutSlowInEasing)),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            PlayerOverlayContent(
                controller = controller,
                display =
                    DisplayControls(
                        fullscreen = fullscreen,
                        onToggleFullscreen = {
                            fullscreen = !fullscreen
                            gestures.setFullscreen(fullscreen)
                        },
                        fillScreen = fillScreen,
                        onToggleFill = { fillScreen = !fillScreen },
                    ),
                onEnterPip = { gestures.enterPictureInPicture() },
                player = player,
                subtitles = rememberSubtitleControls(controller, player),
                menus =
                    PlaybackMenus(
                        speed = speed,
                        onSelectSpeed = { option ->
                            speed = option
                            player?.setPlaybackSpeed(option)
                        },
                        sources = playbackRequest.sources,
                        selectedSourceIndex = playbackRequest.selectedSourceIndex,
                        onSelectSource = controller::switchSource,
                    ),
            )
        }
        playbackError?.let { PlaybackErrorOverlay(message = it, isRtl = isRtl) }
    }
}

/** Starts playback for the request; parks the player (pause + delayed release) when truly leaving. */
@Composable
private fun PlayRequestEffect(
    controller: Media3PlayerController,
    playbackRequest: PlaybackRequest,
    onPlayerChanged: (Player?) -> Unit,
) {
    DisposableEffect(playbackRequest) {
        controller.play(playbackRequest)
        onPlayerChanged(controller.currentPlayer())
        onDispose {
            // A source switch (T5) or external subtitle attach swaps the request while
            // the controller's own rebuild already preserved playback; releasing here
            // would destroy that fresh player. When truly leaving, keep the player
            // alive for a window so coming back resumes instead of rebuilding.
            if (controller.isActiveRequest(playbackRequest)) {
                controller.leavePlayer()
                onPlayerChanged(null)
            }
        }
    }
}

/** Top overlay: scrim plus the display/subtitle/quality rows, fading with the controller. */
@Composable
private fun PlayerOverlayContent(
    controller: Media3PlayerController,
    display: DisplayControls,
    onEnterPip: () -> Unit,
    player: Player?,
    subtitles: SubtitleControls,
    menus: PlaybackMenus,
) {
    Box(modifier = Modifier.fillMaxWidth()) {
        // Top scrim so the white controls stay readable over bright video.
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(Brush.verticalGradient(listOf(AlRaadColors.Scrim, Color.Transparent))),
        )
        Column(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            PlayerControlsRow(
                controller = controller,
                display = display,
                onEnterPip = onEnterPip,
                player = player,
                subtitles = subtitles,
                menus = menus,
            )
        }
    }
}

@Composable
private fun PlaybackErrorOverlay(
    message: String,
    isRtl: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().background(Color.Black).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = (if (isRtl) "تعذر تشغيل البث\n" else "Playback failed\n") + message,
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@Composable
private fun SpeedMenu(
    speed: Float,
    onSelect: (Float) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(
                text = "${speed}x",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
            )
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            containerColor = AlRaadColors.SurfaceElevated,
            shape = AlRaadShapes.Card,
        ) {
            SPEEDS.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${option}x") },
                    onClick = {
                        onSelect(option)
                        open = false
                    },
                    trailingIcon = {
                        if (option == speed) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = AlRaadColors.Primary)
                        }
                    },
                )
            }
        }
    }
}

private val QUALITY_OPTIONS = listOf<Int?>(null, 1080, 720, 480)

private data class DisplayControls(
    val fullscreen: Boolean,
    val onToggleFullscreen: () -> Unit,
    val fillScreen: Boolean,
    val onToggleFill: () -> Unit,
)

@Composable
private fun rememberSubtitleControls(
    controller: Media3PlayerController,
    player: Player?,
): SubtitleControls {
    val context = LocalContext.current
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            val displayName =
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
            externalSubtitleTrack(uri.toString(), displayName)?.let(controller::addExternalSubtitle)
        }
    return SubtitleControls(
        onSelect = {
            player?.let { current ->
                subtitleDialogBuilder(context, current).build().show()
            }
        },
        onPickFile = { picker.launch(arrayOf("*/*")) },
    )
}

/** Embedded-subtitle chooser builder. Offers an explicit "None" entry so subtitles can be turned off again. */
internal fun subtitleDialogBuilder(
    context: Context,
    player: Player,
) = TrackSelectionDialogBuilder(context, "الترجمة", player, C.TRACK_TYPE_TEXT)
    .setShowDisableOption(true)

/** Subtitle actions: embedded-track dialog and local subtitle file picker. */
private data class SubtitleControls(
    val onSelect: () -> Unit,
    val onPickFile: () -> Unit,
)

@Composable
private fun PlayerControlsRow(
    controller: Media3PlayerController,
    display: DisplayControls,
    onEnterPip: () -> Unit,
    player: Player?,
    subtitles: SubtitleControls,
    menus: PlaybackMenus,
) {
    var qualityMenuOpen by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlayerGlassPill {
            PlayerDisplayControlsRow(display, onEnterPip, menus)
        }
        PlayerGlassPill {
            PlayerSubtitleControlsRow(
                controller = controller,
                player = player,
                subtitles = subtitles,
                qualityMenuOpen = qualityMenuOpen,
                onQualityMenuOpenChange = { qualityMenuOpen = it },
                menus = menus,
            )
        }
    }
}

/** Floating glass pill: the overlay's control container (Surface 72% + hairline). */
@Composable
private fun PlayerGlassPill(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier =
            Modifier
                .background(AlRaadColors.Surface.copy(alpha = 0.72f), AlRaadShapes.Pill)
                .border(1.dp, AlRaadColors.Border, AlRaadShapes.Pill)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        content()
    }
}

/** Hairline divider between groups inside a pill. */
@Composable
private fun PlayerPillDivider() {
    Box(modifier = Modifier.width(1.dp).height(24.dp).background(AlRaadColors.Border))
}

@Composable
private fun PlayerDisplayControlsRow(
    display: DisplayControls,
    onEnterPip: () -> Unit,
    menus: PlaybackMenus,
) {
    IconButton(onClick = display.onToggleFullscreen) {
        Icon(
            if (display.fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
            contentDescription = if (display.fullscreen) "Exit fullscreen" else "Fullscreen",
            tint = if (display.fullscreen) AlRaadColors.Primary else Color.White,
        )
    }
    IconButton(onClick = onEnterPip) {
        Icon(Icons.Default.PictureInPictureAlt, contentDescription = "Picture in picture", tint = Color.White)
    }
    IconButton(onClick = display.onToggleFill) {
        Icon(
            if (display.fillScreen) Icons.Default.FitScreen else Icons.Default.AspectRatio,
            contentDescription = if (display.fillScreen) "Fit video inside screen" else "Fill screen",
            tint = if (display.fillScreen) AlRaadColors.Primary else Color.White,
        )
    }
    PlayerPillDivider()
    SpeedMenu(speed = menus.speed, onSelect = menus.onSelectSpeed)
}

@Composable
private fun PlayerSubtitleControlsRow(
    controller: Media3PlayerController,
    player: Player?,
    subtitles: SubtitleControls,
    qualityMenuOpen: Boolean,
    onQualityMenuOpenChange: (Boolean) -> Unit,
    menus: PlaybackMenus,
) {
    TextButton(onClick = subtitles.onSelect, enabled = player != null) {
        Text(
            "الترجمة",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
        )
    }
    TextButton(onClick = subtitles.onPickFile, enabled = player != null) {
        Text(
            "ملف ترجمة",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            softWrap = false,
        )
    }
    PlayerPillDivider()
    QualityMenuButton(controller, qualityMenuOpen, onQualityMenuOpenChange)
    SourceMenu(menus)
}

@Composable
private fun QualityMenuButton(
    controller: Media3PlayerController,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    var selectedQuality by remember { mutableStateOf<Int?>(null) }
    Box {
        TextButton(onClick = { onExpandedChange(true) }) {
            Text(
                "الجودة",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                softWrap = false,
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            containerColor = AlRaadColors.SurfaceElevated,
            shape = AlRaadShapes.Card,
        ) {
            QUALITY_OPTIONS.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option?.let { "${it}p" } ?: "Auto") },
                    onClick = {
                        onExpandedChange(false)
                        selectedQuality = option
                        controller.setQuality(option?.let { Media3PlayerController.QualityLimit(it) })
                    },
                    trailingIcon = {
                        if (option == selectedQuality) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = AlRaadColors.Primary)
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PlayerSurface(
    player: Player?,
    gestures: PlayerGestureController,
    isRtl: Boolean,
    speed: Float,
    fillScreen: Boolean,
    onControllerVisibilityChanged: (Boolean) -> Unit,
) {
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    KeepScreenOnWhilePlaying(player, playerView)
    AndroidView(
        modifier =
            Modifier
                .fillMaxSize()
                .pointerInput(isRtl) {
                    detectVerticalDragGestures { change, dragAmount ->
                        change.consume()
                        val up = -dragAmount / size.height.toFloat()
                        val volumeSide = if (isRtl) change.position.x < size.width / 2f else change.position.x >= size.width / 2f
                        if (volumeSide) gestures.adjustVolume(up) else gestures.adjustBrightness(up)
                    }
                }
                .pointerInput(isRtl) {
                    detectTapGestures(
                        onDoubleTap = { offset ->
                            val forward = if (isRtl) offset.x < size.width / 2f else offset.x >= size.width / 2f
                            val current = player ?: return@detectTapGestures
                            val delta = if (forward) SEEK_STEP_MS else -SEEK_STEP_MS
                            current.seekTo(seekTarget(current.currentPosition, delta, current.duration))
                        },
                    )
                },
        factory = { context ->
            PlayerView(context).apply {
                useController = true
                // Deterministic initial scale: Fit from the first layout, so the
                // first frames never render zoomed/cropped while dimensions settle.
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                this.player = player
                playerView = this
                setControllerVisibilityListener(
                    PlayerView.ControllerVisibilityListener { visibility ->
                        onControllerVisibilityChanged(visibility == View.VISIBLE)
                    },
                )
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            view.resizeMode =
                if (fillScreen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            styleTimeBar(view)
            player?.setPlaybackSpeed(speed)
        },
    )
}

/** AlRaad tint for the Media3 seek bar: Primary played, Gold scrubber. A missing bar is a no-op. */
private fun styleTimeBar(view: PlayerView) {
    view.findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
        setPlayedColor(AlRaadColors.Primary.toArgb())
        setScrubberColor(AlRaadColors.AccentGold.toArgb())
        setBufferedColor(AlRaadColors.Border.toArgb())
        setUnplayedColor(Color(0xFF3A444F).toArgb())
    }
}

/** True while the player is meant to be showing video: playing, or waiting for data to play. */
internal fun shouldKeepScreenOn(
    playWhenReady: Boolean,
    playbackState: Int,
): Boolean = playWhenReady && (playbackState == Player.STATE_READY || playbackState == Player.STATE_BUFFERING)

/** Keeps the screen awake only while video is playing; paused, ended or leaving the player clears it. */
@Composable
private fun KeepScreenOnWhilePlaying(
    player: Player?,
    view: PlayerView?,
) {
    DisposableEffect(player, view) {
        val listener =
            object : Player.Listener {
                override fun onEvents(
                    changed: Player,
                    events: Player.Events,
                ) {
                    view?.keepScreenOn = shouldKeepScreenOn(changed.playWhenReady, changed.playbackState)
                }
            }
        view?.keepScreenOn = player != null && shouldKeepScreenOn(player.playWhenReady, player.playbackState)
        player?.addListener(listener)
        onDispose {
            player?.removeListener(listener)
            view?.keepScreenOn = false
        }
    }
}

/** Pauses playback when the app is backgrounded so audio never keeps playing off-screen (owner directive item 3). Resume stays manual. */
@Composable
private fun PauseOnStopEffect(controller: Media3PlayerController) {
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) controller.pause()
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

/**
 * Display mode state: Fit keeps the whole frame inside the screen (default, prevents the
 * zoomed/cropped first frames); Fill fills the screen and may crop (owner items 1b/1c).
 */
@Composable
private fun rememberFillScreenState() = rememberSaveable { mutableStateOf(false) }

/** Fullscreen means real landscape rotation; leaving the screen restores the default orientation. */
@Composable
private fun FullscreenOrientationEffect(fullscreen: Boolean) {
    val activity = LocalContext.current as? Activity
    LaunchedEffect(fullscreen) {
        activity?.requestedOrientation =
            if (fullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
    }
    DisposableEffect(Unit) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }
}
