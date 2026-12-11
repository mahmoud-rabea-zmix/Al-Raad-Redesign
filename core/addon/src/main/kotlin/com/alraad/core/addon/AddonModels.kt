package com.alraad.core.addon

import kotlinx.serialization.Serializable

/** What a catalog entry points at: our own JavaScript add-on, or a Cloudstream plugin we cannot run. */
enum class AddonKind {
    JS,
    UNSUPPORTED,
}

/** The repository file a user adds by URL (`repo.json`), in the Cloudstream shape so existing repos parse. */
@Serializable
data class AddonRepositoryManifest(
    val name: String = "",
    val description: String? = null,
    val iconUrl: String? = null,
    val manifestVersion: Int = 1,
    val pluginLists: List<String> = emptyList(),
)

/** One row of a repository's plugin list. */
@Serializable
data class AddonCatalogEntry(
    val url: String = "",
    val name: String = "",
    val internalName: String? = null,
    val version: Int = 0,
    val apiVersion: Int? = null,
    val authors: List<String> = emptyList(),
    val description: String? = null,
    val tvTypes: List<String> = emptyList(),
    val language: String? = null,
    val iconUrl: String? = null,
    val fileSize: Long? = null,
    val fileHash: String? = null,
    val status: Int = 1,
    val repositoryUrl: String? = null,
) {
    /** Decided by the file the entry points at, so a mixed repository lists only what we can run. */
    val kind: AddonKind
        get() = if (url.substringBefore('?').endsWith(".js", ignoreCase = true)) AddonKind.JS else AddonKind.UNSUPPORTED
}

/** The `// ==AlRaadAddon==` header of an add-on file. */
data class AddonManifest(
    val name: String,
    val version: Int,
    val hosts: List<String>,
    val tvTypes: List<String>,
)

/** One installed add-on, as the app remembers it. */
data class InstalledAddon(
    val id: String,
    val repositoryUrl: String,
    val name: String,
    val internalName: String,
    val version: Int,
    val enabled: Boolean,
    val hosts: List<String>,
    val filePath: String,
    val iconUrl: String? = null,
    val description: String? = null,
    val tvTypes: List<String> = emptyList(),
    val installedAt: Long = 0L,
    val updatedAt: Long = 0L,
    val lastError: String? = null,
)

/** One repository the user added, with the last catalog we fetched from it. */
data class AddonRepositoryRecord(
    val url: String,
    val name: String,
    val description: String? = null,
    val iconUrl: String? = null,
    val catalog: List<AddonCatalogEntry> = emptyList(),
    val addedAt: Long = 0L,
    val lastFetchedAt: Long? = null,
    val lastError: String? = null,
)

/** One item an add-on returns from a search or a catalog page. */
@Serializable
data class AddonItem(
    val title: String,
    val url: String,
    val poster: String? = null,
    val year: String? = null,
    val description: String? = null,
)
