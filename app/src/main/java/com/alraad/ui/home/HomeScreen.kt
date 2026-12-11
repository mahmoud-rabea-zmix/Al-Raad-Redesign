package com.alraad.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.alraad.app.R
import com.alraad.core.addon.AddonHomeSection
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.feature.addons.AddonHomeRows
import com.alraad.ui.components.AlRaadPrimaryButton
import com.alraad.ui.components.PosterCard
import com.alraad.ui.library.LibraryItem

/**
 * Home screen per docs/DESIGN.md: logo + search pill on top, a big featured
 * hero card, then horizontal poster rails below it. Data comes from the saved
 * streams (LibraryViewModel); nothing here touches playback, the sniffer or Room.
 */
@Composable
fun RedesignedHomeScreen(
    items: List<LibraryItem>,
    onItemClick: (LibraryItem) -> Unit,
    onOpenBrowser: () -> Unit,
    onSearch: () -> Unit,
    addonSections: List<AddonHomeSection> = emptyList(),
    addonLoading: Boolean = false,
    onAddonItemClick: (String, String) -> Unit = { _, _ -> },
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Top bar: logo + search pill
        item { HomeTopBar(onSearch = onSearch) }

        if (items.isEmpty() && addonSections.isEmpty()) {
            item { HomeEmptyState(onOpenBrowser = onOpenBrowser) }
        } else if (items.isNotEmpty()) {
            // Hero: big featured card (first saved stream)
            item { HomeHeroSection(item = items.first(), onItemClick = onItemClick) }
            // Rail: continue watching
            item { HomeContinueWatchingRail(items = items, onItemClick = onItemClick) }
        }

        // The rows the enabled add-ons built, under the saved streams.
        if (addonSections.isNotEmpty()) {
            item {
                AddonHomeRows(
                    sections = addonSections,
                    onItemClick = { addonId, item -> onAddonItemClick(addonId, item.url) },
                )
            }
        } else if (addonLoading && items.isEmpty()) {
            item {
                Text("بنجهّز الإضافات…", color = AlRaadColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun HomeTopBar(onSearch: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Logo mark: white bolt on a Primary disc, next to the wordmark.
        Box(
            modifier =
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AlRaadColors.Primary),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_logo_bolt),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            "الرعد",
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.weight(1f),
        )
        OutlinedButton(
            onClick = onSearch,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.height(48.dp),
        ) {
            Icon(Icons.Default.Search, null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("ابحث")
        }
    }
}

@Composable
private fun HomeEmptyState(onOpenBrowser: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Default.MovieFilter,
            null,
            tint = AlRaadColors.TextSecondary,
            modifier = Modifier.size(72.dp),
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text("لا توجد مقاطع محفوظة بعد", style = MaterialTheme.typography.titleLarge)
        Text("تصفّح واحفظ الفيديوهات لتظهر هنا", color = AlRaadColors.TextSecondary)
        Spacer(modifier = Modifier.height(16.dp))
        AlRaadPrimaryButton("افتح المتصفح", onClick = onOpenBrowser)
    }
}

@Composable
private fun HomeHeroSection(
    item: LibraryItem,
    onItemClick: (LibraryItem) -> Unit,
) {
    Column {
        Text("الأبرز", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(8.dp))
        PosterCard(
            title = item.title,
            meta = item.meta,
            posterUrl = item.posterUrl,
            onClick = { onItemClick(item) },
        )
    }
}

@Composable
private fun HomeContinueWatchingRail(
    items: List<LibraryItem>,
    onItemClick: (LibraryItem) -> Unit,
) {
    Column {
        Text("متابعة المشاهدة", style = MaterialTheme.typography.headlineSmall)
        Spacer(modifier = Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items) { item ->
                PosterCard(
                    title = item.title,
                    meta = item.meta,
                    posterUrl = item.posterUrl,
                    onClick = { onItemClick(item) },
                    modifier = Modifier.width(160.dp),
                )
            }
        }
    }
}
