package com.alraad.feature.browser.tabs

import android.content.Context
import androidx.annotation.VisibleForTesting
import com.alraad.feature.browser.ui.BrowserWebViewPool
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

data class BrowserTab(
    val id: String,
    val url: String,
    val title: String = "",
)

data class TabState(
    val tabs: List<BrowserTab> = emptyList(),
    val activeTabId: String? = null,
)

@Singleton
class TabManager
    @Inject
    constructor(
        @ApplicationContext private val context: Context?,
    ) {
        // Null in unit tests (direct construction): persistence simply no-ops there.
        // Not @Inject: Hilt must see exactly one injected constructor.
        constructor() : this(null)

        private val _state = MutableStateFlow(TabState())

        @Volatile
        private var retainedWebViewPool: BrowserWebViewPool? = null

        init {
            restoreTabs()
        }

        /** Process-scoped pool: survives BrowserScreen disposal while section navigation occurs. */
        fun webViewPool(context: Context): BrowserWebViewPool =
            retainedWebViewPool ?: synchronized(this) {
                retainedWebViewPool ?: BrowserWebViewPool(context.applicationContext).also {
                    retainedWebViewPool = it
                }
            }

        /** The pool only exists once the browser has opened; null before that. */
        fun existingWebViewPool(): BrowserWebViewPool? = retainedWebViewPool

        val state: StateFlow<TabState> = _state.asStateFlow()

        /** androidTest isolation: clears all tabs between instrumented tests. */
        @VisibleForTesting
        fun reset() {
            retainedWebViewPool?.clear()
            _state.value = TabState()
            context?.getSharedPreferences(TABS_PREFS, Context.MODE_PRIVATE)?.edit()?.clear()?.apply()
        }

        fun openTab(url: String = "about:blank"): BrowserTab {
            val tab = BrowserTab(id = UUID.randomUUID().toString(), url = url)
            _state.update { it.copy(tabs = it.tabs + tab, activeTabId = tab.id) }
            persistTabs()
            return tab
        }

        fun closeTab(id: String) {
            retainedWebViewPool?.release(id)
            _state.update { state ->
                val remaining = state.tabs.filterNot { it.id == id }
                val newActive =
                    if (state.activeTabId == id) remaining.lastOrNull()?.id else state.activeTabId
                state.copy(tabs = remaining, activeTabId = newActive)
            }
            persistTabs()
        }

        fun switchTo(id: String) {
            _state.update { state ->
                if (state.tabs.any { it.id == id }) state.copy(activeTabId = id) else state
            }
            persistTabs()
        }

        fun updateTab(
            id: String,
            url: String? = null,
            title: String? = null,
        ) {
            _state.update { state ->
                state.copy(
                    tabs =
                        state.tabs.map {
                            if (it.id == id) it.copy(url = url ?: it.url, title = title ?: it.title) else it
                        },
                )
            }
            persistTabs()
        }

        /** Tabs + active tab survive a killed process; the WebViews reload their URLs. */
        private fun persistTabs() {
            val ctx = context ?: return
            val tabs = JSONArray()
            _state.value.tabs.forEach { tab ->
                tabs.put(
                    JSONObject().apply {
                        put("id", tab.id)
                        put("url", tab.url)
                        put("title", tab.title)
                    },
                )
            }
            val root =
                JSONObject().apply {
                    put("tabs", tabs)
                    _state.value.activeTabId?.let { put("activeTabId", it) }
                }
            ctx.getSharedPreferences(TABS_PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TABS, root.toString()).apply()
        }

        private fun restoreTabs() {
            val ctx = context ?: return
            val raw = ctx.getSharedPreferences(TABS_PREFS, Context.MODE_PRIVATE).getString(KEY_TABS, null) ?: return
            runCatching {
                val root = JSONObject(raw)
                val array = root.getJSONArray("tabs")
                val tabs =
                    List(array.length()) { index ->
                        val json = array.getJSONObject(index)
                        BrowserTab(
                            id = json.getString("id"),
                            url = json.getString("url"),
                            title = json.optString("title", ""),
                        )
                    }
                val savedActive = root.optString("activeTabId", null)
                val activeId = savedActive?.takeIf { id -> tabs.any { it.id == id } }
                _state.value = TabState(tabs = tabs, activeTabId = activeId ?: tabs.lastOrNull()?.id)
            }
        }

        private companion object {
            const val TABS_PREFS = "alraad_tabs"
            const val KEY_TABS = "tabs"
        }
    }
