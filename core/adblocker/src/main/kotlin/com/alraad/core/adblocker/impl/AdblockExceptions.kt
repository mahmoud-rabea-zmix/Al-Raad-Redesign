package com.alraad.core.adblocker.impl

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Per-site adblock exceptions ("don't block on this site"). Stored in the
 * same SharedPreferences file and key the old blocker used
 * ("adblock_lists" / "exceptions"), so exceptions a user already set survive
 * the engine swap.
 */
@Singleton
class AdblockExceptions
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val prefs = context.getSharedPreferences("adblock_lists", Context.MODE_PRIVATE)

        /**
         * Cached in memory: [contains] runs on every intercepted request, and
         * a SharedPreferences read per request is wasteful. The cache is
         * refreshed whenever an exception is added or removed.
         */
        @Volatile private var cached: Set<String>? = null

        fun exceptions(): Set<String> = cached ?: prefs.getStringSet("exceptions", emptySet()).orEmpty().also { cached = it }

        /** True when [host] itself or any of its parent domains is excepted. */
        fun contains(host: String): Boolean = exceptions().any { host == it || host.endsWith(".$it") }

        fun setException(
            host: String,
            excepted: Boolean,
        ) {
            val updated =
                if (excepted) exceptions() + host.lowercase() else exceptions() - host.lowercase()
            prefs.edit().putStringSet("exceptions", updated).apply()
            cached = updated
        }
    }
