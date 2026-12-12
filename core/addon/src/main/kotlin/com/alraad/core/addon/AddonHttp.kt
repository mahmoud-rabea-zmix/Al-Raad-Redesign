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
    /** True when the site answered with a browser challenge instead of its content. */
    val challenged: Boolean = false,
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
 *
 * With a [cookieJar] it sends the cookies the jar holds for the URL and keeps whatever the site sets,
 * which is what lets an add-on read a site whose session lives in the app's browser.
 */
class AddonHttp(
    private val timeoutMs: Int = 20_000,
    // A large IPTV playlist or a big Xtream channel list is still one page; the cap is a guard
    // against a runaway download, not a limit on what an add-on may read.
    private val maxBytes: Int = 24 * 1024 * 1024,
    private val cookieJar: AddonCookieJar? = null,
) {
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        useCookies: Boolean = true,
    ): AddonHttpResponse = withContext(Dispatchers.IO) { request("GET", url, null, headers, useCookies) }

    /** A form POST, which is how several real sites open their player or their server list. */
    suspend fun post(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        useCookies: Boolean = true,
    ): AddonHttpResponse = withContext(Dispatchers.IO) { request("POST", url, body, headers, useCookies) }

    private fun request(
        method: String,
        url: String,
        body: String?,
        headers: Map<String, String>,
        useCookies: Boolean,
    ): AddonHttpResponse {
        val jar = cookieJar?.takeIf { useCookies }
        val connection =
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                headers.forEach { (key, value) -> setRequestProperty(key, value) }
                jar?.let { cookieHeader(it, url) }?.let { setRequestProperty("Cookie", it) }
                if (body != null) {
                    doOutput = true
                    if (getRequestProperty("Content-Type") == null) {
                        setRequestProperty("Content-Type", FORM_CONTENT_TYPE)
                    }
                }
            }
        return try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { readLimited(it) } ?: ByteArray(0)
            val fields = connection.headerFields.orEmpty()
            jar?.let { fields.setCookies()?.let { values -> it.store(url, values) } }
            AddonHttpResponse(
                status = status,
                bytes = body,
                contentType = connection.contentType,
                challenged = AddonChallenges.isChallenge(status, fields, body.toString(Charsets.UTF_8)),
            )
        } finally {
            connection.disconnect()
        }
    }

    private fun cookieHeader(
        jar: AddonCookieJar,
        url: String,
    ): String? = AddonCookies.headerValue(jar.cookiesFor(url)).takeIf { it.isNotEmpty() }

    // headerFields can carry a null key for the status line, so the comparison runs on the literal.
    private fun Map<String, List<String>>.setCookies(): List<String>? =
        entries
            .filter { (name, _) -> "Set-Cookie".equals(name, ignoreCase = true) }
            .flatMap { (_, values) -> values }
            .takeIf { it.isNotEmpty() }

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
        const val FORM_CONTENT_TYPE: String = "application/x-www-form-urlencoded; charset=UTF-8"

        const val USER_AGENT: String =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0 Mobile Safari/537.36 AlRaad"
    }
}
