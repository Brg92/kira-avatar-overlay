package com.kira.avatar.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kira.avatar.core.model.AvatarPreferences
import com.kira.avatar.core.model.AvatarRenderState
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.avatarPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "kira_avatar_preferences",
)

/**
 * Persists user configuration for Kira's overlay size and enabled state via DataStore.
 */
@Singleton
class AvatarPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    val preferences: Flow<AvatarPreferences> = context.avatarPreferencesDataStore.data.map { prefs ->
        val rawWidth = prefs[KEY_WIDTH_FRACTION] ?: AvatarRenderState.DEFAULT_WIDTH_FRACTION
        AvatarPreferences(
            widthFraction = rawWidth.coerceIn(
                AvatarRenderState.MIN_WIDTH_FRACTION,
                AvatarRenderState.MAX_WIDTH_FRACTION,
            ),
            isOverlayEnabled = prefs[KEY_OVERLAY_ENABLED] ?: false,
        )
    }

    suspend fun setWidthFraction(widthFraction: Float) {
        val clamped = widthFraction.coerceIn(
            AvatarRenderState.MIN_WIDTH_FRACTION,
            AvatarRenderState.MAX_WIDTH_FRACTION,
        )
        context.avatarPreferencesDataStore.edit { prefs ->
            prefs[KEY_WIDTH_FRACTION] = clamped
        }
    }

    suspend fun setOverlayEnabled(enabled: Boolean) {
        context.avatarPreferencesDataStore.edit { prefs ->
            prefs[KEY_OVERLAY_ENABLED] = enabled
        }
    }

    private companion object {
        val KEY_WIDTH_FRACTION = floatPreferencesKey("width_fraction")
        val KEY_OVERLAY_ENABLED = booleanPreferencesKey("overlay_enabled")
    }
}
