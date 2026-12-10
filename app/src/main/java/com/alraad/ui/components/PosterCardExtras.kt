package com.alraad.ui.components

import com.alraad.feature.library.ui.RefreshState

/**
 * The optional parts of a [PosterCard]: the play badge, a corner badge
 * ("1080p", "NEW", "DRM") and the Library refresh button. Grouped in their own
 * type so the card itself keeps a short parameter list.
 */
data class PosterCardExtras(
    val showPlayBadge: Boolean = true,
    // e.g. "1080p", "NEW", "DRM"
    val badgeText: String? = null,
    // Library refresh: null hides the button (items without a source page).
    val refreshState: RefreshState? = null,
    val onRefresh: (() -> Unit)? = null,
)
