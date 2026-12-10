package com.alraad.core.adblocker

import androidx.test.core.app.ApplicationProvider
import com.alraad.core.adblocker.impl.BraveFilterLists
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BraveFilterListsTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    @Test fun `bundled lists combine into real rules`() {
        val combined = BraveFilterLists.buildCombinedRules(context)
        assertTrue(combined.contains("! ===== EasyList ====="))
        assertTrue(combined.contains("! ===== EasyPrivacy ====="))
        assertTrue(combined.contains("! ===== Arabic List ====="))
        val count = BraveFilterLists.ruleCount(context)
        assertTrue("expected the bundled lists to hold over 100k rules, got $count", count > 100_000)
    }

    @Test fun `disabled lists are excluded from the combined rules`() {
        BraveFilterLists.setEnabledIds(context, setOf("easylist"))
        val combined = BraveFilterLists.buildCombinedRules(context)
        assertTrue(combined.contains("! ===== EasyList ====="))
        assertFalse(combined.contains("! ===== EasyPrivacy ====="))
        BraveFilterLists.setEnabledIds(context, BraveFilterLists.lists.map { it.id }.toSet())
    }

    @Test fun `bundled-only lists report no download timestamp`() {
        BraveFilterLists.lists.forEach {
            assertTrue(BraveFilterLists.lastUpdated(context, it.id) == 0L)
        }
    }
}
