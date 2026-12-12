package com.kira.avatar.di

import com.kira.avatar.core.common.DispatcherProvider
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.domain.behavior.DefaultAvatarBehaviorEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * Hilt module providing the singleton [AvatarBehaviorEngine] instance.
 */
@Module
@InstallIn(SingletonComponent::class)
object BehaviorModule {

    @Provides
    @Singleton
    fun provideAvatarBehaviorEngine(
        dispatcherProvider: DispatcherProvider,
    ): AvatarBehaviorEngine = DefaultAvatarBehaviorEngine(
        scope = CoroutineScope(SupervisorJob() + dispatcherProvider.default),
    )
}
