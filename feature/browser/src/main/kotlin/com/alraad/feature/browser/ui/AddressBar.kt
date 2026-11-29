package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.alraad.feature.browser.R

/** Routes a search query (no TLD dot, or contains spaces) to the search engine. */
private fun searchUrl(query: String): String = "https://www.google.com/search?q=" + java.net.URLEncoder.encode(query.trim(), "UTF-8")

private val SCHEME_PREFIX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

private val DOMAIN_LIKE = Regex("^[^\\s]+\\.[^\\s]+$")

/** Normalizes user input: real domains/URLs browse directly, anything else searches. */
fun normalizeAddress(input: String): String {
    val trimmed = input.trim()
    return when {
        SCHEME_PREFIX.containsMatchIn(trimmed) -> trimmed
        DOMAIN_LIKE.containsMatchIn(trimmed) -> "https://$trimmed"
        else -> searchUrl(trimmed)
    }
}

@Composable
fun AddressBar(
    currentUrl: String,
    isLoading: Boolean,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBookmarkClick: (() -> Unit)? = null,
    onExitClick: (() -> Unit)? = null,
    tabsControl: (@Composable () -> Unit)? = null,
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val keyboardController = LocalSoftwareKeyboardController.current
    var text by remember(currentUrl) { mutableStateOf(currentUrl) }
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            // URLs read left-to-right even inside the RTL shell.
            textStyle = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
            placeholder = { Text(if (isRtl) "ابحث أو أدخل الرابط" else "Search or enter address") },
            leadingIcon = {
                Icon(
                    imageVector = if (currentUrl.startsWith("https://")) Icons.Filled.Lock else Icons.Filled.Warning,
                    contentDescription = if (isRtl) "حالة أمان الصفحة" else "Page security",
                )
            },
            trailingIcon = {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.padding(4.dp).testTag("page_loading"),
                        strokeWidth = 2.dp,
                    )
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions =
                KeyboardActions(
                    onGo = {
                        keyboardController?.hide()
                        onNavigate(normalizeAddress(text))
                    },
                ),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            tabsControl?.invoke()
            if (onExitClick != null) {
                TextButton(onClick = onExitClick, modifier = Modifier.testTag("browser_exit")) {
                    Text(stringResource(R.string.browser_exit))
                }
            }
            if (onBookmarkClick != null) {
                IconButton(onClick = onBookmarkClick, modifier = Modifier.testTag("bookmark_action")) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = if (isRtl) "إضافة إلى الإشارات" else "Bookmark this page",
                    )
                }
            }
        }
    }
}
