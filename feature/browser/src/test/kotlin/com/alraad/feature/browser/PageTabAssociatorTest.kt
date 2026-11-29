package com.alraad.feature.browser

import com.alraad.feature.browser.ui.PageTabAssociator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageTabAssociatorTest {
    @Test
    fun `redirect chain remains bound to its source tab after switching tabs`() {
        val associator = PageTabAssociator()
        associator.recordRequest("tabA", "https://a.example/")
        assertTrue(associator.onPageStartedWithContext("https://a.example/", "tabA").startsNewNavigation)
        associator.recordRequest("tabB", "https://b.example/")

        val redirect = associator.onPageStartedWithContext("https://cdn.a.example/", "tabB")
        assertEquals("tabA", redirect.tabId)
        assertFalse(redirect.startsNewNavigation)
        assertEquals("tabB", associator.onPageStartedWithContext("https://b.example/", "tabB").tabId)
        assertEquals("tabA", associator.onPageFinished("https://cdn.a.example/"))
        assertEquals("tabA", associator.tabIdForPage("https://cdn.a.example/"))
    }

    @Test
    fun `pending request resolves resource ownership before page start callback`() {
        val associator = PageTabAssociator()
        associator.recordRequest("tabA", "https://a.example/")

        assertEquals("tabA", associator.tabIdForPage("https://a.example/"))
        assertEquals("tabA", associator.onPageStartedWithContext("https://a.example/", "tabA").tabId)
        assertEquals("tabA", associator.tabIdForPage("https://a.example/"))
    }

    @Test
    fun `pending tab takes precedence over an older mapping for the same page URL`() {
        val associator = PageTabAssociator()
        val page = "https://same.example/watch"
        associator.recordRequest("tabA", page)
        associator.onPageStartedWithContext(page, "tabA")
        associator.recordRequest("tabB", page)

        assertEquals("tabB", associator.tabIdForPage(page))
        assertEquals("tabB", associator.onPageStartedWithContext(page, "tabB").tabId)
    }

    @Test
    fun `new request retires stale pending ownership for the same tab`() {
        val associator = PageTabAssociator()
        associator.recordRequest("tabA", "https://a.example/")
        associator.recordRequest("tabA", "https://a.example/next")

        assertNull(associator.tabIdForPage("https://a.example/"))
        assertEquals("tabA", associator.tabIdForPage("https://a.example/next"))
    }

    @Test
    fun `new navigation retires previous page mapping`() {
        val associator = PageTabAssociator()
        associator.recordRequest("tabA", "https://a.example/")
        associator.onPageStartedWithContext("https://a.example/", "tabA")
        associator.recordRequest("tabA", "https://a.example/next")

        val next = associator.onPageStartedWithContext("https://a.example/next", "tabA")

        assertEquals("tabA", next.tabId)
        assertTrue(next.startsNewNavigation)
        assertNull(associator.tabIdForPage("https://a.example/"))
        assertEquals("tabA", associator.tabIdForPage("https://a.example/next"))
    }

    @Test
    fun `unknown pages are dropped and mapping cache is bounded`() {
        val associator = PageTabAssociator()
        assertNull(associator.onPageFinished("https://unknown.example/"))
        repeat(300) { index ->
            val tabId = "tab$index"
            val url = "https://page$index.example/"
            associator.recordRequest(tabId, url)
            associator.onPageStartedWithContext(url, tabId)
        }
        assertNull(associator.tabIdForPage("https://page0.example/"))
        assertEquals("tab299", associator.tabIdForPage("https://page299.example/"))
    }

    @Test
    fun `closed tab state is removed before a new tab navigation`() {
        val associator = PageTabAssociator()
        associator.recordRequest("closedTab", "https://closed.example/")
        associator.onPageStartedWithContext("https://closed.example/", "closedTab")
        associator.recordRequest("closedTab", "https://closed.example/next")

        associator.retainTabs(setOf("liveTab"))
        val livePage = associator.onPageStartedWithContext("https://live.example/", "liveTab")

        assertEquals("liveTab", livePage.tabId)
        assertTrue(livePage.startsNewNavigation)
        assertNull(associator.tabIdForPage("https://closed.example/"))
        assertNull(associator.tabIdForPage("https://closed.example/next"))
    }

    @Test
    fun `webview initiated navigation in flight is not overwritten by the previous tab url`() {
        val associator = PageTabAssociator()
        val a = "https://a.example/"
        val b = "https://a.example/b"
        assertTrue(associator.shouldLoad("tabA", a, null))
        associator.markLoadIssued("tabA", a)
        associator.recordRequest("tabA", a)
        associator.onPageStartedWithContext(a, "tabA")
        assertEquals("tabA", associator.onPageFinished(a))
        associator.markPageFinished("tabA", a)
        // The WebView navigates itself to b while the tab URL still says a.
        assertFalse(associator.shouldLoad("tabA", a, b))
        associator.onPageStartedWithContext(b, "tabA")
        assertEquals("tabA", associator.onPageFinished(b))
        associator.markPageFinished("tabA", b)
        // Tab URL follows to b, then the WebView starts c on its own: b must not be replayed.
        assertFalse(associator.shouldLoad("tabA", b, "https://a.example/c"))
    }

    @Test
    fun `explicit new tab url loads even while another navigation is in flight`() {
        val associator = PageTabAssociator()
        val a = "https://a.example/"
        associator.markLoadIssued("tabA", a)
        associator.recordRequest("tabA", a)
        associator.onPageStartedWithContext(a, "tabA")
        associator.markPageFinished("tabA", a)
        assertTrue(associator.shouldLoad("tabA", "https://typed.example/", "https://a.example/slow"))
        associator.markLoadIssued("tabA", "https://typed.example/")
        assertFalse(associator.shouldLoad("tabA", "https://typed.example/", "https://a.example/slow"))
    }

    @Test
    fun `sync state is owned per tab and dropped with the tab`() {
        val associator = PageTabAssociator()
        val shared = "https://shared.example/"
        associator.markLoadIssued("tabA", shared)
        assertFalse(associator.shouldLoad("tabA", shared, null))
        assertTrue(associator.shouldLoad("tabB", shared, null))
        // Two tabs finishing the same URL are tracked by their own WebView owner, not by the URL.
        associator.markPageFinished("tabB", shared)
        assertFalse(associator.shouldLoad("tabB", shared, null))
        assertFalse(associator.shouldLoad("tabA", shared, null))
        associator.retainTabs(setOf("tabB"))
        assertTrue(associator.shouldLoad("tabA", shared, null))
        assertFalse(associator.shouldLoad("tabB", shared, null))
    }

    @Test
    fun `retyping the previous url after returning to search loads again`() {
        val associator = PageTabAssociator()
        val a = "https://a.example/"
        associator.markLoadIssued("tabA", a)
        associator.markPageFinished("tabA", a)
        assertFalse(associator.shouldLoad("tabA", a, "about:blank"))
        associator.resetSynced("tabA")
        assertTrue(associator.shouldLoad("tabA", a, "about:blank"))
        associator.markLoadIssued("tabA", a)
        assertFalse(associator.shouldLoad("tabA", a, "about:blank"))
    }

    @Test
    fun `fresh blank tab does not load about blank but a used webview can return to it`() {
        val associator = PageTabAssociator()
        assertFalse(associator.shouldLoad("tabA", "about:blank", null))
        assertTrue(associator.shouldLoad("tabA", "about:blank", "https://a.example/"))
    }
}
