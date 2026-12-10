package com.alraad.feature.browser.sniffer

/** One quality variant listed inside an HLS master playlist. */
data class StreamVariant(
    val url: String,
    val bandwidth: Long? = null,
    val resolution: String? = null,
)

/** Result of parsing an HLS playlist: master with variants, or a media playlist. */
data class ParsedM3u8(
    val isMaster: Boolean,
    val variants: List<StreamVariant> = emptyList(),
)

/**
 * Parses HLS playlists (RFC 8216). A master playlist lists its variants with
 * `#EXT-X-STREAM-INF` lines; each variant's URI follows on the next line and
 * may be relative, so it is resolved against the playlist URL. Anything
 * without a variant line is a media playlist, not a master.
 */
object M3u8Parser {
    private val bandwidthPattern = Regex("BANDWIDTH=(\\d+)")
    private val resolutionPattern = Regex("RESOLUTION=(\\d+x\\d+)")

    fun parse(
        playlistUrl: String,
        content: String,
    ): ParsedM3u8 {
        val variants = mutableListOf<StreamVariant>()
        val lines = content.lines().map { it.trim() }
        var index = 0
        while (index < lines.size) {
            val line = lines[index]
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bandwidth = bandwidthPattern.find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()
                val resolution = resolutionPattern.find(line)?.groupValues?.getOrNull(1)
                val uri = lines.drop(index + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                if (uri != null) {
                    resolve(playlistUrl, uri)?.let { absolute ->
                        variants += StreamVariant(url = absolute, bandwidth = bandwidth, resolution = resolution)
                    }
                }
            }
            index++
        }
        return ParsedM3u8(isMaster = variants.isNotEmpty(), variants = variants)
    }

    private fun resolve(
        playlistUrl: String,
        uri: String,
    ): String? =
        runCatching {
            val base = java.net.URI(playlistUrl)
            base.resolve(uri).toString()
        }.getOrNull()
}
