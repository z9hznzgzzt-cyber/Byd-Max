package com.bydmax.app.ui.shell

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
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
class HomeShellTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun topBarSpeedVisibleOnlyInDriveGear() {
        assertTrue(shouldShowTopBarSpeed("D", 64))
        assertTrue(shouldShowTopBarSpeed("D", 0))
        assertFalse(shouldShowTopBarSpeed("D", null))
        assertFalse(shouldShowTopBarSpeed("P", 0))
        assertFalse(shouldShowTopBarSpeed("R", 8))
        assertFalse(shouldShowTopBarSpeed("N", 12))
    }

    @Test
    fun helpersFormatMediaClimateGearAndMode() {
        assertEquals("Sem música", resolveDisplayMediaTitle(null))
        assertEquals("Sem música", resolveDisplayMediaTitle("   "))
        assertEquals("Midnight Drive", resolveDisplayMediaTitle("Midnight Drive"))

        assertEquals("—", formatClimateTemp(22, known = false, fanLevel = 3, fahrenheit = false))
        assertEquals("OFF", formatClimateTemp(22, known = true, fanLevel = 0, fahrenheit = false))
        assertEquals("22°", formatClimateTemp(22, known = true, fanLevel = 3, fahrenheit = false))
        assertEquals("72°", formatClimateTemp(22, known = true, fanLevel = 3, fahrenheit = true))

        assertEquals("P", resolveGearLabel(1.0))
        assertEquals("R", resolveGearLabel(2.0))
        assertEquals("N", resolveGearLabel(3.0))
        assertEquals("D", resolveGearLabel(4.0))
        assertEquals("—", resolveGearLabel(null))

        assertEquals("EV", resolveDriveModeLabel("EV", null))
        assertEquals("HEV", resolveDriveModeLabel("HEV Paralelo", null))
        assertEquals("HEV", resolveDriveModeLabel(null, 30.0))
        assertEquals("EV", resolveDriveModeLabel(null, 2.0))

        assertEquals(null, resolveConnectedDeviceLabel(null))
        assertEquals(null, resolveConnectedDeviceLabel("   "))
        assertEquals("iPhone 15 Pro", resolveConnectedDeviceLabel(" iPhone 15 Pro "))

        assertEquals("78%", formatTopBarEnergy(isHybrid = false, batteryPercent = 78, combinedRange = 740, distanceUnitLabel = "km"))
        assertEquals("740 km", formatTopBarEnergy(isHybrid = true, batteryPercent = 78, combinedRange = 740, distanceUnitLabel = "km"))
        assertEquals("—", formatTopBarEnergy(isHybrid = true, batteryPercent = 78, combinedRange = null, distanceUnitLabel = "km"))
        assertEquals(740.0, resolveCombinedRange(90.0, 650.0)!!, 0.01)
        assertEquals(320.0, resolveCombinedRange(320.0, null)!!, 0.01)
        assertEquals(null, resolveCombinedRange(null, null))
    }

    @Test
    fun dualZoneShellRendersBarsAndDispatchesActions() {
        var clickedCarPlay = false
        var clickedApps = false
        var clickedClimate = false
        var clickedControls = false
        var clickedPlayPause = false
        var clickedMediaApp = false
        var driverStep = 0
        var passengerStep = 0
        var toggledAc = false
        var toggledDefrost = false
        var toggledRecirc = false

        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Regular,
                        widthDp = 1280,
                        heightDp = 720,
                    ),
                ) {
                    HomeShellScreen(
                        state = sampleHomeShellState(dualZone = true, gear = "D", mode = "EV", speed = 64),
                        onSelectHome = {},
                        onSelectCarPlay = { clickedCarPlay = true },
                        onOpenApps = { clickedApps = true },
                        onOpenClimate = { clickedClimate = true },
                        onDriverTempStep = { driverStep = it },
                        onPassengerTempStep = { passengerStep = it },
                        onToggleAc = { toggledAc = true },
                        onToggleDefrost = { toggledDefrost = true },
                        onToggleRecirculate = { toggledRecirc = true },
                        onTogglePlayPause = { clickedPlayPause = true },
                        onOpenMediaApp = { clickedMediaApp = true },
                        onOpenControls = { clickedControls = true },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("top_status_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_speed").assertIsDisplayed()
        composeRule.onNodeWithTag("top_bar_device").assertIsDisplayed()
        composeRule.onNodeWithText("iPhone 15 Pro").assertIsDisplayed()
        composeRule.onNodeWithText("78%").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_capsule_nav").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_capsule_climate").assertIsDisplayed()
        composeRule.onNodeWithTag("dock_capsule_media").assertIsDisplayed()
        composeRule.onNodeWithText("Midnight Drive").assertIsDisplayed()

        composeRule.onNodeWithTag("dock_nav_carplay").performClick()
        composeRule.onNodeWithTag("dock_nav_apps").performClick()
        composeRule.onNodeWithTag("dock_driver_temp").performClick()
        composeRule.onNodeWithTag("dock_driver_minus").performClick()
        composeRule.onNodeWithTag("dock_passenger_plus").performClick()
        composeRule.onNodeWithTag("dock_btn_ac").performClick()
        composeRule.onNodeWithTag("dock_btn_defrost").performClick()
        composeRule.onNodeWithTag("dock_btn_recirculate").performClick()
        composeRule.onNodeWithTag("dock_media_title_button").performClick()
        composeRule.onNodeWithTag("dock_media_play_pause").performClick()
        composeRule.onNodeWithTag("dock_btn_controls").performClick()

        assertTrue(clickedCarPlay)
        assertTrue(clickedApps)
        assertTrue(clickedClimate)
        assertEquals(-1, driverStep)
        assertEquals(1, passengerStep)
        assertTrue(toggledAc)
        assertTrue(toggledDefrost)
        assertTrue(toggledRecirc)
        assertTrue(clickedMediaApp)
        assertTrue(clickedPlayPause)
        assertTrue(clickedControls)
    }

    @Test
    @Config(qualifiers = "w720dp-h1280dp-port-xhdpi")
    fun portraitDockUsesSingleRowWithThermometerAndCompactIcons() {
        var openedClimate = false
        var toggledPlay = false
        var openedControls = false

        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Compact,
                        widthDp = 720,
                        heightDp = 1280,
                        isPortrait = true,
                    ),
                ) {
                    HomeShellScreen(
                        state = sampleHomeShellState(dualZone = true, gear = "D", mode = "EV", speed = 64),
                        onSelectHome = {},
                        onSelectCarPlay = {},
                        onOpenApps = {},
                        onOpenClimate = { openedClimate = true },
                        onDriverTempStep = {},
                        onPassengerTempStep = {},
                        onToggleAc = {},
                        onToggleDefrost = {},
                        onToggleRecirculate = {},
                        onTogglePlayPause = { toggledPlay = true },
                        onOpenControls = { openedControls = true },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("dock_btn_thermometer").assertIsDisplayed().performClick()
        assertTrue(composeRule.onAllNodesWithTag("dock_driver_temp").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("dock_media_title_button").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("dock_media_play_pause").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("dock_btn_controls").assertIsDisplayed().performClick()

        assertTrue(openedClimate)
        assertTrue(toggledPlay)
        assertTrue(openedControls)
    }

    @Test
    fun singleZoneParkedShellHidesSpeedAndPassengerControls() {
        composeRule.setContent {
            DashboardPreviewTheme(dark = false) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Compact,
                        widthDp = 1024,
                        heightDp = 576,
                    ),
                ) {
                    HomeShellScreen(
                        state = sampleHomeShellState(
                            dualZone = false,
                            gear = "P",
                            mode = "HEV",
                            speed = 0,
                            isHybrid = true,
                            isCharging = true,
                            connectedDeviceName = null,
                        ),
                        onSelectHome = {},
                        onSelectCarPlay = {},
                        onOpenApps = {},
                        onOpenClimate = {},
                        onDriverTempStep = {},
                        onPassengerTempStep = {},
                        onToggleAc = {},
                        onToggleDefrost = {},
                        onToggleRecirculate = {},
                        onTogglePlayPause = {},
                        onOpenControls = {},
                    )
                }
            }
        }

        assertTrue(composeRule.onAllNodesWithTag("top_bar_speed").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("top_bar_device").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("740 km").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithTag("dock_passenger_temp").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("dock_driver_temp").assertIsDisplayed()
    }
}
