package com.alraad.feature.browser

import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.SubtitleTrack
import com.alraad.core.common.fakes.FakeDiagnosticsLogger
import com.alraad.feature.browser.sniffer.FetchXhrCaptureScript
import com.alraad.feature.browser.sniffer.SnifferJsBridge
import com.alraad.feature.browser.sniffer.StreamObservationListener
import com.alraad.feature.browser.sniffer.StreamSniffer
import com.alraad.feature.browser.sniffer.SubtitleSniffer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SnifferJsBridgeTest {
    private val logger = FakeDiagnosticsLogger()

    @Test fun `observations retain native page tab and reject stale document tokens`() {
        val sniffer = StreamSniffer(logger)
        var seen: Triple<String?, String?, StreamUrl>? = null
        sniffer.registerObservationListener(
            StreamObservationListener { stream, page, tab -> seen = Triple(page, tab, stream) },
        )
        val bridge = SnifferJsBridge(sniffer)
        val oldPage = "https://old.example/"
        val oldToken = bridge.bindPage(oldPage, "tab-old")
        val page = "https://new.example/"
        val token = bridge.bindPage(page, "tab-new")
        bridge.onRequestObserved(payload(oldToken, oldPage, "https://cdn.example/stale.m3u8"))
        bridge.onRequestObserved(payload(token, page, "https://cdn.example/live.m3u8"))
        assertEquals(
            Triple(page, "tab-new", StreamSource.JS_BRIDGE),
            Triple(seen?.first, seen?.second, seen?.third?.source),
        )
        val script = FetchXhrCaptureScript.build("12345678-1234-1234-1234-123456789abc")
        assertTrue(script.contains("window.fetch = function") && script.contains("XMLHttpRequest.prototype.send"))
    }

    @Test fun `malformed oversized mismatched and non-http inputs are ignored`() {
        val sniffer = StreamSniffer(logger)
        var count = 0
        sniffer.registerObservationListener(StreamObservationListener { _, _, _ -> count++ })
        val bridge = SnifferJsBridge(sniffer)
        val page = "https://page.example/"
        val token = bridge.bindPage(page, "tab")
        listOf(
            "{",
            "x".repeat(16_385),
            payload(token, page, "file:///private/a.m3u8"),
            payload(token, "https://other.example/", "https://cdn.example/a.m3u8"),
        ).forEach(bridge::onRequestObserved)
        assertEquals(0, count)
    }

    @Test fun `registered iframe reports arrive as IFRAME while unregistered pages stay rejected`() {
        val sniffer = StreamSniffer(logger)
        var seen: StreamUrl? = null
        sniffer.registerObservationListener(StreamObservationListener { stream, _, _ -> seen = stream })
        val bridge = SnifferJsBridge(sniffer)
        val page = "https://page.example/"
        val frame = "https://embed.example/player"
        val token = bridge.bindPage(page, "tab")
        bridge.onRequestObserved(payload(token, frame, "https://cdn.example/frame.m3u8"))
        assertEquals(null, seen)
        bridge.registerFrame(token, frame)
        bridge.onRequestObserved(payload(token, frame, "https://cdn.example/frame.m3u8"))
        assertEquals(StreamSource.IFRAME, seen?.source)
        assertEquals("https://cdn.example/frame.m3u8", seen?.url)
    }

    @Test fun `dom observations carry DOM source and a derived referer`() {
        val sniffer = StreamSniffer(logger)
        var stream: StreamUrl? = null
        sniffer.registerObservationListener(StreamObservationListener { value, _, _ -> stream = value })
        val bridge = SnifferJsBridge(sniffer)
        val page = "https://page.example/watch"
        val token = bridge.bindPage(page, "tab")
        bridge.onDomObserved(payload(token, page, "https://cdn.example/movie.mp4"))
        assertEquals(StreamSource.DOM, stream?.source)
        assertEquals(page, stream?.headers?.get("Referer"))
        assertEquals("https://page.example", stream?.headers?.get("Origin"))
    }

    @Test fun `blob video elements are logged once instead of captured`() {
        val sniffer = StreamSniffer(logger)
        var count = 0
        sniffer.registerObservationListener(StreamObservationListener { _, _, _ -> count++ })
        val bridge = SnifferJsBridge(sniffer)
        val page = "https://page.example/"
        val token = bridge.bindPage(page, "tab")
        bridge.onDomObserved(payload(token, page, "blob:https://page.example/abc"))
        bridge.onDomObserved(payload(token, page, "blob:https://page.example/abc"))
        assertEquals(0, count)
        val diagnosticText = runBlocking { logger.exportAsText() }
        assertTrue(diagnosticText.contains("Video element without resolvable source"))
    }

    @Test fun `track element subtitles reach the subtitle sniffer with page and tab`() {
        val sniffer = StreamSniffer(logger)
        val subtitleSniffer = SubtitleSniffer()
        var track: SubtitleTrack? = null
        subtitleSniffer.registerListener(
            SubtitleSniffer.Listener { value -> track = value },
        )
        val bridge = SnifferJsBridge(sniffer, subtitleSniffer)
        val page = "https://page.example/watch"
        val token = bridge.bindPage(page, "tab")
        bridge.onSubtitleObserved(payload(token, page, "https://cdn.example/subs.ar.vtt"))
        assertEquals("https://cdn.example/subs.ar.vtt", track?.url)
        assertEquals(page, track?.sourcePageUrl)
        assertEquals("tab", track?.sourceTabId)
        assertEquals("ar", track?.language)
    }

    @Test fun `subtitle reports with a stale token or a non-subtitle url are ignored`() {
        val sniffer = StreamSniffer(logger)
        val subtitleSniffer = SubtitleSniffer()
        var count = 0
        subtitleSniffer.registerListener(
            SubtitleSniffer.Listener { count++ },
        )
        val bridge = SnifferJsBridge(sniffer, subtitleSniffer)
        val page = "https://page.example/watch"
        val token = bridge.bindPage(page, "tab")
        bridge.onSubtitleObserved(payload("00000000-0000-0000-0000-000000000000", page, "https://cdn.example/subs.vtt"))
        bridge.onSubtitleObserved(payload(token, page, "https://cdn.example/movie.mp4"))
        assertEquals(0, count)
    }

    @Test fun `capture script patches fetch and xhr watches the dom and reaches frames`() {
        val script = FetchXhrCaptureScript.build("12345678-1234-1234-1234-123456789abc")
        assertTrue(script.contains("window.fetch = function"))
        assertTrue(script.contains("XMLHttpRequest.prototype.send"))
        assertTrue(script.contains("MutationObserver"))
        assertTrue(script.contains("onDomObserved"))
        assertTrue(script.contains("registerFrame"))
        assertTrue(script.contains("getResponseHeader"))
        assertTrue(script.contains("audio"))
        assertTrue(script.contains("onSubtitleObserved"))
        assertTrue(script.contains("isMediaLink"))
        assertTrue(script.contains("a[href]"))
        assertTrue(script.contains("setTimeout"))
        assertTrue(script.contains("3000"))
        assertTrue(script.contains("8000"))
    }

    @Test fun `credentials remain available to playback but never enter diagnostics`() {
        val sniffer = StreamSniffer(logger)
        var stream: StreamUrl? = null
        sniffer.registerObservationListener(StreamObservationListener { value, _, _ -> stream = value })
        val bridge = SnifferJsBridge(sniffer)
        val page = "https://page.example/"
        val token = bridge.bindPage(page, "tab")
        val headers =
            JSONObject().put("accept", "application/vnd.apple.mpegurl")
                .put("authorization", "Bearer auth-secret").put("cookie", "cookie-secret")
        bridge.onRequestObserved(payload(token, page, "https://cdn.example/a.m3u8", headers))
        bridge.onRequestObserved(payload(token, page, "https://license.example/widevine", headers))
        assertEquals("Bearer auth-secret", stream?.headers?.get("Authorization"))
        assertEquals("Bearer auth-secret", stream?.drmLicenseRequestHeaders?.get("Authorization"))
        val diagnosticText = runBlocking { logger.exportAsText() }
        assertFalse(
            listOf("auth-secret", "cookie-secret", "Authorization", "Cookie").any(diagnosticText::contains),
        )
    }

    private fun payload(
        token: String,
        page: String,
        url: String,
        headers: JSONObject? = null,
    ): String =
        JSONObject().put("token", token).put("pageUrl", page).put("url", url)
            .put("headers", headers ?: JSONObject().put("accept", "application/vnd.apple.mpegurl")).toString()
}
