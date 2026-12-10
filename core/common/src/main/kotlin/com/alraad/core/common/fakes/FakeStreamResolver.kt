package com.alraad.core.common.fakes

import com.alraad.core.common.contracts.StreamResolver
import com.alraad.core.common.contracts.StreamUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/** Test double for [StreamResolver]: records discovery calls and can stall them. */
class FakeStreamResolver : StreamResolver {
    var resolveResult: StreamUrl? = null
    val discoverCalls = mutableListOf<Pair<String, String>>()

    /** When set, [discover] suspends on it until completed or cancelled. */
    var discoverGate: CompletableDeferred<Unit>? = null
    var discoverCancelled = false

    override suspend fun resolve(
        sourcePageUrl: String,
        previous: StreamUrl,
    ): StreamUrl? = resolveResult

    override suspend fun discover(
        pageUrl: String,
        tabId: String,
    ) {
        discoverCalls += pageUrl to tabId
        try {
            discoverGate?.await()
        } catch (e: CancellationException) {
            discoverCancelled = true
            throw e
        }
    }
}
