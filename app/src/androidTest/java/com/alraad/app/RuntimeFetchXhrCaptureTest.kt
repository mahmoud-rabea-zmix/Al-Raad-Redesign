package com.alraad.app

import android.webkit.WebView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewFeature
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.browser.sniffer.StreamObservationListener
import com.alraad.feature.browser.tabs.TabManagerTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Runtime proof that page-side fetch/XHR metadata reaches the sniffer through the JS bridge on a real WebView,
 * including after leaving and re-entering the Browser section (fresh bridge over a retained page).
 * Fixture headers are synthetic and the page is served by a local MockWebServer.
 */
class RuntimeFetchXhrCaptureTest {
    private val composeRule = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val entry =
        EntryPointAccessors.fromApplication(
            instrumentation.targetContext.applicationContext,
            TabManagerTestEntryPoint::class.java,
        )
    private val observed = CopyOnWriteArrayList<Triple<StreamUrl, String?, String?>>()
    private val listener = StreamObservationListener { stream, pageUrl, tabId -> observed += Triple(stream, pageUrl, tabId) }
    private var server: MockWebServer? = null
    private var frameServer: MockWebServer? = null

    private var originalSettings: com.alraad.core.common.contracts.AppSettings? = null

    /**
     * Isolates capture from the ad-block rule engine for this test only: run 46265904800 recorded ADBLOCK "Blocked" entries
     * for this fixture's own localhost URLs (including the swapped iframe), so with ad-block on the swap never reaches the server.
     */
    private fun disableAdBlockForThisTest() {
        kotlinx.coroutines.runBlocking {
            val current = entry.settings().observeSettings().first()
            originalSettings = current
            entry.settings().update(current.copy(adBlockEnabled = false))
        }
        Thread.sleep(2_500)
    }

    @After
    fun cleanup() {
        try {
            runCatching { entry.streamSniffer().unregisterObservationListener(listener) }
            runCatching { instrumentation.runOnMainSync { entry.tabManager().reset() } }
            runCatching { server?.shutdown() }
            runCatching { frameServer?.shutdown() }
        } finally {
            originalSettings?.let { saved ->
                runCatching { kotlinx.coroutines.runBlocking { entry.settings().update(saved) } }
                // Let the ad-block engine pick the restored setting up before the next test starts.
                Thread.sleep(2_500)
            }
        }
    }

    @get:Rule val rule: org.junit.rules.TestRule = composeRule

    private fun activeWebView(): WebView? {
        var view: WebView? = null
        instrumentation.runOnMainSync {
            val id = entry.tabManager().state.value.activeTabId
            view = id?.let { entry.tabManager().webViewPool(instrumentation.targetContext.applicationContext).get(it) }
        }
        return view
    }

    private fun awaitJsBridge(
        path: String,
        source: StreamSource = StreamSource.JS_BRIDGE,
        timeoutMs: Long = 20_000,
    ): Triple<StreamUrl, String?, String?> {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            observed.firstOrNull { it.first.source == source && it.first.url.endsWith(path) }?.let { return it }
            composeRule.waitForIdle()
            Thread.sleep(250)
        }
        throw AssertionError(
            "No JS_BRIDGE observation for $path. docStartSupported=" +
                "${WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)} observed=" +
                observed.map { it.first.source to it.first.url } + " served=${synchronized(servedPaths) { servedPaths.toList() }}",
        )
    }

    private fun runJs(js: String) {
        val view = checkNotNull(activeWebView())
        instrumentation.runOnMainSync { view.evaluateJavascript(js, null) }
    }

    private fun activeUrlOnMain(): String? {
        val id = entry.tabManager().state.value.activeTabId ?: return null
        return entry.tabManager().webViewPool(instrumentation.targetContext.applicationContext).get(id)?.url
    }

    private fun awaitActiveUrl(
        expected: String,
        timeoutMs: Long = 30_000,
    ) {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            var current: String? = null
            instrumentation.runOnMainSync { current = activeUrlOnMain() }
            if (current == expected) return
            composeRule.waitForIdle()
            Thread.sleep(250)
        }
        var actual: String? = null
        instrumentation.runOnMainSync { actual = activeUrlOnMain() }
        assertEquals("active WebView url (tabs=${entry.tabManager().state.value.tabs.map { it.url }})", expected, actual)
    }

    private val servedPaths = java.util.Collections.synchronizedList(mutableListOf<String>())

    /** Serves [html] for pages and an HLS stub for /media/ requests. */
    private fun htmlServer(html: String) =
        MockWebServer().apply {
            dispatcher =
                object : Dispatcher() {
                    override fun dispatch(request: RecordedRequest): MockResponse {
                        servedPaths.add("${request.requestUrl?.port}${request.path}")
                        return if (request.path.orEmpty().startsWith("/media/")) {
                            MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody("#EXTM3U")
                        } else {
                            MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody(html)
                        }
                    }
                }
            start()
        }

    @Test(timeout = 240_000)
    fun pageFetchAndXhrReachSnifferAndSurviveSectionSwitch() {
        val fs =
            htmlServer(
                "<html><body>frame<script>fetch('/media/frame-'+location.pathname.substring(1)+'.m3u8'," +
                    "{headers:{Accept:'*/*'}});</script></body></html>",
            )
        frameServer = fs
        val frameBase = fs.url("/").toString().trimEnd('/')
        val page =
            "<html><head><title>fetch-xhr-fixture</title></head><body>fixture" +
                "<iframe id='f' src='$frameBase/one'></iframe><script>" +
                "window.switchServer=function(n){document.getElementById('f').src='$frameBase/'+n;};" +
                "window.fire=function(n){fetch('/media/'+n+'.m3u8',{headers:{Authorization:'Bearer synthetic-fixture',Accept:'*/*'}});};" +
                "window.fire('one');" +
                "var x=new XMLHttpRequest();x.open('GET','/media/two.m3u8');x.setRequestHeader('Range','bytes=0-1');x.send();" +
                "</script></body></html>"
        val s = htmlServer(page)
        server = s
        disableAdBlockForThisTest()
        entry.streamSniffer().registerObservationListener(listener)
        composeRule.waitForIdle()
        val url = s.url("/fixture-${System.currentTimeMillis()}").toString()
        composeRule.waitUntil(20_000) { composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(url)
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performImeAction()

        val one = awaitJsBridge("/media/one.m3u8")
        val two = awaitJsBridge("/media/two.m3u8")
        val tabId = entry.tabManager().state.value.activeTabId
        assertEquals("fetch observation must carry the bound tab", tabId, one.third)
        assertEquals("fetch observation must carry the page url", url, one.second)
        assertEquals("Bearer synthetic-fixture", one.first.headers["Authorization"])
        assertEquals("bytes=0-1", two.first.headers["Range"])
        assertEquals(tabId, two.third)

        // Leave and re-enter the Browser section: the composition (and its bridge) is rebuilt over the retained page.
        composeRule.onNodeWithText("السجل").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("المتصفح").performClick()
        composeRule.waitForIdle()
        val view = checkNotNull(activeWebView())
        instrumentation.runOnMainSync { view.evaluateJavascript("window.fire('three')", null) }
        val three = awaitJsBridge("/media/three.m3u8")
        assertEquals("after the switch the observation must still carry the tab", tabId, three.third)
        assertEquals(url, three.second)
        assertNotNull(three.first.headers["Authorization"])

        // Active-tab switch away and back. BrowserScreen has no tab strip, so this drives TabManager directly; it
        // exercises the composition rebuild for another tab, not a user-visible control.
        val secondUrl = s.url("/second-${System.currentTimeMillis()}").toString()
        instrumentation.runOnMainSync { entry.tabManager().openTab(secondUrl) }
        awaitActiveUrl(secondUrl)
        assertTrue("second tab must be a different active tab", entry.tabManager().state.value.activeTabId != tabId)
        instrumentation.runOnMainSync { entry.tabManager().switchTo(checkNotNull(tabId)) }
        awaitActiveUrl(url)
        runJs("window.fire('four')")
        val four = awaitJsBridge("/media/four.m3u8")
        assertEquals("after a tab switch away and back the observation must carry the original tab", tabId, four.third)
        assertEquals(url, four.second)

        // Same-page server switching: cross-origin iframe swap, then pushState and #hash, all on the original tab.
        // The reassigned iframe and a freshly appended one both point at the frame server (new document each).
        val swapJs =
            "(function(){window.__fl=0;var f=document.getElementById('f');if(!f)return 'noframe';" +
                "f.onload=function(){window.__fl++};f.src='$frameBase/two';" +
                "var g=document.createElement('iframe');g.id='g';g.onload=function(){window.__fl+=10};" +
                "g.src='$frameBase/threex';document.body.appendChild(g);" +
                "return 'set:'+f.src+' g='+g.src+' top='+location.href;})()"
        val swapView = checkNotNull(activeWebView())
        instrumentation.runOnMainSync {
            swapView.evaluateJavascript(swapJs) { servedPaths.add("swap-js=$it") }
        }
        // Strict gate: the reassigned iframe must be captured. The appended iframe is reported separately, never as a pass.
        val swapped =
            try {
                awaitJsBridge("/media/frame-two.m3u8", timeoutMs = 25_000)
            } catch (twoMissing: AssertionError) {
                val probe =
                    "JSON.stringify({loads:window.__fl,f:document.getElementById('f').src," +
                        "g:(document.getElementById('g')||{}).src,vis:document.visibilityState})"
                instrumentation.runOnMainSync { swapView.evaluateJavascript(probe) { servedPaths.add("probe=$it") } }
                var viewState = ""
                instrumentation.runOnMainSync {
                    viewState =
                        "attached=${swapView.isAttachedToWindow} winVis=${swapView.windowVisibility} vis=${swapView.visibility} " +
                        "size=${swapView.width}x${swapView.height} shown=${swapView.isShown}"
                }
                Thread.sleep(1_000)
                val diagnostics = kotlinx.coroutines.runBlocking { entry.diagnosticsLogger().exportAsText() }
                val frameLines =
                    diagnostics.lines().filter { it.contains(":${frameBase.substringAfterLast(':')}") || it.contains("Blocked") }
                val appended = observed.any { it.first.url.endsWith("/media/frame-threex.m3u8") }
                throw AssertionError(
                    "reassigned iframe not captured. view=[$viewState] appendedFrameCaptured=$appended " +
                        "diagLines(frame port or Blocked)=${frameLines.take(20)} diagTotalLines=${diagnostics.lines().size}",
                    twoMissing,
                )
            }
        assertEquals("swapped iframe server must carry the tab", tabId, swapped.third)
        assertEquals("swapped iframe server must attach to the top page", url, swapped.second)
        runJs("history.pushState(null,'','/spa-next');window.fire('spa')")
        val spa = awaitJsBridge("/media/spa.m3u8")
        assertEquals(tabId, spa.third)
        val spaNet = awaitJsBridge("/media/spa.m3u8", StreamSource.NETWORK)
        val spaObservations =
            observed.filter { it.first.url.endsWith("/media/spa.m3u8") }.map { Triple(it.first.source, it.second, it.third) }
        assertEquals(
            "network path after pushState must keep the tab; NETWORK observation: pageUrl=${spaNet.second} tab=${spaNet.third} " +
                "expectedPage=$url all=$spaObservations",
            tabId,
            spaNet.third,
        )
        assertEquals("pushState must not detach the stream from its page", url, spa.second)
        runJs("location.hash='#s2';window.fire('hash')")
        val hash = awaitJsBridge("/media/hash.m3u8")
        assertEquals(tabId, hash.third)
        assertEquals("network path after #hash must keep the tab", tabId, awaitJsBridge("/media/hash.m3u8", StreamSource.NETWORK).third)
        assertEquals("hash change must not detach the stream from its page", url, hash.second)

        // Credential scrubbing: the synthetic Authorization value must not appear in diagnostics.
        val diagnostics = kotlinx.coroutines.runBlocking { entry.diagnosticsLogger().exportAsText() }
        assertFalse("Authorization value leaked into diagnostics", diagnostics.contains("synthetic-fixture"))
        assertTrue("sniffer should have logged the detection", diagnostics.contains("Stream detected"))
    }
}
