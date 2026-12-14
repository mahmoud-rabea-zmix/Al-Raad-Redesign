package com.alraad.feature.player.impl

import com.alraad.core.common.subtitles.SubtitleText
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/** Turns subtitle lines into Arabic. Null means no route answered, so the caller keeps what it had. */
interface SubtitleTranslator {
    suspend fun translate(lines: List<String>): List<String>?
}

/**
 * Arabic translation through the same keyless Google endpoint the translator script uses, called
 * from the app instead of from a page.
 *
 * The source language is left to the service (`sl=auto`), so any language comes back in Arabic. A
 * batch that fails is retried one line at a time before giving up, and a batch whose answer does
 * not line up with what was asked is treated as a failure rather than guessed at.
 */
@Singleton
class GoogleSubtitleTranslator
    @Inject
    constructor() : SubtitleTranslator {
        override suspend fun translate(lines: List<String>): List<String>? {
            if (lines.isEmpty()) return emptyList()
            return withContext(Dispatchers.IO) {
                val out = mutableListOf<String>()
                for (batch in SubtitleText.batches(lines, maxLines = 20, maxChars = 600)) {
                    val answered = request(batch) ?: batch.map { line -> request(listOf(line))?.firstOrNull() ?: return@withContext null }
                    out.addAll(answered)
                }
                if (out.size == lines.size) out else null
            }
        }

        private fun request(lines: List<String>): List<String>? {
            val url =
                buildString {
                    append(BASE)
                    append("?client=dict-chrome-ex&sl=auto&tl=").append(TARGET)
                    lines.forEach { line -> append("&q=").append(URLEncoder.encode(line, "UTF-8")) }
                }
            val body = read(url)
            val parsed = body?.let { text -> runCatching { parse(JSONArray(text)) }.getOrNull() }
            return parsed?.takeIf { answer -> answer.size == lines.size && answer.none { it.isBlank() } }
        }

        /** The raw answer, or null for any status other than a success. */
        private fun read(url: String): String? =
            runCatching {
                val connection =
                    (URL(url).openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = TIMEOUT_MS
                        readTimeout = TIMEOUT_MS
                        setRequestProperty("User-Agent", USER_AGENT)
                    }
                try {
                    connection.inputStream
                        .use { stream -> stream.readBytes().toString(Charsets.UTF_8) }
                        .takeIf { connection.responseCode in 200..299 }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()

        /** The endpoint answers a list of strings, or a list of `[text, language]` pairs. */
        private fun parse(array: JSONArray): List<String> =
            (0 until array.length()).map { index ->
                val value = array.opt(index)
                val text = if (value is JSONArray) value.optString(0) else value.toString()
                text.replace("\\n", "\n").trim()
            }

        private companion object {
            const val BASE: String = "https://clients5.google.com/translate_a/t"
            const val TARGET: String = "ar"
            const val TIMEOUT_MS: Int = 8_000
            const val USER_AGENT: String = "Mozilla/5.0 (Linux; Android 13)"
        }
    }
