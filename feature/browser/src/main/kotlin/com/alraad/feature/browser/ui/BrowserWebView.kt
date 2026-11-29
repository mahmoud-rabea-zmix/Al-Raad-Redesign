package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.StreamSource
import com.alraad.feature.browser.web.PopupBlockingWebChromeClient
import com.alraad.feature.browser.web.SafeWebViewConfig

@Composable
fun BrowserWebView(
    activeTab: com.alraad.feature.browser.tabs.BrowserTab?,
    environment: BrowserWebViewEnvironment,
    backgroundColor: Color,
    handlers: BrowserHandlers,
    pageTabAssociator: PageTabAssociator,
    onLoadingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = environment.tabManager
    if (activeTab != null) {
        AndroidView(
            modifier = modifier.fillMaxSize(),
            factory = { _ ->
                environment.webViewPool.obtain(activeTab.id).apply {
                    url?.let { pageTabAssociator.restoreCurrentPage(activeTab.id, it) }
                    setBackgroundColor(backgroundColor.toArgb())
                    SafeWebViewConfig.apply(this, environment.settings)
                    webChromeClient = PopupBlockingWebChromeClient(environment.diagnosticsLogger)
                    webViewClient =
                        environment.webViewIntegration.webViewClient(
                            onNavigationRequested = { _, url -> pageTabAssociator.recordRequest(activeTab.id, url) },
                            onPageStart = { _, url ->
                                probeLog(environment, "Probe page started", activeTab.id, url)
                                val page = pageTabAssociator.onPageStartedWithContext(url, activeTab.id)
                                page.tabId?.let { id ->
                                    handlers.actions.onPageStarted(id, url, page.startsNewNavigation)
                                    if (tabs.state.value.activeTabId == id) onLoadingChange(true)
                                }
                            },
                            onPageFinished = { webView ->
                                probeLog(environment, "Probe page finished", activeTab.id, webView.url.orEmpty())
                                webView.url?.let { url ->
                                    if (url == "about:blank") {
                                        webView.clearHistory()
                                        if (tabs.state.value.activeTabId == activeTab.id) onLoadingChange(false)
                                    } else {
                                        pageTabAssociator.markPageFinished(activeTab.id, url)
                                        val owner = pageTabAssociator.onPageFinished(url)
                                        if (owner == tabs.state.value.activeTabId) onLoadingChange(false)
                                        owner?.let { handlers.actions.onPageFinished(it, url, webView.title ?: "") }
                                    }
                                }
                            },
                            onRequestObserved = { url, headers, pageUrl ->
                                if (url.startsWith("http://localhost") || url.startsWith("http://127.0.0.1")) {
                                    probeLog(environment, "Probe request", activeTab.id, url)
                                }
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
            update = { webView -> syncTabUrl(environment, pageTabAssociator, activeTab, webView, onLoadingChange) },
        )
    }
}

private fun syncTabUrl(
    environment: BrowserWebViewEnvironment,
    pageTabAssociator: PageTabAssociator,
    activeTab: com.alraad.feature.browser.tabs.BrowserTab,
    webView: android.webkit.WebView,
    onLoadingChange: (Boolean) -> Unit,
) {
    val load = pageTabAssociator.shouldLoad(activeTab.id, activeTab.url, webView.url)
    if (activeTab.url.isNotBlank() && activeTab.url != webView.url) {
        environment.diagnosticsLogger.log(
            DiagCategory.WEBVIEW,
            DiagLevel.DEBUG,
            if (load) "Tab load issued" else "Tab load skipped",
            mapOf("tab" to activeTab.id.take(4), "webViewUrl" to webView.url.orEmpty()),
        )
    }
    if (load) {
        pageTabAssociator.markLoadIssued(activeTab.id, activeTab.url)
        pageTabAssociator.recordRequest(activeTab.id, activeTab.url)
        onLoadingChange(true)
        probeLog(
            environment,
            "Probe load call",
            activeTab.id,
            activeTab.url,
            mapOf(
                "attached" to webView.isAttachedToWindow.toString(),
                "windowVisibility" to webView.windowVisibility.toString(),
                "shown" to webView.isShown.toString(),
                "poolActive" to (environment.webViewPool.activeTabId?.take(4) ?: "none"),
                "timersPaused" to environment.webViewPool.timersPaused.toString(),
                "webViewUrl" to webView.url.orEmpty(),
            ),
        )
        webView.loadUrl(activeTab.url)
        webView.postDelayed({
            probeLog(
                environment,
                "Probe load +3s",
                activeTab.id,
                activeTab.url,
                mapOf(
                    "webViewUrl" to webView.url.orEmpty(),
                    "progress" to webView.progress.toString(),
                    "attached" to webView.isAttachedToWindow.toString(),
                    "poolActive" to (environment.webViewPool.activeTabId?.take(4) ?: "none"),
                ),
            )
        }, PROBE_DELAY_MS)
    }
}

private const val PROBE_DELAY_MS = 3_000L

private fun probeLog(
    environment: BrowserWebViewEnvironment,
    message: String,
    tabId: String,
    url: String,
    extra: Map<String, String> = emptyMap(),
) {
    environment.diagnosticsLogger.log(
        DiagCategory.WEBVIEW,
        DiagLevel.DEBUG,
        message,
        mapOf("tab" to tabId.take(4), "url" to url) + extra,
    )
}
