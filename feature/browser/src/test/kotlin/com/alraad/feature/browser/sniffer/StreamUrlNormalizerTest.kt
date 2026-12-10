package com.alraad.feature.browser.sniffer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** URL identity for capture dedup: same stream, different cache-busters, is one entry. */
class StreamUrlNormalizerTest {
    @Test
    fun `lowercases scheme and host and sorts query params`() {
        assertEquals(
            "https://cdn.example/v.m3u8?a=1&b=2",
            normalizeStreamUrl("https://CDN.example/v.m3u8?b=2&a=1"),
        )
    }

    @Test
    fun `drops cache busters and fragments`() {
        assertEquals(
            "https://cdn.example/v.m3u8",
            normalizeStreamUrl("https://cdn.example/v.m3u8?t=123&cb=9#frag"),
        )
        assertEquals(
            "https://cdn.example/v.m3u8?x=1",
            normalizeStreamUrl("https://cdn.example/v.m3u8?_t=5&x=1"),
        )
    }

    @Test
    fun `keeps real query params that change the stream`() {
        assertNotEquals(
            normalizeStreamUrl("https://cdn.example/v.m3u8?token=1"),
            normalizeStreamUrl("https://cdn.example/v.m3u8?token=2"),
        )
    }

    @Test
    fun `identity key ignores query tokens and fragments`() {
        assertEquals(
            streamIdentityKey("https://cdn.example/v.m3u8?token=1"),
            streamIdentityKey("https://cdn.example/v.m3u8?token=2&session=abc#frag"),
        )
    }

    @Test
    fun `identity key differs across paths and hosts`() {
        assertNotEquals(
            streamIdentityKey("https://cdn.example/a.m3u8"),
            streamIdentityKey("https://cdn.example/b.m3u8"),
        )
        assertNotEquals(
            streamIdentityKey("https://cdn.example/v.m3u8"),
            streamIdentityKey("https://other.example/v.m3u8"),
        )
    }
}
