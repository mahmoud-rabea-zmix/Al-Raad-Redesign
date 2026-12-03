package com.alraad.feature.player.impl

import android.net.Uri
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Pure playlist helpers for pairing a video-only HLS media playlist with its separate audio
 * rendition. Sites often expose the video chunklist and the audio chunklist as separate requests,
 * so a captured video chunklist plays silently unless its audio is declared next to it.
 */
internal object HlsAudioCompanion {
    private const val DEFAULT_BANDWIDTH = 2_000_000
    private const val FALLBACK_GROUP = "alraad-audio"
    const val STREAM_INF = "#EXT-X-STREAM-INF:"
    private const val MEDIA = "#EXT-X-MEDIA:"
    private val audioExtensions = listOf(".aac", ".m4a", ".mp3", ".ac3", ".ec3")
    private val groupIdRegex = Regex("GROUP-ID=\"([^\"]*)\"")
    private val uriRegex = Regex("URI=\"([^\"]*)\"")
    val audioRegex = Regex("AUDIO=\"([^\"]*)\"")

    fun isMultivariant(text: String): Boolean = text.contains("#EXT-X-STREAM-INF")

    fun isMediaPlaylist(text: String): Boolean = text.contains("#EXTINF") && !isMultivariant(text)

    fun pathOf(url: String): String = url.substringBefore('?')

    fun resolve(
        base: String,
        reference: String,
    ): String = runCatching { URI(pathOf(base)).resolve(reference).toString() }.getOrDefault(reference)

    /** A media playlist whose segments are audio-only files, or whose own path says audio. */
    fun looksLikeAudioPlaylist(
        text: String,
        url: String,
    ): Boolean {
        if (!isMediaPlaylist(text)) return false
        val segments =
            text.lines().map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { pathOf(it).lowercase() }
        val byExtension =
            segments.isNotEmpty() && segments.all { s -> audioExtensions.any { s.endsWith(it) } }
        return byExtension || pathOf(url).lowercase().contains("audio")
    }

    /** The master's audio rendition declarations, with their URIs made absolute. */
    fun audioRenditionLines(
        master: String,
        masterUrl: String,
    ): List<String> =
        master.lines().map { it.trim() }
            .filter { it.startsWith(MEDIA) && it.contains("TYPE=AUDIO") && uriRegex.containsMatchIn(it) }
            .map { line -> uriRegex.replace(line) { "URI=\"" + resolve(masterUrl, it.groupValues[1]) + "\"" } }

    /** The master's variant attributes for the variant that points at [videoUrl], if it lists one. */
    fun matchingVariantAttrs(
        master: String,
        masterUrl: String,
        videoUrl: String,
    ): String? {
        val lines = master.lines().map { it.trim() }
        return lines.indices.firstNotNullOfOrNull { i ->
            val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            lines[i].removePrefix(STREAM_INF).takeIf {
                lines[i].startsWith(STREAM_INF) && uri != null &&
                    pathOf(resolve(masterUrl, uri)) == pathOf(videoUrl)
            }
        }
    }

    fun fallbackAudioLine(audioUrl: String): String =
        "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"$FALLBACK_GROUP\",NAME=\"Audio\"," +
            "DEFAULT=YES,AUTOSELECT=YES,URI=\"$audioUrl\""

    /** A master playlist that offers [videoUrl] as its one variant together with the audio group. */
    fun synthesize(
        videoUrl: String,
        audioLines: List<String>,
        variantAttrs: String?,
    ): String {
        val groups = audioLines.mapNotNull { groupIdRegex.find(it)?.groupValues?.get(1) }
        val wanted = variantAttrs?.let { audioRegex.find(it)?.groupValues?.get(1) }
        val group = wanted?.takeIf { it in groups } ?: groups.firstOrNull() ?: FALLBACK_GROUP
        val media = audioLines.filter { groupIdRegex.find(it)?.groupValues?.get(1) == group }
        val attrs = variantAttrs ?: "BANDWIDTH=$DEFAULT_BANDWIDTH"
        val withGroup =
            if (audioRegex.containsMatchIn(attrs)) {
                audioRegex.replace(attrs) { "AUDIO=\"$group\"" }
            } else {
                "$attrs,AUDIO=\"$group\""
            }
        return (listOf("#EXTM3U") + media + "$STREAM_INF$withGroup" + videoUrl).joinToString("\n") + "\n"
    }

    /**
     * Every variant of [master] with the audio group added to each, so the player can switch
     * between qualities the way the site's own player does. URIs are made absolute, and the
     * variant matching [videoUrl] is appended when the master omits it. Null when the master
     * declares no usable audio rendition.
     */
    fun synthesizeAll(
        master: String,
        masterUrl: String,
        videoUrl: String,
    ): String? {
        val selectedPath = pathOf(videoUrl)
        val audio = audioRenditionLines(master, masterUrl).filterNot { it.contains(selectedPath) }
        if (audio.isEmpty()) return null
        val groups = audio.mapNotNull { groupIdRegex.find(it)?.groupValues?.get(1) }
        val group = groups.firstOrNull() ?: FALLBACK_GROUP
        val media = audio.filter { groupIdRegex.find(it)?.groupValues?.get(1) == group }
        val variants = hlsVariantLines(master, masterUrl, videoUrl, group)
        val selected =
            if (variants.any { pathOf(it.substringAfterLast('\n')) == selectedPath }) {
                emptyList()
            } else {
                val attrs = ensureAudioGroup("BANDWIDTH=$DEFAULT_BANDWIDTH", group)
                listOf("$STREAM_INF$attrs\n$videoUrl")
            }
        return (listOf("#EXTM3U") + media + variants + selected).joinToString("\n") + "\n"
    }
}

/**
 * Wraps the playback data source. The first load of [selectedUrl] is read in full; when it is a
 * video media playlist and a companion audio rendition is found (the master playlist next to it,
 * or a captured audio playlist), ExoPlayer is handed a master playlist that declares both, so the
 * stream plays with sound. Every later request, including the real playlist reload, passes through.
 */
internal class HlsAudioCompanionDataSourceFactory(
    private val upstream: DataSource.Factory,
    private val selectedUrl: String,
    private val siblingUrls: List<String>,
    private val onEvent: ((String, Map<String, String>) -> Unit)?,
) : DataSource.Factory {
    private val armed = AtomicBoolean(true)

    override fun createDataSource(): DataSource = Source()

    private inner class Source : DataSource {
        private val network = upstream.createDataSource()
        private var current: DataSource = network

        override fun addTransferListener(transferListener: TransferListener) {
            network.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val replacement =
                if (dataSpec.uri.toString() == selectedUrl && armed.compareAndSet(true, false)) {
                    intercept(dataSpec)
                } else {
                    null
                }
            current = replacement ?: network
            return current.open(dataSpec)
        }

        override fun read(
            buffer: ByteArray,
            offset: Int,
            length: Int,
        ): Int = current.read(buffer, offset, length)

        override fun getUri(): Uri? = current.uri

        override fun getResponseHeaders(): Map<String, List<String>> = current.responseHeaders

        override fun close() {
            try {
                current.close()
            } finally {
                current = network
            }
        }
    }

    private fun intercept(dataSpec: DataSpec): DataSource =
        try {
            ByteArrayDataSource(playlistFor(dataSpec))
        } catch (e: IOException) {
            armed.set(true)
            throw e
        }

    private fun playlistFor(dataSpec: DataSpec): ByteArray {
        val bytes = readAll(upstream, dataSpec)
        val text = String(bytes, Charsets.UTF_8)
        val isMedia = HlsAudioCompanion.isMediaPlaylist(text)
        val selectedIsAudio = HlsAudioCompanion.looksLikeAudioPlaylist(text, selectedUrl)
        val merged = if (isMedia && !selectedIsAudio) findCompanion(dataSpec) else null
        val outcome =
            when {
                !isMedia -> "not a media playlist"
                selectedIsAudio -> "selected playlist is audio-only"
                merged != null -> "audio rendition added"
                else -> "no audio companion found"
            }
        onEvent?.invoke("HLS audio companion", mapOf("url" to selectedUrl, "outcome" to outcome))
        return merged?.toByteArray(Charsets.UTF_8) ?: bytes
    }

    private fun findCompanion(dataSpec: DataSpec): String? {
        val captured = probeForCompanion(capturedSiblings(), dataSpec)
        val viaCapture = captured.master ?: captured.audioFallback?.let { fallbackMaster(it) }
        // A captured audio playlist already pairs the stream. Probing guessed master names
        // on top of it only burns failing requests (some CDNs answer unknown names with 400).
        if (viaCapture != null) return viaCapture
        val guessed = probeForCompanion(guessedMasterNames(), dataSpec)
        return guessed.master ?: guessed.audioFallback?.let { fallbackMaster(it) }
    }

    private data class ProbeOutcome(
        val master: String? = null,
        val audioFallback: String? = null,
    )

    private fun probeForCompanion(
        urls: List<String>,
        dataSpec: DataSpec,
    ): ProbeOutcome {
        var audioFallback: String? = null
        for (url in urls) {
            val text = fetchQuietly(url, dataSpec) ?: continue
            if (audioFallback == null && HlsAudioCompanion.looksLikeAudioPlaylist(text, url)) {
                audioFallback = url
            }
            masterCompanion(url, text)?.let { return ProbeOutcome(master = it, audioFallback = audioFallback) }
        }
        return ProbeOutcome(audioFallback = audioFallback)
    }

    private fun fallbackMaster(audioUrl: String): String {
        val line = HlsAudioCompanion.fallbackAudioLine(audioUrl)
        return HlsAudioCompanion.synthesize(selectedUrl, listOf(line), null)
    }

    private fun masterCompanion(
        url: String,
        text: String,
    ): String? =
        text.takeIf { HlsAudioCompanion.isMultivariant(it) }
            ?.let { HlsAudioCompanion.synthesizeAll(it, url, selectedUrl) }

    /** Captured sibling playlists, the ones in the selected playlist's directory first. */
    private fun capturedSiblings(): List<String> {
        val selectedPath = HlsAudioCompanion.pathOf(selectedUrl)
        val directory = selectedPath.substringBeforeLast('/') + "/"
        return siblingUrls
            .filter { it != selectedUrl && HlsAudioCompanion.pathOf(it).endsWith(".m3u8", true) }
            .distinct()
            .sortedByDescending { HlsAudioCompanion.pathOf(it).startsWith(directory) }
            .take(MAX_SIBLINGS)
    }

    /** The usual master names next to the selected playlist. */
    private fun guessedMasterNames(): List<String> {
        val selectedPath = HlsAudioCompanion.pathOf(selectedUrl)
        val directory = selectedPath.substringBeforeLast('/') + "/"
        val query = selectedUrl.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        return MASTER_NAMES.map { directory + it + query }
            .filter { HlsAudioCompanion.pathOf(it) != selectedPath }
    }

    private fun fetchQuietly(
        url: String,
        template: DataSpec,
    ): String? =
        try {
            val spec =
                DataSpec.Builder().setUri(url).setHttpRequestHeaders(template.httpRequestHeaders).build()
            String(readAll(upstream, spec), Charsets.UTF_8)
        } catch (e: IOException) {
            val details = mapOf("url" to url, "error" to e.javaClass.simpleName)
            onEvent?.invoke("HLS audio companion probe failed", details)
            null
        }

    private companion object {
        const val MAX_SIBLINGS = 4
        val MASTER_NAMES = listOf("playlist.m3u8", "master.m3u8", "index.m3u8", "manifest.m3u8")
    }
}

/** Reads a probe request through the upstream factory; file-level to keep the wrapper class under detekt's function budget. */
private fun readAll(
    upstream: DataSource.Factory,
    spec: DataSpec,
): ByteArray = DataSourceInputStream(upstream.createDataSource(), spec).use { it.readBytes() }

/** Every STREAM-INF variant of [master], with [group] on its attributes and an absolute URI. */
private fun hlsVariantLines(
    master: String,
    masterUrl: String,
    videoUrl: String,
    group: String,
): List<String> {
    val lines = master.lines().map { it.trim() }
    return lines.indices.mapNotNull { i ->
        if (!lines[i].startsWith(HlsAudioCompanion.STREAM_INF)) return@mapNotNull null
        val uri =
            lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                ?: return@mapNotNull null
        val resolved = HlsAudioCompanion.resolve(masterUrl, uri)
        val url =
            if (HlsAudioCompanion.pathOf(resolved) == HlsAudioCompanion.pathOf(videoUrl)) {
                videoUrl
            } else {
                resolved
            }
        val attrs = ensureAudioGroup(lines[i].removePrefix(HlsAudioCompanion.STREAM_INF), group)
        HlsAudioCompanion.STREAM_INF + attrs + "\n" + url
    }
}

/** Sets AUDIO="[group]" on variant attributes, replacing an existing AUDIO entry. */
private fun ensureAudioGroup(
    attrs: String,
    group: String,
): String =
    if (HlsAudioCompanion.audioRegex.containsMatchIn(attrs)) {
        HlsAudioCompanion.audioRegex.replace(attrs) { "AUDIO=\"$group\"" }
    } else {
        "$attrs,AUDIO=\"$group\""
    }
