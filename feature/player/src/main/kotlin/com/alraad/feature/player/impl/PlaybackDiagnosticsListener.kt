package com.alraad.feature.player.impl

import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener

/**
 * Playback diagnostics for the live audio-lag investigation: state changes with position and
 * buffered span, rebuffering after the first ready, the first rendered frame, and audio
 * underruns, so field logs show startup delay, sync drift and buffering instead of only HTTP.
 */
internal class PlaybackDiagnosticsListener(
    private val log: (String, Map<String, String>) -> Unit,
) : AnalyticsListener {
    private var reachedReady = false

    override fun onPlaybackStateChanged(
        eventTime: AnalyticsListener.EventTime,
        @Player.State state: Int,
    ) {
        val name =
            when (state) {
                Player.STATE_IDLE -> "idle"
                Player.STATE_BUFFERING -> "buffering"
                Player.STATE_READY -> "ready"
                Player.STATE_ENDED -> "ended"
                else -> "unknown"
            }
        log("Playback state", positionDetails(eventTime) + ("state" to name))
        if (state == Player.STATE_BUFFERING && reachedReady) {
            log("Rebuffer", positionDetails(eventTime))
        }
        if (state == Player.STATE_READY) reachedReady = true
    }

    override fun onIsPlayingChanged(
        eventTime: AnalyticsListener.EventTime,
        isPlaying: Boolean,
    ) {
        log("Playback isPlaying", positionDetails(eventTime) + ("isPlaying" to isPlaying.toString()))
    }

    override fun onRenderedFirstFrame(
        eventTime: AnalyticsListener.EventTime,
        output: Any,
        renderTimeMs: Long,
    ) {
        log("First frame rendered", positionDetails(eventTime))
    }

    override fun onAudioUnderrun(
        eventTime: AnalyticsListener.EventTime,
        bufferSize: Int,
        bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long,
    ) {
        log(
            "Audio underrun",
            positionDetails(eventTime) +
                mapOf(
                    "bufferSizeMs" to bufferSizeMs.toString(),
                    "elapsedSinceLastFeedMs" to elapsedSinceLastFeedMs.toString(),
                ),
        )
    }

    private fun positionDetails(eventTime: AnalyticsListener.EventTime): Map<String, String> =
        mapOf(
            "positionMs" to eventTime.currentPlaybackPositionMs.toString(),
            "bufferedMs" to eventTime.totalBufferedDurationMs.toString(),
        )
}
