package com.alraad.feature.addons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.addon.AddonBrowse
import com.alraad.core.addon.AddonFunction
import com.alraad.core.addon.AddonRunResult
import com.alraad.core.addon.AddonRuntime
import com.alraad.core.addon.AddonSearchSection
import com.alraad.core.addon.AddonsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the search screen shows: the query, each add-on's results, and what went wrong. */
data class AddonSearchState(
    val query: String = "",
    val searching: Boolean = false,
    val searched: Boolean = false,
    val sections: List<AddonSearchSection> = emptyList(),
    val addonCount: Int = 0,
    val errors: List<String> = emptyList(),
) {
    /** True when a search finished and no add-on found anything. */
    val empty: Boolean get() = searched && !searching && sections.isEmpty()
}

/**
 * Searches the add-ons the user installed and enabled, instead of sending the query to a search
 * engine. Each add-on answers with its own items, so the results stay grouped by add-on and a tap
 * opens that add-on's own detail page.
 */
@HiltViewModel
class AddonSearchViewModel
    @Inject
    constructor(
        private val repository: AddonsRepository,
        private val runtime: AddonRuntime,
    ) : ViewModel() {
        private val current = MutableStateFlow(AddonSearchState())

        val state: StateFlow<AddonSearchState> = current.asStateFlow()

        init {
            // The hint before the first search says whether there is anything to search at all.
            viewModelScope.launch {
                val enabled = repository.observeAddons().first().count { it.enabled }
                current.value = current.value.copy(addonCount = enabled)
            }
        }

        fun editQuery(text: String) {
            current.value = current.value.copy(query = text)
        }

        fun search() {
            val term = current.value.query.trim()
            if (term.isEmpty()) {
                current.value = current.value.copy(searching = false, searched = false, sections = emptyList())
                return
            }
            viewModelScope.launch {
                current.value = current.value.copy(searching = true, searched = true, errors = emptyList())
                val enabled = repository.observeAddons().first().filter { it.enabled }
                val results = mutableMapOf<String, AddonRunResult>()
                for (addon in enabled) {
                    // One add-on at a time: each run owns a hidden page, and a slow site must not
                    // hold up the answers of the add-ons after it.
                    results[addon.id] = runtime.run(addon, AddonFunction.SEARCH, term)
                }
                current.value =
                    current.value.copy(
                        searching = false,
                        sections = AddonBrowse.searchSections(enabled, results),
                        addonCount = enabled.size,
                        errors =
                            enabled.mapNotNull { addon ->
                                (results[addon.id] as? AddonRunResult.Failure)?.let { "${addon.name}: ${it.message}" }
                            },
                    )
            }
        }
    }
