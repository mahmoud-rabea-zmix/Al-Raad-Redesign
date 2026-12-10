package com.alraad.data.repo

import android.content.Context
import android.util.Base64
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
        ): String? = prefs.getString(storageKey(scriptId, key), null)?.let { String(Base64.decode(it, Base64.NO_WRAP), Charsets.UTF_8) }

        override fun set(
            scriptId: String,
            key: String,
            value: String,
        ) {
            prefs.edit().putString(storageKey(scriptId, key), encode(value)).apply()
        }

        override fun remove(
            scriptId: String,
            key: String,
        ) {
            prefs.edit().remove(storageKey(scriptId, key)).apply()
        }

        override fun keys(scriptId: String): List<String> {
            val prefix = prefix(scriptId)
            return prefs.all.keys
                .filter { it.startsWith(prefix) }
                .map { String(Base64.decode(it.removePrefix(prefix), Base64.NO_WRAP), Charsets.UTF_8) }
        }

        override fun clear(scriptId: String) {
            val prefix = prefix(scriptId)
            val doomed = prefs.all.keys.filter { it.startsWith(prefix) }
            prefs.edit().also { editor -> doomed.forEach(editor::remove) }.apply()
        }

        private fun storageKey(
            scriptId: String,
            key: String,
        ): String = prefix(scriptId) + encode(key)

        private fun prefix(scriptId: String): String = encode(scriptId) + ":"

        private fun encode(value: String): String = Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)

        companion object {
            private const val FILE_NAME = "user_script_storage"
        }
    }
