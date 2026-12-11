package com.alraad.core.addon

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AddonInstallerTest {
    private class MemoryFileSystem : AddonFileSystem {
        val files = mutableMapOf<String, ByteArray>()
        var refuseMoveTo: String? = null
        var refusalsLeft: Int = 0

        override fun pathFor(name: String): String = "/addons/$name"

        override fun exists(path: String): Boolean = files.containsKey(path)

        override fun write(
            path: String,
            bytes: ByteArray,
        ) {
            files[path] = bytes
        }

        override fun read(path: String): ByteArray? = files[path]

        override fun move(
            from: String,
            to: String,
        ) {
            if (to == refuseMoveTo && refusalsLeft > 0) {
                refusalsLeft -= 1
                throw IOException("تعذّر النقل")
            }
            val bytes = files.remove(from) ?: throw IOException("لا يوجد $from")
            files[to] = bytes
        }

        override fun delete(path: String) {
            files.remove(path)
        }
    }

    private val oldCode = "// old".toByteArray(Charsets.UTF_8)
    private val newCode = "// new".toByteArray(Charsets.UTF_8)

    @Test
    fun `installs a verified file and keeps the old one for rollback`() {
        val fs = MemoryFileSystem()
        val installer = AddonInstaller(fs)
        installer.install("a", oldCode, null)

        val result = installer.install("a", newCode, AddonHashes.sha256Hex(newCode))

        assertEquals(AddonInstallResult.Installed("/addons/a.js"), result)
        assertEquals("// new", installer.read("a"))
        assertTrue(fs.exists("/addons/a.previous"))
        assertFalse(fs.exists("/addons/a.pending"))
    }

    @Test
    fun `a hash mismatch keeps the installed file untouched`() {
        val fs = MemoryFileSystem()
        val installer = AddonInstaller(fs)
        installer.install("a", oldCode, null)

        val result = installer.install("a", newCode, AddonHashes.sha256Hex("something else".toByteArray()))

        assertTrue(result is AddonInstallResult.HashMismatch)
        assertEquals("// old", installer.read("a"))
        assertFalse(fs.exists("/addons/a.pending"))
    }

    @Test
    fun `a failed swap puts the previous file back`() {
        val fs = MemoryFileSystem()
        val installer = AddonInstaller(fs)
        installer.install("a", oldCode, null)
        fs.refuseMoveTo = "/addons/a.js"
        fs.refusalsLeft = 1

        val result = installer.install("a", newCode, null)

        assertTrue(result is AddonInstallResult.Failed)
        assertEquals("// old", installer.read("a"))
    }

    @Test
    fun `a swap that keeps failing leaves the old file in the previous copy`() {
        val fs = MemoryFileSystem()
        val installer = AddonInstaller(fs)
        installer.install("a", oldCode, null)
        fs.refuseMoveTo = "/addons/a.js"
        fs.refusalsLeft = 5

        val result = installer.install("a", newCode, null)

        assertTrue(result is AddonInstallResult.Failed)
        assertEquals("// old", fs.read("/addons/a.previous")?.toString(Charsets.UTF_8))
    }

    @Test
    fun `a first install needs no previous file`() {
        val fs = MemoryFileSystem()
        val result = AddonInstaller(fs).install("b", newCode, AddonHashes.sha256Hex(newCode))
        assertEquals(AddonInstallResult.Installed("/addons/b.js"), result)
        assertFalse(fs.exists("/addons/b.previous"))
    }

    @Test
    fun `remove clears every copy of the add-on`() {
        val fs = MemoryFileSystem()
        val installer = AddonInstaller(fs)
        installer.install("a", oldCode, null)
        installer.install("a", newCode, null)

        installer.remove("a")

        assertFalse(fs.exists("/addons/a.js"))
        assertFalse(fs.exists("/addons/a.previous"))
        assertFalse(fs.exists("/addons/a.pending"))
    }
}
