package com.alraad.core.addon

import java.io.IOException

/** What happened to one install attempt. */
sealed interface AddonInstallResult {
    data class Installed(
        val path: String,
    ) : AddonInstallResult

    data class HashMismatch(
        val expected: String,
        val actual: String,
    ) : AddonInstallResult

    data class Failed(
        val reason: String,
    ) : AddonInstallResult
}

/**
 * Writes an add-on the only way that cannot leave a half-installed one behind: write to
 * `.pending`, check the hash, move the current file to `.previous`, then move the new one into
 * place. Any failure puts back what was there.
 */
class AddonInstaller(
    private val fs: AddonFileSystem,
) {
    fun pathFor(id: String): String = fs.pathFor("$id.js")

    fun install(
        id: String,
        bytes: ByteArray,
        expectedHash: String?,
    ): AddonInstallResult {
        val target = pathFor(id)
        val pending = fs.pathFor("$id.pending")
        return try {
            fs.write(pending, bytes)
            val stored = fs.read(pending) ?: bytes
            if (expectedHash != null && !AddonHashes.matches(expectedHash, stored)) {
                fs.delete(pending)
                AddonInstallResult.HashMismatch(expectedHash, AddonHashes.sha256Hex(stored))
            } else {
                swap(pending, target, fs.pathFor("$id.previous"))
            }
        } catch (error: IOException) {
            discard(pending)
            AddonInstallResult.Failed(error.message ?: "تعذّر كتابة ملف الإضافة")
        }
    }

    fun remove(id: String) {
        discard(pathFor(id))
        discard(fs.pathFor("$id.previous"))
        discard(fs.pathFor("$id.pending"))
    }

    fun read(id: String): String? = fs.read(pathFor(id))?.toString(Charsets.UTF_8)

    private fun swap(
        pending: String,
        target: String,
        previous: String,
    ): AddonInstallResult {
        discard(previous)
        if (fs.exists(target)) fs.move(target, previous)
        return try {
            fs.move(pending, target)
            AddonInstallResult.Installed(target)
        } catch (error: IOException) {
            restore(target, previous)
            AddonInstallResult.Failed(error.message ?: "تعذّر استبدال ملف الإضافة")
        }
    }

    private fun restore(
        target: String,
        previous: String,
    ) {
        runCatching {
            if (fs.exists(previous) && !fs.exists(target)) fs.move(previous, target)
        }
    }

    private fun discard(path: String) {
        runCatching { fs.delete(path) }
    }
}
