package com.anistation.tv.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchHistoryDao {
    @Query(
        """
        SELECT aws.* FROM anime_watch_state aws
        LEFT JOIN library_anime lib ON aws.compositeKey = lib.compositeKey
        WHERE aws.profileId = :profileId
          AND aws.isSeriesCompleted = 0
          AND aws.isDismissedFromContinueWatching = 0
          AND (lib.listType IS NULL OR lib.listType != 'DROPPED')
        ORDER BY aws.updatedAtMs DESC
        LIMIT :limit
        """,
    )
    fun observeContinueWatching(limit: Int = 30, profileId: String = "default"): Flow<List<AnimeWatchStateEntity>>

    @Query("SELECT * FROM anime_watch_state WHERE profileId = :profileId ORDER BY updatedAtMs DESC LIMIT :limit")
    fun observeWatchHistory(limit: Int = 60, profileId: String = "default"): Flow<List<AnimeWatchStateEntity>>

    @Query("SELECT * FROM anime_watch_state WHERE profileId = :profileId ORDER BY updatedAtMs DESC")
    fun observeAllWatchStates(profileId: String = "default"): Flow<List<AnimeWatchStateEntity>>

    @Query("SELECT * FROM anime_watch_state WHERE profileId = :profileId ORDER BY updatedAtMs DESC")
    suspend fun getAllWatchStatesForProfile(profileId: String = "default"): List<AnimeWatchStateEntity>

    @Query("SELECT * FROM anime_watch_state ORDER BY updatedAtMs DESC")
    suspend fun getAllWatchStates(): List<AnimeWatchStateEntity>

    @Query(
        """
        SELECT aws.* FROM anime_watch_state aws
        LEFT JOIN library_anime lib ON aws.compositeKey = lib.compositeKey
        WHERE aws.profileId = :profileId
          AND aws.isDismissedFromContinueWatching = 0
          AND (lib.listType IS NULL OR lib.listType != 'DROPPED')
        ORDER BY CASE WHEN lib.listType = 'WATCHING' THEN 0 ELSE 1 END ASC, aws.updatedAtMs DESC
        LIMIT :limit
        """,
    )
    suspend fun getRecentWatchStatesForEpisodeCheck(limit: Int = 25, profileId: String = "default"): List<AnimeWatchStateEntity>

    @Query("UPDATE anime_watch_state SET knownEpisodesCount = :knownCount, newEpisodesCount = :newCount WHERE compositeKey = :compositeKey")
    suspend fun updateEpisodeCounts(compositeKey: String, knownCount: Int, newCount: Int)

    @Query(
        """
        UPDATE anime_watch_state
        SET knownEpisodesCount = :knownCount,
            newEpisodesCount = :newCount,
            isSeriesCompleted = :isSeriesCompleted
        WHERE compositeKey = :compositeKey
        """,
    )
    suspend fun updateEpisodeCountsAndCompletion(
        compositeKey: String,
        knownCount: Int,
        newCount: Int,
        isSeriesCompleted: Boolean,
    )

    @Query("UPDATE anime_watch_state SET isDismissedFromContinueWatching = :dismissed WHERE compositeKey = :compositeKey")
    suspend fun setDismissedFromContinueWatching(compositeKey: String, dismissed: Boolean)

    @Query("UPDATE anime_watch_state SET isDismissedFromContinueWatching = :dismissed WHERE compositeKey IN (:compositeKeys)")
    suspend fun setDismissedFromContinueWatchingByKeys(compositeKeys: List<String>, dismissed: Boolean)

    @Query("SELECT * FROM anime_watch_state WHERE compositeKey IN (:compositeKeys)")
    fun observeAnimeWatchStatesByKeys(compositeKeys: List<String>): Flow<List<AnimeWatchStateEntity>>

    @Query("SELECT * FROM anime_watch_state WHERE compositeKey IN (:compositeKeys)")
    suspend fun getAnimeWatchStatesByKeys(compositeKeys: List<String>): List<AnimeWatchStateEntity>

    @Query("SELECT * FROM anime_watch_state WHERE compositeKey = :compositeKey LIMIT 1")
    suspend fun getAnimeWatchState(compositeKey: String): AnimeWatchStateEntity?

    @Query("SELECT * FROM anime_watch_state WHERE compositeKey = :compositeKey LIMIT 1")
    fun observeAnimeWatchState(compositeKey: String): Flow<AnimeWatchStateEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnimeWatchState(entity: AnimeWatchStateEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWatchStates(entities: List<AnimeWatchStateEntity>)

    @Query("DELETE FROM anime_watch_state WHERE compositeKey = :compositeKey")
    suspend fun deleteAnimeWatchState(compositeKey: String)

    @Query("DELETE FROM anime_watch_state WHERE compositeKey IN (:compositeKeys)")
    suspend fun deleteAnimeWatchStatesByKeys(compositeKeys: List<String>)

    @Query("DELETE FROM anime_watch_state WHERE profileId = :profileId")
    suspend fun deleteWatchStatesForProfile(profileId: String)

    @Query("DELETE FROM anime_watch_state")
    suspend fun deleteAllWatchStates()

    @Query("SELECT * FROM episode_progress WHERE compositeKey = :compositeKey")
    fun observeEpisodeProgress(compositeKey: String): Flow<List<EpisodeProgressEntity>>

    @Query("SELECT * FROM episode_progress WHERE compositeKey IN (:compositeKeys)")
    fun observeEpisodeProgressByKeys(compositeKeys: List<String>): Flow<List<EpisodeProgressEntity>>

    @Query("SELECT * FROM episode_progress WHERE compositeKey = :compositeKey")
    suspend fun getEpisodeProgressList(compositeKey: String): List<EpisodeProgressEntity>

    @Query("SELECT * FROM episode_progress WHERE compositeKey IN (:compositeKeys)")
    suspend fun getEpisodeProgressListByKeys(compositeKeys: List<String>): List<EpisodeProgressEntity>

    @Query("SELECT * FROM episode_progress ORDER BY updatedAtMs DESC")
    suspend fun getAllEpisodeProgress(): List<EpisodeProgressEntity>

    @Query("SELECT * FROM episode_progress WHERE compositeKey = :compositeKey AND episodeNumber = :episodeNumber LIMIT 1")
    suspend fun getEpisodeProgress(compositeKey: String, episodeNumber: String): EpisodeProgressEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeProgress(entity: EpisodeProgressEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeProgressList(entities: List<EpisodeProgressEntity>)

    @Query("DELETE FROM episode_progress WHERE compositeKey = :compositeKey")
    suspend fun deleteEpisodeProgress(compositeKey: String)

    @Query("DELETE FROM episode_progress WHERE compositeKey IN (:compositeKeys)")
    suspend fun deleteEpisodeProgressByKeys(compositeKeys: List<String>)

    @Query("DELETE FROM episode_progress WHERE profileId = :profileId")
    suspend fun deleteEpisodeProgressForProfile(profileId: String)

    @Query("DELETE FROM episode_progress")
    suspend fun deleteAllEpisodeProgress()

    @Query("SELECT * FROM anime_dubbing_preference WHERE compositeKey = :compositeKey LIMIT 1")
    fun observeDubbingPreference(compositeKey: String): Flow<AnimeDubbingPreferenceEntity?>

    @Query("SELECT * FROM anime_dubbing_preference WHERE compositeKey = :compositeKey LIMIT 1")
    suspend fun getDubbingPreference(compositeKey: String): AnimeDubbingPreferenceEntity?

    @Query("SELECT * FROM anime_dubbing_preference WHERE profileId = :profileId ORDER BY updatedAtMs DESC")
    fun observeDubbingPreferencesForProfile(profileId: String = "default"): Flow<List<AnimeDubbingPreferenceEntity>>

    @Query("SELECT * FROM anime_dubbing_preference ORDER BY updatedAtMs DESC")
    suspend fun getAllDubbingPreferences(): List<AnimeDubbingPreferenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDubbingPreference(entity: AnimeDubbingPreferenceEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDubbingPreferences(entities: List<AnimeDubbingPreferenceEntity>)

    @Query("DELETE FROM anime_dubbing_preference WHERE profileId = :profileId")
    suspend fun deleteDubbingPreferencesForProfile(profileId: String)

    @Query("DELETE FROM anime_dubbing_preference")
    suspend fun deleteAllDubbingPreferences()

    @Query("SELECT * FROM anime_opening_seen WHERE profileId = :profileId AND canonicalId IN (:canonicalIds) ORDER BY updatedAtMs ASC")
    suspend fun getOpeningSeenByCanonicalIds(
        profileId: String,
        canonicalIds: List<String>,
    ): List<AnimeOpeningSeenEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOpeningSeenIfAbsent(entity: AnimeOpeningSeenEntity)

    @Query("DELETE FROM anime_opening_seen WHERE profileId = :profileId")
    suspend fun deleteOpeningSeenForProfile(profileId: String)
}

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_anime WHERE profileId = :profileId ORDER BY updatedAtMs DESC")
    fun observeAll(profileId: String = "default"): Flow<List<LibraryAnimeEntity>>

    @Query("SELECT * FROM library_anime WHERE profileId = :profileId ORDER BY updatedAtMs DESC")
    suspend fun getAllForProfile(profileId: String = "default"): List<LibraryAnimeEntity>

    @Query("SELECT * FROM library_anime ORDER BY updatedAtMs DESC")
    suspend fun getAllEntries(): List<LibraryAnimeEntity>

    @Query("SELECT * FROM library_anime WHERE profileId = :profileId AND listType = :listType ORDER BY updatedAtMs DESC")
    fun observeByList(listType: String, profileId: String = "default"): Flow<List<LibraryAnimeEntity>>

    @Query("SELECT * FROM library_anime WHERE profileId = :profileId AND isFavorite = 1 ORDER BY updatedAtMs DESC")
    fun observeFavorites(profileId: String = "default"): Flow<List<LibraryAnimeEntity>>

    @Query("SELECT * FROM library_anime WHERE compositeKey = :compositeKey LIMIT 1")
    fun observeEntry(compositeKey: String): Flow<LibraryAnimeEntity?>

    @Query("SELECT * FROM library_anime WHERE compositeKey IN (:compositeKeys)")
    fun observeEntriesByKeys(compositeKeys: List<String>): Flow<List<LibraryAnimeEntity>>

    @Query("SELECT * FROM library_anime WHERE compositeKey = :compositeKey LIMIT 1")
    suspend fun getEntry(compositeKey: String): LibraryAnimeEntity?

    @Query("SELECT * FROM library_anime WHERE compositeKey IN (:compositeKeys)")
    suspend fun getEntriesByKeys(compositeKeys: List<String>): List<LibraryAnimeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LibraryAnimeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LibraryAnimeEntity>)

    @Query("DELETE FROM library_anime WHERE compositeKey = :compositeKey")
    suspend fun delete(compositeKey: String)

    @Query("DELETE FROM library_anime WHERE compositeKey IN (:compositeKeys)")
    suspend fun deleteByKeys(compositeKeys: List<String>)

    @Query("DELETE FROM library_anime WHERE profileId = :profileId")
    suspend fun deleteLibraryForProfile(profileId: String)

    @Query("DELETE FROM library_anime")
    suspend fun deleteAllEntries()
}

@Dao
interface JikanCacheDao {
    @Query("SELECT * FROM jikan_anime_cache WHERE malId = :malId LIMIT 1")
    suspend fun getByMalId(malId: Int): JikanAnimeCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: JikanAnimeCacheEntity)

    @Query("DELETE FROM jikan_anime_cache WHERE malId = :malId")
    suspend fun deleteByMalId(malId: Int)
}

@Dao
interface AnimeIdentityDao {
    @Query("SELECT * FROM anime_identity_link")
    fun observeAllLinks(): Flow<List<AnimeIdentityLinkEntity>>

    @Query("SELECT * FROM anime_identity_link")
    suspend fun getAllLinks(): List<AnimeIdentityLinkEntity>

    @Query("SELECT * FROM anime_identity_link WHERE providerId = :providerId AND animeId = :animeId LIMIT 1")
    suspend fun getLink(providerId: String, animeId: String): AnimeIdentityLinkEntity?

    @Query("SELECT * FROM anime_identity_link WHERE canonicalId = :canonicalId")
    suspend fun getLinksByCanonicalId(canonicalId: String): List<AnimeIdentityLinkEntity>

    @Query("SELECT * FROM anime_identity_link WHERE shikimoriId = :shikimoriId")
    suspend fun getLinksByShikimoriId(shikimoriId: Int): List<AnimeIdentityLinkEntity>

    @Query("SELECT * FROM anime_identity_link WHERE anilibriaAlias = :alias")
    suspend fun getLinksByAnilibriaAlias(alias: String): List<AnimeIdentityLinkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnimeIdentityLinkEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<AnimeIdentityLinkEntity>)

    @Query(
        """
        UPDATE anime_identity_link
        SET canonicalId = :newCanonicalId,
            shikimoriId = COALESCE(shikimoriId, :shikimoriId),
            anilibriaAlias = COALESCE(anilibriaAlias, :anilibriaAlias),
            updatedAtMs = CASE WHEN :updatedAtMs > updatedAtMs THEN :updatedAtMs ELSE updatedAtMs END
        WHERE canonicalId = :oldCanonicalId
        """,
    )
    suspend fun relinkCanonicalId(
        oldCanonicalId: String,
        newCanonicalId: String,
        shikimoriId: Int?,
        anilibriaAlias: String?,
        updatedAtMs: Long,
    )

    @Query("DELETE FROM anime_identity_link")
    suspend fun deleteAll()
}

@Dao
interface RecommendationDao {
    @Query("SELECT * FROM recommendation_cache WHERE profileId = :profileId ORDER BY rankOrder ASC")
    fun observeCacheForProfile(profileId: String = "default"): Flow<List<RecommendationCacheEntity>>

    @Query("SELECT * FROM recommendation_cache WHERE profileId = :profileId ORDER BY rankOrder ASC")
    suspend fun getCacheForProfile(profileId: String = "default"): List<RecommendationCacheEntity>

    @Query("SELECT MAX(computedAtMs) FROM recommendation_cache WHERE profileId = :profileId")
    suspend fun getLatestComputedAtMs(profileId: String = "default"): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCache(entries: List<RecommendationCacheEntity>)

    @Query("DELETE FROM recommendation_cache WHERE profileId = :profileId AND canonicalId = :canonicalId")
    suspend fun deleteCacheItem(profileId: String, canonicalId: String)

    @Query("DELETE FROM recommendation_cache WHERE profileId = :profileId")
    suspend fun deleteCacheForProfile(profileId: String)

    @Query("DELETE FROM recommendation_cache")
    suspend fun deleteAllCache()

    @Query("SELECT * FROM recommendation_feedback WHERE profileId = :profileId ORDER BY updatedAtMs DESC")
    fun observeFeedbackForProfile(profileId: String = "default"): Flow<List<RecommendationFeedbackEntity>>

    @Query("SELECT * FROM recommendation_feedback WHERE profileId = :profileId")
    suspend fun getFeedbackForProfile(profileId: String = "default"): List<RecommendationFeedbackEntity>

    @Query("SELECT * FROM recommendation_feedback ORDER BY updatedAtMs DESC")
    suspend fun getAllFeedback(): List<RecommendationFeedbackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFeedback(entity: RecommendationFeedbackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFeedbackAll(entities: List<RecommendationFeedbackEntity>)

    @Query("DELETE FROM recommendation_feedback WHERE profileId = :profileId")
    suspend fun deleteFeedbackForProfile(profileId: String)

    @Query("DELETE FROM recommendation_feedback")
    suspend fun deleteAllFeedback()
}

@Dao
interface YummySyncDao {
    @Query("SELECT * FROM pending_yummy_sync WHERE profileId = :profileId ORDER BY updatedAtMs ASC")
    suspend fun getPendingForProfile(profileId: String = "default"): List<PendingYummySyncEntity>

    @Query("SELECT * FROM pending_yummy_sync WHERE operationKey = :operationKey LIMIT 1")
    suspend fun getPendingByKey(operationKey: String): PendingYummySyncEntity?

    @Query("SELECT COUNT(*) FROM pending_yummy_sync WHERE profileId = :profileId")
    fun observePendingCountForProfile(profileId: String = "default"): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_yummy_sync WHERE profileId = :profileId")
    suspend fun getPendingCountForProfile(profileId: String = "default"): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPending(entity: PendingYummySyncEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPendingAll(entities: List<PendingYummySyncEntity>)

    @Query("DELETE FROM pending_yummy_sync WHERE operationKey = :operationKey")
    suspend fun deletePendingByKey(operationKey: String)

    @Query("DELETE FROM pending_yummy_sync WHERE profileId = :profileId")
    suspend fun deletePendingForProfile(profileId: String)

    @Query("DELETE FROM pending_yummy_sync")
    suspend fun deleteAllPending()

    @Query("SELECT * FROM yummy_sync_snapshot WHERE profileId = :profileId")
    suspend fun getSnapshotsForProfile(profileId: String = "default"): List<YummySyncSnapshotEntity>

    @Query("SELECT * FROM yummy_sync_snapshot WHERE profileId = :profileId AND yummyAnimeId = :yummyAnimeId LIMIT 1")
    suspend fun getSnapshot(profileId: String, yummyAnimeId: String): YummySyncSnapshotEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshot(entity: YummySyncSnapshotEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSnapshots(entities: List<YummySyncSnapshotEntity>)

    @Query("DELETE FROM yummy_sync_snapshot WHERE profileId = :profileId AND yummyAnimeId = :yummyAnimeId")
    suspend fun deleteSnapshot(profileId: String, yummyAnimeId: String)

    @Query("DELETE FROM yummy_sync_snapshot WHERE profileId = :profileId")
    suspend fun deleteSnapshotsForProfile(profileId: String)

    @Query("DELETE FROM yummy_sync_snapshot")
    suspend fun deleteAllSnapshots()
}
