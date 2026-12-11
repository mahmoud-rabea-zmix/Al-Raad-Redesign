package com.alraad.core.addon

import java.security.MessageDigest

/** SHA-256 checks for downloaded add-on files. */
object AddonHashes {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { byte -> "%02x".format(byte) }

    /** Catalogs write `sha256-<hex>`, `sha256:<hex>` or bare hex; all three normalize to lowercase hex. */
    fun normalize(expected: String): String {
        val trimmed = expected.trim().lowercase()
        return when {
            trimmed.startsWith("sha256-") -> trimmed.removePrefix("sha256-")
            trimmed.startsWith("sha256:") -> trimmed.removePrefix("sha256:")
            else -> trimmed
        }
    }

    /** A catalog that publishes no hash leaves the file unverified; that is reported, not hidden. */
    fun matches(
        expected: String?,
        bytes: ByteArray,
    ): Boolean {
        if (expected.isNullOrBlank()) return false
        return normalize(expected) == sha256Hex(bytes)
    }
}
