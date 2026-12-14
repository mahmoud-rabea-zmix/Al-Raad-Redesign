package com.alraad.feature.player

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.alraad.core.common.contracts.SubtitleTrack
import com.alraad.core.common.subtitles.SubtitleText
import com.alraad.feature.player.impl.ArabicSubtitleProvider
import com.alraad.feature.player.impl.SubtitleFetcher
import com.alraad.feature.player.impl.SubtitleTranslator
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Arabic track the player attaches when the site offers only a foreign subtitle file. */
@RunWith(RobolectricTestRunner::class)
class ArabicSubtitleProviderTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private class FakeFetcher(
        private val body: String?,
    ) : SubtitleFetcher {
        override suspend fun fetch(track: SubtitleTrack): String? = body
    }

    private class FakeTranslator(
        private val answer: (List<String>) -> List<String>?,
    ) : SubtitleTranslator {
        val asked = mutableListOf<List<String>>()

        override suspend fun translate(lines: List<String>): List<String>? {
            asked.add(lines)
            return answer(lines)
        }
    }

    private fun track(
        url: String = "https://cdn.example/sub.srt",
        language: String? = "en",
        label: String = "English",
    ) = SubtitleTrack(
        id = "sub-1",
        url = url,
        mimeType = "application/x-subrip",
        language = language,
        label = label,
        sourcePageUrl = "https://site.example/watch",
        sourceTabId = "tab-1",
    )

    private val englishFile =
        """
        1
        00:00:01,000 --> 00:00:03,000
        Hello there

        2
        00:00:04,000 --> 00:00:06,000
        Goodbye now
        """.trimIndent()

    @Test
    fun `a foreign file comes back as an arabic track with the same timings`() =
        runTest {
            val provider =
                ArabicSubtitleProvider(
                    context,
                    FakeTranslator { lines -> lines.map { "AR:" + it } },
                    FakeFetcher(englishFile),
                )

            val arabic = provider.arabicTrackFor(track())

            assertEquals("ar", arabic?.language)
            assertEquals(ArabicSubtitleProvider.LABEL, arabic?.label)
            assertEquals("text/vtt", arabic?.mimeType)
            assertTrue(arabic!!.id.startsWith(ArabicSubtitleProvider.TRANSLATED_PREFIX))
            assertTrue(arabic.url.startsWith("file:"))

            val written = SubtitleText.parse(java.io.File(java.net.URI(arabic.url)).readText())
            assertEquals(listOf("AR:Hello there", "AR:Goodbye now"), written.map { it.text })
            assertEquals(listOf(1_000L, 4_000L), written.map { it.startMs })
        }

    @Test
    fun `a track the site already offers in arabic is left alone`() =
        runTest {
            val provider =
                ArabicSubtitleProvider(
                    context,
                    FakeTranslator { lines -> lines },
                    FakeFetcher(englishFile),
                )

            assertNull(provider.arabicTrackFor(track(language = "ar", label = "العربية")))
            assertNull(provider.arabicTrackFor(track(language = null, label = "عربي")))
        }

    @Test
    fun `a file that cannot be read, or has no cues, produces no track`() =
        runTest {
            val unreadable =
                ArabicSubtitleProvider(context, FakeTranslator { lines -> lines }, FakeFetcher(null))
            val empty =
                ArabicSubtitleProvider(context, FakeTranslator { lines -> lines }, FakeFetcher("WEBVTT\n\n"))

            assertNull(unreadable.arabicTrackFor(track()))
            assertNull(empty.arabicTrackFor(track()))
        }

    @Test
    fun `a file that is already arabic is not translated`() =
        runTest {
            val translator = FakeTranslator { lines -> lines }
            val provider = ArabicSubtitleProvider(context, translator, FakeFetcher("1\n00:00:01,000 --> 00:00:02,000\nمرحبا بيك\n"))

            assertNull(provider.arabicTrackFor(track()))
            assertTrue(translator.asked.isEmpty())
        }

    @Test
    fun `a failing translation produces no track instead of a half translated one`() =
        runTest {
            val provider =
                ArabicSubtitleProvider(
                    context,
                    FakeTranslator { null },
                    FakeFetcher(englishFile),
                )

            assertNull(provider.arabicTrackFor(track()))
        }

    @Test
    fun `a local file is not sent anywhere`() =
        runTest {
            val translator = FakeTranslator { lines -> lines }
            val provider = ArabicSubtitleProvider(context, translator, FakeFetcher(englishFile))

            assertNull(provider.arabicTrackFor(track(url = "file:///data/user/0/local.srt")))
            assertTrue(translator.asked.isEmpty())
        }
}
