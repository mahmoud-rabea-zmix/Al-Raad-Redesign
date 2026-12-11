package com.alraad.core.addon

/**
 * The hosts an add-on declared in its header, plus the hosts the user typed into that add-on's own
 * settings. A request to anything else is refused before it leaves the app, so an add-on can never
 * reach a server it did not tell the user about.
 *
 * `example.com` matches that host only; `*.example.com` matches the domain and its subdomains.
 */
class AddonPermissions(
    private val patterns: List<String>,
) {
    val declared: List<String> get() = patterns

    fun allows(url: String): Boolean {
        val host = hostOf(url)
        return host != null && patterns.any { pattern -> matchesHost(pattern, host) }
    }

    private fun matchesHost(
        pattern: String,
        host: String,
    ): Boolean {
        val suffix = pattern.removePrefix("*.")
        val wildcard = pattern.startsWith("*.") && (host == suffix || host.endsWith(".$suffix"))
        return pattern == host || wildcard
    }

    private fun hostOf(url: String): String? =
        runCatching { java.net.URI(url.trim()).host }
            .getOrNull()
            ?.lowercase()
            ?.takeIf { it.isNotEmpty() }

    companion object {
        fun of(hosts: List<String>): AddonPermissions = AddonPermissions(normalize(hosts))

        /**
         * Adds the hosts of links the user himself entered on the add-on's settings screen: a
         * playlist or a server he typed is a host he chose to trust for this add-on.
         */
        fun of(
            hosts: List<String>,
            userUrls: List<String>,
        ): AddonPermissions = AddonPermissions(normalize(hosts + userUrls.mapNotNull { hostOfUrl(it) }))

        private fun normalize(hosts: List<String>): List<String> = hosts.map { it.trim().lowercase() }.filter { it.isNotEmpty() }

        private fun hostOfUrl(url: String): String? =
            runCatching { java.net.URI(url.trim()).host }
                .getOrNull()
                ?.lowercase()
                ?.takeIf { it.isNotEmpty() }
    }
}
