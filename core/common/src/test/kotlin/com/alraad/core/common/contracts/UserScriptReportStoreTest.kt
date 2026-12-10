package com.alraad.core.common.contracts

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptReportStoreTest {
    @Test
    fun `a run keeps the page it started on and the lines reported to it`() =
        runTest {
            val store = UserScriptReportStore()
            store.startRun("s1", "https://example.com/watch")
            store.report("s1", "إعلان محجوب", "https://ads.example.com/a.js")
            store.report("s1", "الرابط", "https://cdn.example.com/v.mp4")
            store.error("s1", "boom")

            val run = store.runs.first()["s1"]!!.first()
            assertEquals("https://example.com/watch", run.pageUrl)
            assertEquals("boom", run.error)
            assertEquals(2, run.reports.size)
            assertEquals("إعلان محجوب", run.reports[0].label)
            assertEquals("https://cdn.example.com/v.mp4", run.reports[1].value)
        }

    @Test
    fun `a new run is a new record and does not inherit the previous lines`() =
        runTest {
            val store = UserScriptReportStore()
            store.startRun("s1", "https://a.com/")
            store.report("s1", "x", "y")
            store.startRun("s1", "https://b.com/")

            val runs = store.runs.first()["s1"]!!
            assertEquals(2, runs.size)
            assertEquals("https://b.com/", runs[0].pageUrl)
            assertTrue(runs[0].reports.isEmpty())
            assertNull(runs[0].error)
            assertEquals("https://a.com/", runs[1].pageUrl)
            assertEquals(1, runs[1].reports.size)
        }

    @Test
    fun `each script keeps only its own newest runs`() =
        runTest {
            val store = UserScriptReportStore()
            repeat(UserScriptReportStore.MAX_RUNS_PER_SCRIPT + 2) { i ->
                store.startRun("s1", "https://example.com/$i")
            }
            store.startRun("s2", "https://other.com/")

            val runs = store.runs.first()
            assertEquals(UserScriptReportStore.MAX_RUNS_PER_SCRIPT, runs["s1"]!!.size)
            assertEquals("https://example.com/${UserScriptReportStore.MAX_RUNS_PER_SCRIPT + 1}", runs["s1"]!![0].pageUrl)
            assertEquals(1, runs["s2"]!!.size)
            assertEquals("https://other.com/", runs["s2"]!![0].pageUrl)
        }

    @Test
    fun `one script's lines never reach another script`() =
        runTest {
            val store = UserScriptReportStore()
            store.startRun("s1", "https://example.com/")
            store.startRun("s2", "https://example.com/")

            store.report("s1", "من s1", "1")
            store.report("s2", "من s2", "2")

            val runs = store.runs.first()
            assertEquals(listOf("من s1"), runs["s1"]!!.first().reports.map { it.label })
            assertEquals(listOf("من s2"), runs["s2"]!!.first().reports.map { it.label })
        }

    @Test
    fun `a line reported before any run still lands somewhere visible`() =
        runTest {
            val store = UserScriptReportStore()
            store.report("s1", "x", "y")

            val run = store.runs.first()["s1"]!!.first()
            assertEquals("", run.pageUrl)
            assertEquals(1, run.reports.size)
        }

    @Test
    fun `reports are capped per run`() =
        runTest {
            val store = UserScriptReportStore()
            store.startRun("s1", "https://a.com/")
            repeat(UserScriptReportStore.MAX_REPORTS_PER_RUN + 10) { i ->
                store.report("s1", "ad", "https://ads.example.com/$i")
            }
            val run = store.runs.first()["s1"]!!.first()
            assertEquals(UserScriptReportStore.MAX_REPORTS_PER_RUN, run.reports.size)
            assertEquals("https://ads.example.com/10", run.reports.first().value)
        }

    @Test
    fun `clear drops one script's runs only`() =
        runTest {
            val store = UserScriptReportStore()
            store.startRun("s1", "https://a.com/")
            store.startRun("s2", "https://b.com/")

            store.clear("s1")

            val runs = store.runs.first()
            assertNull(runs["s1"])
            assertTrue(runs.containsKey("s2"))
        }
}
