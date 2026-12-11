package com.alraad.app

import android.webkit.CookieManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.alraad.core.addon.AddonFunction
import com.alraad.core.addon.AddonHttp
import com.alraad.core.addon.AddonInstallResult
import com.alraad.core.addon.AddonInstaller
import com.alraad.core.addon.AddonJson
import com.alraad.core.addon.AddonRunResult
import com.alraad.core.addon.InstalledAddon
import com.alraad.core.addon.RealAddonFileSystem
import com.alraad.data.repo.SharedPreferencesAddonStorage
import com.alraad.feature.addons.AddonWebViewRuntime
import com.alraad.feature.addons.WebViewAddonCookies
import com.alraad.feature.addons.WebViewChallengeSolver
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The cookie path, on a device and against a real site that answers with a Cloudflare challenge.
 *
 * These run on the emulator job, which has network. When the site answers normally (or is unreachable
 * from the runner's network) the test says so and skips instead of pretending to have passed.
 */
@RunWith(AndroidJUnit4::class)
class AddonCookieDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val cookies = WebViewAddonCookies()
    private val http = AddonHttp(cookieJar = cookies)
    private val site = "https://egydead.life/"

    @Test
    fun a_challenge_is_cleared_once_and_the_cookie_is_kept() {
        val before = runBlocking { http.get(site) }
        assumeTrue("الموقع مش بيرد من الشبكة دي (${before.status})", before.status != 0)
        assumeTrue("الموقع مش بيطلب تحدي من الشبكة دي (${before.status})", before.challenged)

        val cleared = runBlocking { WebViewChallengeSolver(context).solve(site) }
        assertTrue("التحدي مش انحل", cleared)

        val cookie = CookieManager.getInstance().getCookie(site).orEmpty()
        assertTrue("مفيش cf_clearance بعد التحدي: $cookie", cookie.contains("cf_clearance"))

        val after = runBlocking { http.get(site) }
        assertTrue("الطلب بعد التحدي رجّع ${after.status}", after.ok)
        val body = after.text()
        assertTrue("الصفحة مش صفحة الموقع (${body.length} حرف)", body.contains("movieItem") || body.contains("egydead"))
    }

    @Test
    fun the_egydead_addon_returns_rows_a_detail_page_and_a_playable_stream() {
        val url = "$RAW_ADDONS/egydead.js"
        val download = runBlocking { http.get(url) }
        assumeTrue("ملف الإضافة مش موجود على الفرع (${download.status})", download.ok)

        val root = File(context.cacheDir, "addon-device-test").apply { mkdirs() }
        val installer = AddonInstaller(RealAddonFileSystem(root))
        val installed = installer.install(ID, download.bytes, null)
        assertTrue("التركيب فشل: $installed", installed is AddonInstallResult.Installed)

        val runtime =
            AddonWebViewRuntime(
                context = context,
                http = http,
                installer = installer,
                storage = SharedPreferencesAddonStorage(context),
                challengeSolver = WebViewChallengeSolver(context),
            )
        val addon =
            InstalledAddon(
                id = ID,
                repositoryUrl = url,
                name = "ايجي ديد",
                internalName = "egydead",
                version = 1,
                enabled = true,
                hosts = listOf("egydead.life", "*.egydead.life"),
                filePath = (installed as AddonInstallResult.Installed).path,
            )

        val home = runBlocking { runtime.run(addon, AddonFunction.HOME, "") }
        val rows = AddonJson.parseHomeRows((home as? AddonRunResult.Payload)?.json.orEmpty()).orEmpty()
        assertTrue("الرئيسية مجابتش صفوف: $home", rows.isNotEmpty())
        val item = rows.first().items.first()

        val detail = runBlocking { runtime.run(addon, AddonFunction.DETAIL, item.url) }
        val parsed = AddonJson.parseDetail((detail as? AddonRunResult.Payload)?.json.orEmpty())
        assertNotNull("التفاصيل مش مقروءة: $detail", parsed)

        val streams = runBlocking { runtime.run(addon, AddonFunction.STREAMS, item.url) }
        val links = AddonJson.parseStreams((streams as? AddonRunResult.Payload)?.json.orEmpty()).orEmpty()
        assertTrue("مفيش روابط تشغيل: $streams", links.isNotEmpty())

        val link = links.first()
        val playlist = runBlocking { http.get(link.url, link.headers) }
        assertTrue("البث مش قائمة تشغيل (${playlist.status}): ${link.url}", playlist.ok && playlist.text().contains("#EXTM3U"))
    }

    private companion object {
        const val ID: String = "device-test-egydead"
        const val RAW_ADDONS: String =
            "https://raw.githubusercontent.com/mahmoud-rabea-zmix/Al-Raad-Redesign/instinct/addon-cookies/docs/addons"
    }
}
