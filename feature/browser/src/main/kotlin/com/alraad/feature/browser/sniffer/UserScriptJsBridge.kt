package com.alraad.feature.browser.sniffer

import android.webkit.JavascriptInterface
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.contracts.UserScriptStorage
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray

/**
 * JS-to-native bridge for user scripts.
 *
 * Two levels of identity keep scripts apart:
 * - one page token per top-level page load, exactly like [SnifferJsBridge], so a
 *   stale page cannot write into the current page's results;
 * - one ticket per injected script, minted here and mapped to that script's id.
 *   The page only ever holds the ticket, so a script (or the page itself)
 *   cannot name another script and file its lines there.
 *
 * The bridge reports run lines, errors and storage into the shared
 * [UserScriptReportStore] and the app's own per-script [UserScriptStorage]. It
 * exposes no app action and no data beyond the calling script's own storage.
 * Each operation needs its own JavascriptInterface entry point.
 */
@Suppress("TooManyFunctions")
class UserScriptJsBridge(
    private val store: UserScriptReportStore,
    private val storage: UserScriptStorage,
) {
    private val pageToken = AtomicReference<String?>(null)

    private data class RunOwner(
        val scriptId: String,
        val runId: String?,
    )

    private val ownersByTicket = ConcurrentHashMap<String, RunOwner>()

    /** Binds this page load; returns the token the injected wrappers must pass back, or "" off http(s). */
    fun bindPage(
        pageUrl: String,
        tabId: String,
    ): String {
        ownersByTicket.clear()
        if (!isHttpUrl(pageUrl) || tabId.isBlank()) {
            clearPage()
            return ""
        }
        val token = UUID.randomUUID().toString()
        pageToken.set(token)
        return token
    }

    /**
     * Mints this script's ticket for the current page and starts its run, so a
     * script that never reports still shows as "ran on this page".
     */
    fun bindScript(
        scriptId: String,
        pageUrl: String,
    ): String {
        if (pageToken.get() == null) return ""
        val ticket = UUID.randomUUID().toString()
        ownersByTicket[ticket] = RunOwner(scriptId, store.startRun(scriptId, pageUrl))
        return ticket
    }

    fun clearPage() {
        pageToken.set(null)
        ownersByTicket.clear()
    }

    @JavascriptInterface
    fun report(
        ticket: String,
        label: String,
        value: String,
    ) {
        val owner = ownerFor(ticket) ?: return
        store.report(owner.scriptId, label, value, owner.runId)
    }

    @JavascriptInterface
    fun log(
        ticket: String,
        line: String,
    ) {
        val owner = ownerFor(ticket) ?: return
        store.report(owner.scriptId, "log", line, owner.runId)
    }

    @JavascriptInterface
    fun error(
        ticket: String,
        message: String,
    ) {
        val owner = ownerFor(ticket) ?: return
        store.error(owner.scriptId, message, owner.runId)
    }

    @JavascriptInterface
    fun storageGet(
        ticket: String,
        key: String,
    ): String? {
        val scriptId = ownersByTicket[ticket]?.scriptId ?: return null
        return storage.get(scriptId, key)
    }

    @JavascriptInterface
    fun storageSet(
        ticket: String,
        key: String,
        value: String,
    ) {
        val scriptId = ownersByTicket[ticket]?.scriptId ?: return
        storage.set(scriptId, key, value)
    }

    @JavascriptInterface
    fun storageRemove(
        ticket: String,
        key: String,
    ) {
        val scriptId = ownersByTicket[ticket]?.scriptId ?: return
        storage.remove(scriptId, key)
    }

    @JavascriptInterface
    fun storageKeys(ticket: String): String {
        val scriptId = ownersByTicket[ticket]?.scriptId ?: return "[]"
        return JSONArray(storage.keys(scriptId)).toString()
    }

    /**
     * The script this ticket belongs to. An empty ticket is the app's
     * "unattributed" handle: results from code that could not be traced back to
     * one script, shown on their own line and never under a script.
     */
    private fun ownerFor(ticket: String): RunOwner? =
        when {
            pageToken.get() == null -> null
            ticket.isEmpty() -> RunOwner(UserScriptReportStore.UNATTRIBUTED_ID, null)
            else -> ownersByTicket[ticket]
        }

    private fun isHttpUrl(value: String): Boolean = value.startsWith("http://") || value.startsWith("https://")
}
