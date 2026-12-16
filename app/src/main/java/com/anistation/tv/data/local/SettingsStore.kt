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
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.player.AudioBoostPreset
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.player.SubtitleBgPreset
import com.anistation.tv.player.SubtitleSizePreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "anistation_settings")

data class LocalProfile(
    val id: String,
    val name: String,
)

data class AppSettings(
    val enabledProviders: Set<String> = setOf("yummy", "anilibria", "shikimori"),
    val preferredQuality: Int = 2160,
    val autoSkipOpening: Boolean = false,
    val autoPlayNextEpisode: Boolean = true,
    val aspectRatioMode: Int = 0,
    val skipFillers: Boolean = false,
    val subtitleSizeSp: Int = SubtitleSizePreset.MEDIUM.sp,
    val subtitleBgOpacity: Int = SubtitleBgPreset.SEMI.opacityPercent,
    val audioBoostDb: Int = AudioBoostPreset.OFF.gainDb,
    val debugHudEnabled: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val lastUpdateCheckAtMs: Long = 0L,
    val cachedUpdateJson: String = "",
    val dohProviderId: String = "off",
    val activeProfileId: String = DEFAULT_PROFILE_ID,
    val profilesSerialized: String = DEFAULT_PROFILES_SERIALIZED,
    val yummyAppToken: String = "",
    val yummyUserToken: String = "",
    val yummyUserId: Long = 0L,
    val yummyNickname: String = "",
    val yummyAvatarUrl: String = "",
    val dubbingTypeFilter: String = DubbingType.ALL.storedKey,
    val dubbingQualityFilter: String = DubbingQualityFilter.ALL.storedKey,
    val dubbingPlayerFilter: String = DubbingPickerLogic.PLAYER_AUTO,
    val searchHistoryJson: String = "",
) {
    val searchHistory: List<String>
        get() = parseSearchHistory(searchHistoryJson)

    val dubbingFilterState: DubbingFilterState
        get() = DubbingFilterState(
            type = DubbingType.fromStored(dubbingTypeFilter),
            quality = DubbingQualityFilter.fromStored(dubbingQualityFilter),
            playerKey = dubbingPlayerFilter.trim().ifBlank { DubbingPickerLogic.PLAYER_AUTO },
        )

    fun cachedAvailableUpdate(currentVersion: String): ReleaseUpdateInfo? =
        GitHubUpdateChecker.deserializeReleaseInfo(cachedUpdateJson, currentVersion)
            ?.takeIf { it.hasUpdate }
    val profiles: List<LocalProfile>
        get() = parseProfiles(profilesSerialized)

    val activeProfile: LocalProfile
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.first()

    val yummyAccount: YummyAccount
        get() = YummyAccount(
            userId = yummyUserId,
            nickname = yummyNickname,
            avatarUrl = yummyAvatarUrl,
            hasUserToken = yummyUserToken.isNotBlank(),
            hasAppToken = yummyAppToken.isNotBlank(),
        )

    companion object {
        const val DEFAULT_PROFILE_ID = "default"
        const val DEFAULT_PROFILES_SERIALIZED = "default:Основной|guest:Гость"
        const val MAX_SEARCH_HISTORY = 12
        private val historyJson = Json { ignoreUnknownKeys = true }
        private val stringListSerializer = ListSerializer(String.serializer())

        fun parseSearchHistory(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            return runCatching {
                historyJson.decodeFromString(stringListSerializer, raw)
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .take(MAX_SEARCH_HISTORY)
            }.getOrDefault(emptyList())
        }

        fun serializeSearchHistory(items: List<String>): String =
            historyJson.encodeToString(stringListSerializer, items.take(MAX_SEARCH_HISTORY))

        fun parseProfiles(serialized: String): List<LocalProfile> {
            val parsed = serialized
                .split("|")
                .mapNotNull { token ->
                    val sep = token.indexOf(':')
                    if (sep <= 0) return@mapNotNull null
                    val id = token.substring(0, sep).trim()
                    val name = token.substring(sep + 1).trim()
                    if (id.isEmpty() || name.isEmpty()) null else LocalProfile(id, name)
                }
                .distinctBy { it.id }

            return if (parsed.any { it.id == DEFAULT_PROFILE_ID }) {
                parsed
            } else {
                listOf(LocalProfile(DEFAULT_PROFILE_ID, "Основной")) + parsed
            }
        }

        fun serializeProfiles(profiles: List<LocalProfile>): String {
            val normalized = if (profiles.any { it.id == DEFAULT_PROFILE_ID }) {
                profiles
            } else {
                listOf(LocalProfile(DEFAULT_PROFILE_ID, "Основной")) + profiles
            }
            return normalized.distinctBy { it.id }.joinToString("|") { "${it.id}:${it.name}" }
        }
    }
}

class SettingsStore(private val dataStore: DataStore<Preferences>) {
    constructor(context: Context) : this(context.dataStore)
    private object Keys {
        val ENABLED_PROVIDERS = stringSetPreferencesKey("enabled_providers")
        val PREFERRED_QUALITY = intPreferencesKey("preferred_quality")
        val AUTO_SKIP_OPENING = booleanPreferencesKey("auto_skip_opening")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val ASPECT_RATIO_MODE = intPreferencesKey("aspect_ratio_mode")
        val SKIP_FILLERS = booleanPreferencesKey("skip_fillers")
        val SUBTITLE_SIZE_SP = intPreferencesKey("subtitle_size_sp")
        val SUBTITLE_BG_OPACITY = intPreferencesKey("subtitle_bg_opacity")
        val AUDIO_BOOST_DB = intPreferencesKey("audio_boost_db")
        val DEBUG_HUD_ENABLED = booleanPreferencesKey("debug_hud_enabled")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val LAST_UPDATE_CHECK_AT_MS = longPreferencesKey("last_update_check_at_ms")
        val CACHED_UPDATE_JSON = stringPreferencesKey("cached_update_json")
        val DOH_PROVIDER_ID = stringPreferencesKey("doh_provider_id")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val PROFILES_SERIALIZED = stringPreferencesKey("profiles_serialized")
        val YUMMY_APP_TOKEN = stringPreferencesKey("yummy_app_token")
        val YUMMY_USER_TOKEN = stringPreferencesKey("yummy_user_token")
        val YUMMY_USER_ID = longPreferencesKey("yummy_user_id")
        val YUMMY_NICKNAME = stringPreferencesKey("yummy_nickname")
        val YUMMY_AVATAR_URL = stringPreferencesKey("yummy_avatar_url")
        val DUBBING_TYPE_FILTER = stringPreferencesKey("dubbing_type_filter")
        val DUBBING_QUALITY_FILTER = stringPreferencesKey("dubbing_quality_filter")
        val DUBBING_PLAYER_FILTER = stringPreferencesKey("dubbing_player_filter")
        val SEARCH_HISTORY_JSON = stringPreferencesKey("search_history_json")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            enabledProviders = prefs[Keys.ENABLED_PROVIDERS] ?: setOf("yummy", "anilibria", "shikimori"),
            preferredQuality = prefs[Keys.PREFERRED_QUALITY] ?: 2160,
            autoSkipOpening = prefs[Keys.AUTO_SKIP_OPENING] ?: false,
            autoPlayNextEpisode = prefs[Keys.AUTO_PLAY_NEXT] ?: true,
            aspectRatioMode = prefs[Keys.ASPECT_RATIO_MODE] ?: 0,
            skipFillers = prefs[Keys.SKIP_FILLERS] ?: false,
            subtitleSizeSp = prefs[Keys.SUBTITLE_SIZE_SP] ?: SubtitleSizePreset.MEDIUM.sp,
            subtitleBgOpacity = prefs[Keys.SUBTITLE_BG_OPACITY] ?: SubtitleBgPreset.SEMI.opacityPercent,
            audioBoostDb = AudioBoostPreset.fromGainDb(
                prefs[Keys.AUDIO_BOOST_DB] ?: AudioBoostPreset.OFF.gainDb,
            ).gainDb,
            debugHudEnabled = prefs[Keys.DEBUG_HUD_ENABLED] ?: false,
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true,
            lastUpdateCheckAtMs = prefs[Keys.LAST_UPDATE_CHECK_AT_MS] ?: 0L,
            cachedUpdateJson = prefs[Keys.CACHED_UPDATE_JSON].orEmpty(),
            dohProviderId = prefs[Keys.DOH_PROVIDER_ID]?.takeIf { it.isNotBlank() } ?: "off",
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_PROFILE_ID,
            profilesSerialized = prefs[Keys.PROFILES_SERIALIZED]?.takeIf { it.isNotBlank() }
                ?: AppSettings.DEFAULT_PROFILES_SERIALIZED,
            yummyAppToken = prefs[Keys.YUMMY_APP_TOKEN].orEmpty(),
            yummyUserToken = prefs[Keys.YUMMY_USER_TOKEN].orEmpty(),
            yummyUserId = prefs[Keys.YUMMY_USER_ID] ?: 0L,
            yummyNickname = prefs[Keys.YUMMY_NICKNAME].orEmpty(),
            yummyAvatarUrl = prefs[Keys.YUMMY_AVATAR_URL].orEmpty(),
            dubbingTypeFilter = prefs[Keys.DUBBING_TYPE_FILTER]?.takeIf { it.isNotBlank() }
                ?: DubbingType.ALL.storedKey,
            dubbingQualityFilter = prefs[Keys.DUBBING_QUALITY_FILTER]?.takeIf { it.isNotBlank() }
                ?: DubbingQualityFilter.ALL.storedKey,
            dubbingPlayerFilter = prefs[Keys.DUBBING_PLAYER_FILTER]?.takeIf { it.isNotBlank() }
                ?: DubbingPickerLogic.PLAYER_AUTO,
            searchHistoryJson = prefs[Keys.SEARCH_HISTORY_JSON].orEmpty(),
        )
    }

    suspend fun current(): AppSettings = settingsFlow.first()

    suspend fun toggleProvider(providerId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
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
        dataStore.edit { it[Keys.PREFERRED_QUALITY] = quality }
    }

    suspend fun setAutoSkipOpening(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SKIP_OPENING] = enabled }
    }

    suspend fun setAutoPlayNext(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_PLAY_NEXT] = enabled }
    }

    suspend fun setAspectRatioMode(mode: Int) {
        dataStore.edit { it[Keys.ASPECT_RATIO_MODE] = mode }
    }

    suspend fun setSkipFillers(enabled: Boolean) {
        dataStore.edit { it[Keys.SKIP_FILLERS] = enabled }
    }

    suspend fun setSubtitleSizeSp(sizeSp: Int) {
        dataStore.edit { it[Keys.SUBTITLE_SIZE_SP] = sizeSp }
    }

    suspend fun setSubtitleBgOpacity(opacity: Int) {
        dataStore.edit { it[Keys.SUBTITLE_BG_OPACITY] = opacity }
    }

    suspend fun setAudioBoostDb(gainDb: Int) {
        val normalized = AudioBoostPreset.fromGainDb(gainDb).gainDb
        dataStore.edit { it[Keys.AUDIO_BOOST_DB] = normalized }
    }

    suspend fun setDebugHudEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.DEBUG_HUD_ENABLED] = enabled }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun saveUpdateCheckResult(checkedAtMs: Long, info: ReleaseUpdateInfo?) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_UPDATE_CHECK_AT_MS] = checkedAtMs
            prefs[Keys.CACHED_UPDATE_JSON] = if (info != null && info.hasUpdate) {
                GitHubUpdateChecker.serializeReleaseInfo(info)
            } else {
                ""
            }
        }
    }

    suspend fun setDohProviderId(id: String) {
        dataStore.edit { it[Keys.DOH_PROVIDER_ID] = id.trim().ifEmpty { "off" } }
    }

    suspend fun setActiveProfileId(id: String) {
        dataStore.edit { prefs ->
            val currentProfiles = AppSettings.parseProfiles(
                prefs[Keys.PROFILES_SERIALIZED]?.takeIf { it.isNotBlank() }
                    ?: AppSettings.DEFAULT_PROFILES_SERIALIZED,
            )
            val resolvedId = if (currentProfiles.any { it.id == id }) {
                id
            } else {
                AppSettings.DEFAULT_PROFILE_ID
            }
            prefs[Keys.ACTIVE_PROFILE_ID] = resolvedId
        }
    }

    suspend fun addProfile(name: String): LocalProfile {
        val cleanName = name
            .replace("|", " ")
            .replace(":", " ")
            .trim()
            .ifEmpty { "Профиль" }
        val newProfile = LocalProfile(
            id = "p_${System.currentTimeMillis()}",
            name = cleanName,
        )
        dataStore.edit { prefs ->
            val current = AppSettings.parseProfiles(
                prefs[Keys.PROFILES_SERIALIZED]?.takeIf { it.isNotBlank() }
                    ?: AppSettings.DEFAULT_PROFILES_SERIALIZED,
            )
            prefs[Keys.PROFILES_SERIALIZED] = AppSettings.serializeProfiles(current + newProfile)
            prefs[Keys.ACTIVE_PROFILE_ID] = newProfile.id
        }
        return newProfile
    }

    suspend fun deleteProfile(id: String) {
        if (id == AppSettings.DEFAULT_PROFILE_ID) return
        dataStore.edit { prefs ->
            val current = AppSettings.parseProfiles(
                prefs[Keys.PROFILES_SERIALIZED]?.takeIf { it.isNotBlank() }
                    ?: AppSettings.DEFAULT_PROFILES_SERIALIZED,
            )
            val remaining = current.filterNot { it.id == id }
            prefs[Keys.PROFILES_SERIALIZED] = AppSettings.serializeProfiles(remaining)
            val activeId = prefs[Keys.ACTIVE_PROFILE_ID] ?: AppSettings.DEFAULT_PROFILE_ID
            if (activeId == id) {
                prefs[Keys.ACTIVE_PROFILE_ID] = AppSettings.DEFAULT_PROFILE_ID
            }
        }
    }

    suspend fun saveYummyAppToken(token: String) {
        dataStore.edit { it[Keys.YUMMY_APP_TOKEN] = token.trim() }
    }

    suspend fun saveYummySession(
        userToken: String,
        appToken: String? = null,
        userId: Long,
        nickname: String,
        avatarUrl: String,
    ) {
        dataStore.edit { prefs ->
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
        dataStore.edit { prefs ->
            prefs[Keys.YUMMY_USER_TOKEN] = ""
            prefs[Keys.YUMMY_USER_ID] = 0L
            prefs[Keys.YUMMY_NICKNAME] = ""
            prefs[Keys.YUMMY_AVATAR_URL] = ""
        }
    }

    suspend fun setDubbingTypeFilter(type: DubbingType) {
        dataStore.edit { it[Keys.DUBBING_TYPE_FILTER] = type.storedKey }
    }

    suspend fun setDubbingQualityFilter(quality: DubbingQualityFilter) {
        dataStore.edit { it[Keys.DUBBING_QUALITY_FILTER] = quality.storedKey }
    }

    suspend fun setDubbingPlayerFilter(playerKey: String) {
        dataStore.edit {
            it[Keys.DUBBING_PLAYER_FILTER] = playerKey.trim().ifBlank { DubbingPickerLogic.PLAYER_AUTO }
        }
    }

    suspend fun resetDubbingFilters() {
        dataStore.edit { prefs ->
            prefs[Keys.DUBBING_TYPE_FILTER] = DubbingType.ALL.storedKey
            prefs[Keys.DUBBING_QUALITY_FILTER] = DubbingQualityFilter.ALL.storedKey
            prefs[Keys.DUBBING_PLAYER_FILTER] = DubbingPickerLogic.PLAYER_AUTO
        }
    }

    suspend fun addSearchHistory(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        dataStore.edit { prefs ->
            val current = AppSettings.parseSearchHistory(prefs[Keys.SEARCH_HISTORY_JSON].orEmpty())
            val updated = buildList {
                add(trimmed)
                current.forEach { existing ->
                    if (!existing.equals(trimmed, ignoreCase = true)) {
                        add(existing)
                    }
                }
            }.take(AppSettings.MAX_SEARCH_HISTORY)
            prefs[Keys.SEARCH_HISTORY_JSON] = AppSettings.serializeSearchHistory(updated)
        }
    }

    suspend fun clearSearchHistory() {
        dataStore.edit { prefs ->
            prefs[Keys.SEARCH_HISTORY_JSON] = ""
        }
    }
}
