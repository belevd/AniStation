package com.anistation.tv.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Tracks the latest watch state per anime across all providers (for "Continue Watching" row).
 */
@Entity(
    tableName = "anime_watch_state",
    indices = [
        Index(value = ["updatedAtMs"]),
        Index(value = ["profileId", "updatedAtMs"]),
    ],
)
data class AnimeWatchStateEntity(
    @PrimaryKey val compositeKey: String, // "$providerId:$animeId"
    val providerId: String,
    val animeId: String,
    val title: String,
    val posterUrl: String,
    val lastEpisodeId: String,
    val lastEpisodeNumber: String,
    val lastEpisodeSort: Double,
    val lastTranslationName: String,
    val lastPlayerName: String,
    val lastRemoteVideoId: Long?,
    val positionMs: Long,
    val durationMs: Long,
    val isCompleted: Boolean,
    val updatedAtMs: Long,
    val knownEpisodesCount: Int = 0,
    val newEpisodesCount: Int = 0,
    val profileId: String = "default",
    val isSeriesCompleted: Boolean = false,
    val isDismissedFromContinueWatching: Boolean = false,
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Tracks per-episode watched status & exact resume position.
 */
@Entity(
    tableName = "episode_progress",
    primaryKeys = ["compositeKey", "episodeNumber"],
    indices = [Index(value = ["profileId"])],
)
data class EpisodeProgressEntity(
    val compositeKey: String,
    val episodeNumber: String,
    val episodeSort: Double,
    val positionMs: Long,
    val durationMs: Long,
    val isWatched: Boolean,
    val updatedAtMs: Long,
    val profileId: String = "default",
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

/**
 * Unified library/bookmarks across all anime providers (synced with YummyAnime lists when connected).
 */
@Entity(
    tableName = "library_anime",
    indices = [
        Index(value = ["listType"]),
        Index(value = ["updatedAtMs"]),
        Index(value = ["profileId", "updatedAtMs"]),
        Index(value = ["profileId", "listType"]),
    ],
)
data class LibraryAnimeEntity(
    @PrimaryKey val compositeKey: String,
    val providerId: String,
    val animeId: String,
    val title: String,
    val posterUrl: String,
    val year: Int?,
    val rating: Double?,
    val listType: String, // WatchListType.name
    val isFavorite: Boolean,
    val updatedAtMs: Long,
    val profileId: String = "default",
)

/**
 * Remembers the user's explicitly selected translation/dubbing & player per anime (and per profile),
 * independent of whether watch progress has crossed the playback save threshold yet.
 */
@Entity(
    tableName = "anime_dubbing_preference",
    indices = [Index(value = ["profileId"])],
)
data class AnimeDubbingPreferenceEntity(
    @PrimaryKey val compositeKey: String,
    val providerId: String,
    val animeId: String,
    val groupId: String,
    val translationName: String,
    val playerName: String,
    val updatedAtMs: Long,
    val profileId: String = "default",
)

/**
 * Local persistent cache for Jikan API v4 episode & trailer metadata keyed by MAL/Shikimori ID (#43, #45).
 */
@Entity(tableName = "jikan_anime_cache")
data class JikanAnimeCacheEntity(
    @PrimaryKey val malId: Int,
    val trailerYoutubeId: String? = null,
    val trailerUrl: String? = null,
    val episodesJson: String = "[]",
    val hasAnimeInfo: Boolean = false,
    val hasEpisodesData: Boolean = false,
    val fetchedAtMs: Long = 0L,
)

/**
 * Cross-provider identity map linking provider-specific `(providerId, animeId)` pairs
 * to a single `canonicalId` (e.g. `shiki:52991`, `libria:frieren`, or `raw:yummy:123`) (ADR-0011).
 */
@Entity(
    tableName = "anime_identity_link",
    primaryKeys = ["providerId", "animeId"],
    indices = [
        Index(value = ["canonicalId"]),
        Index(value = ["shikimoriId"]),
        Index(value = ["anilibriaAlias"]),
    ],
)
data class AnimeIdentityLinkEntity(
    val providerId: String,
    val animeId: String,
    val canonicalId: String,
    val shikimoriId: Int? = null,
    val anilibriaAlias: String? = null,
    val normalizedTitle: String = "",
    val year: Int? = null,
    val updatedAtMs: Long = 0L,
)

/**
 * Persisted per-profile recommendation feedback (e.g. "Not interested" / DISMISSED) (ADR-0012).
 */
@Entity(
    tableName = "recommendation_feedback",
    primaryKeys = ["profileId", "canonicalId"],
    indices = [Index(value = ["profileId"])],
)
data class RecommendationFeedbackEntity(
    val profileId: String = "default",
    val canonicalId: String,
    val action: String, // "DISMISSED"
    val title: String = "",
    val updatedAtMs: Long = 0L,
)

/**
 * Cached personalized recommendations snapshot per local profile for instant & offline Home rendering (ADR-0012).
 */
@Entity(
    tableName = "recommendation_cache",
    primaryKeys = ["profileId", "canonicalId"],
    indices = [Index(value = ["profileId", "rankOrder"])],
)
data class RecommendationCacheEntity(
    val profileId: String = "default",
    val canonicalId: String,
    val providerId: String,
    val animeId: String,
    val title: String,
    val originalTitle: String? = null,
    val posterUrl: String = "",
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val status: String? = null,
    val shikimoriId: Int? = null,
    val anilibriaAlias: String? = null,
    val score: Float = 0f,
    val reasonType: String, // SIMILAR_TO, COMMUNITY_TASTE, PREFERRED_GENRE, TRENDING
    val reasonArg: String = "",
    val rankOrder: Int = 0,
    val computedAtMs: Long = 0L,
    val modelVersion: String = "live",
)

/**
 * Remembers the first episode where an opening was shown for a canonical anime per local profile,
 * so auto-skip never skips an anime's opening on its very first viewing.
 */
@Entity(
    tableName = "anime_opening_seen",
    primaryKeys = ["profileId", "canonicalId"],
    indices = [Index(value = ["profileId"])],
)
data class AnimeOpeningSeenEntity(
    val profileId: String = "default",
    val canonicalId: String,
    val firstEpisodeKey: String,
    val updatedAtMs: Long = 0L,
)

/**
 * Persistent outbox of pending YummyAnime cloud mutations (list changes, favorites, episode progress),
 * coalesced by [operationKey] so offline edits and transient network errors retry cleanly.
 */
@Entity(
    tableName = "pending_yummy_sync",
    indices = [Index(value = ["profileId", "updatedAtMs"])],
)
data class PendingYummySyncEntity(
    @PrimaryKey val operationKey: String,
    val profileId: String = "default",
    val operationType: String, // "LIST_STATUS", "FAVORITE", "EPISODE_PROGRESS"
    val providerId: String,
    val animeId: String,
    val yummyAnimeId: String? = null,
    val listType: String? = null,
    val isFavorite: Boolean? = null,
    val remoteVideoId: Long? = null,
    val episodeNumber: String? = null,
    val translationName: String? = null,
    val playerName: String? = null,
    val positionSec: Int = 0,
    val durationSec: Int = 0,
    val updatedAtMs: Long = 0L,
    val attemptCount: Int = 0,
    val lastError: String? = null,
)

/**
 * Snapshot of the last successfully synchronized YummyAnime list/favorite state per `(profileId, yummyAnimeId)`,
 * enabling 3-way reconciliation (pushing local-only entries while applying remote removals).
 */
@Entity(
    tableName = "yummy_sync_snapshot",
    primaryKeys = ["profileId", "yummyAnimeId"],
    indices = [Index(value = ["profileId"])],
)
data class YummySyncSnapshotEntity(
    val profileId: String = "default",
    val yummyAnimeId: String,
    val lastSyncedListType: String? = null,
    val lastSyncedFavorite: Boolean = false,
    val syncedAtMs: Long = 0L,
)
