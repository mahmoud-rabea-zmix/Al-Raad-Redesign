package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp

/** Arabic actions for distinct links detected on the current page. */
@Composable
fun DetectedStreamPicker(
    items: List<DetectedStreamItem>,
    onPlay: (DetectedStreamItem) -> Unit,
    onCopy: (DetectedStreamItem) -> Unit,
    onSave: (DetectedStreamItem, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        EmptyStreamPicker(modifier)
        return
    }
    val keyboardController = LocalSoftwareKeyboardController.current
    val options = remember(items) { sortDetectedStreamItems(items) }
    // The selection follows the most recently detected link: keying on the whole
    // list resets it to the newest arrival, while a manual dropdown pick survives
    // (it does not change the list). The first item is alphabetical, never "last".
    val newestUrl = options.maxByOrNull { it.detectedAt }?.stream?.url
    var selectedUrl by remember(options) { mutableStateOf(newestUrl ?: options.first().stream.url) }
    val selected =
        options.firstOrNull { it.stream.url == selectedUrl }
            ?: options.maxByOrNull { it.detectedAt }
            ?: options.first()
    var saveItem by remember { mutableStateOf<DetectedStreamItem?>(null) }

    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text("روابط البث المكتشفة: ${options.size}", style = MaterialTheme.typography.labelLarge)
        if (options.size > 1) {
            StreamSelector(options) { selectedUrl = it.stream.url }
        }
        Text(
            selected.title.ifBlank { selected.stream.url },
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 1,
        )
        Text(
            "${selected.stream.format.name} · ${hostOf(selected.stream.url)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                keyboardController?.hide()
                onPlay(selected)
            }) { Text("تشغيل") }
            TextButton(onClick = { onCopy(selected) }) { Text("نسخ الرابط") }
            TextButton(onClick = { saveItem = selected }) { Text("حفظ في المكتبة") }
        }
    }

    saveItem?.let { item ->
        SaveStreamDialog(
            initialTitle = item.title.ifBlank { hostOf(item.stream.url).ifBlank { item.stream.url } },
            onConfirm = { title ->
                onSave(item, title)
                saveItem = null
            },
            onDismiss = { saveItem = null },
        )
    }
}

private fun hostOf(url: String): String = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()

/** Visible content for the sheet when no stream was detected yet, so it never opens empty. */
@Composable
private fun EmptyStreamPicker(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text("روابط البث المكتشفة: 0", style = MaterialTheme.typography.labelLarge)
        Text(
            "لم يتم اكتشاف روابط بث في هذه الصفحة بعد. شغّل الفيديو وسيظهر الرابط هنا.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/** Dropdown to switch between several detected streams. */
@Composable
private fun StreamSelector(
    options: List<DetectedStreamItem>,
    onSelect: (DetectedStreamItem) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { menuExpanded = true }) { Text("اختيار رابط البث") }
        DropdownMenu(menuExpanded, onDismissRequest = { menuExpanded = false }) {
            options.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Text(
                            "${item.title.ifBlank { item.stream.url }} — ${item.stream.format.name}",
                            maxLines = 1,
                        )
                    },
                    onClick = {
                        onSelect(item)
                        menuExpanded = false
                    },
                )
            }
        }
    }
}
