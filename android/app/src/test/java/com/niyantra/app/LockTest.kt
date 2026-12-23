package com.niyantra.app

import org.junit.Assert.assertEquals
import org.junit.Test

class LockTest {
    private val hour = 3_600_000L

    @Test fun countsDown() = assertEquals(hour - 5_000, lockRemaining(hour, 10_000, 7, 15_000, 7))

    @Test fun endsAtZero() = assertEquals(0, lockRemaining(hour, 0, 7, 9 * hour, 7))

    @Test fun restartKeepsSavedTime() = assertEquals(hour - 20_000, lockRemaining(hour, 50 * hour, 7, 20_000, 8))

    @Test fun restartIsNoticedEvenWhenPhoneRanLonger() =
        assertEquals(hour - 40_000, lockRemaining(hour, 10_000, 7, 40_000, 8))

    @Test fun restartIsNoticedWithoutBootCount() = assertEquals(hour - 5_000, lockRemaining(hour, 10_000, 0, 5_000, 0))

    @Test fun liveTimer() {
        assertEquals("1:42:07", timerText((102 * 60 + 7) * 1000L))
        assertEquals("12:00:00", timerText(12 * hour))
        assertEquals("59:59", timerText(3_599_000))
        assertEquals("00:05", timerText(4_100))
    }

    @Test fun timeText() {
        assertEquals("1h 42m", timeLeft(102 * 60_000L))
        assertEquals("8h 00m", timeLeft(8 * hour))
        assertEquals("2m", timeLeft(61_000))
        assertEquals("45s", timeLeft(45_000))
    }
}
