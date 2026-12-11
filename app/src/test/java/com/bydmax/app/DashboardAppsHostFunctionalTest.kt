package com.bydmax.app

import android.app.AlertDialog
import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.widget.Button
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bydmax.app.flags.DashboardFeatureFlags
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class DashboardAppsHostFunctionalTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    @After
    fun tearDown() {
        DashboardFeatureFlags.reset()
    }

    @Test
    fun testAppsTabAndClicks_legacyView() {
        DashboardFeatureFlags.setAppsComposeEnabled(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_panel).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_trips).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertNull(activity.findViewById<View>(R.id.page_apps_compose))

                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()

            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_panel).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_trips).visibility)
                assertTrue(activity.findViewById<View>(R.id.tab_apps).isSelected)
                assertFalse(activity.findViewById<View>(R.id.tab_panel).isSelected)
            }

            val expectedApps = listOf(
                Triple(R.id.app_waze, "Waze", "https://www.waze.com/live-map"),
                Triple(R.id.app_maps, "Google Maps", "https://www.google.com/maps"),
                Triple(R.id.app_abrp, "ABRP", "https://abetterrouteplanner.com/"),
                Triple(R.id.app_spotify, "Spotify", "https://open.spotify.com/")
            )

            for ((buttonId, expectedTitle, expectedUrl) in expectedApps) {
                scenario.onActivity { activity ->
                    activity.findViewById<Button>(buttonId).performClick()
                }
                ShadowLooper.idleMainLooper()

                val dialog = ShadowAlertDialog.getLatestAlertDialog()
                assertNotNull("Expected fallback AlertDialog for $expectedTitle", dialog)
                assertEquals(expectedTitle, shadowOf(dialog).title.toString())
                dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
                ShadowLooper.idleMainLooper()

                scenario.onActivity { activity ->
                    val startedIntent = shadowOf(activity).nextStartedActivity
                    assertNotNull("Expected browser Intent for $expectedTitle", startedIntent)
                    assertEquals(Intent.ACTION_VIEW, startedIntent.action)
                    assertEquals(expectedUrl, startedIntent.dataString)
                }
            }

            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_trips).performClick()
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_trips).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)

                activity.findViewById<View>(R.id.tab_panel).performClick()
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_panel).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
            }
        }
    }

    @Test
    fun testAppsTabAndClicks_compose() {
        DashboardFeatureFlags.setAppsComposeEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_panel).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_trips).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                val composeView = activity.findViewById<ComposeView>(R.id.page_apps_compose)
                assertNotNull("ComposeView must be created when flag is enabled", composeView)
                assertEquals(View.GONE, composeView.visibility)

                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                val composeView = activity.findViewById<ComposeView>(R.id.page_apps_compose)
                assertTrue(composeView.isAttachedToWindow)
                assertEquals(View.VISIBLE, composeView.visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_panel).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_trips).visibility)
                assertTrue(activity.findViewById<View>(R.id.tab_apps).isSelected)
                assertFalse(activity.findViewById<View>(R.id.tab_panel).isSelected)
            }

            composeTestRule.onNodeWithText("Seus apps").assertIsDisplayed()

            val expectedApps = listOf(
                Triple("app_waze", "Waze", "https://www.waze.com/live-map"),
                Triple("app_maps", "Google Maps", "https://www.google.com/maps"),
                Triple("app_abrp", "ABRP", "https://abetterrouteplanner.com/"),
                Triple("app_spotify", "Spotify", "https://open.spotify.com/")
            )

            for ((tag, expectedTitle, expectedUrl) in expectedApps) {
                composeTestRule.onNodeWithTag(tag).assertIsDisplayed().performClick()
                composeTestRule.waitForIdle()
                ShadowLooper.idleMainLooper()

                val dialog: AlertDialog? = ShadowAlertDialog.getLatestAlertDialog()
                assertNotNull("Expected fallback AlertDialog for Compose $expectedTitle", dialog)
                assertEquals(expectedTitle, shadowOf(dialog).title.toString())
                dialog?.getButton(DialogInterface.BUTTON_POSITIVE)?.performClick()
                ShadowLooper.idleMainLooper()

                scenario.onActivity { activity ->
                    val startedIntent = shadowOf(activity).nextStartedActivity
                    assertNotNull("Expected browser Intent for Compose $expectedTitle", startedIntent)
                    assertEquals(Intent.ACTION_VIEW, startedIntent.action)
                    assertEquals(expectedUrl, startedIntent.dataString)
                }
            }

            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_trips).performClick()
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_trips).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps_compose).visibility)

                activity.findViewById<View>(R.id.tab_panel).performClick()
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_panel).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps_compose).visibility)
            }
        }
    }

    @Test
    fun testTabPersistenceAcrossRecreation_legacyView() {
        DashboardFeatureFlags.setAppsComposeEnabled(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()

            scenario.recreate()
            ShadowLooper.idleMainLooper()

            scenario.onActivity { activity ->
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertNull(activity.findViewById<View>(R.id.page_apps_compose))
                assertTrue(activity.findViewById<View>(R.id.tab_apps).isSelected)
            }
        }
    }

    @Test
    fun testTabPersistenceAcrossRecreation_compose() {
        DashboardFeatureFlags.setAppsComposeEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()

            scenario.recreate()
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()

            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.page_apps_compose).visibility)
                assertTrue(activity.findViewById<View>(R.id.tab_apps).isSelected)
            }
            composeTestRule.onNodeWithTag("app_waze")
                .assertIsDisplayed()
                .assertTextEquals("Waze\nTrânsito e navegação")
        }
    }
}
