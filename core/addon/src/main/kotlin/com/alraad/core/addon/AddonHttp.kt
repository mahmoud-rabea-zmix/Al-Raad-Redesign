package com.alraad.core.addon

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A response body with the few facts a repository or an add-on needs. */
data class AddonHttpResponse(
    val status: Int,
    val bytes: ByteArray,
    val contentType: String?,
) {
    val ok: Boolean get() = status in 200..299

    fun text(): String = bytes.toString(charset())

    private fun charset(): java.nio.charset.Charset {
        val name =
            contentType
                ?.lowercase()
                ?.substringAfter("charset=", "")
                ?.trim()
                ?.substringBefore(';')
                .orEmpty()
        return runCatching {
            java.nio.charset.Charset
                .forName(name)
        }.getOrNull() ?: Charsets.UTF_8
    }
}

/**
 * The app's own HTTP client for repositories and add-ons. Kept on `HttpURLConnection` so no new
 * dependency is added; every add-on request goes through the same size and time limits.
 */
class AddonHttp(
    private val timeoutMs: Int = 20_000,
    private val maxBytes: Int = 8 * 1024 * 1024,
) {
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): AddonHttpResponse = withContext(Dispatchers.IO) { request(url, headers) }

    private fun request(
        url: String,
        headers: Map<String, String>,
    ): AddonHttpResponse {
        val connection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
            }
        return try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { readLimited(it) } ?: ByteArray(0)
            AddonHttpResponse(status, body, connection.contentType)
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(stream: InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(chunk)
            if (read <= 0) break
            total += read
            if (total > maxBytes) throw IOException("الملف أكبر من الحد المسموح")
            output.write(chunk, 0, read)
        }
        return output.toByteArray()
    }

    companion object {
        const val USER_AGENT: String =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0 Mobile Safari/537.36 AlRaad"
    }
}
