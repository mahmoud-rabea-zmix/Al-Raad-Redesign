package com.alraad.data.repo

import android.content.Context
import com.alraad.core.addon.AddonKeyValueStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Add-on key-value data in a preferences file of its own. Keys arrive already scoped by add-on id
 * (see `ScopedAddonStorage`), so one add-on can never read another's values, and nothing here
 * touches the browser's own storage.
 */
@Singleton
class SharedPreferencesAddonStorage
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : AddonKeyValueStore {
        private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

        override fun get(key: String): String? = prefs.getString(key, null)

        override fun set(
            key: String,
            value: String,
        ) {
            prefs.edit().putString(key, value).apply()
        }

        override fun remove(key: String) {
            prefs.edit().remove(key).apply()
        }

        override fun keys(): List<String> = prefs.all.keys.toList()

        private companion object {
            const val FILE_NAME: String = "addons_kv"
        }
    }
