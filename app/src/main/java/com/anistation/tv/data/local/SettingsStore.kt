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
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.player.AudioBoostPreset
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.player.SubtitleBgPreset
import com.anistation.tv.player.SubtitleSizePreset
import com.anistation.tv.player.VideoEnhanceMaxSource
import com.anistation.tv.player.VideoEnhanceMode
import com.anistation.tv.ui.screens.ScreensaverLogic
import com.anistation.tv.ui.screens.ScreensaverSourceMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "anistation_settings")

data class LocalProfile(
    val id: String,
    val name: String,
)

data class AppSettings(
    val enabledProviders: Set<String> = setOf("yummy", "anilibria", "shikimori"),
    val enabledStreamSources: Set<String> = DEFAULT_STREAM_SOURCES,
    val preferredQuality: Int = 2160,
    val autoSkipOpening: Boolean = false,
    val autoPlayNextEpisode: Boolean = true,
    val aspectRatioMode: Int = 0,
    val skipFillers: Boolean = false,
    val subtitleSizeSp: Int = SubtitleSizePreset.MEDIUM.sp,
    val subtitleBgOpacity: Int = SubtitleBgPreset.SEMI.opacityPercent,
    val audioBoostDb: Int = AudioBoostPreset.OFF.gainDb,
    val videoEnhanceMode: String = VideoEnhanceMode.OFF.storedKey,
    val videoEnhanceIntensity: Int = VideoEnhanceMode.DEFAULT_INTENSITY,
    val videoEnhanceMaxSource: String = VideoEnhanceMaxSource.UP_TO_720P.storedKey,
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
    val yummyAutoSyncEnabled: Boolean = true,
    val yummyLastSyncAtMs: Long = 0L,
    val yummyLastSyncSummary: String = "",
    val yummyLastSyncError: String = "",
    val yummySyncOwnerUserId: Long = 0L,
    val yummyListSchemaVersion: Int = 0,
    val dubbingTypeFilter: String = DubbingType.ALL.storedKey,
    val dubbingQualityFilter: String = DubbingQualityFilter.ALL.storedKey,
    val dubbingPlayerFilter: String = DubbingPickerLogic.PLAYER_AUTO,
    val dubbingChoiceStatsJson: String = "",
    val searchHistoryJson: String = "",
    val ongoingTrackerEnabled: Boolean = true,
    val ongoingTrackerIntervalHours: Int = DEFAULT_ONGOING_TRACKER_INTERVAL_HOURS,
    val screensaverTimeoutMinutes: Int = ScreensaverLogic.DEFAULT_TIMEOUT_MINUTES,
    val screensaverSourceMode: String = ScreensaverSourceMode.MIX.storedKey,
    val screensaverShowClock: Boolean = true,
) {
    val searchHistory: List<String>
        get() = parseSearchHistory(searchHistoryJson)

    val dubbingFilterState: DubbingFilterState
        get() = DubbingFilterState(
            type = DubbingType.fromStored(dubbingTypeFilter),
            quality = DubbingQualityFilter.fromStored(dubbingQualityFilter),
            // Hierarchy: dubbing picker always operates in Auto-player mode; manual server switching
            // lives at Level 2 inside Player Settings -> «Источник потока».
            playerKey = DubbingPickerLogic.PLAYER_AUTO,
        )

    val dubbingChoiceStatsByProfile: Map<String, Map<String, Int>>
        get() = parseDubbingChoiceStats(dubbingChoiceStatsJson)

    val dubbingChoiceCountsForActiveProfile: Map<String, Int>
        get() = dubbingChoiceStatsByProfile[activeProfileId].orEmpty()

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
        const val DEFAULT_ONGOING_TRACKER_INTERVAL_HOURS = 6
        val ALLOWED_ONGOING_TRACKER_INTERVALS = listOf(2, 4, 6, 12, 24)
        private val historyJson = Json { ignoreUnknownKeys = true }
        private val stringListSerializer = ListSerializer(String.serializer())

        fun sanitizeOngoingTrackerIntervalHours(hours: Int): Int =
            if (hours in ALLOWED_ONGOING_TRACKER_INTERVALS) hours else DEFAULT_ONGOING_TRACKER_INTERVAL_HOURS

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

        val DEFAULT_STREAM_SOURCES: Set<String> = setOf("aniboom", "sameband")

        fun parseDubbingChoiceStats(raw: String): Map<String, Map<String, Int>> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyMap()
            return runCatching {
                NetworkHelper.json.decodeFromString<Map<String, Map<String, Int>>>(trimmed)
                    .mapValues { (_, counts) ->
                        counts.filter { (k, v) -> k.isNotBlank() && v > 0 }
                    }
                    .filterValues { it.isNotEmpty() }
            }.getOrDefault(emptyMap())
        }

        fun serializeDubbingChoiceStats(stats: Map<String, Map<String, Int>>): String {
            val cleaned = stats
                .mapValues { (_, counts) ->
                    counts.entries
                        .filter { (k, v) -> k.isNotBlank() && v > 0 }
                        .sortedByDescending { it.value }
                        .take(60)
                        .associate { it.key to it.value.coerceAtMost(DubbingPickerLogic.MAX_EXPLICIT_CHOICES_PER_BUCKET) }
                }
                .filterValues { it.isNotEmpty() }
            if (cleaned.isEmpty()) return ""
            return runCatching { NetworkHelper.json.encodeToString(cleaned) }.getOrDefault("")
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
        val ENABLED_STREAM_SOURCES = stringSetPreferencesKey("enabled_stream_sources")
        val PREFERRED_QUALITY = intPreferencesKey("preferred_quality")
        val AUTO_SKIP_OPENING = booleanPreferencesKey("auto_skip_opening")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next")
        val ASPECT_RATIO_MODE = intPreferencesKey("aspect_ratio_mode")
        val SKIP_FILLERS = booleanPreferencesKey("skip_fillers")
        val SUBTITLE_SIZE_SP = intPreferencesKey("subtitle_size_sp")
        val SUBTITLE_BG_OPACITY = intPreferencesKey("subtitle_bg_opacity")
        val AUDIO_BOOST_DB = intPreferencesKey("audio_boost_db")
        val VIDEO_ENHANCE_MODE = stringPreferencesKey("video_enhance_mode")
        val VIDEO_ENHANCE_INTENSITY = intPreferencesKey("video_enhance_intensity")
        val VIDEO_ENHANCE_MAX_SOURCE = stringPreferencesKey("video_enhance_max_source")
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
        val YUMMY_AUTO_SYNC_ENABLED = booleanPreferencesKey("yummy_auto_sync_enabled")
        val YUMMY_LAST_SYNC_AT_MS = longPreferencesKey("yummy_last_sync_at_ms")
        val YUMMY_LAST_SYNC_SUMMARY = stringPreferencesKey("yummy_last_sync_summary")
        val YUMMY_LAST_SYNC_ERROR = stringPreferencesKey("yummy_last_sync_error")
        val YUMMY_SYNC_OWNER_USER_ID = longPreferencesKey("yummy_sync_owner_user_id")
        val YUMMY_LIST_SCHEMA_VERSION = intPreferencesKey("yummy_list_schema_version")
        val DUBBING_TYPE_FILTER = stringPreferencesKey("dubbing_type_filter")
        val DUBBING_QUALITY_FILTER = stringPreferencesKey("dubbing_quality_filter")
        val DUBBING_PLAYER_FILTER = stringPreferencesKey("dubbing_player_filter")
        val DUBBING_CHOICE_STATS_JSON = stringPreferencesKey("dubbing_choice_stats_json")
        val SEARCH_HISTORY_JSON = stringPreferencesKey("search_history_json")
        val ONGOING_TRACKER_ENABLED = booleanPreferencesKey("ongoing_tracker_enabled")
        val ONGOING_TRACKER_INTERVAL_HOURS = intPreferencesKey("ongoing_tracker_interval_hours")
        val SCREENSAVER_TIMEOUT_MINUTES = intPreferencesKey("screensaver_timeout_minutes")
        val SCREENSAVER_SOURCE_MODE = stringPreferencesKey("screensaver_source_mode")
        val SCREENSAVER_SHOW_CLOCK = booleanPreferencesKey("screensaver_show_clock")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data.map { prefs ->
        AppSettings(
            enabledProviders = prefs[Keys.ENABLED_PROVIDERS] ?: setOf("yummy", "anilibria", "shikimori"),
            enabledStreamSources = prefs[Keys.ENABLED_STREAM_SOURCES] ?: AppSettings.DEFAULT_STREAM_SOURCES,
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
            videoEnhanceMode = VideoEnhanceMode.fromStored(
                prefs[Keys.VIDEO_ENHANCE_MODE],
            ).storedKey,
            videoEnhanceIntensity = VideoEnhanceMode.sanitizeIntensity(
                prefs[Keys.VIDEO_ENHANCE_INTENSITY] ?: VideoEnhanceMode.DEFAULT_INTENSITY,
            ),
            videoEnhanceMaxSource = VideoEnhanceMaxSource.fromStored(
                prefs[Keys.VIDEO_ENHANCE_MAX_SOURCE],
            ).storedKey,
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
            yummyAutoSyncEnabled = prefs[Keys.YUMMY_AUTO_SYNC_ENABLED] ?: true,
            yummyLastSyncAtMs = prefs[Keys.YUMMY_LAST_SYNC_AT_MS] ?: 0L,
            yummyLastSyncSummary = prefs[Keys.YUMMY_LAST_SYNC_SUMMARY].orEmpty(),
            yummyLastSyncError = prefs[Keys.YUMMY_LAST_SYNC_ERROR].orEmpty(),
            yummySyncOwnerUserId = prefs[Keys.YUMMY_SYNC_OWNER_USER_ID] ?: 0L,
            yummyListSchemaVersion = prefs[Keys.YUMMY_LIST_SCHEMA_VERSION] ?: 0,
            dubbingTypeFilter = prefs[Keys.DUBBING_TYPE_FILTER]?.takeIf { it.isNotBlank() }
                ?: DubbingType.ALL.storedKey,
            dubbingQualityFilter = prefs[Keys.DUBBING_QUALITY_FILTER]?.takeIf { it.isNotBlank() }
                ?: DubbingQualityFilter.ALL.storedKey,
            dubbingPlayerFilter = prefs[Keys.DUBBING_PLAYER_FILTER]?.takeIf { it.isNotBlank() }
                ?: DubbingPickerLogic.PLAYER_AUTO,
            dubbingChoiceStatsJson = prefs[Keys.DUBBING_CHOICE_STATS_JSON].orEmpty(),
            searchHistoryJson = prefs[Keys.SEARCH_HISTORY_JSON].orEmpty(),
            ongoingTrackerEnabled = prefs[Keys.ONGOING_TRACKER_ENABLED] ?: true,
            ongoingTrackerIntervalHours = AppSettings.sanitizeOngoingTrackerIntervalHours(
                prefs[Keys.ONGOING_TRACKER_INTERVAL_HOURS] ?: AppSettings.DEFAULT_ONGOING_TRACKER_INTERVAL_HOURS,
            ),
            screensaverTimeoutMinutes = ScreensaverLogic.sanitizeTimeoutMinutes(
                prefs[Keys.SCREENSAVER_TIMEOUT_MINUTES] ?: ScreensaverLogic.DEFAULT_TIMEOUT_MINUTES,
            ),
            screensaverSourceMode = ScreensaverSourceMode.fromStored(
                prefs[Keys.SCREENSAVER_SOURCE_MODE],
            ).storedKey,
            screensaverShowClock = prefs[Keys.SCREENSAVER_SHOW_CLOCK] ?: true,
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

    suspend fun toggleStreamSource(sourceId: String, enabled: Boolean) {
        dataStore.edit { prefs ->
            val current = (prefs[Keys.ENABLED_STREAM_SOURCES] ?: AppSettings.DEFAULT_STREAM_SOURCES).toMutableSet()
            if (enabled) {
                current.add(sourceId)
            } else {
                current.remove(sourceId)
            }
            prefs[Keys.ENABLED_STREAM_SOURCES] = current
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

    suspend fun setVideoEnhanceMode(mode: VideoEnhanceMode) {
        dataStore.edit { it[Keys.VIDEO_ENHANCE_MODE] = mode.storedKey }
    }

    suspend fun setVideoEnhanceIntensity(intensityPercent: Int) {
        val sanitized = VideoEnhanceMode.sanitizeIntensity(intensityPercent)
        dataStore.edit { it[Keys.VIDEO_ENHANCE_INTENSITY] = sanitized }
    }

    suspend fun setVideoEnhanceMaxSource(maxSource: VideoEnhanceMaxSource) {
        dataStore.edit { it[Keys.VIDEO_ENHANCE_MAX_SOURCE] = maxSource.storedKey }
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
            prefs[Keys.YUMMY_LAST_SYNC_AT_MS] = 0L
            prefs[Keys.YUMMY_LAST_SYNC_SUMMARY] = ""
            prefs[Keys.YUMMY_LAST_SYNC_ERROR] = ""
            prefs[Keys.YUMMY_SYNC_OWNER_USER_ID] = 0L
        }
    }

    suspend fun setYummyAutoSyncEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.YUMMY_AUTO_SYNC_ENABLED] = enabled }
    }

    suspend fun saveYummySyncResult(
        syncedAtMs: Long,
        summary: String,
        ownerUserId: Long,
    ) {
        dataStore.edit { prefs ->
            prefs[Keys.YUMMY_LAST_SYNC_AT_MS] = syncedAtMs
            prefs[Keys.YUMMY_LAST_SYNC_SUMMARY] = summary
            prefs[Keys.YUMMY_LAST_SYNC_ERROR] = ""
            prefs[Keys.YUMMY_SYNC_OWNER_USER_ID] = ownerUserId
        }
    }

    suspend fun saveYummySyncError(error: String) {
        dataStore.edit { prefs ->
            prefs[Keys.YUMMY_LAST_SYNC_ERROR] = error.trim()
        }
    }

    suspend fun setYummyListSchemaVersion(version: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.YUMMY_LIST_SCHEMA_VERSION] = version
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

    suspend fun recordDubbingChoice(profileId: String, bucketKey: String) {
        val cleanProfile = profileId.trim().ifBlank { AppSettings.DEFAULT_PROFILE_ID }
        val cleanBucket = bucketKey.trim()
        if (cleanBucket.isEmpty()) return
        dataStore.edit { prefs ->
            val current = AppSettings.parseDubbingChoiceStats(prefs[Keys.DUBBING_CHOICE_STATS_JSON].orEmpty())
                .mapValues { it.value.toMutableMap() }
                .toMutableMap()
            val profileMap = current.getOrPut(cleanProfile) { mutableMapOf() }
            val nextCount = ((profileMap[cleanBucket] ?: 0) + 1)
                .coerceAtMost(DubbingPickerLogic.MAX_EXPLICIT_CHOICES_PER_BUCKET)
            profileMap[cleanBucket] = nextCount
            prefs[Keys.DUBBING_CHOICE_STATS_JSON] = AppSettings.serializeDubbingChoiceStats(current)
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

    suspend fun setOngoingTrackerEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ONGOING_TRACKER_ENABLED] = enabled }
    }

    suspend fun setOngoingTrackerIntervalHours(hours: Int) {
        val sanitized = AppSettings.sanitizeOngoingTrackerIntervalHours(hours)
        dataStore.edit { it[Keys.ONGOING_TRACKER_INTERVAL_HOURS] = sanitized }
    }

    suspend fun setScreensaverTimeoutMinutes(minutes: Int) {
        val sanitized = ScreensaverLogic.sanitizeTimeoutMinutes(minutes)
        dataStore.edit { it[Keys.SCREENSAVER_TIMEOUT_MINUTES] = sanitized }
    }

    suspend fun setScreensaverSourceMode(mode: ScreensaverSourceMode) {
        dataStore.edit { it[Keys.SCREENSAVER_SOURCE_MODE] = mode.storedKey }
    }

    suspend fun setScreensaverShowClock(show: Boolean) {
        dataStore.edit { it[Keys.SCREENSAVER_SHOW_CLOCK] = show }
    }

    /**
     * Atomically restores profiles and settings from a backup without touching secret YummyAnime session tokens.
     */
    suspend fun applyBackupPreferences(
        profiles: List<LocalProfile>,
        activeProfileId: String,
        enabledProviders: Set<String>?,
        enabledStreamSources: Set<String>? = null,
        preferredQuality: Int?,
        autoSkipOpening: Boolean?,
        autoPlayNextEpisode: Boolean?,
        aspectRatioMode: Int?,
        skipFillers: Boolean?,
        subtitleSizeSp: Int?,
        subtitleBgOpacity: Int?,
        audioBoostDb: Int?,
        videoEnhanceMode: String? = null,
        videoEnhanceIntensity: Int? = null,
        videoEnhanceMaxSource: String? = null,
        debugHudEnabled: Boolean?,
        autoCheckUpdates: Boolean?,
        ongoingTrackerEnabled: Boolean?,
        ongoingTrackerIntervalHours: Int?,
        screensaverTimeoutMinutes: Int? = null,
        screensaverSourceMode: String? = null,
        screensaverShowClock: Boolean? = null,
        dohProviderId: String?,
        dubbingTypeFilter: String?,
        dubbingQualityFilter: String?,
        dubbingPlayerFilter: String?,
        dubbingChoiceStats: Map<String, Map<String, Int>>? = null,
        searchHistory: List<String>,
        replaceAll: Boolean,
    ) {
        dataStore.edit { prefs ->
            val currentProfiles = AppSettings.parseProfiles(
                prefs[Keys.PROFILES_SERIALIZED]?.takeIf { it.isNotBlank() }
                    ?: AppSettings.DEFAULT_PROFILES_SERIALIZED,
            )
            val resolvedProfiles = if (replaceAll) {
                profiles.ifEmpty { listOf(LocalProfile(AppSettings.DEFAULT_PROFILE_ID, "Основной")) }
            } else {
                (currentProfiles + profiles).distinctBy { it.id }
            }
            val serializedProfiles = AppSettings.serializeProfiles(resolvedProfiles)
            val finalProfiles = AppSettings.parseProfiles(serializedProfiles)
            prefs[Keys.PROFILES_SERIALIZED] = serializedProfiles

            if (replaceAll) {
                val targetActive = activeProfileId.takeIf { id -> finalProfiles.any { it.id == id } }
                    ?: AppSettings.DEFAULT_PROFILE_ID
                prefs[Keys.ACTIVE_PROFILE_ID] = targetActive

                if (enabledProviders != null && enabledProviders.isNotEmpty()) {
                    prefs[Keys.ENABLED_PROVIDERS] = enabledProviders
                }
                if (enabledStreamSources != null) {
                    prefs[Keys.ENABLED_STREAM_SOURCES] = enabledStreamSources
                }
                if (preferredQuality != null) prefs[Keys.PREFERRED_QUALITY] = preferredQuality
                if (autoSkipOpening != null) prefs[Keys.AUTO_SKIP_OPENING] = autoSkipOpening
                if (autoPlayNextEpisode != null) prefs[Keys.AUTO_PLAY_NEXT] = autoPlayNextEpisode
                if (aspectRatioMode != null) prefs[Keys.ASPECT_RATIO_MODE] = aspectRatioMode
                if (skipFillers != null) prefs[Keys.SKIP_FILLERS] = skipFillers
                if (subtitleSizeSp != null) prefs[Keys.SUBTITLE_SIZE_SP] = subtitleSizeSp
                if (subtitleBgOpacity != null) prefs[Keys.SUBTITLE_BG_OPACITY] = subtitleBgOpacity
                if (audioBoostDb != null) {
                    prefs[Keys.AUDIO_BOOST_DB] = AudioBoostPreset.fromGainDb(audioBoostDb).gainDb
                }
                if (videoEnhanceMode != null) {
                    prefs[Keys.VIDEO_ENHANCE_MODE] = VideoEnhanceMode.fromStored(videoEnhanceMode).storedKey
                }
                if (videoEnhanceIntensity != null) {
                    prefs[Keys.VIDEO_ENHANCE_INTENSITY] = VideoEnhanceMode.sanitizeIntensity(videoEnhanceIntensity)
                }
                if (videoEnhanceMaxSource != null) {
                    prefs[Keys.VIDEO_ENHANCE_MAX_SOURCE] = VideoEnhanceMaxSource.fromStored(videoEnhanceMaxSource).storedKey
                }
                if (debugHudEnabled != null) prefs[Keys.DEBUG_HUD_ENABLED] = debugHudEnabled
                if (autoCheckUpdates != null) prefs[Keys.AUTO_CHECK_UPDATES] = autoCheckUpdates
                if (ongoingTrackerEnabled != null) prefs[Keys.ONGOING_TRACKER_ENABLED] = ongoingTrackerEnabled
                if (ongoingTrackerIntervalHours != null) {
                    prefs[Keys.ONGOING_TRACKER_INTERVAL_HOURS] =
                        AppSettings.sanitizeOngoingTrackerIntervalHours(ongoingTrackerIntervalHours)
                }
                if (screensaverTimeoutMinutes != null) {
                    prefs[Keys.SCREENSAVER_TIMEOUT_MINUTES] =
                        ScreensaverLogic.sanitizeTimeoutMinutes(screensaverTimeoutMinutes)
                }
                if (screensaverSourceMode != null) {
                    prefs[Keys.SCREENSAVER_SOURCE_MODE] =
                        ScreensaverSourceMode.fromStored(screensaverSourceMode).storedKey
                }
                if (screensaverShowClock != null) {
                    prefs[Keys.SCREENSAVER_SHOW_CLOCK] = screensaverShowClock
                }
                if (dohProviderId != null) {
                    prefs[Keys.DOH_PROVIDER_ID] = dohProviderId.trim().ifEmpty { "off" }
                }
                if (dubbingTypeFilter != null) prefs[Keys.DUBBING_TYPE_FILTER] = dubbingTypeFilter
                if (dubbingQualityFilter != null) prefs[Keys.DUBBING_QUALITY_FILTER] = dubbingQualityFilter
                if (dubbingPlayerFilter != null) prefs[Keys.DUBBING_PLAYER_FILTER] = dubbingPlayerFilter
                if (dubbingChoiceStats != null) {
                    prefs[Keys.DUBBING_CHOICE_STATS_JSON] = AppSettings.serializeDubbingChoiceStats(dubbingChoiceStats)
                }
                prefs[Keys.SEARCH_HISTORY_JSON] = AppSettings.serializeSearchHistory(
                    searchHistory.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
                )
            } else {
                val currentActive = prefs[Keys.ACTIVE_PROFILE_ID]?.takeIf { it.isNotBlank() }
                    ?: AppSettings.DEFAULT_PROFILE_ID
                if (finalProfiles.none { it.id == currentActive }) {
                    prefs[Keys.ACTIVE_PROFILE_ID] = AppSettings.DEFAULT_PROFILE_ID
                }
                if (!enabledProviders.isNullOrEmpty()) {
                    val currentEnabled = prefs[Keys.ENABLED_PROVIDERS] ?: setOf("yummy", "anilibria", "shikimori")
                    prefs[Keys.ENABLED_PROVIDERS] = currentEnabled + enabledProviders
                }
                if (enabledStreamSources != null) {
                    val currentStreams = prefs[Keys.ENABLED_STREAM_SOURCES] ?: AppSettings.DEFAULT_STREAM_SOURCES
                    prefs[Keys.ENABLED_STREAM_SOURCES] = currentStreams + enabledStreamSources
                }
                if (!dubbingChoiceStats.isNullOrEmpty()) {
                    val currentStats = AppSettings.parseDubbingChoiceStats(prefs[Keys.DUBBING_CHOICE_STATS_JSON].orEmpty())
                        .mapValues { it.value.toMutableMap() }
                        .toMutableMap()
                    for ((profId, bucketCounts) in dubbingChoiceStats) {
                        val targetMap = currentStats.getOrPut(profId) { mutableMapOf() }
                        for ((bucket, count) in bucketCounts) {
                            targetMap[bucket] = maxOf(targetMap[bucket] ?: 0, count)
                        }
                    }
                    prefs[Keys.DUBBING_CHOICE_STATS_JSON] = AppSettings.serializeDubbingChoiceStats(currentStats)
                }
                val currentHistory = AppSettings.parseSearchHistory(prefs[Keys.SEARCH_HISTORY_JSON].orEmpty())
                val mergedHistory = buildList {
                    currentHistory.forEach { add(it) }
                    searchHistory.map { it.trim() }.filter { it.isNotEmpty() }.forEach { item ->
                        if (none { it.equals(item, ignoreCase = true) }) add(item)
                    }
                }.take(AppSettings.MAX_SEARCH_HISTORY)
                prefs[Keys.SEARCH_HISTORY_JSON] = AppSettings.serializeSearchHistory(mergedHistory)
            }
        }
    }
}
