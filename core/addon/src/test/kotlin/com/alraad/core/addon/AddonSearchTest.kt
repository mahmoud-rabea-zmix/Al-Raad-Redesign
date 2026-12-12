package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** How a search the user typed turns into results grouped by the add-on that found them. */
class AddonSearchTest {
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
    fun `one section per add-on, in the order the add-ons were given`() {
        val sections =
            AddonBrowse.searchSections(
                listOf(addon("a", "أول"), addon("b", "تاني")),
                mapOf(
                    "a" to AddonRunResult.Items(listOf(AddonItem(title = "نتيجة أ", url = "https://x/1"))),
                    "b" to AddonRunResult.Items(listOf(AddonItem(title = "نتيجة ب", url = "https://x/2"))),
                ),
            )
        assertEquals(listOf("a", "b"), sections.map { it.addonId })
        assertEquals(listOf("أول", "تاني"), sections.map { it.addonName })
        assertEquals(listOf("نتيجة أ", "نتيجة ب"), sections.map { it.items.single().title })
    }

    @Test
    fun `an add-on that answered with a rows payload is still read as search results`() {
        val sections =
            AddonBrowse.searchSections(
                listOf(addon("a", "أول")),
                mapOf("a" to AddonRunResult.Payload("""[{"title":"نتيجة","url":"https://x/1"}]""")),
            )
        assertEquals(1, sections.single().items.size)
    }

    @Test
    fun `items without a title or without a web url are dropped`() {
        val sections =
            AddonBrowse.searchSections(
                listOf(addon("a", "أول")),
                mapOf(
                    "a" to
                        AddonRunResult.Items(
                            listOf(
                                AddonItem(title = " ", url = "https://x/1"),
                                AddonItem(title = "بدون رابط", url = "magnet:?xt=1"),
                                AddonItem(title = "سليم", url = "https://x/3"),
                            ),
                        ),
                ),
            )
        assertEquals(listOf("سليم"), sections.single().items.map { it.title })
    }

    @Test
    fun `an add-on with no search function, or one that failed, is left out`() {
        val sections =
            AddonBrowse.searchSections(
                listOf(addon("a", "أول"), addon("b", "تاني"), addon("c", "تالت")),
                mapOf(
                    "a" to AddonRunResult.Missing(AddonFunction.SEARCH),
                    "b" to AddonRunResult.Failure("الموقع رجّع 500"),
                ),
            )
        assertTrue(sections.isEmpty())
    }

    @Test
    fun `an add-on that found nothing does not leave an empty header behind`() {
        val sections =
            AddonBrowse.searchSections(
                listOf(addon("a", "أول"), addon("b", "تاني")),
                mapOf(
                    "a" to AddonRunResult.Items(emptyList()),
                    "b" to AddonRunResult.Items(listOf(AddonItem(title = "نتيجة", url = "https://x/2"))),
                ),
            )
        assertEquals(listOf("b"), sections.map { it.addonId })
    }
}
