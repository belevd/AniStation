package com.anistation.tv.data

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.local.YummySyncSnapshotEntity
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.WatchListType

/**
 * Pure, deterministic bidirectional YummyAnime sync helpers:
 * - auto-sync scheduling & relative timestamp formatting
 * - 3-way reconciliation of lists + favorites using the last synced snapshot and pending outbox
 */
object YummySyncLogic {
    const val OP_LIST_STATUS = "LIST_STATUS"
    const val OP_FAVORITE = "FAVORITE"
    const val OP_EPISODE_PROGRESS = "EPISODE_PROGRESS"

    const val AUTO_SYNC_INTERVAL_MS = 10L * 60L * 1000L
    const val PENDING_FLUSH_COOLDOWN_MS = 60L * 1000L
    const val MAX_UNRESOLVED_ATTEMPTS = 5
    const val MAX_TRANSIENT_ATTEMPTS = 12
    const val INITIAL_HISTORY_BACKFILL_LIMIT = 20
    const val MAX_BULK_EPISODE_PUSH = 30
    const val CURRENT_LIST_SCHEMA_VERSION = 2

    /**
     * Guards cloud watch-history pulls from EVER regressing a user's watch progress backward
     * (e.g., overwriting episode 164 with episode 1, wiping a non-zero resume position with 0:00,
     * or un-completing an already completed series).
     */
    fun shouldApplyRemoteWatchToState(
        existing: AnimeWatchStateEntity?,
        remoteEpisodeSort: Double,
        remotePositionMs: Long,
        remoteCompleted: Boolean,
        remoteUpdatedAtMs: Long,
    ): Boolean {
        if (remoteEpisodeSort <= 0.0 || remoteEpisodeSort >= 90_000.0) return false
        if (existing == null) return true
        if (remoteUpdatedAtMs <= 0L) return false
        if (existing.isSeriesCompleted && remoteEpisodeSort < existing.lastEpisodeSort) return false
        if (remoteEpisodeSort < existing.lastEpisodeSort) return false
        if (remoteEpisodeSort > existing.lastEpisodeSort) {
            return remoteUpdatedAtMs >= existing.updatedAtMs || remotePositionMs > 0L || remoteCompleted
        }
        // Same episode: never wipe a watched episode or non-zero resume position with 0:00
        if (existing.isCompleted && !remoteCompleted) return false
        if (remotePositionMs <= 0L && existing.positionMs > 0L) return false
        return remoteUpdatedAtMs > existing.updatedAtMs ||
            (remoteUpdatedAtMs == existing.updatedAtMs && remotePositionMs > existing.positionMs)
    }

    /**
     * Guards per-episode progress updates during cloud pull so a 0:00 remote entry never wipes
     * a real local resume position or watched flag.
     */
    fun shouldApplyRemoteEpisodeProgress(
        existingEp: EpisodeProgressEntity?,
        remotePositionMs: Long,
        remoteCompleted: Boolean,
        remoteUpdatedAtMs: Long,
    ): Boolean {
        if (existingEp == null) return true
        if (remoteUpdatedAtMs <= 0L) return false
        if (existingEp.isWatched && !remoteCompleted && remotePositionMs <= 0L) return false
        if (remotePositionMs <= 0L && existingEp.positionMs > 0L) return false
        return remoteUpdatedAtMs >= existingEp.updatedAtMs
    }

    /**
     * Self-healing detector for watch states regressed to episode 1 / 0:00 by the pre-v1.16.1
     * `fetchWatchHistory` fallback bug, restoring from the intact `episode_progress` table.
     */
    fun repairWatchStateFromEpisodes(
        state: AnimeWatchStateEntity,
        episodes: List<EpisodeProgressEntity>,
        libraryEntry: LibraryAnimeEntity?,
    ): AnimeWatchStateEntity? {
        val validEpisodes = episodes.filter { it.episodeSort > 0.0 && it.episodeSort < 90_000.0 }
        if (validEpisodes.isEmpty()) return null

        val bestEp = validEpisodes.maxWithOrNull(
            compareBy<EpisodeProgressEntity> { it.episodeSort }
                .thenBy { if (it.isWatched) 1 else 0 }
                .thenBy { it.positionMs }
                .thenBy { it.updatedAtMs },
        ) ?: return null

        val looksCorruptedToEp1 = state.lastEpisodeSort <= 1.0 &&
            state.positionMs == 0L &&
            !state.isCompleted &&
            !state.isSeriesCompleted

        val regressedHigherEpisode = looksCorruptedToEp1 && bestEp.episodeSort > state.lastEpisodeSort
        val regressedSameEpisode = looksCorruptedToEp1 &&
            bestEp.episodeSort == state.lastEpisodeSort &&
            (bestEp.isWatched || bestEp.positionMs > 0L)

        if (!regressedHigherEpisode && !regressedSameEpisode) return null

        val epInt = bestEp.episodeSort.toInt().coerceAtLeast(1)
        val updatedKnown = maxOf(state.knownEpisodesCount, epInt)
        val isMarkedCompletedInLibrary = libraryEntry?.listType == WatchListType.COMPLETED.name
        val restoredSeriesCompleted = bestEp.isWatched && (
            isMarkedCompletedInLibrary ||
                (state.knownEpisodesCount > 0 && bestEp.episodeSort >= state.knownEpisodesCount)
            )

        return state.copy(
            lastEpisodeId = bestEp.episodeNumber,
            lastEpisodeNumber = bestEp.episodeNumber,
            lastEpisodeSort = bestEp.episodeSort,
            positionMs = bestEp.positionMs,
            durationMs = bestEp.durationMs.takeIf { it > 0L } ?: state.durationMs,
            isCompleted = bestEp.isWatched,
            updatedAtMs = maxOf(state.updatedAtMs, bestEp.updatedAtMs),
            knownEpisodesCount = updatedKnown,
            isSeriesCompleted = restoredSeriesCompleted,
        )
    }

    val MAIN_LIST_TYPES: List<WatchListType> = listOf(
        WatchListType.WATCHING,
        WatchListType.COMPLETED,
        WatchListType.PLANNED,
        WatchListType.ON_HOLD,
        WatchListType.DROPPED,
    )

    val ALL_LIST_TYPES: List<WatchListType> = MAIN_LIST_TYPES + WatchListType.FAVORITE

    fun listOperationKey(profileId: String, targetKey: String): String =
        "$profileId::$OP_LIST_STATUS::$targetKey"

    fun favoriteOperationKey(profileId: String, targetKey: String): String =
        "$profileId::$OP_FAVORITE::$targetKey"

    fun episodeOperationKey(profileId: String, targetKey: String, episodeNumber: String): String =
        "$profileId::$OP_EPISODE_PROGRESS::$targetKey::${episodeNumber.trim().lowercase()}"

    fun shouldRunAutoSync(
        isLoggedIn: Boolean,
        autoSyncEnabled: Boolean,
        lastSyncAtMs: Long,
        lastAttemptAtMs: Long,
        pendingCount: Int,
        isAppStartup: Boolean,
        nowMs: Long,
    ): Boolean {
        if (!isLoggedIn || !autoSyncEnabled) return false
        if (isAppStartup) return true
        val lastEffectiveAttempt = maxOf(lastSyncAtMs, lastAttemptAtMs)
        if (pendingCount > 0 && nowMs - lastAttemptAtMs >= PENDING_FLUSH_COOLDOWN_MS) {
            return true
        }
        return nowMs - lastEffectiveAttempt >= AUTO_SYNC_INTERVAL_MS
    }

    fun formatRelativeSyncTime(
        lastSyncAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        if (lastSyncAtMs <= 0L) return "Ещё не выполнялась"
        val elapsedSec = ((nowMs - lastSyncAtMs).coerceAtLeast(0L)) / 1000L
        return when {
            elapsedSec < 60L -> "Только что"
            elapsedSec < 3600L -> "${elapsedSec / 60L} мин назад"
            elapsedSec < 86_400L -> "${elapsedSec / 3600L} ч назад"
            else -> "${elapsedSec / 86_400L} дн назад"
        }
    }

    fun shouldAutoPromoteToWatching(listTypeName: String?): Boolean =
        listTypeName == WatchListType.PLANNED.name || listTypeName == WatchListType.DROPPED.name

    data class CloudLibraryItemState(
        val yummyAnimeId: String,
        val item: AnimeItem,
        val mainList: WatchListType?,
        val isFavorite: Boolean,
    )

    data class ReconciledLibraryPlan(
        val localUpserts: List<LibraryAnimeEntity>,
        val localDeleteKeys: List<String>,
        val remoteListPushes: List<Pair<String, WatchListType>>,
        val remoteFavoritePushes: List<String>,
        val snapshotUpserts: List<YummySyncSnapshotEntity>,
        val snapshotDeleteYummyIds: List<String>,
        val pulledCount: Int,
    )

    /**
     * Performs 3-way reconciliation between:
     * 1. Fresh cloud lists fetched from YummyAnime (`cloudItemsByList`)
     * 2. Local Room library entries (`localEntries`)
     * 3. Last-synced snapshot (`snapshotsByYummyId`) + any un-flushed pending local operations
     *
     * Guarantees:
     * - An anime in both a main list (e.g. `WATCHING`) and `FAVORITE` preserves both `listType` and `isFavorite = true`.
     * - Remote removals are applied locally ONLY when the corresponding cloud list fetch succeeded AND the item
     *   previously existed in `snapshotsByYummyId` AND has no pending local mutation.
     * - Local-only items never seen in `snapshotsByYummyId` are scheduled to be pushed to YummyAnime instead of deleted.
     */
    fun reconcileLibrary(
        profileId: String,
        cloudItemsByList: Map<WatchListType, List<AnimeItem>>,
        fetchedListTypes: Set<WatchListType>,
        localEntries: List<LibraryAnimeEntity>,
        localYummyIdByCompositeKey: Map<String, String>,
        snapshotsByYummyId: Map<String, YummySyncSnapshotEntity>,
        pendingListYummyIds: Set<String>,
        pendingFavYummyIds: Set<String>,
        nowMs: Long,
        scopedKeyBuilder: (profileId: String, providerId: String, animeId: String) -> String,
    ): ReconciledLibraryPlan {
        val cloudByYummyId = linkedMapOf<String, CloudLibraryItemState>()
        for (listType in MAIN_LIST_TYPES) {
            val items = cloudItemsByList[listType].orEmpty()
            for (item in items) {
                val id = item.id.trim()
                if (id.isEmpty()) continue
                val prev = cloudByYummyId[id]
                cloudByYummyId[id] = CloudLibraryItemState(
                    yummyAnimeId = id,
                    item = prev?.item ?: item,
                    mainList = prev?.mainList ?: listType,
                    isFavorite = prev?.isFavorite ?: false,
                )
            }
        }
        for (item in cloudItemsByList[WatchListType.FAVORITE].orEmpty()) {
            val id = item.id.trim()
            if (id.isEmpty()) continue
            val prev = cloudByYummyId[id]
            cloudByYummyId[id] = CloudLibraryItemState(
                yummyAnimeId = id,
                item = prev?.item ?: item,
                mainList = prev?.mainList,
                isFavorite = true,
            )
        }

        val localByYummyId = linkedMapOf<String, MutableList<LibraryAnimeEntity>>()
        for (entry in localEntries) {
            val yummyId = localYummyIdByCompositeKey[entry.compositeKey]?.trim()
                ?: if (entry.providerId == YummyAnimeProvider.ID) entry.animeId.trim() else null
            if (!yummyId.isNullOrEmpty()) {
                localByYummyId.getOrPut(yummyId) { mutableListOf() }.add(entry)
            }
        }

        val allMainListsFetched = MAIN_LIST_TYPES.all { it in fetchedListTypes }
        val favListFetched = WatchListType.FAVORITE in fetchedListTypes

        val allYummyIds = linkedSetOf<String>().apply {
            addAll(cloudByYummyId.keys)
            addAll(localByYummyId.keys)
            addAll(snapshotsByYummyId.keys)
        }

        val localUpserts = mutableListOf<LibraryAnimeEntity>()
        val localDeleteKeys = linkedSetOf<String>()
        val remoteListPushes = mutableListOf<Pair<String, WatchListType>>()
        val remoteFavoritePushes = mutableListOf<String>()
        val snapshotUpserts = mutableListOf<YummySyncSnapshotEntity>()
        val snapshotDeleteYummyIds = mutableListOf<String>()
        var pulledCount = 0

        for (yummyId in allYummyIds) {
            val cloud = cloudByYummyId[yummyId]
            val localGroup = localByYummyId[yummyId].orEmpty()
            val mergedLocal = AnimeIdentityLogic.mergeLibraryEntriesForTitle(localGroup)
            val snap = snapshotsByYummyId[yummyId]

            val localMainList = mergedLocal?.listType
                ?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
                ?.takeIf { it != WatchListType.FAVORITE }
            val localFav = mergedLocal?.isFavorite == true ||
                mergedLocal?.listType == WatchListType.FAVORITE.name

            val hasPendingList = yummyId in pendingListYummyIds
            val hasPendingFav = yummyId in pendingFavYummyIds

            var pushMainList: WatchListType? = null
            var effectiveMainList: WatchListType? = localMainList
            var listChangedFromCloud = false

            if (!hasPendingList) {
                if (cloud?.mainList != null) {
                    effectiveMainList = cloud.mainList
                    if (localMainList != cloud.mainList || localGroup.isEmpty()) {
                        listChangedFromCloud = true
                    }
                } else if (allMainListsFetched) {
                    if (snap?.lastSyncedListType != null) {
                        effectiveMainList = null
                        if (localMainList != null) {
                            listChangedFromCloud = true
                        }
                    } else if (localMainList != null) {
                        pushMainList = localMainList
                        effectiveMainList = localMainList
                    } else {
                        effectiveMainList = null
                    }
                }
            }

            var pushFav = false
            var effectiveFav = localFav
            var favChangedFromCloud = false

            if (!hasPendingFav) {
                if (cloud?.isFavorite == true) {
                    effectiveFav = true
                    if (!localFav || localGroup.isEmpty()) {
                        favChangedFromCloud = true
                    }
                } else if (favListFetched) {
                    if (snap?.lastSyncedFavorite == true) {
                        effectiveFav = false
                        if (localFav) {
                            favChangedFromCloud = true
                        }
                    } else if (localFav) {
                        pushFav = true
                        effectiveFav = true
                    } else {
                        effectiveFav = false
                    }
                }
            }

            if (pushMainList != null) {
                remoteListPushes.add(yummyId to pushMainList)
            }
            if (pushFav) {
                remoteFavoritePushes.add(yummyId)
            }

            if (listChangedFromCloud || favChangedFromCloud) {
                pulledCount++
            }

            if (effectiveMainList == null && !effectiveFav) {
                localGroup.forEach { localDeleteKeys.add(it.compositeKey) }
                if (!hasPendingList && !hasPendingFav && snap != null) {
                    snapshotDeleteYummyIds.add(yummyId)
                }
            } else {
                val targetListType = (effectiveMainList ?: WatchListType.FAVORITE).name
                val targetFav = effectiveFav
                if (localGroup.isEmpty() && cloud != null) {
                    localUpserts.add(
                        LibraryAnimeEntity(
                            compositeKey = scopedKeyBuilder(profileId, YummyAnimeProvider.ID, yummyId),
                            providerId = YummyAnimeProvider.ID,
                            animeId = yummyId,
                            title = cloud.item.title,
                            posterUrl = cloud.item.posterUrl,
                            year = cloud.item.year,
                            rating = cloud.item.rating,
                            listType = targetListType,
                            isFavorite = targetFav,
                            updatedAtMs = nowMs,
                            profileId = profileId,
                        ),
                    )
                } else if (localGroup.isNotEmpty()) {
                    val needsLocalUpdate = localGroup.any { entry ->
                        entry.listType != targetListType ||
                            entry.isFavorite != targetFav ||
                            (entry.posterUrl.isBlank() && !cloud?.item?.posterUrl.isNullOrBlank())
                    }
                    if (needsLocalUpdate) {
                        for (entry in localGroup) {
                            localUpserts.add(
                                entry.copy(
                                    title = entry.title.ifBlank { cloud?.item?.title.orEmpty() },
                                    posterUrl = entry.posterUrl.ifBlank { cloud?.item?.posterUrl.orEmpty() },
                                    year = entry.year ?: cloud?.item?.year,
                                    rating = entry.rating ?: cloud?.item?.rating,
                                    listType = targetListType,
                                    isFavorite = targetFav,
                                    updatedAtMs = if (listChangedFromCloud || favChangedFromCloud) nowMs else entry.updatedAtMs,
                                ),
                            )
                        }
                    }
                }

                // Snapshot records only the state currently confirmed on cloud (or preserved from previous snapshot
                // when a field was not fetched / has a pending mutation / is awaiting push confirmation).
                val confirmedMainList = when {
                    hasPendingList -> snap?.lastSyncedListType
                    pushMainList != null -> snap?.lastSyncedListType
                    cloud?.mainList != null -> cloud.mainList.name
                    allMainListsFetched -> null
                    else -> snap?.lastSyncedListType
                }
                val confirmedFav = when {
                    hasPendingFav -> snap?.lastSyncedFavorite ?: false
                    pushFav -> snap?.lastSyncedFavorite ?: false
                    cloud?.isFavorite == true -> true
                    favListFetched -> false
                    else -> snap?.lastSyncedFavorite ?: false
                }
                if (confirmedMainList != null || confirmedFav) {
                    snapshotUpserts.add(
                        YummySyncSnapshotEntity(
                            profileId = profileId,
                            yummyAnimeId = yummyId,
                            lastSyncedListType = confirmedMainList,
                            lastSyncedFavorite = confirmedFav,
                            syncedAtMs = nowMs,
                        ),
                    )
                }
            }
        }

        return ReconciledLibraryPlan(
            localUpserts = localUpserts,
            localDeleteKeys = localDeleteKeys.toList(),
            remoteListPushes = remoteListPushes,
            remoteFavoritePushes = remoteFavoritePushes,
            snapshotUpserts = snapshotUpserts,
            snapshotDeleteYummyIds = snapshotDeleteYummyIds,
            pulledCount = pulledCount,
        )
    }
}
