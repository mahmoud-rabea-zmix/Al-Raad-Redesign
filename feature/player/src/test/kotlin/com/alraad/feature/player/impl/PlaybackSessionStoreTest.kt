package com.alraad.feature.player.impl

import android.content.Context
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.test.core.app.ApplicationProvider
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Session persistence round-trips: request, position, speed, quality, resize mode. */
@RunWith(RobolectricTestRunner::class)
class PlaybackSessionStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun session(positionMs: Long = 12_000L) =
        SavedPlaybackSession(
            request =
                PlaybackRequest(
                    sources =
                        listOf(
                            StreamUrl(
                                url = "https://cdn.example/v.m3u8",
                                format = StreamFormat.HLS,
                                source = StreamSource.NETWORK,
                                headers = mapOf("Referer" to "https://page.example/watch"),
                            ),
                        ),
                    sourcePageUrl = "https://page.example/watch",
                    sourceTabId = "tab-1",
                ),
            positionMs = positionMs,
            speed = 1.25f,
            qualityHeight = 720,
            subtitlesDisabled = false,
            subtitleLanguage = "ar",
            audioLanguage = "ar",
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT,
        )

    @Test
    fun `save and load round-trips the full session in a fresh store`() {
        PlaybackSessionStore(context).save(session())
        val loaded = PlaybackSessionStore(context).load()

        assertEquals(session(), loaded)
    }

    @Test
    fun `savePosition updates only the position`() {
        val store = PlaybackSessionStore(context)
        store.save(session(positionMs = 1_000L))
        store.savePosition(5_000L)

        val loaded = PlaybackSessionStore(context).load()
        assertEquals(5_000L, loaded?.positionMs)
        assertEquals(session().request, loaded?.request)
        assertEquals(720, loaded?.qualityHeight)
    }

    @Test
    fun `clear removes the session and a corrupt entry loads as null`() {
        val store = PlaybackSessionStore(context)
        store.save(session())
        store.clear()
        assertNull(PlaybackSessionStore(context).load())

        // Corrupt entry: hand-written garbage under the store's key must never crash-restore.
        context.getSharedPreferences("alraad_playback_session", Context.MODE_PRIVATE)
            .edit().putString("session", "{not json").apply()
        assertNull(PlaybackSessionStore(context).load())
    }
}
