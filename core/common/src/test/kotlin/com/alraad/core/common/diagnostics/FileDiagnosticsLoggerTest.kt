package com.alraad.core.common.diagnostics

import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The on-screen diagnostics log keeps only the last [maxInMemory] entries.
 * Ad-block "Blocked" lines flood it, so capture lines must survive the flood.
 */
class FileDiagnosticsLoggerTest {
    private lateinit var tempDir: File
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("diag-test").toFile()
        scope = CoroutineScope(Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        scope.cancel()
        tempDir.deleteRecursively()
    }

    private fun logger(maxInMemory: Int = 10) = FileDiagnosticsLogger(File(tempDir, "alraad.log"), scope, maxInMemory = maxInMemory)

    @Test
    fun `capture lines survive a later ad-block flood`() =
        runBlocking {
            val logger = logger(maxInMemory = 10)
            logger.log(
                DiagCategory.SNIFFER,
                DiagLevel.INFO,
                "Stream detected",
                mapOf("url" to "https://cdn.example/video.m3u8"),
            )
            repeat(15) { index ->
                logger.log(
                    DiagCategory.ADBLOCK,
                    DiagLevel.DEBUG,
                    "Blocked",
                    mapOf("url" to "https://ads.example/$index"),
                )
            }

            val visible = logger.observeLogs().first()
            assertEquals(10, visible.size)
            assertTrue(
                visible.any {
                    it.category == DiagCategory.SNIFFER && it.message == "Stream detected"
                },
            )
            assertTrue(logger.exportAsText().contains("Stream detected"))
        }

    @Test
    fun `in-memory ring still drops the oldest non-capture lines`() =
        runBlocking {
            val logger = logger(maxInMemory = 10)
            repeat(15) { index ->
                logger.log(
                    DiagCategory.ADBLOCK,
                    DiagLevel.DEBUG,
                    "Blocked",
                    mapOf("url" to "https://ads.example/$index"),
                )
            }

            val visible = logger.observeLogs().first()
            assertEquals(10, visible.size)
            assertTrue(visible.none { it.details["url"] == "https://ads.example/0" })
            assertTrue(visible.any { it.details["url"] == "https://ads.example/14" })
        }

    @Test
    fun `reloading the file keeps capture lines`() =
        runBlocking {
            val first = logger(maxInMemory = 10)
            first.log(
                DiagCategory.SNIFFER,
                DiagLevel.INFO,
                "Stream detected",
                mapOf("url" to "https://cdn.example/video.m3u8"),
            )
            repeat(15) { index ->
                first.log(
                    DiagCategory.ADBLOCK,
                    DiagLevel.DEBUG,
                    "Blocked",
                    mapOf("url" to "https://ads.example/$index"),
                )
            }
            first.exportAsText()

            val reloaded = logger(maxInMemory = 10)
            val visible =
                withTimeout(5_000) {
                    reloaded.observeLogs().first {
                        it.any { entry -> entry.message == "Stream detected" }
                    }
                }
            assertTrue(
                visible.any {
                    it.category == DiagCategory.SNIFFER && it.message == "Stream detected"
                },
            )
        }
}

