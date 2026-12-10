package com.alraad.feature.browser.ui

import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.browser.sniffer.StreamVariant
import com.alraad.feature.browser.sniffer.streamIdentityKey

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
    /** Quality variants listed inside this stream's master playlist, if it is one. */
    val variants: List<StreamVariant> = emptyList(),
)

/** Callbacks for the current-page stream picker. */
data class DetectedStreamsUi(
    val streams: List<DetectedStreamItem> = emptyList(),
    val onPlay: (DetectedStreamItem) -> Unit = {},
    val onCopy: (DetectedStreamItem) -> Unit = {},
    val onSave: (DetectedStreamItem, String) -> Unit = { _, _ -> },
    /** Copies a captured DRM license URL shown under its stream. */
    val onCopyLicense: (String) -> Unit = {},
)

/**
 * Unique URLs sorted by reliability first, then format and URL for stable,
 * predictable selection. Identity is the stream identity key (host + path, no
 * query), so a re-request with a fresh token or a different header set never
 * lists twice. The player tries sources in this order, so the most reliable
 * link is the one that plays first.
 */
internal fun sortDetectedStreamItems(items: List<DetectedStreamItem>): List<DetectedStreamItem> =
    items.distinctBy { streamIdentityKey(it.stream.url) }
        .sortedWith(
            compareByDescending<DetectedStreamItem> { reliabilityScore(it) }
                .thenBy { it.stream.format.name }
                .thenBy { it.stream.url },
        )

/**
 * How much to trust a captured link, from what is already known about it —
 * no network, no guessing. A master playlist whose variants were actually
 * fetched beats a bare manifest; an adaptive manifest beats a single file;
 * a link seen on the wire beats an element src; and the headers the player
 * needs being present beats them missing. Ties keep the old format order.
 */
internal fun reliabilityScore(item: DetectedStreamItem): Int {
    var score = 0
    if (item.variants.isNotEmpty()) score += 30
    score +=
        when (item.stream.format) {
            StreamFormat.HLS, StreamFormat.DASH -> 20
            StreamFormat.MP4, StreamFormat.WEBM, StreamFormat.MKV -> 10
            StreamFormat.UNKNOWN -> 0
        }
    score += sourceStrength(item.stream.source)
    val headers = item.stream.headers
    if (headers.keys.any { it.equals("Referer", ignoreCase = true) }) score += 5
    if (headers.keys.any { it.equals("Origin", ignoreCase = true) }) score += 5
    if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) score += 5
    return score
}

/** Trust in how a link was captured: a real request beats an element src. */
internal fun sourceStrength(source: StreamSource): Int =
    when (source) {
        StreamSource.NETWORK, StreamSource.REMOTE -> 15
        StreamSource.JS_BRIDGE, StreamSource.IFRAME -> 10
        StreamSource.DOM -> 5
    }
