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
        assertTrue(wrapped.contains("var __tok='tok-1'"))
        assertTrue(wrapped.contains("__core.handle(__tok,__name,__page)"))
        assertTrue(wrapped.contains("async function __alraadUserScript"))
        assertTrue(wrapped.contains("GM_addStyle"))
        assertTrue(wrapped.contains("unsafeWindow"))
        assertTrue(wrapped.contains("Object.freeze(__api)"))
        assertTrue(wrapped.contains("window.__alraadCore"))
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
    fun `wrap without a token still runs the code but reports nowhere`() {
        val script = UserScript.new(name = "dark", code = "dark();")
        val wrapped = UserScriptRunner.wrap(script, "", "file:///x.html")
        assertTrue(wrapped.contains("dark();"))
        assertTrue(wrapped.contains("var __tok=''"))
        assertTrue(wrapped.contains("anon-${script.id}"))
    }

    @Test
    fun `every script gets its own handle so one cannot report as another`() {
        val a = UserScript.new(name = "a", code = "a();")
        val b = UserScript.new(name = "b", code = "b();")
        val first = UserScriptRunner.wrap(a, "tok-a", "https://example.com/")
        val second = UserScriptRunner.wrap(b, "tok-b", "https://example.com/")
        assertTrue(first.contains("var __tok='tok-a'"))
        assertTrue(first.contains("__name='a'"))
        assertFalse(first.contains("var __tok='tok-b'"))
        assertTrue(second.contains("var __tok='tok-b'"))
        assertFalse(second.contains("var __tok='tok-a'"))
    }

    @Test
    fun `wrap escapes quotes in the page url`() {
        val script = UserScript.new(name = "x", code = "x();")
        val wrapped = UserScriptRunner.wrap(script, "t", "https://example.com/a'b")
        assertTrue(wrapped.contains("https://example.com/a\\'b"))
        assertFalse(wrapped.contains("a'b');"))
    }
}
