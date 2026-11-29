package com.alraad.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
        composeRule.onNodeWithTag("tabs_button").performClick()
        composeRule.onNodeWithTag("tab_new").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tabs_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(hasTestTag("tab_item")).fetchSemanticsNodes().size >= 2
        }
        assertTrue(composeRule.onAllNodes(hasTestTag("tab_item")).fetchSemanticsNodes().size >= 2)
    }

    @Test fun settingsScrollsToTheUpdateListsButton() {
        composeRule.onNodeWithText("الإعدادات").performClick()
        composeRule.waitUntil(timeoutMillis = 10_000) {
            runCatching {
                composeRule.onNode(hasText("Update lists now", substring = true)).performScrollTo().assertIsDisplayed()
            }.isSuccess
        }
    }
}
