package com.alraad.app.navigation

import android.net.Uri

/** The add-on item page's two path arguments. */
internal const val ADDON_ID_ARG = "addonId"
internal const val ADDON_ITEM_ARG = "url"

/** Top-level destinations. Real screens land in #7 (browser), #8 (player), #9 (library/settings). */
object Routes {
    const val HOME = "home"
    const val BROWSER = "browser"
    const val LIBRARY = "library"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val HISTORY = "history"
    const val BOOKMARKS = "bookmarks"
    const val DIAGNOSTICS = "diagnostics"
    const val USER_SCRIPTS = "user_scripts"
    const val NETWORK = "network"
    const val ADDONS = "addons"
    const val SEARCH = "search"

    /** One add-on item: which add-on answered, and the url it gave for the item. */
    const val ADDON_DETAIL = "addon_detail/{$ADDON_ID_ARG}/{$ADDON_ITEM_ARG}"

    fun addonDetail(
        addonId: String,
        url: String,
    ): String = "addon_detail/${Uri.encode(addonId)}/${Uri.encode(url)}"

    /** One add-on's own settings screen. */
    const val ADDON_SETTINGS = "addon_settings/{$ADDON_ID_ARG}"

    fun addonSettings(addonId: String): String = "addon_settings/${Uri.encode(addonId)}"
}
