package com.alraad.data.repo

import android.content.Context
import com.alraad.core.common.contracts.UserScriptStorage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [UserScriptStorage] in a SharedPreferences file of its own, one entry per
 * script and key, so a script's settings never mix with another script's or
 * with the site's own `localStorage`. SharedPreferences is read and written
 * synchronously, which is what the JS bridge needs to answer a script in the
 * same call; the file is small (settings only, not page data).
 */
@Singleton
class SharedPreferencesUserScriptStorage
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : UserScriptStorage {
        private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

        override fun get(
            scriptId: String,
            key: String,
        ): String? = prefs.getString(storageKey(scriptId, key), null)

        override fun set(
            scriptId: String,
            key: String,
            value: String,
        ) {
            prefs.edit().putString(storageKey(scriptId, key), value).apply()
        }

        override fun remove(
            scriptId: String,
            key: String,
        ) {
            prefs.edit().remove(storageKey(scriptId, key)).apply()
        }

        override fun keys(scriptId: String): List<String> {
            val prefix = "$scriptId$SEPARATOR"
            return prefs.all.keys
                .filter { it.startsWith(prefix) }
                .map { it.removePrefix(prefix) }
        }

        override fun clear(scriptId: String) {
            val prefix = "$scriptId$SEPARATOR"
            val doomed = prefs.all.keys.filter { it.startsWith(prefix) }
            prefs.edit().also { editor -> doomed.forEach(editor::remove) }.apply()
        }

        private fun storageKey(
            scriptId: String,
            key: String,
        ): String = "$scriptId$SEPARATOR$key"

        companion object {
            private const val FILE_NAME = "user_script_storage"

            /** Script ids are UUIDs, so a NUL can never appear in one and cannot collide with a key. */
            private const val SEPARATOR = "\u0000"
        }
    }
