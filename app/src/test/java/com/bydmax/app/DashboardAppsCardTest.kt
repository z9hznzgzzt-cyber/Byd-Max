package com.bydmax.app

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bydmax.app.ui.apps.DashboardAppItem
import com.bydmax.app.ui.apps.DashboardAppsCard
import com.bydmax.app.ui.apps.DashboardAppsUiState
import com.bydmax.app.ui.theme.DashboardTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class DashboardAppsCardTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun rendersDefaultAppsAndDispatchesClickIndices() {
        val clickedIndices = mutableListOf<Int>()
        composeTestRule.setContent {
            DashboardTheme {
                DashboardAppsCard(
                    uiState = DashboardAppsUiState(
                        items = listOf(
                            DashboardAppItem("app_waze", "Waze\nTrânsito e navegação"),
                            DashboardAppItem("app_maps", "Google Maps\nMapas e destinos"),
                            DashboardAppItem("app_abrp", "ABRP\nRotas para elétricos"),
                            DashboardAppItem("app_spotify", "Spotify\nMúsica e podcasts"),
                        ),
                    ),
                    onAppClick = { index -> clickedIndices.add(index) },
                )
            }
        }

        composeTestRule.onNodeWithText("Seus apps").assertIsDisplayed()

        val buttonRoleMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        val expectedTagsAndLabels = listOf(
            "app_waze" to "Waze\nTrânsito e navegação",
            "app_maps" to "Google Maps\nMapas e destinos",
            "app_abrp" to "ABRP\nRotas para elétricos",
            "app_spotify" to "Spotify\nMúsica e podcasts",
        )

        expectedTagsAndLabels.forEach { [tag, expectedLabel] ->
            composeTestRule.onNodeWithTag(tag)
                .assertIsDisplayed()
                .assert(buttonRoleMatcher)
                .assertTextEquals(expectedLabel)
                .performClick()
        }

        assertEquals(listOf(0, 1, 2, 3), clickedIndices)
    }

    @Test
    fun handlesOddItemCountWithoutCrash() {
        val clickedIndices = mutableListOf<Int>()
        val customState = DashboardAppsUiState(
            title = "Apps favoritos",
            items = listOf(
                DashboardAppItem(id = "app_1", label = "App 1\nDescrição 1"),
                DashboardAppItem(id = "app_2", label = "App 2\nDescrição 2"),
                DashboardAppItem(id = "app_3", label = "App 3\nDescrição 3"),
            ),
        )

        composeTestRule.setContent {
            DashboardTheme {
                DashboardAppsCard(
                    uiState = customState,
                    onAppClick = { index -> clickedIndices.add(index) },
                )
            }
        }

        composeTestRule.onNodeWithText("Apps favoritos").assertIsDisplayed()
        composeTestRule.onNodeWithTag("app_3").assertIsDisplayed().performClick()
        assertEquals(listOf(2), clickedIndices)
    }
}
