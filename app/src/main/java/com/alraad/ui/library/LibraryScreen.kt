package com.alraad.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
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
import androidx.compose.ui.unit.dp
import com.alraad.core.designsystem.theme.AlRaadColors
import com.alraad.feature.library.ui.RefreshState
import com.alraad.ui.components.AlRaadChip
import com.alraad.ui.components.AlRaadPrimaryButton
import com.alraad.ui.components.PosterCard
import com.alraad.ui.components.PosterCardExtras

@Composable
fun RedesignedLibraryScreen(
    items: List<LibraryItem>,
    onItemClick: (LibraryItem) -> Unit,
    onOpenBrowser: () -> Unit,
    onSearch: () -> Unit,
    // Library refresh: per-item states keyed by LibraryItem.id.
    onRefresh: ((LibraryItem) -> Unit)? = null,
    refreshStates: Map<String, RefreshState> = emptyMap(),
) {
    var filter by remember { mutableStateOf("All") }
    // Filter keys stay English (they are matched against stream meta); labels are Arabic.
    val filters =
        listOf(
            "All" to "الكل",
            "Movies" to "الأفلام",
            "Series" to "المسلسلات",
            "Downloads" to "التنزيلات",
            "History" to "السجل",
        )
    val filtered = if (filter == "All") items else items.filter { it.meta.contains(filter, ignoreCase = true) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("المكتبة", style = MaterialTheme.typography.displayLarge)
        Spacer(modifier = Modifier.height(12.dp))
        // Search pill
        OutlinedButton(onClick = onSearch, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(999.dp)) {
            Icon(Icons.Default.Search, null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("ابحث في المكتبة")
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { (key, label) -> AlRaadChip(label, key == filter) { filter = key } }
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (filtered.isEmpty()) {
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Default.MovieFilter, null, tint = AlRaadColors.TextSecondary, modifier = Modifier.size(72.dp))
                Spacer(modifier = Modifier.height(16.dp))
                // Keep the "مقاطع محفوظة" wording: the UI test asserts this empty state.
                Text("لا توجد مقاطع محفوظة بعد", style = MaterialTheme.typography.titleLarge)
                Text("تصفّح واحفظ الفيديوهات لتظهر هنا", color = AlRaadColors.TextSecondary)
                Spacer(modifier = Modifier.height(16.dp))
                AlRaadPrimaryButton("افتح المتصفح", onClick = onOpenBrowser)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(filtered) { item ->
                    LibraryPosterItem(
                        item = item,
                        refreshState = refreshStates[item.id],
                        onRefresh = onRefresh,
                        onItemClick = onItemClick,
                    )
                }
            }
        }
    }
}

/** One poster in the Library grid, with its own refresh button when the item has a source page. */
@Composable
private fun LibraryPosterItem(
    item: LibraryItem,
    refreshState: RefreshState?,
    onRefresh: ((LibraryItem) -> Unit)?,
    onItemClick: (LibraryItem) -> Unit,
) {
    PosterCard(
        title = item.title,
        meta = item.meta,
        posterUrl = item.posterUrl,
        onClick = { onItemClick(item) },
        extras =
            PosterCardExtras(
                refreshState = refreshState,
                onRefresh = if (item.canRefresh) onRefresh?.let { refresh -> { refresh(item) } } else null,
            ),
    )
}
