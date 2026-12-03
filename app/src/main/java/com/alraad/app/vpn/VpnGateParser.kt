package com.alraad.app.vpn

/**
 * Parses the VPN Gate public server list (https://www.vpngate.net/api/iphone/).
 * Format: line 1 is `*vpn_servers`, then a `#`-prefixed header, data rows, and a
 * `*` footer. Each row has 15 comma-separated columns; the Message column
 * (index 13) can itself contain commas, so rows are split with limit 15 and the
 * OpenVPN config (base64) is always the last column (index 14).
 */
object VpnGateParser {
    private const val COLUMN_COUNT = 15
    private const val CONFIG_INDEX = 14
    private const val COUNTRY_CODE_INDEX = 6
    private const val COUNTRY_NAME_INDEX = 5
    private const val SCORE_INDEX = 2
    private const val HOST_INDEX = 0
    private const val IP_INDEX = 1

    fun parse(csv: String): List<VpnServer> =
        csv
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("*") }
            .mapNotNull { line -> parseRow(line) }
            .toList()

    private fun parseRow(line: String): VpnServer? {
        val parts = line.split(",", limit = COLUMN_COUNT)
        if (parts.size < COLUMN_COUNT) return null
        val countryCode = parts[COUNTRY_CODE_INDEX].trim()
        val config = parts[CONFIG_INDEX].trim()
        if (countryCode.isEmpty() || config.isEmpty()) return null
        return VpnServer(
            hostName = parts[HOST_INDEX].trim(),
            ip = parts[IP_INDEX].trim(),
            score = parts[SCORE_INDEX].trim().toLongOrNull() ?: 0L,
            countryCode = countryCode,
            countryName = parts[COUNTRY_NAME_INDEX].trim(),
            configBase64 = config,
        )
    }

    /** Highest-score server overall (automatic/fastest) or within one country. */
    fun selectServer(
        servers: List<VpnServer>,
        countryCode: String?,
    ): VpnServer? {
        val pool =
            if (countryCode.isNullOrBlank()) {
                servers
            } else {
                servers.filter { it.countryCode.equals(countryCode, ignoreCase = true) }
            }
        return pool.maxByOrNull { it.score }
    }

    /** Distinct countries as (code, name), sorted by display name. */
    fun countryOptions(servers: List<VpnServer>): List<Pair<String, String>> =
        servers
            .distinctBy { it.countryCode }
            .map { it.countryCode to it.countryName }
            .sortedBy { it.second }
}
