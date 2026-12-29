package com.bydmax.app.ui.wallpaper

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BydWallpaperTest {
    private lateinit var context: Context
    private lateinit var cacheDir: File

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        cacheDir = Files.createTempDirectory("bydmax_wp_test").toFile()
        BydWallpaperRepository.resetForTests()
    }

    @After
    fun tearDown() {
        cacheDir.deleteRecursively()
    }

    @Test
    fun hasFivePresetsWithFourRealWebpDrawablesAndPureSolid() {
        assertEquals(
            listOf("Aurora", "Costa", "Estúdio", "Praia", "Puro"),
            BydWallpaperPreset.entries.map { it.label },
        )
        assertEquals(BydWallpaperPreset.ESTUDIO, BydWallpaperPreset.DEFAULT)
        assertNotNull(BydWallpaperPreset.AURORA.drawableRes)
        assertNotNull(BydWallpaperPreset.COSTA.drawableRes)
        assertNotNull(BydWallpaperPreset.ESTUDIO.drawableRes)
        assertNotNull(BydWallpaperPreset.PRAIA.drawableRes)
        assertNull(BydWallpaperPreset.PURO.drawableRes)
        assertNotNull(presetWallpaperColors(BydWallpaperPreset.AURORA, darkTheme = true))
        assertNotNull(presetWallpaperColors(BydWallpaperPreset.COSTA, darkTheme = false))
        assertNotNull(presetWallpaperColors(BydWallpaperPreset.ESTUDIO, darkTheme = true))
        assertNotNull(presetWallpaperColors(BydWallpaperPreset.PRAIA, darkTheme = false))
        assertNull(presetWallpaperColors(BydWallpaperPreset.PURO, darkTheme = true))
        assertNull(presetWallpaperColors(BydWallpaperPreset.PURO, darkTheme = false))
    }

    @Test
    fun blurToggleControlsInnerScreenVeilOnly() {
        assertTrue(shouldApplyInnerScreenBlur(isInnerScreen = true, blurInnerScreens = true))
        assertFalse(shouldApplyInnerScreenBlur(isInnerScreen = true, blurInnerScreens = false))
        assertFalse(shouldApplyInnerScreenBlur(isInnerScreen = false, blurInnerScreens = true))
        assertFalse(shouldApplyInnerScreenBlur(isInnerScreen = false, blurInnerScreens = false))
    }

    @Test
    fun boxBlurSmoothsHighContrastPixels() {
        val w = 16
        val h = 16
        val pixels = IntArray(w * h) { idx ->
            if ((idx % w) < w / 2) Color.WHITE else Color.BLACK
        }
        BydWallpaperBlurProcessor.boxBlurArgb(pixels, w, h, radius = 3, passes = 2)
        val centerLeft = pixels[(h / 2) * w + (w / 2 - 1)]
        val r = Color.red(centerLeft)
        assertTrue("Esperava suavização intermediária no centro, mas obteve r=$r", r in 40..220)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun importsGeneratesDualBlurCacheAndReloads() {
        val uri = Uri.parse("content://bydmax.wp.test/sample.png")
        val pngBytes = ByteArrayOutputStream().apply {
            val src = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
            src.eraseColor(Color.rgb(20, 120, 210))
            src.compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()

        Shadows.shadowOf(context.contentResolver)
            .registerInputStreamSupplier(uri) { ByteArrayInputStream(pngBytes) }

        val store = InMemoryBydWallpaperPreferencesStore()
        val repo = BydWallpaperRepository(store = store, cacheDir = cacheDir, executor = null)

        var importedOk = false
        repo.importPhoto(context, uri) { ok -> importedOk = ok }

        assertTrue(importedOk)
        assertTrue(repo.state.value.isCustomActive)
        val files = BydWallpaperBlurProcessor.filesIn(cacheDir)
        assertTrue(files.original.exists() && files.original.length() > 0)
        assertTrue(files.homeBlur.exists() && files.homeBlur.length() > 0)
        assertTrue(files.deepBlur.exists() && files.deepBlur.length() > 0)

        val homeBackdrop = repo.resolveBackdrop(darkTheme = true, isInnerScreen = false)
        val innerBackdropBlurred = repo.resolveBackdrop(darkTheme = true, isInnerScreen = true)
        assertNotNull(homeBackdrop.bitmap)
        assertFalse(homeBackdrop.deepBlurVeil)
        assertNotNull(innerBackdropBlurred.bitmap)
        assertTrue(innerBackdropBlurred.deepBlurVeil)
        assertTrue(innerBackdropBlurred.bitmap!!.width <= homeBackdrop.bitmap!!.width)

        repo.setBlurInnerScreens(false)
        val innerBackdropSharp = repo.resolveBackdrop(darkTheme = true, isInnerScreen = true)
        assertFalse(innerBackdropSharp.deepBlurVeil)
        assertEquals(640, innerBackdropSharp.bitmap!!.width)

        repo.selectPreset(BydWallpaperPreset.PURO)
        val pureBackdrop = repo.resolveBackdrop(darkTheme = true, isInnerScreen = true)
        assertNull(pureBackdrop.bitmap)
        assertNull(pureBackdrop.gradientColors)
        assertNull(pureBackdrop.fallbackDrawableRes)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun missingOrCorruptCustomImageFallsBackToDefaultPresetWithoutCrash() {
        val files = BydWallpaperBlurProcessor.filesIn(cacheDir)
        files.original.writeBytes(byteArrayOf(0x00, 0x01, 0x02))
        val store = InMemoryBydWallpaperPreferencesStore(
            preset = BydWallpaperPreset.COSTA,
            sourceType = BydWallpaperSourceType.CUSTOM_IMAGE,
        )
        val repo = BydWallpaperRepository(store = store, cacheDir = cacheDir, executor = null)

        repo.ensureCustomLoaded()

        assertEquals(BydWallpaperSourceType.PRESET, repo.state.value.sourceType)
        assertEquals(BydWallpaperPreset.DEFAULT, repo.state.value.preset)
        assertFalse(repo.state.value.hasCustomImage)
        assertNotNull(repo.state.value.lastError)
        assertFalse(files.original.exists())
        val fallbackBackdrop = repo.resolveBackdrop(darkTheme = true, isInnerScreen = true)
        assertNull(fallbackBackdrop.bitmap)
        assertNotNull(fallbackBackdrop.gradientColors)
    }
}
