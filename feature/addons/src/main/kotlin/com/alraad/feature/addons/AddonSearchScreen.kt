package com.alraad.feature.addons

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.alraad.core.addon.AddonItem
import com.alraad.core.addon.AddonSearchSection

/**
 * The search screen: what the user typed goes to the add-ons they installed, not to a search
 * engine. Results stay grouped by add-on, and tapping one opens that add-on's detail page.
 */
@Composable
fun AddonSearchScreen(
    state: AddonSearchState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onItemClick: (String, AddonItem) -> Unit,
    onOpenBrowser: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxSize()) {
        SearchField(state = state, onQueryChange = onQueryChange, onSearch = onSearch, onBack = onBack)
        when {
            state.searching -> Loading()
            state.empty -> NoResults(state = state, onOpenBrowser = onOpenBrowser)
            state.sections.isNotEmpty() -> Results(state = state, onItemClick = onItemClick)
            else -> Hint(addonCount = state.addonCount)
        }
    }
}

@Composable
private fun SearchField(
    state: AddonSearchState,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
        }
        OutlinedTextField(
            value = state.query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f).padding(end = 8.dp).focusRequester(focus),
            singleLine = true,
            placeholder = { Text("اكتب اسم فيلم أو مسلسل") },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            trailingIcon = {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Default.Search, contentDescription = "بحث")
                }
            },
        )
    }
}

@Composable
private fun Loading() {
    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun Hint(addonCount: Int) {
    Column(modifier = Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("البحث جوه الإضافات", style = MaterialTheme.typography.titleMedium)
        Text(
            text =
                if (addonCount > 0) {
                    "اكتب الاسم واضغط بحث، والنتايج هتيجي من الإضافات المفعّلة عندك."
                } else {
                    "مفيش إضافات مفعّلة. فعّل إضافة من قسم الإضافات الأول."
                },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun NoResults(
    state: AddonSearchState,
    onOpenBrowser: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مفيش نتايج لـ «${state.query.trim()}»", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "جرّب اسم تاني، أو افتح المتصفح ودوّر براحتك.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Errors(state.errors)
        Text(
            text = "افتح المتصفح",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.clickable(onClick = onOpenBrowser).padding(vertical = 4.dp),
        )
    }
}

@Composable
private fun Errors(errors: List<String>) {
    errors.forEach { line ->
        Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun Results(
    state: AddonSearchState,
    onItemClick: (String, AddonItem) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        state.sections.forEach { section ->
            sectionHeader(section)
            items(items = section.items, key = { item -> section.addonId + item.url }) { item ->
                SearchResultCard(item = item, addonName = section.addonName, onClick = { onItemClick(section.addonId, item) })
            }
        }
        if (state.errors.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { Errors(state.errors) }
        }
    }
}

private fun LazyGridScope.sectionHeader(section: AddonSearchSection) {
    item(span = { GridItemSpan(maxLineSpan) }, key = "header-" + section.addonId) {
        Text(section.addonName, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SearchResultCard(
    item: AddonItem,
    addonName: String,
    onClick: () -> Unit,
) {
    Column(modifier = Modifier.clickable(onClick = onClick)) {
        Box(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            val poster = item.poster?.trim().orEmpty()
            if (poster.isNotEmpty()) {
                AsyncImage(
                    model =
                        ImageRequest
                            .Builder(LocalContext.current)
                            .data(poster)
                            .crossfade(true)
                            .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = addonName,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
