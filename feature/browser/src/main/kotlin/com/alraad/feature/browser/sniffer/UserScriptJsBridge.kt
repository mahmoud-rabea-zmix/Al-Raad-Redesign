package com.alraad.feature.browser.sniffer

import android.webkit.JavascriptInterface
import com.alraad.core.common.contracts.UserScriptReportStore
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

/**
 * JS-to-native bridge for user scripts: the injected wrapper reports that
 * the script ran, the results the script chose to send with
 * `AlRaad.report(label, value)`, and any error it threw — all into the
 * shared [UserScriptReportStore], which the settings UI reads.
 *
 * One token per top-level page load, like [SnifferJsBridge]: a report with
 * a stale token is ignored, so one page cannot fake another page's script
 * results. Reports only ever add display lines to a script's own run;
 * the bridge exposes no app action and no data.
 */
class UserScriptJsBridge(
    private val store: UserScriptReportStore,
) {
    private val pageToken = AtomicReference<String?>(null)

    /** Binds this page load; returns the token the injected wrapper must pass back, or "" off http(s). */
    fun bindPage(
        pageUrl: String,
        tabId: String,
    ): String {
        if (!isHttpUrl(pageUrl) || tabId.isBlank()) {
            clearPage()
            return ""
        }
        // A frame of this same load may already have asked for the token
        // through [token]; that token stays the page's token.
        return pageToken.get() ?: bindNewToken()
    }

    /**
     * The token of the page load in progress, for a script running inside a
     * frame: document-start scripts run before [bindPage], and a sub-frame
     * cannot see a token the top document received. One token per page load,
     * so a frame reports into the same run as the page it belongs to. Off
     * http(s) there is nothing to report and the token is empty.
     */
    @JavascriptInterface
    fun token(url: String): String = if (!isHttpUrl(url)) "" else pageToken.get() ?: bindNewToken()

    private fun bindNewToken(): String {
        val token = UUID.randomUUID().toString()
        return if (pageToken.compareAndSet(null, token)) token else pageToken.get() ?: ""
    }

    fun clearPage() = pageToken.set(null)

    @JavascriptInterface
    fun ran(
        token: String,
        scriptId: String,
        pageUrl: String,
    ) {
        if (token != pageToken.get()) return
        store.recordRun(scriptId, pageUrl)
    }

    @JavascriptInterface
    fun report(
        token: String,
        scriptId: String,
        label: String,
        value: String,
    ) {
        if (token != pageToken.get()) return
        store.recordReport(scriptId, label, value)
    }

    @JavascriptInterface
    fun error(
        token: String,
        scriptId: String,
        message: String,
    ) {
        if (token != pageToken.get()) return
        store.recordError(scriptId, message)
    }

    private fun isHttpUrl(value: String): Boolean = value.startsWith("http://") || value.startsWith("https://")
}
