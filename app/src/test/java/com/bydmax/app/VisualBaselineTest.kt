package com.bydmax.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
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

    @org.junit.Before fun prepare() { LauncherFixtures.setup() }

    @After fun tearDown() { DashboardFeatureFlags.reset() }

    @Test @Config(qualifiers="w960dp-h540dp-land-xhdpi")
    fun songLandscape() = song("paisagem")

    @Test @Config(qualifiers="w540dp-h960dp-port-xhdpi")
    fun songPortrait() = song("retrato")

    @Test @Config(qualifiers="w960dp-h540dp-land-xhdpi")
    fun climateLandscape() = climatePage("paisagem", ThemeManager.Mode.LIGHT)

    @Test @Config(qualifiers="w540dp-h960dp-port-xhdpi")
    fun climatePortrait() = climatePage("retrato", ThemeManager.Mode.DARK)

    private fun climatePage(name: String, mode: ThemeManager.Mode) {
        val theme=ThemeManager(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        theme.set(mode)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.findViewById<View>(R.id.toggle_demo).performClick()
                it.parkedDemo()
                it.findViewById<View>(R.id.tab_controls).performClick()
            }
            ShadowLooper.idleMainLooper()
            scenario.onActivity {
                assertTrue(it.findViewById<View>(R.id.tab_controls).isSelected)
                captureRootView(it,screenshotDir,"059-controles-$name")
                it.onNewIntent(android.content.Intent(MainActivity.CLIMATE))
                val c=VehicleCommandController.shared
                c.command(VehicleCapabilities.Operation.FAN,5)
                c.command(VehicleCapabilities.Operation.PASSENGER,27)
                c.command(VehicleCapabilities.Operation.COOL_LEFT,2)
                c.command(VehicleCapabilities.Operation.HEAT_RIGHT,3)
                c.command(VehicleCapabilities.Operation.FEET,1)
                c.command(VehicleCapabilities.Operation.GLASS,1)
            }
            ShadowLooper.idleMainLooper()
            scenario.onActivity {
                captureRootView(it,screenshotDir,"059-cabine-$name")
                VehicleCommandController.shared.command(VehicleCapabilities.Operation.FAN,0)
                it.findViewById<View>(R.id.tab_panel).performClick()
            }
            BydMaxDatabase.IO.submit(Runnable {}).get(10,java.util.concurrent.TimeUnit.SECONDS)
            ShadowLooper.idleMainLooper()
        }
        theme.reset()
    }

    private fun song(orientation: String) {
        val theme = ThemeManager(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        for (mode in listOf(ThemeManager.Mode.LIGHT, ThemeManager.Mode.DARK, ThemeManager.Mode.OLED)) {
            theme.set(mode)
            checkApps(compose = false, "059-$orientation-$mode")
        }
        theme.reset()
    }

    @Test @Config(qualifiers="w960dp-h540dp-land-xhdpi")
    fun editorAndSettings() {
        val theme = ThemeManager(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        theme.set(ThemeManager.Mode.OLED)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var root: View
            scenario.onActivity {
                root = it.window.decorView
                it.findViewById<View>(R.id.tab_apps).performClick()
            }
            scenario.onActivity { it.findViewById<View>(R.id.tab_trips).performClick() }
            LauncherFixtures.await { (root.findViewById<ViewGroup>(R.id.energy_center)).childCount>=4 }
            ShadowLooper.idleMainLooper()
            scenario.onActivity {
                captureRootView(it,screenshotDir,"059-viagens")
                it.findViewById<View>(R.id.tab_apps).performClick()
            }
            val from = LauncherFixtures.id(2)
            val to = LauncherFixtures.id(0)
            LauncherFixtures.await { root.findViewWithTag<View>(from) != null }
            scenario.onActivity {
                it.findViewById<View>(R.id.dismiss_tip).performClick()
                root.findViewWithTag<View>(from).performLongClick()
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(350))
            scenario.onActivity {
                val done = it.findViewById<View>(R.id.edit_done)
                assertTrue(done.isShown)
                captureRootView(it,screenshotDir,"059-edicao")
                val target = root.findViewWithTag<View>(to)
                assertTrue(target.dispatchDragEvent(drag(android.view.DragEvent.ACTION_DRAG_STARTED,from)))
                assertTrue(target.dispatchDragEvent(drag(android.view.DragEvent.ACTION_DROP,from)))
                val firstRow = it.findViewById<ViewGroup>(R.id.launcher_grid).getChildAt(0) as ViewGroup
                assertNotNull(firstRow.getChildAt(0).findViewWithTag(from))
                done.performClick()
                assertEquals(View.GONE,it.findViewById<View>(R.id.apps_banner).visibility)
                it.findViewById<View>(R.id.tab_settings).performClick()
            }
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                captureRootView(activity,screenshotDir,"059-configuracoes")
                for ([section, title] in listOf(
                    R.id.signals to "Telemetria",
                    R.id.trip_options to "Viagens e Consumo",
                    R.id.units to "Unidades",
                    R.id.connections to "Conectividade",
                    R.id.privacy to "Privacidade",
                )) {
                    activity.findViewById<View>(section).performClick()
                    assertEquals(title, activity.findViewById<TextView>(R.id.detail_title).text.toString())
                }
                assertTrue(!RouteView.online(activity))
                assertTrue(!Travel.prefs(activity).getBoolean("routes",false))
                val bar = activity.layoutInflater.inflate(R.layout.global_dock,null) as android.widget.LinearLayout
                DockOverlayService.styleBar(bar,theme,activity.resources.configuration)
                val climate = DockClimate(VehicleCommandController().apply { simulation(true,0) })
                var shown: View? = null
                val manager = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader,
                    arrayOf(android.view.WindowManager::class.java)) { _,method,args ->
                    if (method.name == "addView") shown = args[0] as View
                    null
                } as android.view.WindowManager
                val panels = DockPanel(bar,manager,android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
                climate.attach(bar,panels,theme.resolve(0))
                val media = DockMedia(bar,panels,theme.resolve(0))
                DockPanel.feedback(bar,theme.resolve(0))
                media.start()
                bar.measure(View.MeasureSpec.makeMeasureSpec(root.width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
                bar.layout(0,0,root.width,bar.measuredHeight)
                val bitmap = Bitmap.createBitmap(root.width,bar.height,Bitmap.Config.ARGB_8888)
                bar.draw(Canvas(bitmap))
                saveScreenshot(bitmap,screenshotDir,"059-barra")
                fun capture(view: View, name: String, width: Int) {
                    view.animate().cancel()
                    view.alpha = 1f
                    view.translationY = 0f
                    view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
                    view.layout(0,0,width,view.measuredHeight)
                    val image = Bitmap.createBitmap(width,view.height,Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(image))
                    saveScreenshot(image,screenshotDir,name)
                }
                climate.choices(true).getChildAt(4).performClick()
                capture(bar,"059-clima",root.width)
                capture(climate.choices(true),"059-ventilador",ThemeViews.dp(bar,464))
                bar.findViewById<View>(R.id.global_player).performClick()
                capture(requireNotNull(shown),"059-player",ThemeViews.dp(bar,360))
                media.stop()
                climate.detach()
            }
        }
        theme.reset()
    }

    // DragEvent não expõe construtor público no SDK. Emule a entrega local pelo Android.
    private fun drag(action: Int, id: String): android.view.DragEvent {
        val event = org.robolectric.util.ReflectionHelpers.callStaticMethod<android.view.DragEvent>(
            android.view.DragEvent::class.java,"obtain")
        org.robolectric.util.ReflectionHelpers.setField(event,"mAction",action)
        org.robolectric.util.ReflectionHelpers.setField(event,"mLocalState",id)
        return event
    }

    @Test fun phone() = checkApps(false, "portrait")
    @Test fun phoneCompose() = checkApps(true, "portrait")
    @Test @Config(qualifiers="w800dp-h480dp-land-xhdpi")
    fun landscape() = checkApps(false, "landscape")
    @Test @Config(qualifiers="w800dp-h480dp-land-xhdpi")
    fun landscapeCompose() = checkApps(true, "landscape")
    @Test @Config(qualifiers="w360dp-h800dp-port-xxhdpi",fontScale=1.3f)
    fun large() = checkApps(false, "large")
    @Test @Config(qualifiers="w360dp-h800dp-port-xxhdpi",fontScale=1.3f)
    fun largeCompose() = checkApps(true, "large")

    private fun checkApps(compose: Boolean, name: String) {
        DashboardFeatureFlags.setAppsComposeEnabled(compose)
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var root: View
            scenario.onActivity { activity ->
                root = activity.window.decorView
                activity.findViewById<View>(R.id.tab_apps).performClick()
            }
            if (compose) {
                composeTestRule.waitUntil(6000) {
                    composeTestRule.onAllNodesWithTag(LauncherFixtures.id(0)).fetchSemanticsNodes().isNotEmpty()
                }
                composeTestRule.onNodeWithTag("page_apps_compose").assertIsDisplayed()
                LauncherFixtures.names.forEachIndexed { index, label ->
                    composeTestRule.onNodeWithTag(LauncherFixtures.id(index)).assertTextEquals(label)
                }
            } else {
                LauncherFixtures.await { (root.findViewWithTag<View>(LauncherFixtures.id(0))?.width ?: 0) > 0 }
                LauncherFixtures.names.forEachIndexed { index, label ->
                    val tile = root.findViewWithTag<TextView>(LauncherFixtures.id(index))
                    assertEquals(label, tile.text.toString())
                    assertNotNull(tile.compoundDrawables[1])
                }
            }
            ShadowLooper.idleMainLooper()
            scenario.onActivity { activity ->
                assertTrue(activity.findViewById<View>(R.id.tab_apps).isSelected)
                captureRootView(activity, if (compose) composeScreenshotDir else screenshotDir, name)
            }
        }
    }

    private fun captureRootView(activity: MainActivity, dir: File, fileName: String) {
        val root = activity.window.decorView.rootView
        assertTrue("Root view must be laid out", (root.width > 0) && (root.height > 0))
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
