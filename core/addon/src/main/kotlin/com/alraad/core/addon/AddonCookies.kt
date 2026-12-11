package com.alraad.core.addon

import java.net.URI

/** One cookie, as a site set it. `expiresAt` of 0 means it lives until the app closes. */
data class AddonCookie(
    val name: String,
    val value: String,
    val domain: String = "",
    val path: String = "/",
    val expiresAt: Long = 0L,
    val secure: Boolean = false,
)

/**
 * Where the add-on's cookies live. The app fills this from the same store the browser uses, so a
 * cookie the user's own session earned is also there for an add-on request, and one an add-on
 * request earns is there for the browser.
 */
interface AddonCookieJar {
    fun cookiesFor(url: String): List<AddonCookie>

    fun store(
        url: String,
        setCookie: List<String>,
    )
}

/** Reading and matching cookies: the rules a browser applies, kept small and testable. */
object AddonCookies {
    private const val MAX_AGE = "max-age"
    private const val EXPIRES = "expires"

    fun parse(
        header: String,
        requestUrl: String,
        now: Long,
    ): AddonCookie? {
        val parts = header.split(';').map { it.trim() }
        val pair = parts.firstOrNull().orEmpty()
        val name = pair.substringBefore('=', "").trim()
        val value = pair.substringAfter('=', "").trim()
        if (name.isEmpty()) return null
        val attributes = parts.drop(1)
        val host = hostOf(requestUrl)
        val domain = attribute(attributes, "domain")?.trimStart('.').orEmpty().ifEmpty { host }
        return AddonCookie(
            name = name,
            value = value,
            domain = domain.lowercase(),
            path = attribute(attributes, "path")?.takeIf { it.startsWith("/") } ?: defaultPath(requestUrl),
            expiresAt = expiresAt(attributes, now),
            secure = attributes.any { it.equals("secure", ignoreCase = true) },
        )
    }

    /** The cookies that apply to a request: right domain, right path, not expired, https for secure. */
    fun matching(
        cookies: List<AddonCookie>,
        url: String,
        now: Long,
    ): List<AddonCookie> {
        val host = hostOf(url).lowercase()
        val path = pathOf(url)
        val https = url.startsWith("https://", ignoreCase = true)
        return cookies.filter { cookie ->
            !isExpired(cookie, now) &&
                domainMatches(cookie.domain, host) &&
                path.startsWith(cookie.path) &&
                (!cookie.secure || https)
        }
    }

    fun headerValue(cookies: List<AddonCookie>): String = cookies.joinToString("; ") { "${it.name}=${it.value}" }

    fun isExpired(
        cookie: AddonCookie,
        now: Long,
    ): Boolean = cookie.expiresAt != 0L && cookie.expiresAt <= now

    private fun attribute(
        attributes: List<String>,
        name: String,
    ): String? =
        attributes
            .firstOrNull { it.lowercase().startsWith("$name=") }
            ?.substringAfter('=')
            ?.trim()

    private fun expiresAt(
        attributes: List<String>,
        now: Long,
    ): Long {
        val maxAge = attribute(attributes, MAX_AGE)?.toLongOrNull()
        if (maxAge != null) return if (maxAge <= 0L) 1L else now + maxAge * 1000
        val expires = attribute(attributes, EXPIRES).orEmpty()
        // SimpleDateFormat, not java.time: the app still runs on API 24, where java.time is absent.
        return runCatching {
            java.text
                .SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
                .parse(expires)
                ?.time ?: 0L
        }.getOrDefault(0L)
    }

    private fun defaultPath(url: String): String {
        val path = pathOf(url)
        if (path.isEmpty() || path == "/") return "/"
        return path.substringBeforeLast('/', "/").ifEmpty { "/" }
    }

    private fun pathOf(url: String): String = runCatching { URI(url).path.orEmpty().ifEmpty { "/" } }.getOrDefault("/")

    private fun hostOf(url: String): String = runCatching { URI(url).host.orEmpty() }.getOrDefault("")

    private fun domainMatches(
        cookieDomain: String,
        host: String,
    ): Boolean = host == cookieDomain || host.endsWith(".$cookieDomain")
}

/** A jar kept in memory. The app uses the browser's own store; this one is for tests and fallbacks. */
class InMemoryAddonCookieJar(
    private val now: () -> Long = System::currentTimeMillis,
) : AddonCookieJar {
    private val cookies = mutableListOf<AddonCookie>()

    override fun cookiesFor(url: String): List<AddonCookie> = synchronized(cookies) { AddonCookies.matching(cookies.toList(), url, now()) }

    override fun store(
        url: String,
        setCookie: List<String>,
    ) {
        val parsed = setCookie.mapNotNull { AddonCookies.parse(it, url, now()) }
        if (parsed.isEmpty()) return
        synchronized(cookies) {
            parsed.forEach { cookie ->
                cookies.removeAll { it.name == cookie.name && it.domain == cookie.domain && it.path == cookie.path }
                if (!AddonCookies.isExpired(cookie, now())) cookies.add(cookie)
            }
        }
    }

    fun clear() {
        synchronized(cookies) { cookies.clear() }
    }
}
