package com.anistation.tv.data.remote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AniSkipServiceTest {

    @Test
    fun parsesOpEdAndMixedSegmentsAndCachesPositiveResults() = runTest {
        var calls = 0
        val service = AniSkipService(
            fetchJson = { url ->
                calls++
                assertTrue(url.contains("/v2/skip-times/21/1?"))
                assertTrue(url.contains("episodeLength=0"))
                200 to NetworkHelper.json.parseToJsonElement(
                    """
                    {
                      "found": true,
                      "results": [
                        {
                          "interval": { "startTime": 28.783, "endTime": 118.783 },
                          "skipType": "op",
                          "episodeLength": 1500.04
                        },
                        {
                          "interval": { "startTime": 1387.996, "endTime": 1500.0 },
                          "skipType": "ed",
                          "episodeLength": 1500.146
                        },
                        {
                          "interval": { "startTime": 0, "endTime": 134 },
                          "skipType": "mixed-op",
                          "episodeLength": 1436.06
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )

        val first = service.getSkipSegments(21, 1)
        val second = service.getSkipSegments(21, 1)

        assertEquals(1, calls)
        assertEquals(3, first.size)
        assertEquals(first, second)
        assertEquals("op", first[0].skipType)
        assertEquals(29, first[0].startSec)
        assertEquals(119, first[0].endSec)
        assertEquals(1500, first[0].episodeLengthSec)
        assertEquals("ed", first[1].skipType)
        assertEquals(1388, first[1].startSec)
        assertEquals(1500, first[1].endSec)
    }

    @Test
    fun negativeCaches404AndUsesShortCooldownOnErrors() = runTest {
        var now = 1_000_000L
        var calls = 0
        val service = AniSkipService(
            fetchJson = { url ->
                calls++
                if (url.contains("/52991/99?")) {
                    404 to NetworkHelper.json.parseToJsonElement("""{"found":false,"results":[]}""")
                } else {
                    throw IOException("timeout")
                }
            },
            nowMs = { now },
            positiveCacheTtlMs = 60_000L,
            errorCooldownMs = 5_000L,
        )

        // 404 is negative-cached for positiveCacheTtlMs
        assertTrue(service.getSkipSegments(52991, 99).isEmpty())
        now += 10_000L
        assertTrue(service.getSkipSegments(52991, 99).isEmpty())
        assertEquals(1, calls)

        // Network error uses shorter errorCooldownMs
        assertTrue(service.getSkipSegments(52991, 2).isEmpty())
        assertEquals(2, calls)
        now += 2_000L
        assertTrue(service.getSkipSegments(52991, 2).isEmpty())
        assertEquals(2, calls)
        now += 4_000L
        assertTrue(service.getSkipSegments(52991, 2).isEmpty())
        assertEquals(3, calls)
    }

    @Test
    fun coalescesConcurrentRequestsForSameEpisode() = runTest {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        val service = AniSkipService(
            fetchJson = {
                calls++
                gate.await()
                200 to NetworkHelper.json.parseToJsonElement(
                    """
                    {
                      "found": true,
                      "results": [
                        {
                          "interval": { "startTime": 10.0, "endTime": 100.0 },
                          "skipType": "op",
                          "episodeLength": 1440.0
                        }
                      ]
                    }
                    """.trimIndent(),
                )
            },
        )

        val d1 = async { service.getSkipSegments(100, 3) }
        val d2 = async { service.getSkipSegments(100, 3) }
        gate.complete(Unit)
        val (r1, r2) = awaitAll(d1, d2)

        assertEquals(1, calls)
        assertEquals(1, r1.size)
        assertEquals(r1, r2)
    }

    @Test
    fun aniboomExtractSkipTimingsParsesHtmlOnlyAndCaches() = runTest {
        var fetches = 0
        val extractor = AniboomStreamExtractor(
            fetchEmbedHtml = { _ ->
                fetches++
                """
                <html><body>
                  <div id="video" data-parameters="{&quot;duration&quot;:1442,&quot;skipSegments&quot;:[{&quot;type&quot;:&quot;opening&quot;,&quot;start&quot;:84.4,&quot;end&quot;:174.6},{&quot;type&quot;:&quot;ending&quot;,&quot;start&quot;:1320,&quot;end&quot;:1410}]}"></div>
                </body></html>
                """.trimIndent()
            },
        )

        val first = extractor.extractSkipTimings("https://aniboom.one/embed/abc123")
        val second = extractor.extractSkipTimings("https://aniboom.one/embed/abc123")

        assertEquals(1, fetches)
        assertNotNull(first)
        assertEquals(first, second)
        assertEquals(84, first!!.openingStartSec)
        assertEquals(175, first.openingEndSec)
        assertEquals(1320, first.endingStartSec)
        assertEquals(1410, first.endingEndSec)
        assertEquals(1442, first.durationSec)
    }

    @Test
    fun aniboomExtractSkipTimingsReturnsNullWhenNoSegments() = runTest {
        val extractor = AniboomStreamExtractor(
            fetchEmbedHtml = { _ ->
                """<div id="video" data-parameters="{&quot;duration&quot;:1440}"></div>"""
            },
        )

        assertNull(extractor.extractSkipTimings("https://aniboom.one/embed/empty"))
    }
}
