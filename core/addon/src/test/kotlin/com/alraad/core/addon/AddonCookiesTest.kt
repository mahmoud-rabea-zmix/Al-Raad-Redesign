package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cookie rules a browser applies, kept to what an add-on request needs. */
class AddonCookiesTest {
    private val now = 1_700_000_000_000L

    @Test
    fun `reads a name a value and the attributes a site sets`() {
        val cookie =
            AddonCookies.parse(
                "cf_clearance=abc123; Path=/; Domain=.example.com; Secure; HttpOnly; Max-Age=3600",
                "https://www.example.com/page",
                now,
            )
        requireNotNull(cookie)
        assertEquals("cf_clearance", cookie.name)
        assertEquals("abc123", cookie.value)
        assertEquals("example.com", cookie.domain)
        assertEquals("/", cookie.path)
        assertTrue(cookie.secure)
        assertEquals(now + 3_600_000, cookie.expiresAt)
    }

    @Test
    fun `a cookie with no domain belongs to the host that set it`() {
        val cookie = AddonCookies.parse("session=1", "https://api.example.com/a/b", now)
        requireNotNull(cookie)
        assertEquals("api.example.com", cookie.domain)
        // No Path attribute means the folder the request was in.
        assertEquals("/a", cookie.path)
        assertEquals(0L, cookie.expiresAt)
        val rooted = AddonCookies.parse("session=1; Path=/", "https://api.example.com/a/b", now)
        assertEquals("/", rooted?.path)
    }

    @Test
    fun `a header with no name is dropped`() {
        assertNull(AddonCookies.parse("=value; Path=/", "https://example.com/", now))
        assertNull(AddonCookies.parse("", "https://example.com/", now))
    }

    @Test
    fun `max-age zero expires the cookie immediately`() {
        val cookie = AddonCookies.parse("gone=1; Max-Age=0", "https://example.com/", now)
        requireNotNull(cookie)
        assertTrue(AddonCookies.isExpired(cookie, now))
    }

    @Test
    fun `only the cookies for that host path and scheme are sent`() {
        val cookies =
            listOf(
                AddonCookie("a", "1", domain = "example.com", path = "/"),
                AddonCookie("b", "2", domain = "other.com", path = "/"),
                AddonCookie("c", "3", domain = "example.com", path = "/admin"),
                AddonCookie("d", "4", domain = "example.com", path = "/", secure = true),
                AddonCookie("e", "5", domain = "example.com", path = "/", expiresAt = now - 1),
            )
        val forPage = AddonCookies.matching(cookies, "https://www.example.com/admin/users", now)
        assertEquals(listOf("a", "c", "d"), forPage.map { it.name })
        val forHttp = AddonCookies.matching(cookies, "http://example.com/", now)
        assertEquals(listOf("a"), forHttp.map { it.name })
    }

    @Test
    fun `the header keeps every cookie in one line`() {
        val value = AddonCookies.headerValue(listOf(AddonCookie("a", "1"), AddonCookie("b", "2")))
        assertEquals("a=1; b=2", value)
    }

    @Test
    fun `a jar keeps what a site sets and replaces the same cookie`() {
        val jar = InMemoryAddonCookieJar { now }
        jar.store("https://example.com/", listOf("cf_clearance=first; Path=/"))
        jar.store("https://example.com/", listOf("cf_clearance=second; Path=/"))
        assertEquals(listOf("cf_clearance=second"), jar.cookiesFor("https://example.com/x").map { "${it.name}=${it.value}" })
        assertEquals(emptyList<AddonCookie>(), jar.cookiesFor("https://other.com/"))
        jar.clear()
        assertEquals(emptyList<AddonCookie>(), jar.cookiesFor("https://example.com/"))
    }

    @Test
    fun `an expired cookie is not kept`() {
        val jar = InMemoryAddonCookieJar { now }
        jar.store("https://example.com/", listOf("cf_clearance=abc; Max-Age=0"))
        assertEquals(emptyList<AddonCookie>(), jar.cookiesFor("https://example.com/"))
    }
}
