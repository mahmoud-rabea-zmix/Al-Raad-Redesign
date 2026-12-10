package com.alraad.feature.player.impl

import android.content.Context
import com.alraad.core.common.contracts.PlaybackRequest
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.core.common.contracts.SubtitleTrack
import org.json.JSONArray
import org.json.JSONObject

/** Last playback, restored after the process dies while the player route is on screen. */
data class SavedPlaybackSession(
    val request: PlaybackRequest,
    val positionMs: Long,
    val speed: Float,
    val qualityHeight: Int?,
    val subtitlesDisabled: Boolean,
    val subtitleLanguage: String?,
    val resizeMode: Int,
    val audioLanguage: String? = null,
)

/**
 * Persists the last playback in SharedPreferences (plain JSON, no new module
 * dependency). A corrupt entry is dropped, never crash-restored.
 */
@Suppress("TooManyFunctions", "ReturnCount")
internal class PlaybackSessionStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var lastSaved: SavedPlaybackSession? = null

    fun save(session: SavedPlaybackSession) {
        lastSaved = session
        prefs.edit().putString(KEY_SESSION, encode(session)).apply()
    }

    /** Updates only the position of the saved session; a no-op when nothing was saved. */
    fun savePosition(positionMs: Long) {
        val current = lastSaved ?: load() ?: return
        save(current.copy(positionMs = positionMs))
    }

    fun load(): SavedPlaybackSession? {
        lastSaved?.let { return it }
        val raw = prefs.getString(KEY_SESSION, null) ?: return null
        return runCatching { decode(raw) }.getOrNull()?.also { lastSaved = it }
    }

    fun clear() {
        lastSaved = null
        prefs.edit().remove(KEY_SESSION).apply()
    }

    private fun encode(session: SavedPlaybackSession): String {
        val root = JSONObject()
        root.put("positionMs", session.positionMs)
        root.put("speed", session.speed.toDouble())
        if (session.qualityHeight != null) root.put("qualityHeight", session.qualityHeight)
        root.put("subtitlesDisabled", session.subtitlesDisabled)
        if (session.subtitleLanguage != null) root.put("subtitleLanguage", session.subtitleLanguage)
        if (session.audioLanguage != null) root.put("audioLanguage", session.audioLanguage)
        root.put("resizeMode", session.resizeMode)
        val request = session.request
        val requestJson = JSONObject()
        requestJson.put("selectedSourceIndex", request.selectedSourceIndex)
        if (request.sourcePageUrl != null) requestJson.put("sourcePageUrl", request.sourcePageUrl)
        if (request.sourceTabId != null) requestJson.put("sourceTabId", request.sourceTabId)
        requestJson.put("sources", JSONArray(request.sources.map { encodeStream(it) }))
        requestJson.put("subtitles", JSONArray(request.subtitles.map { encodeSubtitle(it) }))
        root.put("request", requestJson)
        return root.toString()
    }

    private fun encodeStream(stream: StreamUrl): JSONObject {
        val json = JSONObject()
        json.put("url", stream.url)
        json.put("format", stream.format.name)
        json.put("source", stream.source.name)
        json.put("headers", JSONObject(stream.headers))
        if (stream.size != null) json.put("size", stream.size)
        if (stream.drmLicenseUrl != null) json.put("drmLicenseUrl", stream.drmLicenseUrl)
        json.put("drmLicenseRequestHeaders", JSONObject(stream.drmLicenseRequestHeaders))
        return json
    }

    private fun encodeSubtitle(track: SubtitleTrack): JSONObject {
        val json = JSONObject()
        json.put("id", track.id)
        json.put("url", track.url)
        json.put("mimeType", track.mimeType)
        if (track.language != null) json.put("language", track.language)
        json.put("label", track.label)
        json.put("sourcePageUrl", track.sourcePageUrl)
        json.put("sourceTabId", track.sourceTabId)
        json.put("requestHeaders", JSONObject(track.requestHeaders))
        return json
    }

    private fun decode(raw: String): SavedPlaybackSession {
        val root = JSONObject(raw)
        val requestJson = root.getJSONObject("request")
        val sources =
            requestJson.getJSONArray("sources").let { array ->
                List(array.length()) { decodeStream(array.getJSONObject(it)) }
            }
        val subtitles =
            requestJson.getJSONArray("subtitles").let { array ->
                List(array.length()) { decodeSubtitle(array.getJSONObject(it)) }
            }
        val request =
            PlaybackRequest(
                sources = sources,
                selectedSourceIndex = requestJson.optInt("selectedSourceIndex", 0),
                subtitles = subtitles,
                sourcePageUrl = requestJson.optString("sourcePageUrl", null),
                sourceTabId = requestJson.optString("sourceTabId", null),
            )
        return SavedPlaybackSession(
            request = request,
            positionMs = root.optLong("positionMs", 0L),
            speed = root.optDouble("speed", 1.0).toFloat(),
            qualityHeight = if (root.has("qualityHeight")) root.optInt("qualityHeight") else null,
            subtitlesDisabled = root.optBoolean("subtitlesDisabled", false),
            subtitleLanguage = root.optString("subtitleLanguage", null),
            audioLanguage = root.optString("audioLanguage", null),
            resizeMode = root.optInt("resizeMode", androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT),
        )
    }

    private fun decodeStream(json: JSONObject): StreamUrl =
        StreamUrl(
            url = json.getString("url"),
            format =
                runCatching { StreamFormat.valueOf(json.optString("format", "UNKNOWN")) }
                    .getOrDefault(StreamFormat.UNKNOWN),
            source =
                runCatching { StreamSource.valueOf(json.optString("source", "NETWORK")) }
                    .getOrDefault(StreamSource.NETWORK),
            headers = json.optJSONObject("headers")?.stringMap().orEmpty(),
            size = if (json.has("size")) json.optLong("size") else null,
            drmLicenseUrl = json.optString("drmLicenseUrl", null),
            drmLicenseRequestHeaders = json.optJSONObject("drmLicenseRequestHeaders")?.stringMap().orEmpty(),
        )

    private fun decodeSubtitle(json: JSONObject): SubtitleTrack =
        SubtitleTrack(
            id = json.optString("id", json.getString("url")),
            url = json.getString("url"),
            mimeType = json.optString("mimeType", "text/vtt"),
            language = json.optString("language", null),
            label = json.optString("label", json.getString("url")),
            sourcePageUrl = json.optString("sourcePageUrl", ""),
            sourceTabId = json.optString("sourceTabId", ""),
            requestHeaders = json.optJSONObject("requestHeaders")?.stringMap().orEmpty(),
        )

    private fun JSONObject.stringMap(): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val keys = keys()
        while (keys.hasNext()) {
            val key = keys.next()
            map[key] = optString(key, "")
        }
        return map
    }

    private companion object {
        const val PREFS_NAME = "alraad_playback_session"
        const val KEY_SESSION = "session"
    }
}
