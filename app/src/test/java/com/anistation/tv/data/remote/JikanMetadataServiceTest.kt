package com.anistation.tv.data.remote

import com.anistation.tv.data.local.JikanAnimeCacheEntity
import com.anistation.tv.data.local.JikanCacheDao
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

class JikanMetadataServiceTest {

    private class FakeJikanCacheDao : JikanCacheDao {
        val store = ConcurrentHashMap<Int, JikanAnimeCacheEntity>()
        override suspend fun getByMalId(malId: Int): JikanAnimeCacheEntity? = store[malId]
        override suspend fun upsert(entity: JikanAnimeCacheEntity) {
            store[entity.malId] = entity
        }
        override suspend fun deleteByMalId(malId: Int) {
            store.remove(malId)
        }
    }

    @Test
    fun getAnimeMetadata_paginatesEpisodesExtractsTrailerAndCachesFreshResults() = runTest {
        val dao = FakeJikanCacheDao()
        var currentTime = 1_000_000L
        val requestedUrls = mutableListOf<String>()

        val service = JikanMetadataService(
            cacheDao = dao,
            fetchJson = { url ->
                requestedUrls.add(url)
                when {
                    url.endsWith("/anime/21") -> 200 to NetworkHelper.json.parseToJsonElement(
                        """
                        {
                          "data": {
                            "trailer": {
                              "youtube_id": "S8_YwFLCh4U",
                              "url": "https://www.youtube.com/watch?v=S8_YwFLCh4U"
                            }
                          }
                        }
                        """.trimIndent(),
                    )
                    url.endsWith("/anime/21/episodes?page=1") -> 200 to NetworkHelper.json.parseToJsonElement(
                        """
                        {
                          "pagination": { "has_next_page": true, "last_visible_page": 2 },
                          "data": [
                            { "mal_id": 1, "title": "I'm Luffy!", "filler": false, "recap": false },
                            { "mal_id": 54, "title": "Apis and the Millennial Dragon", "filler": true, "recap": false }
                          ]
                        }
                        """.trimIndent(),
                    )
                    url.endsWith("/anime/21/episodes?page=2") -> 200 to NetworkHelper.json.parseToJsonElement(
                        """
                        {
                          "pagination": { "has_next_page": false, "last_visible_page": 2 },
                          "data": [
                            { "mal_id": 100, "title": "Recap Special", "filler": false, "recap": true }
                          ]
                        }
                        """.trimIndent(),
                    )
                    else -> 404 to null
                }
            },
            nowMs = { currentTime },
            delayMs = { currentTime += it },
            minRequestIntervalMs = 380L,
        )

        val meta = service.getAnimeMetadata(21, includeTrailer = true, includeEpisodes = true)
        assertNotNull(meta)
        assertEquals("https://www.youtube.com/watch?v=S8_YwFLCh4U", meta!!.trailerUrl)
        assertEquals("S8_YwFLCh4U", meta.trailerYoutubeId)
        assertEquals(3, meta.episodes.size)
        assertTrue(meta.episodesByNumber[54]!!.isFiller)
        assertFalse(meta.episodesByNumber[54]!!.isRecap)
        assertTrue(meta.episodesByNumber[100]!!.isRecap)
        assertEquals("I'm Luffy!", meta.episodesByNumber[1]!!.title)
        assertEquals(3, requestedUrls.size)

        // Second call within TTL uses cache with zero extra network calls
        val cachedSecond = service.getAnimeMetadata(21, includeTrailer = true, includeEpisodes = true)
        assertEquals(meta.episodes.size, cachedSecond!!.episodes.size)
        assertEquals(3, requestedUrls.size)

        // New instance backed by same DAO still hits persistent Room cache without network calls
        val coldMemoryService = JikanMetadataService(
            cacheDao = dao,
            fetchJson = { error("Network must not be called when DAO cache is fresh") },
            nowMs = { currentTime + 60_000L },
        )
        val fromDao = coldMemoryService.getAnimeMetadata(21, includeTrailer = true, includeEpisodes = true)
        assertNotNull(fromDao)
        assertEquals("S8_YwFLCh4U", fromDao!!.trailerYoutubeId)
        assertEquals(3, fromDao.episodes.size)
    }

    @Test
    fun getAnimeMetadata_deduplicatesConcurrentRequestsAndRetries429WithRateLimit() = runTest {
        val dao = FakeJikanCacheDao()
        var currentTime = 5_000_000L
        var attempts = 0
        val gate = CompletableDeferred<Unit>()
        val delaysObserved = mutableListOf<Long>()

        val service = JikanMetadataService(
            cacheDao = dao,
            fetchJson = { url ->
                attempts++
                if (attempts == 1) {
                    gate.await()
                    429 to null
                } else {
                    200 to NetworkHelper.json.parseToJsonElement(
                        """
                        {
                          "pagination": { "has_next_page": false },
                          "data": [
                            { "mal_id": 1, "title": "Journey's End", "filler": false, "recap": false }
                          ]
                        }
                        """.trimIndent(),
                    )
                }
            },
            nowMs = { currentTime },
            delayMs = { ms ->
                delaysObserved.add(ms)
                currentTime += ms
            },
            minRequestIntervalMs = 380L,
        )

        val d1 = async { service.getAnimeMetadata(52991, includeTrailer = false, includeEpisodes = true) }
        val d2 = async { service.getAnimeMetadata(52991, includeTrailer = false, includeEpisodes = true) }
        gate.complete(Unit)

        val results = awaitAll(d1, d2)
        assertEquals(2, attempts) // 1 initial 429 + 1 retry shared across both concurrent callers
        assertTrue(delaysObserved.any { it >= 1_500L })
        assertEquals("Journey's End", results[0]!!.episodesByNumber[1]!!.title)
        assertEquals("Journey's End", results[1]!!.episodesByNumber[1]!!.title)
    }

    @Test
    fun getAnimeMetadata_fallsBackToStaleCacheWhenNetworkFails() = runTest {
        val dao = FakeJikanCacheDao()
        dao.upsert(
            JikanAnimeCacheEntity(
                malId = 1735,
                trailerYoutubeId = "abc123XYZ",
                trailerUrl = "https://www.youtube.com/watch?v=abc123XYZ",
                episodesJson = """[{"number":57,"title":"Filler Arc","isFiller":true,"isRecap":false}]""",
                hasAnimeInfo = true,
                hasEpisodesData = true,
                fetchedAtMs = 1_000L, // expired compared to now = 100_000_000L
            ),
        )

        val service = JikanMetadataService(
            cacheDao = dao,
            fetchJson = { throw IOException("Simulated timeout") },
            nowMs = { 100_000_000L },
            cacheTtlMs = 1_000L,
        )

        val result = service.getAnimeMetadata(1735, includeTrailer = true, includeEpisodes = true)
        assertNotNull(result)
        assertTrue(result!!.episodesByNumber[57]!!.isFiller)
        assertEquals("https://www.youtube.com/watch?v=abc123XYZ", result.trailerUrl)

        // Unknown ID without cache returns null safely
        assertNull(service.getAnimeMetadata(999999))
    }
}
