package com.alraad.core.common.contracts

/** Hidden tab id for Library refresh observations (handled by the resolver's own listener). */
const val REFRESH_TAB_ID = "refresh"

/** Prefix for hidden tab ids used by remote discovery; the live tab id follows. */
const val REMOTE_TAB_PREFIX = "remote:"

/** The hidden tab id a remote discovery run for [tabId] reports under. */
fun remoteTabId(tabId: String): String = "$REMOTE_TAB_PREFIX$tabId"

/**
 * Re-resolves a fresh playable stream for a saved page.
 *
 * A saved stream URL carries a token that expires; the only way to get a new
 * one is to load the source page again and capture the stream the page's
 * player requests now. Implementations load the page in the background —
 * the user never opens the browser or visits the site.
 */
interface StreamResolver {
    /**
     * Loads [sourcePageUrl] in the background and returns the fresh stream
     * the page's player requests, preferring the [previous] stream's format
     * and host. Null when the page cannot be loaded, the video is gone, or
     * no stream appears in time.
     */
    suspend fun resolve(
        sourcePageUrl: String,
        previous: StreamUrl,
    ): StreamUrl?

    /**
     * Discovers streams for a page that was just requested, without waiting
     * for the user to press play: loads [pageUrl] in a hidden WebView and
     * reports every stream the page's player requests to the registered
     * [StreamObservationListener]s under the hidden tab id `"remote:<tabId>"`,
     * so the caller can attach them to the live tab as they arrive (source
     * [StreamSource.REMOTE]). The hidden load settles a few seconds after
     * the page finishes (or at the timeout) and the call then returns; it
     * is cancellable, and the caller should cancel it as soon as the live
     * tab captures a stream itself.
     */
    suspend fun discover(
        pageUrl: String,
        tabId: String,
    )
}
