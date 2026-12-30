package com.anistation.tv.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.TimelinePreviewTiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume

data class TimelinePreviewFrame(
    val frameIndex: Int,
    val bitmap: Bitmap,
)

/**
 * Loads, caches, and crops sprite-sheet preview frames for timeline scrubbing.
 * Deduplicates concurrent fetches per sprite sheet, bounds memory in KB using RGB_565 decoding,
 * and cancels in-flight HTTP calls cleanly on coroutine cancellation.
 */
class TimelinePreviewLoader(
    private val tiles: TimelinePreviewTiles,
    maxCacheKb: Int = DEFAULT_MAX_CACHE_KB,
) {
    private val sheetCache = object : LruCache<Int, Bitmap>(maxCacheKb.coerceAtLeast(1024)) {
        override fun sizeOf(key: Int, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val inFlight = ConcurrentHashMap<Int, CompletableDeferred<Bitmap?>>()

    suspend fun loadFrame(coordinate: PreviewTileCoordinate): TimelinePreviewFrame? {
        val sheet = getOrFetchSheet(coordinate.sheetIndex, coordinate.sheetUrl) ?: return null
        val cropped = withContext(Dispatchers.Default) {
            cropTile(sheet, coordinate.column, coordinate.row)
        } ?: return null
        return TimelinePreviewFrame(frameIndex = coordinate.frameIndex, bitmap = cropped)
    }

    private suspend fun getOrFetchSheet(sheetIndex: Int, sheetUrl: String): Bitmap? {
        repeat(2) {
            sheetCache.get(sheetIndex)?.takeIf { !it.isRecycled }?.let { return it }

            val newDeferred = CompletableDeferred<Bitmap?>()
            val existing = inFlight.putIfAbsent(sheetIndex, newDeferred)
            if (existing != null) {
                try {
                    return existing.await()
                } catch (ce: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    return@repeat
                }
            }

            try {
                val fetched = fetchSheetBitmap(sheetUrl)
                if (fetched != null && !fetched.isRecycled) {
                    sheetCache.put(sheetIndex, fetched)
                }
                newDeferred.complete(fetched)
                return fetched
            } catch (ce: CancellationException) {
                newDeferred.cancel(ce)
                throw ce
            } catch (_: Throwable) {
                newDeferred.complete(null)
                return null
            } finally {
                inFlight.remove(sheetIndex, newDeferred)
            }
        }
        return null
    }

    private suspend fun fetchSheetBitmap(sheetUrl: String): Bitmap? {
        val bytes = fetchSheetBytes(sheetUrl) ?: return null
        return withContext(Dispatchers.Default) {
            val options = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        }
    }

    private suspend fun fetchSheetBytes(sheetUrl: String): ByteArray? =
        suspendCancellableCoroutine { cont ->
            val reqBuilder = Request.Builder()
                .url(sheetUrl)
                .get()
                .header("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
            tiles.headers.forEach { (k, v) -> reqBuilder.header(k, v) }
            val call = NetworkHelper.okHttpClient.newCall(reqBuilder.build())
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (cont.isActive) {
                            cont.resume(null)
                        }
                    }

                    override fun onResponse(call: Call, response: Response) {
                        val bytes = try {
                            response.use { resp ->
                                if (!resp.isSuccessful) null else resp.body?.bytes()
                            }
                        } catch (_: Throwable) {
                            null
                        }
                        if (cont.isActive) {
                            cont.resume(bytes)
                        }
                    }
                },
            )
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

    companion object {
        const val DEFAULT_MAX_CACHE_KB: Int = 16 * 1024
    }
}
