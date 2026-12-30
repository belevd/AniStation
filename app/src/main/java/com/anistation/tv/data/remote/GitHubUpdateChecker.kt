package com.anistation.tv.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ReleaseUpdateInfo(
    val latestTag: String,
    val latestVersion: String,
    val hasUpdate: Boolean,
    val releaseUrl: String,
    val notes: String,
    val apkDownloadUrl: String? = null,
    val apkFileName: String? = null,
    val apkSizeBytes: Long? = null,
)

@Serializable
private data class CachedReleaseSnapshot(
    val latestTag: String,
    val latestVersion: String,
    val releaseUrl: String,
    val notes: String = "",
    val apkDownloadUrl: String? = null,
    val apkFileName: String? = null,
    val apkSizeBytes: Long? = null,
)

object GitHubUpdateChecker {

    const val AUTO_CHECK_INTERVAL_MS = 60L * 60L * 1000L

    private const val PRIVATE_OR_UNAVAILABLE_MESSAGE =
        "Репозиторий приватный или релизы недоступны напрямую — используйте загрузку APK по Wi-Fi ниже."
    private const val MIN_APK_BYTES = 100L * 1024L
    private const val MAX_APK_BYTES = 150L * 1024L * 1024L

    fun shouldRunSilentCheck(
        autoCheckEnabled: Boolean,
        lastCheckAtMs: Long,
        nowMs: Long,
        isAppStartup: Boolean = false,
    ): Boolean {
        if (!autoCheckEnabled) return false
        if (isAppStartup) return true
        if (lastCheckAtMs <= 0L || nowMs < lastCheckAtMs) return true
        return (nowMs - lastCheckAtMs) >= AUTO_CHECK_INTERVAL_MS
    }

    fun serializeReleaseInfo(info: ReleaseUpdateInfo): String {
        val snapshot = CachedReleaseSnapshot(
            latestTag = info.latestTag,
            latestVersion = info.latestVersion,
            releaseUrl = info.releaseUrl,
            notes = info.notes,
            apkDownloadUrl = info.apkDownloadUrl,
            apkFileName = info.apkFileName,
            apkSizeBytes = info.apkSizeBytes,
        )
        return NetworkHelper.json.encodeToString(snapshot)
    }

    fun deserializeReleaseInfo(rawJson: String, currentVersion: String): ReleaseUpdateInfo? {
        if (rawJson.isBlank()) return null
        val snapshot = runCatching {
            NetworkHelper.json.decodeFromString<CachedReleaseSnapshot>(rawJson)
        }.getOrNull() ?: return null
        if (snapshot.latestTag.isBlank()) return null
        return ReleaseUpdateInfo(
            latestTag = snapshot.latestTag,
            latestVersion = snapshot.latestVersion.ifBlank { stripLeadingV(snapshot.latestTag) },
            hasUpdate = compareSemVer(currentVersion, snapshot.latestTag) < 0,
            releaseUrl = snapshot.releaseUrl,
            notes = snapshot.notes,
            apkDownloadUrl = snapshot.apkDownloadUrl,
            apkFileName = snapshot.apkFileName,
            apkSizeBytes = snapshot.apkSizeBytes,
        )
    }

    fun compareSemVer(current: String, latest: String): Int {
        val currentParts = parseSemVerParts(current)
        val latestParts = parseSemVerParts(latest)
        val maxLen = maxOf(currentParts.size, latestParts.size)
        for (index in 0 until maxLen) {
            val c = currentParts.getOrElse(index) { 0 }
            val l = latestParts.getOrElse(index) { 0 }
            val cmp = c.compareTo(l)
            if (cmp != 0) return cmp
        }
        return 0
    }

    internal fun parseReleaseJson(
        rawBody: String,
        currentVersion: String,
        repoSlug: String = "belevd/AniStation",
    ): ReleaseUpdateInfo {
        val root = NetworkHelper.json.parseToJsonElement(rawBody).jsonObject
        val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (tagName.isBlank()) {
            throw IOException("Некорректный ответ GitHub Releases: отсутствует tag_name")
        }

        val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "https://github.com/$repoSlug/releases/latest"
        val notes = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val latestVersion = stripLeadingV(tagName)

        val apkAssets = root["assets"]?.jsonArray.orEmpty().mapNotNull { el ->
            val obj = runCatching { el.jsonObject }.getOrNull() ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val url = obj["browser_download_url"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val size = obj["size"]?.jsonPrimitive?.longOrNull
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                Triple(name, url, size)
            } else {
                null
            }
        }
        val bestAsset = apkAssets.firstOrNull { (name, _, _) ->
            !name.contains("debug", ignoreCase = true)
        } ?: apkAssets.firstOrNull()

        return ReleaseUpdateInfo(
            latestTag = tagName,
            latestVersion = latestVersion,
            hasUpdate = compareSemVer(currentVersion, tagName) < 0,
            releaseUrl = htmlUrl,
            notes = notes,
            apkDownloadUrl = bestAsset?.second,
            apkFileName = bestAsset?.first,
            apkSizeBytes = bestAsset?.third,
        )
    }

    suspend fun checkLatestRelease(
        currentVersion: String,
        repoSlug: String = "belevd/AniStation",
    ): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        try {
            val client = NetworkHelper.okHttpClient.newBuilder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url("https://api.github.com/repos/$repoSlug/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AniStationTV/${currentVersion.ifBlank { "1.4" }}")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (response.code == 404) {
                    return@withContext Result.failure(IOException(PRIVATE_OR_UNAVAILABLE_MESSAGE))
                }
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("GitHub API HTTP ${response.code}: ${rawBody.take(200)}"),
                    )
                }

                val parsed = parseReleaseJson(rawBody, currentVersion, repoSlug)
                val enriched = if (ReleaseNotesFormatter.hasMeaningfulNotes(parsed.notes)) {
                    parsed
                } else {
                    val changelogFallback = fetchChangelogSection(
                        client = client,
                        repoSlug = repoSlug,
                        tagName = parsed.latestTag,
                        version = parsed.latestVersion,
                        userAgent = "AniStationTV/${currentVersion.ifBlank { "1.4" }}",
                    )
                    if (!changelogFallback.isNullOrBlank()) {
                        parsed.copy(notes = changelogFallback)
                    } else {
                        parsed
                    }
                }
                Result.success(enriched)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchChangelogSection(
        client: okhttp3.OkHttpClient,
        repoSlug: String,
        tagName: String,
        version: String,
        userAgent: String,
    ): String? {
        if (tagName.isBlank() || version.isBlank()) return null
        val shortClient = client.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder()
            .url("https://raw.githubusercontent.com/$repoSlug/$tagName/CHANGELOG.md")
            .header("User-Agent", userAgent)
            .get()
            .build()
        return runCatching {
            shortClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val rawChangelog = response.body?.string().orEmpty()
                ReleaseNotesFormatter.extractVersionSectionFromChangelog(rawChangelog, version)
            }
        }.getOrNull()
    }

    suspend fun downloadApk(
        downloadUrl: String,
        cacheDir: File,
        fileName: String? = null,
        expectedSizeBytes: Long? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
        val safeName = sanitizeApkFileName(fileName)
        val tempFile = File(updatesDir, "$safeName.part")
        val targetFile = File(updatesDir, safeName)

        try {
            // Clean previous cached updates to avoid filling TV storage
            updatesDir.listFiles()?.forEach { existing ->
                if (existing.isFile && (existing.name.endsWith(".apk") || existing.name.endsWith(".part"))) {
                    existing.delete()
                }
            }

            val client = NetworkHelper.okHttpClient.newBuilder()
                .followRedirects(true)
                .followSslRedirects(true)
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(60, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url(downloadUrl)
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "AniStationTV/Updater")
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return@withContext Result.failure(
                        IOException("Ошибка загрузки APK: HTTP ${response.code}"),
                    )
                }
                val body = response.body
                    ?: return@withContext Result.failure(IOException("Пустой ответ сервера при загрузке APK"))

                val contentLength = body.contentLength().takeIf { it > 0L }
                    ?: expectedSizeBytes?.takeIf { it > 0L }
                    ?: -1L
                if (contentLength > MAX_APK_BYTES) {
                    return@withContext Result.failure(IOException("Файл APK превышает допустимый размер (150 МБ)"))
                }

                var downloaded = 0L
                var lastReportedBytes = 0L
                val magic = ByteArray(4)
                var magicRead = 0

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read <= 0) break

                            if (magicRead < 4) {
                                val toCopy = minOf(4 - magicRead, read)
                                System.arraycopy(buffer, 0, magic, magicRead, toCopy)
                                magicRead += toCopy
                            }

                            downloaded += read
                            if (downloaded > MAX_APK_BYTES) {
                                throw IOException("Файл APK превышает допустимый размер (150 МБ)")
                            }
                            output.write(buffer, 0, read)

                            if (downloaded - lastReportedBytes >= 128L * 1024L || (contentLength > 0 && downloaded >= contentLength)) {
                                lastReportedBytes = downloaded
                                onProgress(downloaded, contentLength)
                            }
                        }
                        output.flush()
                    }
                }

                onProgress(downloaded, if (contentLength > 0) contentLength else downloaded)

                if (downloaded < MIN_APK_BYTES) {
                    throw IOException("Скачанный файл слишком мал ($downloaded байт) — повреждённая загрузка")
                }
                val isValidZip = magicRead == 4 &&
                    magic[0] == 0x50.toByte() &&
                    magic[1] == 0x4B.toByte() &&
                    magic[2] == 0x03.toByte() &&
                    magic[3] == 0x04.toByte()
                if (!isValidZip) {
                    throw IOException("Скачанный файл не является корректным APK (ZIP-архивом)")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
                Result.success(targetFile)
            }
        } catch (e: CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            Result.failure(e)
        }
    }

    internal fun sanitizeApkFileName(raw: String?): String {
        val cleaned = raw.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
        return when {
            cleaned.isBlank() -> "AniStation-update.apk"
            cleaned.endsWith(".apk", ignoreCase = true) -> cleaned
            else -> "$cleaned.apk"
        }
    }

    private fun stripLeadingV(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("v") || trimmed.startsWith("V") -> trimmed.drop(1).trim()
            else -> trimmed
        }
    }

    private fun parseSemVerParts(raw: String): List<Int> {
        val core = stripLeadingV(raw)
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (core.isEmpty()) return listOf(0, 0, 0)
        val parsed = core.split('.').map { it.trim().toIntOrNull() ?: 0 }
        return if (parsed.size >= 3) parsed else parsed + List(3 - parsed.size) { 0 }
    }
}
