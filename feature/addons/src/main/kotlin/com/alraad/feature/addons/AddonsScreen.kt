package com.alraad.feature.addons

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alraad.core.addon.InstalledAddon
import com.alraad.core.designsystem.theme.AlRaadColors

/** What the add-ons screen can do, so the screen itself stays a pure function of its state. */
data class AddonsActions(
    val addRepository: (String) -> Unit = {},
    val refresh: (String?) -> Unit = {},
    val install: (AddonRow) -> Unit = {},
    val update: (InstalledAddon) -> Unit = {},
    val toggle: (InstalledAddon) -> Unit = {},
    val deleteAddon: (InstalledAddon) -> Unit = {},
    val deleteRepository: (AddonSection) -> Unit = {},
    val testRun: (InstalledAddon, String) -> Unit = { _, _ -> },
)

/** Add-ons: the repositories the user added, the add-ons they carry, and what is installed. */
@Composable
fun AddonsScreen(
    state: AddonsUiState,
    actions: AddonsActions,
) {
    var addDialogOpen by remember { mutableStateOf(false) }
    var detailOf by remember { mutableStateOf<AddonRow?>(null) }
    var deletingRepository by remember { mutableStateOf<AddonSection?>(null) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        AddonsHeader(
            busy = state.busy,
            onRefresh = { actions.refresh(null) },
            onAdd = { addDialogOpen = true },
        )
        if (state.sections.isEmpty() && !state.loading) EmptyAddons()
        AddonsList(
            sections = state.sections,
            actions = actions,
            onDeleteRepository = { deletingRepository = it },
            onOpenDetail = { detailOf = it },
        )
    }
    if (addDialogOpen) {
        AddRepositoryDialog(
            onDismiss = { addDialogOpen = false },
            onAdd = { url ->
                addDialogOpen = false
                actions.addRepository(url)
            },
        )
    }
    deletingRepository?.let { section ->
        ConfirmDialog(
            title = "حذف ${section.record.name}",
            body = "هيتشال المستودع وكل الإضافات المثبتة منه.",
            confirmLabel = "حذف",
            onDismiss = { deletingRepository = null },
            onConfirm = {
                deletingRepository = null
                actions.deleteRepository(section)
            },
        )
    }
    detailOf?.let { row ->
        AddonDetailDialog(
            row = row,
            runOutput = row.installed?.let { state.runs[it.id] },
            onRun = { query -> row.installed?.let { actions.testRun(it, query) } },
            onDelete = {
                detailOf = null
                row.installed?.let(actions.deleteAddon)
            },
            onDismiss = { detailOf = null },
        )
    }
}

@Composable
private fun AddonsHeader(
    busy: Boolean,
    onRefresh: () -> Unit,
    onAdd: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("الإضافات", style = MaterialTheme.typography.displaySmall, color = AlRaadColors.TextPrimary)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = "تحديث المستودعات", tint = AlRaadColors.TextSecondary)
            }
            IconButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = "إضافة مستودع", tint = AlRaadColors.Primary)
            }
        }
        if (busy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), color = AlRaadColors.Primary)
        }
    }
}

@Composable
private fun AddonsList(
    sections: List<AddonSection>,
    actions: AddonsActions,
    onDeleteRepository: (AddonSection) -> Unit,
    onOpenDetail: (AddonRow) -> Unit,
) {
    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        sections.forEach { section ->
            item(key = "repo-${section.record.url}") {
                RepositoryHeader(
                    section = section,
                    onRefresh = { actions.refresh(section.record.url) },
                    onDelete = { onDeleteRepository(section) },
                )
            }
            if (section.rows.isEmpty()) {
                item(key = "empty-${section.record.url}") {
                    Text(
                        "المستودع ده مفيهوش إضافات مدعومة في الرعد",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AlRaadColors.TextSecondary,
                        modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                    )
                }
            }
            items(section.rows, key = { row -> "addon-${row.repositoryUrl}-${row.entry.internalName ?: row.entry.name}" }) { row ->
                AddonCard(
                    row = row,
                    onInstall = { actions.install(row) },
                    onUpdate = { row.installed?.let(actions.update) },
                    onToggle = { row.installed?.let(actions.toggle) },
                    onOpen = { onOpenDetail(row) },
                )
            }
        }
    }
}

@Composable
private fun EmptyAddons() {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مفيش مستودعات لسه", style = MaterialTheme.typography.titleMedium, color = AlRaadColors.TextPrimary)
        Text(
            "دوس + والصق رابط مستودع. الرعد بيقرأ نفس صيغة مستودعات كلاودستريم، وبيعرض الإضافات اللي يقدر يشغّلها.",
            style = MaterialTheme.typography.bodyMedium,
            color = AlRaadColors.TextSecondary,
        )
    }
}

@Composable
private fun RepositoryHeader(
    section: AddonSection,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(section.record.name, style = MaterialTheme.typography.titleMedium, color = AlRaadColors.TextPrimary)
            Text(
                section.record.lastError ?: "${section.rows.size} إضافة",
                style = MaterialTheme.typography.labelMedium,
                color = if (section.record.lastError == null) AlRaadColors.TextSecondary else AlRaadColors.Error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Default.Refresh, contentDescription = "تحديث ${section.record.name}", tint = AlRaadColors.TextSecondary)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "حذف ${section.record.name}", tint = AlRaadColors.Error)
        }
    }
}

@Composable
private fun AddonCard(
    row: AddonRow,
    onInstall: () -> Unit,
    onUpdate: () -> Unit,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = AlRaadColors.Surface),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    row.entry.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = AlRaadColors.TextPrimary,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "v${row.entry.version}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AlRaadColors.TextSecondary,
                )
            }
            val installed = row.installed
            if (installed == null) {
                Text("مش مثبتة", style = MaterialTheme.typography.labelMedium, color = AlRaadColors.TextSecondary)
            } else {
                Text(
                    if (row.updateAvailable) "مثبتة v${installed.version} — فيه تحديث" else "مثبتة v${installed.version}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (row.updateAvailable) AlRaadColors.AccentGold else AlRaadColors.Success,
                )
            }
            row.entry.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = AlRaadColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (installed == null) {
                    Button(onClick = onInstall) { Text("تثبيت") }
                } else {
                    Switch(checked = installed.enabled, onCheckedChange = { onToggle() })
                    if (row.updateAvailable) {
                        TextButton(onClick = onUpdate) { Text("تحديث", color = AlRaadColors.AccentGold) }
                    }
                    TextButton(onClick = onOpen) { Text("تفاصيل") }
                }
            }
        }
    }
}

@Composable
private fun AddRepositoryDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة مستودع") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "الصق رابط ملف المستودع (repo.json) أو رابط لستة الإضافات.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("رابط المستودع") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(url) }, enabled = url.isNotBlank()) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = AlRaadColors.Error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
private fun AddonDetailDialog(
    row: AddonRow,
    runOutput: String?,
    onRun: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val installed = row.installed
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(row.entry.name) },
        text = {
            Column(
                modifier = Modifier.height(360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("الإصدار: ${row.entry.version}", style = MaterialTheme.typography.bodyMedium)
                Text("المستودع: ${row.repositoryUrl}", style = MaterialTheme.typography.bodySmall)
                Text("المواقع المسموحة", style = MaterialTheme.typography.labelLarge, color = AlRaadColors.TextPrimary)
                Text(
                    installed?.hosts?.joinToString("\n").orEmpty().ifEmpty { "هتظهر بعد التثبيت" },
                    style = MaterialTheme.typography.bodySmall,
                    color = AlRaadColors.TextSecondary,
                )
                if (installed != null) {
                    Text("تجربة سريعة", style = MaterialTheme.typography.labelLarge, color = AlRaadColors.TextPrimary)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("كلمة البحث") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(onClick = { onRun(query) }, enabled = query.isNotBlank()) { Text("جرّب") }
                    runOutput?.let { output ->
                        Text(output, style = MaterialTheme.typography.bodySmall, color = AlRaadColors.TextSecondary)
                    }
                }
            }
        },
        confirmButton = {
            if (installed != null) {
                TextButton(onClick = onDelete) { Text("حذف الإضافة", color = AlRaadColors.Error) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إغلاق") } },
    )
}
