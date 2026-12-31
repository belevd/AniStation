package com.anistation.tv.perf

import android.os.SystemClock
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight cold-start timing tracker (uptimeMillis) for diagnostics and `reportFullyDrawn()`.
 */
object StartupPerformanceTracker {
    @Volatile
    var appCreateStartMs: Long = 0L
        private set

    @Volatile
    var appCreateEndMs: Long = 0L
        private set

    @Volatile
    var activityCreateMs: Long = 0L
        private set

    @Volatile
    var firstContentShownMs: Long = 0L
        private set

    @Volatile
    var freshCatalogLoadedMs: Long = 0L
        private set

    private val fullyDrawnReported = AtomicBoolean(false)

    fun markAppCreateStart() {
        if (appCreateStartMs == 0L) {
            appCreateStartMs = SystemClock.uptimeMillis()
        }
    }

    fun markAppCreateEnd() {
        if (appCreateEndMs == 0L) {
            appCreateEndMs = SystemClock.uptimeMillis()
        }
    }

    fun markActivityCreate() {
        if (activityCreateMs == 0L) {
            activityCreateMs = SystemClock.uptimeMillis()
        }
    }

    /**
     * Marks the first time meaningful Home content (cached or fresh) is ready and returns `true`
     * once so the host Activity can call `reportFullyDrawn()` exactly once per cold start.
     */
    fun markFirstContentShown(): Boolean {
        if (fullyDrawnReported.compareAndSet(false, true)) {
            firstContentShownMs = SystemClock.uptimeMillis()
            return true
        }
        return false
    }

    fun markFreshCatalogLoaded() {
        if (freshCatalogLoadedMs == 0L) {
            freshCatalogLoadedMs = SystemClock.uptimeMillis()
        }
    }

    fun coldStartToFirstContentMs(): Long? {
        val start = appCreateStartMs.takeIf { it > 0L } ?: activityCreateMs.takeIf { it > 0L } ?: return null
        val end = firstContentShownMs.takeIf { it >= start } ?: return null
        return end - start
    }

    fun appCreateDurationMs(): Long? {
        if (appCreateStartMs <= 0L || appCreateEndMs < appCreateStartMs) return null
        return appCreateEndMs - appCreateStartMs
    }
}
