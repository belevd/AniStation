package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.navigation.LibrarySort
import com.anistation.tv.ui.navigation.LibraryTabSelection
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryLogicTest {

    private fun watchState(
        id: String,
        title: String,
        updatedAtMs: Long,
        newEpisodesCount: Int = 0,
    ) = AnimeWatchStateEntity(
        compositeKey = "yummy:$id",
        providerId = "yummy",
        animeId = id,
        title = title,
        posterUrl = "",
        lastEpisodeId = "${id}_1",
        lastEpisodeNumber = "1",
        lastEpisodeSort = 1.0,
        lastTranslationName = "AniLibria",
        lastPlayerName = "Kodik",
        lastRemoteVideoId = null,
        positionMs = 60_000L,
        durationMs = 1_440_000L,
        isCompleted = false,
        updatedAtMs = updatedAtMs,
        knownEpisodesCount = 12,
        newEpisodesCount = newEpisodesCount,
    )

    private fun libraryItem(
        id: String,
        title: String,
        listType: WatchListType,
        rating: Double?,
        updatedAtMs: Long,
        isFavorite: Boolean = listType == WatchListType.FAVORITE,
    ) = LibraryAnimeEntity(
        compositeKey = "yummy:$id",
        providerId = "yummy",
        animeId = id,
        title = title,
        posterUrl = "",
        year = 2024,
        rating = rating,
        listType = listType.name,
        isFavorite = isFavorite,
        updatedAtMs = updatedAtMs,
    )

    @Test
    fun computeTabCounts_countsAllListsAndFavoritesIncludingCrossListedFavorites() {
        val history = listOf(
            watchState("a", "Атака титанов", 100L),
            watchState("b", "Блич", 200L),
        )
        val library = listOf(
            libraryItem("a", "Атака титанов", WatchListType.WATCHING, 9.0, 100L, isFavorite = true),
            libraryItem("b", "Блич", WatchListType.WATCHING, 8.2, 200L, isFavorite = false),
            libraryItem("c", "Ван-Пис", WatchListType.PLANNED, 8.9, 300L, isFavorite = false),
            libraryItem("d", "Доктор Стоун", WatchListType.COMPLETED, 8.5, 400L, isFavorite = false),
            libraryItem("e", "Евангелион", WatchListType.DROPPED, 7.9, 500L, isFavorite = false),
            libraryItem("f", "Фрирен", WatchListType.FAVORITE, 9.3, 600L, isFavorite = true),
        )

        val counts = LibraryLogic.computeTabCounts(history, library)
        assertEquals(2, counts[LibraryTabSelection.HISTORY])
        assertEquals(2, counts[LibraryTabSelection.WATCHING])
        assertEquals(1, counts[LibraryTabSelection.PLANNED])
        assertEquals(1, counts[LibraryTabSelection.COMPLETED])
        assertEquals(1, counts[LibraryTabSelection.DROPPED])
        assertEquals(2, counts[LibraryTabSelection.FAVORITE])
    }

    @Test
    fun filterAndSortLibrary_supportsRecentRatingTitleAndNewEpisodesFilter() {
        val library = listOf(
            libraryItem("b", "Ван-Пис", WatchListType.WATCHING, rating = 8.9, updatedAtMs = 100L),
            libraryItem("a", "Атака титанов", WatchListType.WATCHING, rating = 9.4, updatedAtMs = 300L),
            libraryItem("c", "Магическая битва", WatchListType.WATCHING, rating = null, updatedAtMs = 400L),
        )
        val watchStates = mapOf(
            "yummy:b" to watchState("b", "Ван-Пис", 100L, newEpisodesCount = 3),
            "yummy:a" to watchState("a", "Атака титанов", 300L, newEpisodesCount = 0),
        )

        val byRecent = LibraryLogic.filterAndSortLibrary(
            tab = LibraryTabSelection.WATCHING,
            allLibrary = library,
            watchStateByKey = watchStates,
            sort = LibrarySort.RECENT,
            onlyWithNewEpisodes = false,
        )
        assertEquals(listOf("c", "a", "b"), byRecent.map { it.animeId })

        val byRating = LibraryLogic.filterAndSortLibrary(
            tab = LibraryTabSelection.WATCHING,
            allLibrary = library,
            watchStateByKey = watchStates,
            sort = LibrarySort.RATING,
            onlyWithNewEpisodes = false,
        )
        assertEquals(listOf("a", "b", "c"), byRating.map { it.animeId })

        val byTitle = LibraryLogic.filterAndSortLibrary(
            tab = LibraryTabSelection.WATCHING,
            allLibrary = library,
            watchStateByKey = watchStates,
            sort = LibrarySort.TITLE,
            onlyWithNewEpisodes = false,
        )
        assertEquals(listOf("a", "b", "c"), byTitle.map { it.animeId })

        val onlyNew = LibraryLogic.filterAndSortLibrary(
            tab = LibraryTabSelection.WATCHING,
            allLibrary = library,
            watchStateByKey = watchStates,
            sort = LibrarySort.RECENT,
            onlyWithNewEpisodes = true,
        )
        assertEquals(listOf("b"), onlyNew.map { it.animeId })
        assertEquals(
            1,
            LibraryLogic.countWithNewEpisodes(LibraryTabSelection.WATCHING, emptyList(), library, watchStates),
        )
    }

    @Test
    fun filterAndSortHistory_sortsAndFiltersNewEpisodesAccurately() {
        val history = listOf(
            watchState("b", "Ван-Пис", updatedAtMs = 500L, newEpisodesCount = 2),
            watchState("a", "Атака титанов", updatedAtMs = 200L, newEpisodesCount = 0),
            watchState("c", "Блич", updatedAtMs = 400L, newEpisodesCount = 1),
        )
        val libraryByKey = mapOf(
            "yummy:a" to libraryItem("a", "Атака титанов", WatchListType.WATCHING, rating = 9.5, updatedAtMs = 200L),
            "yummy:b" to libraryItem("b", "Ван-Пис", WatchListType.WATCHING, rating = 8.8, updatedAtMs = 500L),
        )

        val byRating = LibraryLogic.filterAndSortHistory(
            history = history,
            libraryByKey = libraryByKey,
            sort = LibrarySort.RATING,
            onlyWithNewEpisodes = false,
        )
        assertEquals(listOf("a", "b", "c"), byRating.map { it.animeId })

        val byTitleOnlyNew = LibraryLogic.filterAndSortHistory(
            history = history,
            libraryByKey = libraryByKey,
            sort = LibrarySort.TITLE,
            onlyWithNewEpisodes = true,
        )
        assertEquals(listOf("c", "b"), byTitleOnlyNew.map { it.animeId })
    }
}
