package com.bydmax.app.ui.welcome

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bydmax.app.BuildConfig
import com.bydmax.app.ui.theme.BydWindowMetrics
import com.bydmax.app.ui.theme.BydWindowSizeClass
import com.bydmax.app.ui.theme.DashboardPreviewTheme
import com.bydmax.app.ui.theme.LocalBydWindowMetrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-xhdpi")
class WelcomeScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun catalogMatchesVersionAndUsesDriverPortuguese() {
        val entry = ReleaseNotesCatalog.current
        assertEquals(BuildConfig.VERSION_CODE, entry.versionCode)
        assertEquals(50, entry.versionCode)
        assertEquals("0.8.1", entry.versionName)
        assertEquals("Bem-vindo ao BYD Max", entry.headline)
        assertTrue(entry.newsItems.isNotEmpty())
        assertTrue(entry.testItems.isNotEmpty())

        val combined = (listOf(entry.headline) + entry.newsItems + entry.testItems)
            .joinToString(" ")
            .lowercase()
        listOf(".rcc", "adb", "com.byd", "daemon", "ipc", "socket", "bridge", "watchdog", "tnum")
            .forEach { forbidden ->
                assertFalse("Texto técnico proibido na UI: $forbidden", combined.contains(forbidden))
            }
    }

    @Test
    fun welcomeScreenRendersTwoCardsAndContinueAction() {
        var continued = false
        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Regular,
                        widthDp = 1280,
                        heightDp = 720,
                    ),
                ) {
                    WelcomeScreen(
                        entry = ReleaseNotesCatalog.current,
                        onContinue = { continued = true },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Bem-vindo ao BYD Max").assertIsDisplayed()
        composeRule.onNodeWithText("Versão 0.8.1").assertIsDisplayed()
        composeRule.onNodeWithText("Novidades").assertIsDisplayed()
        composeRule.onNodeWithText("O que testar").assertIsDisplayed()
        composeRule.onNodeWithTag("welcome_continue_button").performClick()

        assertTrue(continued)
    }
}
