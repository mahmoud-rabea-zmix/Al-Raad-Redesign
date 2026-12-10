package com.alraad.core.common.contracts

import java.util.UUID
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
 * One run of one script on one page. A run is identified by its own id, not
 * just by the script: editing a script's code starts a new run, so lines from
 * the previous version can never be shown as the current one, and a report
 * carries the page it belongs to.
 */
data class UserScriptRun(
    val id: String,
    val scriptId: String,
    val pageUrl: String,
    val startedAtMillis: Long = System.currentTimeMillis(),
    val error: String? = null,
    val reports: List<UserScriptReport> = emptyList(),
)

/**
 * In-memory store for script results, shared by the browser bridge (which
 * records them) and the settings UI (which shows them). Reports are
 * display-only: a page can only add lines to a run of the script that owns the
 * token it was given, never read or change another script's results. Kept in
 * memory, not persisted — results belong to the page that produced them.
 *
 * Each script keeps its last [MAX_RUNS_PER_SCRIPT] runs, newest first, so the
 * user can look at the page in front of them and at what happened just before.
 */
class UserScriptReportStore {
    private val _runs = MutableStateFlow<Map<String, List<UserScriptRun>>>(emptyMap())

    /** Newest-first runs per script id. */
    val runs: StateFlow<Map<String, List<UserScriptRun>>> = _runs

    fun runsFor(scriptId: String): List<UserScriptRun> = _runs.value[scriptId].orEmpty()

    /** Starts a run for [scriptId] on [pageUrl] and returns its id. */
    fun startRun(
        scriptId: String,
        pageUrl: String,
        startedAtMillis: Long = System.currentTimeMillis(),
    ): String {
        val run =
            UserScriptRun(
                id = UUID.randomUUID().toString(),
                scriptId = scriptId,
                pageUrl = pageUrl,
                startedAtMillis = startedAtMillis,
            )
        _runs.update { current ->
            val kept = (listOf(run) + current[scriptId].orEmpty()).take(MAX_RUNS_PER_SCRIPT)
            current + (scriptId to kept)
        }
        return run.id
    }

    fun report(
        scriptId: String,
        label: String,
        value: String,
    ) {
        _runs.update { current ->
            val runs = current[scriptId].orEmpty()
            val line = UserScriptReport(label = label, value = value)
            val updated =
                if (runs.isEmpty()) {
                    listOf(
                        UserScriptRun(
                            id = UUID.randomUUID().toString(),
                            scriptId = scriptId,
                            pageUrl = "",
                            reports = listOf(line),
                        ),
                    )
                } else {
                    val newest = runs.first()
                    val reports = (newest.reports + line).takeLast(MAX_REPORTS_PER_RUN)
                    listOf(newest.copy(reports = reports)) + runs.drop(1)
                }
            current + (scriptId to updated)
        }
    }

    fun error(
        scriptId: String,
        message: String,
    ) {
        _runs.update { current ->
            val runs = current[scriptId].orEmpty()
            val updated =
                if (runs.isEmpty()) {
                    listOf(
                        UserScriptRun(
                            id = UUID.randomUUID().toString(),
                            scriptId = scriptId,
                            pageUrl = "",
                            error = message,
                        ),
                    )
                } else {
                    listOf(runs.first().copy(error = message)) + runs.drop(1)
                }
            current + (scriptId to updated)
        }
    }

    fun clear(scriptId: String) {
        _runs.update { current -> current - scriptId }
    }

    fun clearAll() {
        _runs.value = emptyMap()
    }

    companion object {
        const val MAX_REPORTS_PER_RUN = 50
        const val MAX_RUNS_PER_SCRIPT = 3

        /** Results whose script could not be identified; shown on their own, never under a script. */
        const val UNATTRIBUTED_ID = "__unattributed__"
    }
}
