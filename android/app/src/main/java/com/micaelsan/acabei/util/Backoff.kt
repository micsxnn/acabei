package com.micaelsan.acabei.util

object Backoff {
    private const val BASE_MS = 1_000L
    private const val MAX_MS = 30_000L

    fun delayMs(attempt: Int): Long {
        val safe = attempt.coerceIn(0, 10)
        val delay = BASE_MS shl safe
        return if (delay > MAX_MS) MAX_MS else delay
    }
}
