package com.alraad.feature.browser.web

import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import com.alraad.core.common.contracts.AppSettings

/** Applies hardened WebView settings driven by AppSettings (frozen contract). */
object SafeWebViewConfig {
    /** Desktop user agent, sent when the user picks "سطح مكتب"; mobile keeps the WebView default. */
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled") // user-controlled via AppSettings
    fun apply(
        webView: WebView,
        settings: AppSettings,
    ) {
        with(webView.settings) {
            javaScriptEnabled = settings.javaScriptEnabled
            if (settings.userAgentMode == "desktop") {
                userAgentString = DESKTOP_USER_AGENT
            }
            mixedContentMode =
                if (settings.mixedContentAllowed) {
                    WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                } else {
                    WebSettings.MIXED_CONTENT_NEVER_ALLOW
                }
            allowFileAccess = false
            allowContentAccess = false
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
            domStorageEnabled = true
            databaseEnabled = false
            // Multiple windows stay technically supported so popup requests route
            // through WebChromeClient.onCreateWindow, which rejects them (see
            // PopupBlockingWebChromeClient). With support disabled, window.open()
            // would instead replace the current page as a top-level navigation.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
        }
    }
}
