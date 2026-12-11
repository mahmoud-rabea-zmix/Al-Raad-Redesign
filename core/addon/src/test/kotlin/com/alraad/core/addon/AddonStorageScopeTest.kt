package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonStorageScopeTest {
    private class MemoryStore : AddonKeyValueStore {
        val values = mutableMapOf<String, String>()

        override fun get(key: String): String? = values[key]

        override fun set(
            key: String,
            value: String,
        ) {
            values[key] = value
        }

        override fun remove(key: String) {
            values.remove(key)
        }

        override fun keys(): List<String> = values.keys.toList()
    }

    @Test
    fun `two add-ons writing the same key never meet`() {
        val store = MemoryStore()
        val first = ScopedAddonStorage(store, "addon-a")
        val second = ScopedAddonStorage(store, "addon-b")

        first.set("token", "one")
        second.set("token", "two")

        assertEquals("one", first.get("token"))
        assertEquals("two", second.get("token"))
    }

    @Test
    fun `keys only answers with this add-on's own keys`() {
        val store = MemoryStore()
        val first = ScopedAddonStorage(store, "addon-a")
        val second = ScopedAddonStorage(store, "addon-b")

        first.set("page", "1")
        first.set("token", "x")
        second.set("page", "9")

        assertEquals(setOf("page", "token"), first.keys().toSet())
        assertEquals(listOf("page"), second.keys())
    }

    @Test
    fun `clear removes only this add-on's values`() {
        val store = MemoryStore()
        val first = ScopedAddonStorage(store, "addon-a")
        val second = ScopedAddonStorage(store, "addon-b")

        first.set("page", "1")
        second.set("page", "9")
        first.clear()

        assertNull(first.get("page"))
        assertEquals("9", second.get("page"))
        assertTrue(store.values.keys.all { it.startsWith("addon:") })
    }

    @Test
    fun `the stored key carries the add-on id`() {
        val store = MemoryStore()
        ScopedAddonStorage(store, "addon-a").set("page", "1")
        assertEquals("1", store.values["addon:addon-a:page"])
    }
}
