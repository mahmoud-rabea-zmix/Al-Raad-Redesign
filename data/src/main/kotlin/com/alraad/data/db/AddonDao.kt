package com.alraad.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AddonDao {
    @Query("SELECT * FROM addon_repositories ORDER BY addedAt DESC")
    fun observeRepositories(): Flow<List<AddonRepositoryEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRepository(repository: AddonRepositoryEntity)

    @Query("DELETE FROM addon_repositories WHERE url = :url")
    suspend fun deleteRepository(url: String)

    @Query("SELECT * FROM addons ORDER BY name ASC")
    fun observeAddons(): Flow<List<AddonEntity>>

    @Query("SELECT * FROM addons WHERE id = :id")
    suspend fun addonById(id: String): AddonEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAddon(addon: AddonEntity)

    @Query("UPDATE addons SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(
        id: String,
        enabled: Boolean,
    )

    @Query("DELETE FROM addons WHERE id = :id")
    suspend fun deleteAddon(id: String)

    @Query("DELETE FROM addons WHERE repositoryUrl = :url")
    suspend fun deleteAddonsOfRepository(url: String)
}
