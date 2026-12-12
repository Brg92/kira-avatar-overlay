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
    /** Returns non-negative monotonic time in milliseconds for elapsed delta calculations. */
    fun monotonicTimeMs(): Long

    /** Returns current wall-clock time in milliseconds since Unix epoch. */
    fun currentTimeMillis(): Long
}

/**
 * Pure-JVM [Clock] implementation backed by [System.nanoTime] relative to instantiation time.
 *
 * On Android, prefer binding an implementation backed by `android.os.SystemClock.elapsedRealtime()`
 * so monotonic deltas also account for CPU deep-sleep intervals.
 */
class SystemClock : Clock {
    private val originNanoTime: Long = System.nanoTime()

    override fun monotonicTimeMs(): Long = (System.nanoTime() - originNanoTime) / 1_000_000L

    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}
