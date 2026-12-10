package com.alraad.feature.browser.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.Bookmark
import com.alraad.core.common.contracts.BookmarksRepository
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.HistoryEntry
import com.alraad.core.common.contracts.HistoryRepository
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.common.contracts.REFRESH_TAB_ID
import com.alraad.core.common.contracts.REMOTE_TAB_PREFIX
import com.alraad.core.common.contracts.SettingsRepository
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamResolver
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.SubtitleTrack
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.contracts.UserScriptRepository
import com.alraad.core.common.contracts.UserScriptStorage
import com.alraad.feature.browser.actions.StreamActions
import com.alraad.feature.browser.sniffer.M3u8VariantFetcher
import com.alraad.feature.browser.sniffer.StreamObservationListener
import com.alraad.feature.browser.sniffer.StreamPreflight
import com.alraad.feature.browser.sniffer.SubtitleSniffer
import com.alraad.feature.browser.sniffer.streamIdentityKey
import com.alraad.feature.browser.tabs.TabManager
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val MAX_STREAMS_PER_TAB = 300
private const val MAX_PREFLIGHT_CANDIDATES = 3
private const val MAX_PAGE_URLS_PER_TAB = 12
private const val MAX_SUBTITLES_PER_TAB = 100
private const val MAX_PENDING_STREAMS_PER_TAB = 20

/** A new tap burst after this long quiet counts as a new capture session. */
private const val SESSION_QUIET_MS = 2_000L

@Suppress("LongParameterList", "TooManyFunctions") // Hilt-injected collaborators; grouping would obscure the graph
@HiltViewModel
class BrowserViewModel
    @Inject
    constructor(
        val tabManager: TabManager,
        val webViewIntegration: WebViewIntegrationHelper,
        val diagnosticsLogger: DiagnosticsLogger,
        val sniffer: com.alraad.feature.browser.sniffer.StreamSniffer,
        val subtitleSniffer: SubtitleSniffer,
        private val streamActions: StreamActions,
        private val streamResolver: StreamResolver,
        settingsRepository: SettingsRepository,
        userScriptRepository: UserScriptRepository,
        val userScriptReportStore: UserScriptReportStore,
        val userScriptStorage: UserScriptStorage,
        private val historyRepository: HistoryRepository,
        private val bookmarksRepository: BookmarksRepository,
    ) : ViewModel() {
        val settings: StateFlow<AppSettings> =
            settingsRepository.observeSettings()
                .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

        /** User scripts, for injection into browsed pages (never hidden views). */
        val userScripts: StateFlow<List<UserScript>> =
            userScriptRepository.observeScripts()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        /** Current-page streams, isolated by the tab that owns the originating document. */
        private val streamsByTab =
            kotlinx.coroutines.flow.MutableStateFlow<Map<String, List<DetectedStreamItem>>>(emptyMap())
        private val currentPageUrlsByTab =
            kotlinx.coroutines.flow.MutableStateFlow<Map<String, Set<String>>>(emptyMap())

        /**
         * Streams observed before their page was recorded (network callbacks
         * race the UI-thread page-start): held briefly, like subtitles, and
         * attached when the page arrives instead of dropped.
         */
        private val pendingStreamsByTab =
            kotlinx.coroutines.flow.MutableStateFlow<Map<String, List<DetectedStreamItem>>>(emptyMap())

        /** HLS masters already checked for variants, by stream identity key. */
        private val variantFetchAttempted = mutableSetOf<String>()

        /** Playlist-variant fetch, overridable in tests to avoid the network. */
        internal var fetchVariants: suspend (StreamUrl) -> List<com.alraad.feature.browser.sniffer.StreamVariant> =
            M3u8VariantFetcher::fetchVariants

        /** Link probe before play, overridable in tests to avoid the network. */
        internal var preflight: suspend (StreamUrl) -> Boolean? = StreamPreflight::probe

        /** One hidden discovery run per tab; cancelled on navigation or first live capture. */
        private val remoteJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

        /**
         * Remote capture: as soon as a page is requested, load it in a hidden
         * WebView in parallel and pull its links — no waiting for the user to
         * press play, and no 3-second settle. The run dies as soon as the
         * live tab captures a stream itself, on the next navigation, or when
         * the tab closes.
         */
        private fun startRemoteDiscover(
            tabId: String,
            url: String,
        ) {
            if (!isHttpUrl(url)) return
            remoteJobs[tabId]?.cancel()
            remoteJobs[tabId] =
                viewModelScope.launch {
                    runCatching { streamResolver.discover(url, tabId) }
                }
        }

        private fun isHttpUrl(url: String): Boolean =
            runCatching { java.net.URI(url) }.getOrNull()?.let {
                (it.scheme.equals("http", true) || it.scheme.equals("https", true)) && !it.host.isNullOrBlank()
            } == true

        /** The picker and the toolbar badge show only the latest capture session per tab. */
        val detectedStreams: StateFlow<List<DetectedStreamItem>> =
            kotlinx.coroutines.flow.combine(tabManager.state, streamsByTab) { tabState, byTab ->
                val list = tabState.activeTabId?.let { byTab[it] }.orEmpty()
                val latestSession = list.maxOfOrNull { it.sessionId } ?: return@combine emptyList()
                list.filter { it.sessionId == latestSession }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        /** Capture sessions, one per top-level navigation or tap burst, per tab. */
        private val sessionLock = Any()
        private val sessionIdsByTab = mutableMapOf<String, Long>()
        private val lastObservationAtByTab = mutableMapOf<String, Long>()

        /** Subtitle tracks are isolated by the same source tab/page as detected streams. */
        private val subtitlesByTab =
            kotlinx.coroutines.flow.MutableStateFlow<Map<String, List<SubtitleTrack>>>(emptyMap())
        private val pendingSubtitlesByTab =
            kotlinx.coroutines.flow.MutableStateFlow<Map<String, List<SubtitleTrack>>>(emptyMap())
        private val subtitleAssociationLock = Any()
        val detectedSubtitles: StateFlow<List<SubtitleTrack>> =
            kotlinx.coroutines.flow.combine(tabManager.state, subtitlesByTab) { tabState, byTab ->
                tabState.activeTabId?.let { byTab[it] }.orEmpty()
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        private val subtitleListener =
            SubtitleSniffer.Listener { track ->
                synchronized(subtitleAssociationLock) {
                    val knownTab = tabManager.state.value.tabs.any { it.id == track.sourceTabId }
                    if (!knownTab) return@synchronized

                    val onCurrentPage = track.sourcePageUrl in currentPageUrlsByTab.value[track.sourceTabId].orEmpty()
                    if (onCurrentPage) {
                        val updatedTracks =
                            mergeSubtitleTracks(subtitlesByTab.value[track.sourceTabId].orEmpty(), listOf(track))
                        subtitlesByTab.update { current -> current + (track.sourceTabId to updatedTracks) }
                        pendingSubtitlesByTab.update { current ->
                            val remaining = current[track.sourceTabId].orEmpty().filterNot { it.id == track.id }
                            if (remaining.isEmpty()) {
                                current - track.sourceTabId
                            } else {
                                current + (track.sourceTabId to remaining)
                            }
                        }
                    } else {
                        // WebView's shouldInterceptRequest can race the UI-thread page-start
                        // callback. Hold the page-scoped track briefly instead of dropping it.
                        val pendingTracks =
                            mergeSubtitleTracks(pendingSubtitlesByTab.value[track.sourceTabId].orEmpty(), listOf(track))
                        pendingSubtitlesByTab.update { current -> current + (track.sourceTabId to pendingTracks) }
                    }
                }
            }

        private val streamObservationListener =
            object : StreamObservationListener {
                @Suppress("LongMethod")
                override fun onStreamObserved(
                    stream: StreamUrl,
                    pageUrl: String?,
                    tabId: String?,
                ) {
                    if (pageUrl == null || tabId == null) {
                        logObservation(stream, pageUrl, tabId, "dropped", "missing page URL or tab id")
                        return
                    }
                    // Remote capture: the hidden view reports under
                    // "remote:<liveTabId>" — attach it to the live tab as
                    // REMOTE instead of holding it under a phantom tab.
                    if (tabId.startsWith(REMOTE_TAB_PREFIX)) {
                        val liveTabId = tabId.removePrefix(REMOTE_TAB_PREFIX)
                        onStreamObserved(stream.copy(source = StreamSource.REMOTE), pageUrl, liveTabId)
                        return
                    }
                    // Library refresh has its own listener; its observations
                    // are not this tab's links.
                    if (tabId == REFRESH_TAB_ID) return
                    val sourcePage = pageUrl
                    val sourceTabId = tabId
                    val knownTab = tabManager.state.value.tabs.any { it.id == sourceTabId }
                    if (!knownTab) {
                        logObservation(stream, sourcePage, sourceTabId, "dropped", "tab not known to TabManager")
                        return
                    }
                    val onCurrentPage = sourcePage in currentPageUrlsByTab.value[sourceTabId].orEmpty()
                    if (!onCurrentPage) {
                        // The page-start callback has not recorded this page
                        // yet (or the tab's page set was reset by a redirect):
                        // hold the observation briefly instead of dropping it.
                        holdPendingStream(stream, sourcePage, sourceTabId)
                        return
                    }
                    acceptStream(stream, sourcePage, sourceTabId)
                }
            }

        private fun holdPendingStream(
            stream: StreamUrl,
            sourcePage: String,
            sourceTabId: String,
        ) {
            val now = System.currentTimeMillis()
            val sessionId = sessionForObservation(sourceTabId, now)
            val pageTitle =
                tabManager.state.value.tabs.firstOrNull { it.id == sourceTabId }?.title.orEmpty()
            val existing = pendingStreamsByTab.value[sourceTabId].orEmpty()
            val identity = streamIdentityKey(stream.url)
            if (existing.any { streamIdentityKey(it.stream.url) == identity }) return
            val item =
                DetectedStreamItem(
                    stream = stream,
                    sourcePageUrl = sourcePage,
                    sourceTabId = sourceTabId,
                    title = streamTitle(pageTitle, stream, existing.size),
                    detectedAt = now,
                    sessionId = sessionId,
                )
            pendingStreamsByTab.update { current ->
                val updated = (current[sourceTabId].orEmpty() + item).takeLast(MAX_PENDING_STREAMS_PER_TAB)
                current + (sourceTabId to updated)
            }
            logObservation(stream, sourcePage, sourceTabId, "held", "page not recorded yet")
        }

        /** Attaches an accepted observation to its tab, fetching master variants for HLS. */
        private fun acceptStream(
            stream: StreamUrl,
            sourcePage: String,
            sourceTabId: String,
        ) {
            val now = System.currentTimeMillis()
            val sessionId = sessionForObservation(sourceTabId, now)
            val pageTitle =
                tabManager.state.value.tabs.firstOrNull { it.id == sourceTabId }?.title.orEmpty()
            val existing = streamsByTab.value[sourceTabId].orEmpty()
            // A media playlist listed by a known master on this page is
            // covered by that master row already — never a second row.
            if (existing.any { item -> item.variants.any { it.url == stream.url } }) {
                logObservation(stream, sourcePage, sourceTabId, "dropped", "covered by master playlist")
                return
            }
            val identity = streamIdentityKey(stream.url)
            val existingIndex = existing.indexOfFirst { streamIdentityKey(it.stream.url) == identity }
            val title =
                if (existingIndex >= 0) {
                    // Re-observation of a known link keeps its title and position.
                    existing[existingIndex].title
                } else {
                    streamTitle(pageTitle, stream, existing.size)
                }
            val item =
                DetectedStreamItem(
                    stream = stream,
                    sourcePageUrl = sourcePage,
                    sourceTabId = sourceTabId,
                    title = title,
                    detectedAt = now,
                    sessionId = sessionId,
                )
            streamsByTab.update { current ->
                val previous = current[sourceTabId].orEmpty()
                val index = previous.indexOfFirst { streamIdentityKey(it.stream.url) == identity }
                val updated =
                    if (index >= 0) {
                        val old = previous[index]
                        // Re-observation of the same content (fresh token,
                        // another source): keep the old title and first-seen
                        // time, but take the fresh URL, the stronger capture
                        // source, and the union of the headers — a later
                        // observation must never weaken the row. The DRM
                        // license rides along the same way: newest wins when
                        // present, otherwise the known one is kept.
                        val mergedStream =
                            item.stream.copy(
                                source =
                                    if (sourceStrength(old.stream.source) >= sourceStrength(item.stream.source)) {
                                        old.stream.source
                                    } else {
                                        item.stream.source
                                    },
                                headers = old.stream.headers + item.stream.headers,
                                drmLicenseUrl = item.stream.drmLicenseUrl ?: old.stream.drmLicenseUrl,
                                drmLicenseRequestHeaders =
                                    old.stream.drmLicenseRequestHeaders + item.stream.drmLicenseRequestHeaders,
                            )
                        previous.toMutableList().apply {
                            set(index, item.copy(stream = mergedStream, title = old.title, detectedAt = old.detectedAt))
                        }
                    } else {
                        previous + item
                    }
                current + (sourceTabId to updated.takeLast(MAX_STREAMS_PER_TAB))
            }
            logObservation(stream, sourcePage, sourceTabId, "accepted", "session=$sessionId")
            if (existingIndex < 0) fetchMasterVariants(item)
            // The live tab found its own link: the hidden duplicate is done.
            if (stream.source != StreamSource.REMOTE) remoteJobs[sourceTabId]?.cancel()
        }

        /** One fetch per HLS master: attaches its quality variants and drops covered media rows. */
        private fun fetchMasterVariants(item: DetectedStreamItem) {
            if (item.stream.format != StreamFormat.HLS) return
            val identity = streamIdentityKey(item.stream.url)
            synchronized(variantFetchAttempted) {
                if (!variantFetchAttempted.add(identity)) return
            }
            viewModelScope.launch {
                val variants = fetchVariants(item.stream)
                if (variants.isEmpty()) return@launch
                streamsByTab.update { current ->
                    val list = current[item.sourceTabId].orEmpty()
                    val index = list.indexOfFirst { streamIdentityKey(it.stream.url) == identity }
                    if (index < 0) return@update current
                    val variantUrls = variants.map { it.url }.toSet()
                    val updated =
                        list.filterNot { other ->
                            other !== list[index] && other.stream.url in variantUrls
                        }.map { other ->
                            if (other === list[index]) other.copy(variants = variants) else other
                        }
                    current + (item.sourceTabId to updated)
                }
            }
        }

        private fun logObservation(
            stream: StreamUrl,
            pageUrl: String?,
            tabId: String?,
            outcome: String,
            reason: String,
        ) {
            diagnosticsLogger.log(
                DiagCategory.SNIFFER,
                DiagLevel.INFO,
                "Stream observation $outcome",
                mapOf(
                    "url" to stream.url,
                    "pageUrl" to (pageUrl ?: "none"),
                    "tabId" to (tabId ?: "none"),
                    "reason" to reason,
                ),
            )
        }

        /** Session for this observation: the tab's current session, or a new one after a quiet gap. */
        private fun sessionForObservation(
            tabId: String,
            now: Long,
        ): Long {
            synchronized(sessionLock) {
                val last = lastObservationAtByTab[tabId]
                val current = sessionIdsByTab.getOrPut(tabId) { 0L }
                val next = if (last != null && now - last > SESSION_QUIET_MS) current + 1 else current
                sessionIdsByTab[tabId] = next
                lastObservationAtByTab[tabId] = now
                return next
            }
        }

        /**
         * Distinctive title for a new link: the page title when known (numbered past
         * the first link on the page), else host + file name from the URL itself.
         */
        private fun streamTitle(
            pageTitle: String,
            stream: StreamUrl,
            siblingCount: Int,
        ): String {
            val base = pageTitle.trim().ifBlank { urlDerivedTitle(stream.url) }
            return if (siblingCount <= 0) base else "$base ${siblingCount + 1}"
        }

        private fun urlDerivedTitle(url: String): String {
            val host = runCatching { java.net.URI(url).host }.getOrNull().orEmpty()
            val segment =
                url.substringBefore('?').substringBefore('#').substringAfterLast('/').ifBlank { "بث" }
            return if (host.isNotEmpty()) "$host/$segment" else segment
        }

        init {
            sniffer.registerObservationListener(streamObservationListener)
            subtitleSniffer.registerListener(subtitleListener)
            viewModelScope.launch {
                tabManager.state.collect { state ->
                    val liveTabIds = state.tabs.mapTo(mutableSetOf()) { it.id }
                    synchronized(subtitleAssociationLock) {
                        streamsByTab.update { current -> current.filterKeys { it in liveTabIds } }
                        currentPageUrlsByTab.update { current -> current.filterKeys { it in liveTabIds } }
                        subtitlesByTab.update { current -> current.filterKeys { it in liveTabIds } }
                        pendingSubtitlesByTab.update { current -> current.filterKeys { it in liveTabIds } }
                        pendingStreamsByTab.update { current -> current.filterKeys { it in liveTabIds } }
                    }
                    val closedTabs = remoteJobs.keys - liveTabIds
                    closedTabs.forEach { remoteJobs.remove(it)?.cancel() }
                }
            }
        }

        public override fun onCleared() {
            sniffer.unregisterObservationListener(streamObservationListener)
            subtitleSniffer.unregisterListener(subtitleListener)
            super.onCleared()
        }

        /** A new top-level navigation clears stale links; redirect callbacks preserve its chain. */
        fun recordPageStarted(
            tabId: String,
            url: String,
            startsNewNavigation: Boolean,
        ) {
            synchronized(subtitleAssociationLock) {
                if (tabManager.state.value.tabs.none { it.id == tabId }) return@synchronized
                val urls = if (startsNewNavigation) emptySet() else currentPageUrlsByTab.value[tabId].orEmpty()
                val updatedUrls = (urls + url).toList().takeLast(MAX_PAGE_URLS_PER_TAB).toSet()
                currentPageUrlsByTab.update { current -> current + (tabId to updatedUrls) }

                if (startsNewNavigation) {
                    synchronized(sessionLock) {
                        // A later navigation on this tab starts a new capture session,
                        // so its links never mix with the previous page's.
                        val current = sessionIdsByTab[tabId]
                        if (current != null) sessionIdsByTab[tabId] = current + 1
                        lastObservationAtByTab.remove(tabId)
                    }
                    streamsByTab.update { current -> current + (tabId to emptyList()) }
                    subtitlesByTab.update { current -> current + (tabId to emptyList()) }
                }

                val pending = pendingSubtitlesByTab.value[tabId].orEmpty()
                val ready = pending.filter { it.sourcePageUrl in updatedUrls }
                val remaining =
                    if (startsNewNavigation) emptyList() else pending.filterNot { it.sourcePageUrl in updatedUrls }
                if (ready.isNotEmpty()) {
                    subtitlesByTab.update { current ->
                        current + (tabId to mergeSubtitleTracks(current[tabId].orEmpty(), ready))
                    }
                }
                pendingSubtitlesByTab.update { current ->
                    if (remaining.isEmpty()) current - tabId else current + (tabId to remaining)
                }

                val pendingStreams = pendingStreamsByTab.value[tabId].orEmpty()
                val readyStreams = pendingStreams.filter { it.sourcePageUrl in updatedUrls }
                val remainingStreams =
                    if (startsNewNavigation) emptyList() else pendingStreams.filterNot { it.sourcePageUrl in updatedUrls }
                pendingStreamsByTab.update { current ->
                    if (remainingStreams.isEmpty()) current - tabId else current + (tabId to remainingStreams)
                }
                readyStreams.forEach { acceptStream(it.stream, it.sourcePageUrl, tabId) }
            }
            if (startsNewNavigation) startRemoteDiscover(tabId, url)
        }

        private fun mergeSubtitleTracks(
            existing: List<SubtitleTrack>,
            incoming: List<SubtitleTrack>,
        ): List<SubtitleTrack> {
            val merged = existing.toMutableList()
            incoming.forEach { track ->
                val index = merged.indexOfFirst { it.id == track.id }
                if (index >= 0) merged[index] = track else merged += track
            }
            return merged.takeLast(MAX_SUBTITLES_PER_TAB)
        }

        /**
         * Starts playback of a selected stream with its captured request headers and page
         * subtitles. Only the picked item's capture session rides along as manually
         * switchable sources (T5); the picked item starts selected.
         */
        fun playStream(item: DetectedStreamItem) {
            val pageStreams =
                sortDetectedStreamItems(
                    streamsByTab.value[item.sourceTabId].orEmpty().filter {
                        it.sourcePageUrl == item.sourcePageUrl && it.sessionId == item.sessionId
                    },
                )
            val sources = pageStreams.map { it.stream }.ifEmpty { listOf(item.stream) }
            val pageSubtitles =
                subtitlesByTab.value[item.sourceTabId].orEmpty().filter {
                    it.sourceTabId == item.sourceTabId && it.sourcePageUrl == item.sourcePageUrl
                }
            viewModelScope.launch {
                val selected = pickPlayable(item, pageStreams)
                val selectedIndex = pageStreams.indexOfFirst { it.stream.url == selected.stream.url }
                streamActions.play(
                    PlaybackRequest(
                        sources = sources,
                        selectedSourceIndex = if (selectedIndex >= 0) selectedIndex else 0,
                        subtitles = pageSubtitles,
                        sourcePageUrl = item.sourcePageUrl,
                        sourceTabId = item.sourceTabId,
                    ),
                )
            }
        }

        /**
         * Test-before-play: probe the most reliable links in order and start
         * with the first one that answers. A link the probe could not judge
         * (timeout, 5xx) never blocks playback, and when nothing answers the
         * picked link plays anyway unless it is provably dead — the player
         * may still succeed where a probe failed, so the probe only ever
         * reorders, never refuses.
         */
        private suspend fun pickPlayable(
            picked: DetectedStreamItem,
            candidates: List<DetectedStreamItem>,
        ): DetectedStreamItem {
            val probedCandidates = candidates.take(MAX_PREFLIGHT_CANDIDATES)
            val probed = linkedMapOf<DetectedStreamItem, Boolean?>()
            for (candidate in probedCandidates) {
                val result = preflight(candidate.stream)
                probed[candidate] = result
                if (result == true) return candidate
            }
            return when {
                probed[picked] != false -> picked
                else -> probedCandidates.firstOrNull { probed[it] == null } ?: picked
            }
        }

        /** Last page reported by the WebView as finished loading; basis for bookmarking. */
        var lastVisited: Pair<String, String>? = null
            private set

        /**
         * Applies a completed WebView navigation to the tab that started it. The active
         * tab may have changed while the asynchronous page-finished callback was pending.
         */
        fun recordPageFinished(
            tabId: String,
            url: String,
            title: String,
        ) {
            if (tabManager.state.value.tabs.none { it.id == tabId }) return
            tabManager.updateTab(tabId, url = url, title = title)
            recordVisit(url, title)
        }

        /** Records a finished page load into history. Skips empty and internal pages. */
        fun recordVisit(
            url: String,
            title: String,
        ) {
            if (url.isBlank() || url == "about:blank" || url.startsWith("data:")) return
            lastVisited = url to title
            viewModelScope.launch {
                historyRepository.add(
                    HistoryEntry(
                        url = url,
                        title = title.ifBlank { url },
                        visitedAt = System.currentTimeMillis(),
                    ),
                )
            }
        }

        /** Bookmarks the last visited page; no-op when nothing has loaded yet. */
        fun bookmarkLastVisited() {
            val (url, title) = lastVisited ?: return
            viewModelScope.launch {
                bookmarksRepository.add(
                    Bookmark(
                        url = url,
                        title = title.ifBlank { url },
                        createdAt = System.currentTimeMillis(),
                    ),
                )
            }
        }

        /** Copies the detected stream URL to the clipboard. */
        fun copyStream(item: DetectedStreamItem) = streamActions.copyUrl(item.stream)

        /** Copies a captured DRM license URL to the clipboard. */
        fun copyLicenseUrl(licenseUrl: String) = streamActions.copyText(licenseUrl, "license url")

        /** Saves the selected stream with the exact request headers and source page. */
        fun saveStream(
            item: DetectedStreamItem,
            requestedTitle: String,
        ) {
            val fallback = android.net.Uri.parse(item.stream.url).host ?: item.stream.url
            val title = requestedTitle.trim().ifBlank { item.title.ifBlank { fallback } }
            viewModelScope.launch {
                streamActions.saveToLibrary(item.stream, title = title, sourcePageUrl = item.sourcePageUrl)
            }
        }

        /** Clears the WebView cache, form data and DOM storage of every pooled tab. */
        fun clearBrowserCache() {
            tabManager.existingWebViewPool()?.clearAllCaches()
        }
    }
