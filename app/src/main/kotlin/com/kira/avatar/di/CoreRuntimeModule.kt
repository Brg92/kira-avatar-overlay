package com.kira.avatar.di

import android.os.SystemClock as AndroidOsSystemClock
import com.kira.avatar.core.common.Clock
import com.kira.avatar.core.common.DefaultDispatcherProvider
import com.kira.avatar.core.common.DispatcherProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

/**
 * Qualifier for an application-lifetime [CoroutineScope].
 */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

/**
 * Hilt module providing platform runtime abstractions ([DispatcherProvider], [Clock], and
 * [@ApplicationScope][ApplicationScope] [CoroutineScope]).
 */
@Module
@InstallIn(SingletonComponent::class)
object CoreRuntimeModule {

    @Provides
    @Singleton
    fun provideDispatcherProvider(): DispatcherProvider = DefaultDispatcherProvider()

    @Provides
    @Singleton
    @ApplicationScope
    fun provideApplicationScope(
        dispatcherProvider: DispatcherProvider,
    ): CoroutineScope = CoroutineScope(SupervisorJob() + dispatcherProvider.default)

    @Provides
    @Singleton
    fun provideClock(): Clock = object : Clock {
        override fun monotonicTimeMs(): Long = AndroidOsSystemClock.elapsedRealtime()

        override fun currentTimeMillis(): Long = System.currentTimeMillis()
    }
}
