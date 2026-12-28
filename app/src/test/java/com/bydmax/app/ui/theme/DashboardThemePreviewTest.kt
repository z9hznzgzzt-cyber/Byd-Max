package com.bydmax.app.ui.theme

import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashboardThemePreviewTest {

    @Test
    fun uiSpecTokensMatchDayAndNightOledContract() {
        assertEquals(Color(0xFF00A86B), BydUiSpecColors.Positive)
        assertEquals(Color(0xFFE53935), BydUiSpecColors.Negative)
        assertEquals(Color(0xFFF59E0B), BydUiSpecColors.Warning)
        assertEquals(Color(0xFF2B82F6), BydUiSpecColors.Info)

        val dark = BydUiSpecColors.materialColors(dark = true)
        assertFalse(dark.isLight)
        assertEquals(Color(0xFF000000), dark.background)
        assertEquals(Color(0xFF12161C), dark.surface)
        assertEquals(Color(0xFFF3F4F6), dark.onBackground)

        val light = BydUiSpecColors.materialColors(dark = false)
        assertTrue(light.isLight)
        assertEquals(Color(0xFFF2F4F7), light.background)
        assertEquals(Color(0xFFFFFFFF), light.surface)
        assertEquals(Color(0xFF111827), light.onBackground)
    }

    @Test
    fun resolvePreviewDarkModeFollowsUiModeNightMask() {
        assertTrue(resolvePreviewDarkMode(Configuration.UI_MODE_NIGHT_YES))
        assertFalse(resolvePreviewDarkMode(Configuration.UI_MODE_NIGHT_NO))
        assertTrue(resolvePreviewDarkMode(Configuration.UI_MODE_NIGHT_UNDEFINED))
    }
}
