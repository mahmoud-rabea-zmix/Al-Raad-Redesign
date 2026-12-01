package com.alraad.feature.browser.sniffer

/**
 * Identity for a captured stream URL. Two observations of the same stream must
 * collapse to one picker entry even when the page re-requests it with a
 * cache-buster, a fragment, reordered query parameters or a differently-cased
 * host. Normalization is for identity only: the raw URL (with its headers) is
 * always kept for playback.
 */
private val CACHE_BUSTER_PARAMS = setOf("t", "_", "ts", "cb", "_t")

fun normalizeStreamUrl(url: String): String {
    val noFragment = url.substringBefore('#')
    val uri = runCatching { java.net.URI(noFragment) }.getOrNull() ?: return noFragment.lowercase()
    val scheme = (uri.scheme ?: "").lowercase()
    val host = (uri.host ?: "").lowercase()
    val port = if (uri.port != -1) ":${uri.port}" else ""
    val path = uri.rawPath.orEmpty()
    val query =
        uri.rawQuery
            ?.split('&')
            ?.mapNotNull { param ->
                val name = param.substringBefore('=')
                if (name.lowercase() in CACHE_BUSTER_PARAMS) null else param
            }
            ?.sorted()
            ?.joinToString("&")
            .orEmpty()
    return buildString {
        if (scheme.isNotEmpty()) append(scheme).append("://")
        append(host).append(port).append(path)
        if (query.isNotEmpty()) append('?').append(query)
    }
}
