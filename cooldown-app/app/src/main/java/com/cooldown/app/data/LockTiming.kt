package com.cooldown.app.data

/**
 * Decides how much of a lock is left. Pure logic, no Android calls, so it is unit-tested.
 *
 * Two clocks are available:
 *  - the wall clock (time of day), which the user can change in Settings, and
 *  - the uptime clock (elapsedRealtime), which nobody can change but restarts at every reboot.
 *
 * Rules, in order of priority:
 *  1. A lock never lasts longer than the time you chose. When the phone sets its time
 *     automatically, the wall clock is trusted, so the lock ends at the earlier of the two
 *     clocks' answers.
 *  2. While the phone stays on, moving the clock forward by hand doesn't end a lock early:
 *     with automatic time switched off, only the uptime clock counts.
 *  3. After a reboot the uptime clock has restarted, so only the wall clock can be used.
 */
object LockTiming {
    const val UNKNOWN_BOOT = -1

    fun remaining(
        block: Block,
        wallNow: Long,
        elapsedNow: Long,
        bootCount: Int,
        autoTime: Boolean,
    ): Long {
        val byWall = block.endAt - wallNow
        val sameBoot = bootCount != UNKNOWN_BOOT && block.bootCount == bootCount
        if (!sameBoot) return byWall.coerceAtLeast(0L)
        val byUptime = block.endElapsed - elapsedNow
        val left = if (autoTime) minOf(byUptime, byWall) else byUptime
        return left.coerceAtLeast(0L)
    }
}
