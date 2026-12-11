package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shapes an add-on may answer with for home rows, a detail page and streams. */
class AddonApiParseTest {
    @Test
    fun `home rows arrive as an object holding rows`() {
        val rows =
            AddonJson
                .parseHomeRows(
                    """
                    {"rows":[
                      {"title":"حلقات النهاردة","items":[
                        {"title":"باب الحارة","url":"https://api.tvmaze.com/shows/1","poster":"https://img/1.jpg","year":"2006"}
                      ]},
                      {"title":"مسلسلات مقترحة","items":[{"name":"Breaking Bad","link":"https://api.tvmaze.com/shows/2"}]}
                    ]}
                    """.trimIndent(),
                ).orEmpty()
        assertEquals(2, rows.size)
        assertEquals("حلقات النهاردة", rows[0].title)
        assertEquals("https://api.tvmaze.com/shows/1", rows[0].items[0].url)
        assertEquals("2006", rows[0].items[0].year)
        // `name`/`link` are accepted as title/url, so a hand-written add-on still lists.
        assertEquals("Breaking Bad", rows[1].items[0].title)
        assertEquals("https://api.tvmaze.com/shows/2", rows[1].items[0].url)
    }

    @Test
    fun `home rows arrive as a bare array and empty rows are dropped`() {
        val rows =
            AddonJson
                .parseHomeRows(
                    """[{"title":"فاضي","items":[]},{"title":"فيه","items":[{"title":"عنصر","url":"https://x/y"}]}]""",
                ).orEmpty()
        assertEquals(1, rows.size)
        assertEquals("فيه", rows[0].title)
    }

    @Test
    fun `a single row object is read as one row`() {
        val rows = AddonJson.parseHomeRows("""{"title":"صف واحد","items":[{"title":"أ","url":"https://x/1"}]}""").orEmpty()
        assertEquals(1, rows.size)
        assertEquals("صف واحد", rows[0].title)
    }

    @Test
    fun `junk is not read as rows`() {
        assertNull(AddonJson.parseHomeRows("not json"))
        assertNull(AddonJson.parseHomeRows("\"just text\""))
        assertEquals(emptyList<AddonHomeRow>(), AddonJson.parseHomeRows("[]"))
    }

    @Test
    fun `a detail page carries the poster the description and the episodes`() {
        val detail =
            AddonJson.parseDetail(
                """
                {
                  "title":"باب الحارة",
                  "url":"https://api.tvmaze.com/shows/1",
                  "poster":"https://img/big.jpg",
                  "description":"حارة شامية",
                  "year":"2006",
                  "genres":["دراما","عائلي"],
                  "episodes":[
                    {"title":"S01E01 · البداية","url":"https://api.tvmaze.com/episodes/10","season":1,"episode":1}
                  ]
                }
                """.trimIndent(),
            )
        requireNotNull(detail)
        assertEquals("باب الحارة", detail.title)
        assertEquals("https://img/big.jpg", detail.poster)
        assertEquals("2006", detail.year)
        assertEquals(listOf("دراما", "عائلي"), detail.genres)
        assertEquals(1, detail.episodes.size)
        assertEquals(1, detail.episodes[0].season)
        assertEquals(1, detail.episodes[0].episode)
    }

    @Test
    fun `a detail page with no title is refused`() {
        assertNull(AddonJson.parseDetail("""{"poster":"https://img/x.jpg"}"""))
        assertNull(AddonJson.parseDetail("nope"))
    }

    @Test
    fun `streams arrive as objects with headers and as bare urls`() {
        val links =
            AddonJson
                .parseStreams(
                    """
                    [
                      {"url":"https://cdn.example/v.m3u8","quality":"720p","format":"hls",
                       "headers":{"Referer":"https://site.example/","User-Agent":"Mozilla/5.0"}},
                      "https://cdn.example/plain.mp4"
                    ]
                    """.trimIndent(),
                ).orEmpty()
        assertEquals(2, links.size)
        assertEquals("720p", links[0].quality)
        assertEquals("https://site.example/", links[0].headers["Referer"])
        assertEquals("https://cdn.example/plain.mp4", links[1].url)
    }

    @Test
    fun `streams wrapped in an object are still read`() {
        val links = AddonJson.parseStreams("""{"streams":[{"url":"https://cdn.example/v.m3u8"}]}""").orEmpty()
        assertEquals(1, links.size)
    }

    @Test
    fun `an add-on that says it has no such function is recognised`() {
        assertTrue(AddonJson.isMissingFunction("""{"missing":true,"error":"الإضافة مش عارفة الدالة home"}"""))
        assertEquals(false, AddonJson.isMissingFunction("""{"error":"حاجة تانية"}"""))
        assertEquals(false, AddonJson.isMissingFunction("not json"))
    }
}
