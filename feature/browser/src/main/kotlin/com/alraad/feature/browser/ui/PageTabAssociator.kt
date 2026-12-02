package com.alraad.feature.browser.ui

@Suppress("TooManyFunctions")
class PageTabAssociator {
    private val pendingNavigationTabs = mutableListOf<Pair<String, String>>()
    private val pageTabIds =
        object : LinkedHashMap<String, String>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_PAGE_MAPPINGS
        }

    // Per tab: the last tab.url already applied to its WebView (app-issued load or a finished page).
    private val syncedTabUrls = mutableMapOf<String, String>()
    private var lastBoundTabId: String? = null

    @Synchronized
    fun shouldLoad(
        tabId: String,
        tabUrl: String,
        webViewUrl: String?,
    ): Boolean {
        // A fresh WebView is already blank. Loading about:blank into it would add a real history entry,
        // so Back on the first real page would stop on a blank page instead of returning to search.
        if (tabUrl == BLANK_URL && webViewUrl == null) return false
        return tabUrl.isNotBlank() && tabUrl != webViewUrl && syncedTabUrls[tabId] != tabUrl
    }

    @Synchronized
    fun recordRequest(
        tabId: String,
        tabUrl: String,
    ) {
        pageTabIds.entries.removeAll { it.value == tabId }
        // One WebView has one in-flight top-level navigation per tab. Repeated
        // address-bar / shouldOverride callbacks must not leave stale pending owners.
        pendingNavigationTabs.removeAll { it.second == tabId }
        pendingNavigationTabs.add(tabUrl to tabId)
        if (pendingNavigationTabs.size > MAX_PENDING_NAVIGATIONS) pendingNavigationTabs.removeAt(0)
    }

    /**
     * The app issued a load for [tabUrl]. Navigations that start inside the WebView (link, history,
     * script) are not recorded here, so a stale tab URL is never replayed over them.
     */
    @Synchronized
    fun markLoadIssued(
        tabId: String,
        tabUrl: String,
    ) {
        syncedTabUrls[tabId] = tabUrl
    }

    /**
     * [tabId]'s own WebView finished [url]. The caller passes the tab that owns that WebView, not a
     * URL lookup, so two tabs on the same URL stay independent. The tab URL follows this page.
     */
    @Synchronized
    fun markPageFinished(
        tabId: String,
        url: String,
    ) {
        syncedTabUrls[tabId] = url
    }

    /** Forget what was applied to [tabId]'s WebView, e.g. when the tab returns to the blank search state. */
    @Synchronized
    fun resetSynced(tabId: String) {
        syncedTabUrls.remove(tabId)
    }

    /** Remove navigation and page ownership state for tabs that have been closed. */
    @Synchronized
    fun retainTabs(activeTabIds: Set<String>) {
        pendingNavigationTabs.removeAll { it.second !in activeTabIds }
        pageTabIds.entries.removeAll { it.value !in activeTabIds }
        if (lastBoundTabId !in activeTabIds) lastBoundTabId = null
        syncedTabUrls.keys.removeAll { it !in activeTabIds }
    }

    @Synchronized
    fun onPageStartedWithContext(
        url: String,
        activeTabId: String?,
    ): PageStartAssociation {
        // Resource callbacks can race ahead of onPageStarted. Resolve an exact
        // pending navigation without consuming it; the start callback binds it.
        val pendingMatch = pendingNavigationTabs.lastOrNull { it.first == url }
        val displacedRedirect = pendingMatch == null && pendingNavigationTabs.isNotEmpty()
        val ownerTabId =
            when {
                pendingMatch != null -> pendingMatch.second
                displacedRedirect -> lastBoundTabId
                lastBoundTabId != null && lastBoundTabId != activeTabId -> lastBoundTabId
                else -> activeTabId
            }
        val startsNewNavigation = pendingMatch != null || (lastBoundTabId == null && ownerTabId == activeTabId)
        if (pendingMatch != null) {
            pendingNavigationTabs.removeAll { it.first == url && it.second == pendingMatch.second }
        }
        if (ownerTabId != null) {
            if (startsNewNavigation) pageTabIds.entries.removeAll { it.value == ownerTabId }
            pageTabIds[url] = ownerTabId
            lastBoundTabId = ownerTabId
        }
        return PageStartAssociation(ownerTabId, startsNewNavigation)
    }

    /** Restore ownership for a retained document after BrowserScreen is recreated. */
    @Synchronized
    fun restoreCurrentPage(
        tabId: String,
        url: String,
    ) {
        if (url.isBlank() || url == "about:blank") return
        pageTabIds[url] = tabId
        lastBoundTabId = tabId
    }

    @Synchronized
    fun onPageFinished(url: String): String? = pageTabIds[url]

    /**
     * The page most recently associated with [tabId]. A client attached to an already-loaded
     * WebView (screen re-entry) has no page URL of its own until the next navigation; this lets
     * its observations keep the page they belong to instead of being dropped.
     */
    @Synchronized
    fun currentPageForTab(tabId: String): String? = pageTabIds.entries.lastOrNull { it.value == tabId }?.key

    /** Remember [pageUrl] as [tabId]'s page when no mapping exists yet. */
    @Synchronized
    fun rememberPage(
        tabId: String,
        pageUrl: String,
    ) {
        if (pageUrl.isBlank() || pageUrl == "about:blank") return
        if (pageTabIds[pageUrl] == null) pageTabIds[pageUrl] = tabId
    }

    @Synchronized
    fun tabIdForPage(url: String?): String? =
        url?.let { pendingNavigationTabs.lastOrNull { pending -> pending.first == it }?.second ?: pageTabIds[it] }

    private companion object {
        const val MAX_PAGE_MAPPINGS = 256
        const val BLANK_URL = "about:blank"
        const val MAX_PENDING_NAVIGATIONS = 64
    }
}

data class PageStartAssociation(
    val tabId: String?,
    val startsNewNavigation: Boolean,
)
