package com.alraad.core.addon

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What an add-on request sends and keeps, against a real socket. */
class AddonHttpCookiesTest {
    private lateinit var server: HttpServer
    private var base = ""
    private val seenCookies = mutableListOf<String?>()

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/challenge") { exchange ->
            val body = "<html><title>Just a moment...</title><body>__cf_chl_opt</body></html>".toByteArray()
            exchange.responseHeaders.add("cf-mitigated", "challenge")
            exchange.sendResponseHeaders(403, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/set") { exchange ->
            exchange.responseHeaders.add("Set-Cookie", "cf_clearance=abc123; Path=/; HttpOnly")
            val body = "set".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/echo") { exchange ->
            seenCookies.add(exchange.requestHeaders.getFirst("Cookie"))
            val body = "<html>real page</html>".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        base = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun stop() {
        server.stop(0)
    }

    @Test
    fun `a challenge answer is reported as a challenge`() {
        val http = AddonHttp()
        val response = runBlocking { http.get("$base/challenge") }
        assertEquals(403, response.status)
        assertTrue(response.challenged)
        assertFalse(response.ok)
    }

    @Test
    fun `a cookie the site set is sent on the next request`() {
        val jar = InMemoryAddonCookieJar()
        val http = AddonHttp(cookieJar = jar)
        runBlocking { http.get("$base/set") }
        val response = runBlocking { http.get("$base/echo") }
        assertTrue(response.ok)
        assertEquals("cf_clearance=abc123", seenCookies.last())
        assertEquals("cf_clearance", jar.cookiesFor("$base/").single().name)
    }

    @Test
    fun `without a jar no cookie is sent`() {
        val http = AddonHttp()
        runBlocking { http.get("$base/echo") }
        assertNull(seenCookies.last())
    }

    @Test
    fun `a request can opt out of cookies`() {
        val jar = InMemoryAddonCookieJar()
        val http = AddonHttp(cookieJar = jar)
        runBlocking { http.get("$base/set") }
        runBlocking { http.get("$base/echo", useCookies = false) }
        assertNull(seenCookies.last())
    }
}
