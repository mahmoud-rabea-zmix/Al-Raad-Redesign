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
import kotlinx.coroutines.withTimeoutOrNull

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
                    // A page that never answers a script call must not hold the whole run hostage.
                    withTimeoutOrNull(timeoutMs + GRACE_MS) { awaitCleared(view, timeoutMs) } ?: false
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
            timeoutMs: Long,
        ): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                delay(POLL_MS)
                if (settled(view)) return true
            }
            return settled(view)
        }

        /**
         * Settled means the page in front of us is the site's own page: no challenge markers, and
         * enough text to be content. That works for any interstitial, not only Cloudflare's.
         */
        private suspend fun settled(view: WebView): Boolean {
            val challenge = evaluate(view, CHALLENGE_CHECK) == "true"
            val length = evaluate(view, BODY_LENGTH)?.toIntOrNull() ?: 0
            return !challenge && length >= MIN_BODY_LENGTH
        }

        private suspend fun evaluate(
            view: WebView,
            script: String,
        ): String? =
            // The callback is not guaranteed: a page mid-navigation can swallow it, and waiting on
            // it forever is what turned a slow challenge into a stuck add-on run.
            withTimeoutOrNull(EVALUATE_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    runCatching {
                        view.evaluateJavascript(script) { value -> if (continuation.isActive) continuation.resume(value) }
                    }.onFailure { if (continuation.isActive) continuation.resume(null) }
                }
            }

        private companion object {
            const val POLL_MS: Long = 1_000L
            const val EVALUATE_TIMEOUT_MS: Long = 2_000L
            const val GRACE_MS: Long = 5_000L
            const val MIN_BODY_LENGTH: Int = 200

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
