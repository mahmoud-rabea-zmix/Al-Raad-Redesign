package com.alraad.data.repo

import com.alraad.core.addon.AddonJson
import com.alraad.core.addon.AddonRepositoryRecord
import com.alraad.core.addon.AddonsRepository
import com.alraad.core.addon.InstalledAddon
import com.alraad.data.db.AddonDao
import com.alraad.data.db.AddonEntity
import com.alraad.data.db.AddonRepositoryEntity
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Repositories and installed add-ons in the app database. */
@Singleton
class RoomAddonsRepository
    @Inject
    constructor(
        private val dao: AddonDao,
    ) : AddonsRepository {
        override fun observeRepositories(): Flow<List<AddonRepositoryRecord>> =
            dao.observeRepositories().map { rows -> rows.map { it.toRecord() } }

        override fun observeAddons(): Flow<List<InstalledAddon>> =
            dao.observeAddons().map { rows -> rows.map { it.toAddon() } }

        override suspend fun saveRepository(record: AddonRepositoryRecord) {
            dao.upsertRepository(record.toEntity())
        }

        override suspend fun deleteRepository(url: String) {
            dao.deleteRepository(url)
        }

        override suspend fun deleteAddonsOfRepository(url: String) {
            dao.deleteAddonsOfRepository(url)
        }

        override suspend fun saveAddon(addon: InstalledAddon) {
            dao.upsertAddon(addon.toEntity())
        }

        override suspend fun setEnabled(
            id: String,
            enabled: Boolean,
        ) {
            dao.setEnabled(id, enabled)
        }

        override suspend fun deleteAddon(id: String) {
            dao.deleteAddon(id)
        }

        override suspend fun addonById(id: String): InstalledAddon? = dao.addonById(id)?.toAddon()
    }

internal fun AddonRepositoryEntity.toRecord(): AddonRepositoryRecord =
    AddonRepositoryRecord(
        url = url,
        name = name,
        description = description,
        iconUrl = iconUrl,
        catalog = AddonJson.parseCatalog(catalogJson).orEmpty(),
        addedAt = addedAt,
        lastFetchedAt = lastFetchedAt,
        lastError = lastError,
    )

internal fun AddonRepositoryRecord.toEntity(): AddonRepositoryEntity =
    AddonRepositoryEntity(
        url = url,
        name = name,
        description = description,
        iconUrl = iconUrl,
        catalogJson = AddonJson.encodeCatalog(catalog),
        addedAt = addedAt,
        lastFetchedAt = lastFetchedAt,
        lastError = lastError,
    )

internal fun AddonEntity.toAddon(): InstalledAddon =
    InstalledAddon(
        id = id,
        repositoryUrl = repositoryUrl,
        name = name,
        internalName = internalName,
        version = version,
        enabled = enabled,
        hosts = AddonJson.decodeHosts(hostsJson),
        filePath = filePath,
        iconUrl = iconUrl,
        description = description,
        tvTypes = AddonJson.decodeHosts(tvTypesJson),
        installedAt = installedAt,
        updatedAt = updatedAt,
        lastError = lastError,
    )

internal fun InstalledAddon.toEntity(): AddonEntity =
    AddonEntity(
        id = id,
        repositoryUrl = repositoryUrl,
        name = name,
        internalName = internalName,
        version = version,
        enabled = enabled,
        hostsJson = AddonJson.encodeHosts(hosts),
        filePath = filePath,
        iconUrl = iconUrl,
        description = description,
        tvTypesJson = AddonJson.encodeHosts(tvTypes),
        installedAt = installedAt,
        updatedAt = updatedAt,
        lastError = lastError,
    )
