package com.alraad.feature.library.settings

import com.alraad.core.common.contracts.UserScript
import com.alraad.core.common.contracts.UserScriptReportStore
import com.alraad.core.common.fakes.FakeUserScriptRepository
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

    private fun viewModel(
        initial: List<UserScript> = emptyList(),
    ): Triple<UserScriptsViewModel, FakeUserScriptRepository, UserScriptReportStore> {
        val repo = FakeUserScriptRepository(initial)
        val store = UserScriptReportStore()
        return Triple(UserScriptsViewModel(repo, store), repo, store)
    }

    @Test
    fun `save adds a script and toggle flips it`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val (vm, repo, _) = viewModel()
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
            val (vm, repo, _) = viewModel(listOf(script))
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
    fun `clearReports removes the script run from the exposed runs`() =
        runTest {
            Dispatchers.setMain(StandardTestDispatcher(testScheduler))
            val script = UserScript.new(name = "dark", code = "dark();")
            val (vm, _, store) = viewModel(listOf(script))
            store.recordRun(script.id, "https://example.com/")
            store.recordReport(script.id, "الرابط", "https://cdn.example.com/v.mp4")
            assertEquals(1, vm.runs.first().size)

            vm.clearReports(script.id)
            assertTrue(vm.runs.first().isEmpty())
        }
}
