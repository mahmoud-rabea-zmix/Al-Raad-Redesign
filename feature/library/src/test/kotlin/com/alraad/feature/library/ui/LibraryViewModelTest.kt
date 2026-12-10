package com.alraad.feature.library

import com.alraad.core.common.contracts.SavedStream
import com.alraad.core.common.contracts.SavedStreamsRepository
import com.alraad.core.common.contracts.StreamFormat
import com.alraad.core.common.contracts.StreamResolver
import com.alraad.core.common.contracts.StreamSource
import com.alraad.core.common.contracts.StreamUrl
import com.alraad.feature.library.ui.LibraryViewModel
import com.alraad.feature.library.ui.RefreshState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    companion object {
        /**
         * Main is set per test to that test's scheduler and only restored
         * once, after the last test: restoring it between tests would hand
         * back the real Android Main dispatcher, which cannot initialize
         * in a plain JVM test and poisons later setMain calls.
         */
        @JvmStatic
        @AfterClass
        fun tearDownClass() {
            Dispatchers.resetMain()
        }
    }

    private class FakeRepo(
        initial: List<SavedStream> = emptyList(),
    ) : SavedStreamsRepository {
        val stored = MutableStateFlow(initial)

        override fun observeStreams(): Flow<List<SavedStream>> = stored

        override suspend fun getById(id: Long): SavedStream? = stored.value.firstOrNull { it.id == id }

        override suspend fun save(stream: SavedStream): Long {
            stored.value =
                if (stored.value.any { it.id == stream.id }) {
                    stored.value.map { if (it.id == stream.id) stream else it }
                } else {
                    stored.value + stream
                }
            return stream.id
        }

        override suspend fun delete(id: Long) {
            stored.value = stored.value.filterNot { it.id == id }
        }
    }

    private class FixedResolver(
        private val result: StreamUrl?,
    ) : StreamResolver {
        var calls = 0

        override suspend fun resolve(
            sourcePageUrl: String,
            previous: StreamUrl,
        ): StreamUrl? {
            calls++
            return result
        }

        override suspend fun discover(
            pageUrl: String,
            tabId: String,
        ) = Unit
    }

    private class DeferredResolver : StreamResolver {
        val deferred = CompletableDeferred<StreamUrl?>()
        var calls = 0

        override suspend fun resolve(
            sourcePageUrl: String,
            previous: StreamUrl,
        ): StreamUrl? {
            calls++
            return deferred.await()
        }

        override suspend fun discover(
            pageUrl: String,
            tabId: String,
        ) = Unit
    }

    private fun savedStream(
        id: Long = 1L,
        sourcePageUrl: String? = "https://example.com/watch",
    ) = SavedStream(
        id = id,
        title = "Test",
        stream =
            StreamUrl(
                url = "https://cdn.example.com/old.m3u8?token=expired",
                format = StreamFormat.HLS,
                source = StreamSource.NETWORK,
            ),
        sourcePageUrl = sourcePageUrl,
        createdAt = 0L,
    )

    private fun freshStream() =
        StreamUrl(
            url = "https://cdn.example.com/new.m3u8?token=fresh",
            format = StreamFormat.HLS,
            source = StreamSource.NETWORK,
        )

    @Test
    fun `refresh success updates the saved url and shows success then idle`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream()))
            val viewModel = LibraryViewModel(repo, FixedResolver(freshStream()))
            viewModel.refresh(1L)
            advanceTimeBy(100)
            assertEquals(RefreshState.SUCCESS, viewModel.refreshStates.value[1L])
            assertEquals("https://cdn.example.com/new.m3u8?token=fresh", repo.stored.value.first().stream.url)
            advanceTimeBy(3_000)
            assertNull(viewModel.refreshStates.value[1L])
        }

    @Test
    fun `refresh failure keeps the old url and shows failed then idle`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream()))
            val viewModel = LibraryViewModel(repo, FixedResolver(null))
            viewModel.refresh(1L)
            advanceTimeBy(100)
            assertEquals(RefreshState.FAILED, viewModel.refreshStates.value[1L])
            assertEquals("https://cdn.example.com/old.m3u8?token=expired", repo.stored.value.first().stream.url)
            advanceTimeBy(3_000)
            assertNull(viewModel.refreshStates.value[1L])
        }

    @Test
    fun `refresh without a source page never calls the resolver`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream(sourcePageUrl = null)))
            val resolver = FixedResolver(freshStream())
            val viewModel = LibraryViewModel(repo, resolver)
            viewModel.refresh(1L)
            advanceTimeBy(100)
            assertEquals(0, resolver.calls)
            assertNull(viewModel.refreshStates.value[1L])
        }

    @Test
    fun `playFresh resolves first and plays the fresh url`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream()))
            val viewModel = LibraryViewModel(repo, FixedResolver(freshStream()))
            var played: StreamUrl? = null
            viewModel.playFresh(1L) { played = it }
            advanceTimeBy(100)
            assertEquals("https://cdn.example.com/new.m3u8?token=fresh", played?.url)
            assertEquals("https://cdn.example.com/new.m3u8?token=fresh", repo.stored.value.first().stream.url)
            assertNull(viewModel.refreshStates.value[1L])
        }

    @Test
    fun `playFresh falls back to the stored url when resolve fails`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream()))
            val viewModel = LibraryViewModel(repo, FixedResolver(null))
            var played: StreamUrl? = null
            viewModel.playFresh(1L) { played = it }
            advanceTimeBy(100)
            assertEquals("https://cdn.example.com/old.m3u8?token=expired", played?.url)
            assertNull(viewModel.refreshStates.value[1L])
        }

    @Test
    fun `playFresh without a source page plays the stored url without resolving`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream(sourcePageUrl = null)))
            val resolver = FixedResolver(freshStream())
            val viewModel = LibraryViewModel(repo, resolver)
            var played: StreamUrl? = null
            viewModel.playFresh(1L) { played = it }
            advanceTimeBy(100)
            assertEquals(0, resolver.calls)
            assertEquals("https://cdn.example.com/old.m3u8?token=expired", played?.url)
        }

    @Test
    fun `second refresh while refreshing is ignored`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val repo = FakeRepo(listOf(savedStream()))
            val resolver = DeferredResolver()
            val viewModel = LibraryViewModel(repo, resolver)
            viewModel.refresh(1L)
            advanceTimeBy(100)
            assertEquals(RefreshState.REFRESHING, viewModel.refreshStates.value[1L])
            viewModel.refresh(1L)
            assertEquals(1, resolver.calls)
            resolver.deferred.complete(freshStream())
            advanceTimeBy(100)
            assertEquals(RefreshState.SUCCESS, viewModel.refreshStates.value[1L])
        }
}
