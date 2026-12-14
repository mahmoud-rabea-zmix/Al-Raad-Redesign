package com.alraad.feature.player.impl

import com.alraad.core.common.contracts.SubtitleTrack
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads one subtitle file the site offered. Null means it could not be read. */
interface SubtitleFetcher {
    suspend fun fetch(track: SubtitleTrack): String?
}

/**
 * Downloads a subtitle file the way the player itself would: only the header names the player
 * allows on a subtitle request, no cookies of its own, a short timeout, and a size cap so a
 * mislabelled URL cannot fill the phone.
 */
class HttpSubtitleFetcher
    @Inject
    constructor() : SubtitleFetcher {
        override suspend fun fetch(track: SubtitleTrack): String? =
            withContext(Dispatchers.IO) {
                runCatching {
                    val connection =
                        (URL(track.url).openConnection() as HttpURLConnection).apply {
                            requestMethod = "GET"
                            connectTimeout = TIMEOUT_MS
                            readTimeout = TIMEOUT_MS
                            instanceFollowRedirects = true
                            setRequestProperty("User-Agent", USER_AGENT)
                            track.requestHeaders
                                .filterKeys { name -> name.lowercase() in SAFE_HEADER_NAMES }
                                .forEach { (name, value) -> setRequestProperty(name, value) }
                        }
                    try {
                        if (connection.responseCode !in 200..299) return@runCatching null
                        val bytes = connection.inputStream.use { stream -> stream.readBytes() }
                        if (bytes.size > MAX_BYTES) return@runCatching null
                        String(bytes, Charsets.UTF_8)
                    } finally {
                        connection.disconnect()
                    }
                }.getOrNull()
            }

        private companion object {
            const val TIMEOUT_MS: Int = 15_000
            const val MAX_BYTES: Int = 4 * 1024 * 1024
            const val USER_AGENT: String = "Mozilla/5.0 (Linux; Android 13)"
            val SAFE_HEADER_NAMES: Set<String> =
                setOf("referer", "origin", "user-agent", "accept", "accept-language", "cookie")
        }
    }
