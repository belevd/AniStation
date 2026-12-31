package com.anistation.tv.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.DohProvider
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.testing.FakeAnimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StartupOptimizationTest {

    @Test
    fun homeSectionsDiskCachePersistsValidatesKeyAndExpires() = runBlocking {
        val dir = Files.createTempDirectory("anistation-home-cache-test").toFile()
        try {
            val cache = HomeSectionsDiskCache(cacheDir = dir, maxAgeMs = 60_000L)
            val sections = FakeAnimeProvider.defaultSections("yummy")
            val t0 = 1_700_000_000_000L

            assertNull(cache.read("anilibria,yummy", nowMs = t0))

            cache.write("anilibria,yummy", sections, nowMs = t0)
            val loaded = cache.read("anilibria,yummy", nowMs = t0 + 10_000L)
            assertNotNull(loaded)
            assertEquals(sections.size, loaded!!.size)
            assertEquals(sections.first().items.first().title, loaded.first().items.first().title)

            // Different enabled providers signature -> cache miss
            assertNull(cache.read("yummy", nowMs = t0 + 10_000L))

            // Expired snapshot -> cache miss
            assertNull(cache.read("anilibria,yummy", nowMs = t0 + 61_000L))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun progressiveHomeLoadEmitsDiskSnapshotAndFastProviderBeforeSlowProvider() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val tempDir = Files.createTempDirectory("anistation-progressive-home-test").toFile()
        val dsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dataStore = PreferenceDataStoreFactory.create(scope = dsScope) {
                tempDir.resolve("prefs.preferences_pb")
            }
            val settingsStore = SettingsStore(dataStore)
            val cacheDir = tempDir.resolve("home_cache")

            // Seed disk cache first
            val diskCache = HomeSectionsDiskCache(cacheDir)
            val cachedSection = listOf(
                CatalogSection(
                    id = "cached_pop",
                    title = "Из кэша",
                    providerId = "yummy",
                    items = listOf(AnimeItem(providerId = "yummy", id = "c1", title = "Cached Anime")),
                ),
            )
            diskCache.write("anilibria,shikimori,yummy", cachedSection)

            val fastYummy = FakeAnimeProvider(id = "yummy")
            val slowShiki = object : AnimeProvider {
                override val id: String = "shikimori"
                override val displayName: String = "Slow Shiki"
                override val shortBadge: String = "SHIKI"
                override val description: String = "Slow test provider"
                override val accentColorHex: Long = 0xFF8B5CF6
                override suspend fun getHomeSections(): List<CatalogSection> {
                    delay(250L)
                    return listOf(
                        CatalogSection(
                            id = "shiki_top",
                            title = "Топ Shikimori",
                            providerId = "shikimori",
                            items = listOf(AnimeItem(providerId = "shikimori", id = "999", title = "Slow Title")),
                        ),
                    )
                }

                override suspend fun getCatalog(page: Int, filter: CatalogFilter) = emptyList<AnimeItem>()
                override suspend fun search(query: String, page: Int) = emptyList<AnimeItem>()
                override suspend fun getAnimeDetails(animeId: String) = error("unused")
                override suspend fun resolveStream(episode: EpisodeSource) = StreamResolution.Error("unused")
            }

            val repo = AnimeRepository(
                registry = ProviderRegistry(listOf(fastYummy, slowShiki)),
                db = db,
                settingsStore = settingsStore,
                homeCacheDir = cacheDir,
            )

            val emissions = mutableListOf<Pair<Boolean, Int>>()
            val finalSections = repo.loadUnifiedHomeSectionsProgressive(
                forceRefresh = false,
                onPartialSections = { partial, isFromCache ->
                    synchronized(emissions) {
                        emissions.add(isFromCache to partial.sumOf { it.items.size })
                    }
                },
            )

            assertTrue("Expected disk cache emission first", emissions.firstOrNull()?.first == true)
            assertTrue(
                "Expected partial fast-provider emission before slow provider completes",
                emissions.any { (fromCache, count) -> !fromCache && count > 0 },
            )
            assertTrue(
                "Final unified sections should include slow provider once complete",
                finalSections.flatMap { it.items }.any { it.title == "Slow Title" },
            )
        } finally {
            db.close()
            dsScope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun configureDohOffDoesNotRecreateClientRedundantly() {
        NetworkHelper.configureDoh(DohProvider.OFF)
        val firstClient = NetworkHelper.okHttpClient
        val firstImageClient = NetworkHelper.imageOkHttpClient

        NetworkHelper.configureDoh(DohProvider.OFF)
        assertSame(firstClient, NetworkHelper.okHttpClient)
        assertSame(firstImageClient, NetworkHelper.imageOkHttpClient)
    }

    @Test
    fun yummyPosterExtractionUsesMediumForCardsAndFullsizeForBackdrops() {
        val posterObj = buildJsonObject {
            put("fullsize", "//static.yani.tv/posters/fullsize/42.webp")
            put("big", "//static.yani.tv/posters/big/42.webp")
            put("medium", "//static.yani.tv/posters/medium/42.webp")
            put("small", "//static.yani.tv/posters/small/42.webp")
        }
        assertEquals(
            "https://static.yani.tv/posters/medium/42.webp",
            YummyAnimeProvider.extractPosterUrl(posterObj, preferHighRes = false),
        )
        assertEquals(
            "https://static.yani.tv/posters/fullsize/42.webp",
            YummyAnimeProvider.extractPosterUrl(posterObj, preferHighRes = true),
        )
    }
}
