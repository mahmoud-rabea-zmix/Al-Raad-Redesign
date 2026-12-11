package com.alraad.feature.addons

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alraad.core.addon.AddonHomeSection
import com.alraad.core.addon.AddonItem

/** One card as the add-on rows draw it. */
data class AddonCard(
    val title: String,
    val poster: String?,
    val meta: String,
)

/** A card for one item: no card without a title, and no empty poster string. */
fun cardOf(
    item: AddonItem,
    addonName: String,
): AddonCard =
    AddonCard(
        title = item.title.trim(),
        poster = item.poster?.trim()?.takeIf { it.isNotEmpty() },
        meta =
            listOfNotNull(
                item.year?.trim()?.takeIf { it.isNotEmpty() },
                addonName.trim().takeIf { it.isNotEmpty() },
            ).joinToString(" • "),
    )

/** The cards of one row, in order, skipping anything the add-on left without a title. */
fun cardsOf(section: AddonHomeSection): List<AddonCard> =
    section.items.filter { it.title.isNotBlank() }.map { item -> cardOf(item, section.addonName) }

/** The rows the enabled add-ons built, one horizontal rail each. */
@Composable
fun AddonHomeRows(
    sections: List<AddonHomeSection>,
    onItemClick: (String, AddonItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        sections.forEach { section ->
            val shown = section.items.filter { it.title.isNotBlank() }
            if (shown.isNotEmpty()) {
                Column {
                    Text(section.title, style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shown) { item ->
                            AddonPosterCard(
                                card = cardOf(item, section.addonName),
                                onClick = { onItemClick(section.addonId, item) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddonPosterCard(
    card: AddonCard,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.width(150.dp).clickable(onClick = onClick)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AsyncImage(
                model =
                    ImageRequest
                        .Builder(LocalContext.current)
                        .data(card.poster)
                        .crossfade(true)
                        .build(),
                contentDescription = card.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = card.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (card.meta.isNotBlank()) {
            Text(
                text = card.meta,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
