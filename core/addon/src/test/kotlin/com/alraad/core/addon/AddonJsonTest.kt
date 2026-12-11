package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonJsonTest {
    @Test
    fun `reads a Cloudstream repository file`() {
        val text =
            """
            {
              "name": "3rabi عربي",
              "description": "وصف",
              "iconUrl": "https://example.com/icon.png",
              "manifestVersion": 1,
              "pluginLists": ["https://example.com/plugins.json"]
            }
            """.trimIndent()

        val manifest = AddonJson.parseRepository(text)

        assertNotNull(manifest)
        assertEquals("3rabi عربي", manifest?.name)
        assertEquals(listOf("https://example.com/plugins.json"), manifest?.pluginLists)
    }

    @Test
    fun `rejects a repository file with no plugin list`() {
        assertNull(AddonJson.parseRepository("""{"name":"فاضي"}"""))
        assertNull(AddonJson.parseRepository("ليس JSON"))
    }

    @Test
    fun `reads a plugin list with unknown fields and null lists`() {
        val text =
            """
            [
              {
                "url": "https://example.com/site.js",
                "name": "موقع",
                "internalName": "site",
                "version": 4,
                "fileHash": "sha256-abc",
                "tvTypes": null,
                "authors": null,
                "status": 1,
                "somethingNew": {"x": 1}
              },
              {
                "url": "https://example.com/other.cs3",
                "name": "قديمة",
                "version": 2
              }
            ]
            """.trimIndent()

        val catalog = AddonJson.parseCatalog(text)

        assertEquals(2, catalog?.size)
        assertEquals(AddonKind.JS, catalog?.get(0)?.kind)
        assertEquals(AddonKind.UNSUPPORTED, catalog?.get(1)?.kind)
        assertTrue(catalog?.get(0)?.tvTypes?.isEmpty() == true)
        assertEquals("sha256-abc", catalog?.get(0)?.fileHash)
    }

    @Test
    fun `reads the items an add-on returns`() {
        val items = AddonJson.parseItems("""[{"title":"فيلم","url":"https://example.com/1","year":"2024"}]""")
        assertEquals("فيلم", items?.first()?.title)
        assertEquals("2024", items?.first()?.year)
    }
}
