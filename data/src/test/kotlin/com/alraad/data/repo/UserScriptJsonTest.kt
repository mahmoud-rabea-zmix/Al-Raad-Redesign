package com.alraad.data.repo

import com.alraad.core.common.contracts.UserScript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScriptJsonTest {
    @Test
    fun `round trip keeps every field`() {
        val scripts =
            listOf(
                UserScript(id = "1", name = "dark", match = "*://*/*", code = "dark();", enabled = true),
                UserScript(id = "2", name = "ads", match = "*://*.x.com/*", code = "ads();", enabled = false),
            )
        assertEquals(scripts, UserScriptJson.decode(UserScriptJson.encode(scripts)))
    }

    @Test
    fun `scripts saved before the frame option still load and keep running in every frame`() {
        val legacy = """[{"id":"1","name":"dark","match":"*://*/*","code":"dark();","enabled":true}]"""
        val decoded = UserScriptJson.decode(legacy)
        assertEquals(1, decoded.size)
        assertFalse(decoded[0].topFrameOnly)
    }

    @Test
    fun `blank and corrupt values decode to an empty list`() {
        assertTrue(UserScriptJson.decode(null).isEmpty())
        assertTrue(UserScriptJson.decode("").isEmpty())
        assertTrue(UserScriptJson.decode("not json at all").isEmpty())
        assertTrue(UserScriptJson.decode("[{\"id\":1}]").isEmpty())
    }
}
