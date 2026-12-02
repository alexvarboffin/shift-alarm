package com.walhalla.shiftalarm.core.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RingPresentationTest {
    @Test
    fun allowedFullScreenKeepsSoundVibrationAndActions() {
        val presentation = ringPresentation(canUseFullScreenIntent = true)
        assertTrue(presentation.sound)
        assertTrue(presentation.vibration)
        assertTrue(presentation.stopAction)
        assertTrue(presentation.snoozeAction)
        assertTrue(presentation.fullScreen)
    }

    @Test
    fun deniedFullScreenStillKeepsSoundVibrationAndActions() {
        val presentation = ringPresentation(canUseFullScreenIntent = false)
        assertTrue(presentation.sound)
        assertTrue(presentation.vibration)
        assertTrue(presentation.stopAction)
        assertTrue(presentation.snoozeAction)
        assertFalse(presentation.fullScreen)
    }
}
