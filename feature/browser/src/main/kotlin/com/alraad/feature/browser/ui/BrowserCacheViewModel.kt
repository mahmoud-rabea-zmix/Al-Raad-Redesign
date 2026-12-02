package com.alraad.feature.browser.ui

import androidx.lifecycle.ViewModel
import com.alraad.feature.browser.tabs.TabManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/**
 * Settings-only entry point for clearing the browser cache. A separate ViewModel keeps the
 * Settings screen from instantiating a second [BrowserViewModel] (and its capture state).
 */
@HiltViewModel
class BrowserCacheViewModel
    @Inject
    constructor(
        private val tabManager: TabManager,
    ) : ViewModel() {
        fun clearBrowserCache() {
            tabManager.existingWebViewPool()?.clearAllCaches()
        }
    }
