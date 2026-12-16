package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.WatchListType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHeroLogicTest {

    private fun watchState(
        providerId: String,
        animeId: String,
        title: String,
        lastEp: Int,
        known: Int,
        newCount: Int,
        updatedAt: Long,
        dismissed: Boolean = false,
        seriesCompleted: Boolean = false,
    ) = AnimeWatchStateEntity(
        compositeKey = "$providerId:$animeId",
        providerId = providerId,
        animeId = animeId,
        title = title,
        posterUrl = "",
        lastEpisodeId = "${animeId}_$lastEp",
        lastEpisodeNumber = lastEp.toString(),
        lastEpisodeSort = lastEp.toDouble(),
        lastTranslationName = "AniLibria",
        lastPlayerName = "Kodik",
        lastRemoteVideoId = null,
        positionMs = 1_400_000L,
        durationMs = 1_440_000L,
        isCompleted = true,
        updatedAtMs = updatedAt,
        knownEpisodesCount = known,
        newEpisodesCount = newCount,
        isSeriesCompleted = seriesCompleted,
        isDismissedFromContinueWatching = dismissed,
    )

    @Test
    fun buildHeroSlides_prioritizesNewEpisodesExcludesWatchedDroppedWatchingAndDeduplicates() {
        val jjk = AnimeItem("yummy", "jjk", "Магическая битва")
        val bleach = AnimeItem("yummy", "bleach", "Блич")
        val frieren = AnimeItem("yummy", "frieren", "Фрирен")
        val dandadan = AnimeItem("yummy", "dandadan", "Дандадан")
        val solo = AnimeItem("anilibria", "solo", "Поднятие уровня в одиночку")
        val frierenDup = AnimeItem("anilibria", "frieren-lib", "Фрирен") // same title, different provider
        val dropped = AnimeItem("yummy", "dropped", "Брошенный тайтл")
        val completed = AnimeItem("yummy", "completed", "Просмотренный тайтл")
        val planned = AnimeItem("yummy", "planned", "Запланированный тайтл")

        val continueWatching = listOf(
            watchState("yummy", "jjk", "Магическая битва", lastEp = 10, known = 10, newCount = 2, updatedAt = 500L),
            watchState("yummy", "bleach", "Блич", lastEp = 20, known = 20, newCount = 0, updatedAt = 400L),
        )
        val allWatchStates = continueWatching + listOf(
            watchState("yummy", "completed", "Просмотренный тайтл", lastEp = 12, known = 12, newCount = 0, updatedAt = 300L, seriesCompleted = true),
        )
        val allLibrary = listOf(
            LibraryAnimeEntity("yummy:dropped", "yummy", "dropped", "Брошенный тайтл", "", null, null, WatchListType.DROPPED.name, false, 100L),
            LibraryAnimeEntity("yummy:planned", "yummy", "planned", "Запланированный тайтл", "", null, null, WatchListType.PLANNED.name, false, 100L),
        )
        val sections = listOf(
            CatalogSection("sec1", "Yummy", null, "yummy", listOf(jjk, bleach, frieren, dropped, planned)),
            CatalogSection("sec2", "Libria", null, "anilibria", listOf(solo, frierenDup, dandadan, completed)),
        )

        val slides = HomeHeroLogic.buildHeroSlides(
            selectedProviderFilter = null,
            continueWatching = continueWatching,
            allWatchStates = allWatchStates,
            allLibrary = allLibrary,
            sections = sections,
        )

        // Slide 0 must be NewEpisode for jjk (+2 нов. -> ep 12)
        val first = slides.first() as HeroSlide.NewEpisode
        assertEquals("yummy:jjk", first.key)
        assertEquals(2, first.newEpisodesCount)
        assertEquals(12, first.nextEpisodeNumber)

        // Remaining slides are interleaved recommendations without duplicates, watching, dropped, or completed; PLANNED stays eligible!
        // Note: sec2[1] (frierenDup) is encountered before sec1[2] (frieren), so frieren is deduplicated out.
        val keys = slides.map { it.key }
        assertEquals(listOf("yummy:jjk", "anilibria:solo", "anilibria:frieren-lib", "yummy:dandadan", "yummy:planned"), keys)
        assertFalse("Duplicate title from yummy should be deduplicated", "yummy:frieren" in keys)
    }

    @Test
    fun buildHeroSlides_respectsProviderFilterAndTargetLimit() {
        val itemsYummy = (1..10).map { AnimeItem("yummy", "y_$it", "Yummy $it") }
        val itemsLibria = (1..10).map { AnimeItem("anilibria", "l_$it", "Libria $it") }
        val sections = listOf(
            CatalogSection("s1", "Y", null, "yummy", itemsYummy),
            CatalogSection("s2", "L", null, "anilibria", itemsLibria),
        )

        val libriaSlides = HomeHeroLogic.buildHeroSlides(
            selectedProviderFilter = "anilibria",
            continueWatching = listOf(
                watchState("yummy", "y_1", "Yummy 1", 1, 1, 1, 100L),
            ),
            allWatchStates = emptyList(),
            allLibrary = emptyList(),
            sections = sections,
        )

        assertEquals(HomeHeroLogic.MAX_SLIDES, libriaSlides.size)
        assertTrue(libriaSlides.all { it.item.providerId == "anilibria" })
    }

    @Test
    fun shouldAutoRotateHero_pausesOnFocusDialogScrollOrSingleSlide() {
        assertTrue(
            HomeHeroLogic.shouldAutoRotateHero(
                slideCount = 4,
                heroHasFocus = false,
                isTopLayer = true,
                isBannerVisible = true,
                hasOpenDialog = false,
            ),
        )
        assertFalse(HomeHeroLogic.shouldAutoRotateHero(1, false, true, true, false))
        assertFalse(HomeHeroLogic.shouldAutoRotateHero(4, true, true, true, false))
        assertFalse(HomeHeroLogic.shouldAutoRotateHero(4, false, false, true, false))
        assertFalse(HomeHeroLogic.shouldAutoRotateHero(4, false, true, false, false))
        assertFalse(HomeHeroLogic.shouldAutoRotateHero(4, false, true, true, true))

        assertEquals(1, HomeHeroLogic.nextSlideIndex(0, 4))
        assertEquals(0, HomeHeroLogic.nextSlideIndex(3, 4))
        assertEquals(3, HomeHeroLogic.prevSlideIndex(0, 4))
    }
}
