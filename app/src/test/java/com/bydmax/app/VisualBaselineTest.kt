package com.bydmax.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class VisualBaselineTest {

    @get:Rule
    val composeTestRule = createEmptyComposeRule()

    companion object {
        private val screenshotDir = File("build/outputs/screenshots/VisualBaselineTest")
        private val composeScreenshotDir = File("build/outputs/screenshots/VisualBaselineTest_compose")

        @JvmStatic
        @BeforeClass
        fun clearScreenshotsOnce() {
            listOf(screenshotDir, composeScreenshotDir).forEach { dir ->
                if (dir.exists()) {
                    dir.listFiles()?.forEach { it.delete() }
                }
            }
        }
    }

    @After
    fun tearDown() {
        DashboardFeatureFlags.reset()
    }

    @Test
    fun testDashboardAppsPhone() {
        DashboardFeatureFlags.setAppsComposeEnabled(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                assertNull(activity.findViewById<View>(R.id.page_apps_compose))
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()

            scenario.onActivity { activity ->
                assertLegacyAppsPageDisplayed(activity)
                captureRootView(activity, screenshotDir, "testDashboardAppsPhone_01_appsTab")
                activity.findViewById<Button>(R.id.app_waze).performClick()
            }
            ShadowLooper.idleMainLooper()

            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertNotNull("Clicking Waze when uninstalled should open fallback AlertDialog", dialog)
            assertTrue("Fallback AlertDialog should be showing", dialog.isShowing)
            dialog.dismiss()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
    fun testDashboardAppsPhone_compose() {
        DashboardFeatureFlags.setAppsComposeEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                assertEquals(View.GONE, activity.findViewById<View>(R.id.page_apps).visibility)
                val composeView = activity.findViewById<ComposeView>(R.id.page_apps_compose)
                assertNotNull("ComposeView must be attached when feature flag is enabled", composeView)
                assertEquals(View.GONE, composeView.visibility)
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()

            assertComposeAppsNodesDisplayed()
            scenario.onActivity { activity ->
                assertComposeAppsPageDisplayed(activity)
                captureRootView(activity, composeScreenshotDir, "testDashboardAppsPhone_01_appsTab")
            }

            composeTestRule.onNodeWithTag("app_waze").performClick()
            composeTestRule.waitForIdle()
            ShadowLooper.idleMainLooper()

            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            assertNotNull("Clicking Compose Waze button should open fallback AlertDialog", dialog)
            assertTrue("Fallback AlertDialog should be showing", dialog.isShowing)
            dialog.dismiss()
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h480dp-xhdpi")
    fun testDashboardAppsW720dp() {
        DashboardFeatureFlags.setAppsComposeEnabled(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()

            scenario.onActivity { activity ->
                assertLegacyAppsPageDisplayed(activity)
                captureRootView(activity, screenshotDir, "testDashboardAppsW720dp_01_appsTab")
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w800dp-h480dp-xhdpi")
    fun testDashboardAppsW720dp_compose() {
        DashboardFeatureFlags.setAppsComposeEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()

            assertComposeAppsNodesDisplayed()
            scenario.onActivity { activity ->
                assertComposeAppsPageDisplayed(activity)
                captureRootView(activity, composeScreenshotDir, "testDashboardAppsW720dp_01_appsTab")
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", fontScale = 1.3f)
    fun testDashboardAppsLargeFont() {
        DashboardFeatureFlags.setAppsComposeEnabled(false)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()

            scenario.onActivity { activity ->
                assertLegacyAppsPageDisplayed(activity)
                captureRootView(activity, screenshotDir, "testDashboardAppsLargeFont_01_wrappedLabels")
            }
        }
    }

    @Test
    @Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", fontScale = 1.3f)
    fun testDashboardAppsLargeFont_compose() {
        DashboardFeatureFlags.setAppsComposeEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            ShadowLooper.idleMainLooper()
            composeTestRule.waitForIdle()

            assertComposeAppsNodesDisplayed()
            scenario.onActivity { activity ->
                assertComposeAppsPageDisplayed(activity)
                captureRootView(
                    activity,
                    composeScreenshotDir,
                    "testDashboardAppsLargeFont_01_wrappedLabels"
                )
            }
        }
    }

    private fun assertLegacyAppsPageDisplayed(activity: MainActivity) {
        val appsPage = activity.findViewById<ViewGroup>(R.id.page_apps)
        assertEquals(View.VISIBLE, appsPage.visibility)
        assertNull(activity.findViewById<View>(R.id.page_apps_compose))
        assertEquals(View.GONE, activity.findViewById<View>(R.id.page_panel).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.page_trips).visibility)

        val heading = appsPage.getChildAt(0) as TextView
        assertEquals("Seus apps", heading.text.toString())

        val expectedButtons = listOf(
            R.id.app_waze to "Waze\nTrânsito e navegação",
            R.id.app_maps to "Google Maps\nMapas e destinos",
            R.id.app_abrp to "ABRP\nRotas para elétricos",
            R.id.app_spotify to "Spotify\nMúsica e podcasts"
        )
        for ((buttonId, expectedLabel) in expectedButtons) {
            val button = activity.findViewById<Button>(buttonId)
            assertEquals(View.VISIBLE, button.visibility)
            assertTrue("Button $buttonId should be enabled", button.isEnabled)
            assertEquals(expectedLabel, button.text.toString())
            assertTrue("Button $buttonId should have positive measured size", button.width > 0 && button.height > 0)
        }
    }

    private fun assertComposeAppsPageDisplayed(activity: MainActivity) {
        val legacyAppsPage = activity.findViewById<ViewGroup>(R.id.page_apps)
        assertEquals(View.GONE, legacyAppsPage.visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.page_panel).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.page_trips).visibility)

        val composeView = activity.findViewById<ComposeView>(R.id.page_apps_compose)
        assertNotNull("ComposeView must exist when flag is enabled", composeView)
        assertTrue("ComposeView must be attached", composeView.isAttachedToWindow)
        assertEquals(View.VISIBLE, composeView.visibility)
        assertTrue("ComposeView must have positive size", composeView.width > 0 && composeView.height > 0)
    }

    private fun assertComposeAppsNodesDisplayed() {
        composeTestRule.onNodeWithTag("page_apps_compose").assertIsDisplayed()
        composeTestRule.onNodeWithText("Seus apps").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_waze")
            .assertIsDisplayed()
            .assertTextEquals("Waze\nTrânsito e navegação")
        composeTestRule.onNodeWithTag("app_maps")
            .assertIsDisplayed()
            .assertTextEquals("Google Maps\nMapas e destinos")
        composeTestRule.onNodeWithTag("app_abrp")
            .assertIsDisplayed()
            .assertTextEquals("ABRP\nRotas para elétricos")
        composeTestRule.onNodeWithTag("app_spotify")
            .assertIsDisplayed()
            .assertTextEquals("Spotify\nMúsica e podcasts")
    }

    private fun captureRootView(activity: MainActivity, dir: File, fileName: String) {
        val root = activity.window.decorView.rootView
        assertTrue("Root view must be laid out", root.width > 0 && root.height > 0)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(activity.getColor(R.color.dash_background))
        root.draw(canvas)
        saveScreenshot(bitmap, dir, fileName)
    }

    private fun saveScreenshot(bitmap: Bitmap, dir: File, fileName: String) {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val file = File(dir, "$fileName.png")
        try {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            println("SCREENSHOT_DIR: ${dir.absolutePath}")
        } catch (e: IOException) {
            throw RuntimeException("Failed to save screenshot $fileName", e)
        }
    }
}
