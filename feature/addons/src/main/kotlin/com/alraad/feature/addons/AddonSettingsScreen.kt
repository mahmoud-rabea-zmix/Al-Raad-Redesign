package com.alraad.feature.addons

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.alraad.core.addon.AddonSetting

/**
 * One add-on's own settings: the fields it declared, filled by the user, kept in that add-on's
 * private storage. The values never leave the device, and a secret is drawn masked.
 */
@Composable
fun AddonSettingsScreen(
    state: AddonSettingsState,
    onBack: () -> Unit,
    onEdit: (String, String) -> Unit,
    onSave: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        SettingsHeader(title = state.addonName.ifBlank { "إعدادات الإضافة" }, onBack = onBack)
        if (state.loading) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
            }
            return@Column
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(state.fields, key = { it.key }) { field ->
                SettingsFieldRow(field = field, onEdit = onEdit)
            }
            if (state.fields.isNotEmpty()) {
                item {
                    Button(onClick = onSave, modifier = Modifier.fillMaxWidth()) { Text("حفظ") }
                }
            }
            item {
                Text(
                    text = state.message ?: "القيم دي بتتخزن على الجهاز جوه مساحة الإضافة دي بس، ومش بتطلع منه.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsFieldRow(
    field: AddonSettingsField,
    onEdit: (String, String) -> Unit,
) {
    var revealed by remember(field.key) { mutableStateOf(false) }
    OutlinedTextField(
        value = field.value,
        onValueChange = { onEdit(field.key, it) },
        label = { Text(field.label) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        visualTransformation = if (field.secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = if (field.type == AddonSetting.TYPE_URL) KeyboardType.Uri else KeyboardType.Text,
            ),
        trailingIcon = {
            if (field.secret) {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        imageVector = if (revealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (revealed) "إخفاء" else "إظهار",
                    )
                }
            }
        },
    )
}

@Composable
private fun SettingsHeader(
    title: String,
    onBack: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
        }
        Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(4.dp))
        Text(
            "بيانات الإضافة دي بس، وبتفضل على الجهاز",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
