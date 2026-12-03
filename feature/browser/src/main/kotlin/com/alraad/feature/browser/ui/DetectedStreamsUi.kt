package com.alraad.feature.browser.ui

import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.browser.sniffer.normalizeStreamUrl

/** One media URL with the page and tab that originated its request. */
data class DetectedStreamItem(
    val stream: StreamUrl,
    val sourcePageUrl: String,
    val sourceTabId: String,
    /** Distinctive title derived at observation time (page title, else host + file name). */
    val title: String = "",
    /** Wall-clock time the stream was first observed; newest first is the user's last choice. */
    val detectedAt: Long = 0L,
    /** Capture session: a new top-level navigation or a new tap burst starts a new one. */
    val sessionId: Long = 0L,
)

/** Callbacks for the current-page stream picker. */
data class DetectedStreamsUi(
    val streams: List<DetectedStreamItem> = emptyList(),
    val onPlay: (DetectedStreamItem) -> Unit = {},
    val onCopy: (DetectedStreamItem) -> Unit = {},
    val onSave: (DetectedStreamItem, String) -> Unit = { _, _ -> },
)

/**
 * Unique URLs sorted by format and URL for stable, predictable selection.
 * Identity is the normalized URL, so a re-request with a cache-buster or a
 * different header set never lists twice.
 */
internal fun sortDetectedStreamItems(items: List<DetectedStreamItem>): List<DetectedStreamItem> =
    items.distinctBy { normalizeStreamUrl(it.stream.url) }
        .sortedWith(compareBy({ it.stream.format.name }, { it.stream.url }))
