package com.alraad.app

import android.net.Uri
import android.webkit.WebView
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.platform.app.InstrumentationRegistry
import com.alraad.feature.browser.tabs.TabManagerTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Real WebView-to-card regression using a local top page and an opaque-origin iframe fixture. */
class BrowserStreamCardCorrelationTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Before
    fun resetBrowserTabs() {
        EntryPointAccessors.fromApplication(
            InstrumentationRegistry.getInstrumentation().targetContext.applicationContext,
            TabManagerTestEntryPoint::class.java,
        ).tabManager().reset()
    }

    @Test
    fun crossOriginIframeCardReplacesOldChannelAfterSameDocumentRouteChange() {
        composeRule.waitForIdle()
        val tabManager =
            EntryPointAccessors.fromApplication(
                InstrumentationRegistry.getInstrumentation().targetContext.applicationContext,
                TabManagerTestEntryPoint::class.java,
            ).tabManager()
        tabManager.openTab("about:blank")
        composeRule.waitForIdle()
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()

        var browserWebView: WebView? = null
        composeRule.waitUntil(timeoutMillis = 15_000) {
            runCatching {
                onView(isAssignableFrom(WebView::class.java)).check { view, _ ->
                    browserWebView = view as WebView
                }
            }.isSuccess
        }
        val webView = requireNotNull(browserWebView)
        composeRule.waitUntil(timeoutMillis = 10_000) {
            var ready = false
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                ready = webView.url == "about:blank" && webView.progress == 100
            }
            ready
        }

        val baseUrl = "https://top.fixture.invalid/watch"
        val classicUrl = "https://cdn.fixture.invalid/rotana-classic/index.m3u8"
        val dramaUrl = "https://cdn.fixture.invalid/rotana-drama/index.m3u8"
        val classicFrame = "data:text/html," + Uri.encode(
            "<!doctype html><html><body><img src='$classicUrl'></body></html>",
        )
        val dramaFrame = "data:text/html," + Uri.encode(
            "<!doctype html><html><body><img src='$dramaUrl'></body></html>",
        )
        val topLevelHtml =
            "<!doctype html><html><body>" +
                "<button id='switch' onclick=\"history.pushState({channel:'drama'}, '', '/watch/drama');" +
                "document.getElementById('channel').src='$dramaFrame';\">Drama</button>" +
                "<iframe id='channel' src='$classicFrame'></iframe>" +
                "</body></html>"

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            webView.loadDataWithBaseURL(baseUrl, topLevelHtml, "text/html", "UTF-8", null)
        }

        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText("روابط البث المكتشفة:", substring = true).assertIsDisplayed()
                composeRule.onNodeWithText(classicUrl, substring = true).assertIsDisplayed()
            }.isSuccess
        }

        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            webView.evaluateJavascript("document.getElementById('switch').click();", null)
        }
        composeRule.waitUntil(timeoutMillis = 30_000) {
            runCatching {
                composeRule.onNodeWithText(dramaUrl, substring = true).assertIsDisplayed()
                composeRule.onNodeWithText(classicUrl, substring = true).assertDoesNotExist()
            }.isSuccess
        }
    }
}
