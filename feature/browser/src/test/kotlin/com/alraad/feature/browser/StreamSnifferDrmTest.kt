package com.alraad.feature.browser

import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagEntry
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.StreamListener
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.browser.sniffer.StreamSniffer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamSnifferDrmTest {
    private val logs = mutableListOf<DiagEntry>()
    private val fakeLogger =
        object : DiagnosticsLogger {
            override fun log(
                category: DiagCategory,
                level: DiagLevel,
                message: String,
                details: Map<String, String>,
            ) {
                logs += DiagEntry(timestamp = 0, category = category, level = level, message = message, details = details)
            }

            override fun observeLogs(): Flow<List<DiagEntry>> = flowOf(emptyList())

            override suspend fun exportAsText() = ""

            override suspend fun clear() = Unit
        }

    @Test fun `license request attaches to the last detected stream and is not itself a stream`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        sniffer.onRequestObserved("https://cdn.example/video.m3u8", emptyMap(), "application/vnd.apple.mpegurl")
        val result = sniffer.onRequestObserved("https://lic.example/widevine/license", mapOf("Authorization" to "Bearer t"))
        assertNull(result)
        assertEquals(1, updates.size)
        assertEquals("https://lic.example/widevine/license", updates[0].drmLicenseUrl)
        assertEquals(mapOf("Authorization" to "Bearer t"), updates[0].drmLicenseRequestHeaders)
        assertTrue(logs.any { it.message == "DRM license request detected" })
    }

    @Test fun `drm-prefixed media URL is still classified as a stream, not a license request`() {
        val sniffer = StreamSniffer(fakeLogger)
        val detected = sniffer.onRequestObserved("https://cdn.example/drm/manifest.mpd", emptyMap(), "application/dash+xml")
        assertEquals("https://cdn.example/drm/manifest.mpd", detected?.url)
        assertTrue(logs.none { it.message == "DRM license request detected" })
    }

    @Test fun `interleaved license requests attach to the stream of the page that issued them`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        sniffer.onRequestObserved(
            "https://cdn-a.example/movie.m3u8",
            emptyMap(),
            "application/vnd.apple.mpegurl",
            pageUrl = "https://page-a.example/watch",
        )
        sniffer.onRequestObserved(
            "https://cdn-b.example/show.mpd",
            emptyMap(),
            "application/dash+xml",
            pageUrl = "https://page-b.example/play",
        )
        // License XHR for page B's stream arrives while page A's stream is the most recent.
        sniffer.onRequestObserved(
            "https://lic-b.example/widevine",
            mapOf("Authorization" to "Bearer b"),
            pageUrl = "https://page-b.example/play",
        )
        sniffer.onRequestObserved(
            "https://lic-a.example/widevine",
            mapOf("Authorization" to "Bearer a"),
            pageUrl = "https://page-a.example/watch",
        )
        assertEquals(2, updates.size)
        assertEquals("https://cdn-b.example/show.mpd", updates[0].url)
        assertEquals("https://lic-b.example/widevine", updates[0].drmLicenseUrl)
        assertEquals(mapOf("Authorization" to "Bearer b"), updates[0].drmLicenseRequestHeaders)
        assertEquals("https://cdn-a.example/movie.m3u8", updates[1].url)
        assertEquals("https://lic-a.example/widevine", updates[1].drmLicenseUrl)
        assertEquals(mapOf("Authorization" to "Bearer a"), updates[1].drmLicenseRequestHeaders)
    }

    @Test fun `license request on a page with no detected stream stays unattached`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        sniffer.onRequestObserved(
            "https://cdn-a.example/movie.m3u8",
            emptyMap(),
            "application/vnd.apple.mpegurl",
            pageUrl = "https://page-a.example/watch",
        )
        // License request arrives from a different page that has no detected stream.
        sniffer.onRequestObserved(
            "https://lic-b.example/widevine",
            mapOf("Authorization" to "Bearer b"),
            pageUrl = "https://page-b.example/play",
        )
        assertTrue(updates.isEmpty())
        assertTrue(logs.any { it.message == "DRM license request detected" })
    }

    @Test fun `license request without a prior stream only logs diagnostics`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        assertNull(sniffer.onRequestObserved("https://lic.example/drm/licensekey"))
        assertTrue(updates.isEmpty())
        assertTrue(logs.any { it.message == "DRM license request detected" })
    }

    @Test fun `getlicense endpoint and bare license query count as license requests`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        sniffer.onRequestObserved("https://cdn.example/video.m3u8", emptyMap(), "application/vnd.apple.mpegurl")
        sniffer.onRequestObserved("https://lic.example/api/getlicense", mapOf("Authorization" to "Bearer g"))
        assertEquals("https://lic.example/api/getlicense", updates.last().drmLicenseUrl)
        sniffer.onRequestObserved("https://lic.example/api?license=abc", mapOf("Authorization" to "Bearer q"))
        assertEquals("https://lic.example/api?license=abc", updates.last().drmLicenseUrl)
        assertEquals(mapOf("Authorization" to "Bearer q"), updates.last().drmLicenseRequestHeaders)
    }

    @Test fun `license observed after manifest and segments attaches to the manifest, not the segment`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        val page = "https://page.example/watch"
        sniffer.onRequestObserved(
            "https://cdn.example/movie.mpd",
            emptyMap(),
            "application/dash+xml",
            pageUrl = page,
        )
        sniffer.onRequestObserved(
            "https://cdn.example/video_0_init.mp4",
            emptyMap(),
            "video/mp4",
            pageUrl = page,
        )
        sniffer.onRequestObserved(
            "https://cdn.example/video_0_1.mp4",
            emptyMap(),
            "video/mp4",
            pageUrl = page,
        )
        sniffer.onRequestObserved(
            "https://lic.example/widevine",
            mapOf("Authorization" to "Bearer m"),
            pageUrl = page,
        )
        assertEquals(1, updates.size)
        assertEquals("https://cdn.example/movie.mpd", updates[0].url)
        assertEquals("https://lic.example/widevine", updates[0].drmLicenseUrl)
    }

    @Test fun `license observed with no manifest on the page still attaches to the last stream`() {
        val sniffer = StreamSniffer(fakeLogger)
        val updates = mutableListOf<StreamUrl>()
        sniffer.registerListener(
            object : StreamListener {
                override fun onStreamDetected(stream: StreamUrl) = Unit

                override fun onStreamUpdated(stream: StreamUrl) {
                    updates += stream
                }
            },
        )
        sniffer.onRequestObserved("https://cdn.example/clip.mp4", emptyMap(), "video/mp4")
        sniffer.onRequestObserved("https://lic.example/widevine", mapOf("Authorization" to "Bearer m"))
        assertEquals(1, updates.size)
        assertEquals("https://cdn.example/clip.mp4", updates[0].url)
        assertEquals("https://lic.example/widevine", updates[0].drmLicenseUrl)
    }

    @Test fun `license observed before any stream attaches to the next manifest on the same page`() {
        val sniffer = StreamSniffer(fakeLogger)
        sniffer.onRequestObserved(
            "https://lic.example/widevine",
            mapOf("Authorization" to "Bearer early"),
            pageUrl = "https://page-a.example/watch",
        )
        val detected =
            sniffer.onRequestObserved(
                "https://cdn-a.example/movie.mpd",
                emptyMap(),
                "application/dash+xml",
                pageUrl = "https://page-a.example/watch",
            )
        assertEquals("https://lic.example/widevine", detected?.drmLicenseUrl)
        assertEquals(mapOf("Authorization" to "Bearer early"), detected?.drmLicenseRequestHeaders)
        // The buffered license never leaks to another page.
        val other =
            sniffer.onRequestObserved(
                "https://cdn-b.example/show.mpd",
                emptyMap(),
                "application/dash+xml",
                pageUrl = "https://page-b.example/play",
            )
        assertNull(other?.drmLicenseUrl)
    }
}
