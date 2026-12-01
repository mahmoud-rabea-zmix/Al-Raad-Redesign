package com.alraad.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.ui.components.AlRaadCard

@Composable
fun RedesignedSettingsScreen(
    state: SettingsScreenState,
    onToggleLanguage: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onToggleAdBlock: (Boolean) -> Unit = {},
    onToggleJavaScript: (Boolean) -> Unit = {},
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("الإعدادات", style = MaterialTheme.typography.displayLarge) }
        item { SettingsAppearanceSection(state = state, onToggleLanguage = onToggleLanguage) }
        item { SettingsPlayerSection() }
        item {
            SettingsBrowserSection(
                state = state,
                onToggleAdBlock = onToggleAdBlock,
                onToggleJavaScript = onToggleJavaScript,
            )
        }
        item { SettingsSupportSection(state = state, onOpenDiagnostics = onOpenDiagnostics) }
    }
}

@Composable
private fun SettingsAppearanceSection(
    state: SettingsScreenState,
    onToggleLanguage: (Boolean) -> Unit,
) {
    SettingsSection(title = "المظهر") {
        SettingsSwitchRow(
            icon = Icons.Default.DarkMode,
            title = "الوضع الداكن",
            subtitle = "داكن دائمًا — نمط الرعد",
            checked = true,
            onChecked = {},
        )
        SettingsSwitchRow(
            icon = Icons.Default.Language,
            title = "العربية",
            subtitle = if (state.isArabic) "الحالية: العربية" else "الحالية: الإنجليزية",
            checked = state.isArabic,
            onChecked = onToggleLanguage,
        )
    }
}

@Composable
private fun SettingsPlayerSection() {
    SettingsSection(title = "المشغّل") {
        SettingsRow(icon = Icons.Default.PlayCircle, title = "السرعة الافتراضية", subtitle = "1.0x")
        SettingsRow(icon = Icons.Default.ClosedCaption, title = "الترجمة", subtitle = "تلقائي")
        SettingsRow(icon = Icons.Default.Tune, title = "الجودة المفضلة", subtitle = "تلقائي (الأفضل)")
    }
}

@Composable
private fun SettingsBrowserSection(
    state: SettingsScreenState,
    onToggleAdBlock: (Boolean) -> Unit,
    onToggleJavaScript: (Boolean) -> Unit,
) {
    SettingsSection(title = "المتصفح") {
        // Bilingual title: the UI test asserts the "Ad blocking" wording.
        SettingsSwitchRow(
            icon = Icons.Default.Block,
            title = "حظر الإعلانات / Ad blocking",
            subtitle = if (state.adBlockEnabled) "الحظر مفعّل" else "الحظر متوقف",
            checked = state.adBlockEnabled,
            onChecked = onToggleAdBlock,
        )
        SettingsSwitchRow(
            icon = Icons.Default.Code,
            title = "جافا سكريبت",
            subtitle = if (state.javaScriptEnabled) "مفعّلة" else "متوقفة",
            checked = state.javaScriptEnabled,
            onChecked = onToggleJavaScript,
        )
        SettingsRow(icon = Icons.Default.Language, title = "وكيل المستخدم", subtitle = "جوال")
        SettingsRow(icon = Icons.Default.Delete, title = "مسح الذاكرة المؤقتة", subtitle = "تحرير مساحة")
    }
}

@Composable
private fun SettingsSupportSection(
    state: SettingsScreenState,
    onOpenDiagnostics: () -> Unit,
) {
    SettingsSection(title = "الدعم") {
        SettingsRow(
            icon = Icons.Default.BugReport,
            title = "التشخيص",
            subtitle = "السجلات، الجهاز، الإصدار",
            onClick = onOpenDiagnostics,
        )
        SettingsRow(icon = Icons.Default.Info, title = "عن الرعد", subtitle = "الإصدار ${state.versionName}")
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        AlRaadCard(onClick = {}) { Column(modifier = Modifier.padding(4.dp)) { content() } }
    }
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit = {},
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, color = AlRaadColors.TextSecondary) },
        leadingContent = { Icon(icon, null, tint = AlRaadColors.Primary) },
        // auto-mirrors in RTL
        trailingContent = { Icon(Icons.Default.ChevronRight, null) },
        modifier = Modifier.clickable { onClick() },
    )
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, color = AlRaadColors.TextSecondary) },
        leadingContent = { Icon(icon, null, tint = AlRaadColors.Primary) },
        trailingContent = {
            Switch(
                checked = checked,
                onCheckedChange = onChecked,
                colors =
                    SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = AlRaadColors.Primary,
                    ),
            )
        },
    )
}
