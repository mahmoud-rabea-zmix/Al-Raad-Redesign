package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the app turns add-on answers into home rows, a detail page and playable links. */
class AddonBrowseTest {
    private fun addon(
        id: String,
        name: String,
    ) = InstalledAddon(
        id = id,
        repositoryUrl = "https://repo.example/repo.json",
        name = name,
        internalName = id,
        version = 1,
        enabled = true,
        hosts = listOf("api.example.com"),
        filePath = "/data/$id.js",
    )

    @Test
    fun `rows from several add-ons keep the order they were given in`() {
        val sections =
            AddonBrowse.sections(
                listOf(addon("a", "أول"), addon("b", "تاني")),
                mapOf(
                    "a" to AddonRunResult.Payload("""{"rows":[{"title":"صف أ","items":[{"title":"١","url":"https://x/1"}]}]}"""),
                    "b" to AddonRunResult.Payload("""{"rows":[{"title":"صف ب","items":[{"title":"٢","url":"https://x/2"}]}]}"""),
                ),
            )
        assertEquals(listOf("صف أ", "صف ب"), sections.map { it.title })
        assertEquals(listOf("a", "b"), sections.map { it.addonId })
        assertEquals("أول", sections[0].addonName)
    }

    @Test
    fun `an add-on with no home function adds no rows`() {
        val sections =
            AddonBrowse.sections(
                listOf(addon("a", "بدون")),
                mapOf("a" to AddonRunResult.Missing(AddonFunction.HOME)),
            )
        assertTrue(sections.isEmpty())
    }

    @Test
    fun `a failing add-on adds no rows`() {
        val sections =
            AddonBrowse.sections(
                listOf(addon("a", "واقع")),
                mapOf("a" to AddonRunResult.Failure("الموقع رجّع 500")),
            )
        assertTrue(sections.isEmpty())
    }

    @Test
    fun `an add-on missing from the results adds no rows`() {
        assertTrue(AddonBrowse.sections(listOf(addon("a", "غايب")), emptyMap()).isEmpty())
    }

    @Test
    fun `a row with a blank title takes the add-on name`() {
        val sections =
            AddonBrowse.sections(
                listOf(addon("a", "اسم الإضافة")),
                mapOf("a" to AddonRunResult.Payload("""{"rows":[{"title":"","items":[{"title":"١","url":"https://x/1"}]}]}""")),
            )
        assertEquals("اسم الإضافة", sections.single().title)
    }

    @Test
    fun `only web links are playable`() {
        assertTrue(AddonBrowse.isPlayableUrl("https://cdn.example/v.m3u8"))
        assertTrue(AddonBrowse.isPlayableUrl(" http://cdn.example/v.mp4 "))
        assertFalse(AddonBrowse.isPlayableUrl("javascript:alert(1)"))
        assertFalse(AddonBrowse.isPlayableUrl("file:///sdcard/secret.mp4"))
        assertFalse(AddonBrowse.isPlayableUrl("content://media/1"))
        assertFalse(AddonBrowse.isPlayableUrl(""))
        assertFalse(AddonBrowse.isPlayableUrl("https://"))
    }

    @Test
    fun `streams keep only the playable links`() {
        val streams =
            AddonBrowse.streams(
                AddonRunResult.Payload(
                    """[{"url":"file:///etc/passwd"},{"url":"https://cdn.example/v.m3u8","quality":"720p"}]""",
                ),
            )
        assertTrue(streams is AddonStreams.Ready)
        val links = (streams as AddonStreams.Ready).links
        assertEquals(1, links.size)
        assertEquals("https://cdn.example/v.m3u8", links[0].url)
    }

    @Test
    fun `streams with nothing playable are refused`() {
        val streams = AddonBrowse.streams(AddonRunResult.Payload("""[{"url":"javascript:alert(1)"}]"""))
        assertTrue(streams is AddonStreams.Refused)
    }

    @Test
    fun `an add-on without a streams function says so instead of failing`() {
        assertEquals(AddonStreams.None, AddonBrowse.streams(AddonRunResult.Missing(AddonFunction.STREAMS)))
        assertEquals(AddonStreams.None, AddonBrowse.streams(null))
    }

    @Test
    fun `a failing streams call keeps its message`() {
        val streams = AddonBrowse.streams(AddonRunResult.Failure("الموقع رجّع 403"))
        assertEquals("الموقع رجّع 403", (streams as AddonStreams.Refused).message)
    }

    @Test
    fun `the format comes from what the add-on declared first`() {
        assertEquals("hls", AddonBrowse.formatOf("https://cdn.example/live", "m3u8"))
        assertEquals("dash", AddonBrowse.formatOf("https://cdn.example/live", "mpd"))
        assertEquals("mp4", AddonBrowse.formatOf("https://cdn.example/live", "MP4"))
        assertEquals("hls", AddonBrowse.formatOf("https://cdn.example/v.m3u8?token=1", null))
        assertEquals("dash", AddonBrowse.formatOf("https://cdn.example/v.mpd", null))
        assertEquals("mp4", AddonBrowse.formatOf("https://cdn.example/v.mp4#t=1", null))
        assertEquals("unknown", AddonBrowse.formatOf("https://cdn.example/stream", null))
        // An add-on cannot smuggle in a made-up format.
        assertEquals("unknown", AddonBrowse.formatOf("https://cdn.example/stream", "exe"))
    }

    @Test
    fun `a detail answer becomes a detail page and a missing one becomes nothing`() {
        val detail = AddonBrowse.detail(AddonRunResult.Payload("""{"title":"مسلسل","episodes":[{"title":"حلقة","url":"https://x/1"}]}"""))
        assertEquals("مسلسل", detail?.title)
        assertNull(AddonBrowse.detail(AddonRunResult.Missing(AddonFunction.DETAIL)))
        assertNull(AddonBrowse.detail(AddonRunResult.Failure("خطأ")))
    }
}
