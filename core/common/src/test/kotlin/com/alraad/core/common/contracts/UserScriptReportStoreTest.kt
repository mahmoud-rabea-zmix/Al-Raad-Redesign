package com.alraad.core.common.contracts

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptReportStoreTest {
    @Test
    fun `run report error and clear`() =
        runTest {
            val store = UserScriptReportStore()
            store.recordRun("s1", "https://example.com/watch")
            store.recordReport("s1", "إعلان محجوب", "https://ads.example.com/a.js")
            store.recordReport("s1", "الرابط", "https://cdn.example.com/v.mp4")
            store.recordError("s1", "boom")

            val run = store.runs.first()["s1"]!!
            assertEquals("https://example.com/watch", run.pageUrl)
            assertEquals("boom", run.error)
            assertEquals(2, run.reports.size)
            assertEquals("إعلان محجوب", run.reports[0].label)
            assertEquals("https://cdn.example.com/v.mp4", run.reports[1].value)

            store.clear("s1")
            assertTrue(store.runs.first().isEmpty())
        }

    @Test
    fun `a new run replaces the previous page results`() =
        runTest {
            val store = UserScriptReportStore()
            store.recordRun("s1", "https://a.com/")
            store.recordReport("s1", "x", "y")
            store.recordRun("s1", "https://b.com/")

            val run = store.runs.first()["s1"]!!
            assertEquals("https://b.com/", run.pageUrl)
            assertTrue(run.reports.isEmpty())
            assertNull(run.error)
        }

    @Test
    fun `reports are capped per run`() =
        runTest {
            val store = UserScriptReportStore()
            store.recordRun("s1", "https://a.com/")
            repeat(UserScriptReportStore.MAX_REPORTS_PER_RUN + 10) { i ->
                store.recordReport("s1", "ad", "https://ads.example.com/$i")
            }
            val run = store.runs.first()["s1"]!!
            assertEquals(UserScriptReportStore.MAX_REPORTS_PER_RUN, run.reports.size)
            assertEquals("https://ads.example.com/10", run.reports.first().value)
        }
}
