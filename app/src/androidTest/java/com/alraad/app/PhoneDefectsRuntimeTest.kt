package com.alraad.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Startup toolbar, visible tab control and scrollable Settings, driven on the real app. */
class PhoneDefectsRuntimeTest {
    @get:Rule val composeRule = createAndroidComposeRule<MainActivity>()

    @Test fun startupShowsAddressBarAndTabsControlThenAddsATab() {
        composeRule.waitUntil(timeoutMillis = 15_000) {
            runCatching { composeRule.onNode(hasSetTextAction()).assertIsDisplayed() }.isSuccess
        }
        composeRule.onNodeWithTag("tabs_button").assertIsDisplayed()
        capture("scenario-p1-startup.png")
        composeRule.onNode(hasSetTextAction()).performClick()
        composeRule.waitForIdle()
        Thread.sleep(1_500)
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
        composeRule.onNodeWithTag("tabs_button").assertIsDisplayed()
        capture("scenario-p2-keyboard.png")
        composeRule.onNodeWithTag("tabs_button").performClick()
        capture("scenario-p3-tab-menu.png")
        composeRule.onNodeWithTag("tab_new").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tabs_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("tab_item")).fetchSemanticsNodes().size >= 2
        }
        assertTrue(composeRule.onAllNodes(hasTestTag("tab_item")).fetchSemanticsNodes().size >= 2)
        capture("scenario-p4-two-tabs.png")
    }

    @Test fun settingsScrollsToTheUpdateListsButton() {
        composeRule.onNodeWithText("الإعدادات").performClick()
        composeRule.waitForIdle()
        capture("scenario-p5-settings-top.png")
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNode(hasText("Update lists now", substring = true)).performScrollTo().assertIsDisplayed()
            }.isSuccess
        }
        capture("scenario-p6-settings-scrolled.png")
    }

    private fun capture(name: String) {
        composeRule.waitForIdle()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val shot = instrumentation.uiAutomation.takeScreenshot() ?: return
        val values =
            ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
        val resolver = instrumentation.targetContext.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        resolver.openOutputStream(uri)?.use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
