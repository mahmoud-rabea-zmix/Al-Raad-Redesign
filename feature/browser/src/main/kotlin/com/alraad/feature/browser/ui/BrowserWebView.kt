package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.alraad.core.common.contracts.StreamSource
import com.alraad.feature.browser.R
import com.alraad.feature.browser.sniffer.FetchXhrCaptureScript
import com.alraad.feature.browser.sniffer.SnifferJsBridge
import com.alraad.feature.browser.tabs.BrowserTab
import com.alraad.feature.browser.web.PopupBlockingWebChromeClient
import com.alraad.feature.browser.web.SafeWebViewConfig

private const val SNIFFER_BRIDGE_NAME = "AlRaadSniffer"

/**
 * Routes every intercepted request to the sniffers.
 *
 * Two repairs for capture that the ViewModel listener alone could not fix:
 * - The request belongs to this WebView's tab even when
 *   [PageTabAssociator.tabIdForPage] cannot resolve the page URL (redirect
 *   target, pre-start window): it is exact-match only, so fall back to this
 *   WebView's tab instead of dropping the observation with a null tab id.
 * - Main-frame requests (redirect targets included) join the tab's
 *   current-page set, so streams from a redirected page are not dropped as
 *   stale: WebView.onPageStarted does not reliably re-fire for redirect
 *   targets. startsNewNavigation=false: a redirect is the same navigation,
 *   so it must not bump the capture session or clear the tab's streams.
 */
internal fun createRequestObservedHandler(
    environment: BrowserWebViewEnvironment,
    pageTabAssociator: PageTabAssociator,
    activeTab: BrowserTab,
    handlers: BrowserHandlers,
): (String, Map<String, String>, String?) -> Unit =
    { url, headers, pageUrl ->
        // A client attached to an already-loaded page has no page URL of its own yet: fall back to
        // the page this tab was last known to be on, so its observations are not dropped.
        val page = pageUrl ?: pageTabAssociator.currentPageForTab(activeTab.id)
        val tabId = pageTabAssociator.tabIdForPage(page) ?: activeTab.id
        if (page != null) pageTabAssociator.rememberPage(tabId, page)
        if (url == pageUrl) {
            handlers.actions.onPageStarted(tabId, url, false)
        }
        environment.sniffer.onRequestObserved(
            url,
            headers,
            null,
            StreamSource.NETWORK,
            page,
            tabId,
        )
        environment.subtitleSniffer.onRequestObserved(url, headers, page, tabId)
    }

@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList")
@Composable
fun BrowserWebView(
    activeTab: BrowserTab?,
    environment: BrowserWebViewEnvironment,
    backgroundColor: Color,
    handlers: BrowserHandlers,
    pageTabAssociator: PageTabAssociator,
    onLoadingChange: (Boolean) -> Unit,
    onProgressChange: (Float) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tabs = environment.tabManager
    val jsBridge = remember(environment.sniffer) { SnifferJsBridge(environment.sniffer) }
    val javaScriptEnabled = rememberUpdatedState(environment.settings.javaScriptEnabled)
    if (activeTab != null) {
        // The pool's detachCallbacks() strips the clients when this screen
        // leaves composition (section switch). The factory normally
        // re-attaches them on return, but that is not guaranteed on every
        // restore path, so update re-attaches as a safety net. The tag guard
        // below keeps it from rebuilding a live client: rebuilding it would
        // reset its per-client currentPageUrl mid-load and drop in-flight
        // observations.
        val attachClients: (android.webkit.WebView) -> Unit = { webView ->
            // Install once per attach cycle: the tag holds the exact client
            // this WebView already carries. A fresh WebView (no tag) or a
            // stripped one (tag != current client) gets a new client; an
            // update while the client is still attached is a no-op.
            val attached = webView.getTag(R.id.alraad_sniffer_client)
            // WebView.getWebViewClient() needs API 26 (minSdk is 24), so the tag alone says whether
            // our client is attached: detachCallbacks() clears it.
            if (attached == null) {
                webView.webChromeClient =
                    PopupBlockingWebChromeClient(environment.diagnosticsLogger) { progress ->
                        onProgressChange(progress / 100f)
                    }
                val snifferClient =
                    environment.webViewIntegration.webViewClient(
                        onNavigationRequested = { _, url ->
                            jsBridge.clearPage()
                            pageTabAssociator.recordRequest(activeTab.id, url)
                        },
                        onPageStart = { startedWebView, url ->
                            jsBridge.clearPage()
                            val page = pageTabAssociator.onPageStartedWithContext(url, activeTab.id)
                            page.tabId?.let { id ->
                                handlers.actions.onPageStarted(id, url, page.startsNewNavigation)
                                if (tabs.state.value.activeTabId == id) {
                                    onLoadingChange(true)
                                    onProgressChange(0f)
                                }
                                if (javaScriptEnabled.value) {
                                    val token = jsBridge.bindPage(url, id)
                                    if (token.isNotEmpty()) {
                                        runCatching { startedWebView.evaluateJavascript(FetchXhrCaptureScript.build(token), null) }
                                    }
                                }
                            }
                        },
                        onPageFinished = { finishedWebView ->
                            finishedWebView.url?.let { url ->
                                if (url == "about:blank") {
                                    finishedWebView.clearHistory()
                                    if (tabs.state.value.activeTabId == activeTab.id) {
                                        onLoadingChange(false)
                                        onProgressChange(1f)
                                    }
                                } else {
                                    pageTabAssociator.markPageFinished(activeTab.id, url)
                                    // This WebView owns the finish: a redirect changes the
                                    // URL, so the URL->tab map can miss and must never be
                                    // the only path that clears the loading bar.
                                    val owner = pageTabAssociator.onPageFinished(url) ?: activeTab.id
                                    if (owner == tabs.state.value.activeTabId) {
                                        onLoadingChange(false)
                                        onProgressChange(1f)
                                    }
                                    handlers.actions.onPageFinished(owner, url, finishedWebView.title ?: "")
                                }
                            }
                        },
                        onRequestObserved =
                            createRequestObservedHandler(
                                environment,
                                pageTabAssociator,
                                activeTab,
                                handlers,
                            ),
                    )
                webView.webViewClient = snifferClient
                webView.setTag(R.id.alraad_sniffer_client, snifferClient)
            }
        }
        AndroidView(
            modifier = modifier.fillMaxSize(),
            factory = { _ ->
                environment.webViewPool.obtain(activeTab.id).apply {
                    url?.let { pageTabAssociator.restoreCurrentPage(activeTab.id, it) }
                    setBackgroundColor(backgroundColor.toArgb())
                    SafeWebViewConfig.apply(this, environment.settings)
                    if (javaScriptEnabled.value) {
                        runCatching { addJavascriptInterface(jsBridge, SNIFFER_BRIDGE_NAME) }
                    }
                    attachClients(this)
                }
            },
            update = { webView ->
                attachClients(webView)
                SafeWebViewConfig.apply(webView, environment.settings)
                if (javaScriptEnabled.value) {
                    runCatching { webView.addJavascriptInterface(jsBridge, SNIFFER_BRIDGE_NAME) }
                } else {
                    runCatching { webView.removeJavascriptInterface(SNIFFER_BRIDGE_NAME) }
                    jsBridge.clearPage()
                }
                syncTabUrl(pageTabAssociator, activeTab, webView, onLoadingChange, jsBridge)
            },
        )
    }
}

private fun syncTabUrl(
    pageTabAssociator: PageTabAssociator,
    activeTab: BrowserTab,
    webView: android.webkit.WebView,
    onLoadingChange: (Boolean) -> Unit,
    jsBridge: SnifferJsBridge,
) {
    if (pageTabAssociator.shouldLoad(activeTab.id, activeTab.url, webView.url)) {
        jsBridge.clearPage()
        pageTabAssociator.markLoadIssued(activeTab.id, activeTab.url)
        pageTabAssociator.recordRequest(activeTab.id, activeTab.url)
        onLoadingChange(true)
        webView.loadUrl(activeTab.url)
    }
}
