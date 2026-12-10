package com.alraad.feature.browser

import com.alraad.feature.browser.sniffer.M3u8Parser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class M3u8ParserTest {
    @Test fun `master playlist lists variants with absolute urls`() {
        val content =
            """
            #EXTM3U
            #EXT-X-VERSION:3
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            1080p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720
            https://cdn.example/720p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=800000
            low/index.m3u8
            """.trimIndent()
        val parsed = M3u8Parser.parse("https://cdn.example/master.m3u8", content)
        assertTrue(parsed.isMaster)
        assertEquals(
            listOf(
                "https://cdn.example/1080p.m3u8",
                "https://cdn.example/720p.m3u8",
                "https://cdn.example/low/index.m3u8",
            ),
            parsed.variants.map { it.url },
        )
        assertEquals(5_000_000L, parsed.variants[0].bandwidth)
        assertEquals("1920x1080", parsed.variants[0].resolution)
        assertEquals("1280x720", parsed.variants[1].resolution)
        assertEquals(null, parsed.variants[2].resolution)
    }

    @Test fun `media playlist is not a master`() {
        val content =
            """
            #EXTM3U
            #EXT-X-TARGETDURATION:10
            #EXTINF:10.0,
            segment0.ts
            #EXTINF:10.0,
            segment1.ts
            """.trimIndent()
        val parsed = M3u8Parser.parse("https://cdn.example/media.m3u8", content)
        assertFalse(parsed.isMaster)
        assertTrue(parsed.variants.isEmpty())
    }

    @Test fun `empty and garbage playlists yield no variants`() {
        assertFalse(M3u8Parser.parse("https://cdn.example/x.m3u8", "").isMaster)
        assertFalse(M3u8Parser.parse("https://cdn.example/x.m3u8", "not a playlist").isMaster)
    }
}
