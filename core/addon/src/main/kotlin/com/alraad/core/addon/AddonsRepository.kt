package com.alraad.core.addon

import kotlinx.coroutines.flow.Flow

/** Persistence the add-ons screens need. The app's data layer implements it. */
interface AddonsRepository {
    fun observeRepositories(): Flow<List<AddonRepositoryRecord>>

    fun observeAddons(): Flow<List<InstalledAddon>>

    suspend fun saveRepository(record: AddonRepositoryRecord)

    suspend fun deleteRepository(url: String)

    suspend fun deleteAddonsOfRepository(url: String)

    suspend fun saveAddon(addon: InstalledAddon)

    suspend fun setEnabled(
        id: String,
        enabled: Boolean,
    )

    suspend fun deleteAddon(id: String)

    suspend fun addonById(id: String): InstalledAddon?
}
