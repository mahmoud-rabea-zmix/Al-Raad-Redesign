package com.alraad.core.common.contracts

/**
 * Private storage for user scripts: every script reads and writes only its own
 * keys, and the values live in the app rather than in the page's
 * `localStorage`. That keeps one script's settings away from another script
 * and away from the website, and it survives leaving the page.
 *
 * All calls are synchronous on purpose: the JS bridge answers the script
 * immediately, so `AlRaad.storage.get(key)` can be used in plain expressions.
 */
interface UserScriptStorage {
    fun get(
        scriptId: String,
        key: String,
    ): String?

    fun set(
        scriptId: String,
        key: String,
        value: String,
    )

    fun remove(
        scriptId: String,
        key: String,
    )

    fun keys(scriptId: String): List<String>

    fun clear(scriptId: String)
}
