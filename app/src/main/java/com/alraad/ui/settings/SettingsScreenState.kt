package com.alraad.ui.settings

/** Values shown on the settings screen; toggles are reported back via callbacks. */
data class SettingsScreenState(
    val isArabic: Boolean,
    val versionName: String,
    val adBlockEnabled: Boolean = true,
    val javaScriptEnabled: Boolean = true,
)
