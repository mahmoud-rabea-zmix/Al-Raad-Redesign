package com.alraad.core.addon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonVersionsTest {
    @Test
    fun `a higher catalog version is an update`() {
        assertTrue(AddonVersions.isNewer(remote = 4, installed = 3))
    }

    @Test
    fun `the same version is not an update`() {
        assertFalse(AddonVersions.isNewer(remote = 3, installed = 3))
    }

    @Test
    fun `a lower catalog version is never a downgrade`() {
        assertFalse(AddonVersions.isNewer(remote = 2, installed = 3))
    }
}
