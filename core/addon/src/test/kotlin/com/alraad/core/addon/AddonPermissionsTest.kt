package com.alraad.core.addon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonPermissionsTest {
    private val permissions = AddonPermissions.of(listOf("example.com", "*.cdn.example.com"))

    @Test
    fun `allows a declared host`() {
        assertTrue(permissions.allows("https://example.com/search?q=film"))
        assertTrue(permissions.allows("http://EXAMPLE.com/"))
    }

    @Test
    fun `allows the declared wildcard domain and its subdomains`() {
        assertTrue(permissions.allows("https://cdn.example.com/a.m3u8"))
        assertTrue(permissions.allows("https://eu.cdn.example.com/a.m3u8"))
    }

    @Test
    fun `refuses a host the add-on never declared`() {
        assertFalse(permissions.allows("https://tracker.example.net/collect"))
        assertFalse(permissions.allows("https://evilcdn.example.com.evil.test/"))
    }

    @Test
    fun `a wildcard does not leak to a lookalike domain`() {
        assertFalse(permissions.allows("https://notcdn.example.com.evil.test/"))
    }

    @Test
    fun `refuses anything that is not a usable url`() {
        assertFalse(permissions.allows(""))
        assertFalse(permissions.allows("ليس رابطًا"))
    }

    @Test
    fun `declares what it was given`() {
        assertTrue(permissions.declared.contains("example.com"))
    }
}
