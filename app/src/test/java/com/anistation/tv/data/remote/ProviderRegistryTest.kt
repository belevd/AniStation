package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.CatalogType
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.player.pickPreferredStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRegistryTest {

    private class FakeProvider(
        override val id: String,
        override val displayName: String,
        private val items: List<AnimeItem>,
        private val scheduleEntries: List<ScheduleEntry> = emptyList(),
        private val externalMatcher: ((Int?, String?, String) -> AnimeItem?)? = null,
        private val throwOnSchedule: Boolean = false,
        private val throwOnExternalLookup: Boolean = false,
    ) : AnimeProvider {
        override val shortBadge: String = id.uppercase()
        override val description: String = "Test"
        override val accentColorHex: Long = 0xFFFF4D6D

        override suspend fun getHomeSections(): List<CatalogSection> =
            listOf(CatalogSection("${id}_home", displayName, null, id, items))

        override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> = items
        override suspend fun search(query: String, page: Int): List<AnimeItem> =
            items.filter { it.title.contains(query, ignoreCase = true) }

        override suspend fun getAnimeDetails(animeId: String): AnimeDetails =
            AnimeDetails(items.first { it.id == animeId })

        override suspend fun resolveStream(episode: EpisodeSource): StreamResolution =
            StreamResolution.Error("test")

        override suspend fun getSchedule(): List<ScheduleEntry> {
            if (throwOnSchedule) error("schedule failed for $id")
            return scheduleEntries
        }

        override suspend fun findByExternalIds(
            shikimoriId: Int?,
            anilibriaAlias: String?,
            title: String,
        ): AnimeItem? {
            if (throwOnExternalLookup) error("lookup failed for $id")
            return externalMatcher?.invoke(shikimoriId, anilibriaAlias, title)
        }
    }

    @Test
    fun mergesSectionsAndSearchesAcrossEnabledProviders() = runTest {
        val p1 = FakeProvider("yummy", "YummyAnime", listOf(AnimeItem("yummy", "1512", "Ван-Пис")))
        val p2 = FakeProvider("anilibria", "AniLibria", listOf(AnimeItem("anilibria", "100", "Ван-Пис (Спешл)")))
        val registry = ProviderRegistry(listOf(p1, p2))

        val merged = registry.loadMergedHomeSections(setOf("yummy", "anilibria"))
        assertEquals(2, merged.size)

        val searchAll = registry.searchAcrossProviders("Ван-Пис", setOf("yummy", "anilibria"))
        assertEquals(2, searchAll.size)
        assertTrue(searchAll[p1]?.size == 1)
        assertTrue(searchAll[p2]?.size == 1)

        val onlyYummy = registry.loadMergedHomeSections(setOf("yummy"))
        assertEquals(1, onlyYummy.size)
        assertEquals("yummy", onlyYummy.first().providerId)
    }

    @Test
    fun normalizesProtocolRelativeUrls() {
        assertEquals(
            "https://static.yani.tv/posters/big/1.webp",
            NetworkHelper.normalizeUrl("//static.yani.tv/posters/big/1.webp"),
        )
        assertEquals(
            "https://aniliberty.top/storage/poster.jpg",
            NetworkHelper.normalizeUrl("/storage/poster.jpg", "https://aniliberty.top"),
        )
    }

    @Test
    fun picksPreferredQualityWithFallbackAndAuto() {
        val streams = listOf(
            VideoStream("1080p", 1080, "https://cdn/1080.m3u8"),
            VideoStream("720p", 720, "https://cdn/720.m3u8"),
            VideoStream("480p", 480, "https://cdn/480.m3u8"),
        )

        // Auto (0) picks highest quality stream
        assertEquals(1080, pickPreferredStream(streams, 0)?.qualityRank)
        // Exact match
        assertEquals(720, pickPreferredStream(streams, 720)?.qualityRank)
        // Preferred higher than available -> picks closest lower (720)
        assertEquals(720, pickPreferredStream(streams.drop(1), 1080)?.qualityRank)
        // Preferred lower than all available -> falls back to lowest available (480)
        assertEquals(480, pickPreferredStream(streams, 360)?.qualityRank)
    }

    @Test
    fun loadsMergedScheduleByDayAndDeduplicates() = runTest {
        val mondayYummy = AnimeItem("yummy", "1", "Ван-Пис")
        val mondayLibria = AnimeItem("anilibria", "10", "Магическая битва")
        val fridayShiki = AnimeItem("shikimori", "50", "Фрирен")

        val p1 = FakeProvider(
            id = "yummy",
            displayName = "YummyAnime",
            items = listOf(mondayYummy),
            scheduleEntries = listOf(
                ScheduleEntry(dayOfWeek = 1, item = mondayYummy, nextEpisodeNumber = 1120),
                // Duplicate compositeKey on same day should be deduplicated
                ScheduleEntry(dayOfWeek = 1, item = mondayYummy, nextEpisodeNumber = 1120),
            ),
        )
        val p2 = FakeProvider(
            id = "anilibria",
            displayName = "AniLibria",
            items = listOf(mondayLibria),
            scheduleEntries = listOf(
                ScheduleEntry(dayOfWeek = 1, item = mondayLibria, nextEpisodeNumber = 24),
            ),
        )
        val p3 = FakeProvider(
            id = "shikimori",
            displayName = "Shikimori",
            items = listOf(fridayShiki),
            scheduleEntries = listOf(
                ScheduleEntry(dayOfWeek = 5, item = fridayShiki, nextEpisodeNumber = 28),
            ),
        )
        val failingProvider = FakeProvider(
            id = "broken",
            displayName = "Broken",
            items = emptyList(),
            throwOnSchedule = true,
        )

        val registry = ProviderRegistry(listOf(p1, p2, p3, failingProvider))
        val schedule = registry.loadMergedSchedule(setOf("yummy", "anilibria", "broken"))

        // Always contains days 1..7
        assertEquals((1..7).toSet(), schedule.keys)
        // Monday has merged entries from yummy (deduplicated) + anilibria
        assertEquals(2, schedule[1]?.size)
        assertEquals(
            setOf("yummy:1", "anilibria:10"),
            schedule[1]?.map { it.item.compositeKey }?.toSet(),
        )
        // Disabled provider (shikimori) is excluded
        assertTrue(schedule[5].orEmpty().isEmpty())
        // Days without releases are empty lists
        assertTrue(schedule[7].orEmpty().isEmpty())
    }

    @Test
    fun findsAlternativeSourcesExcludingOriginAndHandlingErrors() = runTest {
        val sourceItem = AnimeItem(
            providerId = "yummy",
            id = "1512",
            title = "Ван-Пис",
            shikimoriId = 21,
            anilibriaAlias = "one-piece",
        )
        val libriaMatch = AnimeItem("anilibria", "99", "Ван-Пис", anilibriaAlias = "one-piece")
        val shikiMatch = AnimeItem("shikimori", "21", "One Piece", shikimoriId = 21)

        var sourceCalled = false
        val yummy = FakeProvider(
            id = "yummy",
            displayName = "YummyAnime",
            items = listOf(sourceItem),
            externalMatcher = { _, _, _ ->
                sourceCalled = true
                sourceItem
            },
        )
        val anilibria = FakeProvider(
            id = "anilibria",
            displayName = "AniLibria",
            items = listOf(libriaMatch),
            externalMatcher = { _, alias, _ -> if (alias == "one-piece") libriaMatch else null },
        )
        val shikimori = FakeProvider(
            id = "shikimori",
            displayName = "Shikimori",
            items = listOf(shikiMatch),
            externalMatcher = { shikiId, _, _ -> if (shikiId == 21) shikiMatch else null },
        )
        val failing = FakeProvider(
            id = "broken",
            displayName = "Broken",
            items = emptyList(),
            throwOnExternalLookup = true,
        )

        val registry = ProviderRegistry(listOf(yummy, anilibria, shikimori, failing))
        val results = registry.findInOtherProviders(
            item = sourceItem,
            enabledIds = setOf("yummy", "anilibria", "broken"),
        )

        // Source provider must be excluded
        assertTrue(!sourceCalled)
        // Only enabled non-failing provider with match is returned (shikimori disabled, broken failed gracefully)
        assertEquals(1, results.size)
        assertEquals(anilibria, results.first().first)
        assertEquals(libriaMatch, results.first().second)

        // When shikimori is also enabled, both alternative sources are returned
        val allResults = registry.findInOtherProviders(
            item = sourceItem,
            enabledIds = setOf("yummy", "anilibria", "shikimori", "broken"),
        )
        assertEquals(2, allResults.size)
        assertEquals(setOf("anilibria", "shikimori"), allResults.map { it.first.id }.toSet())
    }

    @Test
    fun mapsCatalogTypeParametersPerProvider() {
        assertNull(CatalogType.ALL.yummyParam)
        assertNull(CatalogType.ALL.libriaParam)
        assertNull(CatalogType.ALL.shikiParam)

        assertEquals("tv", CatalogType.TV.yummyParam)
        assertEquals("TV", CatalogType.TV.libriaParam)
        assertEquals("tv", CatalogType.TV.shikiParam)

        assertEquals("movie", CatalogType.MOVIE.yummyParam)
        assertEquals("MOVIE", CatalogType.MOVIE.libriaParam)
        assertEquals("movie", CatalogType.MOVIE.shikiParam)

        assertEquals("ova", CatalogType.OVA.yummyParam)
        assertEquals("OVA", CatalogType.OVA.libriaParam)
        assertEquals("ova", CatalogType.OVA.shikiParam)

        assertEquals("special", CatalogType.SPECIAL.yummyParam)
        assertEquals("SPECIAL", CatalogType.SPECIAL.libriaParam)
        assertEquals("special", CatalogType.SPECIAL.shikiParam)
    }

    @Test
    fun filtersYummyDefaultPosterAndNormalizesToStaticYaniHost() {
        // Placeholder posters must resolve to empty string so UI renders local fallback
        assertEquals("", YummyAnimeProvider.extractPosterUrl(JsonPrimitive("/img/default-poster.jpg")))
        assertEquals("", YummyAnimeProvider.extractPosterUrl(JsonPrimitive("https://yummyani.me/img/default-poster.jpg")))
        assertEquals("", YummyAnimeProvider.extractPosterUrl(JsonPrimitive("/img/no-photo.png")))

        // Protocol-relative and relative poster paths normalize to static.yani.tv, never yummyani.me
        assertEquals(
            "https://static.yani.tv/posters/big/1.webp",
            YummyAnimeProvider.extractPosterUrl(JsonPrimitive("//static.yani.tv/posters/big/1.webp")),
        )
        val relativeResult = YummyAnimeProvider.extractPosterUrl(JsonPrimitive("/posters/big/42.jpg"))
        assertEquals("https://static.yani.tv/posters/big/42.jpg", relativeResult)
        assertFalse(relativeResult.contains("yummyani.me"))

        // JsonObject skips default-poster and prefers jpg/webp over avif
        val posterObj = buildJsonObject {
            put("fullsize", "/img/default-poster.jpg")
            put("big", "//static.yani.tv/posters/big/100.avif")
            put("medium", "//static.yani.tv/posters/medium/100.webp")
            put("small", "//static.yani.tv/posters/small/100.jpg")
        }
        assertEquals(
            "https://static.yani.tv/posters/medium/100.webp",
            YummyAnimeProvider.extractPosterUrl(posterObj),
        )

        // Falls back to avif if only avif is valid
        val avifOnlyObj = buildJsonObject {
            put("fullsize", "//static.yani.tv/posters/fullsize/200.avif")
            put("big", "/img/default-poster.jpg")
        }
        assertEquals(
            "https://static.yani.tv/posters/fullsize/200.avif",
            YummyAnimeProvider.extractPosterUrl(avifOnlyObj),
        )

        // All placeholder entries in JsonObject -> empty string
        val allPlaceholderObj = buildJsonObject {
            put("fullsize", "/img/default-poster.jpg")
            put("big", "/img/no-photo.jpg")
        }
        assertEquals("", YummyAnimeProvider.extractPosterUrl(allPlaceholderObj))
    }
}
