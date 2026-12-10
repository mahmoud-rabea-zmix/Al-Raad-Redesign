package com.alraad.feature.browser.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.viewinterop.AndroidView
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.UserScriptRunner
import com.alraad.feature.browser.R
import com.alraad.feature.browser.sniffer.FetchXhrCaptureScript
import com.alraad.feature.browser.sniffer.PlayAttemptScript
import com.alraad.feature.browser.sniffer.SnifferJsBridge
import com.alraad.feature.browser.sniffer.UserScriptJsBridge
import com.alraad.feature.browser.tabs.BrowserTab
import com.alraad.feature.browser.web.PopupBlockingWebChromeClient
import com.alraad.feature.browser.web.SafeWebViewConfig
import com.alraad.feature.browser.web.WebViewFullscreenHost
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val SNIFFER_BRIDGE_NAME = "AlRaadSniffer"
private const val SCRIPT_BRIDGE_NAME = "AlRaadScript"

/** Settle time after a page finishes before a one-off play attempt. */
private const val AUTO_PLAY_SETTLE_MS = 3_000L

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
): (String, Map<String, String>, String?, String) -> Unit =
    { url, headers, pageUrl, method ->
        val tabId = pageTabAssociator.tabIdForPage(pageUrl) ?: activeTab.id
        // The sniffer client's per-client page URL is lost when the client is
        // rebuilt (pool detach/re-attach, e.g. after the player screen opens),
        // while the loaded page keeps fetching: every later observation would
        // arrive with a null page and be dropped as "missing page URL". The
        // tab's own URL is that same loaded page, so it is the fallback —
        // never about:blank, never a guess at another page.
        val effectivePageUrl =
            pageUrl?.takeIf { it.isNotBlank() }
                ?: activeTab.url.takeIf { it.isNotBlank() && it != "about:blank" }
        if (url == effectivePageUrl) {
            handlers.actions.onPageStarted(tabId, url, false)
        }
        environment.sniffer.onRequestObserved(
            url,
            headers,
            null,
            StreamSource.NETWORK,
            effectivePageUrl,
            tabId,
            method,
        )
        environment.subtitleSniffer.onRequestObserved(url, headers, effectivePageUrl, tabId)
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
    fullscreenHost: WebViewFullscreenHost? = null,
) {
    val tabs = environment.tabManager
    val jsBridge =
        remember(environment.sniffer, environment.subtitleSniffer) { SnifferJsBridge(environment.sniffer, environment.subtitleSniffer) }
    val scriptBridge =
        remember(environment.userScriptReportStore) { UserScriptJsBridge(environment.userScriptReportStore, environment.userScriptStorage) }
    val javaScriptEnabled = rememberUpdatedState(environment.settings.javaScriptEnabled)
    val latestHandlers = rememberUpdatedState(handlers)
    val autoPlayScope = rememberCoroutineScope()
    // Pages already given the one-off play attempt (tab + URL).
    val autoPlayAttempted = remember { mutableSetOf<String>() }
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
            if (attached == null || attached !== webView.webViewClient) {
                webView.webChromeClient =
                    PopupBlockingWebChromeClient(
                        environment.diagnosticsLogger,
                        { progress -> onProgressChange(progress / 100f) },
                        environment.webViewIntegration::isBlockedNow,
                        // The page's own fullscreen button: the player keeps
                        // running inside the page, only a layer is added.
                        onShowCustomView = { view, callback ->
                            val host = fullscreenHost
                            if (host == null) runCatching { callback.onCustomViewHidden() } else host.show(view, callback)
                        },
                        onHideCustomView = { fullscreenHost?.onPageExit() },
                    )
                webView.webViewClient =
                    environment.webViewIntegration.webViewClient(
                        onNavigationRequested = { _, url ->
                            jsBridge.clearPage()
                            scriptBridge.clearPage()
                            pageTabAssociator.recordRequest(activeTab.id, url)
                        },
                        onPageStart = { startedWebView, url ->
                            jsBridge.clearPage()
                            scriptBridge.clearPage()
                            // A new load gets a fresh play attempt, even for
                            // a URL attempted before (refresh / revisit).
                            autoPlayAttempted.removeAll { it.startsWith("${activeTab.id}|") }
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
                                    // User scripts run on the WEBSITE, in the
                                    // page itself — never in our app UI and
                                    // never in hidden resolver views. Each
                                    // matching script runs once the DOM exists,
                                    // with its own ticket, so its results are
                                    // its own and no other script's. A script
                                    // the page cannot run (module syntax) is
                                    // not injected; the reason is recorded so
                                    // it shows in the script's results.
                                    scriptBridge.bindPage(url, id)
                                    // The list is read at this moment, not when
                                    // the client was attached: a script deleted
                                    // a second ago must not run, and a new one
                                    // must not wait for a section switch.
                                    UserScriptRunner.matching(environment.userScripts.value, url).forEach { script ->
                                        val problem = UserScriptRunner.validate(script.code)
                                        if (problem != null) {
                                            environment.userScriptReportStore.startRun(script.id, url)
                                            environment.userScriptReportStore.error(script.id, problem)
                                        } else {
                                            val ticket = scriptBridge.bindScript(script.id, url)
                                            runCatching {
                                                startedWebView.evaluateJavascript(UserScriptRunner.wrap(script, ticket, url), null)
                                            }
                                        }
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
                                    // Lazy player: if the page settled with no
                                    // captured stream, try one play tap — the
                                    // player may be waiting for it. Once per
                                    // page; a server button is never pressed
                                    // here (it would navigate the user away).
                                    val attemptKey = "${activeTab.id}|$url"
                                    if (autoPlayAttempted.add(attemptKey)) {
                                        autoPlayScope.launch {
                                            delay(AUTO_PLAY_SETTLE_MS)
                                            if (finishedWebView.url != url) return@launch
                                            val hasStreams =
                                                latestHandlers.value.detectedStreams.streams.any {
                                                    it.sourcePageUrl == url
                                                }
                                            if (!hasStreams) {
                                                runCatching {
                                                    finishedWebView.evaluateJavascript(PlayAttemptScript.PLAY_JS, null)
                                                }
                                            }
                                        }
                                    }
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
                webView.setTag(R.id.alraad_sniffer_client, webView.webViewClient)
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
                        runCatching { addJavascriptInterface(scriptBridge, SCRIPT_BRIDGE_NAME) }
                    }
                    attachClients(this)
                }
            },
            update = { webView ->
                attachClients(webView)
                SafeWebViewConfig.apply(webView, environment.settings)
                if (javaScriptEnabled.value) {
                    runCatching { webView.addJavascriptInterface(jsBridge, SNIFFER_BRIDGE_NAME) }
                    runCatching { webView.addJavascriptInterface(scriptBridge, SCRIPT_BRIDGE_NAME) }
                } else {
                    runCatching { webView.removeJavascriptInterface(SNIFFER_BRIDGE_NAME) }
                    runCatching { webView.removeJavascriptInterface(SCRIPT_BRIDGE_NAME) }
                    jsBridge.clearPage()
                    scriptBridge.clearPage()
                }
                syncTabUrl(pageTabAssociator, activeTab, webView, onLoadingChange, jsBridge, scriptBridge)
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
    scriptBridge: UserScriptJsBridge,
) {
    if (pageTabAssociator.shouldLoad(activeTab.id, activeTab.url, webView.url)) {
        jsBridge.clearPage()
        scriptBridge.clearPage()
        pageTabAssociator.markLoadIssued(activeTab.id, activeTab.url)
        pageTabAssociator.recordRequest(activeTab.id, activeTab.url)
        onLoadingChange(true)
        webView.loadUrl(activeTab.url)
    }
}
