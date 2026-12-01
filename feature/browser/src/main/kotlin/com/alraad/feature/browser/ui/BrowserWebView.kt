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
import com.alraad.feature.browser.web.PopupBlockingWebChromeClient
import com.alraad.feature.browser.web.SafeWebViewConfig

private const val SNIFFER_BRIDGE_NAME = "AlRaadSniffer"

@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList")
@Composable
fun BrowserWebView(
    activeTab: com.alraad.feature.browser.tabs.BrowserTab?,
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
                    webChromeClient =
                        PopupBlockingWebChromeClient(environment.diagnosticsLogger) { progress ->
                            onProgressChange(progress / 100f)
                        }
                    webViewClient =
                        environment.webViewIntegration.webViewClient(
                            onNavigationRequested = { _, url ->
                                jsBridge.clearPage()
                                pageTabAssociator.recordRequest(activeTab.id, url)
                            },
                            onPageStart = { webView, url ->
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
                                            runCatching { webView.evaluateJavascript(FetchXhrCaptureScript.build(token), null) }
                                        }
                                    }
                                }
                            },
                            onPageFinished = { webView ->
                                webView.url?.let { url ->
                                    if (url == "about:blank") {
                                        webView.clearHistory()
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
                                        handlers.actions.onPageFinished(owner, url, webView.title ?: "")
                                    }
                                }
                            },
                            onRequestObserved = { url, headers, pageUrl ->
                                val tabId = pageTabAssociator.tabIdForPage(pageUrl)
                                environment.sniffer.onRequestObserved(
                                    url,
                                    headers,
                                    null,
                                    StreamSource.NETWORK,
                                    pageUrl,
                                    tabId,
                                )
                                environment.subtitleSniffer.onRequestObserved(url, headers, pageUrl, tabId)
                            },
                        )
                }
            },
            update = { webView ->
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
    activeTab: com.alraad.feature.browser.tabs.BrowserTab,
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
