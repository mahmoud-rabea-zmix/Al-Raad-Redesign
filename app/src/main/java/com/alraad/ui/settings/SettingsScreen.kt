package com.alraad.ui.settings

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.ui.components.AlRaadCard

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
private val QUALITY_OPTIONS = listOf<Int?>(null, 1080, 720, 480)
private val USER_AGENT_OPTIONS = listOf("mobile" to "جوال", "desktop" to "سطح مكتب")

@Suppress("LongParameterList") // one screen, one set of callbacks
@Composable
fun RedesignedSettingsScreen(
    state: SettingsScreenState,
    onToggleLanguage: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onToggleAdBlock: (Boolean) -> Unit = {},
    onToggleJavaScript: (Boolean) -> Unit = {},
    onSelectDefaultSpeed: (Float) -> Unit = {},
    onToggleSubtitles: (Boolean) -> Unit = {},
    onSelectPreferredQuality: (Int?) -> Unit = {},
    onSelectUserAgent: (String) -> Unit = {},
    onClearCache: () -> Unit = {},
    onToggleVpn: (Boolean) -> Unit = {},
    onSelectVpnCountry: (String?) -> Unit = {},
    onRefreshVpnServers: () -> Unit = {},
) {
    LazyColumn(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("الإعدادات", style = MaterialTheme.typography.displayLarge) }
        item { SettingsAppearanceSection(state = state, onToggleLanguage = onToggleLanguage) }
        item {
            SettingsPlayerSection(
                state = state,
                onSelectDefaultSpeed = onSelectDefaultSpeed,
                onToggleSubtitles = onToggleSubtitles,
                onSelectPreferredQuality = onSelectPreferredQuality,
            )
        }
        item {
            SettingsBrowserSection(
                state = state,
                onToggleAdBlock = onToggleAdBlock,
                onToggleJavaScript = onToggleJavaScript,
                onSelectUserAgent = onSelectUserAgent,
                onClearCache = onClearCache,
            )
        }
        item {
            SettingsVpnSection(
                state = state,
                onToggleVpn = onToggleVpn,
                onSelectVpnCountry = onSelectVpnCountry,
                onRefreshVpnServers = onRefreshVpnServers,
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
        // The app is dark-only by design, so this is an info row, not a fake switch.
        SettingsRow(
            icon = Icons.Default.DarkMode,
            title = "الوضع الداكن",
            subtitle = "داكن دائمًا — نمط الرعد",
            clickable = false,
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
private fun SettingsPlayerSection(
    state: SettingsScreenState,
    onSelectDefaultSpeed: (Float) -> Unit,
    onToggleSubtitles: (Boolean) -> Unit,
    onSelectPreferredQuality: (Int?) -> Unit,
) {
    var speedDialogOpen by remember { mutableStateOf(false) }
    var qualityDialogOpen by remember { mutableStateOf(false) }
    SettingsSection(title = "المشغّل") {
        SettingsRow(
            icon = Icons.Default.PlayCircle,
            title = "السرعة الافتراضية",
            subtitle = "${state.defaultPlaybackSpeed}x",
            onClick = { speedDialogOpen = true },
        )
        SettingsSwitchRow(
            icon = Icons.Default.ClosedCaption,
            title = "الترجمة",
            subtitle = if (state.subtitlesEnabled) "مفعّلة" else "متوقفة",
            checked = state.subtitlesEnabled,
            onChecked = onToggleSubtitles,
        )
        SettingsRow(
            icon = Icons.Default.Tune,
            title = "الجودة المفضلة",
            subtitle = state.preferredQuality?.let { "${it}p" } ?: "تلقائي (الأفضل)",
            onClick = { qualityDialogOpen = true },
        )
    }
    if (speedDialogOpen) {
        SettingsPickerDialog(
            title = "السرعة الافتراضية",
            options = SPEED_OPTIONS.map { "${it}x" to (it == state.defaultPlaybackSpeed) },
            onSelect = { label ->
                onSelectDefaultSpeed(label.removeSuffix("x").toFloat())
                speedDialogOpen = false
            },
            onDismiss = { speedDialogOpen = false },
        )
    }
    if (qualityDialogOpen) {
        SettingsPickerDialog(
            title = "الجودة المفضلة",
            options = QUALITY_OPTIONS.map { (it?.let { "${it}p" } ?: "تلقائي (الأفضل)") to (it == state.preferredQuality) },
            onSelect = { label ->
                onSelectPreferredQuality(label.removeSuffix("p").toIntOrNull())
                qualityDialogOpen = false
            },
            onDismiss = { qualityDialogOpen = false },
        )
    }
}

@Composable
@Suppress("LongMethod")
private fun SettingsBrowserSection(
    state: SettingsScreenState,
    onToggleAdBlock: (Boolean) -> Unit,
    onToggleJavaScript: (Boolean) -> Unit,
    onSelectUserAgent: (String) -> Unit,
    onClearCache: () -> Unit,
) {
    var userAgentDialogOpen by remember { mutableStateOf(false) }
    var clearCacheDialogOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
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
        SettingsRow(
            icon = Icons.Default.Language,
            title = "وكيل المستخدم",
            subtitle = USER_AGENT_OPTIONS.firstOrNull { it.first == state.userAgentMode }?.second ?: "جوال",
            onClick = { userAgentDialogOpen = true },
        )
        SettingsRow(
            icon = Icons.Default.Delete,
            title = "مسح الذاكرة المؤقتة",
            subtitle = "تحرير مساحة",
            onClick = { clearCacheDialogOpen = true },
        )
    }
    if (userAgentDialogOpen) {
        SettingsPickerDialog(
            title = "وكيل المستخدم",
            options = USER_AGENT_OPTIONS.map { it.second to (it.first == state.userAgentMode) },
            onSelect = { label ->
                onSelectUserAgent(USER_AGENT_OPTIONS.first { it.second == label }.first)
                userAgentDialogOpen = false
            },
            onDismiss = { userAgentDialogOpen = false },
        )
    }
    if (clearCacheDialogOpen) {
        AlertDialog(
            onDismissRequest = { clearCacheDialogOpen = false },
            title = { Text("مسح الذاكرة المؤقتة؟") },
            text = { Text("سيتم مسح ذاكرة التخزين المؤقت للمتصفح وبيانات التخزين المحلية. تبقى كلمات المرور وملفات تعريف الارتباط.") },
            confirmButton = {
                TextButton(onClick = {
                    clearCacheDialogOpen = false
                    onClearCache()
                    Toast.makeText(context, "تم مسح الذاكرة المؤقتة", Toast.LENGTH_SHORT).show()
                }) { Text("مسح") }
            },
            dismissButton = {
                TextButton(onClick = { clearCacheDialogOpen = false }) { Text("إلغاء") }
            },
        )
    }
}

@Composable
private fun SettingsVpnSection(
    state: SettingsScreenState,
    onToggleVpn: (Boolean) -> Unit,
    onSelectVpnCountry: (String?) -> Unit,
    onRefreshVpnServers: () -> Unit,
) {
    var countryDialogOpen by remember { mutableStateOf(false) }
    SettingsSection(title = "الـ VPN") {
        SettingsSwitchRow(
            icon = Icons.Default.VpnKey,
            title = "الـ VPN",
            subtitle = state.vpnStatusText,
            checked = state.vpnEnabled,
            onChecked = onToggleVpn,
        )
        SettingsRow(
            icon = Icons.Default.Public,
            title = "الدولة",
            subtitle = state.vpnCountryName ?: "تلقائي (الأسرع)",
            onClick = { countryDialogOpen = true },
        )
        SettingsRow(
            icon = Icons.Default.Refresh,
            title = "تحديث السيرفرات",
            subtitle =
                if (state.vpnCountries.isEmpty()) {
                    "جارٍ تحميل القائمة…"
                } else {
                    "${state.vpnCountries.size} دولة متاحة"
                },
            onClick = onRefreshVpnServers,
        )
        SettingsRow(
            icon = Icons.Default.Info,
            title = "مجاني عبر VPN Gate",
            subtitle = "سيرفرات تطوعية — قد تكون بطيئة",
            clickable = false,
        )
    }
    if (countryDialogOpen) {
        val autoLabel = "تلقائي (الأسرع)"
        SettingsPickerDialog(
            title = "الدولة",
            options =
                listOf(autoLabel to (state.vpnCountryCode == null)) +
                    state.vpnCountries.map { it.second to (it.first == state.vpnCountryCode) },
            onSelect = { label ->
                onSelectVpnCountry(
                    if (label == autoLabel) {
                        null
                    } else {
                        state.vpnCountries.first { it.second == label }.first
                    },
                )
                countryDialogOpen = false
            },
            onDismiss = { countryDialogOpen = false },
        )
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
        SettingsRow(
            icon = Icons.Default.Info,
            title = "عن الرعد",
            subtitle = "الإصدار ${state.versionName}",
            clickable = false,
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column {
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        AlRaadCard { Column(modifier = Modifier.padding(4.dp)) { content() } }
    }
}

/** Single-choice dialog for the settings pickers (speed, quality, user agent). */
@Composable
private fun SettingsPickerDialog(
    title: String,
    options: List<Pair<String, Boolean>>,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (label, selected) ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onSelect(label) }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(label, modifier = Modifier.weight(1f))
                        if (selected) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = AlRaadColors.Primary)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        },
    )
}

@Composable
private fun SettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit = {},
    clickable: Boolean = true,
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle, color = AlRaadColors.TextSecondary) },
        leadingContent = { Icon(icon, null, tint = AlRaadColors.Primary) },
        // auto-mirrors in RTL
        trailingContent = { if (clickable) Icon(Icons.Default.ChevronRight, null) },
        modifier = if (clickable) Modifier.clickable { onClick() } else Modifier,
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
