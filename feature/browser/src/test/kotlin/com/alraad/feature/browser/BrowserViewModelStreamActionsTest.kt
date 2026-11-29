package com.alraad.feature.browser

import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.fakes.FakeAdBlocker
import com.alraad.core.common.fakes.FakeBookmarksRepository
import com.alraad.core.common.fakes.FakeDiagnosticsLogger
import com.alraad.core.common.fakes.FakeHistoryRepository
import com.alraad.core.common.fakes.FakePlayerController
import com.alraad.core.common.fakes.FakeSavedStreamsRepository
import com.alraad.core.common.fakes.FakeSettingsRepository
import com.alraad.feature.browser.actions.StreamActions
import com.alraad.feature.browser.sniffer.StreamSniffer
import com.alraad.feature.browser.sniffer.SubtitleSniffer
import com.alraad.feature.browser.tabs.TabManager
import com.alraad.feature.browser.ui.BrowserViewModel
import com.alraad.feature.browser.ui.DetectedStreamItem
import com.alraad.feature.browser.ui.sortDetectedStreamItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Current-page stream capture, selection, and save metadata regressions. */
@RunWith(RobolectricTestRunner::class)
class BrowserViewModelStreamActionsTest {
    private lateinit var savedStreams: FakeSavedStreamsRepository
    private lateinit var tabManager: TabManager
    private lateinit var viewModel: BrowserViewModel
    private lateinit var sniffer: StreamSniffer
    private lateinit var subtitleSniffer: SubtitleSniffer
    private lateinit var playerController: FakePlayerController

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val logger = FakeDiagnosticsLogger()
        savedStreams = FakeSavedStreamsRepository()
        tabManager = TabManager()
        sniffer = StreamSniffer(logger)
        subtitleSniffer = SubtitleSniffer()
        playerController = FakePlayerController()
        val streamActions =
            StreamActions(
                org.robolectric.RuntimeEnvironment.getApplication(),
                playerController,
                savedStreams,
                logger,
            )
        viewModel =
            BrowserViewModel(
                tabManager = tabManager,
                webViewIntegration =
                    WebViewIntegrationHelper(
                        FakeAdBlocker(),
                        logger,
                        CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
                    ),
                diagnosticsLogger = logger,
                sniffer = sniffer,
                subtitleSniffer = subtitleSniffer,
                streamActions = streamActions,
                settingsRepository = FakeSettingsRepository(),
                historyRepository = FakeHistoryRepository(),
                bookmarksRepository = FakeBookmarksRepository(),
            )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `save preserves selected title headers and originating page`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        val stream =
            StreamUrl(
                url = "https://cdn.example/movie.m3u8",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
                headers = mapOf("Referer" to "https://page.example/"),
            )
        sniffer.onRequestObserved(stream.url, stream.headers, pageUrl = page, tabId = tab.id)
        val item = viewModel.detectedStreams.value.single()

        viewModel.saveStream(item, "My saved stream")

        val saved = savedStreams.currentList().single()
        assertEquals(stream.headers, saved.stream.headers)
        assertEquals(page, saved.sourcePageUrl)
        assertEquals("My saved stream", saved.title)
    }

    @Test
    fun `stream links stay isolated by tab and stale pages are ignored`() {
        val pageA = "https://page-a.example/watch"
        val pageB = "https://page-b.example/watch"
        val tabA = tabManager.openTab(pageA)
        viewModel.recordPageStarted(tabA.id, pageA, startsNewNavigation = true, documentId = "doc-a")
        val tabB = tabManager.openTab(pageB)
        viewModel.recordPageStarted(tabB.id, pageB, startsNewNavigation = true, documentId = "doc-b")

        sniffer.onRequestObserved(
            "https://cdn.example/a.m3u8",
            pageUrl = pageA,
            tabId = tabA.id,
            documentId = "doc-a",
        )
        assertTrue(viewModel.detectedStreams.value.isEmpty())

        sniffer.onRequestObserved(
            "https://cdn.example/b.m3u8",
            pageUrl = pageB,
            tabId = tabB.id,
            documentId = "doc-b",
        )
        assertEquals(
            listOf("https://cdn.example/b.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )

        tabManager.switchTo(tabA.id)
        assertEquals(
            listOf("https://cdn.example/a.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )

        viewModel.recordPageStarted(tabA.id, "https://page-a.example/next", startsNewNavigation = true)
        sniffer.onRequestObserved(
            "https://cdn.example/stale.m3u8",
            pageUrl = pageA,
            tabId = tabA.id,
            documentId = "doc-a",
        )
        assertTrue(viewModel.detectedStreams.value.isEmpty())
    }

    @Test
    fun `subtitle observed before page start is retained and attached to playback`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        val subtitleUrl = "https://cdn.example/subs.vtt"

        subtitleSniffer.onRequestObserved(
            subtitleUrl,
            mapOf("Accept" to "text/vtt", "Cookie" to "must-not-be-forwarded"),
            page,
            tab.id,
        )
        assertTrue(viewModel.detectedSubtitles.value.isEmpty())

        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        assertEquals(listOf(subtitleUrl), viewModel.detectedSubtitles.value.map { it.url })

        val stream =
            StreamUrl(
                url = "https://cdn.example/movie.m3u8",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
                headers = mapOf("Cookie" to "video-only"),
            )
        sniffer.onRequestObserved(stream.url, stream.headers, pageUrl = page, tabId = tab.id)
        viewModel.playStream(viewModel.detectedStreams.value.single())

        val request = requireNotNull(playerController.lastPlaybackRequest)
        assertEquals(listOf(subtitleUrl), request.subtitles.map { it.url })
        assertEquals(mapOf("Accept" to "text/vtt"), request.subtitles.single().requestHeaders)
        assertEquals(mapOf("Cookie" to "video-only"), request.selectedStream.headers)
    }

    @Test
    fun `redirect subtitle is retained when redirect page start arrives after request`() {
        val page = "https://page.example/watch"
        val redirectPage = "https://cdn-page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)

        val subtitleUrl = "https://cdn.example/subs.vtt"
        subtitleSniffer.onRequestObserved(subtitleUrl, emptyMap(), redirectPage, tab.id)
        assertTrue(viewModel.detectedSubtitles.value.isEmpty())

        viewModel.recordPageStarted(tab.id, redirectPage, startsNewNavigation = false)
        assertEquals(listOf(subtitleUrl), viewModel.detectedSubtitles.value.map { it.url })
    }

    @Test
    fun `pending subtitle from previous navigation is discarded on a new page`() {
        val oldPage = "https://page.example/old"
        val newPage = "https://page.example/new"
        val tab = tabManager.openTab(oldPage)

        subtitleSniffer.onRequestObserved("https://cdn.example/old.vtt", emptyMap(), oldPage, tab.id)
        viewModel.recordPageStarted(tab.id, newPage, startsNewNavigation = true)

        assertTrue(viewModel.detectedSubtitles.value.isEmpty())
    }

    @Test
    fun `playback receives only subtitles from the selected page and tab`() {
        val pageA = "https://page-a.example/watch"
        val pageB = "https://page-b.example/watch"
        val tabA = tabManager.openTab(pageA)
        viewModel.recordPageStarted(tabA.id, pageA, startsNewNavigation = true)
        val tabB = tabManager.openTab(pageB)
        viewModel.recordPageStarted(tabB.id, pageB, startsNewNavigation = true)

        subtitleSniffer.onRequestObserved(
            "https://subtitles.example/a.ar.vtt",
            mapOf("Cookie" to "video-session-secret", "Accept" to "text/vtt"),
            pageA,
            tabA.id,
        )
        subtitleSniffer.onRequestObserved(
            "https://subtitles.example/b.en.srt",
            mapOf("Authorization" to "Bearer secret"),
            pageB,
            tabB.id,
        )
        val stream =
            StreamUrl(
                url = "https://cdn.example/a.m3u8",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
                headers = mapOf("Cookie" to "video-session-secret"),
            )

        viewModel.playStream(DetectedStreamItem(stream, pageA, tabA.id))

        val request = requireNotNull(playerController.lastPlaybackRequest)
        assertEquals(listOf("https://subtitles.example/a.ar.vtt"), request.subtitles.map { it.url })
        assertEquals(pageA, request.sourcePageUrl)
        assertEquals(tabA.id, request.sourceTabId)
        assertFalse(request.subtitles.single().requestHeaders.containsKey("Cookie"))
        assertFalse(request.subtitles.single().requestHeaders.containsKey("Authorization"))
    }

    @Test
    fun `playStream passes every detected page stream as a switchable source`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = page, tabId = tab.id)
        sniffer.onRequestObserved("https://cdn.example/z.mpd", pageUrl = page, tabId = tab.id)

        val hlsItem = viewModel.detectedStreams.value.first { it.stream.url.endsWith("a.m3u8") }
        viewModel.playStream(hlsItem)

        val request = requireNotNull(playerController.lastPlaybackRequest)
        assertEquals(
            listOf("https://cdn.example/z.mpd", "https://cdn.example/a.m3u8"),
            request.sources.map { it.url },
        )
        assertEquals(1, request.selectedSourceIndex)
        assertEquals("https://cdn.example/a.m3u8", request.selectedStream.url)
    }

    @Test
    fun `stream picker sorts formats and removes duplicate URLs`() {
        val tab = tabManager.openTab("https://page.example/watch")
        val dash =
            DetectedStreamItem(
                StreamUrl("https://cdn.example/z.mpd", StreamFormat.DASH, StreamSource.NETWORK),
                tab.url,
                tab.id,
            )
        val hls =
            DetectedStreamItem(
                StreamUrl("https://cdn.example/a.m3u8", StreamFormat.HLS, StreamSource.NETWORK),
                tab.url,
                tab.id,
            )
        val duplicate = hls.copy(stream = hls.stream.copy(headers = mapOf("Range" to "bytes=0-")))

        val sorted = sortDetectedStreamItems(listOf(hls, dash, duplicate))

        assertEquals(listOf(StreamFormat.DASH, StreamFormat.HLS), sorted.map { it.stream.format })
        assertEquals(2, sorted.size)
    }

    @Test
    fun `cross-origin iframe stream appears for parent document and keeps request headers`() {
        val page = "https://top.example/watch"
        val pushedPage = "https://top.example/watch/player"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true, documentId = "doc-a")
        viewModel.recordPageUrlChanged(tab.id, pushedPage, "doc-a")
        val headers =
            mapOf(
                "Referer" to "https://iframe.other-origin.example/",
                "Origin" to "https://iframe.other-origin.example",
            )

        sniffer.onRequestObserved(
            "https://media.cdn-other.example/movie/index.m3u8",
            headers,
            pageUrl = pushedPage,
            tabId = tab.id,
            documentId = "doc-a",
        )

        val item = viewModel.detectedStreams.value.single()
        assertEquals(pushedPage, item.sourcePageUrl)
        assertEquals(tab.id, item.sourceTabId)
        assertEquals("doc-a", item.documentId)
        assertEquals(headers, item.stream.headers)

        viewModel.playStream(item)
        assertEquals(headers, requireNotNull(playerController.lastPlaybackRequest).selectedStream.headers)
    }

    @Test
    fun `delayed detection from previous document cannot repopulate same URL after reload`() {
        val page = "https://top.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true, documentId = "old-doc")
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true, documentId = "new-doc")

        sniffer.onRequestObserved(
            "https://media.example/stale.m3u8",
            pageUrl = page,
            tabId = tab.id,
            documentId = "old-doc",
        )
        assertTrue(viewModel.detectedStreams.value.isEmpty())

        sniffer.onRequestObserved(
            "https://media.example/current.m3u8",
            pageUrl = page,
            tabId = tab.id,
            documentId = "new-doc",
        )
        assertEquals(
            listOf("https://media.example/current.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )
    }

    @Test
    fun `same-document channel route change replaces old stream card and rejects delayed old route callbacks`() {
        val classicPage = "https://rotana.example/en/channels#/live/classic"
        val dramaPage = "https://rotana.example/en/channels#/live/drama"
        val tab = tabManager.openTab(classicPage)
        viewModel.recordPageStarted(tab.id, classicPage, startsNewNavigation = true, documentId = "rotana-doc")

        val classicHeaders = mapOf("Referer" to classicPage, "Origin" to "https://rotana.example")
        sniffer.onRequestObserved(
            "https://media.example/rotana-classic/index.m3u8",
            classicHeaders,
            pageUrl = classicPage,
            tabId = tab.id,
            documentId = "rotana-doc",
        )
        assertEquals(
            listOf("https://media.example/rotana-classic/index.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )

        // Rotana switches channel inside the same top-level document (hash/pushState).
        viewModel.recordPageUrlChanged(tab.id, dramaPage, "rotana-doc")
        assertTrue(viewModel.detectedStreams.value.isEmpty())

        // A late request callback still tagged with the previous route must not restore it.
        sniffer.onRequestObserved(
            "https://media.example/rotana-classic/late.m3u8",
            classicHeaders,
            pageUrl = classicPage,
            tabId = tab.id,
            documentId = "rotana-doc",
        )
        assertTrue(viewModel.detectedStreams.value.isEmpty())

        val dramaHeaders = mapOf("Referer" to dramaPage, "Origin" to "https://rotana.example")
        sniffer.onRequestObserved(
            "https://media.example/rotana-drama/index.m3u8",
            dramaHeaders,
            pageUrl = dramaPage,
            tabId = tab.id,
            documentId = "rotana-doc",
        )
        val current = viewModel.detectedStreams.value.single()
        assertEquals("https://media.example/rotana-drama/index.m3u8", current.stream.url)
        assertEquals(dramaPage, current.sourcePageUrl)
        assertEquals(tab.id, current.sourceTabId)
        assertEquals("rotana-doc", current.documentId)
        assertEquals(dramaHeaders, current.stream.headers)
    }

    @Test
    fun `same-document route change does not clear another tab capture`() {
        val pageA = "https://rotana.example/en/channels#/live/classic"
        val pageB = "https://other.example/watch"
        val tabA = tabManager.openTab(pageA)
        viewModel.recordPageStarted(tabA.id, pageA, startsNewNavigation = true, documentId = "doc-a")
        sniffer.onRequestObserved(
            "https://media.example/classic.m3u8",
            pageUrl = pageA,
            tabId = tabA.id,
            documentId = "doc-a",
        )
        val tabB = tabManager.openTab(pageB)
        viewModel.recordPageStarted(tabB.id, pageB, startsNewNavigation = true, documentId = "doc-b")
        sniffer.onRequestObserved(
            "https://media.example/other.m3u8",
            pageUrl = pageB,
            tabId = tabB.id,
            documentId = "doc-b",
        )

        viewModel.recordPageUrlChanged(tabA.id, "https://rotana.example/en/channels#/live/drama", "doc-a")

        assertEquals(
            listOf("https://media.example/other.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )
        tabManager.switchTo(tabA.id)
        assertTrue(viewModel.detectedStreams.value.isEmpty())
    }

}
