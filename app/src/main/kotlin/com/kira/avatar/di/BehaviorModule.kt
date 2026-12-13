package com.kira.avatar.di

import com.kira.avatar.core.common.Clock
import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.domain.behavior.DefaultAvatarBehaviorEngine
import com.kira.avatar.domain.environment.EnvironmentContextProvider
import com.kira.avatar.domain.environment.ImeVisibilityObserver
import com.kira.avatar.environment.AndroidEnvironmentContextProvider
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import javax.inject.Singleton

/**
 * Hilt module providing the singleton [EnvironmentContextProvider] and [AvatarBehaviorEngine].
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class BehaviorModule {

    @Binds
    @Singleton
    abstract fun bindEnvironmentContextProvider(
        impl: AndroidEnvironmentContextProvider,
    ): EnvironmentContextProvider

    @Binds
    @Singleton
    abstract fun bindImeVisibilityObserver(
        impl: AndroidEnvironmentContextProvider,
    ): ImeVisibilityObserver

    companion object {
        @Provides
        @Singleton
        fun provideAvatarBehaviorEngine(
            @ApplicationScope applicationScope: CoroutineScope,
            clock: Clock,
            environmentProvider: EnvironmentContextProvider,
        ): AvatarBehaviorEngine = DefaultAvatarBehaviorEngine(
            scope = applicationScope,
            clock = clock,
            environmentProvider = environmentProvider,
        )
    }
}
