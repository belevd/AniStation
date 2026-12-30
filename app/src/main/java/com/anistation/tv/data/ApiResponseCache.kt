package com.anistation.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import java.util.LinkedHashMap

/**
 * Thread-safe bounded in-memory TTL cache with in-flight request coalescing.
 *
 * When multiple callers (e.g., focus prefetch + user click, or tab re-entry) request the same key
 * simultaneously, only one network fetch executes and concurrent callers share its result.
 */
internal class ApiResponseCache<K, V>(
    private val maxEntries: Int,
    private val defaultTtlMs: Long,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private data class Entry<V>(
        val value: V,
        val storedAtMs: Long,
        val ttlMs: Long,
    ) {
        fun isFresh(nowMs: Long): Boolean = (nowMs - storedAtMs) in 0 until ttlMs
    }

    private val lock = Any()
    private val entries = LinkedHashMap<K, Entry<V>>(maxEntries.coerceAtLeast(4), 0.75f, true)
    private val inFlight = HashMap<K, CompletableDeferred<V>>()

    fun getIfFresh(key: K): V? {
        val now = clockMs()
        synchronized(lock) {
            val entry = entries[key] ?: return null
            if (entry.isFresh(now)) return entry.value
            entries.remove(key)
            return null
        }
    }

    fun isCachedOrInFlight(key: K): Boolean {
        val now = clockMs()
        synchronized(lock) {
            val entry = entries[key]
            if (entry != null && entry.isFresh(now)) return true
            return inFlight.containsKey(key)
        }
    }

    fun put(key: K, value: V, ttlMs: Long = defaultTtlMs) {
        val now = clockMs()
        synchronized(lock) {
            entries[key] = Entry(value = value, storedAtMs = now, ttlMs = ttlMs)
            trimLocked()
        }
    }

    fun invalidate(key: K) {
        synchronized(lock) {
            entries.remove(key)
        }
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    suspend fun getOrFetch(
        key: K,
        ttlMs: Long = defaultTtlMs,
        forceRefresh: Boolean = false,
        fetcher: suspend () -> V,
    ): V {
        val now = clockMs()
        var existingDeferred: CompletableDeferred<V>? = null
        var ownedDeferred: CompletableDeferred<V>? = null

        synchronized(lock) {
            if (!forceRefresh) {
                val cached = entries[key]
                if (cached != null) {
                    if (cached.isFresh(now)) {
                        return cached.value
                    }
                    entries.remove(key)
                }
                existingDeferred = inFlight[key]
            }
            if (existingDeferred == null) {
                val created = CompletableDeferred<V>()
                inFlight[key] = created
                ownedDeferred = created
            }
        }

        existingDeferred?.let { deferred ->
            return deferred.await()
        }

        val deferred = ownedDeferred!!
        return try {
            val result = fetcher()
            val doneAt = clockMs()
            synchronized(lock) {
                entries[key] = Entry(value = result, storedAtMs = doneAt, ttlMs = ttlMs)
                trimLocked()
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
            deferred.complete(result)
            result
        } catch (err: Throwable) {
            synchronized(lock) {
                if (inFlight[key] === deferred) {
                    inFlight.remove(key)
                }
            }
            if (err is CancellationException) {
                deferred.cancel(err)
            } else {
                deferred.completeExceptionally(err)
            }
            throw err
        }
    }

    private fun trimLocked() {
        while (entries.size > maxEntries) {
            val oldest = entries.keys.firstOrNull() ?: break
            entries.remove(oldest)
        }
    }
}
