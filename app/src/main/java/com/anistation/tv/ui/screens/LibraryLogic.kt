package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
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

    fun countWithNewEpisodes(
        tab: LibraryTabSelection,
        history: List<AnimeWatchStateEntity>,
        allLibrary: List<LibraryAnimeEntity>,
        watchStateByKey: Map<String, AnimeWatchStateEntity>,
    ): Int = if (tab == LibraryTabSelection.HISTORY) {
        history.count { it.newEpisodesCount > 0 }
    } else {
        allLibrary.count { entry ->
            matchesTab(entry, tab) && (watchStateByKey[entry.compositeKey]?.newEpisodesCount ?: 0) > 0
        }
    }

    fun filterAndSortHistory(
        history: List<AnimeWatchStateEntity>,
        libraryByKey: Map<String, LibraryAnimeEntity>,
        sort: LibrarySort,
        onlyWithNewEpisodes: Boolean,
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
                    libraryByKey[it.compositeKey]?.rating?.takeIf { r -> r > 0.0 } ?: Double.NEGATIVE_INFINITY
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
    ): List<LibraryAnimeEntity> {
        if (tab == LibraryTabSelection.HISTORY) return emptyList()
        val filtered = allLibrary.filter { entry ->
            matchesTab(entry, tab) && (
                !onlyWithNewEpisodes ||
                    (watchStateByKey[entry.compositeKey]?.newEpisodesCount ?: 0) > 0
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
