package com.alraad.feature.library.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.contracts.UserScriptRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** User scripts: list, toggle, save, delete, duplicate — plus each script's latest run results. */
@HiltViewModel
class UserScriptsViewModel
    @Inject
    constructor(
        private val repository: UserScriptRepository,
        private val reportStore: UserScriptReportStore,
    ) : ViewModel() {
        val scripts: StateFlow<List<UserScript>> =
            repository.observeScripts()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        /** Latest run per script (page, time, error, reported lines), for the results view. */
        val runs = reportStore.runs

        fun scriptById(id: String): UserScript? = scripts.value.firstOrNull { it.id == id }

        fun clearReports(id: String) {
            reportStore.clear(id)
        }

        fun save(script: UserScript) {
            viewModelScope.launch { repository.save(script) }
        }

        fun toggle(script: UserScript) {
            save(script.copy(enabled = !script.enabled))
        }

        fun delete(id: String) {
            viewModelScope.launch { repository.delete(id) }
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
