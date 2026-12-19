package io.github.suddenbook.permgrant

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-device Compose smoke test verifying MainActivity launch and switching between the three tabs.
 */
@RunWith(AndroidJUnit4::class)
class MainActivitySmokeTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun launchesAndNavigatesAcrossAllThreeTabs() {
        composeRule.onNodeWithText("PermGrant").assertIsDisplayed()
        composeRule.onNodeWithText("Grant all").assertIsDisplayed()

        composeRule.onNodeWithText("Exclusions").performClick()
        composeRule.onNodeWithText("Search app name or package").assertIsDisplayed()

        composeRule.onNodeWithText("Report").performClick()
        composeRule.onNodeWithText("No report yet").assertIsDisplayed()

        composeRule.onNodeWithText("Control").performClick()
        composeRule.onNodeWithText("Grant all").assertIsDisplayed()
    }
}
