package com.kira.avatar.rendering.photoreal2d.di

import com.kira.avatar.rendering.api.AvatarRenderer
import com.kira.avatar.rendering.photoreal2d.PhotoReal2DRenderer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module binding the Phase 1 [PhotoReal2DRenderer] as the active [AvatarRenderer].
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class PhotoReal2DRendererModule {

    @Binds
    @Singleton
    abstract fun bindAvatarRenderer(impl: PhotoReal2DRenderer): AvatarRenderer
}
