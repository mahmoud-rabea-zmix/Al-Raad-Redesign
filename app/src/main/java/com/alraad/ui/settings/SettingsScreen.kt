package com.alraad.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.alraad.ui.components.AlRaadCard
import com.alraad.ui.theme.AlRaadColors

@Composable
fun RedesignedSettingsScreen(
    isArabic: Boolean,
    onToggleLanguage: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    versionName: String
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.displayLarge) }

        item {
            SettingsSection(title = "Appearance") {
                SettingsSwitchRow(icon = Icons.Default.DarkMode, title = "Dark Theme", subtitle = "Always dark — Raad style", checked = true, onChecked = {})
                SettingsSwitchRow(icon = Icons.Default.Language, title = "Arabic — العربية", subtitle = if (isArabic) "Current: Arabic (RTL)" else "Current: English", checked = isArabic, onChecked = onToggleLanguage)
            }
        }
        item {
            SettingsSection(title = "Player") {
                SettingsRow(icon = Icons.Default.PlayCircle, title = "Default Speed", subtitle = "1.0x")
                SettingsRow(icon = Icons.Default.ClosedCaption, title = "Subtitles", subtitle = "Auto")
                SettingsRow(icon = Icons.Default.Tune, title = "Preferred Quality", subtitle = "Auto (Best)")
            }
        }
        item {
            SettingsSection(title = "Browser") {
                SettingsRow(icon = Icons.Default.Language, title = "User Agent", subtitle = "Mobile")
                SettingsRow(icon = Icons.Default.Delete, title = "Clear Cache", subtitle = "Free up space")
            }
        }
        item {
            SettingsSection(title = "Support") {
                SettingsRow(icon = Icons.Default.BugReport, title = "Diagnostics", subtitle = "Logs, device, version", onClick = onOpenDiagnostics)
                SettingsRow(icon = Icons.Default.Info, title = "About Al-Raad", subtitle = "Version $versionName")
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        AlRaadCard(onClick = {}) { Column(modifier = Modifier.padding(4.dp)) { content() } }
    }
}

@Composable
private fun SettingsRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit = {}) {
    ListItem(headlineContent = { Text(title) }, supportingContent = { Text(subtitle, color = AlRaadColors.TextSecondary) },
        leadingContent = { Icon(icon, null, tint = AlRaadColors.Primary) },
        trailingContent = { Icon(Icons.Default.ChevronRight, null) }, // auto-mirrors in RTL
        modifier = Modifier)
}

@Composable
private fun SettingsSwitchRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChecked: (Boolean) -> Unit) {
    ListItem(headlineContent = { Text(title) }, supportingContent = { Text(subtitle, color = AlRaadColors.TextSecondary) },
        leadingContent = { Icon(icon, null, tint = AlRaadColors.Primary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChecked, colors = SwitchDefaults.colors(checkedThumbColor = MaterialTheme.colorScheme.onPrimary, checkedTrackColor = AlRaadColors.Primary)) })
}
