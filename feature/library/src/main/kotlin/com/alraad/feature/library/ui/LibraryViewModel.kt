package com.alraad.feature.library.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.common.contracts.SavedStream
import com.alraad.core.common.contracts.SavedStreamsRepository
import com.alraad.core.common.contracts.StreamResolver
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Per-item state of a Library refresh. Absent from the map means IDLE. */
enum class RefreshState {
    REFRESHING,
    SUCCESS,
    FAILED,
}

private const val RESULT_VISIBLE_MS = 3_000L

/** Saved Streams library state (Issue #9, part A). */
@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val savedStreams: SavedStreamsRepository,
        private val streamResolver: StreamResolver,
    ) : ViewModel() {
        val streams: StateFlow<List<SavedStream>> =
            savedStreams.observeStreams()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        private val _refreshStates = MutableStateFlow<Map<Long, RefreshState>>(emptyMap())
        val refreshStates: StateFlow<Map<Long, RefreshState>> = _refreshStates.asStateFlow()

        fun delete(id: Long) {
            viewModelScope.launch { savedStreams.delete(id) }
        }

        /**
         * Re-resolves one saved stream: reloads its source page in the
         * background, captures the fresh URL, and updates the saved entry.
         * A tap while already refreshing is ignored; items without a source
         * page cannot refresh and stay untouched.
         */
        fun refresh(id: Long) {
            if (_refreshStates.value[id] == RefreshState.REFRESHING) return
            viewModelScope.launch {
                val saved = savedStreams.getById(id) ?: return@launch
                val sourcePageUrl = saved.sourcePageUrl ?: return@launch
                _refreshStates.update { it + (id to RefreshState.REFRESHING) }
                val fresh =
                    runCatching { streamResolver.resolve(sourcePageUrl, saved.stream) }.getOrNull()
                if (fresh != null) {
                    savedStreams.save(saved.copy(stream = fresh))
                    _refreshStates.update { it + (id to RefreshState.SUCCESS) }
                } else {
                    _refreshStates.update { it + (id to RefreshState.FAILED) }
                }
                delay(RESULT_VISIBLE_MS)
                _refreshStates.update { it - id }
            }
        }

        /**
         * Plays a saved stream with a fresh link: re-resolves from its source
         * page first (live links die as the live window slides), saves the
         * fresh URL, and hands it to [onPlay]. When the source page is gone
         * or the resolve fails, the stored URL plays as before — a stale link
         * is better than no playback attempt.
         */
        fun playFresh(
            id: Long,
            onPlay: (com.alraad.core.common.contracts.StreamUrl) -> Unit,
        ) {
            if (_refreshStates.value[id] == RefreshState.REFRESHING) return
            viewModelScope.launch {
                val saved = savedStreams.getById(id) ?: return@launch
                val sourcePageUrl = saved.sourcePageUrl
                if (sourcePageUrl == null) {
                    onPlay(saved.stream)
                    return@launch
                }
                _refreshStates.update { it + (id to RefreshState.REFRESHING) }
                val fresh =
                    runCatching { streamResolver.resolve(sourcePageUrl, saved.stream) }.getOrNull()
                if (fresh != null) {
                    savedStreams.save(saved.copy(stream = fresh))
                }
                _refreshStates.update { it - id }
                onPlay(fresh ?: saved.stream)
            }
        }
    }
