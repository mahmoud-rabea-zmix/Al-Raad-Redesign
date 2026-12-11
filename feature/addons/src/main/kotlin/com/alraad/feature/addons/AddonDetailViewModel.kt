package com.alraad.feature.addons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alraad.core.addon.AddonBrowse
import com.alraad.core.addon.AddonDetail
import com.alraad.core.addon.AddonEpisode
import com.alraad.core.addon.AddonFunction
import com.alraad.core.addon.AddonRuntime
import com.alraad.core.addon.AddonStreamLink
import com.alraad.core.addon.AddonStreams
import com.alraad.core.addon.AddonsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** One item's detail page: what the add-on said, plus what the play button is doing. */
data class AddonDetailState(
    val loading: Boolean = true,
    val addonName: String = "",
    val title: String = "",
    val poster: String? = null,
    val description: String? = null,
    val meta: String = "",
    val episodes: List<AddonEpisode> = emptyList(),
    val message: String? = null,
    val playing: Boolean = false,
)

/** Builds the detail screen's state from what the add-on answered. */
fun detailStateOf(
    detail: AddonDetail?,
    addonName: String,
    url: String,
): AddonDetailState {
    if (detail == null) {
        return AddonDetailState(
            loading = false,
            addonName = addonName,
            // The header still has to say what was opened, so the item's own url stands in.
            title = url,
            message = "الإضافة مردّتش تفاصيل للعنصر ده",
        )
    }
    return AddonDetailState(
        loading = false,
        addonName = addonName,
        title = detail.title.ifBlank { url },
        poster = detail.poster?.trim()?.takeIf { it.isNotEmpty() },
        description = detail.description?.trim()?.takeIf { it.isNotEmpty() },
        meta = metaOf(detail),
        episodes = detail.episodes.filter { it.url.isNotBlank() },
    )
}

/** The one-line summary under the title: year, the first genres, how many episodes. */
fun metaOf(detail: AddonDetail): String =
    listOfNotNull(
        detail.year?.trim()?.takeIf { it.isNotEmpty() },
        detail.genres
            .take(2)
            .joinToString("، ")
            .takeIf { it.isNotEmpty() },
        if (detail.episodes.isNotEmpty()) "${detail.episodes.size} حلقة" else null,
    ).joinToString(" • ")

/**
 * Loads one item's detail page and turns a play tap into a stream link. The screen hands the link
 * to the app, which owns the player.
 */
@HiltViewModel
class AddonDetailViewModel
    @Inject
    constructor(
        private val repository: AddonsRepository,
        private val runtime: AddonRuntime,
    ) : ViewModel() {
        private val mutableState = MutableStateFlow(AddonDetailState())
        val state: StateFlow<AddonDetailState> = mutableState

        private var loadedKey: String? = null

        fun load(
            addonId: String,
            url: String,
        ) {
            val key = "$addonId|$url"
            if (loadedKey == key) return
            loadedKey = key
            mutableState.value = AddonDetailState(loading = true)
            viewModelScope.launch {
                val addon = repository.addonById(addonId)
                if (addon == null) {
                    mutableState.value = AddonDetailState(loading = false, message = "الإضافة مش متثبتة")
                    return@launch
                }
                val detail = AddonBrowse.detail(runtime.run(addon, AddonFunction.DETAIL, url))
                mutableState.value = detailStateOf(detail, addon.name, url)
            }
        }

        fun retry(
            addonId: String,
            url: String,
        ) {
            loadedKey = null
            load(addonId, url)
        }

        /** Resolves the links for one episode (or the item itself) and hands them all to the app. */
        fun play(
            addonId: String,
            url: String,
            episodeUrl: String?,
            onReady: (List<AddonStreamLink>) -> Unit,
        ) {
            viewModelScope.launch {
                val addon = repository.addonById(addonId)
                if (addon == null) {
                    mutableState.value = mutableState.value.copy(message = "الإضافة مش متثبتة")
                    return@launch
                }
                mutableState.value = mutableState.value.copy(playing = true, message = null)
                val target = episodeUrl?.takeIf { it.isNotBlank() } ?: url
                when (val streams = AddonBrowse.streams(runtime.run(addon, AddonFunction.STREAMS, target))) {
                    is AddonStreams.Ready -> {
                        mutableState.value = mutableState.value.copy(playing = false)
                        onReady(streams.links)
                    }
                    is AddonStreams.Refused ->
                        mutableState.value = mutableState.value.copy(playing = false, message = streams.message)
                    AddonStreams.None ->
                        mutableState.value = mutableState.value.copy(playing = false, message = "الإضافة دي مالهاش روابط تشغيل")
                }
            }
        }
    }
