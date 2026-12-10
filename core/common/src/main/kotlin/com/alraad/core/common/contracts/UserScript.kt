package com.alraad.core.common.contracts

import java.util.UUID
import kotlinx.serialization.Serializable

/**
 * A user script: JavaScript the user wrote, run inside the websites they
 * choose — never inside our own app. Enabled scripts whose [match] fits the
 * page URL are injected on page start and run once the DOM exists, so a
 * dark-mode script really restyles the site and a per-site adblock script
 * really removes that site's ads.
 *
 * [topFrameOnly] keeps a script out of sub-frames. It stays off by default so
 * a script also reaches a player a site loads inside an iframe; turn it on for
 * a script that only makes sense on the page itself and misbehaves in an ad
 * frame.
 */
@Serializable
data class UserScript(
    val id: String,
    val name: String,
    val match: String = ALL_SITES,
    val code: String,
    val enabled: Boolean = true,
    val topFrameOnly: Boolean = false,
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
    /** Characters a regular expression reads as syntax, escaped when they are literal. */
    private const val REGEX_SPECIALS = "\\^$.|?+()[]{}"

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
            matchesEverything(p) -> true
            '*' !in p -> url.contains(p)
            else -> regexSource(p)?.let { Regex(it).containsMatchIn(url) } ?: true
        }
    }

    /**
     * The same glob as a regular expression source, or null when the pattern
     * matches everything. One matcher, so the frame a script runs in is
     * decided exactly like the page it was saved for.
     */
    fun regexSource(pattern: String): String? {
        val p = pattern.trim()
        if (matchesEverything(p)) return null
        val regex = StringBuilder("^")
        var i = 0
        while (i < p.length) {
            val c = p[i]
            if (c == '*') {
                if (i + 1 < p.length && p[i + 1] == '.') {
                    regex.append("(.*\\.)?")
                    i += 2
                } else {
                    regex.append(".*")
                    i += 1
                }
            } else {
                if (c in REGEX_SPECIALS) regex.append('\\')
                regex.append(c)
                i += 1
            }
        }
        regex.append("$")
        return regex.toString()
    }

    /**
     * The match rule as a JavaScript expression over `location.href`, for a
     * script that decides per frame whether it applies. Null-safe: a pattern
     * the runner cannot express matches everywhere rather than nowhere.
     */
    fun jsPredicate(pattern: String): String {
        val p = pattern.trim()
        return when {
            matchesEverything(p) -> "true"
            '*' !in p -> "location.href.indexOf(${jsQuote(p)})!==-1"
            else -> "new RegExp(${jsQuote(regexSource(p) ?: "")}).test(location.href)"
        }
    }

    private fun matchesEverything(pattern: String): Boolean = pattern.isEmpty() || pattern == "*" || pattern == UserScript.ALL_SITES

    /** A single-quoted JavaScript string literal for [value]. */
    private fun jsQuote(value: String): String =
        "'" +
            value
                .replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\r", "\\r")
                .replace("\n", "\\n") +
            "'"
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
     * The runner is deliberately tolerant, so a script the user pasted
     * from anywhere works without being rewritten: the code runs in an
     * async function (top-level await works), and the Tampermonkey
     * helpers scripts usually expect are provided — GM_addStyle for
     * CSS-based ad hiding, GM_xmlhttpRequest, GM_setValue and friends,
     * unsafeWindow. With a non-empty [token] (http(s) pages) the script
     * also gets a local `AlRaad` helper: `AlRaad.report(label, value)`
     * sends one result line back to the app (a blocked ad URL, an
     * extracted link), and the run itself is reported automatically.
     * Without a token the helper is a no-op and the script still runs.
     */
    fun wrap(
        script: UserScript,
        token: String,
        pageUrl: String,
    ): String {
        val id = jsString(script.id)
        val helper =
            if (token.isEmpty()) {
                "var AlRaad={report:function(){},error:function(){}};window.AlRaad=AlRaad;Object.freeze(AlRaad);"
            } else {
                val t = jsString(token)
                val page = jsString(pageUrl)
                "var AlRaad={" +
                    "report:function(l,v){try{AlRaadScript.report('$t','$id',String(l),String(v));}catch(e){}}," +
                    "error:function(m){try{AlRaadScript.error('$t','$id',String(m));}catch(e){}}" +
                    "};window.AlRaad=AlRaad;Object.freeze(AlRaad);" +
                    "try{AlRaadScript.ran('$t','$id','$page');}catch(e){}"
            }
        return "(function(){$helper${shims()}" + runBody(script) + "})();"
    }

    /**
     * The same wrapper for a document-start script: it runs in every frame of
     * the page, so it first decides from the frame's own URL whether it
     * belongs there ([UserScript.match], plus [UserScript.topFrameOnly]) and
     * asks the page bridge for the current run token at that moment instead
     * of carrying one from the top document. Reporting failures never stop
     * the script: without a token it still runs, it just reports nothing.
     */
    fun wrapAllFrames(script: UserScript): String {
        val id = jsString(script.id)
        val topOnlyGuard = if (script.topFrameOnly) "if(window.top!==window)return;" else ""
        val guard =
            "(function(){try{" + topOnlyGuard +
                "if(!(${UserScriptMatcher.jsPredicate(script.match)}))return;" +
                "}catch(e){return;}"
        val helper =
            "var __alraadToken='';" +
                "try{__alraadToken=(typeof AlRaadScript!=='undefined'&&AlRaadScript.token)" +
                "?String(AlRaadScript.token(location.href)||''):'';}catch(e){__alraadToken='';}" +
                "var AlRaad={" +
                "report:function(l,v){try{if(__alraadToken){" +
                "AlRaadScript.report(__alraadToken,'$id',String(l),String(v));}}catch(e){}}," +
                "error:function(m){try{if(__alraadToken){" +
                "AlRaadScript.error(__alraadToken,'$id',String(m));}}catch(e){}}" +
                "};window.AlRaad=AlRaad;Object.freeze(AlRaad);" +
                "try{if(__alraadToken)AlRaadScript.ran(__alraadToken,'$id',location.href);}catch(e){}"
        return guard + helper + shims() + runBody(script) + "})();"
    }

    /** The part that runs the user's code once, after the DOM is there. */
    private fun runBody(script: UserScript): String =
        "async function __alraadUserScript(){try{\n${normalize(script.code)}\n}" +
            "catch(err){try{AlRaad.error(err&&err.message||err);}catch(e){}}}" +
            "function __alraadRun(){__alraadUserScript()" +
            ".catch(function(err){try{AlRaad.error(err&&err.message||err);}catch(e){}});}" +
            "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',__alraadRun);}" +
            "else{__alraadRun();}"

    /**
     * Tampermonkey-style helpers, so scripts written for script
     * managers work here unchanged. GM_addStyle is the one adblock
     * scripts rely on most: it injects CSS that hides the ads.
     */
    private fun shims(): String =
        "var GM_addStyle=function(css){try{var s=document.createElement('style');" +
            "s.textContent=css;(document.head||document.documentElement).appendChild(s);}catch(e){}};" +
            "var GM_log=function(){try{console.log.apply(console,arguments);}catch(e){}};" +
            "var GM_openInTab=function(url){try{window.open(url,'_blank');}catch(e){}};" +
            "var GM_setValue=function(k,v){try{localStorage.setItem('__alraad_gm_'+String(k),String(v));}catch(e){}};" +
            "var GM_getValue=function(k,d){try{var v=localStorage.getItem('__alraad_gm_'+String(k));" +
            "return v===null?(d===undefined?null:d):v;}catch(e){return d===undefined?null:d;}};" +
            "var GM_deleteValue=function(k){try{localStorage.removeItem('__alraad_gm_'+String(k));}catch(e){}};" +
            "var GM_listValues=function(){try{var out=[];for(var i=0;i<localStorage.length;i++){" +
            "var k=localStorage.key(i);if(k&&k.indexOf('__alraad_gm_')===0){out.push(k.slice(12));}}" +
            "return out;}catch(e){return[];}};" +
            "var GM_xmlhttpRequest=function(d){try{fetch(d.url,{method:d.method||'GET'," +
            "headers:d.headers||{},body:d.data}).then(function(r){return r.text().then(function(t){" +
            "(d.onload||function(){}).call(d,{status:r.status,responseText:t,responseHeaders:''});});})" +
            ".catch(function(e){(d.onerror||function(){}).call(d,{status:0,error:String(e)});});}" +
            "catch(e){(d.onerror||function(){}).call(d,{status:0,error:String(e)});}};" +
            "var unsafeWindow=window;" +
            "var GM={addStyle:GM_addStyle,xmlHttpRequest:GM_xmlhttpRequest,log:GM_log," +
            "openInTab:GM_openInTab,setValue:GM_setValue,getValue:GM_getValue,deleteValue:GM_deleteValue," +
            "listValues:GM_listValues,info:{script:{name:'userscript',version:'1.0'},scriptHandler:'AlRaad'}};" +
            "var GM_info=GM.info;" +
            "window.GM_addStyle=GM_addStyle;window.GM_xmlhttpRequest=GM_xmlhttpRequest;" +
            "window.GM=GM;window.unsafeWindow=unsafeWindow;window.GM_info=GM_info;"

    private fun jsString(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")
}
