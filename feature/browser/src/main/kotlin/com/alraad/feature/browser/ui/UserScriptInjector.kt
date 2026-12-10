package com.alraad.feature.browser.ui

import android.annotation.SuppressLint
import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptRunner

/**
 * Delivers user scripts to every frame of a WebView — the main document and
 * its sub-frames, cross-origin included — through the platform
 * document-start API, and leaves the main-document injection path to the
 * caller when this device's WebView is too old for that API.
 *
 * Each script carries its own match rule and runs in a frame only when the
 * rule fits that frame's URL, so a script reaches a player a site loads
 * inside an iframe without also running in unrelated frames.
 */
class UserScriptInjector {
    private val handlers = mutableMapOf<WebView, List<ScriptHandler>>()
    private val signatures = mutableMapOf<WebView, String>()

    /** True when this device's WebView can run a script in every frame. */
    val supportsAllFrames: Boolean
        get() =
            runCatching {
                WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
            }.getOrDefault(false)

    /**
     * Registers [scripts] for [webView] in every frame, replacing whatever was
     * registered before so no script runs twice. A repeat call with the same
     * scripts does nothing: [webView] keeps the handlers it already has.
     */
    fun sync(
        webView: WebView,
        scripts: List<UserScript>,
        javaScriptEnabled: Boolean,
    ) {
        val signature = signatureOf(scripts, javaScriptEnabled)
        if (signatures[webView] == signature) return
        clear(webView)
        signatures[webView] = signature
        if (!javaScriptEnabled || !supportsAllFrames) return
        val registered =
            scripts
                .filter { it.enabled && UserScriptRunner.validate(it.code) == null }
                .mapNotNull { script ->
                    runCatching {
                        addDocumentStart(webView, UserScriptRunner.wrapAllFrames(script))
                    }.getOrNull()
                }
        if (registered.isNotEmpty()) handlers[webView] = registered
    }

    /** Drops every document-start script this injector registered for [webView]. */
    fun clear(webView: WebView) {
        signatures.remove(webView)
        val existing = handlers.remove(webView) ?: return
        existing.forEach { handler ->
            runCatching { handler.remove() }
        }
    }

    // The feature check in supportsAllFrames gates every call to this.
    @SuppressLint("RequiresFeature")
    private fun addDocumentStart(
        webView: WebView,
        code: String,
    ): ScriptHandler = WebViewCompat.addDocumentStartJavaScript(webView, code, setOf(ANY_ORIGIN))

    /** What the registered scripts are, so an unchanged list is not re-registered. */
    private fun signatureOf(
        scripts: List<UserScript>,
        javaScriptEnabled: Boolean,
    ): String {
        if (!javaScriptEnabled) return DISABLED
        return scripts
            .filter { it.enabled }
            .joinToString(SEPARATOR) { "${it.id}$SEPARATOR${it.match}$SEPARATOR${it.topFrameOnly}$SEPARATOR${it.code}" }
    }

    private companion object {
        /** Document-start scripts may run in any frame, whatever its origin. */
        const val ANY_ORIGIN = "*"

        const val DISABLED = "disabled"

        const val SEPARATOR = "\u0000"
    }
}
