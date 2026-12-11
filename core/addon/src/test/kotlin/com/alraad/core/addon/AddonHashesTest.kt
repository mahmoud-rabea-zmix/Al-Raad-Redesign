package com.alraad.core.addon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonHashesTest {
    private val abc = "abc".toByteArray(Charsets.UTF_8)
    private val abcHash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    @Test
    fun `hashes bytes the way a catalog writes them`() {
        assertEquals(abcHash, AddonHashes.sha256Hex(abc))
    }

    @Test
    fun `normalizes the catalog hash prefixes`() {
        assertEquals(abcHash, AddonHashes.normalize("sha256-$abcHash"))
        assertEquals(abcHash, AddonHashes.normalize("sha256:$abcHash"))
        assertEquals(abcHash, AddonHashes.normalize("  $abcHash  "))
        assertEquals(abcHash, AddonHashes.normalize(abcHash.uppercase()))
    }

    @Test
    fun `matches only the exact file`() {
        assertTrue(AddonHashes.matches("sha256-$abcHash", abc))
        assertFalse(AddonHashes.matches("sha256-$abcHash", "abd".toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `treats a missing hash as unverified rather than a match`() {
        assertFalse(AddonHashes.matches(null, abc))
        assertFalse(AddonHashes.matches("", abc))
    }
}
