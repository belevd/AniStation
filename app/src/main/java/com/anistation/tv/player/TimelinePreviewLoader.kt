package com.anistation.tv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.TimelinePreviewTiles
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

data class TimelinePreviewFrame(
    val frameIndex: Int,
    val bitmap: Bitmap,
)

/**
 * Loads, caches, and crops sprite-sheet preview frames for timeline scrubbing.
 * Deduplicates concurrent fetches per sprite sheet so rapid D-pad scrubbing never causes
 * uncontrolled network requests or UI stalls.
 */
class TimelinePreviewLoader(
    private val tiles: TimelinePreviewTiles,
    maxCachedSheets: Int = 8,
) {
    private val sheetCache = object : LruCache<Int, Bitmap>(maxCachedSheets.coerceAtLeast(2)) {}
    private val inFlight = ConcurrentHashMap<Int, CompletableDeferred<Bitmap?>>()

    suspend fun loadFrame(coordinate: PreviewTileCoordinate): TimelinePreviewFrame? {
        val sheet = getOrFetchSheet(coordinate.sheetIndex, coordinate.sheetUrl) ?: return null
        val cropped = withContext(Dispatchers.Default) {
            cropTile(sheet, coordinate.column, coordinate.row)
        } ?: return null
        return TimelinePreviewFrame(frameIndex = coordinate.frameIndex, bitmap = cropped)
    }

    private suspend fun getOrFetchSheet(sheetIndex: Int, sheetUrl: String): Bitmap? {
        sheetCache.get(sheetIndex)?.takeIf { !it.isRecycled }?.let { return it }

        val newDeferred = CompletableDeferred<Bitmap?>()
        val existing = inFlight.putIfAbsent(sheetIndex, newDeferred)
        if (existing != null) {
            return existing.await()
        }

        val fetched = try {
            withContext(Dispatchers.IO) {
                val reqBuilder = Request.Builder()
                    .url(sheetUrl)
                    .get()
                    .header("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
                tiles.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
                NetworkHelper.okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val bytes = resp.body?.bytes() ?: return@withContext null
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            inFlight.remove(sheetIndex, newDeferred)
        }

        if (fetched != null && !fetched.isRecycled) {
            sheetCache.put(sheetIndex, fetched)
        }
        newDeferred.complete(fetched)
        return fetched
    }

    private fun cropTile(sheet: Bitmap, col: Int, row: Int): Bitmap? {
        if (sheet.isRecycled || tiles.columns <= 0 || tiles.rows <= 0) return null
        val tileW = sheet.width / tiles.columns
        val tileH = sheet.height / tiles.rows
        if (tileW <= 0 || tileH <= 0) return null
        val x = (col * tileW).coerceIn(0, (sheet.width - tileW).coerceAtLeast(0))
        val y = (row * tileH).coerceIn(0, (sheet.height - tileH).coerceAtLeast(0))
        val safeW = tileW.coerceAtMost(sheet.width - x)
        val safeH = tileH.coerceAtMost(sheet.height - y)
        if (safeW <= 0 || safeH <= 0) return null
        return runCatching { Bitmap.createBitmap(sheet, x, y, safeW, safeH) }.getOrNull()
    }

    fun clear() {
        sheetCache.evictAll()
        inFlight.values.forEach { it.cancel() }
        inFlight.clear()
    }
}
