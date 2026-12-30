package com.anistation.tv.data.recommendation

import com.anistation.tv.data.remote.NetworkHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

@Serializable
data class CfModelManifest(
    val schemaVersion: Int = 1,
    val modelVersion: String = "",
    val builtAtEpochSec: Long = 0L,
    val itemCount: Int = 0,
    val totalEdges: Int = 0,
    val sha256: String = "",
    val sizeBytes: Long = 0L,
    val url: String = "",
)

@Serializable
data class CfLocalMeta(
    val modelVersion: String = "",
    val builtAtEpochSec: Long = 0L,
    val itemCount: Int = 0,
    val totalEdges: Int = 0,
    val sha256: String = "",
    val installedAtMs: Long = 0L,
    val lastCheckAtMs: Long = 0L,
)

sealed interface CfSyncResult {
    data class Updated(val meta: CfLocalMeta) : CfSyncResult
    data class UpToDate(val meta: CfLocalMeta?) : CfSyncResult
}

/**
 * Manages the local Collaborative Filtering binary index (`rec-cf-v1.bin`) and its
 * independent over-the-air updates without requiring an APK update (ADR-0012).
 *
 * Uses a dedicated GitHub Release data channel (`cf-model-latest`, prerelease tag so it never
 * interferes with APK `releases/latest`):
 * 1. Fetches lightweight `rec-cf-manifest.json` (~300 bytes)
 * 2. Compares `sha256` & `builtAtEpochSec` against local `rec-cf-meta.json`
 * 3. Downloads `rec-cf-v1.bin.gz` ONLY when newer, verifies SHA-256 + `ANCF v1` header,
 *    and atomically swaps `rec-cf-v1.bin`.
 */
class CfModelStore(
    private val storageDir: File?,
    private val defaultManifestUrl: String = DEFAULT_MANIFEST_URL,
    private val defaultModelUrl: String = DEFAULT_MODEL_URL,
    private val fetchBytes: (suspend (url: String) -> ByteArray)? = null,
) {
    private val mutex = Mutex()
    private val metaJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    @Volatile
    private var cachedIndex: CfBinaryIndex? = null

    val modelFile: File?
        get() = storageDir?.let { File(it, LOCAL_FILE_NAME) }

    val metaFile: File?
        get() = storageDir?.let { File(it, LOCAL_META_FILE_NAME) }

    suspend fun getLocalMeta(): CfLocalMeta? = mutex.withLock {
        readMetaLocked()
    }

    suspend fun getIndexOrNull(): CfBinaryIndex? = mutex.withLock {
        cachedIndex?.let { return it }
        val file = modelFile ?: return null
        if (!file.exists()) return null
        val opened = runCatching { CfBinaryIndex.open(file) }.getOrNull()
        cachedIndex = opened
        opened
    }

    suspend fun installFromFile(
        sourceFile: File,
        manifest: CfModelManifest? = null,
        expectedSha256: String? = manifest?.sha256?.takeIf { it.isNotBlank() },
        nowMs: Long = System.currentTimeMillis(),
    ): Result<CfIndexHeader> = mutex.withLock {
        val dest = modelFile ?: return Result.failure(IllegalStateException("Storage directory not configured"))
        if (!expectedSha256.isNullOrBlank()) {
            val actualSha = computeSha256Hex(sourceFile.readBytes())
            if (!actualSha.equals(expectedSha256.trim(), ignoreCase = true)) {
                return Result.failure(
                    IOException("CF model SHA-256 mismatch: expected=$expectedSha256 actual=$actualSha"),
                )
            }
        }

        // Unpack & validate into a temp target BEFORE closing/replacing the active working model
        val stagedBin = File(dest.parentFile ?: storageDir, "${dest.name}.staged")
        val unpackResult = CfBinaryIndex.unpackAndValidate(sourceFile, stagedBin)
        if (unpackResult.isFailure) {
            stagedBin.delete()
            return unpackResult
        }
        val header = unpackResult.getOrThrow()

        closeCachedLocked()
        if (dest.exists()) dest.delete()
        if (!stagedBin.renameTo(dest)) {
            stagedBin.copyTo(dest, overwrite = true)
            stagedBin.delete()
        }

        cachedIndex = runCatching { CfBinaryIndex.open(dest) }.getOrNull()
        val sha = expectedSha256?.trim()?.lowercase()
            ?: runCatching { computeSha256Hex(sourceFile.readBytes()) }.getOrDefault("")
        val meta = CfLocalMeta(
            modelVersion = manifest?.modelVersion?.takeIf { it.isNotBlank() } ?: "v${header.builtAtEpochSec}",
            builtAtEpochSec = header.builtAtEpochSec,
            itemCount = header.itemCount,
            totalEdges = header.totalEdges,
            sha256 = sha,
            installedAtMs = nowMs,
            lastCheckAtMs = nowMs,
        )
        writeMetaLocked(meta)
        Result.success(header)
    }

    /**
     * Checks the remote manifest and downloads a new CF index ONLY if a newer version is available.
     * Respects a 24-hour cooldown when [force] is false.
     */
    suspend fun checkAndSyncIfNeeded(
        force: Boolean = false,
        manifestUrl: String = defaultManifestUrl,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<CfSyncResult> = withContext(Dispatchers.IO) {
        val dest = modelFile ?: return@withContext Result.failure(IllegalStateException("Storage directory not configured"))
        val localMeta = getLocalMeta()
        val hasInstalledModel = dest.exists() && dest.length() >= CfBinaryIndex.HEADER_SIZE

        if (!force && localMeta != null && localMeta.lastCheckAtMs > 0L && nowMs >= localMeta.lastCheckAtMs) {
            val elapsed = nowMs - localMeta.lastCheckAtMs
            if (elapsed < AUTO_CHECK_COOLDOWN_MS) {
                return@withContext Result.success(CfSyncResult.UpToDate(localMeta.takeIf { hasInstalledModel }))
            }
        }

        val manifestBytes = runCatching { downloadBytes(manifestUrl) }.getOrElse { err ->
            return@withContext Result.failure(err)
        }
        val manifest = runCatching {
            metaJson.decodeFromString<CfModelManifest>(String(manifestBytes, Charsets.UTF_8))
        }.getOrElse { err ->
            return@withContext Result.failure(IOException("Некорректный манифест CF-модели: ${err.message}", err))
        }

        if (manifest.schemaVersion != CfBinaryIndex.FORMAT_VERSION) {
            return@withContext Result.failure(
                IOException("Неподдерживаемая версия формата CF-модели: v${manifest.schemaVersion}"),
            )
        }

        val isAlreadyUpToDate = hasInstalledModel && localMeta != null && (
            (manifest.sha256.isNotBlank() && localMeta.sha256.equals(manifest.sha256, ignoreCase = true)) ||
                (manifest.builtAtEpochSec > 0L && localMeta.builtAtEpochSec >= manifest.builtAtEpochSec)
            )
        if (isAlreadyUpToDate) {
            val refreshedMeta = localMeta!!.copy(lastCheckAtMs = nowMs)
            mutex.withLock { writeMetaLocked(refreshedMeta) }
            return@withContext Result.success(CfSyncResult.UpToDate(refreshedMeta))
        }

        val modelDownloadUrl = manifest.url.takeIf { it.isNotBlank() } ?: defaultModelUrl
        dest.parentFile?.mkdirs()
        val downloadTmp = File(dest.parentFile, "$LOCAL_FILE_NAME.download")
        try {
            val bytes = downloadBytes(modelDownloadUrl)
            if (manifest.sizeBytes > 0L && bytes.size.toLong() != manifest.sizeBytes) {
                return@withContext Result.failure(
                    IOException("Размер CF-модели не совпадает: ${bytes.size} != ${manifest.sizeBytes}"),
                )
            }
            FileOutputStream(downloadTmp).use { it.write(bytes) }
            val installRes = installFromFile(
                sourceFile = downloadTmp,
                manifest = manifest,
                expectedSha256 = manifest.sha256.takeIf { it.isNotBlank() },
                nowMs = nowMs,
            )
            installRes.map {
                CfSyncResult.Updated(getLocalMeta() ?: CfLocalMeta(installedAtMs = nowMs, lastCheckAtMs = nowMs))
            }
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            downloadTmp.delete()
        }
    }

    /**
     * Direct download helper (without manifest), kept for manual/direct URL testing.
     */
    suspend fun downloadAndInstall(
        url: String = defaultModelUrl,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<CfIndexHeader> = withContext(Dispatchers.IO) {
        val dest = modelFile ?: return@withContext Result.failure(IllegalStateException("Storage directory not configured"))
        dest.parentFile?.mkdirs()
        val downloadTmp = File(dest.parentFile, "$LOCAL_FILE_NAME.download")
        try {
            val bytes = downloadBytes(url)
            FileOutputStream(downloadTmp).use { it.write(bytes) }
            installFromFile(sourceFile = downloadTmp, nowMs = nowMs)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            downloadTmp.delete()
        }
    }

    suspend fun close() = mutex.withLock {
        closeCachedLocked()
    }

    private suspend fun downloadBytes(url: String): ByteArray {
        fetchBytes?.let { return it(url) }
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "AniStationTV/1.12 (Android TV)")
            .get()
            .build()
        NetworkHelper.okHttpClient.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("HTTP ${resp.code} при загрузке $url")
            }
            val body = resp.body ?: throw IOException("Пустой ответ от $url")
            return body.bytes()
        }
    }

    private fun readMetaLocked(): CfLocalMeta? {
        val f = metaFile ?: return null
        if (!f.exists()) return null
        return runCatching {
            metaJson.decodeFromString<CfLocalMeta>(f.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun writeMetaLocked(meta: CfLocalMeta) {
        val f = metaFile ?: return
        runCatching {
            f.parentFile?.mkdirs()
            f.writeText(metaJson.encodeToString(meta), Charsets.UTF_8)
        }
    }

    private fun closeCachedLocked() {
        cachedIndex?.close()
        cachedIndex = null
    }

    companion object {
        const val LOCAL_FILE_NAME = "rec-cf-v1.bin"
        const val LOCAL_META_FILE_NAME = "rec-cf-meta.json"
        const val AUTO_CHECK_COOLDOWN_MS = 24L * 60L * 60L * 1000L // 24h
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/belevd/AniStation/releases/download/cf-model-latest/rec-cf-manifest.json"
        const val DEFAULT_MODEL_URL =
            "https://github.com/belevd/AniStation/releases/download/cf-model-latest/rec-cf-v1.bin.gz"

        fun computeSha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
