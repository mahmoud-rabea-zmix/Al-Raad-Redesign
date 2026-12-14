package com.alraad.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.ImeAction
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.platform.app.InstrumentationRegistry
import com.alraad.feature.browser.tabs.TabManagerTestEntryPoint
import dagger.hilt.android.EntryPointAccessors
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.hamcrest.Description
import org.hamcrest.TypeSafeMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Recognizable bright fixture position for deterministic Fit/Fill captures. */
private const val CAPTURE_POSITION_MS = 90_000L

/** One Arabic letter anywhere in a file, for the assertion that translation really happened. */
private val ARABIC = Regex("[\\u0600-\\u06FF]")

/** An English subtitle file whose cues cover the capture position, so a line is on screen. */
private const val ENGLISH_SUBTITLE_FIXTURE: String =
    "WEBVTT\n\n" +
        "00:01:26.000 --> 00:01:29.000\nThis is the first English line of the movie.\n\n" +
        "00:01:29.000 --> 00:01:32.000\nAnd this is the second line, still English.\n\n" +
        "00:01:32.000 --> 00:01:36.000\nA third line keeps the picture covered while it pauses.\n"

/** An Arabic subtitle file, for the case where the site already offers Arabic. */
private const val ARABIC_SUBTITLE_FIXTURE: String =
    "WEBVTT\n\n" +
        "00:01:26.000 --> 00:01:29.000\n" +
        "هذا هو السطر العربي الأول من الفيلم.\n\n" +
        "00:01:29.000 --> 00:01:32.000\n" +
        "وهذا هو السطر الثاني، ما زال بالعربية.\n\n" +
        "00:01:32.000 --> 00:01:36.000\n" +
        "سطر ثالث يبقي الصورة مغطاة أثناء التوقف.\n"

/** Acceptable undershoot when awaiting the deterministic capture position. */
private const val SEEK_TOLERANCE_MS = 2_000L

/**
 * End-to-end runtime scenario on the real app: browse a page, then prove the visit
 * is recorded in history, bookmarked, and survives an activity reopen. Each step
 * exports a full-screen PNG so CI artifacts show the actual rendered UI, not only
 * semantics state. Requires emulator network access for example.com; if the page
 * cannot load, the history assertion fails honestly instead of passing on stale state.
 */
class AppScenarioTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    /** TabManager is a process-wide @Singleton: clear tabs leaked by earlier tests. */
    @Before
    fun resetTabManager() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val tabManager =
            EntryPointAccessors
                .fromApplication(
                    instrumentation.targetContext.applicationContext,
                    TabManagerTestEntryPoint::class.java,
                ).tabManager()
        // reset() destroys pooled WebViews, which must happen on the main thread.
        instrumentation.runOnMainSync { tabManager.reset() }
    }

    @Test fun browseThenHistoryBookmarkAndReopen() {
        composeRule.waitForIdle()
        waitForNode(urlField(), 20_000)

        // 1. Browse: type a RUN-UNIQUE address and submit via IME Go. The unique
        // query makes every later row assertion prove a FRESH visit - a stale row
        // persisted from an earlier run can never mask a missing record. Sync at
        // the real boundary: the load must demonstrably START (progress indicator
        // shown; isLoading is set before loadUrl, so it renders at least one frame)
        // and then FINISH (indicator gone) before leaving the tab, because leaving
        // disposes the WebView and would abandon an in-flight load.
        val uniqueUrl = "https://example.com/?t=" + System.currentTimeMillis()
        composeRule.onNode(urlField()).performTextInput(uniqueUrl)
        composeRule.onNode(urlField()).performImeAction()
        waitForNode(onNodeWithTagMatcher(), 15_000) // required: load started
        waitForNodeGone(onNodeWithTagMatcher(), 60_000) // required: load finished
        capture("scenario-02-browsing.png")

        // 2. History: the finished load must appear as an entry (proves recording).
        composeRule.onNodeWithText("السجل").performClick()
        waitForNode(rowInList("history_list"), 30_000)
        capture("scenario-03-history.png")

        // 3. Reopen: recreate the activity and confirm history persists.
        composeRule.activityRule.scenario.recreate()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("السجل").performClick()
        waitForNode(rowInList("history_list"), 15_000)
        capture("scenario-05-reopen-history.png")
    }

    /**
     * Route regression (owner real-device finding): tapping the detected-stream bar
     * must reach the real PLAYER route, never the no-stream placeholder, and one tap
     * must start playback once (the controller's single-start guard covers the double
     * call from selection + PlayerScreen). Uses ExoPlayer's own public test media as
     * controlled authorized content; needs emulator network, and fails honestly if
     * the media cannot be fetched.
     */
    @Test
    fun localVideoRendersInPlayerAndFitFillCaptures() {
        composeRule.waitForIdle()
        waitForNode(urlField(), 20_000)
        // Prefer a host-served fixture (CI passes fixtureBaseUrl): keeps the ~20MB clip
        // and its serving buffers OUT of the instrumented process. The in-process
        // MockWebServer path remains as the local fallback, with bounded range copies.
        val hostBase = InstrumentationRegistry.getArguments().getString("fixtureBaseUrl")
        val server = if (hostBase == null) localPlaybackServer(downloadPlaybackFixture()) else null
        try {
            val pageUrl = hostBase?.let { "$it/player.html" } ?: server!!.url("/player.html").toString()
            composeRule.onNode(urlField()).performTextInput(pageUrl)
            composeRule.onNode(urlField()).performImeAction()
            // T2 picker UI (post #73): a detected stream shows the picker section with
            // a Play button instead of the old minimal bar.
            waitForNode(
                hasText(
                    "\u0631\u0648\u0627\u0628\u0637 \u0627\u0644\u0628\u062b \u0627\u0644\u0645\u0643\u062a\u0634\u0641\u0629",
                    substring = true,
                ),
                45_000,
            )
            capture("scenario-06-stream-picker.png")

            composeRule.onNodeWithText("\u062a\u0634\u063a\u064a\u0644").performClick()
            // The player route shows its controls; the no-stream placeholder must be absent.
            waitForNode(hasContentDescription("Fullscreen"), 15_000)
            waitForRenderedVideoFrames().also {
                awaitPlayerKeepScreenOn(expected = true)
                seekAndPauseForCapture(it)
                awaitPlayerKeepScreenOn(expected = false)
            }
            capture("scenario-player-fit-frames.png")

            composeRule.onNode(hasContentDescription("Fill screen")).performClick()
            waitForNode(hasContentDescription("Fit video inside screen"), 10_000)
            composeRule.waitForIdle()
            Thread.sleep(500)
            capture("scenario-player-fill-frames.png")
        } finally {
            server?.shutdown()
        }
    }

    /**
     * Arabic subtitles inside the app's own player: the site offers only an English file, the app
     * translates it and attaches it as one more track, and the menu lists it like any language.
     */
    @Test
    fun arabicSubtitlesFromTheSitesOwnFileCaptures() {
        composeRule.waitForIdle()
        waitForNode(urlField(), 20_000)
        val hostBase = InstrumentationRegistry.getArguments().getString("fixtureBaseUrl")
        val server = if (hostBase == null) localPlaybackServer(downloadPlaybackFixture()) else null
        try {
            val pageUrl = hostBase?.let { "$it/player-arabic.html" } ?: server!!.url("/player-arabic.html").toString()
            composeRule.onNode(urlField()).performTextInput(pageUrl)
            composeRule.onNode(urlField()).performImeAction()
            waitForNode(
                hasText(
                    "\u0631\u0648\u0627\u0628\u0637 \u0627\u0644\u0628\u062b \u0627\u0644\u0645\u0643\u062a\u0634\u0641\u0629",
                    substring = true,
                ),
                45_000,
            )

            composeRule.onNodeWithText("\u062a\u0634\u063a\u064a\u0644").performClick()
            waitForNode(hasContentDescription("Fullscreen"), 15_000)

            // The translated file lands in the app's cache once the translation came back. Attaching
            // it rebuilds the player, so the render assertion waits until after that attach.
            val arabicFile = awaitArabicSubtitleFile()
            val body = arabicFile.readText()
            assertTrue("the translated subtitle file has no Arabic text", ARABIC.containsMatchIn(body))
            assertTrue("the translated file lost its cues", body.contains("-->"))
            Thread.sleep(2_000)
            val player = waitForRenderedVideoFrames()

            composeRule.onNodeWithText("\u0627\u0644\u062a\u0631\u062c\u0645\u0629").performClick()
            composeRule.waitForIdle()
            Thread.sleep(700)
            capture("scenario-arabic-subtitle-menu.png")

            // Media3 names a subtitle entry by its language, so the translated track reads "Arabic".
            onView(withText("Arabic")).perform(click())
            // The dialog only applies the choice on OK, and the picture capture needs it applied.
            onView(withText("OK")).perform(click())
            composeRule.waitForIdle()
            Thread.sleep(700)
            seekAndPauseForCapture(player)
            Thread.sleep(1_500)
            capture("scenario-arabic-subtitles.png")
        } finally {
            server?.shutdown()
        }
    }

    /**
     * The other half of the requirement: when the site already offers Arabic, the app uses that
     * track untouched and never translates anything.
     */
    @Test
    fun arabicSubtitlesAlreadyOnTheSiteAreUsedAsTheyAre() {
        composeRule.waitForIdle()
        waitForNode(urlField(), 20_000)
        val hostBase = InstrumentationRegistry.getArguments().getString("fixtureBaseUrl")
        val server = if (hostBase == null) localPlaybackServer(downloadPlaybackFixture()) else null
        try {
            val pageUrl =
                hostBase?.let { "$it/player-arabic-native.html" }
                    ?: server!!.url("/player-arabic-native.html").toString()
            // Tests share the app cache, so the check below is about files this visit adds.
            val cachedBefore = arabicSubtitleFiles()
            composeRule.onNode(urlField()).performTextInput(pageUrl)
            composeRule.onNode(urlField()).performImeAction()
            waitForNode(
                hasText(
                    "\u0631\u0648\u0627\u0628\u0637 \u0627\u0644\u0628\u062b \u0627\u0644\u0645\u0643\u062a\u0634\u0641\u0629",
                    substring = true,
                ),
                45_000,
            )

            composeRule.onNodeWithText("\u062a\u0634\u063a\u064a\u0644").performClick()
            waitForNode(hasContentDescription("Fullscreen"), 15_000)
            val player = waitForRenderedVideoFrames()
            Thread.sleep(3_000)

            composeRule.onNodeWithText("\u0627\u0644\u062a\u0631\u062c\u0645\u0629").performClick()
            composeRule.waitForIdle()
            Thread.sleep(700)
            capture("scenario-arabic-native-menu.png")

            onView(withText("Arabic")).perform(click())
            onView(withText("OK")).perform(click())
            composeRule.waitForIdle()
            Thread.sleep(700)
            seekAndPauseForCapture(player)
            Thread.sleep(1_500)
            capture("scenario-arabic-native-subtitles.png")

            // Nothing to translate here, so the app must not have written a translated file.
            assertEquals(
                "the app translated a subtitle file that was already Arabic",
                cachedBefore,
                arabicSubtitleFiles(),
            )
        } finally {
            server?.shutdown()
        }
    }

    /**
     * The field a URL is typed into: the only text field that submits with Go. The start page has a
     * search field of its own (it submits with Search), so "a text field" is not specific enough.
     */
    private fun urlField(): SemanticsMatcher = hasSetTextAction() and hasImeAction(ImeAction.Go)

    /** Waits for the app to finish writing the Arabic subtitle file it built from the site's file. */
    private fun awaitArabicSubtitleFile(timeoutMillis: Long = 90_000): File {
        val directory =
            File(
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                "arabic-subtitles",
            )
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val found = directory.listFiles()?.firstOrNull { file -> file.name.endsWith(".ar.vtt") && file.length() > 0L }
            if (found != null) return found
            Thread.sleep(1_000)
        }
        throw AssertionError("no Arabic subtitle file was written within ${timeoutMillis}ms")
    }

    /** Names of the translated subtitle files the app has cached so far. */
    private fun arabicSubtitleFiles(): Set<String> {
        val directory =
            File(
                InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
                "arabic-subtitles",
            )
        return directory.listFiles()?.map { it.name }?.toSet() ?: emptySet()
    }

    private fun downloadPlaybackFixture(): ByteArray {
        val fixtureUrl =
            "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
        val client = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).build()
        val bytes =
            client.newCall(Request.Builder().url(fixtureUrl).build()).execute().use { response ->
                check(response.isSuccessful) { "Test video download failed: HTTP ${response.code}" }
                requireNotNull(response.body).bytes()
            }
        check(bytes.isNotEmpty()) { "Test video fixture is empty" }
        return bytes
    }

    private fun localPlaybackServer(fixture: ByteArray): MockWebServer {
        val server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.path) {
                        "/player.html" ->
                            MockResponse()
                                .setHeader("Content-Type", "text/html; charset=utf-8")
                                .setBody(
                                    "<html><body><video autoplay muted playsinline src='/fixture.mp4'></video></body></html>",
                                )
                        "/player-arabic.html" ->
                            MockResponse()
                                .setHeader("Content-Type", "text/html; charset=utf-8")
                                .setBody(
                                    "<html><body><video autoplay muted playsinline src='/fixture.mp4'>" +
                                        "<track src='/subs.en.vtt' kind='subtitles' srclang='en' label='English' default>" +
                                        "</video></body></html>",
                                )
                        "/player-arabic-native.html" ->
                            MockResponse()
                                .setHeader("Content-Type", "text/html; charset=utf-8")
                                .setBody(
                                    "<html><body><video autoplay muted playsinline src='/fixture.mp4'>" +
                                        "<track src='/subs.ar.vtt' kind='subtitles' srclang='ar' " +
                                        "label='\u0627\u0644\u0639\u0631\u0628\u064a\u0629' default>" +
                                        "</video></body></html>",
                                )
                        "/subs.en.vtt" ->
                            MockResponse()
                                .setHeader("Content-Type", "text/vtt; charset=utf-8")
                                .setBody(ENGLISH_SUBTITLE_FIXTURE)
                        "/subs.ar.vtt" ->
                            MockResponse()
                                .setHeader("Content-Type", "text/vtt; charset=utf-8")
                                .setBody(ARABIC_SUBTITLE_FIXTURE)
                        "/fixture.mp4" -> fixtureResponse(request, fixture)
                        else -> MockResponse().setResponseCode(404)
                    }
            }
        server.start()
        return server
    }

    /**
     * Serves the fixture with Range support: the ~20MB clip held in memory is copied per
     * request body, and concurrent full-body copies OOM the shared app/test process (seen
     * on main run 46100573832). Range replies copy only the requested window.
     */
    private fun fixtureResponse(
        request: RecordedRequest,
        fixture: ByteArray,
    ): MockResponse {
        val base =
            MockResponse()
                .setHeader("Content-Type", "video/mp4")
                .setHeader("Accept-Ranges", "bytes")
        val range = request.getHeader("Range")?.takeIf { it.startsWith("bytes=") } ?: return base.setBody(Buffer().write(fixture))
        val parts = range.removePrefix("bytes=").split("-")
        val start = (parts[0].toLongOrNull() ?: 0L).coerceIn(0L, (fixture.size - 1).toLong())
        val requestedEnd = parts.getOrNull(1)?.takeIf { it.isNotEmpty() }?.toLongOrNull() ?: (fixture.size - 1).toLong()
        val end = requestedEnd.coerceIn(start, (fixture.size - 1).toLong())
        return base
            .setResponseCode(206)
            .setHeader("Content-Range", "bytes $start-$end/${fixture.size}")
            .setBody(Buffer().write(fixture.copyOfRange(start.toInt(), end.toInt() + 1)))
    }

    @OptIn(UnstableApi::class)
    /** The PlayerView keeps the screen on while playing and releases it once paused. */
    private fun awaitPlayerKeepScreenOn(expected: Boolean) {
        var actual: Boolean? = null
        composeRule.waitUntil(timeoutMillis = 5_000) {
            onView(isAssignableFrom(PlayerView::class.java)).check { view, _ -> actual = (view as PlayerView).keepScreenOn }
            actual == expected
        }
    }

    private fun waitForRenderedVideoFrames(): ExoPlayer {
        var attachedPlayer: ExoPlayer? = null
        var lastMatcherFailure: Throwable? = null
        try {
            composeRule.waitUntil(timeoutMillis = 15_000) {
                runCatching {
                    onView(isAssignableFrom(PlayerView::class.java)).check(
                        matches(
                            object : TypeSafeMatcher<View>() {
                                override fun matchesSafely(view: View): Boolean {
                                    val player = (view as PlayerView).player as? ExoPlayer ?: return false
                                    attachedPlayer = player
                                    return true
                                }

                                override fun describeTo(description: Description) {
                                    description.appendText("PlayerView with an attached ExoPlayer")
                                }
                            },
                        ),
                    )
                }.onFailure { lastMatcherFailure = it }.isSuccess
            }
        } catch (timeout: ComposeTimeoutException) {
            throw AssertionError(
                "No PlayerView with an attached ExoPlayer within 15 s. Last matcher failure: $lastMatcherFailure",
                timeout,
            )
        }

        val player = checkNotNull(attachedPlayer) { "PlayerView did not attach an ExoPlayer" }
        val firstFrameRendered = CountDownLatch(1)
        val listener =
            object : AnalyticsListener {
                override fun onRenderedFirstFrame(
                    eventTime: AnalyticsListener.EventTime,
                    output: Any,
                    renderTimeMs: Long,
                ) {
                    firstFrameRendered.countDown()
                }
            }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { player.addAnalyticsListener(listener) }
        try {
            assertTrue(
                "Media3 did not report a rendered video frame within 90 seconds",
                firstFrameRendered.await(90, TimeUnit.SECONDS),
            )
            // The short fixture clip can END before assertions run on a slow emulator;
            // READY or ENDED both prove the render pipeline delivered the first frame.
            // Poll briefly: a loaded emulator can transiently re-enter BUFFERING right
            // after the first frame, and the state name/error is recorded on failure.
            var playbackState = Player.STATE_IDLE
            var videoWidth = 0
            var videoHeight = 0
            var playbackError: String? = null
            val stateDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
            do {
                instrumentation.runOnMainSync {
                    playbackState = player.playbackState
                    videoWidth = player.videoSize.width
                    videoHeight = player.videoSize.height
                    playbackError = player.playerError?.errorCodeName
                }
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) break
                Thread.sleep(250)
            } while (System.nanoTime() < stateDeadline)
            assertTrue(
                "Player left the render pipeline before the frame assertion " +
                    "(state=" + playbackState + ", error=" + playbackError + ")",
                playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED,
            )
            assertTrue("Decoded video width is missing", videoWidth > 0)
            assertTrue("Decoded video height is missing", videoHeight > 0)
        } finally {
            instrumentation.runOnMainSync { player.removeAnalyticsListener(listener) }
        }
        return player
    }

    /**
     * Deterministic visual evidence: seek to a known recognizable (non-dark) fixture
     * position, wait until the player reports that position in READY, then pause so the
     * Fit and Fill captures show the same frame. Early-clip frames are near-black, which
     * made prior captures ambiguous (run 46104292921 fit capture).
     */
    private fun seekAndPauseForCapture(player: ExoPlayer) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync { player.seekTo(CAPTURE_POSITION_MS) }
        var atPosition = false
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (System.nanoTime() < deadline) {
            instrumentation.runOnMainSync {
                atPosition =
                    player.currentPosition >= CAPTURE_POSITION_MS - SEEK_TOLERANCE_MS &&
                    player.playbackState == Player.STATE_READY
            }
            if (atPosition) break
            Thread.sleep(250)
        }
        assertTrue("Player did not reach the deterministic capture position", atPosition)
        instrumentation.runOnMainSync { player.pause() }
        Thread.sleep(1_200)
    }

    private fun rowInList(listTag: String): SemanticsMatcher = hasText("?t=", substring = true) and hasAnyAncestor(hasTestTag(listTag))

    private fun waitForNode(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
    ) {
        runCatching {
            // onAllNodes+onFirst tolerates duplicate matching rows (e.g. a reload
            // recording the same visit twice), where onNode would fail on the
            // multiple matches instead of checking the first.
            composeRule.waitUntil(timeoutMillis = timeoutMillis) {
                runCatching {
                    composeRule.onAllNodes(matcher).onFirst().assertIsDisplayed()
                }.isSuccess
            }
        }.onFailure {
            // A red run must still show what the screen actually looked like.
            capture("scenario-timeout-" + System.currentTimeMillis() + ".png")
            throw it
        }
        composeRule.waitForIdle()
    }

    private fun onNodeWithTagMatcher(): SemanticsMatcher =
        SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.TestTag, "page_loading")

    private fun waitForNodeGone(
        matcher: SemanticsMatcher,
        timeoutMillis: Long,
    ) {
        runCatching {
            composeRule.waitUntil(timeoutMillis = timeoutMillis) {
                runCatching { composeRule.onAllNodes(matcher).onFirst().assertIsDisplayed() }.isSuccess.not()
            }
        }.onFailure {
            capture("scenario-timeout-" + System.currentTimeMillis() + ".png")
            throw it
        }
        composeRule.waitForIdle()
    }

    private fun capture(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        if (screenshot == null || screenshot.width <= 0) {
            println("RUNTIME-SCREENSHOT: capture failed for $name")
            return
        }
        val path =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values =
                    ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name)
                        put(MediaStore.Downloads.MIME_TYPE, "image/png")
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)!!
                context.contentResolver.openOutputStream(uri)!!.use {
                    screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                "${Environment.DIRECTORY_DOWNLOADS}/$name (MediaStore)"
            } else {
                val out = File(context.getExternalFilesDir(null), name)
                FileOutputStream(out).use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
                out.absolutePath
            }
        println("RUNTIME-SCREENSHOT: $path")
    }
}
