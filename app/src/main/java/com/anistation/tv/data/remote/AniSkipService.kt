package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AniSkipSegment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Lightweight, cached, single-flight client for the crowdsourced AniSkip v2 API
 * (`https://api.aniskip.com/v2/skip-times/{malId}/{episodeNumber}`).
 *
 * Queries `episodeLength=0` once per `(malId, episodeNumber)` so all available cuts
 * (`op`, `ed`, `mixed-op`, `mixed-ed`) with their `episodeLength` metadata are cached
 * and matched locally against the player's real duration without failing on minor
 * Russian-dub duration differences.
 */
class AniSkipService(
    private val fetchJson: suspend (url: String) -> Pair<Int, JsonElement?> = { url ->
        NetworkHelper.requestJson(
            method = "GET",
            url = url,
            headers = mapOf("Accept" to "application/json"),
        )
    },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val positiveCacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val errorCooldownMs: Long = DEFAULT_ERROR_COOLDOWN_MS,
) {
    private data class CacheEntry(
        val segments: List<AniSkipSegment>,
        val expiresAtMs: Long,
    )

    private val cache = ConcurrentHashMap<Pair<Int, Int>, CacheEntry>()
    private val inFlightLock = Mutex()
    private val inFlight = mutableMapOf<Pair<Int, Int>, CompletableDeferred<List<AniSkipSegment>>>()

    suspend fun getSkipSegments(malId: Int, episodeNumber: Int): List<AniSkipSegment> {
        if (malId <= 0 || episodeNumber <= 0) return emptyList()
        val key = malId to episodeNumber
        val now = nowMs()
        cache[key]?.let { entry ->
            if (now < entry.expiresAtMs) return entry.segments
        }

        var existing: CompletableDeferred<List<AniSkipSegment>>? = null
        var own: CompletableDeferred<List<AniSkipSegment>>? = null
        inFlightLock.withLock {
            cache[key]?.let { entry ->
                if (nowMs() < entry.expiresAtMs) return entry.segments
            }
            val active = inFlight[key]
            if (active != null && active.isActive) {
                existing = active
            } else {
                val created = CompletableDeferred<List<AniSkipSegment>>()
                inFlight[key] = created
                own = created
            }
        }

        if (existing != null) {
            return runCatching { existing!!.await() }.getOrDefault(emptyList())
        }

        val deferred = own!!
        try {
            val url = buildUrl(malId, episodeNumber)
            val result = try {
                val (code, elem) = fetchJson(url)
                when {
                    code in 200..299 -> {
                        val parsed = parseResponse(elem)
                        putCache(key, parsed, ttlMs = positiveCacheTtlMs)
                        parsed
                    }
                    code == 404 || code == 400 -> {
                        // Valid "no skip times found" — cache negatively so we don't re-query.
                        putCache(key, emptyList(), ttlMs = positiveCacheTtlMs)
                        emptyList()
                    }
                    else -> {
                        putCache(key, emptyList(), ttlMs = errorCooldownMs)
                        emptyList()
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                putCache(key, emptyList(), ttlMs = errorCooldownMs)
                emptyList()
            }
            deferred.complete(result)
            return result
        } catch (ce: CancellationException) {
            deferred.cancel(ce)
            throw ce
        } finally {
            inFlightLock.withLock {
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
        }
    }

    private fun putCache(key: Pair<Int, Int>, segments: List<AniSkipSegment>, ttlMs: Long) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            cache.clear()
        }
        cache[key] = CacheEntry(
            segments = segments,
            expiresAtMs = nowMs() + ttlMs,
        )
    }

    companion object {
        private const val BASE_URL = "https://api.aniskip.com/v2/skip-times"
        private const val DEFAULT_CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val DEFAULT_ERROR_COOLDOWN_MS = 2L * 60L * 1000L // 2 minutes
        private const val MAX_CACHE_ENTRIES = 300

        internal fun buildUrl(malId: Int, episodeNumber: Int): String =
            "$BASE_URL/$malId/$episodeNumber?types=op&types=ed&types=mixed-op&types=mixed-ed&episodeLength=0"

        internal fun parseResponse(elem: JsonElement?): List<AniSkipSegment> {
            val root = elem as? JsonObject ?: return emptyList()
            val found = runCatching { root["found"]?.jsonPrimitive?.booleanOrNull }.getOrNull()
            if (found == false) return emptyList()
            val results = root["results"] as? JsonArray ?: return emptyList()

            val out = mutableListOf<AniSkipSegment>()
            for (item in results) {
                val obj = item as? JsonObject ?: continue
                val skipType = obj["skipType"]?.asStringOrNull()?.trim()?.lowercase().orEmpty()
                if (skipType.isBlank()) continue
                val interval = obj["interval"] as? JsonObject ?: continue
                val startRaw = runCatching { interval["startTime"]?.jsonPrimitive?.doubleOrNull }.getOrNull() ?: continue
                val endRaw = runCatching { interval["endTime"]?.jsonPrimitive?.doubleOrNull }.getOrNull() ?: continue
                val startSec = startRaw.roundToInt()
                val endSec = endRaw.roundToInt()
                if (startSec < 0 || endSec <= startSec) continue
                val epLenSec = runCatching { obj["episodeLength"]?.jsonPrimitive?.doubleOrNull }
                    .getOrNull()
                    ?.takeIf { it.isFinite() && it > 0.0 }
                    ?.roundToInt()
                    ?: 0
                out.add(
                    AniSkipSegment(
                        skipType = skipType,
                        startSec = startSec,
                        endSec = endSec,
                        episodeLengthSec = epLenSec,
                    ),
                )
            }
            return out
        }
    }
}
