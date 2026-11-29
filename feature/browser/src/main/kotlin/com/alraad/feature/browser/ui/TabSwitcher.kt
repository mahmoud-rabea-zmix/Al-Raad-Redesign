package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import com.alraad.feature.browser.tabs.TabState

private const val TAB_LABEL_MAX = 28

/** Always-visible tab button showing the open-tab count; opens a menu to switch, add or close tabs. */
@Composable
fun TabSwitcher(
    state: TabState,
    onSwitch: (String) -> Unit,
    onNewTab: () -> Unit,
    onClose: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(modifier = modifier) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("tabs_button")) {
            Text(if (rtl) "التبويبات ${state.tabs.size}" else "Tabs ${state.tabs.size}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            state.tabs.forEach { tab ->
                val label = tab.title.ifBlank { tab.url }.ifBlank { if (rtl) "تبويب جديد" else "New tab" }
                DropdownMenuItem(
                    text = { Text((if (tab.id == state.activeTabId) "● " else "") + label.take(TAB_LABEL_MAX)) },
                    onClick = {
                        open = false
                        onSwitch(tab.id)
                    },
                    trailingIcon = { TextButton(onClick = { onClose(tab.id) }) { Text("✕") } },
                    modifier = Modifier.testTag("tab_item"),
                )
            }
            DropdownMenuItem(
                text = { Text(if (rtl) "تبويب جديد" else "New tab") },
                onClick = {
                    open = false
                    onNewTab()
                },
                modifier = Modifier.testTag("tab_new"),
            )
        }
    }
}
