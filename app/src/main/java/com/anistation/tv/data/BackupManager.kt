package com.anistation.tv.data

import androidx.room.withTransaction
import com.anistation.tv.data.local.AnimeDubbingPreferenceEntity
import com.anistation.tv.data.local.AnimeIdentityLinkEntity
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.local.LocalProfile
import com.anistation.tv.data.local.RecommendationFeedbackEntity
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.DohProvider
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.player.AudioBoostPreset
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.player.SubtitleBgPreset
import com.anistation.tv.player.SubtitleSizePreset
import com.anistation.tv.player.VideoEnhanceMaxSource
import com.anistation.tv.player.VideoEnhanceMode
import com.anistation.tv.ui.screens.ScreensaverLogic
import com.anistation.tv.ui.screens.ScreensaverSourceMode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val CURRENT_BACKUP_SCHEMA_VERSION = 1

enum class BackupImportMode(val wireValue: String, val labelRu: String) {
    MERGE("merge", "Объединить"),
    REPLACE("replace", "Заменить полностью"),
    ;

    companion object {
        fun fromWire(raw: String?): BackupImportMode? = when (raw?.trim()?.lowercase()) {
            null, "", "merge" -> MERGE
            "replace" -> REPLACE
            else -> null
        }
    }
}

@Serializable
data class BackupProfile(
    val id: String,
    val name: String,
)

@Serializable
data class BackupSettings(
    val enabledProviders: List<String> = listOf("yummy", "anilibria", "shikimori"),
    val enabledStreamSources: List<String>? = null,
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
    val ongoingTrackerEnabled: Boolean = true,
    val ongoingTrackerIntervalHours: Int = AppSettings.DEFAULT_ONGOING_TRACKER_INTERVAL_HOURS,
    val screensaverTimeoutMinutes: Int = ScreensaverLogic.DEFAULT_TIMEOUT_MINUTES,
    val screensaverSourceMode: String = ScreensaverSourceMode.MIX.storedKey,
    val screensaverShowClock: Boolean = true,
    val dohProviderId: String = "off",
    val dubbingTypeFilter: String = DubbingType.ALL.storedKey,
    val dubbingQualityFilter: String = DubbingQualityFilter.ALL.storedKey,
    val dubbingPlayerFilter: String = DubbingPickerLogic.PLAYER_AUTO,
    val dubbingChoiceStats: Map<String, Map<String, Int>>? = null,
    val searchHistory: List<String> = emptyList(),
)

@Serializable
data class BackupWatchState(
    val compositeKey: String,
    val providerId: String,
    val animeId: String,
    val title: String,
    val posterUrl: String = "",
    val lastEpisodeId: String = "",
    val lastEpisodeNumber: String = "",
    val lastEpisodeSort: Double = 0.0,
    val lastTranslationName: String = "",
    val lastPlayerName: String = "",
    val lastRemoteVideoId: Long? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isCompleted: Boolean = false,
    val updatedAtMs: Long = 0L,
    val knownEpisodesCount: Int = 0,
    val newEpisodesCount: Int = 0,
    val profileId: String = AppSettings.DEFAULT_PROFILE_ID,
    val isSeriesCompleted: Boolean = false,
    val isDismissedFromContinueWatching: Boolean = false,
)

@Serializable
data class BackupEpisodeProgress(
    val compositeKey: String,
    val episodeNumber: String,
    val episodeSort: Double = 0.0,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isWatched: Boolean = false,
    val updatedAtMs: Long = 0L,
    val profileId: String = AppSettings.DEFAULT_PROFILE_ID,
)

@Serializable
data class BackupLibraryEntry(
    val compositeKey: String,
    val providerId: String,
    val animeId: String,
    val title: String,
    val posterUrl: String = "",
    val year: Int? = null,
    val rating: Double? = null,
    val listType: String,
    val isFavorite: Boolean = false,
    val updatedAtMs: Long = 0L,
    val profileId: String = AppSettings.DEFAULT_PROFILE_ID,
)

@Serializable
data class BackupDubbingPreference(
    val compositeKey: String,
    val providerId: String,
    val animeId: String,
    val groupId: String,
    val translationName: String,
    val playerName: String,
    val updatedAtMs: Long = 0L,
    val profileId: String = AppSettings.DEFAULT_PROFILE_ID,
)

@Serializable
data class BackupIdentityLink(
    val providerId: String,
    val animeId: String,
    val canonicalId: String,
    val shikimoriId: Int? = null,
    val anilibriaAlias: String? = null,
    val normalizedTitle: String = "",
    val year: Int? = null,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class BackupRecommendationFeedback(
    val profileId: String = AppSettings.DEFAULT_PROFILE_ID,
    val canonicalId: String,
    val action: String,
    val title: String = "",
    val updatedAtMs: Long = 0L,
)

/**
 * Versioned portable backup payload (#49).
 * Secret yummyani.me credentials (yummyAppToken, yummyUserToken, userId/nickname/avatar) are strictly excluded.
 */
@Serializable
data class AniStationBackup(
    val schemaVersion: Int = CURRENT_BACKUP_SCHEMA_VERSION,
    val appVersion: String = "",
    val exportedAtMs: Long = 0L,
    val activeProfileId: String = AppSettings.DEFAULT_PROFILE_ID,
    val profiles: List<BackupProfile> = emptyList(),
    val settings: BackupSettings = BackupSettings(),
    val watchStates: List<BackupWatchState> = emptyList(),
    val episodeProgress: List<BackupEpisodeProgress> = emptyList(),
    val libraryEntries: List<BackupLibraryEntry> = emptyList(),
    val dubbingPreferences: List<BackupDubbingPreference> = emptyList(),
    val identityLinks: List<BackupIdentityLink> = emptyList(),
    val recommendationFeedback: List<BackupRecommendationFeedback> = emptyList(),
)

@Serializable
data class BackupPreview(
    val schemaVersion: Int,
    val appVersion: String,
    val exportedAtMs: Long,
    val profilesCount: Int,
    val watchStatesCount: Int,
    val libraryCount: Int,
    val episodeProgressCount: Int,
    val dubbingPreferencesCount: Int,
    val activeProfileName: String,
)

@Serializable
data class BackupImportSummary(
    val mode: String,
    val profilesCount: Int,
    val watchStatesCount: Int,
    val libraryCount: Int,
    val episodeProgressCount: Int,
    val dubbingPreferencesCount: Int,
)

class BackupManager(
    private val db: AppDatabase,
    private val settingsStore: SettingsStore,
    private val onDohChanged: (DohProvider) -> Unit = { NetworkHelper.configureDoh(it) },
) {
    private val backupJson = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    suspend fun exportBackup(
        appVersion: String,
        nowMs: Long = System.currentTimeMillis(),
    ): AniStationBackup {
        val settings = settingsStore.current()
        val watchStates = db.watchHistoryDao().getAllWatchStates()
        val episodeProgress = db.watchHistoryDao().getAllEpisodeProgress()
        val libraryEntries = db.libraryDao().getAllEntries()
        val dubbingPreferences = db.watchHistoryDao().getAllDubbingPreferences()
        val identityLinks = db.animeIdentityDao().getAllLinks()
        val recommendationFeedback = db.recommendationDao().getAllFeedback()

        return AniStationBackup(
            schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
            appVersion = appVersion,
            exportedAtMs = nowMs,
            activeProfileId = settings.activeProfileId,
            profiles = settings.profiles.map { BackupProfile(id = it.id, name = it.name) },
            settings = BackupSettings(
                enabledProviders = settings.enabledProviders.sorted(),
                enabledStreamSources = settings.enabledStreamSources.sorted(),
                preferredQuality = settings.preferredQuality,
                autoSkipOpening = settings.autoSkipOpening,
                autoPlayNextEpisode = settings.autoPlayNextEpisode,
                aspectRatioMode = settings.aspectRatioMode,
                skipFillers = settings.skipFillers,
                subtitleSizeSp = settings.subtitleSizeSp,
                subtitleBgOpacity = settings.subtitleBgOpacity,
                audioBoostDb = settings.audioBoostDb,
                videoEnhanceMode = settings.videoEnhanceMode,
                videoEnhanceIntensity = settings.videoEnhanceIntensity,
                videoEnhanceMaxSource = settings.videoEnhanceMaxSource,
                debugHudEnabled = settings.debugHudEnabled,
                autoCheckUpdates = settings.autoCheckUpdates,
                ongoingTrackerEnabled = settings.ongoingTrackerEnabled,
                ongoingTrackerIntervalHours = settings.ongoingTrackerIntervalHours,
                screensaverTimeoutMinutes = settings.screensaverTimeoutMinutes,
                screensaverSourceMode = settings.screensaverSourceMode,
                screensaverShowClock = settings.screensaverShowClock,
                dohProviderId = settings.dohProviderId,
                dubbingTypeFilter = settings.dubbingTypeFilter,
                dubbingQualityFilter = settings.dubbingQualityFilter,
                dubbingPlayerFilter = settings.dubbingPlayerFilter,
                dubbingChoiceStats = settings.dubbingChoiceStatsByProfile.takeIf { it.isNotEmpty() },
                searchHistory = settings.searchHistory,
            ),
            watchStates = watchStates.map { it.toBackup() },
            episodeProgress = episodeProgress.map { it.toBackup() },
            libraryEntries = libraryEntries.map { it.toBackup() },
            dubbingPreferences = dubbingPreferences.map { it.toBackup() },
            identityLinks = identityLinks.map { it.toBackup() },
            recommendationFeedback = recommendationFeedback.map { it.toBackup() },
        )
    }

    suspend fun exportJson(
        appVersion: String,
        nowMs: Long = System.currentTimeMillis(),
    ): String = backupJson.encodeToString(exportBackup(appVersion = appVersion, nowMs = nowMs))

    fun parseAndValidate(rawJson: String): Result<AniStationBackup> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("Файл резервной копии пуст"))
        }

        val rootObj = runCatching {
            backupJson.parseToJsonElement(trimmed) as? JsonObject
        }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("Некорректный JSON-файл резервной копии"))

        val schemaVersion = runCatching {
            rootObj["schemaVersion"]?.jsonPrimitive?.intOrNull
        }.getOrNull()
            ?: return Result.failure(IllegalArgumentException("В файле отсутствует корректная версия схемы (schemaVersion)"))

        if (schemaVersion <= 0) {
            return Result.failure(IllegalArgumentException("Недопустимая версия схемы бэкапа: $schemaVersion"))
        }
        if (schemaVersion > CURRENT_BACKUP_SCHEMA_VERSION) {
            return Result.failure(
                IllegalArgumentException(
                    "Версия схемы бэкапа (v$schemaVersion) новее поддерживаемой (v$CURRENT_BACKUP_SCHEMA_VERSION). Обновите AniStation TV.",
                ),
            )
        }

        val parsed = runCatching {
            backupJson.decodeFromString<AniStationBackup>(trimmed)
        }.getOrElse { err ->
            return Result.failure(
                IllegalArgumentException("Ошибка структуры резервной копии: ${err.message ?: "повреждённый JSON"}"),
            )
        }

        return Result.success(parsed)
    }

    fun preview(rawJson: String): Result<BackupPreview> = parseAndValidate(rawJson).map { backup ->
        val sanitizedProfiles = sanitizeProfiles(backup.profiles)
        val activeName = sanitizedProfiles.firstOrNull { it.id == backup.activeProfileId }?.name
            ?: sanitizedProfiles.first().name
        BackupPreview(
            schemaVersion = backup.schemaVersion,
            appVersion = backup.appVersion.ifBlank { "неизвестно" },
            exportedAtMs = backup.exportedAtMs,
            profilesCount = sanitizedProfiles.size,
            watchStatesCount = backup.watchStates.count { it.isValid() },
            libraryCount = backup.libraryEntries.count { it.isValid() },
            episodeProgressCount = backup.episodeProgress.count { it.isValid() },
            dubbingPreferencesCount = backup.dubbingPreferences.count { it.isValid() },
            activeProfileName = activeName,
        )
    }

    suspend fun importJson(
        rawJson: String,
        mode: BackupImportMode = BackupImportMode.MERGE,
    ): Result<BackupImportSummary> {
        val backup = parseAndValidate(rawJson).getOrElse { return Result.failure(it) }
        return runCatching {
            val sanitizedProfiles = sanitizeProfiles(backup.profiles)
            val importedWatchStates = backup.watchStates.filter { it.isValid() }.map { it.toEntity() }
            val importedEpisodes = backup.episodeProgress.filter { it.isValid() }.map { it.toEntity() }
            val importedLibrary = backup.libraryEntries.filter { it.isValid() }.map { it.toEntity() }
            val importedDubbings = backup.dubbingPreferences.filter { it.isValid() }.map { it.toEntity() }
            val importedIdentityLinks = backup.identityLinks.filter { it.isValid() }.map { it.toEntity() }
            val importedRecFeedback = backup.recommendationFeedback.filter { it.isValid() }.map { it.toEntity() }

            db.withTransaction {
                val watchDao = db.watchHistoryDao()
                val libraryDao = db.libraryDao()
                val identityDao = db.animeIdentityDao()
                val recDao = db.recommendationDao()

                when (mode) {
                    BackupImportMode.REPLACE -> {
                        watchDao.deleteAllWatchStates()
                        watchDao.deleteAllEpisodeProgress()
                        watchDao.deleteAllDubbingPreferences()
                        libraryDao.deleteAllEntries()
                        identityDao.deleteAll()
                        recDao.deleteAllCache()
                        recDao.deleteAllFeedback()

                        if (importedWatchStates.isNotEmpty()) watchDao.upsertWatchStates(importedWatchStates)
                        if (importedEpisodes.isNotEmpty()) watchDao.upsertEpisodeProgressList(importedEpisodes)
                        if (importedDubbings.isNotEmpty()) watchDao.upsertDubbingPreferences(importedDubbings)
                        if (importedLibrary.isNotEmpty()) libraryDao.upsertAll(importedLibrary)
                        if (importedIdentityLinks.isNotEmpty()) identityDao.upsertAll(importedIdentityLinks)
                        if (importedRecFeedback.isNotEmpty()) recDao.upsertFeedbackAll(importedRecFeedback)
                    }

                    BackupImportMode.MERGE -> {
                        val existingWatchByKey = watchDao.getAllWatchStates().associateBy { it.compositeKey }
                        val watchToUpsert = importedWatchStates.mapNotNull { imported ->
                            val local = existingWatchByKey[imported.compositeKey]
                            when {
                                local == null -> imported
                                imported.updatedAtMs > local.updatedAtMs -> imported
                                else -> null
                            }
                        }
                        if (watchToUpsert.isNotEmpty()) {
                            watchDao.upsertWatchStates(watchToUpsert)
                        }

                        val existingEpByKey = watchDao.getAllEpisodeProgress()
                            .associateBy { it.compositeKey to it.episodeNumber }
                        val epToUpsert = importedEpisodes.mapNotNull { imported ->
                            val local = existingEpByKey[imported.compositeKey to imported.episodeNumber]
                            if (local == null) {
                                imported
                            } else {
                                val mergedWatched = local.isWatched || imported.isWatched
                                val fresher = if (imported.updatedAtMs > local.updatedAtMs) imported else local
                                val merged = fresher.copy(isWatched = mergedWatched)
                                if (merged != local) merged else null
                            }
                        }
                        if (epToUpsert.isNotEmpty()) {
                            watchDao.upsertEpisodeProgressList(epToUpsert)
                        }

                        val existingLibByKey = libraryDao.getAllEntries().associateBy { it.compositeKey }
                        val libToUpsert = importedLibrary.mapNotNull { imported ->
                            val local = existingLibByKey[imported.compositeKey]
                            when {
                                local == null -> imported
                                imported.updatedAtMs > local.updatedAtMs -> imported
                                else -> null
                            }
                        }
                        if (libToUpsert.isNotEmpty()) {
                            libraryDao.upsertAll(libToUpsert)
                        }

                        val existingDubByKey = watchDao.getAllDubbingPreferences().associateBy { it.compositeKey }
                        val dubToUpsert = importedDubbings.mapNotNull { imported ->
                            val local = existingDubByKey[imported.compositeKey]
                            when {
                                local == null -> imported
                                imported.updatedAtMs > local.updatedAtMs -> imported
                                else -> null
                            }
                        }
                        if (dubToUpsert.isNotEmpty()) {
                            watchDao.upsertDubbingPreferences(dubToUpsert)
                        }

                        if (importedIdentityLinks.isNotEmpty()) {
                            val existingLinksByKey = identityDao.getAllLinks()
                                .associateBy { it.providerId to it.animeId }
                            val linksToUpsert = importedIdentityLinks.mapNotNull { imported ->
                                val local = existingLinksByKey[imported.providerId to imported.animeId]
                                if (local == null) {
                                    imported
                                } else {
                                    val bestCanonical = AnimeIdentityLogic.preferredCanonicalId(
                                        local.canonicalId,
                                        imported.canonicalId,
                                    )
                                    val merged = local.copy(
                                        canonicalId = bestCanonical,
                                        shikimoriId = local.shikimoriId ?: imported.shikimoriId,
                                        anilibriaAlias = local.anilibriaAlias ?: imported.anilibriaAlias,
                                        normalizedTitle = local.normalizedTitle.ifBlank { imported.normalizedTitle },
                                        year = local.year ?: imported.year,
                                        updatedAtMs = maxOf(local.updatedAtMs, imported.updatedAtMs),
                                    )
                                    if (merged != local) merged else null
                                }
                            }
                            if (linksToUpsert.isNotEmpty()) {
                                identityDao.upsertAll(linksToUpsert)
                            }
                        }

                        if (importedRecFeedback.isNotEmpty()) {
                            val existingFbByKey = recDao.getAllFeedback()
                                .associateBy { it.profileId to it.canonicalId }
                            val fbToUpsert = importedRecFeedback.mapNotNull { imported ->
                                val local = existingFbByKey[imported.profileId to imported.canonicalId]
                                when {
                                    local == null -> imported
                                    imported.updatedAtMs > local.updatedAtMs -> imported
                                    else -> null
                                }
                            }
                            if (fbToUpsert.isNotEmpty()) {
                                recDao.upsertFeedbackAll(fbToUpsert)
                            }
                        }
                    }
                }
            }

            settingsStore.applyBackupPreferences(
                profiles = sanitizedProfiles,
                activeProfileId = backup.activeProfileId,
                enabledProviders = backup.settings.enabledProviders.map { it.trim() }.filter { it.isNotEmpty() }.toSet(),
                enabledStreamSources = backup.settings.enabledStreamSources
                    ?.map { it.trim() }
                    ?.filter { it.isNotEmpty() }
                    ?.toSet(),
                preferredQuality = backup.settings.preferredQuality,
                autoSkipOpening = backup.settings.autoSkipOpening,
                autoPlayNextEpisode = backup.settings.autoPlayNextEpisode,
                aspectRatioMode = backup.settings.aspectRatioMode,
                skipFillers = backup.settings.skipFillers,
                subtitleSizeSp = backup.settings.subtitleSizeSp,
                subtitleBgOpacity = backup.settings.subtitleBgOpacity,
                audioBoostDb = backup.settings.audioBoostDb,
                videoEnhanceMode = backup.settings.videoEnhanceMode,
                videoEnhanceIntensity = backup.settings.videoEnhanceIntensity,
                videoEnhanceMaxSource = backup.settings.videoEnhanceMaxSource,
                debugHudEnabled = backup.settings.debugHudEnabled,
                autoCheckUpdates = backup.settings.autoCheckUpdates,
                ongoingTrackerEnabled = backup.settings.ongoingTrackerEnabled,
                ongoingTrackerIntervalHours = backup.settings.ongoingTrackerIntervalHours,
                screensaverTimeoutMinutes = backup.settings.screensaverTimeoutMinutes,
                screensaverSourceMode = backup.settings.screensaverSourceMode,
                screensaverShowClock = backup.settings.screensaverShowClock,
                dohProviderId = backup.settings.dohProviderId,
                dubbingTypeFilter = backup.settings.dubbingTypeFilter,
                dubbingQualityFilter = backup.settings.dubbingQualityFilter,
                dubbingPlayerFilter = backup.settings.dubbingPlayerFilter,
                dubbingChoiceStats = backup.settings.dubbingChoiceStats,
                searchHistory = backup.settings.searchHistory,
                replaceAll = mode == BackupImportMode.REPLACE,
            )

            if (mode == BackupImportMode.REPLACE) {
                onDohChanged(DohProvider.fromId(backup.settings.dohProviderId))
            }

            val updatedSettings = settingsStore.current()
            val finalWatchCount = db.watchHistoryDao().getAllWatchStates().size
            val finalLibCount = db.libraryDao().getAllEntries().size
            val finalEpCount = db.watchHistoryDao().getAllEpisodeProgress().size
            val finalDubCount = db.watchHistoryDao().getAllDubbingPreferences().size

            BackupImportSummary(
                mode = mode.wireValue,
                profilesCount = updatedSettings.profiles.size,
                watchStatesCount = finalWatchCount,
                libraryCount = finalLibCount,
                episodeProgressCount = finalEpCount,
                dubbingPreferencesCount = finalDubCount,
            )
        }
    }

    companion object {
        fun buildBackupFileName(nowMs: Long = System.currentTimeMillis()): String {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMs))
            return "anistation-backup-$dateStr.json"
        }

        private fun sanitizeProfiles(profiles: List<BackupProfile>): List<LocalProfile> {
            val clean = profiles.mapNotNull { p ->
                val id = p.id.replace("|", "").replace(":", "").trim()
                val name = p.name.replace("|", " ").replace(":", " ").trim()
                if (id.isEmpty() || name.isEmpty()) null else LocalProfile(id = id, name = name)
            }.distinctBy { it.id }

            return if (clean.any { it.id == AppSettings.DEFAULT_PROFILE_ID }) {
                clean
            } else {
                listOf(LocalProfile(AppSettings.DEFAULT_PROFILE_ID, "Основной")) + clean
            }
        }
    }
}

private fun BackupWatchState.isValid(): Boolean =
    compositeKey.isNotBlank() && providerId.isNotBlank() && animeId.isNotBlank() && title.isNotBlank()

private fun BackupEpisodeProgress.isValid(): Boolean =
    compositeKey.isNotBlank() && episodeNumber.isNotBlank()

private fun BackupLibraryEntry.isValid(): Boolean =
    compositeKey.isNotBlank() && providerId.isNotBlank() && animeId.isNotBlank() && title.isNotBlank()

private fun BackupDubbingPreference.isValid(): Boolean =
    compositeKey.isNotBlank() && providerId.isNotBlank() && animeId.isNotBlank()

private fun BackupIdentityLink.isValid(): Boolean =
    providerId.isNotBlank() && animeId.isNotBlank() && canonicalId.isNotBlank()

private fun BackupRecommendationFeedback.isValid(): Boolean =
    canonicalId.isNotBlank() && action.isNotBlank()

private fun AnimeWatchStateEntity.toBackup() = BackupWatchState(
    compositeKey = compositeKey,
    providerId = providerId,
    animeId = animeId,
    title = title,
    posterUrl = posterUrl,
    lastEpisodeId = lastEpisodeId,
    lastEpisodeNumber = lastEpisodeNumber,
    lastEpisodeSort = lastEpisodeSort,
    lastTranslationName = lastTranslationName,
    lastPlayerName = lastPlayerName,
    lastRemoteVideoId = lastRemoteVideoId,
    positionMs = positionMs,
    durationMs = durationMs,
    isCompleted = isCompleted,
    updatedAtMs = updatedAtMs,
    knownEpisodesCount = knownEpisodesCount,
    newEpisodesCount = newEpisodesCount,
    profileId = profileId,
    isSeriesCompleted = isSeriesCompleted,
    isDismissedFromContinueWatching = isDismissedFromContinueWatching,
)

private fun BackupWatchState.toEntity() = AnimeWatchStateEntity(
    compositeKey = compositeKey.trim(),
    providerId = providerId.trim(),
    animeId = animeId.trim(),
    title = title,
    posterUrl = posterUrl,
    lastEpisodeId = lastEpisodeId,
    lastEpisodeNumber = lastEpisodeNumber,
    lastEpisodeSort = lastEpisodeSort,
    lastTranslationName = lastTranslationName,
    lastPlayerName = lastPlayerName,
    lastRemoteVideoId = lastRemoteVideoId,
    positionMs = positionMs,
    durationMs = durationMs,
    isCompleted = isCompleted,
    updatedAtMs = updatedAtMs,
    knownEpisodesCount = knownEpisodesCount,
    newEpisodesCount = newEpisodesCount,
    profileId = profileId.trim().ifBlank { AppSettings.DEFAULT_PROFILE_ID },
    isSeriesCompleted = isSeriesCompleted,
    isDismissedFromContinueWatching = isDismissedFromContinueWatching,
)

private fun EpisodeProgressEntity.toBackup() = BackupEpisodeProgress(
    compositeKey = compositeKey,
    episodeNumber = episodeNumber,
    episodeSort = episodeSort,
    positionMs = positionMs,
    durationMs = durationMs,
    isWatched = isWatched,
    updatedAtMs = updatedAtMs,
    profileId = profileId,
)

private fun BackupEpisodeProgress.toEntity() = EpisodeProgressEntity(
    compositeKey = compositeKey.trim(),
    episodeNumber = episodeNumber.trim(),
    episodeSort = episodeSort,
    positionMs = positionMs,
    durationMs = durationMs,
    isWatched = isWatched,
    updatedAtMs = updatedAtMs,
    profileId = profileId.trim().ifBlank { AppSettings.DEFAULT_PROFILE_ID },
)

private fun LibraryAnimeEntity.toBackup() = BackupLibraryEntry(
    compositeKey = compositeKey,
    providerId = providerId,
    animeId = animeId,
    title = title,
    posterUrl = posterUrl,
    year = year,
    rating = rating,
    listType = listType,
    isFavorite = isFavorite,
    updatedAtMs = updatedAtMs,
    profileId = profileId,
)

private fun BackupLibraryEntry.toEntity() = LibraryAnimeEntity(
    compositeKey = compositeKey.trim(),
    providerId = providerId.trim(),
    animeId = animeId.trim(),
    title = title,
    posterUrl = posterUrl,
    year = year,
    rating = rating,
    listType = listType,
    isFavorite = isFavorite,
    updatedAtMs = updatedAtMs,
    profileId = profileId.trim().ifBlank { AppSettings.DEFAULT_PROFILE_ID },
)

private fun AnimeDubbingPreferenceEntity.toBackup() = BackupDubbingPreference(
    compositeKey = compositeKey,
    providerId = providerId,
    animeId = animeId,
    groupId = groupId,
    translationName = translationName,
    playerName = playerName,
    updatedAtMs = updatedAtMs,
    profileId = profileId,
)

private fun BackupDubbingPreference.toEntity() = AnimeDubbingPreferenceEntity(
    compositeKey = compositeKey.trim(),
    providerId = providerId.trim(),
    animeId = animeId.trim(),
    groupId = groupId,
    translationName = translationName,
    playerName = playerName,
    updatedAtMs = updatedAtMs,
    profileId = profileId.trim().ifBlank { AppSettings.DEFAULT_PROFILE_ID },
)

private fun AnimeIdentityLinkEntity.toBackup() = BackupIdentityLink(
    providerId = providerId,
    animeId = animeId,
    canonicalId = canonicalId,
    shikimoriId = shikimoriId,
    anilibriaAlias = anilibriaAlias,
    normalizedTitle = normalizedTitle,
    year = year,
    updatedAtMs = updatedAtMs,
)

private fun BackupIdentityLink.toEntity() = AnimeIdentityLinkEntity(
    providerId = providerId.trim(),
    animeId = animeId.trim(),
    canonicalId = canonicalId.trim(),
    shikimoriId = shikimoriId?.takeIf { it > 0 },
    anilibriaAlias = AnimeIdentityLogic.normalizeAlias(anilibriaAlias),
    normalizedTitle = normalizedTitle.trim(),
    year = year,
    updatedAtMs = updatedAtMs,
)

private fun RecommendationFeedbackEntity.toBackup() = BackupRecommendationFeedback(
    profileId = profileId,
    canonicalId = canonicalId,
    action = action,
    title = title,
    updatedAtMs = updatedAtMs,
)

private fun BackupRecommendationFeedback.toEntity() = RecommendationFeedbackEntity(
    profileId = profileId.trim().ifBlank { AppSettings.DEFAULT_PROFILE_ID },
    canonicalId = canonicalId.trim(),
    action = action.trim(),
    title = title,
    updatedAtMs = updatedAtMs,
)
