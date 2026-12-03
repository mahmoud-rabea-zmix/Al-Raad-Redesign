package com.alraad.feature.browser

import com.alraad.feature.browser.tabs.TabManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class TabManagerTest {
    @Test fun `open makes tab active, close moves active to last remaining`() {
        val manager = TabManager()
        val first = manager.openTab("https://a.example.com")
        val second = manager.openTab("https://b.example.com")
        assertEquals(second.id, manager.state.value.activeTabId)
        manager.closeTab(second.id)
        assertEquals(first.id, manager.state.value.activeTabId)
        manager.closeTab(first.id)
        assertNull(manager.state.value.activeTabId)
        assertEquals(0, manager.state.value.tabs.size)
    }

    @Test fun `switch ignores unknown ids and update patches fields`() {
        val manager = TabManager()
        val tab = manager.openTab()
        manager.switchTo("no-such-id")
        assertEquals(tab.id, manager.state.value.activeTabId)
        manager.updateTab(tab.id, url = "https://x.example.com", title = "X")
        assertEquals("https://x.example.com", manager.state.value.tabs[0].url)
        assertEquals("X", manager.state.value.tabs[0].title)
    }

    @Test fun `tabs and active tab survive a new manager instance`() {
        val context = RuntimeEnvironment.getApplication()
        val first = TabManager(context)
        first.reset()
        val tab = first.openTab("https://restore.example/page")
        val second = TabManager(context)
        assertEquals(listOf(tab.id), second.state.value.tabs.map { it.id })
        assertEquals("https://restore.example/page", second.state.value.tabs.single().url)
        assertEquals(tab.id, second.state.value.activeTabId)
        second.reset()
    }
}
