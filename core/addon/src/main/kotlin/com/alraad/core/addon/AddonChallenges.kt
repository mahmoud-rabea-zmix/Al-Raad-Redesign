package com.alraad.core.addon

/**
 * Recognises a site that answered with a browser challenge instead of its content. The app then
 * loads the page once in a hidden WebView, which is the only thing that can clear it.
 */
object AddonChallenges {
    private const val BODY_LIMIT = 4_000

    private val STATUSES = setOf(403, 429, 503)

    private val MARKERS =
        listOf(
            "just a moment",
            "__cf_chl",
            "cf_chl_opt",
            "challenge-platform",
            "attention required",
            "checking your browser",
        )

    fun isChallenge(
        status: Int,
        headers: Map<String, List<String>>,
        body: String,
    ): Boolean {
        if (mitigated(headers)) return true
        val head = body.take(BODY_LIMIT).lowercase()
        return status in STATUSES && MARKERS.any { head.contains(it) }
    }

    private fun mitigated(headers: Map<String, List<String>>): Boolean =
        headers.entries.any { (name, values) ->
            name.equals("cf-mitigated", ignoreCase = true) && values.any { it.contains("challenge", ignoreCase = true) }
        }
}
