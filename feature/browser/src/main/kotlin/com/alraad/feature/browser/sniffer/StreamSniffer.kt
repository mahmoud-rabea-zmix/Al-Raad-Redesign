package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamListener
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import javax.inject.Inject
import javax.inject.Singleton

/** Detects streams from WebView, JS bridge, and DOM observations. */
private const val MAX_SEEN_KEYS = 1000

@Suppress("TooManyFunctions")
@Singleton
class StreamSniffer
    @Inject
    constructor(
        private val logger: DiagnosticsLogger,
        private val networkRequestStore: NetworkRequestStore = NetworkRequestStore(),
    ) {
        private val listeners = java.util.concurrent.CopyOnWriteArrayList<StreamListener>()
        private val observationListeners = java.util.concurrent.CopyOnWriteArrayList<StreamObservationListener>()

        @Volatile
        private var lastDetected: StreamUrl? = null

        /**
         * Last DASH/HLS manifest per page/tab: the playable unit a license
         * belongs to. During DASH playback the last detected stream is usually
         * an MP4 segment, so a license arriving mid-playback must target the
         * manifest, not the segment.
         */
        private val lastManifestByPageAndTab =
            java.util.Collections.synchronizedMap(
                object : LinkedHashMap<String, StreamUrl>(16, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StreamUrl>?): Boolean = size > MAX_SEEN_KEYS
                },
            )

        @Volatile
        private var lastManifest: StreamUrl? = null

        private val lastDetectedByPageAndTab =
            java.util.Collections.synchronizedMap(
                object : LinkedHashMap<String, StreamUrl>(16, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StreamUrl>?): Boolean = size > MAX_SEEN_KEYS
                },
            )

        /** Pages already logged for a blob: video, so the log explains the gap once per page. */
        private val unresolvableVideoPages =
            java.util.Collections.synchronizedSet(mutableSetOf<String>())

        // Hints for a DRM license request. Bare "license" covers /license,
        // licensekey and ?license= alike; "getlicense" is the other common
        // acquisition endpoint shape. Manifests (.mpd/.dash) are streams, not
        // licenses, so they are not listed here.
        private val licenseUrlHints = listOf("widevine", "playready", "clearkey", "license", "getlicense", "acquirelicense")

        /** Latest license request per page/tab, kept even when no stream exists yet. */
        private val pendingLicenseByPageAndTab =
            java.util.Collections.synchronizedMap(
                object : LinkedHashMap<String, Pair<String, Map<String, String>>>(16, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<String, Map<String, String>>>?): Boolean =
                        size > MAX_SEEN_KEYS
                },
            )

        fun isLicenseRequest(url: String): Boolean {
            val lower = url.lowercase()
            return licenseUrlHints.any { lower.contains(it) }
        }

        fun onDrmLicenseObserved(
            url: String,
            headers: Map<String, String> = emptyMap(),
            pageUrl: String? = null,
            tabId: String? = null,
        ) {
            if (!isLicenseRequest(url)) return
            logger.log(
                DiagCategory.SNIFFER,
                DiagLevel.INFO,
                "DRM license request detected",
                mapOf("url" to url, "headers" to diagnosticHeaders(headers).toString()),
            )
            // Keep the license even if no stream was detected yet on this
            // page: the license request often arrives before the manifest is
            // classified, and it must still reach the stream that follows.
            pageUrl?.let { pendingLicenseByPageAndTab[pageKey(it, tabId)] = url to headers }
            // The license belongs to the playable unit: the page's manifest
            // when one exists, else the last detected stream on the page.
            val target =
                if (pageUrl != null) {
                    lastManifestByPageAndTab[pageKey(pageUrl, tabId)]
                        ?: lastDetectedByPageAndTab[pageKey(pageUrl, tabId)]
                } else {
                    lastManifest ?: lastDetected
                }
            target?.let { found ->
                val updated = found.copy(drmLicenseUrl = url, drmLicenseRequestHeaders = headers)
                if (lastDetected?.url == found.url) lastDetected = updated
                if (lastManifest?.url == found.url) lastManifest = updated
                pageUrl?.let {
                    lastDetectedByPageAndTab[pageKey(it, tabId)] = updated
                    if (found.format == StreamFormat.DASH || found.format == StreamFormat.HLS) {
                        lastManifestByPageAndTab[pageKey(it, tabId)] = updated
                    }
                }
                listeners.forEach { it.onStreamUpdated(updated) }
                observationListeners.forEach { it.onStreamObserved(updated, pageUrl, tabId) }
            }
        }

        private val seen =
            java.util.Collections.synchronizedMap(
                object : LinkedHashMap<String, Long>(16, 0.75f, true) {
                    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean = size > MAX_SEEN_KEYS
                },
            )

        private fun dedupKey(
            url: String,
            headers: Map<String, String>,
        ): String =
            buildString {
                append(url)
                for (entry in headers.entries.sortedBy { it.key }) {
                    append('|').append(entry.key.length).append(':').append(entry.key)
                    append('=').append(entry.value.length).append(':').append(entry.value)
                }
            }

        private fun pageKey(
            pageUrl: String,
            tabId: String?,
        ): String =
            buildString {
                append(tabId?.length ?: -1).append(':').append(tabId.orEmpty())
                append(pageUrl)
            }

        private fun diagnosticHeaders(headers: Map<String, String>): Map<String, String> =
            headers.filterKeys {
                !it.equals("cookie", true) && !it.equals("authorization", true) &&
                    !it.equals("proxy-authorization", true)
            }

        fun registerListener(listener: StreamListener) {
            listeners += listener
        }

        fun unregisterListener(listener: StreamListener) {
            listeners -= listener
        }

        fun registerObservationListener(listener: StreamObservationListener) {
            observationListeners += listener
        }

        fun unregisterObservationListener(listener: StreamObservationListener) {
            observationListeners -= listener
        }

        fun onRequestObserved(
            url: String,
            headers: Map<String, String> = emptyMap(),
            contentType: String? = null,
            source: StreamSource = StreamSource.NETWORK,
            pageUrl: String? = null,
            tabId: String? = null,
            method: String = "GET",
        ): StreamUrl? {
            // The Network tab lists every real request, not just streams and
            // licenses. Only the interceptor's observations are recorded: the
            // JS bridge reports the same requests a second time.
            if (source == StreamSource.NETWORK) {
                networkRequestStore.record(
                    method = method,
                    url = url,
                    type =
                        when {
                            isLicenseRequest(url) -> NetworkRequestType.LICENSE
                            StreamFormatDetector.isStream(url, contentType) -> NetworkRequestType.STREAM
                            else -> NetworkRequestType.OTHER
                        },
                    source = source,
                    pageUrl = pageUrl,
                    tabId = tabId,
                    headers = diagnosticHeaders(headers),
                )
            }
            val matched = StreamFormatDetector.isStream(url, contentType)
            if (matched) {
                return detectStream(url, headers, contentType, source, pageUrl, tabId)
            }
            if (isLicenseRequest(url)) onDrmLicenseObserved(url, headers, pageUrl, tabId)
            return null
        }

        /**
         * A <video> element whose source is a blob: URL: no network URL exists
         * to capture. Logged once per page so the log explains the gap instead
         * of staying silent about a playing video.
         */
        fun onUnresolvableVideoObserved(
            url: String,
            pageUrl: String?,
            tabId: String?,
        ) {
            val key = "${tabId.orEmpty()}|${pageUrl.orEmpty()}"
            if (!unresolvableVideoPages.add(key)) return
            logger.log(
                DiagCategory.SNIFFER,
                DiagLevel.INFO,
                "Video element without resolvable source",
                mapOf(
                    "url" to url,
                    "pageUrl" to (pageUrl ?: "none"),
                    "tabId" to (tabId ?: "none"),
                    "reason" to "blob: source — the real stream is hidden inside the player (JS/MSE)",
                ),
            )
        }

        private fun detectStream(
            url: String,
            headers: Map<String, String>,
            contentType: String?,
            source: StreamSource,
            pageUrl: String?,
            tabId: String?,
        ): StreamUrl? {
            val detected =
                StreamUrl(
                    url = url,
                    format = StreamFormatDetector.detect(url, contentType),
                    source = source,
                    headers = headers,
                    size =
                        headers.entries
                            .firstOrNull { it.key.equals("Content-Length", ignoreCase = true) }
                            ?.value
                            ?.toLongOrNull(),
                )
            // A license request seen earlier on this page belongs to this
            // stream: attach it now instead of dropping it for arriving early.
            val withLicense =
                pageUrl?.let { pendingLicenseByPageAndTab[pageKey(it, tabId)] }?.let { (licenseUrl, licenseHeaders) ->
                    detected.copy(drmLicenseUrl = licenseUrl, drmLicenseRequestHeaders = licenseHeaders)
                } ?: detected
            val isDuplicate = seen.put(dedupKey(url, headers), System.currentTimeMillis()) != null
            lastDetected = withLicense
            if (withLicense.format == StreamFormat.DASH || withLicense.format == StreamFormat.HLS) {
                lastManifest = withLicense
                pageUrl?.let { lastManifestByPageAndTab[pageKey(it, tabId)] = withLicense }
            }
            pageUrl?.let { lastDetectedByPageAndTab[pageKey(it, tabId)] = withLicense }
            if (!isDuplicate) {
                logger.log(
                    DiagCategory.SNIFFER,
                    DiagLevel.INFO,
                    "Stream detected",
                    mapOf(
                        "url" to withLicense.url,
                        "format" to withLicense.format.name,
                        "source" to source.name,
                        "headers" to diagnosticHeaders(headers).toString(),
                    ),
                )
                listeners.forEach { it.onStreamDetected(withLicense) }
            }
            observationListeners.forEach { it.onStreamObserved(withLicense, pageUrl, tabId) }
            return if (isDuplicate) null else withLicense
        }
    }

/** Browser-module metadata channel; the frozen common StreamListener stays unchanged. */
fun interface StreamObservationListener {
    fun onStreamObserved(
        stream: StreamUrl,
        pageUrl: String?,
        tabId: String?,
    )
}
