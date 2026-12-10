package com.alraad.data.repo

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

private val Context.userScriptsStore by preferencesDataStore(name = "user_scripts")

/**
 * User scripts in a DataStore file of their own, as one JSON list. A corrupt
 * stored value reads back as an empty list instead of crashing: the user
 * loses scripts they cannot use, never the app.
 */
@Singleton
class DataStoreUserScriptRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : UserScriptRepository {
        private val scriptsKey = stringPreferencesKey("scripts_json")
        private val json = Json { ignoreUnknownKeys = true }

        override fun observeScripts(): Flow<List<UserScript>> =
            context.userScriptsStore.data.map { prefs ->
                UserScriptJson.decode(prefs[scriptsKey])
            }

        override suspend fun save(script: UserScript) {
            context.userScriptsStore.edit { prefs ->
                val current = UserScriptJson.decode(prefs[scriptsKey])
                val updated =
                    if (current.any { it.id == script.id }) {
                        current.map { if (it.id == script.id) script else it }
                    } else {
                        current + script
                    }
                prefs[scriptsKey] = UserScriptJson.encode(updated)
            }
        }

        override suspend fun delete(id: String) {
            context.userScriptsStore.edit { prefs ->
                val current = UserScriptJson.decode(prefs[scriptsKey])
                prefs[scriptsKey] = UserScriptJson.encode(current.filterNot { it.id == id })
            }
        }
    }

/** Pure JSON codec for the stored script list, so it can be unit-tested without Android. */
internal object UserScriptJson {
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(UserScript.serializer())

    fun encode(scripts: List<UserScript>): String = json.encodeToString(serializer, scripts)

    fun decode(raw: String?): List<UserScript> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }
}
