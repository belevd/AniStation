package com.anistation.tv.data.recommendation

import com.anistation.tv.data.remote.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/**
 * Manages the local Collaborative Filtering binary index (`rec-cf-v1.bin`) on Android TV (ADR-0012).
 *
 * - Works gracefully when no CF file is present yet (engine falls back to Live Layer A).
 * - Supports atomic download + validation of `rec-cf-v1.bin.gz` from GitHub Releases.
 */
class CfModelStore(
    private val storageDir: File?,
    private val defaultModelUrl: String = DEFAULT_MODEL_URL,
) {
    private val mutex = Mutex()

    @Volatile
    private var cachedIndex: CfBinaryIndex? = null

    val modelFile: File?
        get() = storageDir?.let { File(it, LOCAL_FILE_NAME) }

    suspend fun getIndexOrNull(): CfBinaryIndex? = mutex.withLock {
        cachedIndex?.let { return it }
        val file = modelFile ?: return null
        if (!file.exists()) return null
        val opened = runCatching { CfBinaryIndex.open(file) }.getOrNull()
        cachedIndex = opened
        opened
    }

    suspend fun installFromFile(sourceFile: File): Result<CfIndexHeader> = mutex.withLock {
        val dest = modelFile ?: return Result.failure(IllegalStateException("Storage directory not configured"))
        closeCachedLocked()
        val result = CfBinaryIndex.unpackAndValidate(sourceFile, dest)
        if (result.isSuccess) {
            cachedIndex = runCatching { CfBinaryIndex.open(dest) }.getOrNull()
        }
        result
    }

    /**
     * Downloads a gzipped `ANCF v1` binary model asset, validates it, and atomically installs it.
     */
    suspend fun downloadAndInstall(url: String = defaultModelUrl): Result<CfIndexHeader> = withContext(Dispatchers.IO) {
        val dest = modelFile ?: return@withContext Result.failure(IllegalStateException("Storage directory not configured"))
        dest.parentFile?.mkdirs()
        val downloadTmp = File(dest.parentFile, "$LOCAL_FILE_NAME.download")
        try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "AniStationTV/1.12 (Android TV)")
                .get()
                .build()
            NetworkHelper.okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IOException("HTTP ${resp.code} downloading CF model"))
                }
                val body = resp.body ?: return@withContext Result.failure(IOException("Empty CF model response"))
                FileOutputStream(downloadTmp).use { out ->
                    body.byteStream().copyTo(out)
                }
            }
            installFromFile(downloadTmp)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            downloadTmp.delete()
        }
    }

    suspend fun close() = mutex.withLock {
        closeCachedLocked()
    }

    private fun closeCachedLocked() {
        cachedIndex?.close()
        cachedIndex = null
    }

    companion object {
        const val LOCAL_FILE_NAME = "rec-cf-v1.bin"
        const val DEFAULT_MODEL_URL =
            "https://github.com/belevd/AniStation/releases/latest/download/rec-cf-v1.bin.gz"
    }
}
