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
): (String, Map<String, String>, String?) -> Unit = { url, headers, pageUrl ->
    val tabId = pageTabAssociator.tabIdForPage(pageUrl) ?: activeTab.id
    if (url == pageUrl) {
        handlers.actions.onPageStarted(tabId, url, false)
    }
    environment.sniffer.onRequestObserved(
        url,
        headers,
        null,
        StreamSource.NETWORK,
        pageUrl,
        tabId,
    )
    environment.subtitleSniffer.onRequestObserved(url, headers, pageUrl, tabId)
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
        // The pool's detachCallbacks() strips the clients when this screen leaves
        // composition (section switch); the AndroidView factory was the only place
        // that re-attached them, and it does not reliably re-run when the
        // destination is restored (saveState/restoreState). Re-attach here too:
        // update runs whenever the view re-enters composition, so the displayed
        // WebView always carries the sniffer client.
        val attachClients: (android.webkit.WebView) -> Unit = { webView ->
            webView.webChromeClient =
                PopupBlockingWebChromeClient(environment.diagnosticsLogger) { progress ->
                    onProgressChange(progress / 100f)
                }
            webView.webViewClient =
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
