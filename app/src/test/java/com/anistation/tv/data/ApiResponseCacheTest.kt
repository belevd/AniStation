package com.anistation.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ApiResponseCacheTest {

    @Test
    fun getOrFetch_returnsCachedValueWithinTtl_andRefetchesAfterExpiryOrForce() = runBlocking {
        var nowMs = 1_000L
        val cache = ApiResponseCache<String, String>(
            maxEntries = 4,
            defaultTtlMs = 5_000L,
            clockMs = { nowMs },
        )
        val calls = AtomicInteger(0)

        val first = cache.getOrFetch("home") { "v${calls.incrementAndGet()}" }
        assertEquals("v1", first)
        assertTrue(cache.isCachedOrInFlight("home"))

        // Within TTL -> instant cache hit
        nowMs += 4_000L
        assertEquals("v1", cache.getOrFetch("home") { "v${calls.incrementAndGet()}" })
        assertEquals(1, calls.get())

        // Past TTL -> refetches
        nowMs += 2_000L
        assertFalse(cache.isCachedOrInFlight("home"))
        assertEquals("v2", cache.getOrFetch("home") { "v${calls.incrementAndGet()}" })
        assertEquals(2, calls.get())

        // forceRefresh bypasses fresh entry
        assertEquals("v3", cache.getOrFetch("home", forceRefresh = true) { "v${calls.incrementAndGet()}" })
        assertEquals(3, calls.get())
    }

    @Test
    fun getOrFetch_coalescesConcurrentInFlightRequests() = runBlocking {
        val cache = ApiResponseCache<String, String>(maxEntries = 8, defaultTtlMs = 60_000L)
        val gate = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)

        val d1 = async {
            cache.getOrFetch("details:one-piece") {
                calls.incrementAndGet()
                gate.await()
                "One Piece Details"
            }
        }
        val d2 = async {
            cache.getOrFetch("details:one-piece") {
                calls.incrementAndGet()
                "Should Not Run"
            }
        }

        gate.complete(Unit)
        val results = awaitAll(d1, d2)
        assertEquals(listOf("One Piece Details", "One Piece Details"), results)
        assertEquals(1, calls.get())
    }
}
