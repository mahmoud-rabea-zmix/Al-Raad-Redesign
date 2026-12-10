package com.alraad.data.repo

import androidx.test.core.app.ApplicationProvider
import com.alraad.core.common.contracts.UserScript
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DataStoreUserScriptRepositoryTest {
    private val repository = DataStoreUserScriptRepository(ApplicationProvider.getApplicationContext())

    @Before
    fun setUp() =
        runTest {
            repository.observeScripts().first().forEach { repository.delete(it.id) }
        }

    @Test
    fun `save then observe returns the script, delete removes it`() =
        runTest {
            val script = UserScript.new(name = "dark", code = "dark();")
            repository.save(script)
            assertEquals(listOf(script), repository.observeScripts().first())

            val updated = script.copy(code = "darker();")
            repository.save(updated)
            assertEquals(listOf(updated), repository.observeScripts().first())

            repository.delete(script.id)
            assertTrue(repository.observeScripts().first().isEmpty())
        }
}
