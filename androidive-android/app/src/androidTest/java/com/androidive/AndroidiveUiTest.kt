package com.androidive

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.androidive.app.MainActivity
import org.junit.Rule
import org.junit.Test

class AndroidiveUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun homeScreenDisplaysCoreControls() {
        composeRule.onNodeWithText("Androidive").assertIsDisplayed()
        composeRule.onNodeWithText("Start Live Session").assertIsDisplayed()
        composeRule.onNodeWithText("Settings").assertIsDisplayed()
    }
}
