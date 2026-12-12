package com.alraad.core.addon

/** One add-on's contribution to the home screen. */
data class AddonHomeSection(
    val addonId: String,
    val addonName: String,
    val title: String,
    val items: List<AddonItem>,
)

/** One add-on's answer to a search: the items it found, in the order it found them. */
data class AddonSearchSection(
    val addonId: String,
    val addonName: String,
    val items: List<AddonItem>,
)

/** What an add-on's streams call produced, after the app checked where the links point. */
sealed interface AddonStreams {
    data class Ready(
        val links: List<AddonStreamLink>,
    ) : AddonStreams

    data class Refused(
        val message: String,
    ) : AddonStreams

    /** The add-on has no streams function, so the play button has nothing to call. */
    object None : AddonStreams
}

/**
 * Turns what add-ons answered into what the screens draw: home rows, a detail page, and playable
 * links. Pure, so the rules below are testable without a device.
 */
object AddonBrowse {
    private val DECLARED_FORMATS = setOf("hls", "dash", "mp4", "webm", "mkv", "unknown")

    /** One section per row an enabled add-on returned, in the order the add-ons were given. */
    fun sections(
        addons: List<InstalledAddon>,
        results: Map<String, AddonRunResult>,
    ): List<AddonHomeSection> = addons.flatMap { addon -> sectionsOf(addon, results[addon.id]) }

    /**
     * What each enabled add-on found for one query. An add-on without a search function, or one
     * that failed, is left out: the screen shows results, not an add-on's absence.
     */
    fun searchSections(
        addons: List<InstalledAddon>,
        results: Map<String, AddonRunResult>,
    ): List<AddonSearchSection> = addons.mapNotNull { addon -> searchSectionOf(addon, results[addon.id]) }

    fun detail(result: AddonRunResult?): AddonDetail? =
        when (result) {
            is AddonRunResult.Payload -> AddonJson.parseDetail(result.json)
            else -> null
        }

    fun streams(result: AddonRunResult?): AddonStreams =
        when (result) {
            null, is AddonRunResult.Missing -> AddonStreams.None
            is AddonRunResult.Failure -> AddonStreams.Refused(result.message)
            is AddonRunResult.Items -> AddonStreams.Refused("الإضافة رجّعت قائمة عناصر، مش روابط تشغيل")
            is AddonRunResult.Payload -> readyLinks(result.json)
        }

    /** Only web links can be played; anything else the add-on sends is dropped. */
    fun isPlayableUrl(url: String): Boolean {
        val trimmed = url.trim().lowercase()
        return (trimmed.startsWith("http://") || trimmed.startsWith("https://")) && trimmed.length > "https://".length
    }

    /** The container a link points at, from what the add-on declared or from the link itself. */
    fun formatOf(
        url: String,
        declared: String? = null,
    ): String {
        val declaredKey =
            when (declared?.trim()?.lowercase().orEmpty()) {
                "m3u8" -> "hls"
                "mpd" -> "dash"
                else -> declared?.trim()?.lowercase().orEmpty()
            }
        if (declaredKey in DECLARED_FORMATS) return declaredKey
        val path = url.substringBefore('#').substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") -> "hls"
            path.endsWith(".mpd") -> "dash"
            path.endsWith(".mp4") -> "mp4"
            path.endsWith(".webm") -> "webm"
            path.endsWith(".mkv") -> "mkv"
            else -> "unknown"
        }
    }

    private fun readyLinks(json: String): AddonStreams {
        val links = AddonJson.parseStreams(json).orEmpty().filter { isPlayableUrl(it.url) }
        return if (links.isEmpty()) AddonStreams.Refused("مفيش روابط تشغيل صالحة") else AddonStreams.Ready(links)
    }

    private fun searchSectionOf(
        addon: InstalledAddon,
        result: AddonRunResult?,
    ): AddonSearchSection? {
        val found =
            when (result) {
                is AddonRunResult.Items -> result.items
                is AddonRunResult.Payload -> AddonJson.parseItems(result.json).orEmpty()
                else -> emptyList()
            }.filter { item -> item.title.isNotBlank() && isPlayableUrl(item.url) }
        return if (found.isEmpty()) null else AddonSearchSection(addon.id, addon.name, found)
    }

    private fun sectionsOf(
        addon: InstalledAddon,
        result: AddonRunResult?,
    ): List<AddonHomeSection> {
        val rows =
            when (result) {
                is AddonRunResult.Payload -> AddonJson.parseHomeRows(result.json)
                is AddonRunResult.Items -> listOf(AddonHomeRow(title = addon.name, items = result.items))
                else -> null
            }.orEmpty()
        return rows
            .filter { it.items.isNotEmpty() }
            .map { row ->
                AddonHomeSection(
                    addonId = addon.id,
                    addonName = addon.name,
                    title = row.title.ifBlank { addon.name },
                    items = row.items,
                )
            }
    }
}
