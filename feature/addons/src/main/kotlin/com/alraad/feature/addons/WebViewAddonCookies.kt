package com.alraad.feature.addons

import android.webkit.CookieManager
import com.alraad.core.addon.AddonCookie
import com.alraad.core.addon.AddonCookieJar
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The cookie jar add-ons share with the app's browser.
 *
 * It is the browser's own store, so a site the user signed into or passed a challenge in while
 * browsing already has its cookie here, and a cookie an add-on earns is there for the browser too.
 * The store keeps itself on disk, which is why a challenge passed once is not passed again after a
 * restart.
 */
@Singleton
class WebViewAddonCookies
    @Inject
    constructor() : AddonCookieJar {
        override fun cookiesFor(url: String): List<AddonCookie> =
            runCatching { CookieManager.getInstance().getCookie(url) }
                .getOrNull()
                ?.split(';')
                ?.mapNotNull { part -> cookieOf(part) }
                .orEmpty()

        override fun store(
            url: String,
            setCookie: List<String>,
        ) {
            if (setCookie.isEmpty()) return
            val manager = CookieManager.getInstance()
            runCatching {
                manager.setAcceptCookie(true)
                setCookie.forEach { value -> manager.setCookie(url, value) }
                // The store is written to disk on flush; without it a challenge cookie would be
                // lost on the next launch.
                manager.flush()
            }
        }

        private fun cookieOf(part: String): AddonCookie? {
            val trimmed = part.trim()
            val name = trimmed.substringBefore('=', "").trim()
            val value = trimmed.substringAfter('=', "").trim()
            return if (name.isEmpty()) null else AddonCookie(name = name, value = value)
        }
    }
