package com.walhalla.shiftalarm.core.model

/**
 * Allowed actions for the exported reschedule receiver.
 * Anything else is ignored. These strings match the manifest filter.
 */
object RescheduleActions {
    const val LOCKED_BOOT_COMPLETED: String = "android.intent.action.LOCKED_BOOT_COMPLETED"
    const val BOOT_COMPLETED: String = "android.intent.action.BOOT_COMPLETED"
    const val TIME_SET: String = "android.intent.action.TIME_SET"
    const val TIMEZONE_CHANGED: String = "android.intent.action.TIMEZONE_CHANGED"
    const val MY_PACKAGE_REPLACED: String = "android.intent.action.MY_PACKAGE_REPLACED"

    val ALLOWED: Set<String> = setOf(
        LOCKED_BOOT_COMPLETED,
        BOOT_COMPLETED,
        TIME_SET,
        TIMEZONE_CHANGED,
        MY_PACKAGE_REPLACED,
    )

    fun isAllowed(action: String?): Boolean = action != null && action in ALLOWED
}
