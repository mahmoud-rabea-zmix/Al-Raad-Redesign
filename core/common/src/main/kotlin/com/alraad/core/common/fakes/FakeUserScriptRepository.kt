package com.alraad.core.common.fakes

import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** In-memory [UserScriptRepository] for tests. */
class FakeUserScriptRepository(
    initial: List<UserScript> = emptyList(),
) : UserScriptRepository {
    val stored = MutableStateFlow(initial)

    override fun observeScripts(): Flow<List<UserScript>> = stored

    override suspend fun save(script: UserScript) {
        stored.update { current ->
            if (current.any { it.id == script.id }) {
                current.map { if (it.id == script.id) script else it }
            } else {
                current + script
            }
        }
    }

    override suspend fun delete(id: String) {
        stored.update { current -> current.filterNot { it.id == id } }
    }
}
