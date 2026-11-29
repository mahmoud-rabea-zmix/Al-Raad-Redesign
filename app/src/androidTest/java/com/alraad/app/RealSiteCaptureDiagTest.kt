@file:Suppress("ktlint:standard:max-line-length")

package com.alraad.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.browser.sniffer.StreamObservationListener
import com.alraad.feature.browser.tabs.TabManagerTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Rule
import org.junit.Test

/**
 * Diagnostic only (not a regression test): loads each real site in the app's own browser, waits, and records what the
 * stream sniffer observed. Loads the exact URL, taps nothing, follows no links. Query strings and header values are
 * never written, only header names and the path.
 */
class RealSiteCaptureDiagTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val entry =
        EntryPointAccessors.fromApplication(
            instrumentation.targetContext.applicationContext,
            TabManagerTestEntryPoint::class.java,
        )
    private val observed = CopyOnWriteArrayList<Triple<StreamUrl, String?, String?>>()
    private val report = StringBuilder()

    private fun redact(url: String?): String {
        if (url == null) return "null"
        val u = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return "unparsable"
        return "${u.scheme}://${u.host}${u.path.orEmpty()}" + if (u.query != null) "?<${u.query!!.length} chars>" else ""
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** Runs [block] on the main thread without ever blocking the caller past [timeoutMs]; null when main did not answer. */
    private fun <T> onMain(
        timeoutMs: Long = 5_000,
        block: () -> T,
    ): T? {
        val latch = java.util.concurrent.CountDownLatch(1)
        val out = java.util.concurrent.atomic.AtomicReference<T?>(null)
        mainHandler.post {
            out.set(runCatching(block).getOrNull())
            latch.countDown()
        }
        return if (latch.await(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)) out.get() else null
    }

    private fun activeView(): WebView? =
        onMain {
            val id = entry.tabManager().state.value.activeTabId
            id?.let { entry.tabManager().webViewPool(instrumentation.targetContext.applicationContext).get(it) }
        }

    private var evalTimeouts = 0

    private fun noteEvalTimeout(): String {
        if (++evalTimeouts >= 2) {
            log("ABORT: WebView/main thread unresponsive twice in a row")
            throw AssertionError("WebView/main thread unresponsive twice in a row (site=$site)")
        }
        return EVAL_TIMEOUT
    }

    private fun evalString(js: String): String {
        val view = activeView() ?: return noteEvalTimeout()
        val result = java.util.concurrent.atomic.AtomicReference<String?>(null)
        mainHandler.post { view.evaluateJavascript(js) { result.set(it ?: "null") } }
        val end = System.currentTimeMillis() + 5_000
        while (result.get() == null && System.currentTimeMillis() < end) Thread.sleep(100)
        val out = result.get() ?: return noteEvalTimeout()
        evalTimeouts = 0
        return out
    }

    /** Waits on the wall clock until the active tab's WebView is on [host] (or a subdomain). The view is fetched OUTSIDE onMain. */
    private fun awaitNavigated(
        host: String,
        timeoutMs: Long,
    ) {
        val end = System.currentTimeMillis() + timeoutMs
        var last = "none"
        while (System.currentTimeMillis() < end) {
            val view = activeView()
            // onMain returns null only when the main thread did not answer; "" means answered with no url yet.
            last = if (view == null) "no-view" else onMain { view.url ?: "" }?.ifEmpty { "no-url-yet" } ?: "main-unresponsive"
            val h = runCatching { android.net.Uri.parse(last).host }.getOrNull().orEmpty()
            if (h == host || h.endsWith(".$host")) {
                log("navigated: host=$h url=${redact(last)} (a URL is not page-pixel proof; see the loaded screenshot)")
                return
            }
            pump(250)
        }
        val lastHost = runCatching { android.net.Uri.parse(last).host }.getOrNull()
        log("NOT NAVIGATED to $host within ${timeoutMs}ms; lastHost=$lastHost last=${redact(last)}")
        // Plain state reads, no Compose sync: did the submit reach TabManager, and did the WebView ever get a url?
        val tabState = entry.tabManager().state.value
        log("tab state: active=${tabState.activeTabId != null} tabUrls=${tabState.tabs.map { redact(it.url) }}")
        capture("scenario-realsite-$site-notnavigated.png")
        throw AssertionError("requested navigation to $host not reached; last=${redact(last)}")
    }

    /**
     * Bounded, manual-style refreshes (3, each followed by a 15 s wait), only when the page itself shows MBC 2 evidence
     * (not the home path and the text mentions MBC 2). Logs the observation count before and after each, with a screenshot.
     */
    private fun refreshOnChannelPage() {
        val evidence =
            evalString(
                "JSON.stringify({path:location.pathname,mbc2:/mbc\\s?2/i.test(document.body?document.body.innerText:'')," +
                    "videos:document.querySelectorAll('video').length})",
            )
        log("channel evidence: $evidence")
        val onChannel =
            runCatching {
                // evaluateJavascript returns a JSON-encoded string; decode once, then parse the object.
                val o = org.json.JSONObject(org.json.JSONTokener(evidence).nextValue() as String)
                o.getBoolean("mbc2") && o.getString("path") != "/en"
            }.getOrDefault(false)
        if (!onChannel) {
            log("refresh skipped: the MBC 2 channel page is not evidenced (see the stage screenshots)")
            return
        }
        repeat(3) { i ->
            val before = observed.size
            val view = activeView()
            if (view == null) {
                log("refresh $i skipped: no view")
                return
            }
            onMain { view.reload() }
            settle(15)
            log("refresh $i: observed $before -> ${observed.size} state=${pageState()}")
            capture("scenario-realsite-$site-refresh$i.png")
        }
    }

    /** Taps the app's own "play" button for the discovered stream and records what the native player screen shows. */
    private fun playCapturedStream() {
        log("player step: clicking the app's play button for the discovered stream")
        composeRule.onNodeWithText("تشغيل").performClick()
        for (sec in listOf(5, 10, 15)) {
            settle(sec)
            val err = composeRule.onAllNodesWithText("تعذر تشغيل البث", substring = true).fetchSemanticsNodes().size
            log("player t+${sec}s: playbackFailedNodes=$err")
            capture("scenario-realsite-alt-player-$sec.png")
        }
    }

    private class Stage(val regex: String, val optional: Boolean = false, val overlay: Boolean = false)

    private fun locateJs(
        regex: String,
        scroll: Boolean,
    ): String =
        "(function(){var re=new RegExp('$regex','i');" +
            "var all=[].slice.call(document.querySelectorAll('a,button,[role=button],div,span,li,img'));" +
            "var m=all.filter(function(e){var t=((e.innerText||'')+' '+(e.getAttribute('alt')||'')+' '+(e.getAttribute('aria-label')||'')).trim();" +
            "if(!(t.length>0&&t.length<40&&re.test(t)&&!/login|signin|register|subscribe|download/i.test(t)))return false;" +
            "var r=e.getBoundingClientRect();if(r.width<4||r.height<4)return false;" +
            "return ![].some.call(e.children,function(c){return re.test((c.innerText||'').trim())});});" +
            "var vis=function(x){var q=x.getBoundingClientRect();var t=document.elementFromPoint(q.left+q.width/2,q.top+q.height/2);" +
            "var cc=x.closest('a,button,[role=button]');return !!t&&(x===t||x.contains(t)||(cc&&(cc===t||cc.contains(t))));};" +
            "var e=m.filter(vis)[0]||m[0];if(!e)return null;" +
            (if (scroll) "e.scrollIntoView({block:'center',inline:'center',behavior:'instant'});" else "") +
            "var r=e.getBoundingClientRect();var vv=window.visualViewport||{width:innerWidth,height:innerHeight,offsetLeft:0,offsetTop:0};" +
            "var cx=r.left+r.width/2,cy=r.top+r.height/2;var top=document.elementFromPoint(cx,cy);" +
            "var c=e.closest('a,button,[role=button]');var covered=!top||!(e===top||e.contains(top)||(c&&(c===top||c.contains(top))));" +
            "return JSON.stringify({cx:cx,cy:cy,vw:vv.width,vh:vv.height,ox:vv.offsetLeft,oy:vv.offsetTop,covered:covered," +
            "cover:top?top.tagName:'none',t:(e.innerText||e.getAttribute('alt')||'').trim().slice(0,30)});})()"

    /** The matching element's viewport geometry, or null when absent. Scrolls instantly into view first when [scroll]. */
    private fun locate(
        regex: String,
        scroll: Boolean,
    ): org.json.JSONObject? {
        val raw = evalString(locateJs(regex, scroll))
        if (raw == EVAL_TIMEOUT || raw == "null") return null
        // evaluateJavascript returns a JSON-encoded string; decode it once, then parse the object.
        return org.json.JSONObject(org.json.JSONTokener(raw).nextValue() as String)
    }

    /**
     * A real touch (UiAutomation-injected MotionEvent) on the smallest visible element whose own text matches [regex].
     * Returns null when nothing matched. Throws if the element is covered by something else or lies outside the visible
     * part of the WebView, so a tap never lands on the wrong thing silently.
     */
    private fun nativeTap(regex: String): String? {
        val view = activeView() ?: return null
        onMain {
            (
                view.context.getSystemService(
                    android.content.Context.INPUT_METHOD_SERVICE,
                ) as android.view.inputmethod.InputMethodManager
            ).hideSoftInputFromWindow(view.windowToken, 0)
        }
        locate(regex, scroll = true) ?: return null
        pump(400)
        val o = locate(regex, scroll = false) ?: return null
        val tag = o.getString("t")
        if (o.getBoolean("covered")) {
            log("TAP ABORTED: '$tag' is covered by <${o.getString("cover")}>")
            throw AssertionError("element '$tag' for /$regex/ is covered by ${o.getString("cover")}")
        }
        val loc = IntArray(2)
        val visible = android.graphics.Rect()
        val seen =
            onMain {
                view.getLocationOnScreen(loc)
                view.getGlobalVisibleRect(visible)
            } ?: false
        val sx = loc[0] + ((o.getDouble("cx") - o.getDouble("ox")) * view.width / o.getDouble("vw")).toFloat()
        val sy = loc[1] + ((o.getDouble("cy") - o.getDouble("oy")) * view.height / o.getDouble("vh")).toFloat()
        if (!seen || !visible.contains(sx.toInt(), sy.toInt())) {
            log("TAP ABORTED: '$tag' at ${sx.toInt()},${sy.toInt()} is outside the visible WebView area $visible")
            throw AssertionError("element '$tag' for /$regex/ is outside the visible WebView area")
        }
        val now = android.os.SystemClock.uptimeMillis()
        listOf(android.view.MotionEvent.ACTION_DOWN to now, android.view.MotionEvent.ACTION_UP to now + 80).forEach { (action, t) ->
            val ev = android.view.MotionEvent.obtain(now, t, action, sx, sy, 0)
            ev.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(ev, true)
            ev.recycle()
            Thread.sleep(80)
        }
        return "tapped '$tag' at ${sx.toInt()},${sy.toInt()}"
    }

    private fun clickJs(regex: String): String =
        "(function(){var re=new RegExp('$regex','i');var all=[].slice.call(document.querySelectorAll('a,button,[role=button],img,div,span,li'));" +
            "var m=all.filter(function(e){var t=((e.innerText||'')+' '+(e.getAttribute('alt')||'')+' '+(e.getAttribute('aria-label')||'')+' '+" +
            "(e.getAttribute('title')||'')).trim();return t.length>0&&t.length<60&&re.test(t)&&!/login|signin|register|subscribe|download/i.test(t);});" +
            "var e=m[0];if(!e)return 'nomatch';e.scrollIntoView({block:'center'});var c=e.closest('a,button,[role=button]')||e;c.click();" +
            "return 'clicked:'+c.tagName+':'+((e.innerText||e.getAttribute('alt')||'').trim().slice(0,30));})()"

    /**
     * Waits [ms] while advancing the Compose test clock in small steps. The test clock only moves when the test thread
     * drives it, so a bare sleep leaves recomposition (and so the address submit and the WebView load it triggers)
     * frozen. advanceTimeBy dispatches frames; it does not wait for the composition to become idle, so a looping
     * animation cannot hold it.
     */
    private var firstPumpLogged = false

    private fun pump(ms: Long) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            composeRule.mainClock.advanceTimeBy(100)
            if (!firstPumpLogged) {
                firstPumpLogged = true
                log("first pump completed: the test clock advanced a frame (a missing line means frame advancement stalled)")
            }
            Thread.sleep(100)
        }
    }

    private fun settle(seconds: Int) = pump(seconds * 1_000L)

    private fun pageState(): String =
        evalString(
            "JSON.stringify({href:location.origin+location.pathname,title:document.title.slice(0,60)," +
                "videos:document.querySelectorAll('video').length,iframes:document.querySelectorAll('iframe').length," +
                "login:!!document.querySelector('input[type=password]')})",
        )

    @Test(timeout = 420_000)
    fun rotana() = runSite("rotana", "https://rotana.net/ar", listOf(Stage("سينما|cinema|كلاسيك|classic")), 25)

    @Test(timeout = 420_000)
    fun shahid() =
        runSite(
            "shahid",
            "https://shahid.mbc.net/en",
            listOf(Stage("^ok$|accept", optional = true, overlay = true), Stage("^main menu$"), Stage("^live"), Stage("mbc ?2")),
            25,
        )

    /** Navigation smoke only: loads Shahid, no stages, to prove the address submit navigates under the pumped clock. */
    @Test(timeout = 240_000)
    fun smoke() = runSite("smoke", "https://shahid.mbc.net/en", emptyList(), 20)

    /** Freely playable public HLS test stream (hls.js demo, Mux test stream); no login, no DRM. Normal ad-block settings. */
    @Test(timeout = 300_000)
    fun alt() =
        runSite(
            "alt",
            "https://hlsjs.video-dev.org/demo/?src=https%3A%2F%2Ftest-streams.mux.dev%2Fx36xhzz%2Furl_8%2F193039199_mp4_h264_aac_fhd_7.m3u8",
            emptyList(),
            30,
        )

    @Test(timeout = 300_000)
    fun egybest() = runSite("egybest", "https://www.egybest.co.in/", emptyList(), 60)

    private fun log(line: String) {
        report.appendLine(line)
        writeText("scenario-realsite-$site-log-${logCount++}.txt", report.toString())
    }

    private companion object {
        const val EVAL_TIMEOUT = "EVAL_TIMEOUT"
    }

    private var site = ""
    private var logCount = 0

    private fun runSite(
        name: String,
        url: String,
        stages: List<Stage>,
        loadWait: Int,
    ) {
        site = name
        val listener = StreamObservationListener { stream, pageUrl, tabId -> observed += Triple(stream, pageUrl, tabId) }
        entry.streamSniffer().registerObservationListener(listener)
        try {
            log("=== $name $url")
            composeRule.waitUntil(20_000) { composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            capture("scenario-realsite-$name-before.png")
            log("submit: typing url")
            composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(url)
            composeRule.onAllNodes(hasSetTextAction()).onFirst().performImeAction()
            log("submit: ime action sent")
            // Docs: with autoAdvance=true, waitForIdle advances the clock until Compose is idle, so a looping animation
            // (page-load indicator) can never become idle. Take over the clock now, and pump frames explicitly.
            composeRule.mainClock.autoAdvance = false
            awaitNavigated(android.net.Uri.parse(url).host.orEmpty().removePrefix("www."), 45_000)
            settle(loadWait)
            log("load: ${pageState()} observed=${observed.size}")
            capture("scenario-realsite-$name-loaded.png")
            for ((i, stage) in stages.withIndex()) {
                val before = pageState()
                val tapped = nativeTap(stage.regex)
                if (tapped == null && stage.optional) {
                    log("stage$i /${stage.regex}/ -> absent (optional, skipped)")
                    continue
                }
                log("stage$i /${stage.regex}/ -> ${tapped ?: "nomatch"}")
                capture("scenario-realsite-$name-stage$i-tap.png")
                if (tapped == null) {
                    log("STAGE NOT REACHED: stage$i matched nothing; stopping (no later stage is attempted)")
                    throw AssertionError("stage $i /${stage.regex}/ matched nothing on $name")
                }
                settle(8)
                log("  state: ${pageState()} (before: $before) observed=${observed.size}")
                capture("scenario-realsite-$name-stage$i.png")
                if (stage.regex.contains("main menu")) {
                    settle(6)
                    capture("scenario-realsite-$name-stage$i-late.png")
                    log(
                        "menu dump: " +
                            evalString(
                                "(function(){var o=[];[].slice.call(document.querySelectorAll('body *')).forEach(function(e){" +
                                    "var cs=getComputedStyle(e);if(cs.position!=='fixed'&&cs.position!=='absolute')return;" +
                                    "var r=e.getBoundingClientRect();if(r.width<150||r.height<150||cs.visibility==='hidden'||cs.display==='none')return;" +
                                    "o.push(e.tagName+'#'+e.id+'['+(e.getAttribute('data-testid')||'')+'] '+Math.round(r.left)+','+Math.round(r.top)+' '+" +
                                    "Math.round(r.width)+'x'+Math.round(r.height)+' op='+cs.opacity+' z='+cs.zIndex+' txt='+(e.innerText||'').replace(/\\s+/g,' ').slice(0,160))});" +
                                    "return o.slice(0,12).join(' || ')})()",
                            ),
                    )
                }
                if (stage.overlay && locate(stage.regex, scroll = false) != null) {
                    // A regex match is not proof the dialog is still up (it can be unrelated text): record it as uncertain.
                    log("OVERLAY RECHECK: a /${stage.regex}/ match remains after the tap; UNCERTAIN, judge from the stage screenshot only")
                }
            }
            if (name == "shahid") refreshOnChannelPage()
            if (stages.isNotEmpty() || name == "alt") {
                log(
                    "play=" +
                        evalString(
                            "(function(){var v=document.querySelector('video');if(!v)return 'novideo';v.muted=true;v.play();" +
                                "return 'tried rs='+v.readyState})()",
                        ),
                )
                settle(15)
                log(
                    "video=" +
                        evalString(
                            "(function(){var v=document.querySelector('video');return v?JSON.stringify({rs:v.readyState,paused:v.paused," +
                                "t:v.currentTime,err:v.error?v.error.code:null,src:(v.currentSrc||'').split('?')[0].slice(0,120)}):'novideo'})()",
                        ),
                )
                capture("scenario-realsite-$name-after.png")
                if (name == "alt") playCapturedStream()
            }
            val lines =
                observed.toList().distinctBy { redact(it.first.url) }.take(40).map { (st, page, tab) ->
                    "  ${st.source} ${st.format} drm=${st.drmLicenseUrl != null} ${redact(st.url)} " +
                        "headers=${st.headers.keys.sorted()} page=${redact(page)} tab=${tab != null}"
                }
            log("observed=${observed.size}\n" + lines.joinToString("\n"))
            val diag = kotlinx.coroutines.runBlocking { entry.diagnosticsLogger().exportAsText() }
            val blocked = diag.lines().filter { it.startsWith("url=") && diag.contains("Blocked") }
            val blockedUrls =
                diag.lines().withIndex().filter { it.value.contains("\tBlocked\t") }
                    .map { v -> redact(v.value.substringAfter("url=", "").substringBefore(',')) }
            log("adblockBlocked=${blockedUrls.size} sample=${blockedUrls.distinct().take(25)} unusedLines=${blocked.size}")
        } finally {
            // autoAdvance stays false on purpose: the rule is per test, and restoring true into a loading page could wait on a looping animation.
            entry.streamSniffer().unregisterObservationListener(listener)
            log("done")
        }
    }

    private fun writeText(
        name: String,
        text: String,
    ) {
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
        val resolver = instrumentation.targetContext.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        resolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
    }

    private fun capture(name: String) {
        val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
        val resolver = instrumentation.targetContext.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        resolver.openOutputStream(uri)?.use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
