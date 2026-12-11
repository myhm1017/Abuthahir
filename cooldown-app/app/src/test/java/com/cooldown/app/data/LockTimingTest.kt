package com.cooldown.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LockTimingTest {
    private val hour = 3_600_000L
    private val min = 60_000L

    // A 2-hour lock set at wall=10:00 (here 10h), uptime=1h, boot #5.
    private val wallStart = 10 * hour
    private val upStart = 1 * hour
    private val boot = 5
    private val block = Block(
        packageName = "app", label = "App",
        startAt = wallStart, endAt = wallStart + 2 * hour,
        endElapsed = upStart + 2 * hour, bootCount = boot,
    )

    private fun left(wall: Long, up: Long, bootNow: Int = boot, auto: Boolean = true) =
        LockTiming.remaining(block, wall, up, bootNow, auto)

    @Test fun countsDownNormally() {
        assertEquals(2 * hour, left(wallStart, upStart))
        assertEquals(90 * min, left(wallStart + 30 * min, upStart + 30 * min))
    }

    @Test fun unlocksExactlyWhenTimerEnds() {
        assertEquals(1L, left(wallStart + 2 * hour - 1, upStart + 2 * hour - 1))
        assertEquals(0L, left(wallStart + 2 * hour, upStart + 2 * hour))
        assertEquals(0L, left(wallStart + 5 * hour, upStart + 5 * hour))
    }

    @Test fun manualClockForwardDoesNotUnlockEarly() {
        // Automatic time off, clock pushed 3 hours ahead after 10 real minutes.
        assertEquals(110 * min, left(wallStart + 3 * hour + 10 * min, upStart + 10 * min, auto = false))
    }

    @Test fun clockBackwardNeverExtendsLock_autoTime() {
        // Clock moved back 5 hours: still ends after the original 2 hours of real time.
        assertEquals(110 * min, left(wallStart - 5 * hour + 10 * min, upStart + 10 * min, auto = true))
        assertEquals(0L, left(wallStart - 5 * hour + 2 * hour, upStart + 2 * hour, auto = true))
    }

    @Test fun clockBackwardNeverExtendsLock_manualTime() {
        assertEquals(0L, left(wallStart - 5 * hour + 2 * hour, upStart + 2 * hour, auto = false))
    }

    @Test fun networkTimeCorrectionNeverExtendsLock() {
        // Automatic time on and the network moves the clock forward: earlier of the two wins.
        assertEquals(50 * min, left(wallStart + 70 * min, upStart + 10 * min, auto = true))
    }

    @Test fun afterRebootUsesWallClock() {
        // Rebooted (boot #6, uptime restarted): 30 real minutes have passed.
        assertEquals(90 * min, left(wallStart + 30 * min, 2 * min, bootNow = 6))
        assertEquals(0L, left(wallStart + 2 * hour, 2 * min, bootNow = 6))
    }

    @Test fun unknownBootCountFallsBackToWallClock() {
        assertEquals(90 * min, left(wallStart + 30 * min, upStart + 30 * min, bootNow = LockTiming.UNKNOWN_BOOT))
    }

    @Test fun neverNegative() {
        assertEquals(0L, left(wallStart + 100 * hour, upStart + 100 * hour))
    }
}
