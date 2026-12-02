package com.walhalla.shiftalarm.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RescheduleActionsTest {
    @Test
    fun whitelistAcceptsOnlyKnownSystemActions() {
        assertTrue(RescheduleActions.isAllowed(RescheduleActions.LOCKED_BOOT_COMPLETED))
        assertTrue(RescheduleActions.isAllowed(RescheduleActions.BOOT_COMPLETED))
        assertTrue(RescheduleActions.isAllowed(RescheduleActions.TIME_SET))
        assertTrue(RescheduleActions.isAllowed(RescheduleActions.TIMEZONE_CHANGED))
        assertTrue(RescheduleActions.isAllowed(RescheduleActions.MY_PACKAGE_REPLACED))
        assertEquals(5, RescheduleActions.ALLOWED.size)
    }

    @Test
    fun whitelistRejectsNullAndUnknownActions() {
        assertFalse(RescheduleActions.isAllowed(null))
        assertFalse(RescheduleActions.isAllowed(""))
        assertFalse(RescheduleActions.isAllowed("android.intent.action.USER_UNLOCKED"))
        assertFalse(RescheduleActions.isAllowed("android.intent.action.BOOT_COMPLETED.fake"))
    }
}
