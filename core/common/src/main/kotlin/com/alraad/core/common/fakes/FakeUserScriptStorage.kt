package com.alraad.core.common.fakes

import com.alraad.core.common.contracts.UserScriptStorage

/** In-memory [UserScriptStorage] for tests. */
class FakeUserScriptStorage : UserScriptStorage {
    private val values = mutableMapOf<Pair<String, String>, String>()

    override fun get(
        scriptId: String,
        key: String,
    ): String? = values[scriptId to key]

    override fun set(
        scriptId: String,
        key: String,
        value: String,
    ) {
        values[scriptId to key] = value
    }

    override fun remove(
        scriptId: String,
        key: String,
    ) {
        values.remove(scriptId to key)
    }

    override fun keys(scriptId: String): List<String> = values.keys.filter { it.first == scriptId }.map { it.second }

    override fun clear(scriptId: String) {
        values.keys.filter { it.first == scriptId }.forEach(values::remove)
    }
}
