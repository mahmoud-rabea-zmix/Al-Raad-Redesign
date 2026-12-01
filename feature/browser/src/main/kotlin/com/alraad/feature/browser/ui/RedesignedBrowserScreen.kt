package com.alraad.feature.browser.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.core.designsystem.theme.AlRaadShapes

@Suppress("LongParameterList")
@Composable
fun RedesignedBrowserScreen(
    url: String,
    // 0..1
    progress: Float,
    canGoBack: Boolean,
    canGoForward: Boolean,
    sniffedCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onUrlSubmit: (String) -> Unit,
    onOpenSniffer: () -> Unit,
    onBookmark: () -> Unit = {},
    // existing WebView goes here, unchanged
    webViewContent: @Composable () -> Unit,
) {
    var urlText by remember(url) { mutableStateOf(url) }
    Column(modifier = Modifier.fillMaxSize().background(AlRaadColors.Background)) {
        // URL pill bar
        BrowserUrlBar(
            urlText = urlText,
            onUrlTextChange = { urlText = it },
            onUrlSubmit = onUrlSubmit,
            onBookmark = onBookmark,
        )
        // Progress — 3dp Primary
        if (progress < 1f) {
            LinearProgressIndicator(
                progress = progress,
                color = AlRaadColors.Primary,
                trackColor = AlRaadColors.Border,
                modifier = Modifier.fillMaxWidth().height(3.dp).testTag("page_loading"),
            )
        }
        // WebView — existing logic untouched
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { webViewContent() }

        // Bottom toolbar — new
        BrowserBottomToolbar(
            canGoBack = canGoBack,
            canGoForward = canGoForward,
            sniffedCount = sniffedCount,
            onBack = onBack,
            onForward = onForward,
            onReload = onReload,
            onOpenSniffer = onOpenSniffer,
        )
    }
}

@Composable
private fun BrowserUrlBar(
    urlText: String,
    onUrlTextChange: (String) -> Unit,
    onUrlSubmit: (String) -> Unit,
    onBookmark: () -> Unit,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(AlRaadShapes.Pill)
                    .background(AlRaadColors.SurfaceElevated)
                    .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            TextField(
                value = urlText,
                onValueChange = onUrlTextChange,
                singleLine = true,
                placeholder = { Text("ابحث أو أدخل الرابط") },
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                colors =
                    TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ),
                leadingIcon = { Icon(Icons.Default.Lock, null, tint = AlRaadColors.Success, modifier = Modifier.size(16.dp)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions =
                    KeyboardActions(onGo = {
                        keyboardController?.hide()
                        onUrlSubmit(urlText)
                    }),
            )
        }
        IconButton(onClick = { onUrlSubmit(urlText) }) { Icon(Icons.Default.ArrowForward, null, tint = AlRaadColors.Primary) }
        IconButton(onClick = onBookmark, modifier = Modifier.testTag("bookmark_action")) {
            Icon(Icons.Default.Star, "أضف إلى الإشارات", tint = AlRaadColors.AccentGold)
        }
    }
}

@Composable
private fun BrowserBottomToolbar(
    canGoBack: Boolean,
    canGoForward: Boolean,
    sniffedCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onOpenSniffer: () -> Unit,
) {
    Surface(color = AlRaadColors.Surface, tonalElevation = 8.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = canGoBack) { Icon(Icons.Default.ArrowBack, "رجوع") }
            IconButton(onClick = onForward, enabled = canGoForward) { Icon(Icons.Default.ArrowForward, "تقدّم") }
            IconButton(onClick = onReload) { Icon(Icons.Default.Refresh, "إعادة تحميل") }
            // Sniffer with Gold dot + count
            BadgedBox(badge = {
                if (sniffedCount > 0) {
                    Badge(containerColor = AlRaadColors.AccentGold, contentColor = Color.Black) {
                        Text("$sniffedCount")
                    }
                }
            }) {
                IconButton(onClick = onOpenSniffer) {
                    Icon(
                        Icons.Default.Radar,
                        "الملتقِط",
                        tint = if (sniffedCount > 0) AlRaadColors.AccentGold else LocalContentColor.current,
                    )
                }
            }
            IconButton(onClick = {}) { Icon(Icons.Default.MoreVert, "القائمة") }
        }
    }
}
