package com.alraad.feature.player

import com.alraad.feature.player.impl.HlsAudioCompanion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HlsAudioCompanionTest {
    private val masterUrl = "https://cdn.example/v/playlist.m3u8?t=1"
    private val videoUrl = "https://cdn.example/v/chunklist_hls1080p.m3u8?t=1"
    private val master =
        listOf(
            "#EXTM3U",
            "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"aud\",NAME=\"en\",DEFAULT=YES,URI=\"chunklist_audio0.m3u8\"",
            "#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO=\"aud\"",
            "chunklist_hls1080p.m3u8",
            "#EXT-X-STREAM-INF:BANDWIDTH=1000000,AUDIO=\"aud\"",
            "chunklist_hls480p.m3u8",
        ).joinToString("\n")

    @Test
    fun `audio renditions are made absolute`() {
        val lines = HlsAudioCompanion.audioRenditionLines(master, masterUrl)
        assertEquals(1, lines.size)
        assertTrue(lines[0].contains("URI=\"https://cdn.example/v/chunklist_audio0.m3u8\""))
    }

    @Test
    fun `synthesized master keeps the selected variant and its audio group`() {
        val attrs = HlsAudioCompanion.matchingVariantAttrs(master, masterUrl, videoUrl)
        assertEquals("BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO=\"aud\"", attrs)
        val audio = HlsAudioCompanion.audioRenditionLines(master, masterUrl)
        val text = HlsAudioCompanion.synthesize(videoUrl, audio, attrs)
        assertTrue(text.startsWith("#EXTM3U\n#EXT-X-MEDIA:TYPE=AUDIO"))
        assertTrue(text.contains("#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO=\"aud\""))
        assertTrue(text.trimEnd().endsWith(videoUrl))
        assertFalse(text.contains("480p"))
    }

    @Test
    fun `synthesized master keeps every variant so the player can switch quality`() {
        val text = HlsAudioCompanion.synthesizeAll(master, masterUrl, videoUrl) ?: error("expected a master")
        assertTrue(text.contains("#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1920x1080,AUDIO=\"aud\""))
        assertTrue(text.contains("#EXT-X-STREAM-INF:BANDWIDTH=1000000,AUDIO=\"aud\""))
        assertTrue(text.contains(videoUrl))
        assertTrue(text.contains("https://cdn.example/v/chunklist_hls480p.m3u8"))
        assertTrue(text.contains("URI=\"https://cdn.example/v/chunklist_audio0.m3u8\""))
    }

    @Test
    fun `synthesized master appends the selected variant when the master omits it`() {
        val noMatch = master.replace("chunklist_hls1080p.m3u8", "chunklist_hls720p.m3u8")
        val text = HlsAudioCompanion.synthesizeAll(noMatch, masterUrl, videoUrl) ?: error("expected a master")
        assertTrue(text.contains("chunklist_hls720p.m3u8"))
        assertTrue(text.contains(videoUrl))
    }

    @Test
    fun `synthesized master is null when the master declares no audio`() {
        val videoOnly = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1000000\nchunklist_hls480p.m3u8"
        assertNull(HlsAudioCompanion.synthesizeAll(videoOnly, masterUrl, videoUrl))
    }

    @Test
    fun `audio playlist is told apart from a video playlist`() {
        val audio = "#EXTM3U\n#EXTINF:6,\nseg1.aac\n#EXTINF:6,\nseg2.aac\n"
        val video = "#EXTM3U\n#EXTINF:6,\nseg1.ts\n#EXTINF:6,\nseg2.ts\n"
        assertTrue(HlsAudioCompanion.looksLikeAudioPlaylist(audio, "https://cdn.example/v/a.m3u8"))
        assertFalse(HlsAudioCompanion.looksLikeAudioPlaylist(video, "https://cdn.example/v/v.m3u8"))
        assertTrue(HlsAudioCompanion.looksLikeAudioPlaylist(video, "https://cdn.example/v/chunklist_audio0.m3u8"))
    }

    @Test
    fun `fallback audio line produces a master with a default audio group`() {
        val text =
            HlsAudioCompanion.synthesize(
                videoUrl,
                listOf(HlsAudioCompanion.fallbackAudioLine("https://cdn.example/v/chunklist_audio0.m3u8")),
                null,
            )
        assertTrue(text.contains("GROUP-ID=\"alraad-audio\""))
        assertTrue(text.contains("#EXT-X-STREAM-INF:BANDWIDTH=2000000,AUDIO=\"alraad-audio\""))
    }
}
