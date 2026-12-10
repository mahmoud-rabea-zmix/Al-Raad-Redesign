package com.alraad.feature.library.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.adblocker.impl.BraveAdBlocker
import com.alraad.core.adblocker.impl.BraveFilterLists
import com.alraad.core.adblocker.impl.EngineStatus
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagEntry
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.SettingsRepository
import com.alraad.core.common.diagnostics.DiagnosticsRedactor
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** One blocklist row in Settings: toggle state plus last successful update. */
data class BlocklistUi(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val lastUpdated: Long,
    /** Enabled Adblock Plus list with only the lossy legacy cache: not applied until a fresh download. */
    val awaitingRefresh: Boolean = false,
    /** The list holds only cosmetic or scriptlet rules; this engine blocks network requests only, so none apply. */
    val cosmeticOnly: Boolean = false,
)

/** What the ad blocker is actually doing, as opposed to which toggles are on. */
enum class ProtectionUi {
    NOT_STARTED,
    ACTIVE,
    NATIVE_UNAVAILABLE,
    BUILD_FAILED,
    ;

    fun label(blockingOn: Boolean): String =
        when {
            !blockingOn -> "الحجب متوقف / Blocking is off"
            this == ACTIVE -> "المحرك شغّال / Engine active"
            this == NATIVE_UNAVAILABLE -> "المحرك غير متاح: القائمة المدمجة فقط / Engine unavailable: bundled hosts only"
            this == BUILD_FAILED -> "فشل بناء المحرك / Engine build failed"
            else -> "المحرك يبدأ مع أول تصفح / Engine starts on first browsing"
        }
}

/** Settings and searchable, filterable diagnostics state. */
@HiltViewModel
class SettingsDiagnosticsViewModel
    @Inject
    constructor(
        private val settingsRepository: SettingsRepository,
        private val diagnosticsLogger: DiagnosticsLogger,
        @ApplicationContext private val appContext: Context,
        private val braveAdBlocker: BraveAdBlocker,
    ) : ViewModel() {
        val settings: StateFlow<AppSettings> =
            settingsRepository.observeSettings()
                .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

        val categoryFilter = MutableStateFlow<DiagCategory?>(null)
        val levelFilter = MutableStateFlow<DiagLevel?>(null)
        val searchQuery = MutableStateFlow("")

        val logs: StateFlow<List<DiagEntry>> =
            combine(diagnosticsLogger.observeLogs(), categoryFilter, levelFilter, searchQuery) {
                    entries,
                    category,
                    level,
                    query,
                ->
                val safeEntries = entries.map(DiagnosticsRedactor::redact)
                safeEntries.filter { entry ->
                    (category == null || entry.category == category) &&
                        (level == null || entry.level == level) &&
                        matchesQuery(entry, query)
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        fun update(transform: (AppSettings) -> AppSettings) {
            viewModelScope.launch { settingsRepository.update(transform(settings.value)) }
        }

        suspend fun exportLogs(): String = DiagnosticsRedactor.redactText(diagnosticsLogger.exportAsText())

        /** Copies/exports the visible filtered set, already redacted for display. */
        fun exportVisibleLogs(): String =
            logs.value.joinToString("\n") { entry ->
                val details = entry.details.entries.joinToString(";") { (key, value) -> "$key=$value" }
                "${entry.timestamp}\t${entry.category}\t${entry.level}\t${entry.message}\t$details"
            }

        fun clearLogs() {
            viewModelScope.launch { diagnosticsLogger.clear() }
        }

        private fun matchesQuery(
            entry: DiagEntry,
            rawQuery: String,
        ): Boolean {
            val query = rawQuery.trim()
            if (query.isEmpty()) return true
            return entry.message.contains(query, ignoreCase = true) ||
                entry.category.name.contains(query, ignoreCase = true) ||
                entry.level.name.contains(query, ignoreCase = true) ||
                entry.details.any { (key, value) ->
                    key.contains(query, ignoreCase = true) || value.contains(query, ignoreCase = true)
                }
        }

        val blocklists = MutableStateFlow(currentBlocklists())
        val listsUpdating = MutableStateFlow(false)

        private fun currentBlocklists(): List<BlocklistUi> =
            BraveFilterLists.lists.map {
                BlocklistUi(
                    it.id,
                    it.title,
                    BraveFilterLists.isEnabled(appContext, it.id),
                    BraveFilterLists.lastUpdated(appContext, it.id),
                    // The bundled lists always apply, so nothing waits on a fresh download;
                    // the lists are full network-rule lists, never cosmetic-only.
                    false,
                    false,
                )
            }

        private fun currentProtection(): ProtectionUi =
            when (braveAdBlocker.engineStatus) {
                EngineStatus.READY -> ProtectionUi.ACTIVE
                EngineStatus.NATIVE_UNAVAILABLE -> ProtectionUi.NATIVE_UNAVAILABLE
                EngineStatus.BUILD_FAILED -> ProtectionUi.BUILD_FAILED
                EngineStatus.NOT_BUILT -> ProtectionUi.NOT_STARTED
            }

        val protection = MutableStateFlow(currentProtection())

        /** Re-reads engine and list state (called when Settings opens; the engine builds on first browsing). */
        fun refreshProtection() {
            blocklists.value = currentBlocklists()
            protection.value = currentProtection()
        }

        fun setListEnabled(
            id: String,
            enabled: Boolean,
        ) {
            BraveFilterLists.setEnabled(appContext, id, enabled)
            braveAdBlocker.reload()
            refreshProtection()
        }

        /** Manual refresh; a malformed or unreachable list keeps its last-known-good copy. */
        fun updateListsNow() {
            if (listsUpdating.value) return
            viewModelScope.launch(Dispatchers.IO) {
                listsUpdating.value = true
                try {
                    val message = BraveFilterLists.refresh(appContext)
                    diagnosticsLogger.log(DiagCategory.ADBLOCK, DiagLevel.INFO, message, emptyMap())
                } finally {
                    braveAdBlocker.reload()
                    refreshProtection()
                    listsUpdating.value = false
                }
            }
        }
    }
