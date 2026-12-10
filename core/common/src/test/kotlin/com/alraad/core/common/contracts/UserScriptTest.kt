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

    @Test
    fun `the frame predicate follows the same rule as the page match`() {
        assertEquals("true", UserScriptMatcher.jsPredicate("*://*/*"))
        assertEquals("true", UserScriptMatcher.jsPredicate(""))
        assertEquals("location.href.indexOf('example.com')!==-1", UserScriptMatcher.jsPredicate("example.com"))

        val glob = UserScriptMatcher.jsPredicate("*://*.example.com/*")
        assertTrue(glob.startsWith("new RegExp("))
        assertTrue(glob.endsWith(".test(location.href)"))
        assertEquals(null, UserScriptMatcher.regexSource("*://*/*"))
    }

    @Test
    fun `the frame regex behaves exactly like the page match`() {
        val source = UserScriptMatcher.regexSource("*://*.example.com/*")!!
        assertTrue(Regex(source).containsMatchIn("https://www.example.com/watch"))
        assertTrue(Regex(source).containsMatchIn("https://example.com/watch"))
        assertFalse(Regex(source).containsMatchIn("https://example.com.evil.com/watch"))
        assertFalse(Regex(source).containsMatchIn("https://other.com/watch"))

        val literal = Regex(UserScriptMatcher.regexSource("*://example.com/a+b*")!!)
        assertTrue(literal.containsMatchIn("https://example.com/a+b"))
        assertFalse(literal.containsMatchIn("https://example.com/aab"))
        assertTrue(UserScriptMatcher.matches("*://example.com/a+b*", "https://example.com/a+b"))
        assertFalse(UserScriptMatcher.matches("*://example.com/a+b*", "https://example.com/aab"))
    }

    @Test
    fun `all-frames wrapper decides from the frame url and asks for the token there`() {
        val script = UserScript.new(name = "player", match = "*://*.soap2day.*", code = "addButtons();")
        val wrapped = UserScriptRunner.wrapAllFrames(script)
        assertTrue(wrapped.contains("addButtons();"))
        assertTrue(wrapped.contains("if(!(new RegExp("))
        assertTrue(wrapped.contains("AlRaadScript.token(location.href)"))
        assertTrue(wrapped.contains("DOMContentLoaded"))
        assertTrue(wrapped.contains("GM_addStyle"))
        assertTrue(wrapped.contains("unsafeWindow"))
        assertFalse(wrapped.contains("window.top!==window"))
    }

    @Test
    fun `top-frame-only scripts skip sub-frames`() {
        val script = UserScript.new(name = "ui", code = "ui();").copy(topFrameOnly = true)
        val wrapped = UserScriptRunner.wrapAllFrames(script)
        assertTrue(wrapped.contains("if(window.top!==window)return;"))
        assertTrue(wrapped.contains("ui();"))
    }

    @Test
    fun `all-frames wrapper keeps a broken pattern running everywhere`() {
        val wrapped = UserScriptRunner.wrapAllFrames(UserScript.new(name = "x", code = "x();"))
        assertTrue(wrapped.contains("if(!(true))return;"))
    }
}
