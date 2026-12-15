package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.player.pickPreferredStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderRegistryTest {

    private class FakeProvider(
        override val id: String,
        override val displayName: String,
        private val items: List<AnimeItem>,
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
}
