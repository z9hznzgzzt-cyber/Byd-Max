package com.bydmax.app.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bydmax.app.ui.theme.BydThemeMode
import com.bydmax.app.ui.theme.BydWindowMetrics
import com.bydmax.app.ui.theme.BydWindowSizeClass
import com.bydmax.app.ui.theme.DashboardPreviewTheme
import com.bydmax.app.ui.theme.LocalBydWindowMetrics
import com.bydmax.app.ui.wallpaper.BydWallpaperPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w1280dp-h720dp-land-xhdpi")
class SettingsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun masterDetailHidesClusterOn5And7InchClusters() {
        assertFalse(isClusterProjectionSupported(hasSecondaryDisplay = false))
        assertFalse(
            isClusterProjectionSupported(
                hasSecondaryDisplay = true,
                clusterDiagonalInches = 5.0,
            ),
        )
        assertFalse(
            isClusterProjectionSupported(
                hasSecondaryDisplay = true,
                clusterDiagonalInches = 7.0,
            ),
        )
        assertTrue(
            isClusterProjectionSupported(
                hasSecondaryDisplay = true,
                secondaryWidthPx = 1280,
                secondaryHeightPx = 480,
                clusterDiagonalInches = 8.8,
            ),
        )
        assertTrue(
            isClusterProjectionSupported(
                hasSecondaryDisplay = true,
                secondaryWidthPx = 1920,
                secondaryHeightPx = 720,
                clusterDiagonalInches = 12.3,
            ),
        )

        val withoutCluster = visibleSettingsCategories(hasClusterProjection = false)
        assertFalse(SettingsCategory.CLUSTER in withoutCluster)
        assertEquals(
            SettingsCategory.APPEARANCE,
            resolveSelectedCategory(SettingsCategory.CLUSTER, withoutCluster),
        )
        val withCluster = visibleSettingsCategories(hasClusterProjection = true)
        assertEquals(
            listOf(
                SettingsCategory.APPEARANCE,
                SettingsCategory.DISPLAY,
                SettingsCategory.CLUSTER,
                SettingsCategory.CARPLAY,
                SettingsCategory.ABOUT,
                SettingsCategory.ADVANCED,
            ),
            withCluster,
        )
        assertTrue(SettingsCategory.ADVANCED.isFooter)
    }

    @Test
    fun carPlayPresetsMatchCalibratedPhysicalWidths() {
        assertEquals(250, CarPlayWidthPreset.INCH_10_1.widthMm)
        assertEquals(320, CarPlayWidthPreset.INCH_12_8.widthMm)
        assertEquals(360, CarPlayWidthPreset.INCH_15_6.widthMm)
        assertEquals(null, CarPlayWidthPreset.CUSTOM.widthMm)
    }

    @Test
    fun masterDetailSwitchesCategoriesAndDispatchesAppearanceActions() {
        var selectedTheme: BydThemeMode? = null
        var selectedPreset: BydWallpaperPreset? = null
        var toggledBlur: Boolean? = null
        var selectedCategory: SettingsCategory? = null
        var backedOut = false

        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Regular,
                        widthDp = 1280,
                        heightDp = 720,
                    ),
                ) {
                    SettingsScreen(
                        state = sampleSettingsState(category = SettingsCategory.APPEARANCE),
                        onBack = { backedOut = true },
                        onSelectCategory = { selectedCategory = it },
                        onSelectThemeMode = { selectedTheme = it },
                        onSelectWallpaperPreset = { selectedPreset = it },
                        onPickCustomWallpaper = {},
                        onToggleBlurInnerScreens = { toggledBlur = it },
                    )
                }
            }
        }

        composeRule.onNodeWithTag("settings_master_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_detail_panel").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_option_DAY").performClick()
        composeRule.onNodeWithTag("wallpaper_preset_COSTA").performClick()
        composeRule.onNodeWithTag("wallpaper_blur_inner_switch").performClick()
        composeRule.onNodeWithTag("settings_cat_carplay").performClick()
        composeRule.onNodeWithTag("settings_back_button").performClick()

        assertEquals(BydThemeMode.DAY, selectedTheme)
        assertEquals(BydWallpaperPreset.COSTA, selectedPreset)
        assertEquals(false, toggledBlur)
        assertEquals(SettingsCategory.CARPLAY, selectedCategory)
        assertTrue(backedOut)
    }

    @Test
    fun rotationOptionHiddenWhenExistRotationIsZero() {
        composeRule.setContent {
            DashboardPreviewTheme(dark = false) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Wide,
                        widthDp = 1536,
                        heightDp = 864,
                        supportsRotation = false,
                    ),
                ) {
                    SettingsScreen(
                        state = sampleSettingsState(
                            category = SettingsCategory.DISPLAY,
                            supportsRotation = false,
                            hasClusterProjection = false,
                        ),
                        onBack = {},
                        onSelectCategory = {},
                        onSelectThemeMode = {},
                        onSelectWallpaperPreset = {},
                        onPickCustomWallpaper = {},
                        onToggleBlurInnerScreens = {},
                    )
                }
            }
        }

        assertTrue(composeRule.onAllNodesWithTag("display_rotation_card").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithTag("settings_cat_cluster").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Tela cheia").assertIsDisplayed()
    }

    @Test
    fun aboutCategoryOpensReleaseNotesAndNonAdvancedAvoidsEngineeringJargon() {
        var openedNotes = false
        composeRule.setContent {
            DashboardPreviewTheme(dark = true) {
                CompositionLocalProvider(
                    LocalBydWindowMetrics provides BydWindowMetrics(
                        sizeClass = BydWindowSizeClass.Compact,
                        widthDp = 1024,
                        heightDp = 576,
                    ),
                ) {
                    SettingsScreen(
                        state = sampleSettingsState(category = SettingsCategory.ABOUT),
                        onBack = {},
                        onSelectCategory = {},
                        onSelectThemeMode = {},
                        onSelectWallpaperPreset = {},
                        onPickCustomWallpaper = {},
                        onToggleBlurInnerScreens = {},
                        onOpenReleaseNotes = { openedNotes = true },
                    )
                }
            }
        }

        composeRule.onNodeWithText("Versão 0.8.1 · Compilação 50").assertIsDisplayed()
        composeRule.onNodeWithTag("about_release_notes_button").performClick()
        assertTrue(openedNotes)

        val nonAdvancedText = SettingsCategory.entries
            .filter { !it.isFooter }
            .joinToString(" ") { "${it.title} ${it.subtitle}" }
            .lowercase()
        listOf(".rcc", "adb", "carplayserv", "com.byd", "ipc", "barra de tarefas")
            .forEach { forbidden ->
                assertFalse("Texto proibido fora de Avançado: $forbidden", nonAdvancedText.contains(forbidden))
            }
    }
}
