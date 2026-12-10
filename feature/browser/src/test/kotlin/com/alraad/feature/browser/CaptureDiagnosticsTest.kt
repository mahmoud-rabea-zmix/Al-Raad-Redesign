package com.alraad.feature.browser

import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebViewClient
import androidx.test.core.app.ApplicationProvider
import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.DiagCategory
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
import com.alraad.feature.browser.tabs.BrowserTab
import com.alraad.feature.browser.tabs.TabManager
import com.alraad.feature.browser.ui.BrowserActions
import com.alraad.feature.browser.ui.BrowserHandlers
import com.alraad.feature.browser.ui.BrowserViewModel
import com.alraad.feature.browser.ui.BrowserWebViewEnvironment
import com.alraad.feature.browser.ui.BrowserWebViewPool
import com.alraad.feature.browser.ui.PageTabAssociator
import com.alraad.feature.browser.ui.createRequestObservedHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Capture through the real WebViewClient: page load with an m3u8/mp4 link,
 * redirect targets, and detach/re-attach of the sniffer client.
 */
@RunWith(RobolectricTestRunner::class)
class CaptureDiagnosticsTest {
    private lateinit var logger: FakeDiagnosticsLogger
    private lateinit var tabManager: TabManager
    private lateinit var viewModel: BrowserViewModel
    private lateinit var sniffer: StreamSniffer
    private lateinit var subtitleSniffer: SubtitleSniffer
    private lateinit var helper: WebViewIntegrationHelper
    private lateinit var pool: BrowserWebViewPool
    private lateinit var associator: PageTabAssociator
    private lateinit var environment: BrowserWebViewEnvironment

    @OptIn(ExperimentalCoroutinesApi::class)
    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        logger = FakeDiagnosticsLogger()
        tabManager = TabManager()
        sniffer = StreamSniffer(logger)
        subtitleSniffer = SubtitleSniffer()
        helper =
            WebViewIntegrationHelper(
                FakeAdBlocker(),
                logger,
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            )
        pool = BrowserWebViewPool(ApplicationProvider.getApplicationContext())
        associator = PageTabAssociator()
        environment =
            BrowserWebViewEnvironment(
                tabManager,
                helper,
                logger,
                sniffer,
                subtitleSniffer,
                AppSettings(),
                pool,
            )
        viewModel =
            BrowserViewModel(
                tabManager = tabManager,
                webViewIntegration = helper,
                diagnosticsLogger = logger,
                sniffer = sniffer,
                subtitleSniffer = subtitleSniffer,
                streamActions =
                    StreamActions(
                        ApplicationProvider.getApplicationContext(),
                        FakePlayerController(),
                        FakeSavedStreamsRepository(),
                        logger,
                    ),
                streamResolver = FakeStreamResolver(),
                settingsRepository = FakeSettingsRepository(),
                userScriptRepository = FakeUserScriptRepository(),
                userScriptReportStore = UserScriptReportStore(),
                userScriptStorage = FakeUserScriptStorage(),
                historyRepository = FakeHistoryRepository(),
                bookmarksRepository = FakeBookmarksRepository(),
            )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun buildClient(tab: BrowserTab): WebViewClient {
        val handlers =
            BrowserHandlers(actions = BrowserActions(onPageStarted = viewModel::recordPageStarted))
        return helper.webViewClient(
            onRequestObserved =
                createRequestObservedHandler(environment, associator, tab, handlers),
        )
    }

    private fun fakeRequest(
        url: String,
        isMainFrame: Boolean,
    ): WebResourceRequest =
        object : WebResourceRequest {
            override fun getUrl(): Uri = Uri.parse(url)

            override fun getMethod(): String = "GET"

            override fun getRequestHeaders(): Map<String, String> = emptyMap()

            override fun isForMainFrame(): Boolean = isMainFrame

            override fun hasGesture(): Boolean = false

            override fun isRedirect(): Boolean = false
        }

    @Test
    fun `loading a page with an m3u8 link captures it`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        val webView = pool.obtain(tab.id)
        val client = buildClient(tab)
        webView.webViewClient = client

        client.shouldInterceptRequest(webView, fakeRequest(page, isMainFrame = true))
        client.shouldInterceptRequest(
            webView,
            fakeRequest("https://cdn.example/video.m3u8", isMainFrame = false),
        )

        val items = viewModel.detectedStreams.value
        assertEquals(1, items.size)
        assertEquals("https://cdn.example/video.m3u8", items.single().stream.url)
        val logged = runBlocking { logger.observeLogs().first() }
        assertTrue(
            logged.any {
                it.category == DiagCategory.SNIFFER && it.message == "Stream detected"
            },
        )
    }

    @Test
    fun `streams from a redirect target are captured`() {
        val pageA = "https://short.example/watch"
        val pageB = "https://cdn.example/watch"
        val tab = tabManager.openTab(pageA)
        viewModel.recordPageStarted(tab.id, pageA, startsNewNavigation = true)
        val webView = pool.obtain(tab.id)
        val client = buildClient(tab)
        webView.webViewClient = client

        // Server redirect: the main-frame request for the final URL.
        client.shouldInterceptRequest(webView, fakeRequest(pageB, isMainFrame = true))
        client.shouldInterceptRequest(
            webView,
            fakeRequest("https://cdn.example/video.mp4", isMainFrame = false),
        )

        val items = viewModel.detectedStreams.value
        assertEquals(1, items.size)
        assertEquals("https://cdn.example/video.mp4", items.single().stream.url)
    }

    // This test reads the installed client through the getter introduced in API 26.
    @Config(sdk = [35])
    @Test
    fun `capture dies after detachCallbacks and returns after re-attaching the client`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        val webView = pool.obtain(tab.id)
        val client = buildClient(tab)
        webView.webViewClient = client

        client.shouldInterceptRequest(webView, fakeRequest(page, isMainFrame = true))
        client.shouldInterceptRequest(
            webView,
            fakeRequest("https://cdn.example/one.m3u8", isMainFrame = false),
        )
        assertEquals(1, viewModel.detectedStreams.value.size)

        pool.detachCallbacks()
        val blankClient = webView.webViewClient
        blankClient.shouldInterceptRequest(
            webView,
            fakeRequest("https://cdn.example/two.m3u8", isMainFrame = false),
        )
        assertEquals(1, viewModel.detectedStreams.value.size)

        // Re-attaching the sniffer client (what the AndroidView update block does).
        val reattached = buildClient(tab)
        webView.webViewClient = reattached
        reattached.shouldInterceptRequest(
            webView,
            fakeRequest("https://cdn.example/three.m3u8", isMainFrame = false),
        )
        val items = viewModel.detectedStreams.value
        assertEquals(2, items.size)
        assertTrue(items.any { it.stream.url == "https://cdn.example/three.m3u8" })
    }

    @Test
    fun `stale pages are still ignored after the redirect fix`() {
        val pageA = "https://page-a.example/watch"
        val pageB = "https://page-b.example/watch"
        val tab = tabManager.openTab(pageA)
        viewModel.recordPageStarted(tab.id, pageA, startsNewNavigation = true)
        viewModel.recordPageStarted(tab.id, pageB, startsNewNavigation = true)
        val handlers =
            BrowserHandlers(actions = BrowserActions(onPageStarted = viewModel::recordPageStarted))
        val observe = createRequestObservedHandler(environment, associator, tab, handlers)

        // A late subresource from the old page, after navigating to pageB.
        observe("https://cdn.example/old.m3u8", emptyMap(), pageA, "GET")
        assertTrue(viewModel.detectedStreams.value.isEmpty())
    }

    @Test
    fun `observations with a lost page URL fall back to the tab URL instead of dropping`() {
        val page = "https://page.example/watch"
        val tab = tabManager.openTab(page)
        viewModel.recordPageStarted(tab.id, page, startsNewNavigation = true)
        val handlers =
            BrowserHandlers(actions = BrowserActions(onPageStarted = viewModel::recordPageStarted))
        val observe = createRequestObservedHandler(environment, associator, tab, handlers)

        // A rebuilt sniffer client (pool detach/re-attach, e.g. after the
        // player screen opens) has no cached page URL, while the loaded page
        // keeps fetching: the observation must attach to the tab's page, not
        // drop as "missing page URL or tab id".
        observe("https://cdn.example/video.m3u8", emptyMap(), null, "GET")
        val items = viewModel.detectedStreams.value
        assertEquals(1, items.size)
        assertEquals("https://cdn.example/video.m3u8", items.single().stream.url)
    }
}
