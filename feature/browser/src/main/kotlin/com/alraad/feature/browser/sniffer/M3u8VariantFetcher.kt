package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamUrl
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Downloads an HLS playlist the way the page's player fetched it (same
 * headers the sniffer captured) and returns its variants when it is a master
 * playlist. Anything else — media playlist, fetch failure, oversize body —
 * yields an empty list, never an exception.
 */
internal object M3u8VariantFetcher {
    private const val CONNECT_TIMEOUT_MS = 3_000
    private const val READ_TIMEOUT_MS = 3_000
    private const val MAX_BYTES = 512 * 1024

    suspend fun fetchVariants(stream: StreamUrl): List<StreamVariant> {
        if (stream.format != StreamFormat.HLS) return emptyList()
        return withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(stream.url).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = CONNECT_TIMEOUT_MS
                    connection.readTimeout = READ_TIMEOUT_MS
                    connection.instanceFollowRedirects = true
                    stream.headers.forEach { (name, value) ->
                        runCatching { connection.setRequestProperty(name, value) }
                    }
                    if (connection.responseCode !in 200..299) return@runCatching emptyList<StreamVariant>()
                    val content =
                        connection.inputStream.bufferedReader().use { reader ->
                            val chars = CharArray(MAX_BYTES)
                            var read = 0
                            var total = 0
                            while (total < MAX_BYTES) {
                                read = reader.read(chars, total, MAX_BYTES - total)
                                if (read < 0) break
                                total += read
                            }
                            String(chars, 0, total)
                        }
                    M3u8Parser.parse(stream.url, content).variants
                } finally {
                    connection.disconnect()
                }
            }.getOrElse { emptyList() }
        }
    }
}
