package com.walhalla.shiftalarm.core.model

/**
 * What the ringing notification must include.
 * Sound, vibration and the Stop/Snooze actions are always on.
 * A full-screen intent is attached only when [canUseFullScreenIntent] is true.
 */
data class RingPresentation(
    val sound: Boolean,
    val vibration: Boolean,
    val stopAction: Boolean,
    val snoozeAction: Boolean,
    val fullScreen: Boolean,
)

fun ringPresentation(canUseFullScreenIntent: Boolean): RingPresentation = RingPresentation(
    sound = true,
    vibration = true,
    stopAction = true,
    snoozeAction = true,
    fullScreen = canUseFullScreenIntent,
)
