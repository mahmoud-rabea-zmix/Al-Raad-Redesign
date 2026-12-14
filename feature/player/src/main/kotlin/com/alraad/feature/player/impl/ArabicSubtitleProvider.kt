package com.alraad.feature.player.impl

import android.content.Context
import com.alraad.core.common.contracts.SubtitleTrack
import com.alraad.core.common.subtitles.SubtitleCue
import com.alraad.core.common.subtitles.SubtitleText
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Builds the Arabic version of a subtitle file the site already offers.
 *
 * The app captures the site's subtitle files for the player, so nothing is scraped here: the file
 * is downloaded with the same safe headers the player would send, its timings are kept exactly,
 * and only the text is replaced. The result is written next to the app's cache and handed back as
 * one more track, so it appears in the player's subtitle menu like any other language.
 *
 * A track that is already Arabic returns null: the site's own Arabic is shown as it is.
 */
@Singleton
class ArabicSubtitleProvider
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val translator: SubtitleTranslator,
        private val fetcher: SubtitleFetcher,
    ) {
        /** The Arabic track for [track], or null when there is nothing to translate or it failed. */
        @Suppress("ReturnCount")
        suspend fun arabicTrackFor(track: SubtitleTrack): SubtitleTrack? {
            if (SubtitleText.isArabicTrack(track.language, track.label)) return null
            if (!track.url.startsWith("http://") && !track.url.startsWith("https://")) return null
            return withContext(Dispatchers.IO) {
                val cached = cacheFile(track)
                if (cached.isFile && cached.length() > 0L) return@withContext trackOf(track, cached)
                val body = fetcher.fetch(track) ?: return@withContext null
                val cues = SubtitleText.parse(body)
                if (cues.isEmpty()) return@withContext null
                if (cues.all { cue -> SubtitleText.looksArabic(cue.text) }) return@withContext null
                val translations = translate(cues) ?: return@withContext null
                val arabic = SubtitleText.translated(cues, translations)
                if (arabic.isEmpty()) return@withContext null
                cached.parentFile?.mkdirs()
                runCatching { cached.writeText(SubtitleText.toVtt(arabic)) }.getOrNull() ?: return@withContext null
                trackOf(track, cached)
            }
        }

        @Suppress("ReturnCount")
        private suspend fun translate(cues: List<SubtitleCue>): Map<String, String>? {
            val lines = SubtitleText.uniqueTexts(cues)
            if (lines.isEmpty()) return null
            val translations = mutableMapOf<String, String>()
            for (batch in SubtitleText.batches(lines, maxLines = 20, maxChars = 600)) {
                val answered = translator.translate(batch) ?: return null
                if (answered.size != batch.size) return null
                batch.forEachIndexed { index, line -> translations[line] = answered[index] }
            }
            return translations.takeIf { it.isNotEmpty() }
        }

        private fun trackOf(
            original: SubtitleTrack,
            file: File,
        ): SubtitleTrack =
            SubtitleTrack(
                id = TRANSLATED_PREFIX + original.id,
                url =
                    android.net.Uri
                        .fromFile(file)
                        .toString(),
                mimeType = "text/vtt",
                language = LANGUAGE,
                label = LABEL,
                sourcePageUrl = original.sourcePageUrl,
                sourceTabId = original.sourceTabId,
            )

        private fun cacheFile(track: SubtitleTrack): File {
            val digest = MessageDigest.getInstance("SHA-1").digest(track.url.toByteArray())
            val name = digest.joinToString("") { byte -> "%02x".format(byte) }
            return File(File(context.cacheDir, CACHE_DIR), "$name.ar.vtt")
        }

        companion object {
            const val LANGUAGE: String = "ar"
            const val LABEL: String = "العربية (مترجمة)"
            const val TRANSLATED_PREFIX: String = "translated:"

            private const val CACHE_DIR: String = "arabic-subtitles"
        }
    }
