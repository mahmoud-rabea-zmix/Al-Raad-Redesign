package com.alraad.feature.browser.web

import android.graphics.Bitmap
import android.os.Message
import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger

/**
 * Blocks window.open() popups that are NOT user-triggered. A popup that IS a
 * user tap (for example a channel tile with target="_blank") is first opened
 * in a hidden child WebView that only exists to learn the target URL:
 * an ad target dies there, silently, and the current page continues
 * untouched; a real page takes over the current tab, which is how a normal
 * browser behaves. Also forwards real page progress so the loading bar is
 * driven by the WebView, not by a fixed value, and forwards the page's own
 * fullscreen request so the player's fullscreen button works.
 */
class PopupBlockingWebChromeClient(
    private val logger: DiagnosticsLogger,
    private val onProgressChanged: (Int) -> Unit = {},
    private val isAdBlocked: (url: String, sourceUrl: String) -> Boolean = { _, _ -> false },
    private val showCustomViewHandler: (View, WebChromeClient.CustomViewCallback) -> Unit = { _, _ -> },
    private val hideCustomViewHandler: () -> Unit = {},
) : WebChromeClient() {
    /** Last URL seen for this client, so a fullscreen request can be logged with its page. */
    @Volatile
    private var lastUrl: String? = null

    override fun onProgressChanged(
        view: WebView,
        newProgress: Int,
    ) {
        super.onProgressChanged(view, newProgress)
        lastUrl = view.url ?: lastUrl
        onProgressChanged(newProgress)
    }

    /**
     * The page asked to show a view fullscreen (a player's own fullscreen
     * button). WebView refuses the request outright when this is not
     * overridden, which is why every site's fullscreen button did nothing.
     */
    override fun onShowCustomView(
        view: View,
        callback: CustomViewCallback,
    ) {
        logger.log(
            DiagCategory.WEBVIEW,
            DiagLevel.INFO,
            "Fullscreen requested",
            mapOf("url" to (lastUrl ?: "")),
        )
        showCustomViewHandler(view, callback)
    }

    override fun onHideCustomView() {
        logger.log(
            DiagCategory.WEBVIEW,
            DiagLevel.INFO,
            "Fullscreen left by the page",
            mapOf("url" to (lastUrl ?: "")),
        )
        hideCustomViewHandler()
    }

    override fun onCreateWindow(
        view: WebView,
        isDialog: Boolean,
        isUserGesture: Boolean,
        resultMsg: Message,
    ): Boolean {
        if (!isUserGesture) {
            logger.log(
                DiagCategory.WEBVIEW,
                DiagLevel.INFO,
                "Popup blocked",
                mapOf("url" to (view.url ?: ""), "isDialog" to isDialog.toString(), "isUserGesture" to isUserGesture.toString()),
            )
            return false
        }
        // User tap: the child stays hidden — it only learns the target URL.
        val child = WebView(view.context)
        child.webViewClient =
            object : WebViewClient() {
                override fun onPageStarted(
                    childView: WebView,
                    url: String,
                    favicon: Bitmap?,
                ) {
                    if (url.isBlank() || url == "about:blank") return
                    if (isAdBlocked(url, view.url.orEmpty())) {
                        logger.log(
                            DiagCategory.WEBVIEW,
                            DiagLevel.INFO,
                            "Popup ad blocked",
                            mapOf("url" to url),
                        )
                        runCatching { childView.destroy() }
                        return
                    }
                    logger.log(
                        DiagCategory.WEBVIEW,
                        DiagLevel.INFO,
                        "Popup opened in tab",
                        mapOf("url" to url),
                    )
                    view.loadUrl(url)
                    runCatching { childView.destroy() }
                }

                override fun onPageFinished(
                    childView: WebView,
                    url: String,
                ) {
                    if (childView.url.isNullOrBlank() || childView.url == "about:blank") {
                        runCatching { childView.destroy() }
                    }
                }
            }
        (resultMsg.obj as? WebView.WebViewTransport)?.webView = child
        resultMsg.sendToTarget()
        return true
    }
}
