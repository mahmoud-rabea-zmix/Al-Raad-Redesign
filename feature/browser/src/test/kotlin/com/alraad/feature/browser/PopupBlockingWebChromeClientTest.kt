package com.alraad.feature.browser

import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.feature.browser.web.PopupBlockingWebChromeClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// SDK 35: the tests read the child WebView's client back through
// WebView.getWebViewClient(), which only exists from API 26. The default
// test SDK is 24 (minSdk), where that call throws NoSuchMethodError.
@Config(sdk = [35])
@RunWith(RobolectricTestRunner::class)
class PopupBlockingWebChromeClientTest {
    private val noopLogger =
        object : DiagnosticsLogger {
            override fun log(
                category: DiagCategory,
                level: DiagLevel,
                message: String,
                details: Map<String, String>,
            ) = Unit

            override fun observeLogs(): Flow<List<com.alraad.core.common.contracts.DiagEntry>> = flowOf(emptyList())

            override suspend fun exportAsText(): String = ""

            override suspend fun clear() = Unit
        }

    @Test fun `rejects popup creation without user gesture`() {
        val client = PopupBlockingWebChromeClient(noopLogger)
        val webView = WebView(ApplicationProvider.getApplicationContext())
        assertFalse(client.onCreateWindow(webView, false, false, Message.obtain()))
        assertFalse(client.onCreateWindow(webView, true, false, Message.obtain()))
    }

    @Test fun `opens user-gesture popups in the current tab`() {
        val client = PopupBlockingWebChromeClient(noopLogger)
        val webView = WebView(ApplicationProvider.getApplicationContext())
        val transport = webView.WebViewTransport()
        // onCreateWindow ends with resultMsg.sendToTarget(), which needs a
        // target Handler (the framework always supplies one in production).
        val message = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport }
        assertTrue(client.onCreateWindow(webView, false, true, message))
        assertNotNull(transport.webView)
    }

    @Test fun `forwards page progress to the listener`() {
        var seen = -1
        val client = PopupBlockingWebChromeClient(noopLogger, { seen = it })
        client.onProgressChanged(WebView(ApplicationProvider.getApplicationContext()), 73)
        assertEquals(73, seen)
    }

    private fun openUserGesturePopup(
        client: PopupBlockingWebChromeClient,
        webView: WebView,
    ): WebView {
        val transport = webView.WebViewTransport()
        val message = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport }
        assertTrue(client.onCreateWindow(webView, false, true, message))
        return transport.webView!!
    }

    @Test fun `ad popup dies in the hidden child and the current page continues`() {
        val isAd = { url: String, _: String -> url.contains("ads.example") }
        val client = PopupBlockingWebChromeClient(noopLogger, {}, isAd)
        val webView = WebView(ApplicationProvider.getApplicationContext())
        val child = openUserGesturePopup(client, webView)
        child.webViewClient.onPageStarted(child, "https://ads.example.com/popup", null)
        // The ad URL never reaches the current tab.
        assertTrue(webView.url.isNullOrBlank() || webView.url != "https://ads.example.com/popup")
    }

    @Test fun `real popup still opens in the current tab`() {
        val isAd = { url: String, _: String -> url.contains("ads.example") }
        val client = PopupBlockingWebChromeClient(noopLogger, {}, isAd)
        val webView = WebView(ApplicationProvider.getApplicationContext())
        val child = openUserGesturePopup(client, webView)
        child.webViewClient.onPageStarted(child, "https://www.elahmad.ru/tv", null)
        assertEquals("https://www.elahmad.ru/tv", webView.url)
    }

    @Test fun `forwards the page fullscreen request to the host`() {
        val shown = mutableListOf<View>()
        val client =
            PopupBlockingWebChromeClient(
                noopLogger,
                showCustomViewHandler = { view, _ -> shown += view },
            )
        val player = View(ApplicationProvider.getApplicationContext())
        val callback =
            object : WebChromeClient.CustomViewCallback {
                override fun onCustomViewHidden() = Unit
            }

        client.onShowCustomView(player, callback)

        assertEquals(listOf(player), shown)
    }

    @Test fun `forwards the page leaving fullscreen to the host`() {
        var hidden = 0
        val client = PopupBlockingWebChromeClient(noopLogger, hideCustomViewHandler = { hidden += 1 })

        client.onHideCustomView()

        assertEquals(1, hidden)
    }
}
