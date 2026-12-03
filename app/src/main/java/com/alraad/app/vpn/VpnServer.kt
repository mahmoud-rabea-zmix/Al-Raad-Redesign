package com.alraad.app.vpn

import android.util.Base64

/**
 * One free server from the VPN Gate public list (https://www.vpngate.net/api/iphone/).
 * The OpenVPN config is kept base64-encoded exactly as the list publishes it.
 */
data class VpnServer(
    val hostName: String,
    val ip: String,
    val score: Long,
    val countryCode: String,
    val countryName: String,
    val configBase64: String,
) {
    /** Decodes the embedded .ovpn text, or null when the payload is not valid base64. */
    fun decodedConfig(): String? =
        runCatching {
            String(Base64.decode(configBase64, Base64.DEFAULT), Charsets.UTF_8)
        }.getOrNull()
}
