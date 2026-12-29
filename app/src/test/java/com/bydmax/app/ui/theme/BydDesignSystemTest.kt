package com.bydmax.app.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BydDesignSystemTest {

    @Test
    fun windowSizeClassMapsByd16x9Breakpoints() {
        assertEquals(BydWindowSizeClass.Compact, resolveBydWindowSizeClass(1024))
        assertEquals(BydWindowSizeClass.Compact, resolveBydWindowSizeClass(1119))
        assertEquals(BydWindowSizeClass.Regular, resolveBydWindowSizeClass(1120))
        assertEquals(BydWindowSizeClass.Regular, resolveBydWindowSizeClass(1280))
        assertEquals(BydWindowSizeClass.Regular, resolveBydWindowSizeClass(1400))
        assertEquals(BydWindowSizeClass.Wide, resolveBydWindowSizeClass(1401))
        assertEquals(BydWindowSizeClass.Wide, resolveBydWindowSizeClass(1536))
    }

    @Test
    fun rotationSupportRespectsExistRotationFlag() {
        assertFalse(resolveBydRotationSupport(0))
        assertTrue(resolveBydRotationSupport(1))
        assertTrue(resolveBydRotationSupport(-1))
    }

    @Test
    fun motionConstantsRespectUiSpecLimits() {
        assertEquals(110, BydMotion.PRESS_DOWN_MS)
        assertEquals(160, BydMotion.PRESS_RETURN_MS)
        assertEquals(0.96f, BydMotion.PRESSED_SCALE, 0.0001f)
        assertTrue(BydMotion.PRESS_DOWN_MS <= 250)
        assertTrue(BydMotion.PRESS_RETURN_MS <= 250)
        assertTrue(BydMotion.STATE_TRANSITION_MS <= 250)
        assertTrue(BydMotion.SCREEN_TRANSITION_MS <= 250)
    }
}
