package com.example

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.agnes.AgnesGenerationMode
import com.example.ui.screens.ApiKeySetupScreen
import com.example.ui.screens.SingleGenerationScreen
import com.example.ui.theme.AgnesStudioTheme
import com.example.ui.viewmodel.KeyConnectionUiState
import com.example.ui.viewmodel.SingleGenerationUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `app name and persian rtl strings load correctly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Agnes Studio", context.getString(R.string.app_name))

        val faConfig = Configuration(context.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("fa"))
        }
        val faContext = context.createConfigurationContext(faConfig)
        assertEquals("استودیو اگنس", faContext.getString(R.string.app_name))
    }

    @Test
    fun `api key setup screen renders expected controls`() {
        composeRule.setContent {
            AgnesStudioTheme {
                ApiKeySetupScreen(
                    keyState = KeyConnectionUiState(isChecking = false),
                    onValidateAndConnect = { _, _ -> },
                    onContinueToStudio = {},
                    onSkipForLocalTools = {}
                )
            }
        }
        composeRule.onNodeWithTag("api_key_input").assertIsDisplayed()
        composeRule.onNodeWithTag("validate_connect_button").assertIsDisplayed()
        composeRule.onNodeWithTag("skip_key_setup_button").assertIsDisplayed()
    }

    @Test
    fun `single generation screen hides 2K on flash and exposes 2K on standard`() {
        composeRule.setContent {
            AgnesStudioTheme {
                SingleGenerationScreen(
                    initialMode = AgnesGenerationMode.TEXT,
                    keyState = KeyConnectionUiState(
                        isChecking = false,
                        hasLocalEncryptedKey = true,
                        hasGeminiEncryptedKey = true
                    ),
                    singleGenState = SingleGenerationUiState(),
                    vaultAssets = emptyList(),
                    onOpenSettings = {},
                    onPickMedia = { _, _ -> },
                    onEnhancePrompt = { _, _, _ -> },
                    onGenerate = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
                    onSaveResultToGallery = { _, _ -> }
                )
            }
        }
        composeRule.onNodeWithTag("model_chip_agnes-video-2.5-flash").assertIsDisplayed()
        composeRule.onNodeWithText("2K").assertDoesNotExist()

        composeRule.onNodeWithTag("model_chip_agnes-video-2.5").performClick()
        composeRule.onNodeWithText("2K").assertIsDisplayed()
    }
}
