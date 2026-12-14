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

    private fun choosePin() {
        val dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dialog.isShowing)
        val list = dialog.listView
        list.performItemClick(list.adapter.getView(0,null,list),0,0)
    }

    @Test fun hiddenSurvivesRestoreWithFavorite() {
        val rows = listOf(DashboardAppItem("a/A","A"), DashboardAppItem("b/B","B"))
        val catalog = LauncherCatalog(app)
        catalog.toggle("b/B")
        catalog.hide("b/B", hide = true)
        assertEquals("a/A", LauncherCatalog(app).ordered(rows).single().id)
        assertTrue(LauncherCatalog(app).ordered(rows, hiddenOnly = true).single().pinned)
        catalog.hide("b/B", hide = false)
        assertEquals("b/B", catalog.ordered(rows).first().id)
        catalog.hide("b/B", hide = true)
        catalog.hide("a/A", hide = true)
        catalog.restoreAll()
        assertEquals(2,catalog.ordered(rows).size)
    }

    @Test fun hiddenPageAndBack() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { a ->
                a.findViewById<View>(R.id.tab_settings).performClick()
                a.findViewById<View>(R.id.hidden_apps).performClick()
            }
            scenario.recreate()
            scenario.onActivity { a ->
                assertTrue(a.findViewById<View>(R.id.settings_detail).isShown)
                a.onBackPressedDispatcher.onBackPressed()
                assertTrue(a.findViewById<View>(R.id.settings_home).isShown)
            }
        }
    }

    @Test fun onlyRecentPositiveReadingsBlockEditing() {
        fun speed(value: Double?, age: Long = 0) = MainActivity.confirmedMotion(
            VehicleSnapshot(10000 - age, value, null, null, null, null, null, null, null, null, null, null),
            10000,
        )
        assertFalse(speed(null))
        assertFalse(speed(0.0))
        assertFalse(speed(Double.NaN))
        assertFalse(speed(20.0,5000))
        assertFalse(speed(20.0,-1))
        assertTrue(speed(0.01))
    }

    @Test fun hideUsingMenuAndRestoreInSettings() {
        val key = LauncherFixtures.id(1)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var root: View
            scenario.onActivity {
                root = it.window.decorView
                it.findViewById<View>(R.id.tab_apps).performClick()
            }
            LauncherFixtures.await { root.findViewWithTag<View>(key) != null }
            scenario.onActivity { a ->
                root.findViewWithTag<View>(key).performLongClick()
                root.findViewWithTag<View>(key).performClick()
                val list = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().listView
                assertEquals("Ocultar",list.adapter.getItem(1))
                list.performItemClick(list.adapter.getView(1,null,list),1,1)
                assertNull(root.findViewWithTag(key))
                a.findViewById<View>(R.id.tab_settings).performClick()
                a.findViewById<View>(R.id.hidden_apps).performClick()
                val body = a.findViewById<android.widget.LinearLayout>(R.id.settings_body)
                val hidden = body.getChildAt(1) as android.widget.LinearLayout
                val restore = hidden.getChildAt(2) as TextView
                assertTrue(restore.text.contains("Câmera"))
                restore.performClick()
                assertNotNull(root.findViewWithTag<View>(key))
            }
        }
    }

    @Test fun customOrderPersistsAndRespectsGroups() {
        val catalog = LauncherCatalog(app)
        val rows = listOf("A","B","C","D","E").map { DashboardAppItem(it,it) }
        catalog.toggle("B")
        catalog.hide("D", hide = true)
        assertTrue(catalog.move(rows,"E","A"))
        assertFalse(catalog.move(rows,"C","B"))
        assertFalse(catalog.move(rows,"D","C"))
        val reopened = LauncherCatalog(app)
        assertEquals(listOf("B","E","A","C"),reopened.ordered(rows).map { it.id })
        assertTrue(reopened.ordered(rows).first().pinned)
        reopened.restoreAll()
        assertEquals(5,reopened.ordered(rows).size)
        assertTrue(reopened.move(rows,"E","C"))
        assertEquals(listOf("B","A","C","E","D"),reopened.ordered(rows).map { it.id })
    }

    @Test fun tipDismissalSurvivesRecreation() {
        val catalog = LauncherCatalog(app)
        assertTrue(catalog.showTip())
        catalog.dismissTip()
        assertFalse(LauncherCatalog(app).showTip())
    }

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
            scenario.onActivity {
                root.findViewWithTag<View>(key).performLongClick()
                root.findViewWithTag<View>(key).performClick()
                choosePin()
            }
            scenario.recreate()
            scenario.onActivity { a ->
                root = a.window.decorView
                assertTrue(a.findViewById<View>(R.id.tab_apps).isSelected)
            }
            LauncherFixtures.await { root.findViewWithTag<View>(key) != null }
            val tile = root.findViewWithTag<TextView>(key)
            assertEquals("★ Navegação",tile.text.toString())
            tile.performLongClick()
            root.findViewWithTag<View>(key).performClick()
            choosePin()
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
            compose.onNodeWithTag(key).performClick()
            scenario.onActivity { choosePin() }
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
