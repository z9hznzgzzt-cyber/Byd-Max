package com.bydmax.app.ui.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.bydmax.app.ThemeManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BydThemePreferencesTest {
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SharedPrefsBydThemePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        BydThemeRepository.resetForTests()
    }

    @Test
    fun resolvesAutoDayAndNightOledCorrectly() {
        assertFalse(resolveBydDarkTheme(BydThemeMode.AUTO, systemNight = false))
        assertTrue(resolveBydDarkTheme(BydThemeMode.AUTO, systemNight = true))
        assertFalse(resolveBydDarkTheme(BydThemeMode.DAY, systemNight = true))
        assertTrue(resolveBydDarkTheme(BydThemeMode.NIGHT_OLED, systemNight = false))

        assertFalse(resolveBydDarkThemeFromUiMode(BydThemeMode.AUTO, Configuration.UI_MODE_NIGHT_NO))
        assertTrue(resolveBydDarkThemeFromUiMode(BydThemeMode.AUTO, Configuration.UI_MODE_NIGHT_YES))
        assertFalse(resolveBydDarkThemeFromUiMode(BydThemeMode.DAY, Configuration.UI_MODE_NIGHT_YES))
        assertTrue(resolveBydDarkThemeFromUiMode(BydThemeMode.NIGHT_OLED, Configuration.UI_MODE_NIGHT_NO))
    }

    @Test
    fun persistsThemeAndSyncsLegacyThemeManager() {
        val repo = BydThemeRepository.shared(context)
        assertEquals(BydThemeMode.AUTO, repo.currentMode())

        repo.setMode(BydThemeMode.DAY)
        assertEquals(BydThemeMode.DAY, BydThemeRepository(SharedPrefsBydThemePreferencesStore(
            context.getSharedPreferences(SharedPrefsBydThemePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE),
        )).currentMode())
        val legacyDay = ThemeManager(context).resolve(Configuration.UI_MODE_NIGHT_YES)
        assertTrue(legacyDay.light)
        assertEquals(0xfff2f4f7.toInt(), legacyDay.base)

        repo.setMode(BydThemeMode.NIGHT_OLED)
        assertEquals(BydThemeMode.NIGHT_OLED, repo.mode.value)
        val legacyOled = ThemeManager(context).resolve(Configuration.UI_MODE_NIGHT_NO)
        assertFalse(legacyOled.light)
        assertEquals(android.graphics.Color.BLACK, legacyOled.base)
    }

    @Test
    fun mapsLegacyDarkPrefToNightOledAndUsesOfficialColors() {
        val prefs = context.getSharedPreferences(
            SharedPrefsBydThemePreferencesStore.PREFS_NAME,
            Context.MODE_PRIVATE,
        )
        prefs.edit().putString(SharedPrefsBydThemePreferencesStore.KEY_LEGACY_MODE, "DARK").commit()
        val store = SharedPrefsBydThemePreferencesStore(prefs)
        assertEquals(BydThemeMode.NIGHT_OLED, store.loadMode())

        assertEquals(0xFFF2F4F7.toInt(), BydUiSpecColors.LightCanvas.toArgb())
        assertEquals(0xFF000000.toInt(), BydUiSpecColors.DarkCanvas.toArgb())
    }

    @Test
    fun persistsGlassLevelsWithStandardDefaultAndLowerAlphaForGlass() {
        val repo = BydThemeRepository.shared(context)
        assertEquals(BydGlassLevel.STANDARD, repo.currentGlassLevel())
        assertEquals("Padrão", BydGlassLevel.STANDARD.label)
        assertEquals("Vidro", BydGlassLevel.GLASS.label)
        assertEquals("Noite", BydThemeMode.NIGHT_OLED.label)

        assertTrue(BydGlassLevel.GLASS.cardAlphaDay < BydGlassLevel.STANDARD.cardAlphaDay)
        assertTrue(BydGlassLevel.GLASS.cardAlphaNight < BydGlassLevel.STANDARD.cardAlphaNight)
        assertTrue(BydGlassLevel.GLASS.capsuleAlphaNight < BydGlassLevel.STANDARD.capsuleAlphaNight)

        repo.setGlassLevel(BydGlassLevel.GLASS)
        val reloaded = BydThemeRepository(
            SharedPrefsBydThemePreferencesStore(
                context.getSharedPreferences(SharedPrefsBydThemePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE),
            ),
        )
        assertEquals(BydGlassLevel.GLASS, reloaded.currentGlassLevel())
    }
}
