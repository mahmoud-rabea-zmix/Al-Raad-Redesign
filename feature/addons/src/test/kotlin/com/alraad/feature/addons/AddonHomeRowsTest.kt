package com.alraad.feature.addons

import com.alraad.core.addon.AddonDetail
import com.alraad.core.addon.AddonEpisode
import com.alraad.core.addon.AddonHomeSection
import com.alraad.core.addon.AddonItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a row becomes cards, and how a detail answer becomes the detail screen's state. */
class AddonHomeRowsTest {
    private fun section(vararg items: AddonItem) =
        AddonHomeSection(
            addonId = "a",
            addonName = "TVMaze",
            title = "حلقات النهاردة",
            items = items.toList(),
        )

    @Test
    fun `a card carries the title the poster and the source`() {
        val cards =
            cardsOf(
                section(
                    AddonItem(title = "  باب الحارة ", url = "https://x/1", poster = "https://img/1.jpg", year = "2006"),
                ),
            )
        assertEquals(1, cards.size)
        assertEquals("باب الحارة", cards[0].title)
        assertEquals("https://img/1.jpg", cards[0].poster)
        assertEquals("2006 • TVMaze", cards[0].meta)
    }

    @Test
    fun `an item without a title gets no card`() {
        val cards = cardsOf(section(AddonItem(title = "  ", url = "https://x/1"), AddonItem(title = "عنصر", url = "https://x/2")))
        assertEquals(listOf("عنصر"), cards.map { it.title })
    }

    @Test
    fun `a blank poster becomes null so the card shows its placeholder`() {
        assertNull(cardOf(AddonItem(title = "عنصر", url = "https://x/2", poster = "  "), "TVMaze").poster)
    }

    @Test
    fun `a row with no usable item draws nothing`() {
        assertTrue(cardsOf(section(AddonItem(title = "", url = "https://x/1"))).isEmpty())
    }

    @Test
    fun `the detail state keeps the poster the description and the episodes`() {
        val state =
            detailStateOf(
                AddonDetail(
                    title = "باب الحارة",
                    poster = "https://img/big.jpg",
                    description = "حارة شامية",
                    year = "2006",
                    genres = listOf("دراما", "عائلي", "حربي"),
                    episodes = listOf(AddonEpisode(title = "حلقة ١", url = "https://x/1"), AddonEpisode(title = "بلا رابط", url = "")),
                ),
                addonName = "TVMaze",
                url = "https://api.example/shows/1",
            )
        assertEquals("باب الحارة", state.title)
        assertEquals("https://img/big.jpg", state.poster)
        assertEquals("حارة شامية", state.description)
        assertEquals("2006 • دراما، عائلي • 2 حلقة", state.meta)
        // An episode with no url cannot be played, so it is not listed.
        assertEquals(1, state.episodes.size)
        assertNull(state.message)
    }

    @Test
    fun `a detail answer with no detail shows a message and the item url as the title`() {
        val state = detailStateOf(null, addonName = "TVMaze", url = "https://api.example/shows/1")
        assertEquals("https://api.example/shows/1", state.title)
        assertEquals("الإضافة مردّتش تفاصيل للعنصر ده", state.message)
        assertEquals(false, state.loading)
    }

    @Test
    fun `the summary leaves out what the add-on did not send`() {
        assertEquals("", metaOf(AddonDetail(title = "بلا حاجات")))
        assertEquals("2019", metaOf(AddonDetail(title = "سنة بس", year = "2019")))
    }
}
