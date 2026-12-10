package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.UserScriptReportStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptJsBridgeTest {
    @Test
    fun `reports land only with the current page token`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store)
            val token = bridge.bindPage("https://example.com/watch", "tab-1")

            bridge.report("wrong", "s1", "x", "y")
            bridge.ran("wrong", "s1", "https://example.com/watch")
            bridge.error("wrong", "s1", "boom")
            assertTrue(store.runs.first().isEmpty())

            bridge.ran(token, "s1", "https://example.com/watch")
            bridge.report(token, "s1", "الرابط", "https://cdn.example.com/v.mp4")
            bridge.error(token, "s1", "boom")
            val run = store.runs.first()["s1"]!!
            assertEquals("https://example.com/watch", run.pageUrl)
            assertEquals("boom", run.error)
            assertEquals(1, run.reports.size)
            assertEquals("https://cdn.example.com/v.mp4", run.reports[0].value)
        }

    @Test
    fun `bindPage rejects non-http pages and clears the token`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store)
            val token = bridge.bindPage("https://example.com/", "tab-1")
            bridge.ran(token, "s1", "https://example.com/")
            assertEquals(1, store.runs.first().size)

            assertEquals("", bridge.bindPage("file:///x.html", "tab-1"))
            bridge.report(token, "s1", "x", "y")
            assertEquals(0, store.runs.first()["s1"]!!.reports.size)
        }

    @Test
    fun `token hands every frame the page token and refuses non-http pages`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store)

            val frameToken = bridge.token("https://player.example.net/embed")
            assertTrue(frameToken.isNotEmpty())
            assertEquals(frameToken, bridge.bindPage("https://site.example/watch", "tab-1"))
            assertEquals(frameToken, bridge.token("https://player.example.net/embed"))

            assertEquals("", bridge.token("file:///x.html"))
            assertEquals("", bridge.token(""))
        }
}
