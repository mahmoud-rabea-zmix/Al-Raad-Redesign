package com.alraad.feature.library.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptRun

/**
 * User scripts: a list (name, where it runs, on/off, edit/copy/delete)
 * and an editor (name, match pattern, code). Scripts run on the WEBSITE,
 * inside the page — never in our own app.
 */
@Composable
fun UserScriptsScreen(
    viewModel: UserScriptsViewModel,
    modifier: Modifier = Modifier,
) {
    val scripts by viewModel.scripts.collectAsState()
    val runs by viewModel.runs.collectAsState()
    var editing by remember { mutableStateOf<UserScript?>(null) }
    var isNewScript by remember { mutableStateOf(false) }

    BackHandler(enabled = editing != null) {
        editing = null
        isNewScript = false
    }

    if (editing != null) {
        UserScriptEditorScreen(
            script = editing!!,
            isNew = isNewScript,
            run = runs[editing!!.id],
            onSave = { saved ->
                viewModel.save(saved)
                editing = null
                isNewScript = false
            },
            onDelete = {
                viewModel.delete(editing!!.id)
                editing = null
                isNewScript = false
            },
            onClearResults = { viewModel.clearReports(editing!!.id) },
            onBack = {
                editing = null
                isNewScript = false
            },
            modifier = modifier,
        )
    } else {
        UserScriptsListScreen(
            scripts = scripts,
            onAdd = {
                editing = UserScript.new()
                isNewScript = true
            },
            onEdit = {
                editing = it
                isNewScript = false
            },
            onToggle = { viewModel.toggle(it) },
            onDuplicate = { viewModel.duplicate(it) },
            onDelete = { viewModel.delete(it.id) },
            modifier = modifier,
        )
    }
}

@Composable
private fun UserScriptsListScreen(
    scripts: List<UserScript>,
    onAdd: () -> Unit,
    onEdit: (UserScript) -> Unit,
    onToggle: (UserScript) -> Unit,
    onDuplicate: (UserScript) -> Unit,
    onDelete: (UserScript) -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabledCount = scripts.count { it.enabled }
    Column(modifier = modifier.fillMaxSize().padding(12.dp)) {
        Text("السكربتات", style = MaterialTheme.typography.displayLarge)
        Text(
            "${scripts.size} سكربت • $enabledCount مفعّل",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "السكربت بيتنفذ على الموقع نفسه، جوّه الصفحة — مش على التطبيق.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (scripts.isEmpty()) {
            Text(
                "لسه مفيش سكربتات. دوس \"إضافة سكربت\" وجرّب سكربت الوضع الداكن.",
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            items(scripts, key = { it.id }) { script ->
                UserScriptRow(
                    script = script,
                    onEdit = { onEdit(script) },
                    onToggle = { onToggle(script) },
                    onDuplicate = { onDuplicate(script) },
                    onDelete = { onDelete(script) },
                )
            }
        }
        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, contentDescription = null)
            Text("إضافة سكربت")
        }
    }
}

@Composable
private fun UserScriptRow(
    script: UserScript,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(script.name, style = MaterialTheme.typography.bodyLarge)
            Text(
                if (script.match == UserScript.ALL_SITES) "يعمل على كل المواقع" else "يعمل على ${script.match}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (script.topFrameOnly) {
                Text("المستند الرئيسي بس", style = MaterialTheme.typography.bodySmall)
            }
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Default.Edit, contentDescription = "تعديل")
        }
        IconButton(onClick = onDuplicate) {
            Icon(Icons.Default.ContentCopy, contentDescription = "نسخ السكربت")
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "حذف")
        }
        Switch(checked = script.enabled, onCheckedChange = { onToggle() })
    }
}

@Composable
private fun UserScriptEditorScreen(
    script: UserScript,
    isNew: Boolean,
    run: UserScriptRun?,
    onSave: (UserScript) -> Unit,
    onDelete: () -> Unit,
    onClearResults: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var name by remember(script.id) { mutableStateOf(script.name) }
    var match by remember(script.id) { mutableStateOf(script.match) }
    var code by remember(script.id) { mutableStateOf(script.code) }
    var topFrameOnly by remember(script.id) { mutableStateOf(script.topFrameOnly) }

    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "رجوع")
            }
            Text(
                if (script.name.isBlank()) "سكربت جديد" else script.name,
                style = MaterialTheme.typography.titleLarge,
            )
        }
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("الاسم") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            value = match,
            onValueChange = { match = it },
            label = { Text("يعمل على") },
            placeholder = { Text(UserScript.ALL_SITES) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Text("سيبه زي ما هو لكل المواقع، أو اكتب نمط زي *://*.example.com/*", style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("المستند الرئيسي بس", style = MaterialTheme.typography.bodyLarge)
                Text(
                    "مقفول = السكربت بيشتغل جوه كل الإطارات، زي مشغّل بيتحمّل في iframe. افتحه لو سكربت اتكسر جوه إطارات إعلانات.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = topFrameOnly, onCheckedChange = { topFrameOnly = it })
        }
        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("الكود (JavaScript)") },
            modifier = Modifier.fillMaxWidth().height(220.dp),
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        )
        Text(
            "السكربت يقدر يبلّغ عن اللي عمله بسطر: AlRaad.report(\"الرابط\", link) — والنتيجة بتظهر هنا.",
            style = MaterialTheme.typography.bodySmall,
        )
        UserScriptResultsSection(
            run = run,
            onCopy = { value ->
                clipboard.setText(AnnotatedString(value))
                toast(context, "تم النسخ")
            },
            onClear = onClearResults,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    when {
                        name.isBlank() -> toast(context, "اكتب اسم للسكربت")
                        code.isBlank() -> toast(context, "الكود فاضي")
                        else ->
                            onSave(
                                script.copy(
                                    name = name.trim(),
                                    match = match.trim().ifBlank { UserScript.ALL_SITES },
                                    code = code,
                                    topFrameOnly = topFrameOnly,
                                ),
                            )
                    }
                },
                modifier = Modifier.weight(1f),
            ) {
                Text("حفظ")
            }
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(code))
                    toast(context, "تم نسخ الكود")
                },
            ) {
                Text("نسخ الكود")
            }
            if (!isNew) {
                TextButton(onClick = onDelete) {
                    Text("حذف")
                }
            }
        }
    }
}

@Composable
private fun UserScriptResultsSection(
    run: UserScriptRun?,
    onCopy: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("النتائج", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            if (run != null) {
                Text("عدد النتائج: ${run.reports.size}", style = MaterialTheme.typography.bodySmall)
            }
        }
        if (run == null) {
            Text("لسه ما اشتغلش على أي صفحة.", style = MaterialTheme.typography.bodySmall)
            return
        }
        val time =
            remember(run.atMillis) {
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
                    .format(java.util.Date(run.atMillis))
            }
        Text("آخر تشغيل: $time", style = MaterialTheme.typography.bodySmall)
        if (run.pageUrl.isNotBlank()) {
            Text(run.pageUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (run.error != null) {
            Text("وقع بخطأ: ${run.error}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (run.reports.isEmpty()) {
            Text("اشتغل بس ما بلّغش عن حاجة.", style = MaterialTheme.typography.bodySmall)
        }
        run.reports.forEach { report ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (report.label.isNotBlank()) {
                            Text(report.label, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(report.value, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onCopy(report.value) }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "نسخ")
                    }
                }
            }
        }
        if (run.reports.isNotEmpty()) {
            TextButton(onClick = onClear) {
                Text("مسح النتائج")
            }
        }
    }
}

private fun toast(
    context: android.content.Context,
    message: String,
) {
    android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
}
