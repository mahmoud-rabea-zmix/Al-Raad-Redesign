package com.alraad.feature.browser

import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.fakes.FakeAdBlocker
import com.alraad.core.common.fakes.FakeBookmarksRepository
import com.alraad.core.common.fakes.FakeDiagnosticsLogger
import com.alraad.core.common.fakes.FakeHistoryRepository
import com.alraad.core.common.fakes.FakePlayerController
import com.alraad.core.common.fakes.FakeSavedStreamsRepository
import com.alraad.core.common.fakes.FakeSettingsRepository
import com.alraad.core.common.fakes.FakeStreamResolver
import com.alraad.core.common.fakes.FakeUserScriptRepository
import com.alraad.core.common.fakes.FakeUserScriptStorage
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
import kotlinx.coroutines.test.TestDispatcher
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
    private lateinit var streamResolver: FakeStreamResolver
    private lateinit var mainDispatcher: TestDispatcher
    private lateinit var logger: FakeDiagnosticsLogger

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        mainDispatcher = UnconfinedTestDispatcher()
        Dispatchers.setMain(mainDispatcher)
        logger = FakeDiagnosticsLogger()
        savedStreams = FakeSavedStreamsRepository()
        tabManager = TabManager()
        sniffer = StreamSniffer(logger)
        subtitleSniffer = SubtitleSniffer()
        playerController = FakePlayerController()
        streamResolver = FakeStreamResolver()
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
                streamResolver = streamResolver,
                settingsRepository = FakeSettingsRepository(),
                userScriptRepository = FakeUserScriptRepository(),
                userScriptReportStore = UserScriptReportStore(),
                userScriptStorage = FakeUserScriptStorage(),
                historyRepository = FakeHistoryRepository(),
                bookmarksRepository = FakeBookmarksRepository(),
            )
        // Tests assume no network unless they set the seam themselves.
        viewModel.preflight = { null }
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
        viewModel.recordPageStarted(tabA.id, pageA, startsNewNavigation = true)
        val tabB = tabManager.openTab(pageB)
        viewModel.recordPageStarted(tabB.id, pageB, startsNewNavigation = true)

        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = pageA, tabId = tabA.id)
        assertTrue(viewModel.detectedStreams.value.isEmpty())

        sniffer.onRequestObserved("https://cdn.example/b.m3u8", pageUrl = pageB, tabId = tabB.id)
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
        sniffer.onRequestObserved("https://cdn.example/stale.m3u8", pageUrl = pageA, tabId = tabA.id)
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
    fun `stream observed before page start is held and attached when the page arrives`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        sniffer.onRequestObserved("https://cdn.example/movie.m3u8", pageUrl = page, tabId = tab.id)
        assertTrue(viewModel.detectedStreams.value.isEmpty())

        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        assertEquals(
            listOf("https://cdn.example/movie.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )
    }

    @Test
    fun `master variants attach to the row and its media playlists never list twice`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        viewModel.fetchVariants = {
            listOf(
                com.alraad.feature.browser.sniffer.StreamVariant(
                    url = "https://cdn.example/720p.m3u8",
                    bandwidth = 2_500_000L,
                    resolution = "1280x720",
                ),
            )
        }
        sniffer.onRequestObserved("https://cdn.example/master.m3u8", pageUrl = page, tabId = tab.id)
        val master = viewModel.detectedStreams.value.single()
        assertEquals(listOf("https://cdn.example/720p.m3u8"), master.variants.map { it.url })

        sniffer.onRequestObserved("https://cdn.example/720p.m3u8", pageUrl = page, tabId = tab.id)
        assertEquals(
            listOf("https://cdn.example/master.m3u8"),
            viewModel.detectedStreams.value.map { it.stream.url },
        )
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
    fun `playStream carries only the picked item's capture session as sources`() {
        val page = "https://page.example/watch"
        val nextPage = "https://page.example/next"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = page, tabId = tab.id)
        sniffer.onRequestObserved("https://cdn.example/b.m3u8", pageUrl = page, tabId = tab.id)
        viewModel.recordPageStarted(tab.id, nextPage, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/c.m3u8", pageUrl = nextPage, tabId = tab.id)

        val item = viewModel.detectedStreams.value.single()
        assertEquals("https://cdn.example/c.m3u8", item.stream.url)
        viewModel.playStream(item)

        val request = requireNotNull(playerController.lastPlaybackRequest)
        assertEquals(listOf("https://cdn.example/c.m3u8"), request.sources.map { it.url })
    }

    @Test
    fun `re-observation with cache busters collapses to one picker entry`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/v.m3u8?t=1", pageUrl = page, tabId = tab.id)
        sniffer.onRequestObserved("https://cdn.example/v.m3u8?t=2#frag", pageUrl = page, tabId = tab.id)

        assertEquals(1, viewModel.detectedStreams.value.size)
    }

    @Test
    fun `remote discovery starts at once when a page is requested`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)

        assertEquals(listOf(page to tab.id), streamResolver.discoverCalls)
    }

    @Test
    fun `remote discovery does not restart on redirects`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        viewModel.recordPageStarted(tab.id, "https://page.example/redirect", startsNewNavigation = false)

        assertEquals(1, streamResolver.discoverCalls.size)
    }

    @Test
    fun `remote discovery is skipped for non-http pages`() {
        val tab = tabManager.openTab("about:blank")
        viewModel.recordPageStarted(tab.id, "about:blank", startsNewNavigation = true)

        assertTrue(streamResolver.discoverCalls.isEmpty())
    }

    @Test
    fun `a second navigation cancels the running remote discovery`() {
        streamResolver.discoverGate = kotlinx.coroutines.CompletableDeferred()
        val first = "https://page.example/first"
        val second = "https://page.example/second"
        val tab = tabManager.openTab(first)
        viewModel.recordPageStarted(tab.id, first, startsNewNavigation = true)
        viewModel.recordPageStarted(tab.id, second, startsNewNavigation = true)
        mainDispatcher.scheduler.runCurrent()

        assertEquals(listOf(first to tab.id, second to tab.id), streamResolver.discoverCalls)
        assertTrue(streamResolver.discoverCancelled)
    }

    @Test
    fun `remote observations attach to the live tab as REMOTE`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved(
            "https://cdn.example/remote.m3u8",
            pageUrl = page,
            tabId = "remote:${tab.id}",
        )

        val item = viewModel.detectedStreams.value.single()
        assertEquals(StreamSource.REMOTE, item.stream.source)
        assertEquals("https://cdn.example/remote.m3u8", item.stream.url)
        assertEquals("عن بعد", com.alraad.feature.browser.ui.sourceLabel(item.stream.source))
    }

    @Test
    fun `refresh observations are ignored instead of held`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/refresh.m3u8", pageUrl = page, tabId = "refresh")

        assertTrue(viewModel.detectedStreams.value.isEmpty())
        val diagnosticText = kotlinx.coroutines.runBlocking { logger.exportAsText() }
        // The sniffer still records that it saw the stream, but the view
        // model must not hold it under a phantom tab.
        assertFalse(diagnosticText.contains("Stream observation held"))
    }

    @Test
    fun `a live capture cancels the running remote discovery`() {
        streamResolver.discoverGate = kotlinx.coroutines.CompletableDeferred()
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/live.m3u8", pageUrl = page, tabId = tab.id)
        mainDispatcher.scheduler.runCurrent()

        assertTrue(streamResolver.discoverCancelled)
        assertEquals("https://cdn.example/live.m3u8", viewModel.detectedStreams.value.single().stream.url)
    }

    @Test
    fun `reliability score puts a proven master with full headers first`() {
        val tab = tabManager.openTab("https://page.example/watch")
        val bareDash =
            DetectedStreamItem(
                StreamUrl("https://cdn.example/z.mpd", StreamFormat.DASH, StreamSource.NETWORK),
                tab.url,
                tab.id,
            )
        val provenHls =
            DetectedStreamItem(
                StreamUrl(
                    "https://cdn.example/a.m3u8",
                    StreamFormat.HLS,
                    StreamSource.NETWORK,
                    headers =
                        mapOf(
                            "Referer" to "https://page.example/",
                            "Origin" to "https://page.example",
                            "User-Agent" to "ua",
                        ),
                ),
                tab.url,
                tab.id,
                variants =
                    listOf(
                        com.alraad.feature.browser.sniffer.StreamVariant(
                            url = "https://cdn.example/a-720.m3u8",
                            bandwidth = 1L,
                            resolution = "1280x720",
                        ),
                    ),
            )

        val sorted = sortDetectedStreamItems(listOf(bareDash, provenHls))

        assertEquals(listOf(StreamFormat.HLS, StreamFormat.DASH), sorted.map { it.stream.format })
    }

    @Test
    fun `re-observation keeps the strongest source and merges headers`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved(
            "https://cdn.example/v.m3u8",
            mapOf("Referer" to page),
            null,
            StreamSource.DOM,
            page,
            tab.id,
        )
        sniffer.onRequestObserved(
            "https://cdn.example/v.m3u8",
            mapOf("Authorization" to "Bearer x"),
            null,
            StreamSource.NETWORK,
            page,
            tab.id,
        )

        val item = viewModel.detectedStreams.value.single()
        assertEquals(StreamSource.NETWORK, item.stream.source)
        assertEquals(page, item.stream.headers["Referer"])
        assertEquals("Bearer x", item.stream.headers["Authorization"])
    }

    @Test
    fun `preflight skips a dead link and plays the first live one`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = page, tabId = tab.id)
        sniffer.onRequestObserved("https://cdn.example/b.m3u8", pageUrl = page, tabId = tab.id)
        viewModel.preflight = { stream -> stream.url.endsWith("b.m3u8") }
        val picked = viewModel.detectedStreams.value.first { it.stream.url.endsWith("a.m3u8") }

        viewModel.playStream(picked)

        val request = requireNotNull(playerController.lastPlaybackRequest)
        assertEquals("https://cdn.example/b.m3u8", request.selectedStream.url)
        assertEquals(1, request.selectedSourceIndex)
    }

    @Test
    fun `preflight falls back to the picked link when nothing answers`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = page, tabId = tab.id)
        val picked = viewModel.detectedStreams.value.single()

        viewModel.playStream(picked)

        assertEquals("https://cdn.example/a.m3u8", requireNotNull(playerController.lastPlaybackRequest).selectedStream.url)
    }

    @Test
    fun `preflight falls back to the picked link when every link is dead`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = page, tabId = tab.id)
        sniffer.onRequestObserved("https://cdn.example/b.m3u8", pageUrl = page, tabId = tab.id)
        viewModel.preflight = { false }
        val picked = viewModel.detectedStreams.value.first { it.stream.url.endsWith("a.m3u8") }

        viewModel.playStream(picked)

        assertEquals("https://cdn.example/a.m3u8", requireNotNull(playerController.lastPlaybackRequest).selectedStream.url)
    }

    @Test
    fun `detected links carry the page title, numbered past the first`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        tabManager.updateTab(tab.id, title = "My Show")
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        sniffer.onRequestObserved("https://cdn.example/a.m3u8", pageUrl = page, tabId = tab.id)
        sniffer.onRequestObserved("https://cdn.example/b.m3u8", pageUrl = page, tabId = tab.id)

        assertEquals(
            listOf("My Show", "My Show 2"),
            viewModel.detectedStreams.value.map { it.title },
        )
    }
}
