package com.alraad.feature.library.settings

import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.fakes.FakeUserScriptRepository
import com.alraad.core.common.fakes.FakeUserScriptStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UserScriptsViewModelTest {
    companion object {
        @JvmStatic
        @AfterClass
        fun tearDownClass() {
            Dispatchers.resetMain()
        }
    }

    private class Fixture(
        val vm: UserScriptsViewModel,
        val repo: FakeUserScriptRepository,
        val store: UserScriptReportStore,
        val storage: FakeUserScriptStorage,
    )

    private fun viewModel(initial: List<UserScript> = emptyList()): Fixture {
        val repo = FakeUserScriptRepository(initial)
        val store = UserScriptReportStore()
        val storage = FakeUserScriptStorage()
        return Fixture(UserScriptsViewModel(repo, store, storage), repo, store, storage)
    }

    @Test
    fun `save adds a script and toggle flips it`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val fixture = viewModel()
            val vm = fixture.vm
            val repo = fixture.repo
            val script = UserScript.new(name = "dark", code = "dark();")
            vm.save(script)
            advanceUntilIdle()
            assertEquals(listOf(script), repo.stored.value)

            vm.toggle(script)
            advanceUntilIdle()
            assertEquals(listOf(script.copy(enabled = false)), repo.stored.value)
        }

    @Test
    fun `duplicate copies under a new id and delete removes it`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val script = UserScript.new(name = "dark", code = "dark();")
            val fixture = viewModel(listOf(script))
            val vm = fixture.vm
            val repo = fixture.repo
            vm.duplicate(script)
            advanceUntilIdle()
            assertEquals(2, repo.stored.value.size)
            val copy = repo.stored.value.first { it.id != script.id }
            assertEquals("dark (نسخة)", copy.name)
            assertEquals(script.code, copy.code)

            vm.delete(script.id)
            advanceUntilIdle()
            assertEquals(listOf(copy), repo.stored.value)
            assertTrue(vm.scripts.value.size == 1)
        }

    @Test
    fun `clearReports removes the script runs from the exposed runs`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val script = UserScript.new(name = "dark", code = "dark();")
            val fixture = viewModel(listOf(script))
            val vm = fixture.vm
            val store = fixture.store
            store.startRun(script.id, "https://example.com/")
            store.report(script.id, "الرابط", "https://cdn.example.com/v.mp4")
            assertEquals(1, vm.runs.first().size)

            vm.clearReports(script.id)
            assertTrue(vm.runs.first().isEmpty())
        }

    @Test
    fun `editing the code clears the results of the old code`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val script = UserScript.new(name = "dark", code = "old();")
            val fixture = viewModel(listOf(script))
            val vm = fixture.vm
            val store = fixture.store
            store.startRun(script.id, "https://example.com/")
            store.report(script.id, "قديم", "1")

            vm.save(script.copy(code = "new();"))
            advanceUntilIdle()

            assertTrue(store.runsFor(script.id).isEmpty())
        }

    @Test
    fun `saving the same code keeps the results`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val script = UserScript.new(name = "dark", code = "old();")
            val fixture = viewModel(listOf(script))
            val vm = fixture.vm
            val store = fixture.store
            store.startRun(script.id, "https://example.com/")
            store.report(script.id, "قديم", "1")

            vm.save(script.copy(name = "renamed"))
            advanceUntilIdle()

            assertEquals(1, store.runsFor(script.id).size)
        }

    @Test
    fun `delete clears the script results and its storage`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val script = UserScript.new(name = "dark", code = "dark();")
            val fixture = viewModel(listOf(script))
            val vm = fixture.vm
            val store = fixture.store
            val storage = fixture.storage
            store.startRun(script.id, "https://example.com/")
            storage.set(script.id, "mode", "on")

            vm.delete(script.id)
            advanceUntilIdle()

            assertTrue(store.runsFor(script.id).isEmpty())
            assertNull(storage.get(script.id, "mode"))
        }
}
