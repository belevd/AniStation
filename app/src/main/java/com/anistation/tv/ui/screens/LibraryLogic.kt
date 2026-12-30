package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.navigation.LibrarySort
import com.anistation.tv.ui.navigation.LibraryTabSelection
import java.util.Locale

/**
 * Pure filtering, sorting, and tab counting helpers for [LibraryScreen].
 */
object LibraryLogic {

    fun matchesTab(entry: LibraryAnimeEntity, tab: LibraryTabSelection): Boolean = when (tab) {
        LibraryTabSelection.HISTORY -> false
        LibraryTabSelection.WATCHING -> entry.listType == WatchListType.WATCHING.name
        LibraryTabSelection.PLANNED -> entry.listType == WatchListType.PLANNED.name
        LibraryTabSelection.COMPLETED -> entry.listType == WatchListType.COMPLETED.name
        LibraryTabSelection.DROPPED -> entry.listType == WatchListType.DROPPED.name
        LibraryTabSelection.FAVORITE -> entry.isFavorite || entry.listType == WatchListType.FAVORITE.name
    }

    fun computeTabCounts(
        history: List<AnimeWatchStateEntity>,
        allLibrary: List<LibraryAnimeEntity>,
    ): Map<LibraryTabSelection, Int> = buildMap {
        put(LibraryTabSelection.HISTORY, history.size)
        for (tab in LibraryTabSelection.entries) {
            if (tab != LibraryTabSelection.HISTORY) {
                put(tab, allLibrary.count { matchesTab(it, tab) })
            }
        }
    }

    private fun isPreferredWatchState(
        candidate: AnimeWatchStateEntity,
        existing: AnimeWatchStateEntity,
    ): Boolean {
        val candidateHasNew = candidate.newEpisodesCount > 0
        val existingHasNew = existing.newEpisodesCount > 0
        if (candidateHasNew != existingHasNew) return candidateHasNew
        if (candidate.newEpisodesCount != existing.newEpisodesCount) {
            return candidate.newEpisodesCount > existing.newEpisodesCount
        }
        if (candidate.updatedAtMs != existing.updatedAtMs) {
            return candidate.updatedAtMs > existing.updatedAtMs
        }
        return candidate.compositeKey < existing.compositeKey
    }

    private fun isPreferredLibraryEntry(
        candidate: LibraryAnimeEntity,
        existing: LibraryAnimeEntity,
    ): Boolean {
        if (candidate.updatedAtMs != existing.updatedAtMs) {
            return candidate.updatedAtMs > existing.updatedAtMs
        }
        if (candidate.isFavorite != existing.isFavorite) return candidate.isFavorite
        val candRating = candidate.rating ?: -1.0
        val existRating = existing.rating ?: -1.0
        if (candRating != existRating) return candRating > existRating
        return candidate.compositeKey < existing.compositeKey
    }

    fun indexWatchStatesByCanonicalOrKey(
        watchStates: List<AnimeWatchStateEntity>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): Map<String, AnimeWatchStateEntity> = buildMap {
        for (ws in watchStates) {
            put(ws.compositeKey, ws)
            val cid = AnimeIdentityLogic.lookupCanonicalId(
                providerId = ws.providerId,
                animeId = ws.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = ws.compositeKey,
            )
            val prev = get(cid)
            if (prev == null || isPreferredWatchState(ws, prev)) {
                put(cid, ws)
            }
        }
    }

    fun indexLibraryByCanonicalOrKey(
        library: List<LibraryAnimeEntity>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): Map<String, LibraryAnimeEntity> = buildMap {
        for (entry in library) {
            put(entry.compositeKey, entry)
            val cid = AnimeIdentityLogic.lookupCanonicalId(
                providerId = entry.providerId,
                animeId = entry.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = entry.compositeKey,
            )
            val prev = get(cid)
            if (prev == null || isPreferredLibraryEntry(entry, prev)) {
                put(cid, entry)
            }
        }
    }

    fun findWatchState(
        entry: LibraryAnimeEntity,
        watchStateIndex: Map<String, AnimeWatchStateEntity>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): AnimeWatchStateEntity? = watchStateIndex[entry.compositeKey]
        ?: watchStateIndex[
            AnimeIdentityLogic.lookupCanonicalId(
                providerId = entry.providerId,
                animeId = entry.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = entry.compositeKey,
            ),
        ]

    fun findLibraryEntry(
        state: AnimeWatchStateEntity,
        libraryIndex: Map<String, LibraryAnimeEntity>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): LibraryAnimeEntity? = libraryIndex[state.compositeKey]
        ?: libraryIndex[
            AnimeIdentityLogic.lookupCanonicalId(
                providerId = state.providerId,
                animeId = state.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = state.compositeKey,
            ),
        ]

    fun countWithNewEpisodes(
        tab: LibraryTabSelection,
        history: List<AnimeWatchStateEntity>,
        allLibrary: List<LibraryAnimeEntity>,
        watchStateByKey: Map<String, AnimeWatchStateEntity>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): Int = if (tab == LibraryTabSelection.HISTORY) {
        history.count { it.newEpisodesCount > 0 }
    } else {
        allLibrary.count { entry ->
            matchesTab(entry, tab) &&
                (findWatchState(entry, watchStateByKey, canonicalByProviderKey)?.newEpisodesCount ?: 0) > 0
        }
    }

    fun filterAndSortHistory(
        history: List<AnimeWatchStateEntity>,
        libraryByKey: Map<String, LibraryAnimeEntity>,
        sort: LibrarySort,
        onlyWithNewEpisodes: Boolean,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): List<AnimeWatchStateEntity> {
        val filtered = if (onlyWithNewEpisodes) {
            history.filter { it.newEpisodesCount > 0 }
        } else {
            history
        }
        return when (sort) {
            LibrarySort.RECENT -> filtered.sortedByDescending { it.updatedAtMs }
            LibrarySort.RATING -> filtered.sortedWith(
                compareByDescending<AnimeWatchStateEntity> {
                    findLibraryEntry(it, libraryByKey, canonicalByProviderKey)?.rating
                        ?.takeIf { r -> r > 0.0 } ?: Double.NEGATIVE_INFINITY
                }.thenByDescending { it.updatedAtMs },
            )
            LibrarySort.TITLE -> filtered.sortedWith(
                compareBy<AnimeWatchStateEntity> { it.title.trim().lowercase(Locale.ROOT) }
                    .thenByDescending { it.updatedAtMs },
            )
        }
    }

    fun filterAndSortLibrary(
        tab: LibraryTabSelection,
        allLibrary: List<LibraryAnimeEntity>,
        watchStateByKey: Map<String, AnimeWatchStateEntity>,
        sort: LibrarySort,
        onlyWithNewEpisodes: Boolean,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): List<LibraryAnimeEntity> {
        if (tab == LibraryTabSelection.HISTORY) return emptyList()
        val filtered = allLibrary.filter { entry ->
            matchesTab(entry, tab) && (
                !onlyWithNewEpisodes ||
                    (findWatchState(entry, watchStateByKey, canonicalByProviderKey)?.newEpisodesCount ?: 0) > 0
                )
        }
        return when (sort) {
            LibrarySort.RECENT -> filtered.sortedByDescending { it.updatedAtMs }
            LibrarySort.RATING -> filtered.sortedWith(
                compareByDescending<LibraryAnimeEntity> {
                    it.rating?.takeIf { r -> r > 0.0 } ?: Double.NEGATIVE_INFINITY
                }.thenByDescending { it.updatedAtMs },
            )
            LibrarySort.TITLE -> filtered.sortedWith(
                compareBy<LibraryAnimeEntity> { it.title.trim().lowercase(Locale.ROOT) }
                    .thenByDescending { it.updatedAtMs },
            )
        }
    }
}
