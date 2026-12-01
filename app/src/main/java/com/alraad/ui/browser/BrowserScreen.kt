package com.alraad.ui.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.alraad.ui.theme.AlRaadColors
import com.alraad.ui.theme.AlRaadShapes

@Composable
fun RedesignedBrowserScreen(
    url: String,
    progress: Float, // 0..1
    canGoBack: Boolean,
    canGoForward: Boolean,
    sniffedCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onUrlSubmit: (String) -> Unit,
    onOpenSniffer: () -> Unit,
    webViewContent: @Composable () -> Unit // existing WebView goes here, unchanged
) {
    var urlText by remember(url) { mutableStateOf(url) }
    Column(modifier = Modifier.fillMaxSize().background(AlRaadColors.Background)) {
        // URL pill bar
        Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(modifier = Modifier.weight(1f).height(48.dp).clip(AlRaadShapes.Pill).background(AlRaadColors.SurfaceElevated).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                TextField(value = urlText, onValueChange = { urlText = it }, singleLine = true, placeholder = { Text("Search or enter URL") },
                    colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                    leadingIcon = { Icon(Icons.Default.Lock, null, tint = AlRaadColors.Success, modifier = Modifier.size(16.dp)) })
            }
            IconButton(onClick = { onUrlSubmit(urlText) }) { Icon(Icons.Default.ArrowForward, null, tint = AlRaadColors.Primary) }
        }
        // Progress — 3dp Primary
        if (progress < 1f) {
            LinearProgressIndicator(progress = { progress }, color = AlRaadColors.Primary, trackColor = AlRaadColors.Border, modifier = Modifier.fillMaxWidth().height(3.dp))
        }
        // WebView — existing logic untouched
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { webViewContent() }

        // Bottom toolbar — new
        Surface(color = AlRaadColors.Surface, tonalElevation = 8.dp) {
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, enabled = canGoBack) { Icon(Icons.Default.ArrowBack, "Back") }
                IconButton(onClick = onForward, enabled = canGoForward) { Icon(Icons.Default.ArrowForward, "Forward") }
                IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, "Reload") }
                // Sniffer with Gold dot + count
                BadgedBox(badge = { if (sniffedCount > 0) Badge(containerColor = AlRaadColors.AccentGold, contentColor = Color.Black) { Text("$sniffedCount") } }) {
                    IconButton(onClick = onOpenSniffer) { Icon(Icons.Default.Radar, "Sniffer", tint = if (sniffedCount > 0) AlRaadColors.AccentGold else LocalContentColor.current) }
                }
                IconButton(onClick = {}) { Icon(Icons.Default.MoreVert, "Menu") }
            }
        }
    }
}
