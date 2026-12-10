package com.alraad.core.adblocker

import androidx.test.core.app.ApplicationProvider
import com.alraad.core.adblocker.impl.AdblockExceptions
import com.alraad.core.adblocker.impl.BraveAdBlocker
import com.alraad.core.adblocker.impl.BraveEngineHandle
import com.alraad.core.adblocker.impl.EngineStatus
import com.alraad.core.common.contracts.AppSettings
import com.alraad.core.common.fakes.FakeDiagnosticsLogger
import com.alraad.core.common.fakes.FakeSettingsRepository
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mlm.adblock.BlockDecision
import org.robolectric.RobolectricTestRunner

/**
 * The fake engine blocks any URL whose host contains "ads" and treats
 * "excepted.example" as an explicit exception, mirroring Brave's
 * matched/exception decision.
 */
private class FakeEngine : BraveEngineHandle {
    var checks = 0

    override fun check(
        url: String,
        sourceUrl: String,
        type: String,
    ): BlockDecision {
        checks++
        return when {
            url.contains("excepted.example") -> BlockDecision(true, false, null, null, true)
            url.contains("ads.") -> BlockDecision(true, false, null, null, false)
            else -> BlockDecision(false, false, null, null, false)
        }
    }

    override fun close() = Unit
}

@RunWith(RobolectricTestRunner::class)
class BraveAdBlockerTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val settings = FakeSettingsRepository()
    private val exceptions = AdblockExceptions(context)

    private fun blocker(engine: FakeEngine = FakeEngine()): BraveAdBlocker {
        val blocker = BraveAdBlocker(context, FakeDiagnosticsLogger(), settings, exceptions)
        blocker.engineFactory = { _, _ -> engine }
        return blocker
    }

    /** The engine builds on a background thread; wait for it before asserting. */
    private fun awaitStatus(
        blocker: BraveAdBlocker,
        wanted: EngineStatus,
        timeoutMs: Long = 10_000,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (blocker.engineStatus != wanted && System.currentTimeMillis() < deadline) {
            Thread.sleep(50)
        }
        assertEquals(wanted, blocker.engineStatus)
    }

    @Test fun `blocks matched requests and allows the rest`() =
        runTest {
            val blocker = blocker()
            blocker.warmUp()
            awaitStatus(blocker, EngineStatus.READY)
            assertTrue(blocker.shouldBlock("https://ads.example.com/banner.js", "https://news.example.com", "script"))
            assertFalse(blocker.shouldBlock("https://news.example.com/article", "https://news.example.com", "document"))
        }

    @Test fun `shouldBlockNow is synchronous once the engine is ready`() =
        runTest {
            val blocker = blocker()
            blocker.warmUp()
            awaitStatus(blocker, EngineStatus.READY)
            // Prime the enabled cache through the suspending path.
            assertTrue(blocker.shouldBlock("https://ads.example.com/x.js", "https://news.example.com", "script"))
            assertTrue(blocker.shouldBlockNow("https://ads.example.com/y.js", "https://news.example.com", "script") == true)
            assertTrue(blocker.shouldBlockNow("https://news.example.com/a", "https://news.example.com", "document") == false)
        }

    @Test fun `shouldBlockNow returns null before the first check`() =
        runTest {
            // Fresh blocker: the engine never built and the enabled flag was never read.
            val blocker = blocker()
            assertNull(blocker.shouldBlockNow("https://ads.example.com/x.js", "https://news.example.com", "script"))
        }

    @Test fun `allows excepted hosts`() =
        runTest {
            exceptions.setException("excepted.example", true)
            val blocker = blocker()
            blocker.warmUp()
            awaitStatus(blocker, EngineStatus.READY)
            assertFalse(blocker.shouldBlock("https://ads.excepted.example/x.js", "https://news.example.com", "script"))
            exceptions.setException("excepted.example", false)
        }

    @Test fun `allows everything when blocking is disabled`() =
        runTest {
            settings.update(AppSettings(adBlockEnabled = false))
            val blocker = blocker()
            blocker.warmUp()
            // Disabled: the engine is never built.
            assertFalse(blocker.shouldBlock("https://ads.example.com/x.js", "https://news.example.com", "script"))
            assertFalse(blocker.shouldBlockNow("https://ads.example.com/x.js", "https://news.example.com", "script") == true)
            settings.update(AppSettings(adBlockEnabled = true))
        }

    @Test fun `engine build failure reports BUILD_FAILED`() =
        runTest {
            val blocker = BraveAdBlocker(context, FakeDiagnosticsLogger(), settings, exceptions)
            blocker.engineFactory = { _, _ -> throw IllegalStateException("boom") }
            blocker.warmUp()
            awaitStatus(blocker, EngineStatus.BUILD_FAILED)
            assertFalse(blocker.shouldBlock("https://ads.example.com/x.js", "https://news.example.com", "script"))
        }
}
