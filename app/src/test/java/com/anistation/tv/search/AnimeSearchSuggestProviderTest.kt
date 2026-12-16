package com.anistation.tv.search

import android.app.Application
import android.app.SearchManager
import android.content.Intent
import android.content.pm.ProviderInfo
import android.net.Uri
import android.provider.BaseColumns
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.testing.FakeAnimeProvider
import com.anistation.tv.testing.TestTvHarness
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AnimeSearchSuggestProviderTest {

    private lateinit var harness: TestTvHarness
    private lateinit var slowProvider: SlowOrFailingAnimeProvider

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        slowProvider = SlowOrFailingAnimeProvider(id = "anilibria", displayName = "AniLibria")
        harness = TestTvHarness(
            context = context,
            extraProviders = listOf(slowProvider),
        )
        AnimeSearchSuggestProvider.testRepositoryOverride = harness.repository
        AnimeSearchSuggestProvider.testOnlineTimeoutMsOverride = 1_500L
    }

    @After
    fun tearDown() {
        AnimeSearchSuggestProvider.testRepositoryOverride = null
        AnimeSearchSuggestProvider.testOnlineTimeoutMsOverride = null
        harness.close()
    }

    @Test
    fun hybridSearch_combinesLocalCyrillicAndOnline_andDeduplicatesAcrossProviders() = runBlocking {
        // Local watch state matches "фрирен" (case-insensitive Cyrillic)
        harness.database.watchHistoryDao().upsertAnimeWatchState(
            AnimeWatchStateEntity(
                compositeKey = "yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                title = "Провожающая в последний путь Фрирен",
                posterUrl = "https://img/local-frieren.jpg",
                lastEpisodeId = "ep12",
                lastEpisodeNumber = "12",
                lastEpisodeSort = 12.0,
                lastTranslationName = "AniLibria",
                lastPlayerName = "Kodik",
                lastRemoteVideoId = null,
                positionMs = 300_000L,
                durationMs = 1_440_000L,
                isCompleted = false,
                updatedAtMs = 5_000L,
                newEpisodesCount = 2,
            ),
        )
        // Duplicate title on anilibria should be deduplicated by normalized title; unique title should be kept
        slowProvider.results = listOf(
            AnimeItem(
                providerId = "anilibria",
                id = "frieren-libria",
                title = "Провожающая в последний путь Фрирен",
                posterUrl = "https://img/libria-frieren.jpg",
                year = 2023,
            ),
            AnimeItem(
                providerId = "anilibria",
                id = "frieren-special",
                title = "Фрирен: Спешл",
                posterUrl = "https://img/libria-special.jpg",
                year = 2024,
                rating = 8.4,
            ),
        )

        val engine = GlobalSearchEngine(harness.repository, onlineTimeoutMs = 1_500L)
        val results = engine.search("фрирен")

        assertEquals(2, results.size)
        assertEquals("yummy:frieren", results[0].item.compositeKey)
        assertTrue(results[0].isLocal)
        assertTrue(results[0].subtitle.contains("+2 нов."))
        assertEquals("anilibria:frieren-special", results[1].item.compositeKey)
        assertTrue(!results[1].isLocal)
    }

    @Test
    fun hybridSearch_returnsLocalAndFastProvidersWithinTimeoutWhenSlowProviderHangs() = runBlocking {
        harness.database.libraryDao().upsert(
            LibraryAnimeEntity(
                compositeKey = "yummy:local-frieren",
                providerId = "yummy",
                animeId = "local-frieren",
                title = "Фрирен в моей библиотеке",
                posterUrl = "https://img/lib.jpg",
                year = 2023,
                rating = 9.2,
                listType = WatchListType.PLANNED.name,
                isFavorite = false,
                updatedAtMs = 4_000L,
            ),
        )
        harness.primaryProvider.catalogItems = listOf(
            AnimeItem(
                providerId = "yummy",
                id = "frieren",
                title = "Провожающая в последний путь Фрирен",
                posterUrl = "https://img/yummy.jpg",
                year = 2023,
                rating = 9.1,
            ),
        )
        // Slow provider hangs for 4 seconds, while timeout is 200ms
        slowProvider.delayMs = 4_000L
        slowProvider.results = listOf(
            AnimeItem(providerId = "anilibria", id = "slow-only", title = "Фрирен Медленная"),
        )

        val engine = GlobalSearchEngine(harness.repository, onlineTimeoutMs = 200L)
        val startedNs = System.nanoTime()
        val results = engine.search("фрирен")
        val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000L

        assertTrue("Global search must enforce hard timeout (elapsed=${elapsedMs}ms)", elapsedMs < 1_000L)
        assertEquals(
            listOf("yummy:local-frieren", "yummy:frieren"),
            results.map { it.item.compositeKey },
        )
    }

    @Test
    fun contentProviderQuery_returnsMatrixCursorWithAndroidTvSuggestColumnsAndDeepLinks() {
        slowProvider.throwError = IOException("Network offline")
        harness.primaryProvider.catalogItems = listOf(
            AnimeItem(
                providerId = "yummy",
                id = "frieren",
                title = "Провожающая в последний путь Фрирен",
                posterUrl = "https://img/frieren.jpg",
                year = 2023,
                rating = 9.1,
            ),
        )

        val authority = "com.anistation.tv.search"
        val info = ProviderInfo().apply { this.authority = authority }
        val provider = Robolectric.buildContentProvider(AnimeSearchSuggestProvider::class.java)
            .create(info)
            .get()

        // 1. Standard SearchManager selectionArgs query
        val cursorUri = Uri.parse("content://$authority/${SearchManager.SUGGEST_URI_PATH_QUERY}?limit=10")
        val cursor = provider.query(cursorUri, null, " ?", arrayOf("Фрирен"), null)
        assertNotNull(cursor)
        cursor!!.use { c ->
            assertEquals(1, c.count)
            assertTrue(c.moveToFirst())
            assertEquals(1L, c.getLong(c.getColumnIndexOrThrow(BaseColumns._ID)))
            assertEquals(
                "Провожающая в последний путь Фрирен",
                c.getString(c.getColumnIndexOrThrow(SearchManager.SUGGEST_COLUMN_TEXT_1)),
            )
            val sub = c.getString(c.getColumnIndexOrThrow(SearchManager.SUGGEST_COLUMN_TEXT_2))
            assertTrue(sub.contains("2023"))
            assertEquals(
                "https://img/frieren.jpg",
                c.getString(c.getColumnIndexOrThrow(SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE)),
            )
            assertEquals(
                "anistation://anime/yummy/frieren",
                c.getString(c.getColumnIndexOrThrow(SearchManager.SUGGEST_COLUMN_INTENT_DATA)),
            )
            assertEquals(
                Intent.ACTION_VIEW,
                c.getString(c.getColumnIndexOrThrow(SearchManager.SUGGEST_COLUMN_INTENT_ACTION)),
            )
        }

        // 2. Path-segment query also supported
        val pathUri = Uri.parse("content://$authority/${SearchManager.SUGGEST_URI_PATH_QUERY}/Фрирен")
        provider.query(pathUri, null, null, null, null)!!.use { c ->
            assertEquals(1, c.count)
        }

        // 3. Blank query returns empty cursor cleanly
        provider.query(cursorUri, null, " ?", arrayOf("   "), null)!!.use { c ->
            assertEquals(0, c.count)
        }
    }

    private class SlowOrFailingAnimeProvider(
        override val id: String,
        override val displayName: String,
    ) : AnimeProvider {
        override val shortBadge: String = "LIBRIA"
        override val description: String = "Test slow/failing provider"
        override val accentColorHex: Long = 0xFF10B981

        @Volatile
        var delayMs: Long = 0L

        @Volatile
        var throwError: Throwable? = null

        @Volatile
        var results: List<AnimeItem> = emptyList()

        override suspend fun getHomeSections(): List<CatalogSection> = emptyList()
        override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> = emptyList()
        override suspend fun search(query: String, page: Int): List<AnimeItem> {
            if (delayMs > 0L) delay(delayMs)
            throwError?.let { throw it }
            return results
        }
        override suspend fun getAnimeDetails(animeId: String): AnimeDetails =
            throw UnsupportedOperationException()
        override suspend fun resolveStream(episode: EpisodeSource): StreamResolution =
            StreamResolution.Error("unused")
        override suspend fun getSchedule(): List<ScheduleEntry> = emptyList()
        override suspend fun getGenres(): List<GenreOption> = emptyList()
    }
}
