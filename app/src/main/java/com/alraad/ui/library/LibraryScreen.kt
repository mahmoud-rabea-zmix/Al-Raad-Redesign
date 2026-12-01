package com.alraad.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MovieFilter
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.alraad.ui.components.AlRaadCard
import com.alraad.ui.components.AlRaadChip
import com.alraad.ui.components.AlRaadPrimaryButton
import com.alraad.ui.theme.AlRaadColors

data class LibraryItem(val id: String, val title: String, val meta: String, val posterUrl: String? = null)

@Composable
fun RedesignedLibraryScreen(
    items: List<LibraryItem>,
    onItemClick: (LibraryItem) -> Unit,
    onOpenBrowser: () -> Unit,
    onSearch: () -> Unit
) {
    var filter by remember { mutableStateOf("All") }
    val filters = listOf("All", "Movies", "Series", "Downloads", "History")
    val filtered = if (filter == "All") items else items.filter { it.meta.contains(filter, ignoreCase = true) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Library", style = MaterialTheme.typography.displayLarge)
        Spacer(modifier = Modifier.height(12.dp))
        // Search pill
        OutlinedButton(onClick = onSearch, modifier = Modifier.fillMaxWidth().height(52.dp), shape = androidx.compose.foundation.shape.RoundedCornerShape(999.dp)) {
            Icon(Icons.Default.Search, null); Spacer(modifier = Modifier.width(8.dp)); Text("Search library")
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            filters.forEach { f -> AlRaadChip(f, f == filter) { filter = f } }
        }
        Spacer(modifier = Modifier.height(16.dp))
        if (filtered.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Icon(Icons.Default.MovieFilter, null, tint = AlRaadColors.TextSecondary, modifier = Modifier.size(72.dp))
                Spacer(modifier = Modifier.height(16.dp))
                Text("No items yet", style = MaterialTheme.typography.titleLarge)
                Text("Browse and save videos to see them here", color = AlRaadColors.TextSecondary)
                Spacer(modifier = Modifier.height(16.dp))
                AlRaadPrimaryButton("Open Browser", onClick = onOpenBrowser)
            }
        } else {
            LazyVerticalGrid(columns = GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(filtered) { item ->
                    AlRaadCard(onClick = { onItemClick(item) }) {
                        // Poster placeholder — load with Coil in real app, 16:9
                        Box(modifier = Modifier.fillMaxWidth().height(140.dp)) {
                            Text("▶", modifier = Modifier.align(Alignment.Center), style = MaterialTheme.typography.displayLarge)
                        }
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            Text(item.meta, color = AlRaadColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
