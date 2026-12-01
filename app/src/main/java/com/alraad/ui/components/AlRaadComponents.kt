package com.alraad.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.core.designsystem.theme.AlRaadShapes

@Composable
fun AlRaadPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "btnScale")
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(52.dp).scale(scale),
        colors =
            ButtonDefaults.buttonColors(
                containerColor = AlRaadColors.Primary,
                contentColor = Color.White,
                disabledContainerColor = AlRaadColors.Border,
            ),
        shape = AlRaadShapes.Button,
    ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
fun AlRaadSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.height(52.dp),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = AlRaadColors.TextPrimary),
        border = ButtonDefaults.outlinedButtonBorder.copy(width = 1.dp),
        shape = AlRaadShapes.Button,
    ) { Text(text, style = MaterialTheme.typography.bodyMedium) }
}

@Composable
fun AlRaadCard(
    onClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = AlRaadColors.Surface),
        border = CardDefaults.outlinedCardBorder().copy(width = 1.dp),
        shape = AlRaadShapes.Card,
        content = content,
    )
}

@Composable
fun AlRaadChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(text) },
        shape = AlRaadShapes.Chip,
        colors =
            FilterChipDefaults.filterChipColors(
                selectedContainerColor = AlRaadColors.Primary,
                selectedLabelColor = Color.White,
                containerColor = AlRaadColors.SurfaceElevated,
                labelColor = AlRaadColors.TextSecondary,
            ),
    )
}

@Composable
fun AlRaadSearchPill(
    hint: String,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(AlRaadShapes.Pill)
                .background(AlRaadColors.SurfaceElevated)
                .clickable { onClick() }
                .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(hint, color = AlRaadColors.TextSecondary, style = MaterialTheme.typography.bodyLarge) }
}
