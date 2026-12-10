package com.alraad.ui.library

data class LibraryItem(
    val id: String,
    val title: String,
    val meta: String,
    val posterUrl: String? = null,
    // True when the saved stream has a source page, so its link can refresh.
    val canRefresh: Boolean = false,
)
