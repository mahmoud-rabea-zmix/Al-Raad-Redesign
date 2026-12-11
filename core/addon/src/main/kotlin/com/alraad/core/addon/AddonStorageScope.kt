package com.alraad.core.addon

/** A plain key-value store, backed by the app so add-on data never touches a page's storage. */
interface AddonKeyValueStore {
    fun get(key: String): String?

    fun set(
        key: String,
        value: String,
    )

    fun remove(key: String)

    fun keys(): List<String>
}

/**
 * One add-on's private slice of the store. Every key carries the add-on id, and [keys] only ever
 * answers with that add-on's own keys, so two add-ons writing the same name never meet.
 */
class ScopedAddonStorage(
    private val store: AddonKeyValueStore,
    private val addonId: String,
) {
    fun get(key: String): String? = store.get(scoped(key))

    fun set(
        key: String,
        value: String,
    ) {
        store.set(scoped(key), value)
    }

    fun remove(key: String) {
        store.remove(scoped(key))
    }

    fun keys(): List<String> = store.keys().filter { it.startsWith(prefix()) }.map { it.removePrefix(prefix()) }

    fun clear() {
        keys().forEach { key -> store.remove(scoped(key)) }
    }

    private fun prefix(): String = "$PREFIX$addonId:"

    private fun scoped(key: String): String = prefix() + key

    companion object {
        const val PREFIX: String = "addon:"
    }
}
