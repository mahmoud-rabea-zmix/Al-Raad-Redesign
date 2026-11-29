package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.alraad.core.common.contracts.StreamSource
import com.alraad.feature.browser.sniffer.FetchXhrCaptureScript
import com.alraad.feature.browser.sniffer.SnifferJsBridge
import com.alraad.feature.browser.web.PopupBlockingWebChromeClient
import com.alraad.feature.browser.web.SafeWebViewConfig

private const val SNIFFER_BRIDGE_NAME = "AlRaadSniffer"

/** The page a pooled WebView is loading (url, tab) until it binds: survives a composition rebuild, which makes a new bridge. */
private val startedPages = java.util.WeakHashMap<android.webkit.WebView, Pair<String, String>>()

/** One document-start registration per pooled WebView; a pooled page is re-obtained on every tab or section switch. */
private val documentStartHooks = java.util.WeakHashMap<android.webkit.WebView, Boolean>()

/** True when the token-free hook runs before page scripts. False when unsupported or registration failed (fallback). */
private fun installDocumentStartHook(webView: android.webkit.WebView): Boolean {
    if (documentStartHooks[webView] == true) return true
    val installed =
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(webView, FetchXhrCaptureScript.buildStatic(), setOf("*"))
            }.isSuccess
    if (installed) documentStartHooks[webView] = true
    return installed
}

@Suppress("LongMethod", "CyclomaticComplexMethod")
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
    val jsBridge = remember(environment.sniffer) { SnifferJsBridge(environment.sniffer) }
    val javaScriptEnabled = rememberUpdatedState(environment.settings.javaScriptEnabled)
    if (activeTab != null) {
        AndroidView(
            modifier = modifier.fillMaxSize(),
            factory = { _ ->
                var docStartInstalled = false
                // The bridge binds only once the new document has committed: before that, an old document may still
                // be reporting, and a token script would reach whichever document is current.
                val bindPending = { webView: android.webkit.WebView, callbackUrl: String ->
                    val token = if (javaScriptEnabled.value) jsBridge.bindPending(callbackUrl) else ""
                    if (startedPages[webView]?.first == callbackUrl) startedPages.remove(webView)
                    if (token.isNotEmpty() && !docStartInstalled) {
                        runCatching { webView.evaluateJavascript(FetchXhrCaptureScript.build(token), null) }
                    }
                }
                environment.webViewPool.obtain(activeTab.id).apply {
                    url?.let { pageTabAssociator.restoreCurrentPage(activeTab.id, it) }
                    setBackgroundColor(backgroundColor.toArgb())
                    SafeWebViewConfig.apply(this, environment.settings)
                    if (javaScriptEnabled.value) {
                        runCatching { addJavascriptInterface(jsBridge, SNIFFER_BRIDGE_NAME) }
                        docStartInstalled = installDocumentStartHook(this)
                        // A retained pooled page keeps its already-run page script, but this composition has a fresh bridge
                        // with no bound page: bind it to the restored page, re-injecting only without document-start support.
                        val inFlight = startedPages[this]
                        if (inFlight != null) {
                            // Rebuilt mid-load: the in-flight page binds at its own callback, never at the old URL.
                            jsBridge.expectPage(inFlight.second, inFlight.first)
                        } else {
                            url?.let { restored ->
                                val token = jsBridge.bindPage(restored, activeTab.id)
                                if (token.isNotEmpty() && !docStartInstalled) {
                                    runCatching { evaluateJavascript(FetchXhrCaptureScript.build(token), null) }
                                }
                            }
                        }
                    }
                    webChromeClient = PopupBlockingWebChromeClient(environment.diagnosticsLogger)
                    webViewClient =
                        environment.webViewIntegration.webViewClient(
                            // This WebView's own page (the in-flight one when rebuilt mid-load), so network requests keep their tab.
                            initialPageUrl = (startedPages[this]?.first ?: url)?.takeIf { it.startsWith("http") },
                            onNavigationRequested = { webView, url ->
                                startedPages.remove(webView)
                                jsBridge.clearPage()
                                pageTabAssociator.recordRequest(activeTab.id, url)
                            },
                            onPageStart = { webView, url ->
                                val page = pageTabAssociator.onPageStartedWithContext(url, activeTab.id)
                                jsBridge.clearPage()
                                page.tabId?.let { id ->
                                    handlers.actions.onPageStarted(id, url, page.startsNewNavigation)
                                    if (tabs.state.value.activeTabId == id) onLoadingChange(true)
                                    if (javaScriptEnabled.value) {
                                        startedPages[webView] = url to id
                                        jsBridge.expectPage(id, url)
                                    }
                                }
                            },
                            onPageCommitVisible = { webView, url -> bindPending(webView, url) },
                            onUrlVisited = { _, url ->
                                // pushState/#hash change the page URL with no page-start: keep its requests on this tab.
                                if (url.startsWith("http")) {
                                    pageTabAssociator.restoreCurrentPage(activeTab.id, url)
                                    handlers.actions.onPageStarted(activeTab.id, url, false)
                                }
                            },
                            onPageFinished = { webView, finishedUrl ->
                                bindPending(webView, finishedUrl)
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
