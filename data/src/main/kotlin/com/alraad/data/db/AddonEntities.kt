package com.alraad.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/** A repository the user added, with the catalog we last fetched from it as raw JSON. */
@Entity(tableName = "addon_repositories")
data class AddonRepositoryEntity(
    @PrimaryKey val url: String,
    val name: String,
    val description: String?,
    val iconUrl: String?,
    val catalogJson: String,
    val addedAt: Long,
    val lastFetchedAt: Long?,
    val lastError: String?,
)

/** One installed add-on. Its file lives in the app's add-on directory, never in page storage. */
@Entity(tableName = "addons")
data class AddonEntity(
    @PrimaryKey val id: String,
    val repositoryUrl: String,
    val name: String,
    val internalName: String,
    val version: Int,
    val enabled: Boolean,
    val hostsJson: String,
    val filePath: String,
    val iconUrl: String?,
    val description: String?,
    val tvTypesJson: String,
    val installedAt: Long,
    val updatedAt: Long,
    val lastError: String?,
)
