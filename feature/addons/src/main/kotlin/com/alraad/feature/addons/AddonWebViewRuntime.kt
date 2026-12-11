package com.alraad.feature.addons

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.alraad.core.addon.AddonChallengeSolver
import com.alraad.core.addon.AddonFunction
import com.alraad.core.addon.AddonHttp
import com.alraad.core.addon.AddonHttpResponse
import com.alraad.core.addon.AddonInstaller
import com.alraad.core.addon.AddonJson
import com.alraad.core.addon.AddonKeyValueStore
import com.alraad.core.addon.AddonManifestParser
import com.alraad.core.addon.AddonManifestResult
import com.alraad.core.addon.AddonPermissions
import com.alraad.core.addon.AddonRunResult
import com.alraad.core.addon.AddonRuntime
import com.alraad.core.addon.AddonSetting
import com.alraad.core.addon.InstalledAddon
import com.alraad.core.addon.ScopedAddonStorage
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs an add-on's JavaScript in a hidden WebView, off the user's screen.
 *
 * The page holds nothing but the add-on and a small bridge: `http` (which the app performs after
 * checking the add-on's declared hosts), its own storage, `log`, and the result callback. The
 * add-on cannot see the user's pages, tabs or the browser's own bridge, and it never runs inside
 * a page the user is browsing.
 */
@Singleton
class AddonWebViewRuntime
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val http: AddonHttp,
        private val installer: AddonInstaller,
        private val storage: AddonKeyValueStore,
        private val challengeSolver: AddonChallengeSolver,
    ) : AddonRuntime {
        override suspend fun run(
            addon: InstalledAddon,
            function: AddonFunction,
            argument: String,
        ): AddonRunResult {
            val code = withContext(Dispatchers.IO) { installer.read(addon.id) }
            if (code == null) return AddonRunResult.Failure("ملف الإضافة مش موجود على الجهاز")
            return withContext(Dispatchers.Main) { execute(addon, code, function, argument) }
        }

        @SuppressLint("SetJavaScriptEnabled")
        private suspend fun execute(
            addon: InstalledAddon,
            code: String,
            function: AddonFunction,
            argument: String,
        ): AddonRunResult {
            val done = CompletableDeferred<String?>()
            val bridge =
                AddonBridge(
                    permissions = AddonPermissions.of(addon.hosts, userHosts(addon, code)),
                    storage = ScopedAddonStorage(storage, addon.id),
                    http = http,
                    done = done,
                    challengeSolver = challengeSolver,
                )
            val webView = WebView(context)
            return try {
                configure(webView)
                webView.addJavascriptInterface(bridge, BRIDGE_NAME)
                webView.loadDataWithBaseURL(BASE_URL, page(code, function, argument), "text/html", "utf-8", null)
                result(withTimeoutOrNull(RUN_TIMEOUT_MS) { done.await() }, bridge.logs.toList(), function)
            } finally {
                webView.destroy()
            }
        }

        @SuppressLint("SetJavaScriptEnabled")
        private fun configure(webView: WebView) {
            webView.settings.javaScriptEnabled = true
            webView.settings.allowFileAccess = false
            webView.settings.allowContentAccess = false
            webView.settings.javaScriptCanOpenWindowsAutomatically = false
            webView.settings.domStorageEnabled = false
        }

        /**
         * The hosts of the links the user typed on this add-on's settings screen. A playlist or a
         * server he entered himself is a host he chose; anything else still has to be declared.
         */
        private fun userHosts(
            addon: InstalledAddon,
            code: String,
        ): List<String> {
            val manifest = (AddonManifestParser.parse(code) as? AddonManifestResult.Valid)?.manifest ?: return emptyList()
            val scoped = ScopedAddonStorage(storage, addon.id)
            return manifest.settings
                .filter { setting -> setting.type.equals(AddonSetting.TYPE_URL, ignoreCase = true) }
                .mapNotNull { setting -> scoped.get(setting.key) }
        }

        private fun result(
            json: String?,
            logs: List<String>,
            function: AddonFunction,
        ): AddonRunResult {
            val failure = json?.let { AddonJson.errorMessage(it) }
            return when {
                // A function the file does not define is not a failure: the add-on simply has no
                // home rows or no detail page, and the screen leaves that part out.
                json != null && AddonJson.isMissingFunction(json) -> AddonRunResult.Missing(function)
                json == null || failure != null ->
                    AddonRunResult.Failure(withLogs(failure ?: "الإضافة مجاوبتش في الوقت المسموح", logs))
                // Only a search answers with the flat item list; everything else keeps its own shape.
                function == AddonFunction.SEARCH ->
                    AddonJson.parseItems(json)?.let { AddonRunResult.Items(it) } ?: AddonRunResult.Payload(json)
                else -> AddonRunResult.Payload(json)
            }
        }

        private fun withLogs(
            message: String,
            logs: List<String>,
        ): String = if (logs.isEmpty()) message else message + "\n" + logs.takeLast(LOG_LINES).joinToString("\n")

        private fun page(
            code: String,
            function: AddonFunction,
            argument: String,
        ): String {
            val name = functionName(function)
            return buildString {
                append("<!doctype html><html><head><meta charset=\"utf-8\"></head><body>")
                append("<script>").append(SHIM).append("</script>")
                append("<script>").append(code).append("</script>")
                append("<script>").append(runner(name, argument)).append("</script>")
                append("</body></html>")
            }
        }

        private fun runner(
            name: String,
            argument: String,
        ): String {
            val quoted = AddonJson.quoted(argument)
            val missing = AddonJson.quoted("الإضافة مش عارفة الدالة $name")
            return "(function(){try{var f=$name;var a=$quoted;" +
                "if(typeof f!=='function'){__alraadDone({missing:true,error:$missing});return;}" +
                "Promise.resolve().then(function(){return f(a);}).then(function(r){__alraadDone(r);})" +
                ".catch(function(e){__alraadDone({error:String(e&&e.message||e)});});}" +
                "catch(e){__alraadDone({error:String(e&&e.message||e)});}})();"
        }

        private fun functionName(function: AddonFunction): String =
            when (function) {
                AddonFunction.SEARCH -> "search"
                AddonFunction.HOME -> "home"
                AddonFunction.DETAIL -> "detail"
                AddonFunction.STREAMS -> "streams"
            }

        private companion object {
            const val BRIDGE_NAME: String = "AlRaadAddonBridge"
            const val BASE_URL: String = "https://addon.local/"

            // A run that has to clear a site's challenge once needs the room for it; the answer is
            // still capped, and the solve itself is capped below this.
            const val RUN_TIMEOUT_MS: Long = 90_000L
            const val LOG_LINES: Int = 5

            val SHIM: String =
                """
                (function(){
                  var B = window.AlRaadAddonBridge;
                  function parse(s){ try { return JSON.parse(s); } catch (e) { return {error: String(e)}; } }
                  function body(r){ if (r && r.error) { throw new Error(r.error); } return (r && r.body) || ''; }
                  var api = {
                    version: '1.1',
                    log: function(){
                      var parts = [];
                      for (var i = 0; i < arguments.length; i++) { parts.push(String(arguments[i])); }
                      try { B.log(parts.join(' ')); } catch (e) {}
                    },
                    storage: {
                      get: function(key, fallback){
                        var v = B.storageGet(String(key));
                        return (v === null || v === undefined) ? (fallback === undefined ? null : fallback) : v;
                      },
                      set: function(key, value){ B.storageSet(String(key), String(value)); },
                      remove: function(key){ B.storageRemove(String(key)); }
                    },
                    http: {
                      get: function(url, headers){ return body(parse(B.httpGet(String(url), JSON.stringify(headers || {})))); },
                      post: function(url, data, headers){ return body(parse(B.httpPost(String(url), String(data || ''), JSON.stringify(headers || {})))); },
                      json: function(url, headers){ return JSON.parse(api.http.get(url, headers)); }
                    }
                  };
                  window.AlRaadAddon = api;
                  window.__alraadDone = function(value){
                    try { B.done(JSON.stringify(value)); } catch (e) { B.done(JSON.stringify({error: String(e)})); }
                  };
                })();
                """.trimIndent()
        }
    }

/** The JavaScript side of one run: every call here is scoped to this add-on only. */
@Suppress("TooManyFunctions")
private class AddonBridge(
    private val permissions: AddonPermissions,
    private val storage: ScopedAddonStorage,
    private val http: AddonHttp,
    private val done: CompletableDeferred<String?>,
    private val challengeSolver: AddonChallengeSolver,
) {
    private val lines = mutableListOf<String>()

    val logs: List<String>
        get() = synchronized(lines) { lines.toList() }

    @JavascriptInterface
    fun log(line: String) {
        synchronized(lines) {
            lines.add(line)
            if (lines.size > MAX_LOGS) lines.removeAt(0)
        }
    }

    @JavascriptInterface
    fun storageGet(key: String): String? = storage.get(key)

    @JavascriptInterface
    fun storageSet(
        key: String,
        value: String,
    ) {
        storage.set(key, value)
    }

    @JavascriptInterface
    fun storageRemove(key: String) {
        storage.remove(key)
    }

    @JavascriptInterface
    fun httpGet(
        url: String,
        headersJson: String,
    ): String {
        if (!permissions.allows(url)) return errorJson("الطلب مرفوض: $url مش من المواقع اللي الإضافة أعلنتها")
        val headers = AddonJson.parseHeaders(headersJson)
        val first = fetch(url, headers)
        return if (first == null) errorJson("فشل الطلب") else answer(url, headers, first)
    }

    @JavascriptInterface
    fun httpPost(
        url: String,
        body: String,
        headersJson: String,
    ): String {
        if (!permissions.allows(url)) return errorJson("الطلب مرفوض: $url مش من المواقع اللي الإضافة أعلنتها")
        val headers = AddonJson.parseHeaders(headersJson)
        val first = runCatching { runBlocking { http.post(url, body, headers) } }.getOrNull()
        return if (first == null) errorJson("فشل الطلب") else answer(url, headers, first, body)
    }

    private fun answer(
        url: String,
        headers: Map<String, String>,
        first: AddonHttpResponse,
        body: String? = null,
    ): String {
        // A challenge page is the site asking for a browser, not an answer. It is cleared once in a
        // hidden WebView, which leaves its cookie in the shared jar, and the request is tried again.
        val response =
            if (first.challenged) {
                val cleared = runCatching { runBlocking { challengeSolver.solve(url) } }.getOrDefault(false)
                if (cleared) fetch(url, headers, body) ?: first else first
            } else {
                first
            }
        return when {
            response.ok -> bodyJson(response.text())
            response.challenged -> errorJson("الموقع رفض الطلب بتحدي متصفح، والتحدي مش انحل")
            else -> errorJson("الموقع رجّع ${response.status}")
        }
    }

    private fun fetch(
        url: String,
        headers: Map<String, String>,
        body: String? = null,
    ): AddonHttpResponse? =
        runCatching {
            runBlocking { if (body == null) http.get(url, headers) else http.post(url, body, headers) }
        }.getOrNull()

    @JavascriptInterface
    fun done(json: String?) {
        done.complete(json)
    }

    private fun bodyJson(text: String): String = "{\"body\":" + AddonJson.quoted(text) + "}"

    private fun errorJson(message: String): String = "{\"error\":" + AddonJson.quoted(message) + "}"

    private companion object {
        const val MAX_LOGS: Int = 20
    }
}
