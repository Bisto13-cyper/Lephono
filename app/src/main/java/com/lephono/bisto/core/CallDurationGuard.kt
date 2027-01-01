package com.lephono.bisto.core

/**
 * 1.9.28 item 11: call-duration guard, pure logic.
 *
 * The owner picks a threshold (minutes); when a connected call reaches
 * it, Lephono alerts ONCE (vibration + notification, wired in
 * platform/CallDurationGuardWatcher). It never ends, holds or otherwise
 * touches the call — it is a reminder, not a limiter. Held time still
 * counts (the call is still going), which is what an owner watching a
 * metered plan wants; the alert fires per call, so the next call gets
 * its own.
 */
object CallDurationGuard {

    const val MIN_THRESHOLD_MINUTES = 1
    const val MAX_THRESHOLD_MINUTES = 600
    const val DEFAULT_THRESHOLD_MINUTES = 30

    data class Config(
        val enabled: Boolean = false,
        val thresholdMinutes: Int = DEFAULT_THRESHOLD_MINUTES,
        val vibrate: Boolean = true,
        val notify: Boolean = true
    ) {
        val thresholdMillis: Long
            get() = clampThreshold(thresholdMinutes) * 60_000L
    }

    fun clampThreshold(minutes: Int): Int =
        minutes.coerceIn(MIN_THRESHOLD_MINUTES, MAX_THRESHOLD_MINUTES)

    /**
     * Delay from [nowMillis] until the alert for a call connected at
     * [connectTimeMillis], or null when no alert should be armed:
     * guard off, call not connected yet (connect time 0/unknown), or
     * the threshold already passed before we started watching (the
     * owner is already past it — a late buzz minutes later would be
     * noise, and "once at the threshold" is the contract). A small
     * [graceMillis] window still alerts when the watcher arms a moment
     * after the threshold (service restart mid-call).
     */
    fun delayUntilAlert(
        config: Config,
        connectTimeMillis: Long,
        nowMillis: Long,
        graceMillis: Long = 60_000L
    ): Long? {
        if (!config.enabled) return null
        if (connectTimeMillis <= 0L) return null
        val at = connectTimeMillis + config.thresholdMillis
        val delay = at - nowMillis
        return when {
            delay > 0 -> delay
            delay >= -graceMillis -> 0L
            else -> null
        }
    }

    /** True when [elapsedMillis] has reached the threshold. */
    fun reached(config: Config, elapsedMillis: Long): Boolean =
        config.enabled && elapsedMillis >= config.thresholdMillis
}
