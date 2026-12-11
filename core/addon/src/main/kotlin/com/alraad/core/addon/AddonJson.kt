package com.alraad.core.addon

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

/** Parsing for repository files and plugin lists, tolerant of the extra fields real repositories carry. */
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

    /** A repository file needs a name and at least one plugin list to be usable. */
    fun parseRepository(text: String): AddonRepositoryManifest? =
        runCatching { json.decodeFromString(repositorySerializer, text) }
            .getOrNull()
            ?.takeIf { it.name.isNotBlank() && it.pluginLists.isNotEmpty() }

    fun parseCatalog(text: String): List<AddonCatalogEntry>? =
        runCatching { json.decodeFromString(catalogSerializer, text) }.getOrNull()

    fun parseItems(text: String): List<AddonItem>? =
        runCatching { json.decodeFromString(itemsSerializer, text) }.getOrNull()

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
        runCatching { (json.parseToJsonElement(text).jsonObject["error"] as? JsonPrimitive)?.contentOrNull }.getOrNull()
}
