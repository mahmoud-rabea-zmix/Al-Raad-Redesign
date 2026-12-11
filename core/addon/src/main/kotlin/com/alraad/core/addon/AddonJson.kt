package com.alraad.core.addon

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Parsing for repository files, plugin lists and everything an add-on returns.
 *
 * Add-ons are written by hand, so the readers here accept the shapes people actually write: a bare
 * array or an object that wraps it, `items` or `rows`, a year as a number or as text. Unknown keys
 * are ignored rather than fatal.
 */
@Suppress("TooManyFunctions")
object AddonJson {
    val json: Json =
        Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

    private val repositorySerializer = AddonRepositoryManifest.serializer()
    private val catalogSerializer = ListSerializer(AddonCatalogEntry.serializer())
    private val itemsSerializer = ListSerializer(AddonItem.serializer())
    private val stringsSerializer = ListSerializer(String.serializer())
    private val headersSerializer = MapSerializer(String.serializer(), String.serializer())

    private val TITLE_KEYS = listOf("title", "name")
    private val URL_KEYS = listOf("url", "link", "href")
    private val POSTER_KEYS = listOf("poster", "image", "thumbnail", "posterUrl")
    private val DESCRIPTION_KEYS = listOf("description", "summary", "overview")
    private val LABEL_KEYS = listOf("label", "name", "title")
    private val QUALITY_KEYS = listOf("quality", "resolution")
    private val FORMAT_KEYS = listOf("format", "type")
    private val ROW_KEYS = listOf("rows", "sections")
    private val ITEM_KEYS = listOf("items", "list", "entries")
    private val EPISODE_KEYS = listOf("episodes", "items", "chapters")
    private val STREAM_KEYS = listOf("streams", "sources", "links", "items")

    /** A repository file needs a name and at least one plugin list to be usable. */
    fun parseRepository(text: String): AddonRepositoryManifest? =
        runCatching { json.decodeFromString(repositorySerializer, text) }
            .getOrNull()
            ?.takeIf { it.name.isNotBlank() && it.pluginLists.isNotEmpty() }

    fun parseCatalog(text: String): List<AddonCatalogEntry>? = runCatching { json.decodeFromString(catalogSerializer, text) }.getOrNull()

    fun parseItems(text: String): List<AddonItem>? = runCatching { json.decodeFromString(itemsSerializer, text) }.getOrNull()

    /** The home rows an add-on built: a bare array of rows, or an object holding `rows`/`sections`. */
    fun parseHomeRows(text: String): List<AddonHomeRow>? = element(text)?.let { rowsOf(it) }?.filter { it.items.isNotEmpty() }

    /** The detail page of one item. */
    fun parseDetail(text: String): AddonDetail? = (element(text) as? JsonObject)?.let { detailOf(it) }

    /** The stream links an add-on returned, before the app checks where they point. */
    fun parseStreams(text: String): List<AddonStreamLink>? = element(text)?.let { streamsOf(it) }

    /** True when the add-on answered that it has no such function, rather than that it failed. */
    fun isMissingFunction(text: String): Boolean {
        val body = element(text) as? JsonObject ?: return false
        return (body["missing"] as? JsonPrimitive)?.booleanOrNull == true
    }

    fun encodeCatalog(catalog: List<AddonCatalogEntry>): String = json.encodeToString(catalogSerializer, catalog)

    fun encodeHosts(hosts: List<String>): String = json.encodeToString(stringsSerializer, hosts)

    fun decodeHosts(text: String): List<String> =
        if (text.isBlank()) emptyList() else runCatching { json.decodeFromString(stringsSerializer, text) }.getOrDefault(emptyList())

    fun parseHeaders(text: String): Map<String, String> =
        if (text.isBlank()) emptyMap() else runCatching { json.decodeFromString(headersSerializer, text) }.getOrDefault(emptyMap())

    /** A JSON string literal, so text from a page can never break the bridge's own JSON. */
    fun quoted(value: String): String = JsonPrimitive(value).toString()

    /** The message inside an add-on's `{"error": "..."}` answer, if that is what it sent. */
    fun errorMessage(text: String): String? =
        runCatching { (json.parseToJsonElement(text).jsonObject["error"] as? JsonPrimitive)?.content }.getOrNull()

    private fun element(text: String): JsonElement? = runCatching { json.parseToJsonElement(text) }.getOrNull()

    private fun rowsOf(root: JsonElement): List<AddonHomeRow>? =
        when (root) {
            is JsonArray -> root.mapNotNull { rowOf(it) }
            // `{rows:[...]}` wraps rows; anything else that is an object is one row on its own.
            is JsonObject -> root.array(ROW_KEYS)?.mapNotNull { rowOf(it) } ?: listOfNotNull(rowOf(root))
            else -> null
        }

    private fun rowOf(element: JsonElement): AddonHomeRow? {
        val body = element as? JsonObject ?: return null
        // A row without a title still counts: the screen shows the add-on's name instead.
        return AddonHomeRow(
            title = body.text(TITLE_KEYS).orEmpty(),
            items = body.array(ITEM_KEYS)?.mapNotNull { itemOf(it) }.orEmpty(),
        )
    }

    private fun itemOf(element: JsonElement): AddonItem? {
        val body = element as? JsonObject ?: return null
        val title = body.text(TITLE_KEYS)
        val url = body.text(URL_KEYS)
        return if (title == null || url == null) {
            null
        } else {
            AddonItem(
                title = title,
                url = url,
                poster = body.text(POSTER_KEYS),
                year = body.text(YEAR_KEYS),
                description = body.text(DESCRIPTION_KEYS),
            )
        }
    }

    private fun detailOf(root: JsonObject): AddonDetail? {
        val body = (root["detail"] as? JsonObject) ?: (root["show"] as? JsonObject) ?: root
        return body.text(TITLE_KEYS)?.let { title ->
            AddonDetail(
                title = title,
                url = body.text(URL_KEYS),
                poster = body.text(POSTER_KEYS),
                description = body.text(DESCRIPTION_KEYS),
                year = body.text(YEAR_KEYS),
                genres = body.strings("genres"),
                episodes = body.array(EPISODE_KEYS)?.mapNotNull { episodeOf(it) }.orEmpty(),
            )
        }
    }

    private fun episodeOf(element: JsonElement): AddonEpisode? {
        val body = element as? JsonObject ?: return null
        val title = body.text(TITLE_KEYS)
        val url = body.text(URL_KEYS)
        return if (title == null || url == null) {
            null
        } else {
            AddonEpisode(
                title = title,
                url = url,
                season = body.number(SEASON_KEYS),
                episode = body.number(EPISODE_NUMBER_KEYS),
                poster = body.text(POSTER_KEYS),
            )
        }
    }

    private fun streamsOf(root: JsonElement): List<AddonStreamLink>? =
        when (root) {
            is JsonArray -> root.mapNotNull { streamOf(it) }
            is JsonObject -> (root.array(STREAM_KEYS)?.toList() ?: listOf(root)).mapNotNull { streamOf(it) }
            else -> null
        }

    private fun streamOf(element: JsonElement): AddonStreamLink? =
        when (element) {
            is JsonObject -> streamOfObject(element)
            is JsonPrimitive ->
                element
                    .valueOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?.let { AddonStreamLink(url = it) }
            else -> null
        }

    private fun streamOfObject(body: JsonObject): AddonStreamLink? =
        body.text(URL_KEYS)?.let { url ->
            AddonStreamLink(
                url = url,
                label = body.text(LABEL_KEYS),
                quality = body.text(QUALITY_KEYS),
                format = body.text(FORMAT_KEYS),
                headers = body.headers(),
            )
        }

    /** A primitive's text, with JSON null read as "not there". */
    private fun JsonPrimitive.valueOrNull(): String? = if (this is JsonNull) null else content

    private fun JsonObject.text(keys: List<String>): String? =
        keys
            .asSequence()
            .mapNotNull { key -> (this[key] as? JsonPrimitive)?.valueOrNull() }
            .firstOrNull { it.isNotBlank() }

    private fun JsonObject.number(keys: List<String>): Int? =
        keys.asSequence().mapNotNull { key -> (this[key] as? JsonPrimitive)?.valueOrNull()?.toIntOrNull() }.firstOrNull()

    private fun JsonObject.array(keys: List<String>): JsonArray? =
        keys.asSequence().mapNotNull { key -> this[key] as? JsonArray }.firstOrNull()

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.valueOrNull() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

    private fun JsonObject.headers(): Map<String, String> {
        val map = this["headers"] as? JsonObject ?: return emptyMap()
        return map
            .mapNotNull { (key, value) -> ((value as? JsonPrimitive)?.valueOrNull())?.let { key to it } }
            .toMap()
    }

    private val YEAR_KEYS = listOf("year")
    private val SEASON_KEYS = listOf("season")
    private val EPISODE_NUMBER_KEYS = listOf("episode", "number")
}
