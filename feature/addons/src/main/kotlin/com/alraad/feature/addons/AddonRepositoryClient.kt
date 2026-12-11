package com.alraad.feature.addons

import com.alraad.core.addon.AddonCatalogEntry
import com.alraad.core.addon.AddonHttp
import com.alraad.core.addon.AddonJson
import com.alraad.core.addon.AddonRepositoryManifest
import javax.inject.Inject
import javax.inject.Singleton

/** Fetches repository files, their plugin lists and the add-on files themselves. */
@Singleton
class AddonRepositoryClient
    @Inject
    constructor(
        private val http: AddonHttp,
    ) {
        suspend fun fetchRepository(url: String): Result<AddonRepositoryManifest> {
            val response = runCatching { http.get(url) }.getOrElse { return Result.failure(it) }
            return if (response.ok) {
                AddonJson.parseRepository(response.text())?.let { Result.success(it) }
                    ?: Result.failure(IllegalStateException("الملف مش ملف مستودع صالح"))
            } else {
                Result.failure(IllegalStateException("الرابط رجّع ${response.status}"))
            }
        }

        /** Reads every plugin list of a repository; a list that fails is skipped, not fatal. */
        suspend fun fetchCatalog(manifest: AddonRepositoryManifest): List<AddonCatalogEntry> =
            manifest.pluginLists.flatMap { listUrl -> entriesOf(listUrl) }

        private suspend fun entriesOf(listUrl: String): List<AddonCatalogEntry> {
            val response = runCatching { http.get(listUrl) }.getOrNull() ?: return emptyList()
            return if (response.ok) AddonJson.parseCatalog(response.text()).orEmpty() else emptyList()
        }

        suspend fun fetchAddonBytes(url: String): Result<ByteArray> {
            val response = runCatching { http.get(url) }.getOrElse { return Result.failure(it) }
            return if (response.ok) {
                Result.success(response.bytes)
            } else {
                Result.failure(IllegalStateException("التحميل رجّع ${response.status}"))
            }
        }
    }
