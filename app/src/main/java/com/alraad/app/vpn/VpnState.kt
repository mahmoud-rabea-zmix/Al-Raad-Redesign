package com.alraad.app.vpn

import android.content.Intent

/** Tunnel state shown in Settings. */
enum class VpnStatus {
    OFF,
    CONNECTING,
    CONNECTED,
    ERROR,
}

/** Engine state from [VpnController]: one emission carries status and error together. */
data class VpnEngineState(
    val status: VpnStatus = VpnStatus.OFF,
    val errorMessage: String? = null,
)

/** Everything the Settings VPN section renders. */
data class VpnUiState(
    val status: VpnStatus = VpnStatus.OFF,
    val statusText: String = "متوقف",
    val countryCode: String? = null,
    val countryName: String? = null,
    val serverHost: String? = null,
    val countries: List<Pair<String, String>> = emptyList(),
    val serversLoading: Boolean = false,
    val permissionIntent: Intent? = null,
) {
    val enabled: Boolean
        get() = status != VpnStatus.OFF
}
