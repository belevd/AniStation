package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.recommendation.RecommendationItem
import com.anistation.tv.domain.recommendation.RecommendationReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ScreensaverLogicTest {

    private fun anime(
        id: String,
        providerId: String = "yummy",
        title: String = "Anime $id",
        posterUrl: String = "https://img.example/$id-poster.jpg",
        backdropUrl: String? = posterUrl,
        shikimoriId: Int? = null,
        rating: Double? = 8.7,
        year: Int? = 2025,
        genres: List<String> = listOf("Фэнтези", "Экшен"),
    ) = AnimeItem(
        providerId = providerId,
        id = id,
        title = title,
        posterUrl = posterUrl,
        backdropUrl = backdropUrl,
        shikimoriId = shikimoriId,
        rating = rating,
        year = year,
        genres = genres,
    )

    @Test
    fun `sanitizeTimeoutMinutes accepts allowed presets and defaults to 2 minutes`() {
        assertEquals(0, ScreensaverLogic.sanitizeTimeoutMinutes(0))
        assertEquals(1, ScreensaverLogic.sanitizeTimeoutMinutes(1))
        assertEquals(2, ScreensaverLogic.sanitizeTimeoutMinutes(2))
        assertEquals(3, ScreensaverLogic.sanitizeTimeoutMinutes(3))
        assertEquals(5, ScreensaverLogic.sanitizeTimeoutMinutes(5))
        assertEquals(2, ScreensaverLogic.sanitizeTimeoutMinutes(-1))
        assertEquals(2, ScreensaverLogic.sanitizeTimeoutMinutes(99))
    }

    @Test
    fun `isLandscapeArtwork classifies 16x9 as landscape and 2x3 poster as portrait`() {
        assertTrue(ScreensaverLogic.isLandscapeArtwork(1280f, 720f))
        assertTrue(ScreensaverLogic.isLandscapeArtwork(1920f, 1080f))
        assertTrue(ScreensaverLogic.isLandscapeArtwork(1000f, 750f))
        assertFalse(ScreensaverLogic.isLandscapeArtwork(600f, 900f))
        assertFalse(ScreensaverLogic.isLandscapeArtwork(500f, 500f))
        assertFalse(ScreensaverLogic.isLandscapeArtwork(0f, 720f))
        assertFalse(ScreensaverLogic.isLandscapeArtwork(Float.NaN, 720f))
    }

    @Test
    fun `shouldRunIdleTimer blocks player settings dialogs background and disabled mode`() {
        assertTrue(
            ScreensaverLogic.shouldRunIdleTimer(
                timeoutMinutes = 2,
                isAppResumed = true,
                hasWindowFocus = true,
                isScreensaverActive = false,
                isPlayerActive = false,
                isSettingsActive = false,
            ),
        )
        assertFalse(
            ScreensaverLogic.shouldRunIdleTimer(
                timeoutMinutes = 0,
                isAppResumed = true,
                hasWindowFocus = true,
                isScreensaverActive = false,
                isPlayerActive = false,
                isSettingsActive = false,
            ),
        )
        assertFalse(
            ScreensaverLogic.shouldRunIdleTimer(
                timeoutMinutes = 2,
                isAppResumed = true,
                hasWindowFocus = false, // dialog open
                isScreensaverActive = false,
                isPlayerActive = false,
                isSettingsActive = false,
            ),
        )
        assertFalse(
            ScreensaverLogic.shouldRunIdleTimer(
                timeoutMinutes = 2,
                isAppResumed = true,
                hasWindowFocus = true,
                isScreensaverActive = false,
                isPlayerActive = true,
                isSettingsActive = false,
            ),
        )
        assertFalse(
            ScreensaverLogic.shouldRunIdleTimer(
                timeoutMinutes = 2,
                isAppResumed = true,
                hasWindowFocus = true,
                isScreensaverActive = false,
                isPlayerActive = false,
                isSettingsActive = true,
            ),
        )
        assertFalse(
            ScreensaverLogic.shouldRunIdleTimer(
                timeoutMinutes = 2,
                isAppResumed = false,
                hasWindowFocus = true,
                isScreensaverActive = false,
                isPlayerActive = false,
                isSettingsActive = false,
            ),
        )
    }

    @Test
    fun `assignBalancedSides varies left and right with no run longer than 2`() {
        val sides = ScreensaverLogic.assignBalancedSides(40, random = Random(42))
        assertEquals(40, sides.size)
        assertTrue(sides.any { it == ScreensaverSide.ART_LEFT })
        assertTrue(sides.any { it == ScreensaverSide.ART_RIGHT })
        for (i in 2 until sides.size) {
            assertFalse(
                "Found 3 identical sides in a row at index $i",
                sides[i] == sides[i - 1] && sides[i - 1] == sides[i - 2],
            )
        }
    }

    @Test
    fun `buildSlidePool excludes completed and dropped titles via canonical id`() {
        val droppedItem = anime(id = "10", title = "Dropped Show", shikimoriId = 100)
        val completedItem = anime(id = "20", title = "Completed Show", shikimoriId = 200)
        val freshItem = anime(id = "30", title = "Fresh Adventure", shikimoriId = 300)

        val slides = ScreensaverLogic.buildSlidePool(
            mode = ScreensaverSourceMode.MIX,
            sections = listOf(
                CatalogSection(
                    id = "unified_popular",
                    title = "Популярное",
                    providerId = "unified",
                    items = listOf(droppedItem, completedItem, freshItem),
                ),
            ),
            recommendations = emptyList(),
            continueWatching = emptyList(),
            allWatchStates = listOf(
                AnimeWatchStateEntity(
                    compositeKey = "shiki:200",
                    providerId = "shikimori",
                    animeId = "200",
                    title = "Completed Show",
                    posterUrl = completedItem.posterUrl,
                    lastEpisodeId = "ep12",
                    lastEpisodeNumber = "12",
                    lastEpisodeSort = 12.0,
                    lastTranslationName = "AniLibria",
                    lastPlayerName = "HLS",
                    lastRemoteVideoId = null,
                    positionMs = 0L,
                    durationMs = 0L,
                    isCompleted = true,
                    isSeriesCompleted = true,
                    updatedAtMs = 1000L,
                ),
            ),
            allLibrary = listOf(
                LibraryAnimeEntity(
                    compositeKey = "yummy:10",
                    providerId = "yummy",
                    animeId = "10",
                    title = "Dropped Show",
                    posterUrl = droppedItem.posterUrl,
                    year = 2024,
                    rating = 7.5,
                    listType = WatchListType.DROPPED.name,
                    isFavorite = false,
                    updatedAtMs = 500L,
                ),
            ),
            canonicalByProviderKey = mapOf(
                "yummy:10" to "shiki:100",
                "yummy:20" to "shiki:200",
                "shikimori:200" to "shiki:200",
            ),
            random = Random(7),
        )

        assertEquals(listOf("yummy:30"), slides.map { it.key })
    }

    @Test
    fun `buildSlidePool prioritizes 16x9 landscape slides when at least 8 are available`() {
        val items = (1..12).map { i ->
            anime(id = i.toString(), title = "Title $i", shikimoriId = 1000 + i)
        }
        val extraShots = (1..9).associate { i ->
            "yummy:$i" to listOf("https://shiki.one/shots/$i-a.jpg", "https://shiki.one/shots/$i-b.jpg")
        }

        val slides = ScreensaverLogic.buildSlidePool(
            mode = ScreensaverSourceMode.MIX,
            sections = listOf(
                CatalogSection("unified_ongoing", "Сейчас выходят", null, "unified", items),
            ),
            recommendations = emptyList(),
            continueWatching = emptyList(),
            allWatchStates = emptyList(),
            allLibrary = emptyList(),
            extraScreenshotsByKey = extraShots,
            random = Random(123),
        )

        assertEquals(9, slides.size)
        assertTrue(slides.all { it.hasKnownLandscapeArt })
        assertTrue(slides.all { it.candidateBackdropUrls.size == 2 })
    }

    @Test
    fun `buildSlidePool keeps vertical fallback slides when fewer than 8 landscape titles exist`() {
        val withBackdrop = anime(
            id = "1",
            title = "Has Backdrop",
            backdropUrl = "https://cdn.example/1-wide.jpg",
        )
        val posterOnly = anime(id = "2", title = "Poster Only")

        val slides = ScreensaverLogic.buildSlidePool(
            mode = ScreensaverSourceMode.RECOMMENDATIONS,
            sections = emptyList(),
            recommendations = listOf(
                RecommendationItem(
                    canonicalId = "raw:yummy:1",
                    item = withBackdrop,
                    score = 0.9f,
                    reason = RecommendationReason.CommunityTaste,
                ),
                RecommendationItem(
                    canonicalId = "raw:yummy:2",
                    item = posterOnly,
                    score = 0.8f,
                    reason = RecommendationReason.TrendingForYou,
                ),
            ),
            continueWatching = emptyList(),
            allWatchStates = emptyList(),
            allLibrary = emptyList(),
            random = Random(1),
        )

        assertEquals(2, slides.size)
        assertTrue(slides.first().hasKnownLandscapeArt)
        assertEquals("https://cdn.example/1-wide.jpg", slides.first().primaryImageUrl)
        assertFalse(slides.last().hasKnownLandscapeArt)
        assertEquals(posterOnly.posterUrl, slides.last().primaryImageUrl)
    }

    @Test
    fun `resolveShikimoriId checks direct id, provider id, and canonical map`() {
        assertEquals(52991, ScreensaverLogic.resolveShikimoriId(anime(id = "1", shikimoriId = 52991)))
        assertEquals(16498, ScreensaverLogic.resolveShikimoriId(anime(id = "16498", providerId = "shikimori")))
        assertEquals(
            999,
            ScreensaverLogic.resolveShikimoriId(
                anime(id = "42", providerId = "anilibria"),
                canonicalByProviderKey = mapOf("anilibria:42" to "shiki:999"),
            ),
        )
        assertNull(ScreensaverLogic.resolveShikimoriId(anime(id = "42", providerId = "anilibria")))
    }

    @Test
    fun `buildMetadataLine formats rating year and up to two genres`() {
        val line = ScreensaverLogic.buildMetadataLine(
            anime(id = "1", rating = 9.14, year = 2023, genres = listOf("Фэнтези", "Приключения", "Драма")),
        )
        assertEquals("★ 9.1  •  2023  •  Фэнтези, Приключения", line)
    }
}
