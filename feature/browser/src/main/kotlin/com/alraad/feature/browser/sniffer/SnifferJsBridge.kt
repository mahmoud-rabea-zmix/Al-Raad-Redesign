package com.alraad.feature.browser.sniffer

import android.webkit.JavascriptInterface
import com.alraad.core.common.contracts.StreamSource
import java.net.URI
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

class SnifferJsBridge(
    private val sniffer: StreamSniffer,
) {
    private val pageContext = AtomicReference<PageContext?>(null)
    private val early = ArrayDeque<String>()
    private val pendingPage = AtomicReference<Pair<String, String>?>(null)

    fun bindPage(
        pageUrl: String,
        tabId: String,
    ): String {
        if (!isHttpUrl(pageUrl) || tabId.isBlank()) {
            clearPage()
            return ""
        }
        val token = UUID.randomUUID().toString()
        pageContext.set(PageContext(pageUrl, tabId, token))
        val pending = synchronized(early) { early.toList().also { early.clear() } }
        pending.forEach { handle(it, replay = true) }
        return token
    }

    /** A page at [url] started loading for [tabId] (null url: any callback). A later start replaces it; any navigation cancels it. */
    fun expectPage(
        tabId: String,
        url: String,
    ) {
        pageContext.set(null) // the old document is no longer the page; early reports of the new one stay buffered
        pendingPage.set(url to tabId)
    }

    /** Binds the expected page when [callbackUrl] is its document; a callback of an older start leaves it pending. */
    fun bindPending(callbackUrl: String): String {
        val pending = pendingPage.get()
        val ok = pending != null && pending.first == callbackUrl && pendingPage.compareAndSet(pending, null)
        return if (pending != null && ok) bindPage(callbackUrl, pending.second) else ""
    }

    /** Drops the bound page and everything buffered for the next one (navigation requested, JS toggled, new load). */
    fun clearPage() {
        pendingPage.set(null)
        pageContext.set(null)
        synchronized(early) { early.clear() }
    }

    @Suppress("ReturnCount")
    @JavascriptInterface
    fun onRequestObserved(payload: String) = handle(payload, replay = false)

    @Suppress("ReturnCount")
    private fun handle(
        payload: String,
        replay: Boolean,
    ) {
        if (payload.isEmpty() || payload.length > MAX_PAYLOAD_LENGTH) return
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return
        val context = pageContext.get()
        if (context == null) {
            // A document-start script can report before onPageStarted binds its page: hold a few for that page only.
            if (isHttpUrl(json.optString("pageUrl"))) {
                synchronized(early) {
                    if (early.size >= MAX_EARLY) early.removeFirst()
                    early.addLast(payload)
                }
            }
            return
        }
        // pushState/#hash changes keep the origin and iframes report from a sub frame: both stay with the bound page's
        // tab. A top-frame report from another origin is a stale document and is dropped.
        if (!belongsToBoundPage(json, context.pageUrl, replay)) return
        val token = json.optString("token")
        if (token.isNotEmpty() && token != context.token) return
        val url = json.optString("url").takeIf(::isHttpUrl) ?: return
        val headers = safeHeaders(json.optJSONObject("headers") ?: return)
        sniffer.onRequestObserved(
            url = url,
            headers = headers,
            contentType = headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value,
            source = StreamSource.JS_BRIDGE,
            pageUrl = context.pageUrl,
            tabId = context.tabId,
        )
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

    /**
     * Live reports come from the bound document and its frames, so pushState/#hash and iframes stay on the tab. A
     * buffered report cannot be told from a late report of the page being left, so only an exact top-frame page match
     * is replayed. Early sub frame reports are dropped; the network path still attributes those requests.
     */
    private fun belongsToBoundPage(
        json: JSONObject,
        boundPage: String,
        replay: Boolean,
    ): Boolean {
        val reported = json.optString("pageUrl")
        val subFrame = json.optBoolean("subFrame")
        return when {
            replay -> !subFrame && reported == boundPage
            subFrame -> true
            else -> reported == boundPage || origin(reported) == origin(boundPage)
        }
    }

    private fun origin(value: String): String? =
        runCatching { URI(value) }.getOrNull()?.let { uri ->
            "${uri.scheme}://${uri.host}" + if (uri.port == -1) "" else ":${uri.port}"
        }

    private fun isHttpUrl(value: String): Boolean =
        value.isNotBlank() && value.length <= MAX_URL_LENGTH &&
            runCatching { URI(value) }.getOrNull()?.let { uri ->
                (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) &&
                    !uri.host.isNullOrBlank() && uri.userInfo == null
            } == true

    private data class PageContext(val pageUrl: String, val tabId: String, val token: String)

    private companion object {
        const val MAX_PAYLOAD_LENGTH = 16_384
        const val MAX_EARLY = 32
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
