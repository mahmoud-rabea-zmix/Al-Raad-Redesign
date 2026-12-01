package com.alraad.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.alraad.ui.theme.AlRaadColors
import com.alraad.ui.theme.AlRaadShapes
import kotlinx.coroutines.delay

data class StreamOption(val id: String, val label: String, val quality: String, val isDrm: Boolean)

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
    onToggleFullscreen: () -> Unit
) {
    var controlsVisible by remember { mutableStateOf(true) }
    var showPicker by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(1f) }

    // Auto-hide controls after 3s
    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible && isPlaying) { delay(3000); controlsVisible = false }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black).clickable { controlsVisible = !controlsVisible }) {
        // Video surface goes here — existing Media3 PlayerView / Compose VideoView
        // DO NOT replace ExoPlayer logic, only overlay UI.

        // Top gradient + bar
        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut()) {
            Column {
                Box(modifier = Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent))))
                Row(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, null, tint = Color.White) }
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = { showPicker = true }) { Icon(Icons.Default.Tune, null, tint = Color.White) }
                }
            }
        }

        // Center controls
        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.Center)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                IconButton(onClick = { onSeekBy(-10_000) }, modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0x80000000))) {
                    Icon(Icons.Default.Replay10, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
                IconButton(onClick = onPlayPause, modifier = Modifier.size(64.dp).clip(CircleShape).background(AlRaadColors.Primary)) {
                    Icon(if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(36.dp))
                }
                IconButton(onClick = { onSeekBy(10_000) }, modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0x80000000))) {
                    Icon(Icons.Default.Forward10, null, tint = Color.White, modifier = Modifier.size(32.dp))
                }
            }
        }

        // Bottom controls
        AnimatedVisibility(visible = controlsVisible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(modifier = Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).padding(16.dp)) {
                // Seek bar — 4dp track, Gold thumb
                var sliderPos by remember(positionMs) { mutableStateOf(positionMs.toFloat()) }
                Slider(
                    value = sliderPos, onValueChange = { sliderPos = it },
                    onValueChangeFinished = { onSeekTo(sliderPos.toLong()) },
                    valueRange = 0f..(durationMs.coerceAtLeast(1).toFloat()),
                    colors = SliderDefaults.colors(thumbColor = AlRaadColors.AccentGold, activeTrackColor = AlRaadColors.Primary, inactiveTrackColor = Color(0xFF3A444F)),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatTime(sliderPos.toLong()), color = Color.White, style = MaterialTheme.typography.labelSmall)
                    Text(formatTime(durationMs), color = AlRaadColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(onClick = { speed = if (speed == 1f) 1.5f else 1f }, label = { Text("${speed}x") })
                    AssistChip(onClick = { showPicker = true }, label = { Text("Quality") }, leadingIcon = { Icon(Icons.Default.Tune, null, modifier = Modifier.size(16.dp)) })
                    AssistChip(onClick = onToggleFullscreen, label = { Text("Fullscreen") }, leadingIcon = { Icon(Icons.Default.Fullscreen, null, modifier = Modifier.size(16.dp)) })
                }
            }
        }

        if (showPicker) {
            ModalBottomSheet(onDismissRequest = { showPicker = false }, containerColor = AlRaadColors.Surface, shape = AlRaadShapes.Sheet) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Choose Stream", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(12.dp))
                    streams.forEach { s ->
                        ListItem(
                            headlineContent = { Text(s.label) },
                            supportingContent = { Text(s.quality + if (s.isDrm) " • DRM Protected" else "") },
                            trailingContent = { if (s.id == selectedStreamId) Icon(Icons.Default.Check, null, tint = AlRaadColors.Primary) },
                            modifier = Modifier.clip(AlRaadShapes.Card).clickable { onSelectStream(s); showPicker = false }
                        )
                    }
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    return String.format("%02d:%02d", total / 60, total % 60)
}
