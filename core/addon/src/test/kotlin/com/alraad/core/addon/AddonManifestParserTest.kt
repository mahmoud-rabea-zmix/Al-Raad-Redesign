package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonManifestParserTest {
    private val header =
        """
        // ==AlRaadAddon==
        // @name مثال عربي
        // @version 3
        // @hosts example.com, *.cdn.example.com
        // @types Movie,TvSeries
        // ==/AlRaadAddon==
        """.trimIndent()

    @Test
    fun `reads a complete header`() {
        val result = AddonManifestParser.parse("$header\n\nfunction search(q) { return []; }")
        assertTrue(result is AddonManifestResult.Valid)
        val manifest = (result as AddonManifestResult.Valid).manifest
        assertEquals("مثال عربي", manifest.name)
        assertEquals(3, manifest.version)
        assertEquals(listOf("example.com", "*.cdn.example.com"), manifest.hosts)
        assertEquals(listOf("movie", "tvseries"), manifest.tvTypes)
    }

    @Test
    fun `rejects a file with no header`() {
        val result = AddonManifestParser.parse("function search(q) { return []; }")
        assertEquals(AddonManifestResult.Invalid(AddonManifestError.NO_HEADER), result)
    }

    @Test
    fun `rejects a header without a name`() {
        val source = header.replace("// @name مثال عربي", "// @version 1")
        assertEquals(AddonManifestResult.Invalid(AddonManifestError.NO_NAME), AddonManifestParser.parse(source))
    }

    @Test
    fun `rejects a version that is not a positive number`() {
        assertEquals(
            AddonManifestResult.Invalid(AddonManifestError.BAD_VERSION),
            AddonManifestParser.parse(header.replace("// @version 3", "// @version نسخة")),
        )
        assertEquals(
            AddonManifestResult.Invalid(AddonManifestError.BAD_VERSION),
            AddonManifestParser.parse(header.replace("// @version 3", "// @version 0")),
        )
    }

    @Test
    fun `rejects a header without hosts`() {
        assertEquals(
            AddonManifestResult.Invalid(AddonManifestError.NO_HOSTS),
            AddonManifestParser.parse(header.replace("// @hosts example.com, *.cdn.example.com", "// @hosts")),
        )
    }

    @Test
    fun `a header that never closes still parses what it has`() {
        val source =
            """
            // ==AlRaadAddon==
            // @name بلا إغلاق
            // @version 2
            // @hosts example.com
            """.trimIndent()
        val result = AddonManifestParser.parse(source)
        assertTrue(result is AddonManifestResult.Valid)
        assertEquals(2, (result as AddonManifestResult.Valid).manifest.version)
    }

    @Test
    fun `reads the functions the header says it provides`() {
        val source =
            """
            // ==AlRaadAddon==
            // @name كل حاجة
            // @version 1
            // @hosts api.example.com
            // @provides home,detail,streams,search
            // ==/AlRaadAddon==
            """.trimIndent()
        val manifest = (AddonManifestParser.parse(source) as AddonManifestResult.Valid).manifest
        assertEquals(listOf("home", "detail", "streams", "search"), manifest.provides)
    }

    @Test
    fun `a header without provides says nothing about its functions`() {
        val manifest = (AddonManifestParser.parse(header) as AddonManifestResult.Valid).manifest
        assertEquals(emptyList<String>(), manifest.provides)
    }

    @Test
    fun `reads the fields an add-on asks the user to fill`() {
        val source =
            """
            // ==AlRaadAddon==
            // @name IPTV
            // @version 1
            // @hosts iptv.example.com
            // @setting m3u|رابط قائمة M3U|url|https://example.com/list.m3u
            // @setting username|اسم المستخدم|text
            // @setting password|كلمة المرور|password
            // ==/AlRaadAddon==
            """.trimIndent()
        val manifest = (AddonManifestParser.parse(source) as AddonManifestResult.Valid).manifest
        assertEquals(listOf("m3u", "username", "password"), manifest.settings.map { it.key })
        assertEquals("رابط قائمة M3U", manifest.settings[0].label)
        assertEquals(AddonSetting.TYPE_URL, manifest.settings[0].type)
        assertEquals(false, manifest.settings[0].secret)
        assertEquals(true, manifest.settings[2].secret)
        assertEquals("https://example.com/list.m3u", manifest.settings[0].default)
        assertEquals("", manifest.settings[1].default)
    }

    @Test
    fun `a header without settings asks for nothing`() {
        val manifest = (AddonManifestParser.parse(header) as AddonManifestResult.Valid).manifest
        assertEquals(emptyList<AddonSetting>(), manifest.settings)
    }
}
