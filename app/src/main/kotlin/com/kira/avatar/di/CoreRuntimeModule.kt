package com.kira.avatar.di

import android.os.SystemClock as AndroidOsSystemClock
import com.kira.avatar.core.common.Clock
import com.kira.avatar.core.common.DefaultDispatcherProvider
import com.kira.avatar.core.common.DispatcherProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module providing platform runtime abstractions ([DispatcherProvider] and [Clock]).
 */
@Module
@InstallIn(SingletonComponent::class)
object CoreRuntimeModule {

    @Provides
    @Singleton
    fun provideDispatcherProvider(): DispatcherProvider = DefaultDispatcherProvider()

    @Provides
    @Singleton
    fun provideClock(): Clock = object : Clock {
        override fun monotonicTimeMs(): Long = AndroidOsSystemClock.elapsedRealtime()

        override fun currentTimeMillis(): Long = System.currentTimeMillis()
    }
}
