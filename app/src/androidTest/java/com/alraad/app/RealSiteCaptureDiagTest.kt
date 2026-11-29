@file:Suppress("ktlint:standard:max-line-length")

package com.alraad.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import android.webkit.WebView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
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

    private fun evalString(js: String): String {
        val view = activeView() ?: return "noview-or-main-unresponsive"
        val result = java.util.concurrent.atomic.AtomicReference<String>("pending")
        mainHandler.post { view.evaluateJavascript(js) { result.set(it) } }
        val end = System.currentTimeMillis() + 5_000
        while (result.get() == "pending" && System.currentTimeMillis() < end) Thread.sleep(100)
        return result.get()
    }

    private fun clickJs(regex: String): String =
        "(function(){var re=new RegExp('$regex','i');var all=[].slice.call(document.querySelectorAll('a,button,[role=button],img,div,span,li'));" +
            "var m=all.filter(function(e){var t=((e.innerText||'')+' '+(e.getAttribute('alt')||'')+' '+(e.getAttribute('aria-label')||'')+' '+" +
            "(e.getAttribute('title')||'')).trim();return t.length>0&&t.length<60&&re.test(t)&&!/login|signin|register|subscribe|download/i.test(t);});" +
            "var e=m[0];if(!e)return 'nomatch';e.scrollIntoView({block:'center'});var c=e.closest('a,button,[role=button]')||e;c.click();" +
            "return 'clicked:'+c.tagName+':'+((e.innerText||e.getAttribute('alt')||'').trim().slice(0,30));})()"

    private fun settle(seconds: Int) {
        repeat(seconds / 2) {
            composeRule.waitForIdle()
            Thread.sleep(2_000)
        }
    }

    private fun pageState(): String =
        evalString(
            "JSON.stringify({href:location.origin+location.pathname,title:document.title.slice(0,60)," +
                "videos:document.querySelectorAll('video').length,iframes:document.querySelectorAll('iframe').length," +
                "login:!!document.querySelector('input[type=password]')})",
        )

    @Test(timeout = 420_000)
    fun rotana() = runSite("rotana", "https://rotana.net/ar", listOf("سينما|cinema", "كلاسيك|classic"), 25)

    @Test(timeout = 420_000)
    fun shahid() = runSite("shahid", "https://shahid.mbc.net/en", listOf("^ok$|accept", "live|بث", "mbc ?2"), 25)

    @Test(timeout = 300_000)
    fun egybest() = runSite("egybest", "https://www.egybest.co.in/", emptyList(), 60)

    private fun log(line: String) {
        report.appendLine(line)
        writeText("scenario-realsite-$site-log-${logCount++}.txt", report.toString())
    }

    private var site = ""
    private var logCount = 0

    private fun runSite(
        name: String,
        url: String,
        stages: List<String>,
        loadWait: Int,
    ) {
        site = name
        val listener = StreamObservationListener { stream, pageUrl, tabId -> observed += Triple(stream, pageUrl, tabId) }
        entry.streamSniffer().registerObservationListener(listener)
        try {
            log("=== $name $url")
            composeRule.waitUntil(20_000) { composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(url)
            composeRule.onAllNodes(hasSetTextAction()).onFirst().performImeAction()
            composeRule.waitForIdle()
            settle(loadWait)
            log("load: ${pageState()} observed=${observed.size}")
            capture("scenario-realsite-$name-loaded.png")
            for ((i, regex) in stages.withIndex()) {
                log("stage$i /$regex/ -> ${evalString(clickJs(regex))}")
                settle(15)
                log("  state: ${pageState()} observed=${observed.size}")
                capture("scenario-realsite-$name-stage$i.png")
            }
            if (stages.isNotEmpty()) {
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
