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

    @After
    fun cleanup() {
        entry.streamSniffer().unregisterObservationListener(listener)
        instrumentation.runOnMainSync { entry.tabManager().reset() }
        server?.shutdown()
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
        timeoutMs: Long = 20_000,
    ): Triple<StreamUrl, String?, String?> {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            observed.firstOrNull { it.first.source == StreamSource.JS_BRIDGE && it.first.url.endsWith(path) }?.let { return it }
            composeRule.waitForIdle()
            Thread.sleep(250)
        }
        throw AssertionError(
            "No JS_BRIDGE observation for $path. docStartSupported=" +
                "${WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)} observed=" +
                observed.map { it.first.source to it.first.url } + " serverRequests=${server?.requestCount}",
        )
    }

    @Test(timeout = 240_000)
    fun pageFetchAndXhrReachSnifferAndSurviveSectionSwitch() {
        val page =
            "<html><head><title>fetch-xhr-fixture</title></head><body>fixture<script>" +
                "window.fire=function(n){fetch('/media/'+n+'.m3u8',{headers:{Authorization:'Bearer synthetic-fixture',Accept:'*/*'}});};" +
                "window.fire('one');" +
                "var x=new XMLHttpRequest();x.open('GET','/media/two.m3u8');x.setRequestHeader('Range','bytes=0-1');x.send();" +
                "</script></body></html>"
        val s =
            MockWebServer().apply {
                dispatcher =
                    object : Dispatcher() {
                        override fun dispatch(request: RecordedRequest) =
                            if (request.path.orEmpty().startsWith("/media/")) {
                                MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl").setBody("#EXTM3U")
                            } else {
                                MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody(page)
                            }
                    }
                start()
            }
        server = s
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

        // Credential scrubbing: the synthetic Authorization value must not appear in diagnostics.
        val diagnostics = kotlinx.coroutines.runBlocking { entry.diagnosticsLogger().exportAsText() }
        assertFalse("Authorization value leaked into diagnostics", diagnostics.contains("synthetic-fixture"))
        assertTrue("sniffer should have logged the detection", diagnostics.contains("Stream detected"))
    }
}
