package com.anistation.tv.domain.provider

import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.RemoteWatchEntry
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.model.YummyAccount

/**
 * Pluggable anime catalog & streaming provider contract.
 * Adding a new website (e.g., Shikimori, AnimeGO, Anixart, AnimeVost)
 * requires implementing this single interface and registering it in ProviderRegistry.
 */
interface AnimeProvider {
    val id: String
    val displayName: String
    val shortBadge: String
    val description: String
    val accentColorHex: Long
    val supportsAccountSync: Boolean get() = false

    suspend fun getHomeSections(): List<CatalogSection>
    suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem>
    suspend fun search(query: String, page: Int = 0): List<AnimeItem>
    suspend fun getAnimeDetails(animeId: String): AnimeDetails
    suspend fun resolveStream(episode: EpisodeSource): StreamResolution

    // Optional rich capabilities (default empty/null so minimal providers remain concise)
    suspend fun getSchedule(): List<ScheduleEntry> = emptyList()
    suspend fun getGenres(): List<GenreOption> = emptyList()
    suspend fun getRecommendations(animeId: String): List<AnimeItem> = emptyList()
    suspend fun getLatestEpisodeCount(animeId: String): Int? = null
    suspend fun findByExternalIds(
        shikimoriId: Int?,
        anilibriaAlias: String?,
        title: String,
    ): AnimeItem? = null
}

/**
 * Optional capability interface for providers that support user accounts,
 * cloud watch-progress sync, and personal anime lists (e.g., YummyAnime).
 */
interface AccountSyncProvider : AnimeProvider {
    suspend fun login(login: String, password: String, appToken: String?): Result<YummyAccount>
    suspend fun loginWithBearerToken(bearerToken: String, appToken: String?): Result<YummyAccount>
    suspend fun fetchProfile(): Result<YummyAccount>
    suspend fun refreshSessionToken(): Result<String>
    suspend fun fetchWatchHistory(limit: Int = 60): Result<List<RemoteWatchEntry>>
    suspend fun pushEpisodeProgress(
        remoteVideoId: Long,
        positionSec: Int,
        durationSec: Int,
    ): Result<Unit>
    suspend fun resolveRemoteVideoId(
        animeId: String,
        episodeNumber: String,
        translationName: String? = null,
        playerName: String? = null,
    ): Long? = null
    suspend fun fetchUserList(userId: Long, listType: WatchListType): Result<List<AnimeItem>>
    suspend fun setAnimeListStatus(animeId: String, listType: WatchListType?): Result<Unit>
    suspend fun setFavorite(animeId: String, favorite: Boolean): Result<Unit>
}
