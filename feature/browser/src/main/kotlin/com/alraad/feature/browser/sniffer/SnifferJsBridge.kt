package com.alraad.feature.browser.sniffer

import android.webkit.JavascriptInterface
import com.alraad.core.common.contracts.StreamSource
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

/**
 * JS-to-native bridge for the in-page capture scripts.
 *
 * One token per top-level page load. The main frame's script also installs the
 * capture patch into same-origin iframes (cross-origin frames cannot be
 * reached from the parent, so they keep relying on the network layer); each
 * frame it reaches registers its own URL through [registerFrame], and reports
 * from a registered frame arrive with source [StreamSource.IFRAME]. A report
 * whose page URL was never registered is rejected, so one page cannot spoof
 * another page's observations.
 *
 * The bridge also derives Referer/Origin from the reporting page: JS cannot
 * read those forbidden headers, but the real request carries them, and the
 * player needs them (and the saved link needs them) to play protected streams.
 *
 * Subtitle reports (<track> elements) arrive through [onSubtitleObserved]
 * and feed the [SubtitleSniffer] directly; the hidden refresh view has no
 * subtitle sniffer, so its track elements are ignored.
 */
class SnifferJsBridge(
    private val sniffer: StreamSniffer,
    private val subtitleSniffer: SubtitleSniffer? = null,
) {
    private val pageContext = AtomicReference<PageContext?>(null)

    fun bindPage(
        pageUrl: String,
        tabId: String,
    ): String {
        if (!isHttpUrl(pageUrl) || tabId.isBlank()) {
            clearPage()
            return ""
        }
        val token = UUID.randomUUID().toString()
        pageContext.set(PageContext(pageUrl, tabId, token, mutableSetOf()))
        return token
    }

    fun clearPage() = pageContext.set(null)

    /**
     * Registers a same-origin iframe URL for the current page token. Called by
     * the main frame's script for every frame it installs the patch into.
     * Unknown tokens and non-http(s) URLs are ignored.
     */
    @JavascriptInterface
    fun registerFrame(
        token: String,
        frameUrl: String,
    ) {
        val context = pageContext.get() ?: return
        if (token != context.token || !isHttpUrl(frameUrl)) return
        synchronized(context.frames) {
            context.frames += frameUrl
        }
    }

    @Suppress("ReturnCount")
    @JavascriptInterface
    fun onRequestObserved(payload: String) {
        onObserved(payload, StreamSource.JS_BRIDGE)
    }

    @Suppress("ReturnCount")
    @JavascriptInterface
    fun onDomObserved(payload: String) {
        onObserved(payload, StreamSource.DOM)
    }

    /** A <track> element's subtitle URL, validated exactly like a stream report. */
    @JavascriptInterface
    fun onSubtitleObserved(payload: String) {
        val report = parseReport(payload) ?: return
        val url = report.rawUrl.takeIf(::isHttpUrl) ?: return
        subtitleSniffer?.onRequestObserved(url, report.headers, report.pageUrl, report.tabId)
    }

    /** Shared token/page/frame validation for every JS report; null when rejected. */
    private fun parseReport(payload: String): ParsedReport? {
        if (payload.isEmpty() || payload.length > MAX_PAYLOAD_LENGTH) return null
        val context = pageContext.get() ?: return null
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return null
        if (json.optString("token") != context.token) return null
        val pageUrl = json.optString("pageUrl").takeIf(::isHttpUrl) ?: return null
        val isFrame =
            pageUrl != context.pageUrl &&
                synchronized(context.frames) { pageUrl in context.frames }
        if (pageUrl != context.pageUrl && !isFrame) return null
        val headers = withReferer(json.optJSONObject("headers") ?: return null, pageUrl)
        return ParsedReport(pageUrl, json.optString("url"), headers, isFrame, context.tabId)
    }

    @Suppress("ReturnCount")
    private fun onObserved(
        payload: String,
        defaultSource: StreamSource,
    ) {
        val report = parseReport(payload) ?: return
        val rawUrl = report.rawUrl
        // A <video> playing from blob: has no network URL to capture — the
        // real source is hidden inside the player's JS/MSE pipeline. Log it
        // once per page so the log shows WHY nothing was captured there.
        if (rawUrl.startsWith("blob:") && defaultSource == StreamSource.DOM) {
            sniffer.onUnresolvableVideoObserved(rawUrl, report.pageUrl, report.tabId)
            return
        }
        val url = rawUrl.takeIf(::isHttpUrl) ?: return
        val source =
            when {
                defaultSource == StreamSource.DOM -> StreamSource.DOM
                report.isFrame -> StreamSource.IFRAME
                else -> StreamSource.JS_BRIDGE
            }
        sniffer.onRequestObserved(
            url = url,
            headers = report.headers,
            contentType = report.headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value,
            source = source,
            pageUrl = report.pageUrl,
            tabId = report.tabId,
        )
    }

    /** Adds Referer/Origin from the reporting page when the script could not read them. */
    private fun withReferer(
        source: JSONObject,
        pageUrl: String,
    ): Map<String, String> {
        val headers = safeHeaders(source).toMutableMap()
        if (headers.keys.none { it.equals("Referer", ignoreCase = true) }) {
            headers["Referer"] = pageUrl
        }
        if (headers.keys.none { it.equals("Origin", ignoreCase = true) }) {
            runCatching { URI(pageUrl) }.getOrNull()?.let { uri ->
                if (!uri.host.isNullOrBlank()) {
                    headers["Origin"] = "${uri.scheme}://${uri.host}"
                }
            }
        }
        return headers
    }

    @Suppress("ComplexCondition")
    private fun safeHeaders(source: JSONObject): Map<String, String> =
        buildMap {
            val keys = source.keys()
            var count = 0
            while (keys.hasNext() && count < MAX_HEADERS) {
                val rawName = keys.next()
                val name = rawName.lowercase()
                val value = source.optString(rawName)
                if (
                    name in SAFE_HEADERS && value.isNotBlank() && value.length <= MAX_HEADER_VALUE_LENGTH &&
                    value.none { it.code < 0x20 || it.code == 0x7f }
                ) {
                    put(HEADER_NAMES.getValue(name), value)
                    count++
                }
            }
        }

    private fun isHttpUrl(value: String): Boolean =
        value.isNotBlank() && value.length <= MAX_URL_LENGTH &&
            runCatching { URI(value) }.getOrNull()?.let { uri ->
                (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
                    !uri.host.isNullOrBlank() && uri.userInfo == null
            } == true

    private data class PageContext(
        val pageUrl: String,
        val tabId: String,
        val token: String,
        val frames: MutableSet<String>,
    )

    private data class ParsedReport(
        val pageUrl: String,
        val rawUrl: String,
        val headers: Map<String, String>,
        val isFrame: Boolean,
        val tabId: String,
    )

    private companion object {
        const val MAX_PAYLOAD_LENGTH = 16_384
        const val MAX_URL_LENGTH = 8_192
        const val MAX_HEADERS = 12
        const val MAX_HEADER_VALUE_LENGTH = 1_024
        val SAFE_HEADERS = setOf("accept", "authorization", "content-type", "range")
        val HEADER_NAMES =
            mapOf(
                "accept" to "Accept",
                "authorization" to "Authorization",
                "content-type" to "Content-Type",
                "range" to "Range",
            )
    }
}
