package com.alraad.feature.browser.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.feature.browser.sniffer.NetworkRequest
import com.alraad.feature.browser.sniffer.NetworkRequestStore
import com.alraad.feature.browser.sniffer.NetworkRequestType
import com.alraad.feature.browser.tabs.TabManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * Network tab: the current tab's requests, searchable and filterable by type.
 * Requests from other tabs never leak in; the store itself is tab-agnostic.
 */
@HiltViewModel
class NetworkViewModel
    @Inject
    constructor(
        private val networkRequestStore: NetworkRequestStore,
        tabManager: TabManager,
    ) : ViewModel() {
        val searchQuery = MutableStateFlow("")
        val typeFilter = MutableStateFlow<NetworkRequestType?>(null)

        private val activeTabId: StateFlow<String?> =
            tabManager.state
                .map { it.activeTabId }
                .stateIn(viewModelScope, SharingStarted.Eagerly, tabManager.state.value.activeTabId)

        private val tabRequests: StateFlow<List<NetworkRequest>> =
            combine(networkRequestStore.requests, activeTabId) { requests, tabId ->
                if (tabId == null) requests else requests.filter { it.tabId == tabId }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        val visibleRequests: StateFlow<List<NetworkRequest>> =
            combine(tabRequests, searchQuery, typeFilter) { requests, query, type ->
                val byType = if (type == null) requests else requests.filter { it.type == type }
                val needle = query.trim()
                if (needle.isEmpty()) {
                    byType
                } else {
                    byType.filter { it.url.contains(needle, ignoreCase = true) }
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        val totalCount: StateFlow<Int> =
            tabRequests
                .map { it.size }
                .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

        fun clear() = networkRequestStore.clear()
    }
