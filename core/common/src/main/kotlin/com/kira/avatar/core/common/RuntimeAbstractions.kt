package com.kira.avatar.core.common

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Abstraction over coroutine dispatchers to enable deterministic unit testing.
 */
interface DispatcherProvider {
    val main: CoroutineDispatcher
    val default: CoroutineDispatcher
    val io: CoroutineDispatcher
}

/**
 * Production [DispatcherProvider] backed by standard `kotlinx.coroutines.Dispatchers`.
 */
class DefaultDispatcherProvider : DispatcherProvider {
    override val main: CoroutineDispatcher = Dispatchers.Main
    override val default: CoroutineDispatcher = Dispatchers.Default
    override val io: CoroutineDispatcher = Dispatchers.IO
}

/**
 * Abstract monotonic/wall clock for deterministic time calculations in domain engines and tests.
 */
interface Clock {
    /** Returns elapsed monotonic time in milliseconds. */
    fun elapsedRealtimeMs(): Long

    /** Returns current wall-clock time in milliseconds since Unix epoch. */
    fun currentTimeMillis(): Long
}

/**
 * Production [Clock] implementation backed by JVM system timers.
 */
class SystemClock : Clock {
    override fun elapsedRealtimeMs(): Long = System.nanoTime() / 1_000_000L

    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}
