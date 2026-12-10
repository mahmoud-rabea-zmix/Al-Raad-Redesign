package com.alraad.core.common.contracts

import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * A user script: JavaScript the user wrote, run inside the websites they
 * choose — never inside our own app. Enabled scripts whose [match] fits the
 * page URL are injected on page start and run once the DOM exists, so a
 * dark-mode script really restyles the site and a per-site adblock script
 * really removes that site's ads.
 */
@Serializable
data class UserScript(
    val id: String,
    val name: String,
    val match: String = ALL_SITES,
    val code: String,
    val enabled: Boolean = true,
) {
    companion object {
        /** Matches every page. */
        const val ALL_SITES = "*://*/*"

        fun new(
            name: String = "",
            match: String = ALL_SITES,
            code: String = "",
        ): UserScript = UserScript(id = UUID.randomUUID().toString(), name = name, match = match, code = code)
    }
}

/** Glob matching for a script's [UserScript.match] pattern against a page URL. */
object UserScriptMatcher {
    /**
     * A blank pattern or a single star matches every page. A pattern
     * with a star matches as a glob (host plus path, stars for the
     * variable parts); a pattern without one matches when the URL
     * contains it. A star before a dot also matches the bare domain,
     * so the usual site pattern covers the site and its subdomains.
     */
    fun matches(
        pattern: String,
        url: String,
    ): Boolean {
        val p = pattern.trim()
        return when {
            p.isEmpty() || p == "*" || p == UserScript.ALL_SITES -> true
            '*' !in p -> url.contains(p)
            else -> Regex(globRegex(p)).containsMatchIn(url)
        }
    }

    /** The glob for [pattern] as a regex: a star before a dot also allows the bare domain. */
    private fun globRegex(pattern: String): String {
        val regex = StringBuilder("^")
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (c == '*') {
                if (i + 1 < pattern.length && pattern[i + 1] == '.') {
                    regex.append("(.*\\.)?")
                    i += 2
                } else {
                    regex.append(".*")
                    i += 1
                }
            } else {
                regex.append(Regex.escape(c.toString()))
                i += 1
            }
        }
        regex.append("$")
        return regex.toString()
    }
}

/** Builds the code that is actually injected into the page for a user script. */
object UserScriptRunner {
    /** Enabled scripts whose pattern fits this page, in saved order. */
    fun matching(
        scripts: List<UserScript>,
        url: String,
    ): List<UserScript> = scripts.filter { it.enabled && UserScriptMatcher.matches(it.match, url) }

    /**
     * Accepts a script in whatever shape it arrives: a Tampermonkey-style
     * script with a metadata block, code pasted as HTML with script tags,
     * code using top-level await. The metadata block and the tags are
     * stripped, so only the JavaScript itself is injected.
     */
    fun normalize(code: String): String {
        var c = code
        c = Regex("(?s)// ==UserScript==.*?// ==/UserScript==\\n?").replace(c, "")
        c = c.replace(Regex("(?i)<script[^>]*>"), "")
        c = c.replace(Regex("(?i)</script>"), "")
        return c
    }

    /**
     * Returns an Arabic reason this code cannot run as a classic page
     * script, or null when it can. Only module syntax is rejected:
     * import and export need a module context the page cannot give a
     * pasted script. Dynamic import() is a normal call and is allowed.
     */
    fun validate(code: String): String? {
        val c = normalize(code)
        return when {
            Regex("(?m)^\\s*import[\\s{*'\"/]").containsMatchIn(c) -> "السكربت فيه import — مش مدعوم في صفحة الموقع"
            Regex("(?m)^\\s*export[\\s{]").containsMatchIn(c) -> "السكربت فيه export — مش مدعوم في صفحة الموقع"
            else -> null
        }
    }

    /**
     * Wraps user code so it runs once the DOM exists: immediately when the
     * page is already parsed, otherwise on DOMContentLoaded. A throwing
     * script must never break the page or the other scripts, so errors are
     * swallowed — but first reported, so the user sees the script failed.
     *
     * The runner stays deliberately tolerant, so a script the user pasted
     * from anywhere works without being rewritten: the code runs in an
     * async function (top-level await works), and the Tampermonkey helpers
     * scripts usually expect are provided (GM_addStyle, GM_xmlhttpRequest,
     * GM_setValue and friends, unsafeWindow).
     *
     * Every script gets its own [UserScriptApiScript] handle as a local
     * `AlRaad`, and `window.AlRaad` answers with the handle of the script
     * whose code is running at that moment, so one script's results can
     * never be filed under another script. [token] identifies this script to
     * the app; an empty token (non-http pages) leaves the handle working but
     * reporting nowhere.
     */
    fun wrap(
        script: UserScript,
        token: String,
        pageUrl: String,
    ): String {
        val tok = jsString(token)
        val name = jsString(script.name)
        val page = jsString(pageUrl)
        val id = jsString(if (token.isBlank()) "anon-${script.id}" else token)
        return "(function(){" + UserScriptApiScript.CORE +
            "var __tok='$tok',__name='$name',__page='$page',__id='$id';" +
            "var __core=window.__alraadCore;" +
            "var __api=__core.handle(__tok,__name,__page);" +
            "__core.register(__id,__api);" +
            "var AlRaad=__api;" +
            "Object.freeze(__api);" +
            UserScriptApiScript.SHIMS +
            "async function __alraadUserScript(){try{\n${normalize(script.code)}\n}" +
            "catch(err){try{AlRaad.error(err&&err.message||err);}catch(e){}}}" +
            "function __alraadRun(){__core.run(__id,function(){__alraadUserScript()" +
            ".catch(function(err){try{AlRaad.error(err&&err.message||err);}catch(e){}});});}" +
            "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',__alraadRun);}" +
            "else{__alraadRun();}})();"
    }

    private fun jsString(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", "\\n")
            .replace("\r", "")
}
