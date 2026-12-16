package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Session-scoped, short-lived stream prefetch cache for the next playable episode.
 * Invalidates automatically on dubbing/group switch, TTL expiration, or player exit.
 */
class EpisodeStreamPrefetcher(
    private val resolveStream: suspend (providerId: String, episode: EpisodeSource) -> StreamResolution,
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class PrefetchKey(
        val groupIndex: Int,
        val episodeId: String,
    )

    private data class CachedResolution(
        val key: PrefetchKey,
        val resolution: StreamResolution,
        val fetchedAtMs: Long,
    )

    private data class InFlightPrefetch(
        val key: PrefetchKey,
        val deferred: Deferred<StreamResolution?>,
    )

    private var cached: CachedResolution? = null
    private var inFlight: InFlightPrefetch? = null

    fun hasActiveOrCachedFor(groupIndex: Int, episodeId: String): Boolean {
        val key = PrefetchKey(groupIndex, episodeId)
        val entry = cached
        if (entry != null && entry.key == key && !isExpired(entry)) {
            return true
        }
        val running = inFlight
        return running != null && running.key == key && running.deferred.isActive
    }

    fun triggerIfNeeded(
        providerId: String,
        groupIndex: Int,
        episode: EpisodeSource,
        scope: CoroutineScope,
    ) {
        val key = PrefetchKey(groupIndex, episode.id)
        val existingCache = cached
        if (existingCache != null && existingCache.key == key && !isExpired(existingCache)) {
            return
        }
        val existingJob = inFlight
        if (existingJob != null && existingJob.key == key && existingJob.deferred.isActive) {
            return
        }

        invalidateAll()

        var taskRef: Deferred<StreamResolution?>? = null
        val task = scope.async(start = CoroutineStart.LAZY) {
            val resolved = try {
                resolveStream(providerId, episode)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val cacheable = when (resolved) {
                is StreamResolution.Direct -> resolved.streams.isNotEmpty()
                is StreamResolution.NeedsWebViewSniff -> resolved.iframeUrl.isNotBlank()
                is StreamResolution.Error, null -> false
            }
            val validResolution = if (cacheable) resolved else null
            if (inFlight?.deferred === taskRef) {
                inFlight = null
                if (validResolution != null) {
                    cached = CachedResolution(
                        key = key,
                        resolution = validResolution,
                        fetchedAtMs = nowMs(),
                    )
                }
            }
            validResolution
        }
        taskRef = task
        inFlight = InFlightPrefetch(key = key, deferred = task)
        task.start()
    }

    suspend fun consumeOrAwait(groupIndex: Int, episodeId: String): StreamResolution? {
        val key = PrefetchKey(groupIndex, episodeId)

        val existingCache = cached
        if (existingCache != null) {
            cached = null
            if (existingCache.key == key && !isExpired(existingCache)) {
                if (inFlight?.key != key) {
                    inFlight?.deferred?.cancel()
                    inFlight = null
                }
                return existingCache.resolution
            }
        }

        val running = inFlight
        if (running != null) {
            if (running.key == key) {
                val awaited = runCatching { running.deferred.await() }.getOrNull()
                if (inFlight?.deferred === running.deferred) {
                    inFlight = null
                }
                if (cached?.key == key) {
                    cached = null
                }
                return awaited
            } else {
                running.deferred.cancel()
                inFlight = null
            }
        }
        return null
    }

    fun invalidateIfGroupChanged(activeGroupIndex: Int) {
        val cachedDiffers = cached?.key?.groupIndex?.let { it != activeGroupIndex } ?: false
        val runningDiffers = inFlight?.key?.groupIndex?.let { it != activeGroupIndex } ?: false
        if (cachedDiffers || runningDiffers) {
            invalidateAll()
        }
    }

    fun invalidateAll() {
        inFlight?.deferred?.cancel()
        inFlight = null
        cached = null
    }

    private fun isExpired(entry: CachedResolution): Boolean {
        val age = nowMs() - entry.fetchedAtMs
        return age < 0L || age > ttlMs
    }

    companion object {
        const val DEFAULT_TTL_MS = 10L * 60L * 1000L
    }
}
