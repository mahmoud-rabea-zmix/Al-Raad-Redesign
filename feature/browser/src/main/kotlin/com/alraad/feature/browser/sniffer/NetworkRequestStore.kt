package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.REMOTE_TAB_PREFIX
import com.alraad.core.common.contracts.StreamSource
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the Network tab lists a request as: a DRM license call, a stream, or anything else. */
enum class NetworkRequestType { LICENSE, STREAM, OTHER }

/** One observed network request, for the Network tab. Headers are diagnostic-filtered upstream. */
data class NetworkRequest(
    val id: Long,
    val timestampMs: Long,
    val method: String,
    val url: String,
    val type: NetworkRequestType,
    val source: StreamSource,
    val pageUrl: String?,
    val tabId: String?,
    val headers: Map<String, String> = emptyMap(),
)

/**
 * In-memory rolling log of network requests for the Network tab. Only the
 * interceptor's real requests are recorded (never JS-bridge duplicates):
 * every image, script, manifest, segment and license call on the page, newest
 * last, capped so a heavy page never grows the list without bound.
 */
@Singleton
class NetworkRequestStore
    @Inject
    constructor() {
        private val _requests = MutableStateFlow<List<NetworkRequest>>(emptyList())
        val requests: StateFlow<List<NetworkRequest>> = _requests.asStateFlow()
        private val idCounter = AtomicLong(0L)

        fun record(
            method: String,
            url: String,
            type: NetworkRequestType,
            source: StreamSource,
            pageUrl: String?,
            tabId: String?,
            headers: Map<String, String> = emptyMap(),
        ) {
            val request =
                NetworkRequest(
                    id = idCounter.incrementAndGet(),
                    timestampMs = System.currentTimeMillis(),
                    method = method,
                    url = url,
                    type = type,
                    source = source,
                    // Remote capture runs under "remote:<liveTabId>": it is the
                    // live tab's page, so the tab shows under the live tab.
                    pageUrl = pageUrl,
                    tabId = tabId?.removePrefix(REMOTE_TAB_PREFIX),
                    headers = headers,
                )
            _requests.update { current -> (current + request).takeLast(MAX_NETWORK_REQUESTS) }
        }

        fun clear() {
            _requests.value = emptyList()
        }

        companion object {
            const val MAX_NETWORK_REQUESTS = 300
        }
    }
