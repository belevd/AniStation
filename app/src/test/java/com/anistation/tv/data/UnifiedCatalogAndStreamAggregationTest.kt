package com.anistation.tv.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.UnifiedCatalogLogic
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.testing.FakeAnimeProvider
import com.anistation.tv.testing.TestTvHarness
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class UnifiedCatalogAndStreamAggregationTest {

    @Test
    fun unifiedHomeSectionsDeduplicateAcrossProvidersAndEnrichMetadata() {
        val yummyFrieren = AnimeItem(
            providerId = YummyAnimeProvider.ID,
            id = "4242",
            title = "Провожающая в последний путь Фрирен",
            posterUrl = "https://yummy/frieren.jpg",
            year = 2023,
            shikimoriId = 52991,
            anilibriaAlias = "sousou-no-frieren",
        )
        val libriaFrieren = AnimeItem(
            providerId = AniLibriaProvider.ID,
            id = "9001",
            title = "Провожающая в последний путь Фрирен",
            originalTitle = "Sousou no Frieren",
            rating = 9.3,
            anilibriaAlias = "sousou-no-frieren",
        )
        val shikiFrieren = AnimeItem(
            providerId = ShikimoriProvider.ID,
            id = "52991",
            title = "Фрирен",
            genres = listOf("Фэнтези", "Приключения"),
            shikimoriId = 52991,
        )
        val libriaSolo = AnimeItem(
            providerId = AniLibriaProvider.ID,
            id = "9002",
            title = "Поднятие уровня в одиночку",
            shikimoriId = 52299,
        )

        val rawSections = listOf(
            CatalogSection("shiki_popular", "Популярное на Shikimori", null, ShikimoriProvider.ID, listOf(shikiFrieren)),
            CatalogSection("libria_popular", "Популярное на AniLibria", null, AniLibriaProvider.ID, listOf(libriaFrieren, libriaSolo)),
            CatalogSection("yummy_popular", "Популярное на YummyAnime", null, YummyAnimeProvider.ID, listOf(yummyFrieren)),
        )

        val unified = UnifiedCatalogLogic.buildUnifiedHomeSections(rawSections)
        assertEquals(1, unified.size)
        val popular = unified.first()
        assertEquals("unified_popular", popular.id)
        assertEquals("Популярное сейчас", popular.title)
        assertEquals(2, popular.items.size)

        val frierenMerged = popular.items.first { it.shikimoriId == 52991 }
        assertEquals("Primary navigation target should prefer YummyAnime", YummyAnimeProvider.ID, frierenMerged.providerId)
        assertEquals("4242", frierenMerged.id)
        assertEquals("Sousou no Frieren", frierenMerged.originalTitle)
        assertEquals(9.3, frierenMerged.rating!!, 0.001)
        assertEquals(listOf("Фэнтези", "Приключения"), frierenMerged.genres)
        assertEquals("sousou-no-frieren", frierenMerged.anilibriaAlias)
    }

    @Test
    fun unifiedSearchAndScheduleDeduplicateDuplicatesAcrossSources() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val yummy = FakeAnimeProvider(id = YummyAnimeProvider.ID, displayName = "YummyAnime")
        val libria = FakeAnimeProvider(id = AniLibriaProvider.ID, displayName = "AniLibria")

        val yummyItem = AnimeItem(
            providerId = YummyAnimeProvider.ID,
            id = "y-jjk",
            title = "Магическая битва",
            shikimoriId = 40748,
            anilibriaAlias = "jujutsu-kaisen",
        )
        val libriaItem = AnimeItem(
            providerId = AniLibriaProvider.ID,
            id = "l-jjk",
            title = "Магическая битва",
            originalTitle = "Jujutsu Kaisen",
            anilibriaAlias = "jujutsu-kaisen",
        )
        val libriaOnly = AnimeItem(
            providerId = AniLibriaProvider.ID,
            id = "l-solo",
            title = "Поднятие уровня в одиночку",
            shikimoriId = 52299,
        )

        yummy.catalogItems = listOf(yummyItem)
        libria.catalogItems = listOf(libriaItem, libriaOnly)
        yummy.scheduleEntries = listOf(ScheduleEntry(dayOfWeek = 1, item = yummyItem, nextEpisodeNumber = null))
        libria.scheduleEntries = listOf(
            ScheduleEntry(dayOfWeek = 1, item = libriaItem, nextEpisodeNumber = 14),
            ScheduleEntry(dayOfWeek = 1, item = libriaOnly, nextEpisodeNumber = 7),
        )

        TestTvHarness(context, primaryProvider = yummy, extraProviders = listOf(libria)).use { harness ->
            val search = harness.repository.searchUnified("Магическая")
            assertEquals(1, search.unifiedItems.size)
            assertEquals(YummyAnimeProvider.ID, search.unifiedItems.first().providerId)
            assertEquals("Jujutsu Kaisen", search.unifiedItems.first().originalTitle)

            val schedule = harness.repository.loadSchedule()
            val monday = schedule[1].orEmpty()
            assertEquals("Monday schedule should collapse duplicate JJK across Yummy + AniLibria", 2, monday.size)
            val jjkEntry = monday.first { it.item.shikimoriId == 40748 }
            assertEquals(YummyAnimeProvider.ID, jjkEntry.item.providerId)
            assertEquals("Next episode hint from AniLibria must survive dedup", 14, jjkEntry.nextEpisodeNumber)
        }
    }

    @Test
    fun unifiedCatalogAutomaticallyFallsBackWhenPrimaryProviderFails() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val failingYummy = object : AnimeProvider by FakeAnimeProvider(id = YummyAnimeProvider.ID, displayName = "YummyAnime") {
            override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> {
                throw IOException("Yummy temporarily unreachable")
            }
        }
        val healthyLibria = FakeAnimeProvider(id = AniLibriaProvider.ID, displayName = "AniLibria")

        TestTvHarness(context).use { harness ->
            val repo = AnimeRepository(
                registry = ProviderRegistry(listOf(failingYummy, healthyLibria)),
                db = harness.database,
                settingsStore = harness.settingsStore,
            )
            val page = repo.loadUnifiedCatalog(page = 0, filter = CatalogFilter())
            assertTrue("Should transparently fall back to AniLibria", page.usedFallback)
            assertEquals(AniLibriaProvider.ID, page.sourceProviderId)
            assertTrue(page.items.isNotEmpty())
        }
    }

    @Test
    fun aggregatedStreamsMergeAniLibriaHlsIntoYummyCardAndRouteResolveStreamCorrectly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()

        val yummyFrieren = AnimeItem(
            providerId = YummyAnimeProvider.ID,
            id = "y-4242",
            title = "Провожающая в последний путь Фрирен",
            shikimoriId = 52991,
            anilibriaAlias = "sousou-no-frieren",
        )
        val libriaFrieren = AnimeItem(
            providerId = AniLibriaProvider.ID,
            id = "l-9001",
            title = "Провожающая в последний путь Фрирен",
            anilibriaAlias = "sousou-no-frieren",
        )

        val yummyEp = EpisodeSource(
            id = "y_ep1",
            numberSort = 1.0,
            numberLabel = "1",
            iframeUrl = "https://kodik.example/ep1",
            translationName = "Студийная Банда",
            playerName = "Kodik",
        )
        val libriaEp = EpisodeSource(
            id = "l_ep1",
            numberSort = 1.0,
            numberLabel = "1",
            directStreams = listOf(
                VideoStream("1080p", 1080, "https://anilibria.example/frieren_1_1080.m3u8", isHls = true),
            ),
            translationName = "AniLibria",
            playerName = "Прямой HLS",
        )

        var resolvedByProvider: String? = null
        val yummyProvider = object : AnimeProvider by FakeAnimeProvider(id = YummyAnimeProvider.ID, displayName = "YummyAnime") {
            override suspend fun getAnimeDetails(animeId: String): AnimeDetails = AnimeDetails(
                item = yummyFrieren,
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "yummy::banda",
                        translationName = "Студийная Банда",
                        playerName = "Kodik",
                        episodes = listOf(yummyEp),
                        maxQualityHint = "720p",
                    ),
                ),
            )

            override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
                resolvedByProvider = YummyAnimeProvider.ID
                return StreamResolution.Direct(
                    listOf(VideoStream("720p", 720, "https://kodik.example/720.m3u8", isHls = true)),
                )
            }
        }
        val libriaProvider = object : AnimeProvider by FakeAnimeProvider(id = AniLibriaProvider.ID, displayName = "AniLibria") {
            override suspend fun findByExternalIds(
                shikimoriId: Int?,
                anilibriaAlias: String?,
                title: String,
            ): AnimeItem? = if (anilibriaAlias == "sousou-no-frieren") libriaFrieren else null

            override suspend fun getAnimeDetails(animeId: String): AnimeDetails = AnimeDetails(
                item = libriaFrieren,
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "anilibria::hls",
                        translationName = "AniLibria",
                        playerName = "Прямой HLS",
                        episodes = listOf(libriaEp),
                        maxQualityHint = "1080p",
                    ),
                ),
                trailerUrl = "https://www.youtube.com/watch?v=test123",
            )

            override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
                resolvedByProvider = AniLibriaProvider.ID
                return StreamResolution.Direct(episode.directStreams)
            }
        }

        TestTvHarness(context).use { harness ->
            val repo = AnimeRepository(
                registry = ProviderRegistry(listOf(yummyProvider, libriaProvider)),
                db = harness.database,
                settingsStore = harness.settingsStore,
            )
            val details = repo.getAnimeDetails(YummyAnimeProvider.ID, "y-4242")
            val enrichment = repo.loadAggregatedStreams(details)

            assertEquals(listOf(YummyAnimeProvider.ID, AniLibriaProvider.ID), enrichment.connectedProviderIds)
            assertEquals("https://www.youtube.com/watch?v=test123", enrichment.trailerUrl)

            val mergedGroups = UnifiedCatalogLogic.mergeEpisodeGroups(details.episodeGroups, enrichment.extraGroups)
            assertEquals("Merged groups must include both AniLibria HLS and Yummy Kodik", 2, mergedGroups.size)

            val libriaGroup = mergedGroups.firstOrNull { it.sourceProviderId == AniLibriaProvider.ID }
            val yummyGroup = mergedGroups.firstOrNull { it.sourceProviderId == YummyAnimeProvider.ID }
            assertNotNull(libriaGroup)
            assertNotNull(yummyGroup)

            // Resolving AniLibria episode from a YummyAnime-opened card must return its direct 1080p stream!
            val libriaRes = repo.resolveStream(YummyAnimeProvider.ID, libriaGroup!!.episodes.first())
            assertTrue(libriaRes is StreamResolution.Direct)
            assertEquals(1080, (libriaRes as StreamResolution.Direct).streams.first().qualityRank)

            // Resolving Yummy episode routes through YummyAnimeProvider
            val yummyRes = repo.resolveStream(AniLibriaProvider.ID, yummyGroup!!.episodes.first())
            assertTrue(yummyRes is StreamResolution.Direct)
            assertEquals(YummyAnimeProvider.ID, resolvedByProvider)

            // Identity link was automatically recorded for both providers under shiki:52991!
            assertEquals("shiki:52991", harness.database.animeIdentityDao().getLink(AniLibriaProvider.ID, "l-9001")?.canonicalId)
            assertEquals("shiki:52991", harness.database.animeIdentityDao().getLink(YummyAnimeProvider.ID, "y-4242")?.canonicalId)
        }
    }
}
