package com.alraad.core.addon

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The example add-ons shipped in `docs/addons` are the ones users copy. This keeps them installable:
 * a valid header, hosts to declare, and every function the header promises actually written.
 */
class ExampleAddonsTest {
    private val directory: File =
        listOf(File("docs/addons"), File("../../docs/addons"))
            .firstOrNull { it.isDirectory }
            ?: error("docs/addons not found from ${File(".").absolutePath}")

    private fun sources(): List<Pair<String, String>> =
        directory
            .listFiles { file -> file.isFile && file.name.endsWith(".js") }
            .orEmpty()
            .sortedBy { it.name }
            .map { it.name to it.readText() }

    @Test
    fun `every example add-on has a valid header`() {
        val examples = sources()
        assertTrue("no example add-ons found in ${directory.absolutePath}", examples.isNotEmpty())
        examples.forEach { (name, source) ->
            val result = AddonManifestParser.parse(source)
            assertTrue("$name was rejected: $result", result is AddonManifestResult.Valid)
            val manifest = (result as AddonManifestResult.Valid).manifest
            assertTrue("$name declares no hosts", manifest.hosts.isNotEmpty())
            assertTrue("$name has no version", manifest.version > 0)
        }
    }

    @Test
    fun `every promised function is actually written`() {
        sources().forEach { (name, source) ->
            val manifest = (AddonManifestParser.parse(source) as AddonManifestResult.Valid).manifest
            assertTrue("$name promises nothing", manifest.provides.isNotEmpty())
            manifest.provides.forEach { function ->
                assertTrue(
                    "$name promises $function but never defines it",
                    Regex("""function\s+${Regex.escape(function)}\s*\(""").containsMatchIn(source),
                )
            }
        }
    }

    @Test
    fun `the IPTV add-on asks for a playlist and for Xtream credentials`() {
        val source = sources().toMap().getValue("iptv.js")
        val manifest = (AddonManifestParser.parse(source) as AddonManifestResult.Valid).manifest
        assertEquals(listOf("m3u", "server", "username", "password"), manifest.settings.map { it.key })
        assertEquals(true, manifest.settings.last().secret)
        assertEquals(AddonSetting.TYPE_URL, manifest.settings.first().type)
        // A playlist or a server the user typed is a host he chose for this add-on.
        assertEquals(true, source.contains("AlRaadAddon.storage.get"))
    }

    @Test
    fun `the browsing examples can do rows a detail page and streams`() {
        val browsing = listOf("tvmaze.js", "skynews.js", "arabic-live.js")
        val examples = sources().toMap()
        browsing.forEach { name ->
            val source = examples.getValue(name)
            val manifest = (AddonManifestParser.parse(source) as AddonManifestResult.Valid).manifest
            assertEquals(
                "$name provides",
                listOf("home", "detail", "streams") +
                    if ("search" in
                        manifest.provides
                    ) {
                        listOf("search")
                    } else {
                        emptyList()
                    },
                manifest.provides,
            )
        }
    }
}
