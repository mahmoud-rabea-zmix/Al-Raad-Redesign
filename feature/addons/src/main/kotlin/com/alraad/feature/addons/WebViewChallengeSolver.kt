package com.alraad.feature.addons

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import com.alraad.core.addon.AddonChallengeSolver
import com.alraad.core.addon.AddonHttp
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/**
 * Clears a site's browser challenge once, in a hidden WebView, and leaves the cookie it earns in the
 * shared jar. It is the only part of the add-on path that runs a page: no page is shown, nothing is
 * clicked, and the WebView is thrown away as soon as the page settles.
 *
 * The WebView uses the same user agent the add-on's own requests use, because a challenge is bound
 * to the user agent that passed it; a cookie earned by a different one would be refused.
 */
@Singleton
class WebViewChallengeSolver
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : AddonChallengeSolver {
        override suspend fun solve(
            url: String,
            timeoutMs: Long,
        ): Boolean =
            withContext(Dispatchers.Main) {
                val view = WebView(context)
                try {
                    configure(view)
                    view.loadUrl(url)
                    awaitCleared(view, url, timeoutMs)
                } finally {
                    runCatching { view.stopLoading() }
                    runCatching { view.destroy() }
                }
            }

        @SuppressLint("SetJavaScriptEnabled")
        private fun configure(view: WebView) {
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.settings.databaseEnabled = true
            view.settings.userAgentString = AddonHttp.USER_AGENT
            view.settings.javaScriptCanOpenWindowsAutomatically = false
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        }

        private suspend fun awaitCleared(
            view: WebView,
            url: String,
            timeoutMs: Long,
        ): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                delay(POLL_MS)
                if (settled(view, url)) return true
            }
            return settled(view, url)
        }

        private suspend fun settled(
            view: WebView,
            url: String,
        ): Boolean {
            val challenge = evaluate(view, CHALLENGE_CHECK) == "true"
            val length = evaluate(view, BODY_LENGTH)?.toIntOrNull() ?: 0
            // A clearance cookie is the site saying the challenge is behind us.
            val cookies = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()
            return !challenge && length >= MIN_BODY_LENGTH && cookies.contains(CLEARANCE)
        }

        private suspend fun evaluate(
            view: WebView,
            script: String,
        ): String? =
            suspendCancellableCoroutine { continuation ->
                runCatching {
                    view.evaluateJavascript(script) { value -> if (continuation.isActive) continuation.resume(value) }
                }.onFailure { if (continuation.isActive) continuation.resume(null) }
            }

        private companion object {
            const val POLL_MS: Long = 1_000L
            const val MIN_BODY_LENGTH: Int = 200
            const val CLEARANCE: String = "cf_clearance"

            val CHALLENGE_CHECK: String =
                listOf(
                    "(function(){",
                    "var t=(document.title||'').toLowerCase();",
                    "var b=(document.body?document.body.innerText:'').toLowerCase();",
                    "var marks=['just a moment','attention required','checking your browser','verify you are human'];",
                    "for(var i=0;i<marks.length;i++){if(t.indexOf(marks[i])>=0||b.indexOf(marks[i])>=0)return 'true';}",
                    "return document.querySelector('#challenge-form, #cf-challenge-running')?'true':'false';",
                    "})()",
                ).joinToString("")

            const val BODY_LENGTH: String = "document.body?document.body.innerText.length:0"
        }
    }
