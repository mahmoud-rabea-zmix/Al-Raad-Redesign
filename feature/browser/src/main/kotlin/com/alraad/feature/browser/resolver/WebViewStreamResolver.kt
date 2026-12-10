package com.alraad.feature.browser.resolver

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import com.alraad.core.adblocker.impl.WebViewIntegrationHelper
import com.alraad.core.common.contracts.REFRESH_TAB_ID
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamResolver
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.remoteTabId
import com.alraad.feature.browser.sniffer.FetchXhrCaptureScript
import com.alraad.feature.browser.sniffer.PlayAttemptScript
import com.alraad.feature.browser.sniffer.SnifferJsBridge
import com.alraad.feature.browser.sniffer.StreamObservationListener
import com.alraad.feature.browser.sniffer.StreamSniffer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val RESOLVE_TIMEOUT_MS = 30_000L
private const val PAGE_SETTLED_GRACE_MS = 5_000L

/**
 * Background re-resolve: loads the source page in a hidden WebView and
 * captures the fresh stream the page's player requests now.
 *
 * The WebView is never attached to a window, so the user never sees the
 * page and never "visits" the site. It shares the app's cookies (same as
 * the browser tabs), so pages that need a session still resolve.
 *
 * Matching: the first stream with the previous format from the same host
 * wins immediately. Otherwise the first same-format stream is kept as a
 * fallback and returned once the page settles (or at the timeout). A page
 * whose player only loads after a tap gets one play attempt first (see
 * PLAY_ATTEMPT_JS); if it still yields nothing, resolve returns null and the
 * Library shows "تعذر التحديث".
 */
@Singleton
class WebViewStreamResolver
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val sniffer: StreamSniffer,
        private val webViewIntegration: WebViewIntegrationHelper,
    ) : StreamResolver {
        override suspend fun resolve(
            sourcePageUrl: String,
            previous: StreamUrl,
        ): StreamUrl? =
            withContext(Dispatchers.Main) {
                val found = CompletableDeferred<StreamUrl?>()
                val fallback = AtomicReference<StreamUrl?>(null)
                val playAttempted = AtomicBoolean(false)
                val previousHost = runCatching { Uri.parse(previous.url).host }.getOrNull()
                // The grace timer lives in its own scope: withContext waits for
                // its children, so a child delay would hold the resolve open.
                val graceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
                val listener =
                    StreamObservationListener { stream, _, tabId ->
                        if (tabId != REFRESH_TAB_ID) return@StreamObservationListener
                        if (previous.format != StreamFormat.UNKNOWN && stream.format != previous.format) return@StreamObservationListener
                        val sameHost = previousHost != null && runCatching { Uri.parse(stream.url).host }.getOrNull() == previousHost
                        if (sameHost) {
                            found.complete(stream)
                        } else {
                            fallback.compareAndSet(null, stream)
                        }
                    }
                sniffer.registerObservationListener(listener)
                val webView = WebView(context.applicationContext)
                try {
                    val jsBridge = SnifferJsBridge(sniffer)
                    runCatching { webView.addJavascriptInterface(jsBridge, "AlRaadSniffer") }
                    webView.webViewClient =
                        webViewIntegration.webViewClient(
                            onPageStart = { view, url ->
                                val token = jsBridge.bindPage(url, REFRESH_TAB_ID)
                                if (token.isNotEmpty()) {
                                    runCatching { view.evaluateJavascript(FetchXhrCaptureScript.build(token), null) }
                                }
                            },
                            onPageFinished = { view ->
                                // Lazy player: try play once, then a server
                                // button if the page shows no video at all,
                                // then give the player the grace period to
                                // request the stream.
                                if (playAttempted.compareAndSet(false, true)) {
                                    runCatching { view.evaluateJavascript(PlayAttemptScript.PLAY_JS, null) }
                                    runCatching { view.evaluateJavascript(PlayAttemptScript.SERVER_JS, null) }
                                }
                                graceScope.launch {
                                    delay(PAGE_SETTLED_GRACE_MS)
                                    found.complete(fallback.get())
                                }
                            },
                            onRequestObserved = { url, headers, pageUrl, method ->
                                sniffer.onRequestObserved(
                                    url,
                                    headers,
                                    null,
                                    StreamSource.NETWORK,
                                    pageUrl,
                                    REFRESH_TAB_ID,
                                    method,
                                )
                            },
                        )
                    with(webView.settings) {
                        @Suppress("SetJavaScriptEnabled")
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        allowFileAccess = false
                        allowContentAccess = false
                    }
                    webView.loadUrl(sourcePageUrl)
                    withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { found.await() } ?: fallback.get()
                } finally {
                    sniffer.unregisterObservationListener(listener)
                    graceScope.cancel()
                    runCatching {
                        webView.stopLoading()
                        webView.destroy()
                    }
                }
            }

        /**
         * Remote discovery: the twin of [resolve] for a page that was just
         * requested. Loads the page in a hidden WebView and lets its player
         * request streams; every observation reaches the registered listeners
         * under the hidden tab id `"remote:<tabId>"`, so the caller can
         * attach it to the live tab as it arrives. Images are off — the
         * hidden view only needs the player, not the page's pictures. No
         * WebChromeClient is attached, so a `window.open` from the page is
         * dropped instead of escaping the hidden view.
         */
        override suspend fun discover(
            pageUrl: String,
            tabId: String,
        ) {
            withContext(Dispatchers.Main) {
                val hiddenTabId = remoteTabId(tabId)
                val settled = CompletableDeferred<Unit>()
                val playAttempted = AtomicBoolean(false)
                val graceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
                val webView = WebView(context.applicationContext)
                try {
                    val jsBridge = SnifferJsBridge(sniffer)
                    runCatching { webView.addJavascriptInterface(jsBridge, "AlRaadSniffer") }
                    webView.webViewClient =
                        webViewIntegration.webViewClient(
                            onPageStart = { view, url ->
                                val token = jsBridge.bindPage(url, hiddenTabId)
                                if (token.isNotEmpty()) {
                                    runCatching { view.evaluateJavascript(FetchXhrCaptureScript.build(token), null) }
                                }
                            },
                            onPageFinished = { view ->
                                // Lazy player: try play once, then a server
                                // button if the page shows no video at all,
                                // then give the player the grace period to
                                // request the stream.
                                if (playAttempted.compareAndSet(false, true)) {
                                    runCatching { view.evaluateJavascript(PlayAttemptScript.PLAY_JS, null) }
                                    runCatching { view.evaluateJavascript(PlayAttemptScript.SERVER_JS, null) }
                                }
                                graceScope.launch {
                                    delay(PAGE_SETTLED_GRACE_MS)
                                    settled.complete(Unit)
                                }
                            },
                            onRequestObserved = { url, headers, pageUrl, method ->
                                sniffer.onRequestObserved(
                                    url,
                                    headers,
                                    null,
                                    StreamSource.NETWORK,
                                    pageUrl,
                                    hiddenTabId,
                                    method,
                                )
                            },
                        )
                    with(webView.settings) {
                        @Suppress("SetJavaScriptEnabled")
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        mediaPlaybackRequiresUserGesture = false
                        allowFileAccess = false
                        allowContentAccess = false
                        loadsImagesAutomatically = false
                        blockNetworkImage = true
                    }
                    webView.loadUrl(pageUrl)
                    withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { settled.await() }
                } finally {
                    graceScope.cancel()
                    runCatching {
                        webView.stopLoading()
                        webView.destroy()
                    }
                }
            }
        }
    }
