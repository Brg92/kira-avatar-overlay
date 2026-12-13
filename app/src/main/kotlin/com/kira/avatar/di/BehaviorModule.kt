package com.kira.avatar.di

import com.kira.avatar.domain.behavior.AvatarBehaviorEngine
import com.kira.avatar.domain.behavior.DefaultAvatarBehaviorEngine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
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
        @ApplicationScope applicationScope: CoroutineScope,
    ): AvatarBehaviorEngine = DefaultAvatarBehaviorEngine(
        scope = applicationScope,
    )
}
