package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.StreamUrl
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Tests a captured link before it is sent to the player: one plain GET with
 * the captured headers, disconnected as soon as the status arrives — the
 * body is never read. True means the link answers, false means it is
 * provably dead (401/403/404/410), null means the test itself was
 * inconclusive (timeout, 5xx, redirect loop) and playback must proceed
 * anyway. A probe never blocks playback: it only lets the player skip a
 * link that is already known dead and try the next one first.
 */
internal object StreamPreflight {
    private const val CONNECT_TIMEOUT_MS = 2_000
    private const val READ_TIMEOUT_MS = 2_000
    private val DEAD_CODES = setOf(401, 403, 404, 410)

    suspend fun probe(stream: StreamUrl): Boolean? =
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(stream.url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = CONNECT_TIMEOUT_MS
                    connection.readTimeout = READ_TIMEOUT_MS
                    connection.instanceFollowRedirects = true
                    stream.headers.forEach { (name, value) ->
                        runCatching { connection.setRequestProperty(name, value) }
                    }
                    when (val code = connection.responseCode) {
                        in 200..299 -> true
                        in DEAD_CODES -> false
                        else -> null
                    }
                } finally {
                    connection.disconnect()
                }
            }.getOrNull()
        }
}
