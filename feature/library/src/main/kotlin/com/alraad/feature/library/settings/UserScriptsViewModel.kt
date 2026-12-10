package com.alraad.feature.library.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.contracts.UserScriptRepository
import com.alraad.core.common.contracts.UserScriptRun
import com.alraad.core.common.contracts.UserScriptStorage
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** User scripts: list, toggle, save, delete, duplicate — plus each script's own last runs. */
@HiltViewModel
class UserScriptsViewModel
    @Inject
    constructor(
        private val repository: UserScriptRepository,
        private val reportStore: UserScriptReportStore,
        private val storage: UserScriptStorage,
    ) : ViewModel() {
        val scripts: StateFlow<List<UserScript>> =
            repository.observeScripts()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        /** Newest-first runs per script id: page, time, error and reported lines. */
        val runs: StateFlow<Map<String, List<UserScriptRun>>> = reportStore.runs

        fun scriptById(id: String): UserScript? = scripts.value.firstOrNull { it.id == id }

        fun clearReports(id: String) {
            reportStore.clear(id)
        }

        fun save(script: UserScript) {
            viewModelScope.launch {
                val previous = repository.observeScripts().first().firstOrNull { it.id == script.id }
                repository.save(script)
                // Different code is a different script in everything but the id:
                // its old lines must not be shown as what the new code produced.
                if (previous == null || previous.code != script.code) reportStore.clear(script.id)
            }
        }

        fun toggle(script: UserScript) {
            save(script.copy(enabled = !script.enabled))
        }

        /** A deleted script takes its results and its private storage with it. */
        fun delete(id: String) {
            viewModelScope.launch {
                repository.delete(id)
                reportStore.clear(id)
                storage.clear(id)
            }
        }

        /** A copy of the script under a new id, so the user can vary it safely. */
        fun duplicate(script: UserScript) {
            save(
                script.copy(
                    id = UUID.randomUUID().toString(),
                    name = "${script.name} (نسخة)",
                ),
            )
        }
    }
