package com.alraad.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.core.designsystem.theme.AlRaadShapes
import java.util.Locale
import kotlinx.coroutines.delay

// Wiring slots: the real video surface (existing Media3 PlayerView) goes here;
// speed changes and playback errors are reported back to the caller.
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RedesignedPlayerScreen(
    title: String,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    streams: List<StreamOption>,
    selectedStreamId: String,
    onPlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSelectStream: (StreamOption) -> Unit,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    videoContent: @Composable () -> Unit = {},
    onSpeedChange: (Float) -> Unit = {},
    errorMessage: String? = null,
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var showPicker by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }

    PlayerControlsAutoHide(
        controlsVisible = controlsVisible,
        isPlaying = isPlaying,
        onAutoHide = { controlsVisible = false },
    )

    Box(modifier = Modifier.fillMaxSize().background(Color.Black).clickable { controlsVisible = !controlsVisible }) {
        // Video surface — existing Media3 PlayerView / Compose VideoView.
        // DO NOT replace ExoPlayer logic, only overlay UI.
        videoContent()
        PlayerErrorOverlay(errorMessage = errorMessage)

        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut()) {
            PlayerTopBar(title = title, onBack = onBack, onShowPicker = { showPicker = true })
        }

        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            PlayerCenterControls(isPlaying = isPlaying, onPlayPause = onPlayPause, onSeekBy = onSeekBy)
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            PlayerBottomControls(
                positionMs = positionMs,
                durationMs = durationMs,
                speed = speed,
                onSpeedChange = { next ->
                    speed = next
                    onSpeedChange(next)
                },
                onSeekTo = onSeekTo,
                onToggleFullscreen = onToggleFullscreen,
                onShowPicker = { showPicker = true },
            )
        }

        if (showPicker) {
            StreamPickerSheet(
                streams = streams,
                selectedStreamId = selectedStreamId,
                onSelectStream = onSelectStream,
                onDismiss = { showPicker = false },
            )
        }
    }
}

@Composable
private fun PlayerControlsAutoHide(
    controlsVisible: Boolean,
    isPlaying: Boolean,
    onAutoHide: () -> Unit,
) {
    // Auto-hide controls after 3s
    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible && isPlaying) {
            delay(3000)
            onAutoHide()
        }
    }
}

@Composable
private fun PlayerErrorOverlay(errorMessage: String?) {
    if (errorMessage != null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text(errorMessage, color = Color.White, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun PlayerTopBar(
    title: String,
    onBack: () -> Unit,
    onShowPicker: () -> Unit,
) {
    Column {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))),
        )
        Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
            Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onShowPicker) { Icon(Icons.Default.Tune, null, tint = Color.White) }
        }
    }
}

@Composable
private fun PlayerCenterControls(
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        IconButton(
            onClick = { onSeekBy(-10_000) },
            modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0x80000000)),
        ) {
            Icon(Icons.Default.Replay10, null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        IconButton(
            onClick = onPlayPause,
            modifier = Modifier.size(64.dp).clip(CircleShape).background(AlRaadColors.Primary),
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                null,
                tint = Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
        IconButton(
            onClick = { onSeekBy(10_000) },
            modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0x80000000)),
        ) {
            Icon(Icons.Default.Forward10, null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
    }
}

@Composable
private fun PlayerBottomControls(
    positionMs: Long,
    durationMs: Long,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    onShowPicker: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(16.dp),
    ) {
        // Seek bar — 4dp track, Gold thumb
        var sliderPos by remember(positionMs) { mutableStateOf(positionMs.toFloat()) }
        Slider(
            value = sliderPos,
            onValueChange = { sliderPos = it },
            onValueChangeFinished = { onSeekTo(sliderPos.toLong()) },
            valueRange = 0f..(durationMs.coerceAtLeast(1).toFloat()),
            colors =
                SliderDefaults.colors(
                    thumbColor = AlRaadColors.AccentGold,
                    activeTrackColor = AlRaadColors.Primary,
                    inactiveTrackColor = Color(0xFF3A444F),
                ),
            modifier = Modifier.fillMaxWidth(),
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(sliderPos.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall)
            Text(formatTime(durationMs), color = AlRaadColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(modifier = Modifier.height(8.dp))
        PlayerSpeedChips(
            speed = speed,
            onSpeedChange = onSpeedChange,
            onShowPicker = onShowPicker,
            onToggleFullscreen = onToggleFullscreen,
        )
    }
}

@Composable
private fun PlayerSpeedChips(
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    onShowPicker: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AssistChip(
            onClick = {
                val next = if (speed == 1f) 1.5f else 1f
                onSpeedChange(next)
            },
            label = { Text("${speed}x") },
        )
        AssistChip(
            onClick = onShowPicker,
            label = { Text("الجودة") },
            leadingIcon = { Icon(Icons.Default.Tune, null, modifier = Modifier.size(16.dp)) },
        )
        AssistChip(
            onClick = onToggleFullscreen,
            label = { Text("ملء الشاشة") },
            leadingIcon = { Icon(Icons.Default.Fullscreen, null, modifier = Modifier.size(16.dp)) },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StreamPickerSheet(
    streams: List<StreamOption>,
    selectedStreamId: String,
    onSelectStream: (StreamOption) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = AlRaadColors.Surface, shape = AlRaadShapes.Sheet) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("اختر البث", style = MaterialTheme.typography.titleLarge)
            Spacer(modifier = Modifier.height(12.dp))
            streams.forEach { s ->
                ListItem(
                    headlineContent = { Text(s.label) },
                    supportingContent = { Text(s.quality + if (s.isDrm) " • محمي بـ DRM" else "") },
                    trailingContent = {
                        if (s.id == selectedStreamId) {
                            Icon(Icons.Default.Check, null, tint = AlRaadColors.Primary)
                        }
                    },
                    modifier =
                        Modifier.clip(AlRaadShapes.Card).clickable {
                            onSelectStream(s)
                            onDismiss()
                        },
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    return String.format(Locale.US, "%02d:%02d", total / 60, total % 60)
}
