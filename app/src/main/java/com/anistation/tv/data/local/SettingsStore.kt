package com.anistation.tv.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.player.SubtitleBgPreset
import com.anistation.tv.player.SubtitleSizePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "anistation_settings")

data class AppSettings(
    val enabledProviders: Set<String> = setOf("yummy", "anilibria", "shikimori"),
    val preferredQuality: Int = 1080,
    val autoSkipOpening: Boolean = false,
    val autoPlayNextEpisode: Boolean = true,
    val aspectRatioMode: Int = 0,
    val skipFillers: Boolean = false,
    val subtitleSizeSp: Int = SubtitleSizePreset.MEDIUM.sp,
    val subtitleBgOpacity: Int = SubtitleBgPreset.SEMI.opacityPercent,
    val yummyAppToken: String = "",
    val yummyUserToken: String = "",
    val yummyUserId: Long = 0L,
    val yummyNickname: String = "",
    val yummyAvatarUrl: String = "",
) {
    val yummyAccount: YummyAccount
        get() = YummyAccount(
            userId = yummyUserId,
            nickname = yummyNickname,
            avatarUrl = yummyAvatarUrl,
            hasUserToken = yummyUserToken.isNotBlank(),
            hasAppToken = yummyAppToken.isNotBlank(),
        )
}

class SettingsStore(private val context: Context) {
    private object Keys {
        val ENABLED_PROVIDERS = stringSetPreferencesKey("enabled_providers")
        val PREFERRED_QUALITY = intPreferencesKey("preferred_quality")
        val AUTO_SKIP_OPENING = booleanPreferencesKey("auto_skip_opening")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val ASPECT_RATIO_MODE = intPreferencesKey("aspect_ratio_mode")
        val SKIP_FILLERS = booleanPreferencesKey("skip_fillers")
        val SUBTITLE_SIZE_SP = intPreferencesKey("subtitle_size_sp")
        val SUBTITLE_BG_OPACITY = intPreferencesKey("subtitle_bg_opacity")
        val YUMMY_APP_TOKEN = stringPreferencesKey("yummy_app_token")
        val YUMMY_USER_TOKEN = stringPreferencesKey("yummy_user_token")
        val YUMMY_USER_ID = longPreferencesKey("yummy_user_id")
        val YUMMY_NICKNAME = stringPreferencesKey("yummy_nickname")
        val YUMMY_AVATAR_URL = stringPreferencesKey("yummy_avatar_url")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            enabledProviders = prefs[Keys.ENABLED_PROVIDERS] ?: setOf("yummy", "anilibria", "shikimori"),
            preferredQuality = prefs[Keys.PREFERRED_QUALITY] ?: 1080,
            autoSkipOpening = prefs[Keys.AUTO_SKIP_OPENING] ?: false,
            autoPlayNextEpisode = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            aspectRatioMode = prefs[Keys.ASPECT_RATIO_MODE] ?: 0,
            skipFillers = prefs[Keys.SKIP_FILLERS] ?: false,
            subtitleSizeSp = prefs[Keys.SUBTITLE_SIZE_SP] ?: SubtitleSizePreset.MEDIUM.sp,
            subtitleBgOpacity = prefs[Keys.SUBTITLE_BG_OPACITY] ?: SubtitleBgPreset.SEMI.opacityPercent,
            yummyAppToken = prefs[Keys.YUMMY_APP_TOKEN].orEmpty(),
            yummyUserToken = prefs[Keys.YUMMY_USER_TOKEN].orEmpty(),
            yummyUserId = prefs[Keys.YUMMY_USER_ID] ?: 0L,
            yummyNickname = prefs[Keys.YUMMY_NICKNAME].orEmpty(),
            yummyAvatarUrl = prefs[Keys.YUMMY_AVATAR_URL].orEmpty(),
        )
    }

    suspend fun current(): AppSettings = settingsFlow.first()

    suspend fun toggleProvider(providerId: String, enabled: Boolean) {
        context.dataStore.edit { prefs ->
            val current = (prefs[Keys.ENABLED_PROVIDERS] ?: setOf("yummy", "anilibria", "shikimori")).toMutableSet()
            if (enabled) {
                current.add(providerId)
            } else if (current.size > 1) {
                current.remove(providerId)
            }
            prefs[Keys.ENABLED_PROVIDERS] = current
        }
    }

    suspend fun setPreferredQuality(quality: Int) {
        context.dataStore.edit { it[Keys.PREFERRED_QUALITY] = quality }
    }

    suspend fun setAutoSkipOpening(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SKIP_OPENING] = enabled }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setAspectRatioMode(mode: Int) {
        context.dataStore.edit { it[Keys.ASPECT_RATIO_MODE] = mode }
    }

    suspend fun setSkipFillers(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SKIP_FILLERS] = enabled }
    }

    suspend fun setSubtitleSizeSp(sizeSp: Int) {
        context.dataStore.edit { it[Keys.SUBTITLE_SIZE_SP] = sizeSp }
    }

    suspend fun setSubtitleBgOpacity(opacity: Int) {
        context.dataStore.edit { it[Keys.SUBTITLE_BG_OPACITY] = opacity }
    }

    suspend fun saveYummyAppToken(token: String) {
        context.dataStore.edit { it[Keys.YUMMY_APP_TOKEN] = token.trim() }
    }

    suspend fun saveYummySession(
        userToken: String,
        appToken: String? = null,
        userId: Long,
        nickname: String,
        avatarUrl: String,
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.YUMMY_USER_TOKEN] = userToken.trim()
            if (!appToken.isNullOrBlank()) {
                prefs[Keys.YUMMY_APP_TOKEN] = appToken.trim()
            }
            prefs[Keys.YUMMY_USER_ID] = userId
            prefs[Keys.YUMMY_NICKNAME] = nickname
            prefs[Keys.YUMMY_AVATAR_URL] = avatarUrl
        }
    }

    suspend fun clearYummySession() {
        context.dataStore.edit { prefs ->
            prefs[Keys.YUMMY_USER_TOKEN] = ""
            prefs[Keys.YUMMY_USER_ID] = 0L
            prefs[Keys.YUMMY_NICKNAME] = ""
            prefs[Keys.YUMMY_AVATAR_URL] = ""
        }
    }
}
