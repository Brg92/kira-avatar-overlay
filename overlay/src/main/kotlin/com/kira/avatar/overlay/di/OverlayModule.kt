package com.kira.avatar.overlay.di

import com.kira.avatar.overlay.OverlayServiceController
import com.kira.avatar.overlay.service.OverlayServiceControllerImpl
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module binding [OverlayServiceControllerImpl] as [OverlayServiceController].
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class OverlayModule {

    @Binds
    @Singleton
    abstract fun bindOverlayServiceController(
        impl: OverlayServiceControllerImpl,
    ): OverlayServiceController
}
