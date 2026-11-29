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

    private fun activeView(): WebView? {
        var view: WebView? = null
        instrumentation.runOnMainSync {
            val id = entry.tabManager().state.value.activeTabId
            view = id?.let { entry.tabManager().webViewPool(instrumentation.targetContext.applicationContext).get(it) }
        }
        return view
    }

    private fun evalString(js: String): String {
        val view = activeView() ?: return "noview"
        val result = java.util.concurrent.atomic.AtomicReference<String>("pending")
        instrumentation.runOnMainSync { view.evaluateJavascript(js) { result.set(it) } }
        val end = System.currentTimeMillis() + 5_000
        while (result.get() == "pending" && System.currentTimeMillis() < end) Thread.sleep(100)
        return result.get()
    }

    @Test(timeout = 600_000)
    fun diagnoseThreeSites() {
        val listener = StreamObservationListener { stream, pageUrl, tabId -> observed += Triple(stream, pageUrl, tabId) }
        entry.streamSniffer().registerObservationListener(listener)
        val sites =
            listOf("shahid" to "https://shahid.mbc.net/en", "rotana" to "https://rotana.net/ar", "egybest" to "https://www.egybest.co.in/")
        try {
            for ((name, url) in sites) {
                observed.clear()
                report.appendLine("=== $name $url")
                composeRule.waitUntil(20_000) { composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
                composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement(url)
                composeRule.onAllNodes(hasSetTextAction()).onFirst().performImeAction()
                repeat(20) {
                    composeRule.waitForIdle()
                    Thread.sleep(2_000)
                }
                capture("scenario-realsite-$name-loaded.png")
                val tabs = entry.tabManager().state.value
                report.appendLine("tabs=${tabs.tabs.size} active=${redact(tabs.tabs.firstOrNull { it.id == tabs.activeTabId }?.url)}")
                report.appendLine(
                    "page=" +
                        evalString(
                            "JSON.stringify({href:location.origin+location.pathname,title:document.title.slice(0,60)," +
                                "videos:document.querySelectorAll('video').length,iframes:document.querySelectorAll('iframe').length," +
                                "v0:(function(){var v=document.querySelector('video');return v?{rs:v.readyState,paused:v.paused," +
                                "err:v.error?v.error.code:null,src:(v.currentSrc||'').split('?')[0].slice(0,120)}:null})()})",
                        ),
                )
                report.appendLine("loadObserved=${observed.size}")
                // Ordinary user steps only: dismiss the cookie banner, open one same-origin watch/live link, press play muted.
                report.appendLine(
                    "consent=" +
                        evalString(
                            "(function(){var b=[].slice.call(document.querySelectorAll('button,a,[role=button]')).filter(function(e){" +
                                "var t=(e.innerText||'').trim().toLowerCase();return t==='ok'||t==='accept'||t==='accept all'||t==='موافق'||t==='قبول';})[0];" +
                                "if(b){b.click();return 'clicked';}return 'none';})()",
                        ),
                )
                Thread.sleep(3_000)
                report.appendLine(
                    "links=" +
                        evalString(
                            "JSON.stringify([].slice.call(document.querySelectorAll('a[href]')).filter(function(a){" +
                                "return a.origin===location.origin&&/live|channel|watch|play|video|episode|بث|مباشر|شاهد/i.test(a.pathname+' '+(a.innerText||''));})" +
                                ".slice(0,8).map(function(a){return a.pathname.slice(0,80)+' | '+(a.innerText||'').trim().slice(0,30);}))",
                        ),
                )
                val target =
                    evalString(
                        "(function(){var a=[].slice.call(document.querySelectorAll('a[href]')).filter(function(a){" +
                            "return a.origin===location.origin&&!/login|signin|sign-in|register|subscribe|account|download/i.test(a.pathname)" +
                            "&&/live|channel|watch|play|video|episode|بث|مباشر|شاهد/i.test(a.pathname+' '+(a.innerText||''));})[0];" +
                            "if(!a)return '';var h=a.href;window.__diagTarget=h;a.click();return a.pathname;})()",
                    )
                report.appendLine("clicked=$target")
                observed.clear()
                repeat(15) {
                    composeRule.waitForIdle()
                    Thread.sleep(2_000)
                }
                report.appendLine(
                    "afterClick=" +
                        evalString(
                            "JSON.stringify({href:location.origin+location.pathname,title:document.title.slice(0,60)," +
                                "videos:document.querySelectorAll('video').length,iframes:document.querySelectorAll('iframe').length," +
                                "login:!!document.querySelector('input[type=password]')})",
                        ),
                )
                report.appendLine(
                    "play=" +
                        evalString(
                            "(function(){var v=document.querySelector('video');if(!v)return 'novideo';v.muted=true;" +
                                "var p=v.play();return 'tried rs='+v.readyState+' paused='+v.paused+' err='+(v.error?v.error.code:null)})()",
                        ),
                )
                Thread.sleep(10_000)
                report.appendLine(
                    "video=" +
                        evalString(
                            "(function(){var v=document.querySelector('video');return v?JSON.stringify({rs:v.readyState,paused:v.paused," +
                                "t:v.currentTime,err:v.error?v.error.code:null,src:(v.currentSrc||'').split('?')[0].slice(0,120)}):'novideo'})()",
                        ),
                )
                capture("scenario-realsite-$name-after.png")
                report.appendLine("observed=${observed.size}")
                for ((s, page, tab) in observed.toList().distinctBy { redact(it.first.url) }.take(40)) {
                    report.appendLine(
                        "  ${s.source} ${redact(s.url)} headers=${s.headers.keys.sorted()} page=${redact(page)} tab=${tab != null}",
                    )
                }
            }
        } finally {
            entry.streamSniffer().unregisterObservationListener(listener)
            instrumentation.runOnMainSync { entry.tabManager().reset() }
            writeText("scenario-realsite-report.txt", report.toString())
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
        composeRule.waitForIdle()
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
