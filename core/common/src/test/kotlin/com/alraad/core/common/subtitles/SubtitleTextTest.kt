package com.alraad.core.common.subtitles

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Reading a subtitle file, writing it back, and knowing what needs translating. */
class SubtitleTextTest {
    @Test
    fun `webvtt cues keep their timings and lose their markup`() {
        val body =
            """
            WEBVTT

            NOTE this is a comment

            00:00:01.000 --> 00:00:03.500 align:start position:10%
            <i>Hello</i> there

            00:01:05.250 --> 00:01:07.000
            Second line
            """.trimIndent()

        val cues = SubtitleText.parse(body)

        assertEquals(2, cues.size)
        assertEquals(1_000L, cues[0].startMs)
        assertEquals(3_500L, cues[0].endMs)
        assertEquals("Hello there", cues[0].text)
        assertEquals(65_250L, cues[1].startMs)
        assertEquals("Second line", cues[1].text)
    }

    @Test
    fun `subrip cues with commas and index lines are read too`() {
        val body =
            """
            1
            00:00:02,000 --> 00:00:04,000
            First line

            2
            00:00:05,500 --> 00:00:06,000
            Second line
            """.trimIndent()

        val cues = SubtitleText.parse(body)

        assertEquals(listOf("First line", "Second line"), cues.map { it.text })
        assertEquals(2_000L, cues[0].startMs)
        assertEquals(5_500L, cues[1].startMs)
    }

    @Test
    fun `blocks without a timing, or with no text left, are skipped`() {
        val body = "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\n<i> </i>\n\njunk block\n"

        assertTrue(SubtitleText.parse(body).isEmpty())
    }

    @Test
    fun `a written file reads back as the same cues`() {
        val cues =
            listOf(
                SubtitleCue(startMs = 1_000, endMs = 2_500, text = "مرحبا"),
                SubtitleCue(startMs = 3_725_000, endMs = 3_727_000, text = "سطر تاني"),
            )

        val written = SubtitleText.toVtt(cues)

        assertTrue(written.startsWith("WEBVTT"))
        assertTrue(written.contains("00:00:01.000 --> 00:00:02.500"))
        assertTrue(written.contains("01:02:05.000 --> 01:02:07.000"))
        assertEquals(cues, SubtitleText.parse(written))
    }

    @Test
    fun `arabic lines are recognised and latin lines are not`() {
        assertTrue(SubtitleText.looksArabic("مرحبا بيك في البيت"))
        assertFalse(SubtitleText.looksArabic("Hello and welcome home"))
        assertFalse(SubtitleText.looksArabic("42 -- 43"))
    }

    @Test
    fun `an arabic track is recognised from its code or from its name`() {
        assertTrue(SubtitleText.isArabicTrack("ar", "Arabic"))
        assertTrue(SubtitleText.isArabicTrack("ar-SA", "العربية"))
        assertTrue(SubtitleText.isArabicTrack("ara", "Track 2"))
        assertTrue(SubtitleText.isArabicTrack(null, "عربي"))
        assertFalse(SubtitleText.isArabicTrack("en", "English"))
        assertFalse(SubtitleText.isArabicTrack(null, "Forced"))
    }

    @Test
    fun `batches keep the order and respect both limits`() {
        val lines = (1..45).map { "line $it" }

        val batches = SubtitleText.batches(lines, maxLines = 20, maxChars = 10_000)

        assertEquals(listOf(20, 20, 5), batches.map { it.size })
        assertEquals(lines, batches.flatten())
    }

    @Test
    fun `a batch never runs past the character limit`() {
        val lines = listOf("a".repeat(400), "b".repeat(400), "c".repeat(400))

        val batches = SubtitleText.batches(lines, maxLines = 20, maxChars = 900)

        // Two 400-character lines fit one 900-character request; the third cannot join them.
        assertEquals(2, batches.size)
        assertEquals(listOf(2, 1), batches.map { it.size })
        assertTrue(batches.all { batch -> batch.sumOf { it.length } <= 900 })
        assertEquals(lines, batches.flatten())
    }

    @Test
    fun `repeated lines are translated once and reused`() {
        val cues =
            listOf(
                SubtitleCue(0, 1_000, "Again"),
                SubtitleCue(1_000, 2_000, "Again"),
                SubtitleCue(2_000, 3_000, "Once"),
            )

        assertEquals(listOf("Again", "Once"), SubtitleText.uniqueTexts(cues))

        val translated = SubtitleText.translated(cues, mapOf("Again" to "تاني", "Once" to "مرة"))

        assertEquals(listOf("تاني", "تاني", "مرة"), translated.map { it.text })
        assertEquals(listOf(0L, 1_000L, 2_000L), translated.map { it.startMs })
    }
}
