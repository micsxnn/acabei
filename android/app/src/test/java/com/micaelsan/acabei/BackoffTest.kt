package com.micaelsan.acabei

import com.micaelsan.acabei.util.Backoff
import org.junit.Assert.assertEquals
import org.junit.Test

class BackoffTest {
    @Test
    fun grows_exponentially_then_caps() {
        assertEquals(1_000L, Backoff.delayMs(0))
        assertEquals(2_000L, Backoff.delayMs(1))
        assertEquals(4_000L, Backoff.delayMs(2))
        assertEquals(8_000L, Backoff.delayMs(3))
        assertEquals(16_000L, Backoff.delayMs(4))
        assertEquals(30_000L, Backoff.delayMs(5))
        assertEquals(30_000L, Backoff.delayMs(40))
    }

    @Test
    fun negative_attempts_are_safe() {
        assertEquals(1_000L, Backoff.delayMs(-3))
    }
}
