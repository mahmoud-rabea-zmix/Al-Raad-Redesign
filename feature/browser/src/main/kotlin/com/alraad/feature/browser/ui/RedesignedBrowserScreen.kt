@file:Suppress("TooManyFunctions")

package com.alraad.feature.browser.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.core.designsystem.theme.AlRaadShapes

/** A tab with no real page yet: a blank URL or the WebView's initial about:blank. */
private fun isStartPage(url: String): Boolean = url.isBlank() || url == "about:blank"

/** Blank or about:blank never navigates: focus the field and show the keyboard instead. */
private fun submitUrlOrFocus(
    text: String,
    focusRequester: FocusRequester,
    keyboardController: SoftwareKeyboardController?,
    onUrlSubmit: (String) -> Unit,
) {
    val trimmed = text.trim()
    if (trimmed.isBlank() || trimmed == "about:blank") {
        focusRequester.requestFocus()
        keyboardController?.show()
    } else {
        keyboardController?.hide()
        onUrlSubmit(text)
    }
}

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
    val showStartPage = isStartPage(url)
    // The start page never shows the internal about:blank value in the address field.
    var urlText by remember(url) { mutableStateOf(if (showStartPage) "" else url) }
    Column(modifier = Modifier.fillMaxSize().background(AlRaadColors.Background)) {
        // URL pill bar
        BrowserUrlBar(
            urlText = urlText,
            onUrlTextChange = { urlText = it },
            onUrlSubmit = onUrlSubmit,
            onBookmark = onBookmark,
        )
        // Progress — 3dp Primary; hidden on the start page, where nothing loads.
        if (progress < 1f && !showStartPage) {
            LinearProgressIndicator(
                progress = progress,
                color = AlRaadColors.Primary,
                trackColor = AlRaadColors.Border,
                modifier = Modifier.fillMaxWidth().height(3.dp).testTag("page_loading"),
            )
        }
        // The WebView stays composed under the start page: removing it from
        // composition also removed the sniffer (WebViewClient + JS bridge), so
        // nothing was captured until the first real navigation. The start page
        // covers it with a full opaque background, so the look is unchanged.
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            webViewContent()
            if (showStartPage) {
                BrowserStartPage(onNavigate = onUrlSubmit)
            }
        }

        // Bottom toolbar — new
        BrowserBottomToolbar(
            url = url,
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
    val focusRequester = remember { FocusRequester() }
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
                        submitUrlOrFocus(urlText, focusRequester, keyboardController, onUrlSubmit)
                    }),
                modifier = Modifier.focusRequester(focusRequester),
            )
        }
        IconButton(onClick = { submitUrlOrFocus(urlText, focusRequester, keyboardController, onUrlSubmit) }) {
            Icon(Icons.Default.ArrowForward, null, tint = AlRaadColors.Primary)
        }
        IconButton(onClick = onBookmark, modifier = Modifier.testTag("bookmark_action")) {
            Icon(Icons.Default.Star, "أضف إلى الإشارات", tint = AlRaadColors.AccentGold)
        }
    }
}

/** Title, search field and shortcuts shown instead of the blank WebView. */
@Composable
private fun BrowserStartPage(onNavigate: (String) -> Unit) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .background(AlRaadColors.Background)
                .padding(horizontal = 24.dp)
                .testTag("browser_start_page"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "الرعد",
            style = MaterialTheme.typography.displayMedium,
            color = AlRaadColors.TextPrimary,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "ابحث عن فيديو أو أدخل رابط",
            style = MaterialTheme.typography.bodyLarge,
            color = AlRaadColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
        StartSearchField(
            onSubmit = onNavigate,
            modifier = Modifier.padding(top = 24.dp),
        )
        Text(
            text = "اختصارات سريعة",
            style = MaterialTheme.typography.titleMedium,
            color = AlRaadColors.TextSecondary,
            modifier = Modifier.padding(top = 32.dp),
        )
        StartShortcuts(
            onNavigate = onNavigate,
            modifier = Modifier.padding(top = 12.dp),
        )
    }
}

@Composable
private fun StartSearchField(
    onSubmit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    val keyboardController = LocalSoftwareKeyboardController.current
    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(AlRaadShapes.Pill)
                .background(AlRaadColors.SurfaceElevated)
                .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        TextField(
            value = query,
            onValueChange = { query = it },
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
            leadingIcon = {
                Icon(Icons.Default.Search, null, tint = AlRaadColors.TextSecondary, modifier = Modifier.size(20.dp))
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions =
                KeyboardActions(onSearch = {
                    if (query.trim().isNotBlank()) {
                        keyboardController?.hide()
                        onSubmit(query)
                    }
                }),
            modifier = Modifier.fillMaxWidth().testTag("start_search"),
        )
    }
}

private val START_SHORTCUTS =
    listOf(
        "جوجل" to "https://www.google.com",
        "يوتيوب" to "https://www.youtube.com",
        "فيسبوك" to "https://www.facebook.com",
        "ويكيبيديا" to "https://ar.wikipedia.org",
        "إكس" to "https://x.com",
    )

@Composable
private fun StartShortcuts(
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        START_SHORTCUTS.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, url) -> StartShortcut(label, url, onNavigate) }
            }
        }
    }
}

@Composable
private fun StartShortcut(
    label: String,
    url: String,
    onNavigate: (String) -> Unit,
) {
    Surface(
        onClick = { onNavigate(url) },
        color = AlRaadColors.SurfaceElevated,
        shape = AlRaadShapes.Chip,
    ) {
        Text(
            text = label,
            color = AlRaadColors.TextPrimary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
    }
}

@Composable
@Suppress("LongParameterList")
private fun BrowserBottomToolbar(
    url: String,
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
            BrowserOverflowMenu(url)
        }
    }
}

/** The three-dot menu: share or copy the current page link. */
@Composable
private fun BrowserOverflowMenu(url: String) {
    var menuExpanded by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Sharing and copying only make sense for a real page, not the start page.
    val canShare = url.isNotBlank() && url != "about:blank"
    Box {
        IconButton(onClick = { menuExpanded = true }) { Icon(Icons.Default.MoreVert, "القائمة") }
        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
            DropdownMenuItem(
                text = { Text("مشاركة الرابط") },
                onClick = {
                    menuExpanded = false
                    sharePageUrl(context, url)
                },
                enabled = canShare,
            )
            DropdownMenuItem(
                text = { Text("نسخ الرابط") },
                onClick = {
                    menuExpanded = false
                    copyPageUrl(context, url)
                },
                enabled = canShare,
            )
        }
    }
}

private fun sharePageUrl(
    context: Context,
    url: String,
) {
    val sendIntent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
    val chooser = Intent.createChooser(sendIntent, "مشاركة الرابط")
    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
}

private fun copyPageUrl(
    context: Context,
    url: String,
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("رابط الصفحة", url))
}
