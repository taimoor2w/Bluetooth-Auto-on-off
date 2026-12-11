package com.bluetoothautooff.app.notification

/**
 * Decoupled bridge allowing [com.bluetoothautooff.app.scheduler.TimerManager] to manage
 * the optional ongoing countdown notification without coupling to Android Service APIs.
 */
interface CountdownNotificationController {
    fun onTimerStartedOrResumed(targetEndEpochMillis: Long, totalDurationMillis: Long)
    fun onTimerPaused(remainingMillis: Long)
    fun onTimerStopped()
}
