package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.fakes.FakeUserScriptStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptJsBridgeTest {
    @Test
    fun `old tab reports stay with their original run`() =
        runTest {
            val store = UserScriptReportStore()
            val storage = FakeUserScriptStorage()
            val first = UserScriptJsBridge(store, storage)
            val second = UserScriptJsBridge(store, storage)
            first.bindPage("https://example.com/first", "tab-1")
            val firstTicket = first.bindScript("s1", "https://example.com/first")
            second.bindPage("https://example.com/second", "tab-2")
            val secondTicket = second.bindScript("s1", "https://example.com/second")

            first.report(firstTicket, "first", "1")
            second.report(secondTicket, "second", "2")

            assertEquals(listOf(listOf("second"), listOf("first")), store.runsFor("s1").map { it.reports.map { line -> line.label } })
        }

    @Test
    fun `reports land on the script that owns the ticket`() =
        runTest {
            val store = UserScriptReportStore()
            val storage = FakeUserScriptStorage()
            val bridge = UserScriptJsBridge(store, storage)
            bridge.bindPage("https://example.com/watch", "tab-1")
            val first = bridge.bindScript("s1", "https://example.com/watch")
            val second = bridge.bindScript("s2", "https://example.com/watch")

            bridge.report(first, "الرابط", "https://cdn.example.com/v.mp4")
            bridge.report(second, "من التاني", "x")

            val runs = store.runs.first()
            assertEquals(listOf("الرابط"), runs["s1"]!!.first().reports.map { it.label })
            assertEquals(listOf("من التاني"), runs["s2"]!!.first().reports.map { it.label })
        }

    @Test
    fun `a ticket from another page is ignored`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store, FakeUserScriptStorage())
            bridge.bindPage("https://example.com/watch", "tab-1")
            val ticket = bridge.bindScript("s1", "https://example.com/watch")
            bridge.bindPage("https://example.com/next", "tab-1")

            bridge.report(ticket, "قديم", "1")
            bridge.error(ticket, "boom")

            val run = store.runs.first()["s1"]!!.first()
            assertTrue(run.reports.isEmpty())
            assertNull(run.error)
        }

    @Test
    fun `an unknown ticket writes nothing`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store, FakeUserScriptStorage())
            bridge.bindPage("https://example.com/", "tab-1")
            bridge.bindScript("s1", "https://example.com/")

            bridge.report("made-up", "x", "y")

            assertTrue(store.runs.first()["s1"]!!.first().reports.isEmpty())
        }

    @Test
    fun `an empty ticket is shown as unattributed and never under a script`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store, FakeUserScriptStorage())
            bridge.bindPage("https://example.com/", "tab-1")
            bridge.bindScript("s1", "https://example.com/")

            bridge.report("", "مش معروف", "1")

            val runs = store.runs.first()
            assertTrue(runs["s1"]!!.first().reports.isEmpty())
            assertEquals(
                listOf("مش معروف"),
                runs[UserScriptReportStore.UNATTRIBUTED_ID]!!.first().reports.map { it.label },
            )
        }

    @Test
    fun `storage is per script and stays inside that script`() =
        runTest {
            val storage = FakeUserScriptStorage()
            val bridge = UserScriptJsBridge(UserScriptReportStore(), storage)
            bridge.bindPage("https://example.com/", "tab-1")
            val first = bridge.bindScript("s1", "https://example.com/")
            val second = bridge.bindScript("s2", "https://example.com/")

            bridge.storageSet(first, "mode", "on")
            bridge.storageSet(second, "mode", "off")

            assertEquals("on", bridge.storageGet(first, "mode"))
            assertEquals("off", bridge.storageGet(second, "mode"))
            assertEquals("[\"mode\"]", bridge.storageKeys(first))

            bridge.storageRemove(first, "mode")
            assertNull(bridge.storageGet(first, "mode"))
        }

    @Test
    fun `bindPage rejects non-http pages and clears the page`() =
        runTest {
            val store = UserScriptReportStore()
            val bridge = UserScriptJsBridge(store, FakeUserScriptStorage())
            bridge.bindPage("https://example.com/", "tab-1")
            val ticket = bridge.bindScript("s1", "https://example.com/")
            bridge.report(ticket, "x", "y")
            assertEquals(1, store.runs.first()["s1"]!!.first().reports.size)

            assertEquals("", bridge.bindPage("file:///x.html", "tab-1"))
            assertEquals("", bridge.bindScript("s1", "file:///x.html"))
            bridge.report(ticket, "x", "y")
            assertEquals(1, store.runs.first()["s1"]!!.first().reports.size)
        }
}
