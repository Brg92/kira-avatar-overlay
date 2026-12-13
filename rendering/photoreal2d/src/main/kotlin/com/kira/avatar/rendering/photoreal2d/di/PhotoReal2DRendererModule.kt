package com.kira.avatar.rendering.photoreal2d.di

import android.content.Context
import android.content.res.AssetManager
import com.kira.avatar.rendering.api.AvatarRenderer
import com.kira.avatar.rendering.photoreal2d.PhotoReal2DRenderer
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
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

    companion object {
        @Provides
        @Singleton
        fun provideAssetManager(
            @ApplicationContext context: Context,
        ): AssetManager = context.assets
    }
}
