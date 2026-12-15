package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.example.ui.game.AdventureGameScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdventureModeUiTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun adventureScreen_rendersCoreControls() {
        compose.setContent {
            AdventureGameScreen(onExit = {})
        }

        compose.onNodeWithText("ADVENTURE MODE").assertIsDisplayed()
        compose.onNodeWithText("Training Valley").assertIsDisplayed()
        compose.onNodeWithText("Start Mission").assertIsDisplayed()
        compose.onNodeWithText("Exit").assertIsDisplayed()
    }
}
