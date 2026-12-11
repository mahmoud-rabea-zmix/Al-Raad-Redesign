package com.alraad.feature.addons

import com.alraad.core.addon.AddonHomeSection
import com.alraad.core.addon.AddonItem

/** One card as the add-on rows draw it. */
data class AddonCard(
    val title: String,
    val poster: String?,
    val meta: String,
)

/** A card for one item: no card without a title, and no empty poster string. */
fun cardOf(
    item: AddonItem,
    addonName: String,
): AddonCard =
    AddonCard(
        title = item.title.trim(),
        poster = item.poster?.trim()?.takeIf { it.isNotEmpty() },
        meta =
            listOfNotNull(
                item.year?.trim()?.takeIf { it.isNotEmpty() },
                addonName.trim().takeIf { it.isNotEmpty() },
            ).joinToString(" • "),
    )

/** The cards of one row, in order, skipping anything the add-on left without a title. */
fun cardsOf(section: AddonHomeSection): List<AddonCard> =
    section.items.filter { it.title.isNotBlank() }.map { item -> cardOf(item, section.addonName) }
