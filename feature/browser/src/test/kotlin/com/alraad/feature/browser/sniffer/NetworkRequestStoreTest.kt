package com.alraad.feature.browser.sniffer

import com.alraad.core.common.contracts.StreamSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkRequestStoreTest {
    private fun record(
        store: NetworkRequestStore,
        url: String,
        tabId: String? = "tab-1",
    ) {
        store.record(
            method = "GET",
            url = url,
            type = NetworkRequestType.OTHER,
            source = StreamSource.NETWORK,
            pageUrl = "https://page.example/watch",
            tabId = tabId,
        )
    }

    @Test fun `record appends in arrival order with growing ids`() =
        runBlocking {
            val store = NetworkRequestStore()
            record(store, "https://cdn.example/a.js")
            record(store, "https://cdn.example/b.js")
            val requests = store.requests.first()
            assertEquals(2, requests.size)
            assertEquals("https://cdn.example/a.js", requests[0].url)
            assertEquals("https://cdn.example/b.js", requests[1].url)
            assertTrue(requests[1].id > requests[0].id)
        }

    @Test fun `remote tab ids normalize to the live tab`() =
        runBlocking {
            val store = NetworkRequestStore()
            record(store, "https://cdn.example/a.m3u8", tabId = "remote:tab-1")
            assertEquals("tab-1", store.requests.first().single().tabId)
        }

    @Test fun `record caps the list at 300, dropping the oldest`() =
        runBlocking {
            val store = NetworkRequestStore()
            repeat(NetworkRequestStore.MAX_NETWORK_REQUESTS + 10) { index ->
                record(store, "https://cdn.example/$index.js")
            }
            val requests = store.requests.first()
            assertEquals(NetworkRequestStore.MAX_NETWORK_REQUESTS, requests.size)
            assertEquals("https://cdn.example/10.js", requests.first().url)
            assertEquals("https://cdn.example/309.js", requests.last().url)
        }

    @Test fun `clear empties the store`() =
        runBlocking {
            val store = NetworkRequestStore()
            record(store, "https://cdn.example/a.js")
            store.clear()
            assertTrue(store.requests.first().isEmpty())
        }
}
