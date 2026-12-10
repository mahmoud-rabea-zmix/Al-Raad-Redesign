package com.alraad.feature.browser.ui

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.feature.browser.sniffer.NetworkRequest
import com.alraad.feature.browser.sniffer.NetworkRequestType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Network tab: every request the current page made, with license calls badged. */
@Composable
fun NetworkScreen(
    viewModel: NetworkViewModel,
    modifier: Modifier = Modifier,
) {
    val requests by viewModel.visibleRequests.collectAsState()
    val total by viewModel.totalCount.collectAsState()
    val query by viewModel.searchQuery.collectAsState()
    val typeFilter by viewModel.typeFilter.collectAsState()
    var selected by remember { mutableStateOf<NetworkRequest?>(null) }
    var confirmClear by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { viewModel.searchQuery.value = it },
            label = { Text("ابحث في الطلبات") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            singleLine = true,
        )
        LazyRow(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            item {
                FilterChip(
                    selected = typeFilter == null,
                    onClick = { viewModel.typeFilter.value = null },
                    label = { Text("الكل") },
                )
            }
            items(NetworkRequestType.entries.toList(), key = { it.name }) { type ->
                FilterChip(
                    selected = typeFilter == type,
                    onClick = { viewModel.typeFilter.value = type },
                    label = { Text(networkTypeLabel(type)) },
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
        Row(modifier = Modifier.padding(horizontal = 8.dp)) {
            TextButton(onClick = { confirmClear = true }) { Text("مسح الكل") }
        }
        Text(
            text = "الطلبات: ${requests.size} من $total",
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
        )
        HorizontalDivider()
        LazyColumn(modifier = Modifier.fillMaxWidth().weight(1f)) {
            if (requests.isEmpty()) {
                item {
                    Text(
                        "لا توجد طلبات بعد — افتح صفحة وشغّل فيديو",
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(requests.asReversed(), key = { it.id }) { request ->
                NetworkRequestRow(request) { selected = request }
            }
        }
    }

    selected?.let { request ->
        NetworkRequestDetailsDialog(request) { selected = null }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("مسح كل الطلبات؟") },
            text = { Text("سيتم مسح قائمة طلبات الشبكة. الطلبات الجديدة ستظهر عند تحميل الصفحات.") },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clear()
                    confirmClear = false
                }) { Text("مسح") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("إلغاء") }
            },
        )
    }
}

private fun networkTypeLabel(type: NetworkRequestType): String =
    when (type) {
        NetworkRequestType.LICENSE -> "ترخيص"
        NetworkRequestType.STREAM -> "بث"
        NetworkRequestType.OTHER -> "أخرى"
    }

private fun networkTypeColor(type: NetworkRequestType): Color =
    when (type) {
        NetworkRequestType.LICENSE -> AlRaadColors.AccentGold
        NetworkRequestType.STREAM -> AlRaadColors.Primary
        NetworkRequestType.OTHER -> AlRaadColors.TextSecondary
    }

private fun formatTime(timestampMs: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))

@Composable
private fun NetworkRequestRow(
    request: NetworkRequest,
    onSelect: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable { onSelect() }
                .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(request.method, style = MaterialTheme.typography.labelMedium, color = Color.White)
            Text(
                networkTypeLabel(request.type),
                style = MaterialTheme.typography.labelMedium,
                color = networkTypeColor(request.type),
            )
            Text(
                formatTime(request.timestampMs),
                style = MaterialTheme.typography.labelMedium,
                color = AlRaadColors.TextSecondary,
            )
        }
        Text(
            request.url,
            style = MaterialTheme.typography.bodySmall,
            color = AlRaadColors.TextSecondary,
            maxLines = 2,
        )
    }
    HorizontalDivider()
}

@Composable
private fun NetworkRequestDetailsDialog(
    request: NetworkRequest,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    fun copy(text: String) {
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(context, "تم النسخ", Toast.LENGTH_SHORT).show()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${networkTypeLabel(request.type)} · ${request.method}") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("الرابط", style = MaterialTheme.typography.labelSmall, color = AlRaadColors.TextSecondary)
                SelectionContainer {
                    Text(request.url, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { copy(request.url) }) { Text("نسخ الرابط") }
                Text("الوقت: ${formatTime(request.timestampMs)}", style = MaterialTheme.typography.bodySmall)
                request.pageUrl?.let {
                    Text("الصفحة: $it", style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                if (request.headers.isEmpty()) {
                    Text("لا توجد هيدرز", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("الهيدرز", style = MaterialTheme.typography.labelSmall, color = AlRaadColors.TextSecondary)
                    request.headers.forEach { (name, value) ->
                        Text("$name: $value", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = {
                        copy(request.headers.entries.joinToString("\n") { (name, value) -> "$name: $value" })
                    }) { Text("نسخ الهيدرز") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("إغلاق") }
        },
    )
}
