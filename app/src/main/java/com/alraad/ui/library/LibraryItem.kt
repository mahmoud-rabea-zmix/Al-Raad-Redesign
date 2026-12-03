package com.alraad.ui.library

data class LibraryItem(
    val id: String,
    val title: String,
    val meta: String,
    val posterUrl: String? = null,
)
