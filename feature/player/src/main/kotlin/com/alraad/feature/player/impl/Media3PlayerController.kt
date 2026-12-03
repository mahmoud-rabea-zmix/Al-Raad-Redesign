package com.alraad.feature.player.impl

import android.content.Context
import android.net.Uri
import android.webkit.WebSettings
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import com.alraad.core.common.contracts.DiagCategory
import com.alraad.core.common.contracts.DiagLevel
import com.alraad.core.common.contracts.DiagnosticsLogger
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.common.contracts.PlayerController
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.SubtitleTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/** Settings defaults for a new video: starting speed, subtitles and quality cap. */
data class PlaybackDefaults(
    val speed: Float = 1.0f,
    val subtitlesEnabled: Boolean = true,
    val quality: Media3PlayerController.QualityLimit? = null,
)

/** How long a left-but-maybe-returning player stays built before it is released. */
private const val KEEP_ALIVE_MS = 10 * 60 * 1000L

/**
 * Media3-backed PlayerController (frozen contract). Every captured request header
 * (Referer, Cookie, tokens) is passed verbatim to media requests so playback sends
 * exactly what the sniffer saw; external subtitle URLs receive only their own
 * allowlisted headers, never video credentials. Raw URL/headers logged unredacted.
 *
 * The controller also holds the playback preferences (quality cap, speed, subtitle
 * choice, resize mode) so a player rebuild — source switch, subtitle attach, or a
 * process-death restore — never drops them, and persists the session so the
 * player route can rebuild after the process dies.
 */
@Suppress("TooManyFunctions") // playback surface + quality + subtitle attach are one frozen contract; splitting would obscure it
@Singleton
class Media3PlayerController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val logger: DiagnosticsLogger,
    ) : PlayerController {
        private var player: ExoPlayer? = null

        private val keepAliveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private var keepAliveReleaseJob: Job? = null

        /**
         * Test seam for player construction, so unit tests can force a deterministic
         * build failure instead of relying on asynchronous ExoPlayer errors. Not used
         * by production wiring (Hilt keeps the default).
         */
        internal var playerFactory: (Context) -> ExoPlayer = { ctx -> ExoPlayer.Builder(ctx).build() }

        private val mediaRequestLogCount = AtomicInteger(0)

        // Diagnostics only: on a 403, asks a hidden WebView for the same URL once per playback.
        private val statusProbe = WebViewStatusProbe(context, logger)

        // Cronet (Chromium network stack) with an OkHttp fallback; logs the stack and protocol used.
        private val httpStack = PlaybackHttpStack(context, logger)

        // Logs the headers of the first few media requests per playback (diagnostics only).
        private val logMediaRequest: (Uri, Map<String, String>) -> Unit = { uri, headers ->
            if (mediaRequestLogCount.incrementAndGet() <= MAX_LOGGED_MEDIA_REQUESTS) {
                logger.log(
                    DiagCategory.PLAYER,
                    DiagLevel.INFO,
                    "Media request headers",
                    describeRequestHeaders(uri, headers) + ("defaultUserAgent" to mediaUserAgent.toString()),
                )
            }
        }

        // Last stream handed to play(), so the PLAYER nav route can render it.
        private val _currentStream = kotlinx.coroutines.flow.MutableStateFlow<StreamUrl?>(null)
        val currentStream: kotlinx.coroutines.flow.StateFlow<StreamUrl?> = _currentStream

        /** Last rich playback request (sources + page-scoped subtitles), when played via PlaybackRequest. */
        private val _currentPlaybackRequest =
            kotlinx.coroutines.flow.MutableStateFlow<PlaybackRequest?>(null)
        val currentPlaybackRequest: kotlinx.coroutines.flow.StateFlow<PlaybackRequest?> = _currentPlaybackRequest

        /** Info-level PLAYER log entry, shared by the file-level playback extensions. */
        internal fun logPlaybackEvent(
            message: String,
            details: Map<String, String>,
        ) = logger.log(DiagCategory.PLAYER, DiagLevel.INFO, message, details)

        /** Exposed for PlayerScreen rendering. */
        fun currentPlayer(): Player? = player

        /** Last playback/build failure, surfaced in the player UI instead of a crash. */
        private val _playbackError = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
        val playbackError: kotlinx.coroutines.flow.StateFlow<String?> = _playbackError

        /** Requested quality ceiling; null means adaptive/auto. */
        data class QualityLimit(val maxHeight: Int)

        /** Held quality cap: the menu reads it, play() re-applies it after every rebuild. */
        private val _qualityLimit = MutableStateFlow<QualityLimit?>(null)
        val qualityLimit: StateFlow<QualityLimit?> = _qualityLimit

        /** Held playback speed, re-applied after every rebuild. */
        private val _playbackSpeed = MutableStateFlow(1.0f)
        val playbackSpeed: StateFlow<Float> = _playbackSpeed

        /** Held subtitle preference, synced from the player's text selection. */
        private val heldSubtitleLanguage = MutableStateFlow<String?>(null)
        private val heldSubtitlesDisabled = MutableStateFlow(false)

        /** Held resize mode (AspectRatioFrameLayout constant), re-applied after rebuilds. */
        private val _resizeMode = MutableStateFlow(AspectRatioFrameLayout.RESIZE_MODE_FIT)
        val resizeMode: StateFlow<Int> = _resizeMode

        /** Real video heights of the current manifest, for the quality menu. */
        private val _availableVideoHeights = MutableStateFlow<List<Int>>(emptyList())
        val availableVideoHeights: StateFlow<List<Int>> = _availableVideoHeights

        /** Sources already failed for this playback; auto-advance never retries one. */
        private val failedSourceIndices = mutableSetOf<Int>()

        /** Position to resume at once the rebuilt player is ready (process-death restore). */
        private var pendingResumePosition: Long? = null

        private val sessionStore by lazy { PlaybackSessionStore(context) }

        /** The device's real browser UA, so UA-gated sources never see the ExoPlayer UA. */
        private val mediaUserAgent: String? by lazy {
            runCatching { WebSettings.getDefaultUserAgent(context) }.getOrNull()
        }

        override fun play(stream: StreamUrl) = play(stream, drmLicenseUrl = stream.drmLicenseUrl, quality = null)

        override fun play(request: PlaybackRequest) = play(request, drmLicenseUrl = request.selectedStream.drmLicenseUrl, quality = null)

        /**
         * Issue #8 part D: standard DRM playback (Widevine when drmLicenseUrl is
         * provided) and quality selection (cap renditions by max height).
         */
        fun play(
            stream: StreamUrl,
            drmLicenseUrl: String? = null,
            quality: QualityLimit? = null,
        ) = play(PlaybackRequest.single(stream), drmLicenseUrl, quality)

        /**
         * Rich playback: page/tab-scoped external subtitles are attached to the Media3
         * item, and every request is resolved to the correct header set per URL.
         */
        @Suppress("ComplexCondition")
        fun play(
            request: PlaybackRequest,
            drmLicenseUrl: String? = null,
            quality: QualityLimit? = null,
            forceRebuild: Boolean = false,
        ) {
            keepAliveReleaseJob?.cancel()
            keepAliveReleaseJob = null
            val stream = request.selectedStream
            // Single-start guard: stream selection (the nav callback) and PlayerScreen's
            // own DisposableEffect both call play() for one tap; the second call for the
            // same request must not tear down and rebuild a healthy player. A failed
            // player (error set, or player == null) always rebuilds, so tapping the
            // same stream again after a failure is a retry, not a no-op.
            if (!forceRebuild && _currentPlaybackRequest.value == request && player != null &&
                _playbackError.value == null
            ) {
                logger.log(DiagCategory.PLAYER, DiagLevel.DEBUG, "Play already active", mapOf("url" to stream.url))
                // Resume after a leavePlayer() pause; the kept-alive player makes this instant.
                player?.playWhenReady = true
                return
            }
            if (quality != null) _qualityLimit.value = quality
            val previousPosition = player?.currentPosition ?: 0L
            if (_currentPlaybackRequest.value?.sources != request.sources) failedSourceIndices.clear()
            logger.log(
                DiagCategory.PLAYER,
                DiagLevel.INFO,
                "Playing",
                mapOf(
                    "url" to stream.url,
                    "format" to stream.format.name,
                    "headers" to stream.headers.toString(),
                    "subtitleCount" to request.subtitles.size.toString(),
                ),
            )
            // Hand the stream to the PLAYER route BEFORE any fallible construction:
            // a build failure must surface as an in-app error, never as a crash that
            // restarts the process onto the player route with no stream (the owner hit
            // exactly that as the stale issue-8 placeholder).
            _playbackError.value = null
            release()
            _currentStream.value = stream
            _currentPlaybackRequest.value = request
            persistSession(pendingResumePosition ?: previousPosition)
            buildPlayer(request, drmLicenseUrl)
        }

        private fun buildPlayer(
            request: PlaybackRequest,
            drmLicenseUrl: String?,
        ) {
            try {
                mediaRequestLogCount.set(0)
                statusProbe.rearm()
                httpStack.rearm()
                val mediaSource =
                    PlaybackMediaSources.build(
                        request,
                        drmLicenseUrl,
                        userAgent = mediaUserAgent,
                        onRequestHeaders = logMediaRequest,
                        upstream = httpStack::factory,
                        onDiagnostic = { message, details ->
                            logger.log(DiagCategory.PLAYER, DiagLevel.INFO, message, details)
                        },
                    )
                player =
                    playerFactory(context).apply {
                        addListener(playerListener(request.selectedStream))
                        addAnalyticsListener(
                            PlaybackDiagnosticsListener { message, details ->
                                logger.log(DiagCategory.PLAYER, DiagLevel.INFO, message, details)
                            },
                        )
                        applyHeldPreferences(this)
                        setMediaSource(mediaSource)
                        prepare()
                        pendingResumePosition?.let { seekTo(it) }
                        pendingResumePosition = null
                        playWhenReady = true
                    }
            } catch (
                @Suppress("TooGenericExceptionCaught") t: Throwable,
            ) {
                // Intentionally total: any failure (checked, runtime, linkage) must become
                // an in-app error state, never a process crash onto the player route.
                logger.log(
                    DiagCategory.PLAYER,
                    DiagLevel.ERROR,
                    "Player build failed",
                    mapOf("url" to request.selectedStream.url, "error" to (t.message ?: t.javaClass.simpleName)),
                )
                _playbackError.value = t.message ?: t.javaClass.simpleName
                player = null
            }
        }

        private fun playerListener(stream: StreamUrl): Player.Listener =
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    logger.log(
                        DiagCategory.PLAYER,
                        DiagLevel.ERROR,
                        "Playback error",
                        mapOf(
                            "url" to stream.url,
                            "code" to error.errorCodeName,
                            "message" to (error.message ?: ""),
                        ) + describePlaybackFailure(error),
                    )
                    failingRequestOf(error)?.takeIf { it.responseCode == HTTP_FORBIDDEN }?.let { failed ->
                        statusProbe.probe(failed.dataSpec.uri.toString(), failed.dataSpec.httpRequestHeaders["Referer"])
                    }
                    onPlaybackError(error)
                }

                override fun onTracksChanged(tracks: Tracks) {
                    _availableVideoHeights.value =
                        tracks.groups
                            .filter { it.type == C.TRACK_TYPE_VIDEO }
                            .flatMap { group -> (0 until group.length).map { group.getTrackFormat(it).height } }
                            .filter { it > 0 }
                            .distinct()
                            .sortedDescending()
                }
            }

        /**
         * A failed source advances to the next untried one (bounded: each source is
         * tried once per playback). Only when every source has failed does the
         * error stick and the UI show it with a retry.
         */
        private fun onPlaybackError(error: PlaybackException) {
            val request = _currentPlaybackRequest.value
            if (request != null && request.sources.size > 1) {
                failedSourceIndices += request.selectedSourceIndex
                val next = request.sources.indices.firstOrNull { it !in failedSourceIndices }
                if (next != null) {
                    logPlaybackEvent(
                        "Auto-advance to next source",
                        mapOf("from" to request.selectedSourceIndex.toString(), "to" to next.toString()),
                    )
                    switchSource(next)
                    return
                }
            }
            _playbackError.value = error.errorCodeName + ": " + (error.message ?: "")
        }

        /** Rebuilds the current request from scratch, bypassing the single-start guard. */
        fun retry() {
            val request = _currentPlaybackRequest.value ?: return
            failedSourceIndices.clear()
            _playbackError.value = null
            play(request, forceRebuild = true)
        }

        /**
         * Settings defaults for a new video: speed, subtitles, quality cap. A source
         * switch or subtitle attach (same sources) never re-applies them, so an
         * in-player choice survives rebuilds; a restored session keeps its own.
         */
        fun applyDefaults(
            request: PlaybackRequest,
            defaults: PlaybackDefaults,
        ) {
            if (_currentPlaybackRequest.value?.sources == request.sources) return
            _playbackSpeed.value = defaults.speed
            heldSubtitlesDisabled.value = !defaults.subtitlesEnabled
            _qualityLimit.value = defaults.quality
        }

        /** Held preferences, applied to every freshly built player. */
        private fun applyHeldPreferences(player: ExoPlayer) {
            val quality = _qualityLimit.value
            player.trackSelectionParameters =
                player.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, quality?.maxHeight ?: Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(quality != null)
                    .apply {
                        if (heldSubtitlesDisabled.value) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        heldSubtitleLanguage.value?.let { setPreferredTextLanguage(it) }
                    }
                    .build()
            player.setPlaybackSpeed(_playbackSpeed.value)
        }

        /**
         * Attaches a user-picked local subtitle file to the active playback. The request
         * is rebuilt with the track appended; position and play state carry over.
         */
        fun addExternalSubtitle(track: SubtitleTrack) {
            val request = _currentPlaybackRequest.value ?: return
            if (request.subtitles.any { it.url == track.url }) return
            logger.log(
                DiagCategory.PLAYER,
                DiagLevel.INFO,
                "External subtitle attached",
                mapOf("url" to track.url, "mimeType" to track.mimeType),
            )
            val position = player?.currentPosition ?: 0L
            val wasPlaying = player?.playWhenReady == true
            play(request.copy(subtitles = request.subtitles + track))
            player?.let {
                it.seekTo(position)
                it.playWhenReady = wasPlaying
            }
        }

        /**
         * Live quality change: applies (or clears) the rendition cap on the active
         * player. Built on the current parameters so subtitle/audio overrides
         * survive, and pinned with the highest rendition at or under the cap.
         */
        fun setQuality(quality: QualityLimit?) {
            _qualityLimit.value = quality
            val current = player ?: return
            current.trackSelectionParameters =
                current.trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, quality?.maxHeight ?: Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(quality != null)
                    .build()
        }

        /** Live speed change, held for the next rebuild. */
        fun setPlaybackSpeed(speed: Float) {
            _playbackSpeed.value = speed
            player?.setPlaybackSpeed(speed)
        }

        /** Live resize-mode change, held for the next rebuild and the session. */
        fun setResizeMode(mode: Int) {
            _resizeMode.value = mode
        }

        /** Syncs the held subtitle preference from the player's actual text selection. */
        fun rememberSubtitleSelection(player: Player) {
            val textGroup = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT } ?: return
            val selected = (0 until textGroup.length).firstOrNull { textGroup.isTrackSelected(it) }
            if (selected == null) {
                heldSubtitlesDisabled.value = true
                heldSubtitleLanguage.value = null
            } else {
                heldSubtitlesDisabled.value = false
                heldSubtitleLanguage.value = textGroup.getTrackFormat(selected).language
            }
        }

        /** Re-saves the session with the live playback position (periodic + on-stop). */
        fun saveSessionPosition() {
            if (_currentPlaybackRequest.value == null) return
            persistSession(player?.currentPosition ?: 0L)
        }

        private fun persistSession(positionMs: Long) {
            val request = _currentPlaybackRequest.value ?: return
            sessionStore.save(
                SavedPlaybackSession(
                    request = request,
                    positionMs = positionMs,
                    speed = _playbackSpeed.value,
                    qualityHeight = _qualityLimit.value?.maxHeight,
                    subtitlesDisabled = heldSubtitlesDisabled.value,
                    subtitleLanguage = heldSubtitleLanguage.value,
                    resizeMode = _resizeMode.value,
                ),
            )
        }

        /**
         * Restores the last saved session after a process death: held preferences
         * plus the request. The player itself is built by play(); the saved
         * position is sought once it is ready.
         */
        fun restoreSession(): PlaybackRequest? {
            val saved = sessionStore.load() ?: return null
            _playbackSpeed.value = saved.speed
            _qualityLimit.value = saved.qualityHeight?.let { QualityLimit(it) }
            heldSubtitlesDisabled.value = saved.subtitlesDisabled
            heldSubtitleLanguage.value = saved.subtitleLanguage
            _resizeMode.value = saved.resizeMode
            pendingResumePosition = saved.positionMs
            _currentStream.value = saved.request.selectedStream
            _currentPlaybackRequest.value = saved.request
            return saved.request
        }

        override fun pause() {
            player?.pause()
        }

        override fun seekTo(ms: Long) {
            player?.seekTo(ms)
        }

        override fun release() {
            keepAliveReleaseJob?.cancel()
            keepAliveReleaseJob = null
            player?.release()
            player = null
        }

        /**
         * Leaves the player route without a teardown: pauses, persists the position
         * and releases only after [KEEP_ALIVE_MS]. Coming back to the same stream
         * within that window hits the single-start guard in [play] and resumes
         * instead of rebuilding the pipeline.
         */
        fun leavePlayer() {
            keepAliveReleaseJob?.cancel()
            player?.pause()
            saveSessionPosition()
            keepAliveReleaseJob =
                keepAliveScope.launch {
                    delay(KEEP_ALIVE_MS)
                    release()
                }
        }

        override fun stop() {
            release()
            _currentStream.value = null
            _currentPlaybackRequest.value = null
            sessionStore.clear()
        }
    }

/**
 * Dispose decision for PlayerScreen: true only while [request] is still the active
 * request, so a controller-side rebuild (source switch, subtitle attach) is never
 * mistaken for leaving the screen.
 */
internal fun Media3PlayerController.isActiveRequest(request: PlaybackRequest): Boolean = currentPlaybackRequest.value == request

/** Manual source switch (T5): rebuilds on another detected source, preserving position. */
fun Media3PlayerController.switchSource(sourceIndex: Int) {
    val request = currentPlaybackRequest.value ?: return
    if (sourceIndex !in request.sources.indices || sourceIndex == request.selectedSourceIndex) return
    logPlaybackEvent(
        "Source switch",
        mapOf("from" to request.selectedStream.url, "to" to request.sources[sourceIndex].url),
    )
    rebuildPreservingPlayback { it.copy(selectedSourceIndex = sourceIndex) }
}

private fun Media3PlayerController.rebuildPreservingPlayback(update: (PlaybackRequest) -> PlaybackRequest) {
    val current = currentPlayer()
    val position = current?.currentPosition ?: 0L
    val wasPlaying = current?.playWhenReady == true
    play(update(currentPlaybackRequest.value ?: return))
    currentPlayer()?.let {
        it.seekTo(position)
        it.playWhenReady = wasPlaying
    }
}

/**
 * Routes request headers per URL: subtitle requests receive only their own allowlisted
 * headers; video credentials stay on media/manifest/segment requests, never subtitles.
 */
internal object PlaybackRequestHeaderRouter {
    /** One client for all playback requests, so connections and HTTP/2 streams are reused. */
    private val httpClient: OkHttpClient by lazy { OkHttpClient.Builder().build() }

    @Suppress("LongParameterList") // one optional hook per concern; a parameter object would obscure it
    fun dataSourceFactory(
        stream: StreamUrl,
        subtitles: List<SubtitleTrack>,
        sourcePageUrl: String? = null,
        userAgent: String? = null,
        onRequestHeaders: ((Uri, Map<String, String>) -> Unit)? = null,
        upstream: ((String?) -> HttpDataSource.Factory)? = null,
        siblingUrls: List<String> = emptyList(),
        onDiagnostic: ((String, Map<String, String>) -> Unit)? = null,
    ): DataSource.Factory {
        val upstreamFactory =
            upstream?.invoke(userAgent)
                ?: OkHttpDataSource.Factory(httpClient).apply {
                    userAgent?.let { setUserAgent(it) }
                }
        val isHls =
            stream.format == StreamFormat.HLS || stream.url.substringBefore('?').endsWith(".m3u8", true)
        val source: DataSource.Factory =
            if (isHls) {
                HlsAudioCompanionDataSourceFactory(upstreamFactory, stream.url, siblingUrls, onDiagnostic)
            } else {
                upstreamFactory
            }
        return ResolvingDataSource.Factory(source) { dataSpec ->
            val headers = headersForRequest(dataSpec.uri, stream.headers, subtitles, sourcePageUrl)
            val sent = if (isSubtitleRequest(dataSpec.uri, subtitles)) headers else withBrowserDefaults(dataSpec.uri, headers)
            onRequestHeaders?.invoke(dataSpec.uri, sent)
            dataSpec.buildUpon().setHttpRequestHeaders(sent).build()
        }
    }

    internal fun isSubtitleRequest(
        uri: Uri,
        subtitles: List<SubtitleTrack>,
    ): Boolean {
        val requestedUrl = uri.normalizeScheme().toString()
        return subtitles.any { Uri.parse(it.url).normalizeScheme().toString() == requestedUrl }
    }

    /**
     * Adds the fetch headers a browser sends with a cross-origin media request (Accept-Language and
     * Sec-Fetch-*), only when the captured set does not already carry them. WebView adds these below
     * shouldInterceptRequest, so the sniffer never sees them.
     */
    internal fun withBrowserDefaults(
        uri: Uri,
        headers: Map<String, String>,
    ): Map<String, String> {
        val out = headers.toMutableMap()

        fun absent(name: String) = out.keys.none { it.equals(name, ignoreCase = true) }
        if (absent("Accept-Language")) out["Accept-Language"] = acceptLanguage()
        if (absent("Sec-Fetch-Mode")) out["Sec-Fetch-Mode"] = "cors"
        if (absent("Sec-Fetch-Dest")) out["Sec-Fetch-Dest"] = "empty"
        if (absent("Sec-Fetch-Site")) out["Sec-Fetch-Site"] = fetchSite(uri, out)
        return out
    }

    private fun acceptLanguage(): String {
        val locale = Locale.getDefault()
        val tag = locale.toLanguageTag()
        val parts = mutableListOf(tag)
        if (locale.language != tag) parts += "${locale.language};q=0.9"
        if (locale.language != "en") parts += "en;q=0.8"
        return parts.joinToString(",")
    }

    private fun fetchSite(
        uri: Uri,
        headers: Map<String, String>,
    ): String {
        val initiator =
            headers.entries.firstOrNull { it.key.equals("Origin", true) || it.key.equals("Referer", true) }?.value
        val from = initiator?.let { Uri.parse(it).host }.orEmpty().lowercase()
        val to = uri.host.orEmpty().lowercase()

        fun site(host: String) = host.split('.').takeLast(2).joinToString(".")
        return when {
            from.isEmpty() -> "none"
            from == to -> "same-origin"
            site(from) == site(to) -> "same-site"
            else -> "cross-site"
        }
    }

    internal fun headersForRequest(
        uri: Uri,
        streamHeaders: Map<String, String>,
        subtitles: List<SubtitleTrack>,
        sourcePageUrl: String? = null,
    ): Map<String, String> {
        val requestedUrl = uri.normalizeScheme().toString()
        val subtitle =
            subtitles.firstOrNull {
                Uri.parse(it.url).normalizeScheme().toString() == requestedUrl
            }
        if (subtitle != null) {
            return subtitle.requestHeaders.filterKeys { it.lowercase() in SAFE_SUBTITLE_HEADER_NAMES }
        }
        val headers =
            streamHeaders.filterKeys {
                !it.equals("Range", ignoreCase = true) &&
                    !it.equals("Accept-Encoding", ignoreCase = true)
            }.toMutableMap()
        // Referer from the source page when the sniffer did not capture one.
        if (headers.keys.none { it.equals("Referer", ignoreCase = true) } && !sourcePageUrl.isNullOrBlank()) {
            headers["Referer"] = sourcePageUrl
        }
        // WebView cookies for this host when the stream carries none.
        if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            runCatching { android.webkit.CookieManager.getInstance().getCookie(uri.toString()) }
                .getOrNull()?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        }
        return headers
    }

    private val SAFE_SUBTITLE_HEADER_NAMES =
        setOf(
            "accept",
            "accept-language",
            "cache-control",
            "pragma",
            "user-agent",
            "origin",
            "referer",
        )
}

private const val MAX_LOGGED_MEDIA_REQUESTS = 12
private const val MAX_CAUSE_DEPTH = 6
private const val HTTP_FORBIDDEN = 403
private const val MAX_LOGGED_BODY_CHARS = 300

/**
 * Diagnostic view of the headers a media request is sent with. Cookie values are never
 * logged, only whether one was attached.
 */
internal fun describeRequestHeaders(
    uri: Uri,
    headers: Map<String, String>,
): Map<String, String> {
    fun valueOf(name: String): String = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: "(none)"
    return mapOf(
        "url" to uri.toString(),
        "headerNames" to headers.keys.sorted().joinToString(","),
        "referer" to valueOf("Referer"),
        "origin" to valueOf("Origin"),
        "userAgentHeader" to valueOf("User-Agent"),
        "cookieAttached" to headers.keys.any { it.equals("Cookie", ignoreCase = true) }.toString(),
    )
}

/** Walks the cause chain of a playback failure and records the HTTP details when present. */
internal fun describePlaybackFailure(error: PlaybackException): Map<String, String> {
    val out = linkedMapOf<String, String>()
    var cause: Throwable? = error.cause
    var depth = 0
    while (cause != null && depth < MAX_CAUSE_DEPTH) {
        out["cause$depth"] = "${cause.javaClass.name}: ${cause.message.orEmpty()}"
        if (cause is HttpDataSource.HttpDataSourceException) {
            out.putAll(describeHttpFailure(cause))
        }
        cause = cause.cause
        depth++
    }
    return out
}

/** The first HTTP status failure in the cause chain, if any. */
internal fun failingRequestOf(error: PlaybackException): HttpDataSource.InvalidResponseCodeException? {
    var cause: Throwable? = error.cause
    var depth = 0
    while (cause != null && depth < MAX_CAUSE_DEPTH) {
        if (cause is HttpDataSource.InvalidResponseCodeException) return cause
        cause = cause.cause
        depth++
    }
    return null
}

private fun describeHttpFailure(e: HttpDataSource.HttpDataSourceException): Map<String, String> {
    val out = linkedMapOf<String, String>()
    describeRequestHeaders(e.dataSpec.uri, e.dataSpec.httpRequestHeaders).forEach { (k, v) -> out["failing.$k"] = v }
    if (e is HttpDataSource.InvalidResponseCodeException) {
        out["httpStatus"] = e.responseCode.toString()
        out["httpStatusMessage"] = e.responseMessage.orEmpty()
        out["responseBody"] = String(e.responseBody, Charsets.UTF_8).take(MAX_LOGGED_BODY_CHARS).replace('\n', ' ')
        val fields = e.headerFields
        out["responseSetCookiePresent"] = fields.keys.any { it.equals("Set-Cookie", ignoreCase = true) }.toString()
        out["responseHeaders"] =
            fields
                .filterKeys { it != null && !it.equals("Set-Cookie", ignoreCase = true) }
                .entries
                .joinToString("; ") { "${it.key}=${it.value.joinToString(",")}" }
    }
    return out
}

/** Builds the Media3 [MediaSource] for a request: format, DRM config, external subtitles. */
internal object PlaybackMediaSources {
    fun build(
        request: PlaybackRequest,
        drmLicenseUrl: String?,
        userAgent: String? = null,
        onRequestHeaders: ((Uri, Map<String, String>) -> Unit)? = null,
        upstream: ((String?) -> HttpDataSource.Factory)? = null,
        onDiagnostic: ((String, Map<String, String>) -> Unit)? = null,
    ): MediaSource {
        val stream = request.selectedStream
        val dataSourceFactory =
            PlaybackRequestHeaderRouter.dataSourceFactory(
                stream,
                request.subtitles,
                request.sourcePageUrl,
                userAgent,
                onRequestHeaders,
                upstream,
                request.sources.map { it.url },
                onDiagnostic,
            )
        val subtitleConfigurations =
            request.subtitles.map { track ->
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                    .setMimeType(track.mimeType)
                    .setLanguage(track.language)
                    .setLabel(track.label)
                    .build()
            }
        val mediaItem =
            MediaItem.Builder()
                .setUri(stream.url)
                .apply {
                    when (effectiveFormat(stream)) {
                        StreamFormat.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                        StreamFormat.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                        else -> Unit
                    }
                    if (subtitleConfigurations.isNotEmpty()) {
                        setSubtitleConfigurations(subtitleConfigurations)
                    }
                    val effectiveLicenseUrl = drmLicenseUrl ?: stream.drmLicenseUrl
                    if (effectiveLicenseUrl != null) {
                        // License-request headers stay on the DRM config, distinct from the
                        // stream headers applied to media requests by the data source.
                        setDrmConfiguration(
                            MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                                .setLicenseUri(effectiveLicenseUrl)
                                .setLicenseRequestHeaders(stream.drmLicenseRequestHeaders)
                                .build(),
                        )
                    }
                }.build()
        return DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
    }

    /**
     * The sniffer label wins when present; an extension-less tokenized URL labeled
     * UNKNOWN is inferred from the URL text instead of being parsed as progressive.
     */
    private fun effectiveFormat(stream: StreamUrl): StreamFormat {
        if (stream.format != StreamFormat.UNKNOWN) return stream.format
        val path = stream.url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            ".m3u8" in path -> StreamFormat.HLS
            ".mpd" in path -> StreamFormat.DASH
            else -> StreamFormat.UNKNOWN
        }
    }
}
