package com.alraad.feature.player.impl

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.DownloadListener
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import java.util.concurrent.atomic.AtomicBoolean

private const val PROBE_TIMEOUT_MS = 15_000L

/**
 * Diagnostics only. When the player gets an HTTP 403 for a media URL, loads the same URL once in a
 * hidden WebView (same Referer) and logs what the Chromium stack was answered. Runs at most once per
 * playback, never keeps the WebView, and gives up after [PROBE_TIMEOUT_MS].
 */
internal class WebViewStatusProbe(
    private val context: Context,
    private val logger: DiagnosticsLogger,
) {
    private val armed = AtomicBoolean(true)
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    fun rearm() = armed.set(true)

    fun probe(
        url: String,
        referer: String?,
    ) {
        if (armed.compareAndSet(true, false)) handler.post { start(url, referer) }
    }

    private fun start(
        url: String,
        referer: String?,
    ) {
        val webView = runCatching { WebView(context.applicationContext) }.getOrNull() ?: return
        val finished = AtomicBoolean(false)
        val finish = { result: String ->
            if (finished.compareAndSet(false, true)) {
                logger.log(
                    DiagCategory.PLAYER,
                    DiagLevel.INFO,
                    "WebView probe",
                    mapOf("url" to url, "referer" to referer.orEmpty(), "result" to result),
                )
                runCatching {
                    webView.stopLoading()
                    webView.destroy()
                }
            }
        }
        webView.setDownloadListener(
            DownloadListener { _, _, _, mimeType, length ->
                finish("accepted (download offered) mime=$mimeType length=$length")
            },
        )
        webView.webViewClient =
            object : WebViewClient() {
                override fun onReceivedHttpError(
                    view: WebView,
                    request: WebResourceRequest,
                    errorResponse: WebResourceResponse,
                ) {
                    if (request.isForMainFrame) finish("http ${errorResponse.statusCode}")
                }

                override fun onPageFinished(
                    view: WebView,
                    pageUrl: String,
                ) {
                    finish("page finished without http error")
                }
            }
        handler.postDelayed({ finish("no answer within $PROBE_TIMEOUT_MS ms") }, PROBE_TIMEOUT_MS)
        webView.loadUrl(url, referer?.let { mapOf("Referer" to it) }.orEmpty())
    }
}
