package com.alraad.core.addon

/**
 * Clears a site's browser challenge by loading the page once in a hidden WebView. The cookie the
 * site hands back lands in the same jar the add-on's requests read, so the retry is a plain request.
 */
interface AddonChallengeSolver {
    suspend fun solve(
        url: String,
        timeoutMs: Long = 30_000L,
    ): Boolean
}
