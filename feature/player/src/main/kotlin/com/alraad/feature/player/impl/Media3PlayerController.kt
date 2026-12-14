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
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.ResolvingDataSource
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
import com.alraad.core.common.subtitles.SubtitleText
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings defaults for a new video: starting speed, subtitles and quality cap. */
data class PlaybackDefaults(
    val speed: Float = 1.0f,
    val subtitlesEnabled: Boolean = true,
    val quality: Media3PlayerController.QualityLimit? = null,
)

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
        private val arabicSubtitles: ArabicSubtitleProvider? = null,
    ) : PlayerController {
        private var player: ExoPlayer? = null

        /**
         * Test seam for player construction, so unit tests can force a deterministic
         * build failure instead of relying on asynchronous ExoPlayer errors. Not used
         * by production wiring (Hilt keeps the default).
         */
        internal var playerFactory: (Context) -> ExoPlayer = { ctx -> ExoPlayer.Builder(ctx).build() }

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
        data class QualityLimit(
            val maxHeight: Int,
        )

        /** Held quality cap: the menu reads it, play() re-applies it after every rebuild. */
        private val _qualityLimit = MutableStateFlow<QualityLimit?>(null)
        val qualityLimit: StateFlow<QualityLimit?> = _qualityLimit

        /** Held playback speed, re-applied after every rebuild. */
        private val _playbackSpeed = MutableStateFlow(1.0f)
        val playbackSpeed: StateFlow<Float> = _playbackSpeed

        /** Held subtitle preference, synced from the player's text selection. */
        private val heldSubtitleLanguage = MutableStateFlow<String?>(null)
        private val heldSubtitlesDisabled = MutableStateFlow(false)

        /** Held audio preference, synced from the player's audio selection. */
        private val heldAudioLanguage = MutableStateFlow<String?>(null)

        /** Arabic subtitle work runs off the playback thread and never blocks the picture. */
        private val subtitleScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Subtitle files already sent for translation, so one file is never translated twice. */
        private val translatedSubtitleSources: MutableSet<String> =
            java.util.Collections.synchronizedSet(mutableSetOf<String>())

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
            val stream = request.selectedStream
            // Single-start guard: stream selection (the nav callback) and PlayerScreen's
            // own DisposableEffect both call play() for one tap; the second call for the
            // same request must not tear down and rebuild a healthy player. A failed
            // player (error set, or player == null) always rebuilds, so tapping the
            // same stream again after a failure is a retry, not a no-op.
            if (!forceRebuild &&
                _currentPlaybackRequest.value == request &&
                player != null &&
                _playbackError.value == null
            ) {
                logger.log(DiagCategory.PLAYER, DiagLevel.DEBUG, "Play already active", mapOf("url" to stream.url))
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
                    // Presence only, never the value: tells the next
                    // diagnosis whether the player even had a cookie to send.
                    "cookie" to
                        runCatching {
                            android.webkit.CookieManager
                                .getInstance()
                                .getCookie(stream.url)
                        }.fold(
                            onSuccess = { if (it.isNullOrBlank()) "absent" else "present" },
                            onFailure = { "unknown" },
                        ),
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
            prepareArabicSubtitles(request)
        }

        private fun buildPlayer(
            request: PlaybackRequest,
            drmLicenseUrl: String?,
        ) {
            try {
                val mediaSource =
                    PlaybackMediaSources.build(
                        request = request,
                        drmLicenseUrl = drmLicenseUrl,
                        userAgent = mediaUserAgent,
                        context = context,
                    )
                player =
                    playerFactory(context).apply {
                        addListener(playerListener(request.selectedStream))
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
                            // The HTTP status behind the failure (403? 404?
                            // nothing?) — without it a "Source error" says
                            // nothing about what the server refused.
                            "httpStatus" to (httpStatusOf(error)?.toString() ?: "unknown"),
                            "cause" to (deepestCause(error)?.javaClass?.simpleName ?: "unknown"),
                        ),
                    )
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
                player.trackSelectionParameters
                    .buildUpon()
                    .setMaxVideoSize(Int.MAX_VALUE, quality?.maxHeight ?: Int.MAX_VALUE)
                    .setForceHighestSupportedBitrate(quality != null)
                    .apply {
                        if (heldSubtitlesDisabled.value) setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        heldSubtitleLanguage.value?.let { setPreferredTextLanguage(it) }
                        heldAudioLanguage.value?.let { setPreferredAudioLanguage(it) }
                    }.build()
            player.setPlaybackSpeed(_playbackSpeed.value)
        }

        /**
         * Arabic subtitles for a playback, using the files the app already captured for it.
         *
         * When the site offers Arabic, that track is selected as it is. When it does not, the first
         * captured file is translated in the background and attached as one more track, so the
         * subtitle menu lists it like any other language and turning it off is a normal selection.
         */
        @Suppress("ReturnCount")
        private fun prepareArabicSubtitles(request: PlaybackRequest) {
            val provider = arabicSubtitles ?: return
            val tracks = request.subtitles
            if (tracks.isEmpty()) return
            val offered = tracks.firstOrNull { track -> SubtitleText.isArabicTrack(track.language, track.label) }
            if (offered != null) {
                offered.language?.let { code -> if (code.isNotBlank()) preferSubtitle(code) }
                return
            }
            val source = tracks.firstOrNull { track -> track.url.startsWith("http") } ?: return
            if (!translatedSubtitleSources.add(source.url)) return
            logPlaybackEvent("Arabic subtitle queued", mapOf("url" to source.url, "label" to source.label))
            subtitleScope.launch {
                val translated = provider.arabicTrackFor(source)
                if (translated == null) {
                    logPlaybackEvent("Arabic subtitle unavailable", mapOf("url" to source.url))
                    return@launch
                }
                withContext(Dispatchers.Main) {
                    val current = _currentPlaybackRequest.value
                    if (current == null || current.sources != request.sources) return@withContext
                    if (!heldSubtitlesDisabled.value) heldSubtitleLanguage.value = translated.language
                    addExternalSubtitle(translated)
                }
            }
        }

        /** Selects a subtitle language on the live player and keeps it for rebuilds. */
        private fun preferSubtitle(language: String) {
            if (heldSubtitlesDisabled.value) return
            heldSubtitleLanguage.value = language
            val current = player ?: return
            current.trackSelectionParameters =
                current.trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(language)
                    .build()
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
                current.trackSelectionParameters
                    .buildUpon()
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

        /** Syncs the held audio preference from the player's actual audio selection. */
        fun rememberAudioSelection(player: Player) {
            val audioGroup = player.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO } ?: return
            val selected = (0 until audioGroup.length).firstOrNull { audioGroup.isTrackSelected(it) }
            heldAudioLanguage.value = selected?.let { audioGroup.getTrackFormat(it).language }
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
                    audioLanguage = heldAudioLanguage.value,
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
            heldAudioLanguage.value = saved.audioLanguage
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
            player?.release()
            player = null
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
    fun dataSourceFactory(
        stream: StreamUrl,
        subtitles: List<SubtitleTrack>,
        sourcePageUrl: String? = null,
        userAgent: String? = null,
        context: Context? = null,
    ): DataSource.Factory {
        val httpFactory =
            DefaultHttpDataSource.Factory().apply {
                userAgent?.let { setUserAgent(it) }
            }
        // A local subtitle the app built (a translated file in the cache) is a file:// URI, which
        // the HTTP source cannot open; DefaultDataSource hands that to the file source and leaves
        // every http(s) request on the header-aware factory.
        val upstreamFactory: DataSource.Factory =
            context?.let { appContext -> DefaultDataSource.Factory(appContext, httpFactory) } ?: httpFactory
        return ResolvingDataSource.Factory(upstreamFactory) { dataSpec ->
            val scheme = dataSpec.uri.scheme?.lowercase()
            if (scheme != "http" && scheme != "https") {
                dataSpec
            } else {
                val headers = headersForRequest(dataSpec.uri, stream.headers, subtitles, sourcePageUrl)
                dataSpec.buildUpon().setHttpRequestHeaders(headers).build()
            }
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
            streamHeaders
                .filterKeys {
                    !it.equals("Range", ignoreCase = true) &&
                        !it.equals("Accept-Encoding", ignoreCase = true)
                }.toMutableMap()
        // Referer from the source page when the sniffer did not capture one.
        if (headers.keys.none { it.equals("Referer", ignoreCase = true) } && !sourcePageUrl.isNullOrBlank()) {
            headers["Referer"] = sourcePageUrl
        }
        // WebView cookies for this host when the stream carries none.
        if (headers.keys.none { it.equals("Cookie", ignoreCase = true) }) {
            runCatching {
                android.webkit.CookieManager
                    .getInstance()
                    .getCookie(uri.toString())
            }.getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { headers["Cookie"] = it }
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

/** The HTTP status behind a playback failure, when the cause chain carries one. */
internal fun httpStatusOf(error: PlaybackException): Int? {
    var cause: Throwable? = error.cause
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) return cause.responseCode
        cause = cause.cause
    }
    return null
}

/** The deepest cause of a playback failure, for the error log's cause label. */
internal fun deepestCause(error: PlaybackException): Throwable? {
    var cause: Throwable? = error.cause
    while (cause?.cause != null) cause = cause.cause
    return cause
}

/** Builds the Media3 [MediaSource] for a request: format, DRM config, external subtitles. */
internal object PlaybackMediaSources {
    fun build(
        request: PlaybackRequest,
        drmLicenseUrl: String?,
        userAgent: String? = null,
        context: Context? = null,
    ): MediaSource {
        val stream = request.selectedStream
        val dataSourceFactory =
            PlaybackRequestHeaderRouter.dataSourceFactory(
                stream = stream,
                subtitles = request.subtitles,
                sourcePageUrl = request.sourcePageUrl,
                userAgent = userAgent,
                context = context,
            )
        val subtitleConfigurations =
            request.subtitles.map { track ->
                MediaItem.SubtitleConfiguration
                    .Builder(Uri.parse(track.url))
                    .setMimeType(track.mimeType)
                    .setLanguage(track.language)
                    .setLabel(track.label)
                    .build()
            }
        val mediaItem =
            MediaItem
                .Builder()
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
                            MediaItem.DrmConfiguration
                                .Builder(C.WIDEVINE_UUID)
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
        val path =
            stream.url
                .substringBefore('?')
                .substringBefore('#')
                .lowercase()
        return when {
            ".m3u8" in path -> StreamFormat.HLS
            ".mpd" in path -> StreamFormat.DASH
            else -> StreamFormat.UNKNOWN
        }
    }
}
