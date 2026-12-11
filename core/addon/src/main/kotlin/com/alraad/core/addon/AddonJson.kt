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

    private val ITEM_KEYS = arrayOf("title", "name")
    private val URL_KEYS = arrayOf("url", "link", "href")
    private val POSTER_KEYS = arrayOf("poster", "image", "thumbnail", "posterUrl")
    private val DESCRIPTION_KEYS = arrayOf("description", "summary", "overview")

    /** A repository file needs a name and at least one plugin list to be usable. */
    fun parseRepository(text: String): AddonRepositoryManifest? =
        runCatching { json.decodeFromString(repositorySerializer, text) }
            .getOrNull()
            ?.takeIf { it.name.isNotBlank() && it.pluginLists.isNotEmpty() }

    fun parseCatalog(text: String): List<AddonCatalogEntry>? = runCatching { json.decodeFromString(catalogSerializer, text) }.getOrNull()

    fun parseItems(text: String): List<AddonItem>? = runCatching { json.decodeFromString(itemsSerializer, text) }.getOrNull()

    /** The home rows an add-on built: a bare array of rows, or an object holding `rows`/`sections`. */
    fun parseHomeRows(text: String): List<AddonHomeRow>? {
        val root = element(text) ?: return null
        val rows =
            when (root) {
                is JsonArray -> root.mapNotNull { rowOf(it) }
                is JsonObject ->
                    root.array("rows", "sections", "items")?.mapNotNull { rowOf(it) }
                        ?: listOfNotNull(rowOf(root))
                else -> return null
            }
        return rows.filter { it.items.isNotEmpty() }
    }

    /** The detail page of one item. */
    fun parseDetail(text: String): AddonDetail? {
        val root = element(text) as? JsonObject ?: return null
        val body = (root["detail"] as? JsonObject) ?: (root["show"] as? JsonObject) ?: root
        val title = body.text(*ITEM_KEYS) ?: return null
        return AddonDetail(
            title = title,
            url = body.text(*URL_KEYS),
            poster = body.text(*POSTER_KEYS),
            description = body.text(*DESCRIPTION_KEYS),
            year = body.text("year"),
            genres = body.strings("genres"),
            episodes = body.array("episodes", "items", "chapters")?.mapNotNull { episodeOf(it) }.orEmpty(),
        )
    }

    /** The stream links an add-on returned, before the app checks where they point. */
    fun parseStreams(text: String): List<AddonStreamLink>? {
        val root = element(text) ?: return null
        val entries: List<JsonElement> =
            when (root) {
                is JsonArray -> root
                is JsonObject -> root.array("streams", "sources", "links", "items")?.toList() ?: listOf(root)
                else -> return null
            }
        return entries.mapNotNull { streamOf(it) }
    }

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

    private fun rowOf(element: JsonElement): AddonHomeRow? {
        val body = element as? JsonObject ?: return null
        val title = body.text(*ITEM_KEYS) ?: return null
        val items = body.array("items", "rows", "list", "entries")?.mapNotNull { itemOf(it) }.orEmpty()
        return AddonHomeRow(title = title, items = items)
    }

    private fun itemOf(element: JsonElement): AddonItem? {
        val body = element as? JsonObject ?: return null
        val title = body.text(*ITEM_KEYS) ?: return null
        val url = body.text(*URL_KEYS) ?: return null
        return AddonItem(
            title = title,
            url = url,
            poster = body.text(*POSTER_KEYS),
            year = body.text("year"),
            description = body.text(*DESCRIPTION_KEYS),
        )
    }

    private fun episodeOf(element: JsonElement): AddonEpisode? {
        val body = element as? JsonObject ?: return null
        val title = body.text(*ITEM_KEYS) ?: return null
        val url = body.text(*URL_KEYS) ?: return null
        return AddonEpisode(
            title = title,
            url = url,
            season = body.number("season"),
            episode = body.number("episode", "number"),
            poster = body.text(*POSTER_KEYS),
        )
    }

    private fun streamOf(element: JsonElement): AddonStreamLink? {
        if (element is JsonPrimitive && element !is JsonNull) {
            val url = element.contentOrNull?.trim().orEmpty()
            return if (url.isEmpty()) null else AddonStreamLink(url = url)
        }
        val body = element as? JsonObject ?: return null
        val url = body.text(*URL_KEYS) ?: return null
        return AddonStreamLink(
            url = url,
            label = body.text("label", "name", "title"),
            quality = body.text("quality", "resolution"),
            format = body.text("format", "type"),
            headers = body.headers(),
        )
    }

    private fun JsonObject.text(vararg keys: String): String? {
        keys.forEach { key ->
            val value = this[key]
            if (value is JsonPrimitive && value !is JsonNull) {
                val content = value.contentOrNull
                if (!content.isNullOrBlank()) return content
            }
        }
        return null
    }

    private fun JsonObject.number(vararg keys: String): Int? {
        keys.forEach { key -> (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()?.let { return it } }
        return null
    }

    private fun JsonObject.array(vararg keys: String): JsonArray? {
        keys.forEach { key -> (this[key] as? JsonArray)?.let { return it } }
        return null
    }

    private fun JsonObject.strings(key: String): List<String> =
        (this[key] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?.filter { it.isNotBlank() }
            .orEmpty()

    private fun JsonObject.headers(): Map<String, String> {
        val map = this["headers"] as? JsonObject ?: return emptyMap()
        return map
            .mapNotNull { (key, value) -> ((value as? JsonPrimitive)?.contentOrNull)?.let { key to it } }
            .toMap()
    }
}
