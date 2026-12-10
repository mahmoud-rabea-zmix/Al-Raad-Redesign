package com.alraad.feature.player

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.test.core.app.ApplicationProvider
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.SubtitleTrack
import com.alraad.feature.player.impl.Media3PlayerController
import com.alraad.feature.player.impl.PlaybackRequestHeaderRouter
import com.alraad.feature.player.impl.deepestCause
import com.alraad.feature.player.impl.externalSubtitleTrack
import com.alraad.feature.player.impl.httpStatusOf
import com.alraad.feature.player.impl.isActiveRequest
import com.alraad.feature.player.impl.switchSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class Media3PlayerControllerTest {
    private val noopLogger =
        object : DiagnosticsLogger {
            override fun log(
                category: DiagCategory,
                level: DiagLevel,
                message: String,
                details: Map<String, String>,
            ) = Unit

            override fun observeLogs(): Flow<List<com.alraad.core.common.contracts.DiagEntry>> = flowOf(emptyList())

            override suspend fun exportAsText(): String = ""

            override suspend fun clear() = Unit
        }

    private val controller = Media3PlayerController(ApplicationProvider.getApplicationContext(), noopLogger)

    @After fun tearDown() = controller.release()

    @Test fun `addExternalSubtitle attaches the track to the active request without leaking headers`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
                headers = mapOf("Cookie" to "video-session-secret"),
            )
        controller.play(stream)
        val track = externalSubtitleTrack("content://docs/9", "movie.ar.vtt")!!
        controller.addExternalSubtitle(track)

        val request = requireNotNull(controller.currentPlaybackRequest.value)
        assertEquals(listOf(track), request.subtitles)
        val routed =
            PlaybackRequestHeaderRouter.headersForRequest(
                Uri.parse(track.url),
                stream.headers,
                request.subtitles,
            )
        assertFalse(routed.containsKey("Cookie"))
        assertTrue(routed.isEmpty())
    }

    @Test fun `switchSource rebuilds on the selected source and keeps subtitles`() {
        val dash =
            StreamUrl(
                url = "https://cdn.example.com/a.mpd",
                format = StreamFormat.DASH,
                source = StreamSource.NETWORK,
                headers = mapOf("Cookie" to "dash-session"),
            )
        val hls =
            StreamUrl(
                url = "https://cdn.example.com/a.m3u8",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
            )
        val track = externalSubtitleTrack("content://docs/11", "movie.ar.vtt")!!
        controller.play(PlaybackRequest(sources = listOf(dash, hls), subtitles = listOf(track)))
        controller.switchSource(1)

        val request = requireNotNull(controller.currentPlaybackRequest.value)
        assertEquals(1, request.selectedSourceIndex)
        assertEquals(hls, request.selectedStream)
        assertEquals(hls, controller.currentStream.value)
        assertEquals(listOf(track), request.subtitles)
        assertNotNull(controller.currentPlayer())
    }

    @Test fun `dispose releases only on genuine screen departure`() {
        val hls =
            StreamUrl(
                url = "https://cdn.example.com/a.m3u8",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
            )
        val mp4 =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
            )
        val departing = PlaybackRequest(sources = listOf(hls, mp4))
        controller.play(departing)
        assertTrue("Leaving with the active request must release", controller.isActiveRequest(departing))

        controller.switchSource(1)
        assertFalse("A controller-side swap is not a screen departure", controller.isActiveRequest(departing))
        assertTrue(controller.isActiveRequest(requireNotNull(controller.currentPlaybackRequest.value)))
    }

    @Test fun `switchSource ignores out-of-range and already-selected indexes`() {
        val hls =
            StreamUrl(
                url = "https://cdn.example.com/a.m3u8",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
            )
        val mp4 =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
            )
        controller.play(PlaybackRequest(sources = listOf(hls, mp4)))
        val before = controller.currentPlaybackRequest.value
        controller.switchSource(5)
        controller.switchSource(0)
        assertTrue(controller.currentPlaybackRequest.value === before)
    }

    @Test fun `addExternalSubtitle is a no-op without playback and ignores duplicate urls`() {
        val track = externalSubtitleTrack("content://docs/10", "a.srt")!!
        controller.addExternalSubtitle(track)
        assertNull(controller.currentPlaybackRequest.value)

        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
                headers = emptyMap(),
            )
        controller.play(PlaybackRequest(sources = listOf(stream), subtitles = listOf(track)))
        controller.addExternalSubtitle(track)
        assertEquals(1, controller.currentPlaybackRequest.value!!.subtitles.size)
    }

    @Test fun `play creates a player with headers, pause seek release work`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
                headers = mapOf("Referer" to "https://page.example.com", "Cookie" to "session=abc"),
            )
        controller.play(stream)
        assertNotNull(controller.currentPlayer())
        controller.pause()
        controller.seekTo(1000)
        controller.release()
        assertNull(controller.currentPlayer())
    }

    @Test fun `release frees the player but preserves the stream selection`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
                headers = emptyMap(),
            )
        controller.play(stream)
        controller.release()
        assertNull(controller.currentPlayer())
        assertEquals(stream, controller.currentStream.value)
    }

    @Test fun `stop frees the player and clears the stream selection`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
                headers = emptyMap(),
            )
        controller.play(stream)
        controller.stop()
        assertNull(controller.currentPlayer())
        assertNull(controller.currentStream.value)
    }

    @Test fun `play rebuilds from a preserved selection after release`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
                headers = emptyMap(),
            )
        controller.play(stream)
        controller.release()
        controller.play(stream)
        assertNotNull(controller.currentPlayer())
        assertEquals(stream, controller.currentStream.value)
    }

    @Test fun `play propagates stream drm license url and license request headers to the media item`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/v.mpd",
                format = StreamFormat.DASH,
                source = StreamSource.NETWORK,
                headers = mapOf("Referer" to "https://page.example.com"),
                drmLicenseUrl = "https://lic.example/widevine",
                drmLicenseRequestHeaders = mapOf("Authorization" to "Bearer t"),
            )
        controller.play(stream)
        val drm = controller.currentPlayer()?.currentMediaItem?.localConfiguration?.drmConfiguration
        assertNotNull(drm)
        assertEquals("https://lic.example/widevine", drm?.licenseUri?.toString())
        assertEquals(mapOf("Authorization" to "Bearer t"), drm?.licenseRequestHeaders)
    }

    @Test
    fun `subtitle request headers never inherit video credentials`() {
        val streamHeaders =
            mapOf(
                "Cookie" to "video-session=secret",
                "Authorization" to "Bearer video-secret",
                "Referer" to "https://video.example/watch",
                "User-Agent" to "VideoBrowser/1",
            )
        val subtitle =
            SubtitleTrack(
                id = "tab:page:subtitle",
                url = "https://subtitle.example/ar.vtt",
                mimeType = "text/vtt",
                language = "ar",
                label = "Arabic",
                sourcePageUrl = "https://page.example/watch",
                sourceTabId = "tab-1",
                requestHeaders =
                    mapOf(
                        "Accept" to "text/vtt",
                        "User-Agent" to "SubtitleBrowser/2",
                        "Cookie" to "must-not-be-sent",
                        "Authorization" to "must-not-be-sent",
                    ),
            )

        val subtitleHeaders =
            PlaybackRequestHeaderRouter.headersForRequest(Uri.parse(subtitle.url), streamHeaders, listOf(subtitle))
        val videoHeaders =
            PlaybackRequestHeaderRouter.headersForRequest(Uri.parse("https://video.example/manifest.m3u8"), streamHeaders, listOf(subtitle))

        assertEquals("text/vtt", subtitleHeaders["Accept"])
        assertEquals("SubtitleBrowser/2", subtitleHeaders["User-Agent"])
        assertFalse(subtitleHeaders.containsKey("Cookie"))
        assertFalse(subtitleHeaders.containsKey("Authorization"))
        assertEquals("video-session=secret", videoHeaders["Cookie"])
        assertEquals("Bearer video-secret", videoHeaders["Authorization"])
    }

    @Test
    fun `playback request attaches external subtitle configurations to Media3 item`() {
        val stream =
            StreamUrl(
                url = "https://cdn.example.com/movie.mp4",
                format = StreamFormat.MP4,
                source = StreamSource.NETWORK,
            )
        val subtitle =
            SubtitleTrack(
                id = "tab:page:ar",
                url = "https://cdn.example.com/movie.ar.vtt",
                mimeType = "text/vtt",
                language = "ar",
                label = "Arabic",
                sourcePageUrl = "https://page.example/watch",
                sourceTabId = "tab-1",
            )
        val request =
            PlaybackRequest(
                sources = listOf(stream),
                subtitles = listOf(subtitle),
                sourcePageUrl = subtitle.sourcePageUrl,
                sourceTabId = subtitle.sourceTabId,
            )

        controller.play(request)

        assertEquals(request, controller.currentPlaybackRequest.value)
        val configurations =
            controller.currentPlayer()?.currentMediaItem?.localConfiguration?.subtitleConfigurations
        assertEquals(1, configurations?.size)
        assertEquals("text/vtt", configurations?.single()?.mimeType)
        assertEquals("ar", configurations?.single()?.language)
    }

    @Test fun `switching streams replaces the player so UI state rebinding sees the new instance`() {
        val first =
            StreamUrl(url = "https://cdn.example.com/a.mp4", format = StreamFormat.MP4, source = StreamSource.NETWORK)
        val second =
            StreamUrl(url = "https://cdn.example.com/b.mp4", format = StreamFormat.MP4, source = StreamSource.NETWORK)
        controller.play(first)
        val firstPlayer = controller.currentPlayer()
        assertNotNull(firstPlayer)
        controller.play(second)
        val secondPlayer = controller.currentPlayer()
        assertNotNull(secondPlayer)
        assert(secondPlayer !== firstPlayer) { "play() must replace the player so recomposition rebinding observes a change" }
    }

    @Test fun `quality speed and resize mode survive a source switch`() {
        val hls =
            StreamUrl(url = "https://cdn.example.com/a.m3u8", format = StreamFormat.HLS, source = StreamSource.NETWORK)
        val mp4 =
            StreamUrl(url = "https://cdn.example.com/v.mp4", format = StreamFormat.MP4, source = StreamSource.NETWORK)
        controller.play(PlaybackRequest(sources = listOf(hls, mp4)))
        controller.setQuality(Media3PlayerController.QualityLimit(720))
        controller.setPlaybackSpeed(1.5f)
        controller.setResizeMode(AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
        controller.switchSource(1)

        assertEquals(720, controller.qualityLimit.value?.maxHeight)
        assertEquals(1.5f, controller.playbackSpeed.value!!, 0.001f)
        assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, controller.resizeMode.value)
        assertEquals(1, controller.currentPlaybackRequest.value?.selectedSourceIndex)
    }

    @Test fun `session restores request speed and quality in a fresh controller`() {
        val stream =
            StreamUrl(url = "https://cdn.example.com/v.mp4", format = StreamFormat.MP4, source = StreamSource.NETWORK)
        val request = PlaybackRequest(sources = listOf(stream))
        controller.setQuality(Media3PlayerController.QualityLimit(720))
        controller.setPlaybackSpeed(1.25f)
        controller.play(request)

        val fresh = Media3PlayerController(ApplicationProvider.getApplicationContext(), noopLogger)
        try {
            assertEquals(request, fresh.restoreSession())
            assertEquals(720, fresh.qualityLimit.value?.maxHeight)
            assertEquals(1.25f, fresh.playbackSpeed.value!!, 0.001f)
        } finally {
            fresh.stop()
        }
        controller.stop()
    }

    @Test fun `headersForRequest adds page referer and webview cookies when the stream carries none`() {
        android.webkit.CookieManager.getInstance().setCookie("https://cdn.example.com", "session=abc")
        val headers =
            PlaybackRequestHeaderRouter.headersForRequest(
                Uri.parse("https://cdn.example.com/v.m3u8"),
                emptyMap(),
                emptyList(),
                sourcePageUrl = "https://page.example/watch",
            )
        assertEquals("https://page.example/watch", headers["Referer"])
        assertEquals("session=abc", headers["Cookie"])
    }

    @Test fun `httpStatusOf surfaces the response code behind a playback failure`() {
        val dataSpec = DataSpec(Uri.parse("https://cdn.example.com/video.m3u8"))
        val cause =
            HttpDataSource.InvalidResponseCodeException(403, "Forbidden", null, emptyMap(), dataSpec, ByteArray(0))
        val error = PlaybackException("Source error", cause, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS)
        assertEquals(403, httpStatusOf(error))
        assertEquals(cause, deepestCause(error))
    }

    @Test fun `httpStatusOf is null when no http response code exists`() {
        val plain =
            PlaybackException(
                "Source error",
                java.io.IOException("boom"),
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            )
        assertNull(httpStatusOf(plain))
        val noCause = PlaybackException("Source error", null, PlaybackException.ERROR_CODE_IO_UNSPECIFIED)
        assertNull(httpStatusOf(noCause))
        assertNull(deepestCause(noCause))
    }
}
