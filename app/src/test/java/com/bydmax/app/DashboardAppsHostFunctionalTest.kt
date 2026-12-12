package com.bydmax.app

import android.content.*
import android.net.Uri
import android.os.Looper
import android.view.View
import android.widget.TextView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bydmax.app.flags.DashboardFeatureFlags
import com.bydmax.app.ui.apps.DashboardAppItem
import com.bydmax.app.ui.apps.LauncherCatalog
import java.time.Duration
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class DashboardAppsHostFunctionalTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val app = ApplicationProvider.getApplicationContext<Context>()

    @Before fun setup() { LauncherFixtures.setup() }
    @After fun reset() { DashboardFeatureFlags.reset() }

    @Test fun orderFilterAndPersistentPins() {
        val catalog = LauncherCatalog(app)
        val rows = listOf(DashboardAppItem("z/Z","Zulu"), DashboardAppItem("a/A","Água"),
            DashboardAppItem("b/B","Beta"), DashboardAppItem("b/B","Duplicado"),
            DashboardAppItem(app.packageName + "/.MainActivity","BYD Max"))
        assertEquals(listOf("Água","Beta","Zulu"),catalog.ordered(rows).map { it.label })
        catalog.toggle("z/Z")
        catalog.toggle("b/B")
        assertEquals(listOf("Beta","Zulu","Água"),LauncherCatalog(app).ordered(rows).map { it.label })
        catalog.toggle("z/Z")
        assertFalse(LauncherCatalog(app).ordered(rows).last().pinned)
    }

    @Test fun discoversNewPackageAndLaunchesComponent() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var root: View
            scenario.onActivity { a ->
                root = a.window.decorView
                a.findViewById<View>(R.id.tab_apps).performClick()
            }
            LauncherFixtures.await { root.findViewWithTag<View>(LauncherFixtures.id(0)) != null }
            LauncherFixtures.install(4,"Rádio")
            app.sendBroadcast(Intent(Intent.ACTION_PACKAGE_ADDED,Uri.parse("package:test.apps4")))
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            LauncherFixtures.await { root.findViewWithTag<View>(LauncherFixtures.id(4)) != null }
            scenario.onActivity { a ->
                val radio = root.findViewWithTag<TextView>(LauncherFixtures.id(4))
                assertEquals("Rádio",radio.text.toString())
                radio.performClick()
                assertEquals(LauncherFixtures.id(4),shadowOf(a).nextStartedActivity.component!!.flattenToString())
            }
        }
    }

    @Test fun longPressAndRecreate() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var root: View
            scenario.onActivity { a ->
                root = a.window.decorView
                a.findViewById<View>(R.id.tab_apps).performClick()
            }
            val key = LauncherFixtures.id(3)
            LauncherFixtures.await { root.findViewWithTag<View>(key) != null }
            scenario.onActivity { root.findViewWithTag<View>(key).performLongClick() }
            scenario.recreate()
            scenario.onActivity { a ->
                root = a.window.decorView
                assertTrue(a.findViewById<View>(R.id.tab_apps).isSelected)
            }
            LauncherFixtures.await { root.findViewWithTag<View>(key) != null }
            val tile = root.findViewWithTag<TextView>(key)
            assertEquals("★ Navegação",tile.text.toString())
            tile.performLongClick()
            assertEquals("Navegação",root.findViewWithTag<TextView>(key).text.toString())
        }
    }

    @Test fun composeTabsAndFavorites() {
        DashboardFeatureFlags.setAppsComposeEnabled(true)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { it.findViewById<View>(R.id.tab_apps).performClick() }
            val key = LauncherFixtures.id(2)
            fun waitForTile() = compose.waitUntil(6000) {
                compose.onAllNodesWithTag(key).fetchSemanticsNodes().isNotEmpty()
            }
            waitForTile()
            compose.onNodeWithTag(key).performSemanticsAction(SemanticsActions.OnLongClick)
            compose.onNodeWithTag(key).assertTextEquals("★ Música")
            scenario.recreate()
            waitForTile()
            compose.onNodeWithTag(key).assertTextEquals("★ Música").performClick()
            scenario.onActivity { a ->
                assertEquals(key,shadowOf(a).nextStartedActivity.component!!.flattenToString())
                a.findViewById<View>(R.id.tab_panel).performClick()
                assertEquals(View.GONE,a.findViewById<View>(R.id.page_apps_compose).visibility)
            }
        }
    }
}
