package com.alraad.core.common.contracts

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * One thing a running script reported back: a blocked ad URL, an extracted
 * link, a count — whatever the script chose to send with `AlRaad.report`.
 */
data class UserScriptReport(
    val label: String,
    val value: String,
    val atMillis: Long = System.currentTimeMillis(),
)

/**
 * The latest run of one script: which page it ran on, when, what it
 * reported, and the error if it threw. A new run on a new page replaces
 * the previous one — the user cares about the page in front of them.
 */
data class UserScriptRun(
    val scriptId: String,
    val pageUrl: String,
    val atMillis: Long = System.currentTimeMillis(),
    val error: String? = null,
    val reports: List<UserScriptReport> = emptyList(),
)

/**
 * In-memory store for script results, shared by the browser bridge (which
 * records them) and the settings UI (which shows them). Reports are
 * display-only: a page can only add lines to its own script's run, never
 * read or change anything else. Kept in memory, not persisted — results
 * belong to the page that produced them.
 */
class UserScriptReportStore {
    private val _runs = MutableStateFlow<Map<String, UserScriptRun>>(emptyMap())
    val runs: StateFlow<Map<String, UserScriptRun>> = _runs

    fun recordRun(
        scriptId: String,
        pageUrl: String,
    ) {
        _runs.update { current ->
            current + (scriptId to UserScriptRun(scriptId = scriptId, pageUrl = pageUrl))
        }
    }

    fun recordReport(
        scriptId: String,
        label: String,
        value: String,
    ) {
        _runs.update { current ->
            val run = current[scriptId] ?: UserScriptRun(scriptId = scriptId, pageUrl = "")
            val reports = (run.reports + UserScriptReport(label = label, value = value)).takeLast(MAX_REPORTS_PER_RUN)
            current + (scriptId to run.copy(reports = reports))
        }
    }

    fun recordError(
        scriptId: String,
        message: String,
    ) {
        _runs.update { current ->
            val run = current[scriptId] ?: UserScriptRun(scriptId = scriptId, pageUrl = "")
            current + (scriptId to run.copy(error = message))
        }
    }

    fun clear(scriptId: String) {
        _runs.update { current -> current - scriptId }
    }

    companion object {
        const val MAX_REPORTS_PER_RUN = 50
    }
}
