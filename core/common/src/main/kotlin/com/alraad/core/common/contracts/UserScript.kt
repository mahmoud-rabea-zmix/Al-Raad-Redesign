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
        if (p.isEmpty() || p == "*" || p == UserScript.ALL_SITES) return true
        if ('*' !in p) return url.contains(p)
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
                regex.append(Regex.escape(c.toString()))
                i += 1
            }
        }
        regex.append("$")
        return Regex(regex.toString()).containsMatchIn(url)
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
        // Tampermonkey-style helpers, so scripts written for script
        // managers work here unchanged. GM_addStyle is the one adblock
        // scripts rely on most: it injects CSS that hides the ads.
        val shims =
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
        return "(function(){$helper$shims" +
            "async function __alraadUserScript(){try{\n${normalize(script.code)}\n}" +
            "catch(err){try{AlRaad.error(err&&err.message||err);}catch(e){}}}" +
            "function __alraadRun(){__alraadUserScript()" +
            ".catch(function(err){try{AlRaad.error(err&&err.message||err);}catch(e){}});}" +
            "if(document.readyState==='loading'){document.addEventListener('DOMContentLoaded',__alraadRun);}" +
            "else{__alraadRun();}})();"
    }

    private fun jsString(value: String): String = value.replace("\\", "\\\\").replace("'", "\\'")
}
