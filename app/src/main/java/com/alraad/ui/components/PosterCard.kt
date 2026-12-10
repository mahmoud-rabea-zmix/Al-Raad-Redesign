package com.alraad.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.core.designsystem.theme.AlRaadShapes
import com.alraad.feature.library.ui.RefreshState

/**
 * The optional parts of a [PosterCard]: the play badge, a corner badge
 * ("1080p", "NEW", "DRM") and the Library refresh button. Grouped so the card
 * itself keeps a short parameter list.
 */
data class PosterCardExtras(
    val showPlayBadge: Boolean = true,
    // e.g. "1080p", "NEW", "DRM"
    val badgeText: String? = null,
    // Library refresh: null hides the button (items without a source page).
    val refreshState: RefreshState? = null,
    val onRefresh: (() -> Unit)? = null,
)

/**
 * Coil poster card — 16:9, 16dp radius, gradient overlay, press scale 0.97.
 * Use in Home rails + Library grid. Same component, two sizes.
 */
@Composable
fun PosterCard(
    title: String,
    meta: String,
    posterUrl: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    extras: PosterCardExtras = PosterCardExtras(),
) {
    val showPlayBadge = extras.showPlayBadge
    val badgeText = extras.badgeText
    val refreshState = extras.refreshState
    val onRefresh = extras.onRefresh
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, label = "posterScale")

    Column(
        modifier =
            modifier
                .scale(scale)
                .clip(AlRaadShapes.Card)
                .background(AlRaadColors.Surface)
                .clickable(interactionSource = interaction, indication = null) { onClick() },
    ) {
        PosterImageBox(
            title = title,
            posterUrl = posterUrl,
            showPlayBadge = showPlayBadge,
            badgeText = badgeText,
            refreshState = refreshState,
            onRefresh = onRefresh,
        )
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text(meta, style = MaterialTheme.typography.labelSmall, color = AlRaadColors.TextSecondary, maxLines = 1)
        }
    }
}

@Composable
private fun PosterImageBox(
    title: String,
    posterUrl: String?,
    showPlayBadge: Boolean,
    badgeText: String?,
    refreshState: RefreshState?,
    onRefresh: (() -> Unit)?,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(AlRaadShapes.Poster),
    ) {
        AsyncImage(
            model =
                ImageRequest
                    .Builder(LocalContext.current)
                    .data(posterUrl)
                    .crossfade(true)
                    .build(),
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize(),
        )
        // Gradient: transparent -> #CC0B0F14 bottom
        Box(
            modifier =
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xCC0B0F14)),
                        ),
                    ),
        )
        // Play badge — bottom-start (auto-mirrors in RTL)
        if (showPlayBadge) {
            PlayBadge(modifier = Modifier.align(Alignment.BottomStart))
        }
        // Quality / DRM badge — top-end
        if (badgeText != null) {
            QualityBadge(badgeText = badgeText, modifier = Modifier.align(Alignment.TopEnd))
        }
        // Library refresh — top-start; the nested click consumes the tap
        // so it never triggers the card's play onClick.
        if (onRefresh != null) {
            RefreshButton(
                state = refreshState,
                onClick = onRefresh,
                modifier = Modifier.align(Alignment.TopStart),
            )
        }
    }
}

/**
 * Library refresh button. Null state means idle (gold icon); refreshing
 * spins, success shows a green check, failure shows a red icon (retry).
 */
@Composable
private fun RefreshButton(
    state: RefreshState?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier
                .padding(8.dp)
                .size(32.dp)
                .clip(CircleShape)
                .background(Color(0xCC000000))
                .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            RefreshState.REFRESHING -> {
                CircularProgressIndicator(
                    color = AlRaadColors.AccentGold,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            }
            RefreshState.SUCCESS -> {
                Icon(Icons.Default.Check, null, tint = AlRaadColors.Success, modifier = Modifier.size(18.dp))
            }
            RefreshState.FAILED -> {
                Icon(Icons.Default.Refresh, null, tint = AlRaadColors.Error, modifier = Modifier.size(18.dp))
            }
            null -> {
                Icon(Icons.Default.Refresh, null, tint = AlRaadColors.AccentGold, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun PlayBadge(modifier: Modifier = Modifier) {
    Box(
        modifier =
            modifier
                .padding(10.dp)
                .size(36.dp)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(AlRaadColors.Primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun QualityBadge(
    badgeText: String,
    modifier: Modifier = Modifier,
) {
    androidx.compose.material3.Surface(
        modifier = modifier.padding(8.dp),
        color = if (badgeText.contains("DRM", ignoreCase = true)) AlRaadColors.Error else Color(0xCC000000),
        shape = AlRaadShapes.Chip,
    ) {
        Text(
            text = badgeText,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
