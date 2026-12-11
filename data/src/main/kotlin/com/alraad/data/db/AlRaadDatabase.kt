package com.alraad.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        HistoryEntity::class,
        BookmarkEntity::class,
        SavedStreamEntity::class,
        DiagnosticsLogEntity::class,
        AddonRepositoryEntity::class,
        AddonEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class AlRaadDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    abstract fun bookmarkDao(): BookmarkDao

    abstract fun savedStreamDao(): SavedStreamDao

    abstract fun diagnosticsLogDao(): DiagnosticsLogDao

    abstract fun addonDao(): AddonDao

    companion object {
        const val NAME = "alraad.db"

        /** Adds DRM license capture columns to saved_streams. */
        val MIGRATION_1_2 =
            object : androidx.room.migration.Migration(1, 2) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL("ALTER TABLE saved_streams ADD COLUMN drmLicenseUrl TEXT")
                    db.execSQL("ALTER TABLE saved_streams ADD COLUMN drmHeadersJson TEXT NOT NULL DEFAULT ''")
                }
            }

        /** Adds the add-ons section: the repositories the user added and the add-ons installed from them. */
        val MIGRATION_2_3 =
            object : androidx.room.migration.Migration(2, 3) {
                override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS addon_repositories (" +
                            "url TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, description TEXT, " +
                            "iconUrl TEXT, catalogJson TEXT NOT NULL, addedAt INTEGER NOT NULL, " +
                            "lastFetchedAt INTEGER, lastError TEXT)",
                    )
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS addons (" +
                            "id TEXT NOT NULL PRIMARY KEY, repositoryUrl TEXT NOT NULL, name TEXT NOT NULL, " +
                            "internalName TEXT NOT NULL, version INTEGER NOT NULL, enabled INTEGER NOT NULL, " +
                            "hostsJson TEXT NOT NULL, filePath TEXT NOT NULL, iconUrl TEXT, description TEXT, " +
                            "tvTypesJson TEXT NOT NULL, installedAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, " +
                            "lastError TEXT)",
                    )
                }
            }
    }
}
