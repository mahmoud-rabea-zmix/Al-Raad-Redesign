package com.alraad.ui.settings

/** Values shown on the settings screen; toggles are reported back via callbacks. */
data class SettingsScreenState(
    val isArabic: Boolean,
    val versionName: String,
    val adBlockEnabled: Boolean = true,
    val javaScriptEnabled: Boolean = true,
    val userAgentMode: String = "mobile",
    val defaultPlaybackSpeed: Float = 1.0f,
    val subtitlesEnabled: Boolean = true,
    val preferredQuality: Int? = null,
    val vpnEnabled: Boolean = false,
    val vpnStatusText: String = "متوقف",
    val vpnCountryCode: String? = null,
    val vpnCountryName: String? = null,
    val vpnCountries: List<Pair<String, String>> = emptyList(),
)
