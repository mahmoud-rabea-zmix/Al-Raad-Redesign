package com.alraad.feature.addons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.addon.AddonBrowse
import com.alraad.core.addon.AddonFunction
import com.alraad.core.addon.AddonHomeSection
import com.alraad.core.addon.AddonRunResult
import com.alraad.core.addon.AddonRuntime
import com.alraad.core.addon.AddonsRepository
import com.alraad.core.addon.InstalledAddon
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The home screen's add-on part: the rows the enabled add-ons built, and what went wrong. */
data class AddonBrowseState(
    val loading: Boolean = true,
    val sections: List<AddonHomeSection> = emptyList(),
    val addonCount: Int = 0,
    val errors: List<String> = emptyList(),
)

/**
 * Asks every enabled add-on for its home rows. Reloads when the set of enabled add-ons changes, so
 * installing, updating, disabling or deleting one shows up on the home screen without a restart.
 */
@HiltViewModel
class AddonBrowseViewModel
    @Inject
    constructor(
        private val repository: AddonsRepository,
        private val runtime: AddonRuntime,
    ) : ViewModel() {
        private val loading = MutableStateFlow(true)
        private val results = MutableStateFlow<Map<String, AddonRunResult>>(emptyMap())
        private val addons = MutableStateFlow<List<InstalledAddon>>(emptyList())

        val state: StateFlow<AddonBrowseState> =
            combine(addons, results, loading) { installed, runs, isLoading ->
                AddonBrowseState(
                    loading = isLoading,
                    sections = AddonBrowse.sections(installed, runs),
                    addonCount = installed.size,
                    errors =
                        installed.mapNotNull { addon ->
                            (runs[addon.id] as? AddonRunResult.Failure)?.let { "${addon.name}: ${it.message}" }
                        },
                )
            }.stateIn(viewModelScope, SharingStarted.Eagerly, AddonBrowseState())

        init {
            viewModelScope.launch {
                repository
                    .observeAddons()
                    .map { list -> list.filter { it.enabled }.map { it.id to it.version } }
                    .distinctUntilChanged()
                    .collect { load() }
            }
        }

        fun refresh() {
            viewModelScope.launch { load() }
        }

        private suspend fun load() {
            loading.value = true
            val enabled = repository.observeAddons().first().filter { it.enabled }
            addons.value = enabled
            results.value = enabled.associate { addon -> addon.id to runtime.run(addon, AddonFunction.HOME, "") }
            loading.value = false
        }
    }
