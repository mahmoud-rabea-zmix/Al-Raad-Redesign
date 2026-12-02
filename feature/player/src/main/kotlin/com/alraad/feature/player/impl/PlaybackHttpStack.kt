package com.alraad.feature.player.impl

import android.content.Context
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cronet.CronetDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.OkHttpClient
import org.chromium.net.CronetEngine
import org.chromium.net.RequestFinishedInfo

/**
 * Chooses the HTTP stack for playback requests. Cronet (Chromium's network stack, the one WebView
 * uses) is preferred: some hosts accept a browser's HTTP and TLS behavior and reject the platform
 * stack's. If Cronet cannot start, OkHttp serves the request. Which stack serves each playback and
 * the negotiated protocol of each request are logged for diagnostics.
 */
internal class PlaybackHttpStack(
    private val context: Context,
    private val logger: DiagnosticsLogger,
) {
    private val loggedRequests = AtomicInteger(0)
    private val executor: Executor by lazy { Executors.newFixedThreadPool(CRONET_THREADS) }
    private val okHttpClient: OkHttpClient by lazy { OkHttpClient.Builder().build() }
    private val engine: CronetEngine? by lazy { createEngine() }

    /** Restarts the per-playback cap on logged requests. */
    fun rearm() {
        loggedRequests.set(0)
    }

    fun factory(userAgent: String?): HttpDataSource.Factory {
        val cronet = engine
        log("Playback HTTP stack", mapOf("stack" to if (cronet != null) "cronet" else "okhttp"))
        return if (cronet != null) {
            CronetDataSource.Factory(cronet, executor).apply {
                userAgent?.let { setUserAgent(it) }
            }
        } else {
            OkHttpDataSource.Factory(okHttpClient).apply {
                userAgent?.let { setUserAgent(it) }
            }
        }
    }

    private fun createEngine(): CronetEngine? =
        runCatching {
            CronetEngine.Builder(context).enableHttp2(true).enableQuic(false).build().also { built ->
                built.addRequestFinishedListener(requestListener)
                log("Cronet started", mapOf("version" to built.versionString))
            }
        }.onFailure { e ->
            log("Cronet unavailable, using OkHttp", mapOf("error" to e.toString()))
        }.getOrNull()

    private val requestListener =
        object : RequestFinishedInfo.Listener(Executor { it.run() }) {
            override fun onRequestFinished(info: RequestFinishedInfo) {
                if (loggedRequests.incrementAndGet() > MAX_LOGGED_REQUESTS) return
                val response = info.responseInfo
                log(
                    "Cronet request",
                    mapOf(
                        "url" to info.url,
                        "protocol" to (response?.negotiatedProtocol ?: "none"),
                        "status" to (response?.httpStatusCode?.toString() ?: "none"),
                        "result" to finishReason(info.finishedReason),
                        "error" to (info.exception?.message ?: ""),
                    ),
                )
            }
        }

    private fun finishReason(reason: Int): String =
        when (reason) {
            RequestFinishedInfo.SUCCEEDED -> "succeeded"
            RequestFinishedInfo.FAILED -> "failed"
            RequestFinishedInfo.CANCELED -> "canceled"
            else -> "unknown"
        }

    private fun log(
        message: String,
        details: Map<String, String>,
    ) = logger.log(DiagCategory.PLAYER, DiagLevel.INFO, message, details)

    private companion object {
        const val CRONET_THREADS = 4
        const val MAX_LOGGED_REQUESTS = 40
    }
}
