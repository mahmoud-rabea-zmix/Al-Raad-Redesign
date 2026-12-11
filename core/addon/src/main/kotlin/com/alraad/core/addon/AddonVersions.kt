package com.alraad.core.addon

/** Integer version comparison, the same rule a repository list uses. */
object AddonVersions {
    fun isNewer(
        remote: Int,
        installed: Int,
    ): Boolean = remote > installed
}
