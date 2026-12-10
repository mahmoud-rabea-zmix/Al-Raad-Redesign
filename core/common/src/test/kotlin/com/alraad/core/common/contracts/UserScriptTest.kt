package com.alraad.core.common.contracts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptTest {
    @Test
    fun `all-sites and blank patterns match every page`() {
        assertTrue(UserScriptMatcher.matches("*://*/*", "https://example.com/watch"))
        assertTrue(UserScriptMatcher.matches("*", "https://example.com/watch"))
        assertTrue(UserScriptMatcher.matches("", "https://example.com/watch"))
        assertTrue(UserScriptMatcher.matches("   ", "https://example.com/watch"))
    }

    @Test
    fun `glob matches subdomains and paths`() {
        assertTrue(UserScriptMatcher.matches("*://*.example.com/*", "https://www.example.com/watch"))
        assertTrue(UserScriptMatcher.matches("*://*.example.com/*", "https://example.com/watch"))
        assertFalse(UserScriptMatcher.matches("*://*.example.com/*", "https://other.com/watch"))
        assertFalse(UserScriptMatcher.matches("*://*.example.com/*", "https://example.com.evil.com/watch"))
    }

    @Test
    fun `plain text matches by containment`() {
        assertTrue(UserScriptMatcher.matches("example.com", "https://example.com/watch"))
        assertFalse(UserScriptMatcher.matches("example.com", "https://other.com/watch"))
    }

    @Test
    fun `matching keeps only enabled scripts that fit the page`() {
        val dark = UserScript.new(name = "dark", match = "*://*/*", code = "dark()")
        val site = UserScript.new(name = "site", match = "*://*.example.com/*", code = "site()")
        val off = UserScript.new(name = "off", match = "*://*/*", code = "off()").copy(enabled = false)
        val other = UserScript.new(name = "other", match = "*://*.other.com/*", code = "other()")

        assertEquals(
            listOf(dark, site),
            UserScriptRunner.matching(listOf(dark, site, off, other), "https://www.example.com/watch"),
        )
    }

    @Test
    fun `wrap runs the code when the dom is ready or waits for it`() {
        val script = UserScript.new(name = "dark", code = "document.body.style.background='black';")
        val wrapped = UserScriptRunner.wrap(script, "tok-1", "https://example.com/")
        assertTrue(wrapped.contains("document.body.style.background='black';"))
        assertTrue(wrapped.contains("document.readyState==='loading'"))
        assertTrue(wrapped.contains("DOMContentLoaded"))
        assertTrue(wrapped.contains("try{"))
        assertTrue(wrapped.contains("AlRaadScript.ran('tok-1','${script.id}','https://example.com/')"))
        assertTrue(wrapped.contains("AlRaadScript.report"))
        assertTrue(wrapped.contains("async function __alraadUserScript"))
        assertTrue(wrapped.contains("GM_addStyle"))
        assertTrue(wrapped.contains("unsafeWindow"))
        assertTrue(wrapped.contains("Object.freeze(AlRaad)"))
    }

    @Test
    fun `wrap strips metadata and script tags so pasted code runs as-is`() {
        val code =
            "// ==UserScript==\n// @name test\n// ==/UserScript==\n" +
                "<script>\nGM_addStyle('.ad{display:none}');\n</script>"
        val script = UserScript.new(name = "x", code = code)
        val wrapped = UserScriptRunner.wrap(script, "t", "https://example.com/")
        assertTrue(wrapped.contains("GM_addStyle('.ad{display:none}');"))
        assertFalse(wrapped.contains("==UserScript=="))
        assertFalse(wrapped.contains("<script>"))
        assertFalse(wrapped.contains("</script>"))
    }

    @Test
    fun `validate rejects module syntax but allows dynamic import`() {
        assertTrue(UserScriptRunner.validate("import foo from 'bar';") != null)
        assertTrue(UserScriptRunner.validate("export default function() {}") != null)
        assertEquals(null, UserScriptRunner.validate("const m = await import('./x.js');"))
        assertEquals(null, UserScriptRunner.validate("dark();"))
    }

    @Test
    fun `wrap without a token still runs the code but reports nothing`() {
        val script = UserScript.new(name = "dark", code = "dark();")
        val wrapped = UserScriptRunner.wrap(script, "", "file:///x.html")
        assertTrue(wrapped.contains("dark();"))
        assertFalse(wrapped.contains("AlRaadScript"))
    }

    @Test
    fun `wrap escapes quotes in the page url`() {
        val script = UserScript.new(name = "x", code = "x();")
        val wrapped = UserScriptRunner.wrap(script, "t", "https://example.com/a'b")
        assertTrue(wrapped.contains("https://example.com/a\\'b"))
        assertFalse(wrapped.contains("a'b');"))
    }
}
