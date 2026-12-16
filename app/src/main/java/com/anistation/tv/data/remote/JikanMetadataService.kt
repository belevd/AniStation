package com.anistation.tv.data.remote

import com.anistation.tv.data.local.JikanAnimeCacheEntity
import com.anistation.tv.data.local.JikanCacheDao
import com.anistation.tv.domain.model.TrailerUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class JikanEpisodeMeta(
    val number: Int,
    val title: String? = null,
    val isFiller: Boolean = false,
    val isRecap: Boolean = false,
)

data class JikanAnimeMetadata(
    val malId: Int,
    val trailerYoutubeId: String? = null,
    val trailerUrl: String? = null,
    val episodes: List<JikanEpisodeMeta> = emptyList(),
    val hasAnimeInfo: Boolean = false,
    val hasEpisodesData: Boolean = false,
    val fetchedAtMs: Long = 0L,
) {
    val episodesByNumber: Map<Int, JikanEpisodeMeta> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        episodes.associateBy { it.number }
    }
}

/**
 * Unified, rate-limited, locally cached Jikan API v4 client shared between:
 * - #45 (online filler & recap markers across DetailsScreen and AnimePlayerScreen)
 * - #43 (English fallback episode titles and YouTube trailer URLs on DetailsScreen)
 */
class JikanMetadataService(
    private val cacheDao: JikanCacheDao? = null,
    private val fetchJson: suspend (url: String) -> Pair<Int, JsonElement?> = { url ->
        NetworkHelper.requestJson(
            method = "GET",
            url = url,
            headers = mapOf("Accept" to "application/json"),
        )
    },
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val delayMs: suspend (Long) -> Unit = { delay(it) },
    private val cacheTtlMs: Long = DEFAULT_CACHE_TTL_MS,
    private val minRequestIntervalMs: Long = DEFAULT_MIN_REQUEST_INTERVAL_MS,
) {
    private val memoryCache = ConcurrentHashMap<Int, JikanAnimeMetadata>()
    private val inFlightLock = Mutex()
    private val inFlightRequests = mutableMapOf<Int, CompletableDeferred<JikanAnimeMetadata?>>()
    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs: Long = Long.MIN_VALUE

    suspend fun getCachedIfFresh(
        malId: Int,
        requireTrailer: Boolean = false,
        requireEpisodes: Boolean = true,
    ): JikanAnimeMetadata? {
        if (malId <= 0) return null
        val cached = readCached(malId) ?: return null
        return if (isFreshAndComplete(cached, requireTrailer, requireEpisodes)) cached else null
    }

    suspend fun getAnimeMetadata(
        malId: Int,
        includeTrailer: Boolean = true,
        includeEpisodes: Boolean = true,
    ): JikanAnimeMetadata? {
        if (malId <= 0) return null
        if (!includeTrailer && !includeEpisodes) return readCached(malId)

        readCached(malId)?.let { cached ->
            if (isFreshAndComplete(cached, includeTrailer, includeEpisodes)) {
                return cached
            }
        }

        // Single-flight loop: if another coroutine is already fetching this malId, await it,
        // then re-check if the requested parts (trailer/episodes) are now satisfied.
        while (true) {
            var existingDeferred: CompletableDeferred<JikanAnimeMetadata?>? = null
            var ownDeferred: CompletableDeferred<JikanAnimeMetadata?>? = null

            inFlightLock.withLock {
                val cachedNow = readCachedInternal(malId)
                if (cachedNow != null && isFreshAndComplete(cachedNow, includeTrailer, includeEpisodes)) {
                    return cachedNow
                }
                val active = inFlightRequests[malId]
                if (active != null && active.isActive) {
                    existingDeferred = active
                } else {
                    val created = CompletableDeferred<JikanAnimeMetadata?>()
                    inFlightRequests[malId] = created
                    ownDeferred = created
                }
            }

            if (existingDeferred != null) {
                val awaited = runCatching { existingDeferred!!.await() }.getOrNull()
                if (awaited != null && isFreshAndComplete(awaited, includeTrailer, includeEpisodes)) {
                    return awaited
                }
                val afterWait = readCached(malId)
                if (afterWait != null && isFreshAndComplete(afterWait, includeTrailer, includeEpisodes)) {
                    return afterWait
                }
                // If the prior request only fetched episodes and now we need trailer (or vice versa), loop once to fetch the missing part.
                if (awaited == null && afterWait == null) {
                    // Prior attempt failed with no cache; do not spin blindly if nothing was fetched
                    return null
                }
                continue
            }

            val deferred = ownDeferred!!
            return try {
                val fetched = fetchAndMerge(
                    malId = malId,
                    includeTrailer = includeTrailer,
                    includeEpisodes = includeEpisodes,
                )
                deferred.complete(fetched)
                fetched
            } catch (e: CancellationException) {
                deferred.cancel(e)
                throw e
            } catch (_: Throwable) {
                val fallback = readCached(malId)
                deferred.complete(fallback)
                fallback
            } finally {
                inFlightLock.withLock {
                    if (inFlightRequests[malId] === deferred) {
                        inFlightRequests.remove(malId)
                    }
                }
            }
        }
    }

    private suspend fun fetchAndMerge(
        malId: Int,
        includeTrailer: Boolean,
        includeEpisodes: Boolean,
    ): JikanAnimeMetadata? {
        val existing = readCached(malId)
        val now = nowMs()
        val existingFresh = existing != null && isWithinTtl(existing, now)

        val needAnimeInfo = includeTrailer && (!existingFresh || !existing!!.hasAnimeInfo)
        val needEpisodes = includeEpisodes && (!existingFresh || !existing!!.hasEpisodesData)

        if (!needAnimeInfo && !needEpisodes) {
            return existing
        }

        var trailerId = existing?.trailerYoutubeId
        var trailerUrl = existing?.trailerUrl
        var hasAnimeInfo = existing?.hasAnimeInfo == true && existingFresh

        var episodes = existing?.episodes.orEmpty()
        var hasEpisodesData = existing?.hasEpisodesData == true && existingFresh

        var anyNetworkSuccess = false

        if (needAnimeInfo) {
            val infoResult = fetchAnimeInfo(malId)
            if (infoResult != null) {
                anyNetworkSuccess = true
                trailerId = infoResult.first ?: trailerId
                trailerUrl = infoResult.second ?: trailerUrl
                hasAnimeInfo = true
            }
        }

        if (needEpisodes) {
            val fetchedEpisodes = fetchAllEpisodes(malId)
            if (fetchedEpisodes != null) {
                anyNetworkSuccess = true
                episodes = fetchedEpisodes
                hasEpisodesData = true
            }
        }

        if (!anyNetworkSuccess) {
            return existing
        }

        val merged = JikanAnimeMetadata(
            malId = malId,
            trailerYoutubeId = trailerId,
            trailerUrl = trailerUrl,
            episodes = episodes,
            hasAnimeInfo = hasAnimeInfo,
            hasEpisodesData = hasEpisodesData,
            fetchedAtMs = nowMs(),
        )
        persistCached(merged)
        return merged
    }

    private suspend fun fetchAnimeInfo(malId: Int): Pair<String?, String?>? {
        val root = requestWithRateLimit("$BASE_URL/anime/$malId") ?: return null
        val dataObj = (root as? JsonObject)?.get("data") as? JsonObject ?: return null
        return parseTrailerInfo(dataObj)
    }

    private suspend fun fetchAllEpisodes(malId: Int): List<JikanEpisodeMeta>? {
        val collectedByNumber = linkedMapOf<Int, JikanEpisodeMeta>()
        var page = 1
        var hasAnyPageSuccess = false

        while (page <= MAX_EPISODE_PAGES) {
            val root = requestWithRateLimit("$BASE_URL/anime/$malId/episodes?page=$page") as? JsonObject
            if (root == null) {
                return if (hasAnyPageSuccess) {
                    collectedByNumber.values.sortedBy { it.number }
                } else {
                    null
                }
            }
            hasAnyPageSuccess = true

            val parsedPage = parseEpisodesPage(root)
            for (ep in parsedPage.episodes) {
                collectedByNumber[ep.number] = ep
            }

            if (!parsedPage.hasNextPage) {
                break
            }
            page += 1
        }

        return collectedByNumber.values.sortedBy { it.number }
    }

    private suspend fun requestWithRateLimit(url: String): JsonElement? {
        repeat(MAX_RATE_LIMIT_RETRIES + 1) { attempt ->
            rateLimitMutex.withLock {
                if (lastRequestAtMs != Long.MIN_VALUE) {
                    val elapsed = nowMs() - lastRequestAtMs
                    val wait = minRequestIntervalMs - elapsed
                    if (wait > 0L) {
                        delayMs(wait)
                    }
                }
                lastRequestAtMs = nowMs()
            }

            val (code, elem) = try {
                fetchJson(url)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                return null
            }

            when {
                code in 200..299 && elem != null -> return elem
                code == 429 && attempt < MAX_RATE_LIMIT_RETRIES -> {
                    val backoffMs = BASE_429_BACKOFF_MS * (attempt + 1)
                    delayMs(backoffMs)
                }
                else -> return null
            }
        }
        return null
    }

    private suspend fun readCached(malId: Int): JikanAnimeMetadata? {
        memoryCache[malId]?.let { return it }
        return readFromDao(malId)
    }

    private suspend fun readCachedInternal(malId: Int): JikanAnimeMetadata? {
        memoryCache[malId]?.let { return it }
        return readFromDao(malId)
    }

    private suspend fun readFromDao(malId: Int): JikanAnimeMetadata? {
        val dao = cacheDao ?: return null
        val entity = runCatching { dao.getByMalId(malId) }.getOrNull() ?: return null
        val episodes = runCatching {
            NetworkHelper.json.decodeFromString(episodeListSerializer, entity.episodesJson)
        }.getOrDefault(emptyList())
        val meta = JikanAnimeMetadata(
            malId = entity.malId,
            trailerYoutubeId = entity.trailerYoutubeId,
            trailerUrl = entity.trailerUrl,
            episodes = episodes,
            hasAnimeInfo = entity.hasAnimeInfo,
            hasEpisodesData = entity.hasEpisodesData,
            fetchedAtMs = entity.fetchedAtMs,
        )
        memoryCache[malId] = meta
        return meta
    }

    private suspend fun persistCached(meta: JikanAnimeMetadata) {
        if (memoryCache.size >= MAX_MEMORY_ENTRIES && !memoryCache.containsKey(meta.malId)) {
            val oldest = memoryCache.entries.minByOrNull { it.value.fetchedAtMs }?.key
            if (oldest != null) memoryCache.remove(oldest)
        }
        memoryCache[meta.malId] = meta
        val dao = cacheDao ?: return
        val episodesJson = runCatching {
            NetworkHelper.json.encodeToString(episodeListSerializer, meta.episodes)
        }.getOrDefault("[]")
        runCatching {
            dao.upsert(
                JikanAnimeCacheEntity(
                    malId = meta.malId,
                    trailerYoutubeId = meta.trailerYoutubeId,
                    trailerUrl = meta.trailerUrl,
                    episodesJson = episodesJson,
                    hasAnimeInfo = meta.hasAnimeInfo,
                    hasEpisodesData = meta.hasEpisodesData,
                    fetchedAtMs = meta.fetchedAtMs,
                ),
            )
        }
    }

    private fun isWithinTtl(meta: JikanAnimeMetadata, now: Long): Boolean {
        val age = now - meta.fetchedAtMs
        return age in 0L until cacheTtlMs
    }

    private fun isFreshAndComplete(
        meta: JikanAnimeMetadata,
        requireTrailer: Boolean,
        requireEpisodes: Boolean,
    ): Boolean {
        if (!isWithinTtl(meta, nowMs())) return false
        if (requireTrailer && !meta.hasAnimeInfo) return false
        if (requireEpisodes && !meta.hasEpisodesData) return false
        return true
    }

    internal data class EpisodesPageResult(
        val episodes: List<JikanEpisodeMeta>,
        val hasNextPage: Boolean,
    )

    companion object {
        private const val BASE_URL = "https://api.jikan.moe/v4"
        const val DEFAULT_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        const val DEFAULT_MIN_REQUEST_INTERVAL_MS = 380L
        private const val BASE_429_BACKOFF_MS = 1_500L
        private const val MAX_RATE_LIMIT_RETRIES = 2
        const val MAX_EPISODE_PAGES = 30
        private const val MAX_MEMORY_ENTRIES = 64

        private val episodeListSerializer = ListSerializer(JikanEpisodeMeta.serializer())

        internal fun parseTrailerInfo(dataObj: JsonObject): Pair<String?, String?> {
            val trailerObj = dataObj["trailer"] as? JsonObject ?: return null to null
            val rawYtId = trailerObj["youtube_id"]?.asStringOrNull()
            val rawUrl = trailerObj["url"]?.asStringOrNull()
                ?: trailerObj["embed_url"]?.asStringOrNull()
            val normalizedUrl = TrailerUtils.normalizeTrailerUrl(rawUrl = rawUrl, youtubeId = rawYtId)
            val resolvedId = TrailerUtils.extractYoutubeVideoId(normalizedUrl ?: rawYtId)
            return resolvedId to normalizedUrl
        }

        internal fun parseEpisodesPage(root: JsonObject): EpisodesPageResult {
            val paginationObj = root["pagination"] as? JsonObject
            val hasNextPage = paginationObj?.get("has_next_page")?.asBooleanOrNull() ?: false
            val dataArr = root["data"] as? JsonArray ?: return EpisodesPageResult(emptyList(), hasNextPage)

            val episodes = dataArr.mapNotNull { elem ->
                val obj = elem as? JsonObject ?: return@mapNotNull null
                val number = obj["mal_id"]?.asIntOrNull()
                    ?: obj["episode"]?.asIntOrNull()
                    ?: return@mapNotNull null
                if (number <= 0) return@mapNotNull null
                val title = obj["title"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
                    ?: obj["title_romanji"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
                val isFiller = obj["filler"]?.asBooleanOrNull() ?: false
                val isRecap = obj["recap"]?.asBooleanOrNull() ?: false
                JikanEpisodeMeta(
                    number = number,
                    title = title,
                    isFiller = isFiller,
                    isRecap = isRecap,
                )
            }
            return EpisodesPageResult(episodes = episodes, hasNextPage = hasNextPage)
        }
    }
}
