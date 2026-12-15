package com.anistation.tv.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class ReleaseUpdateInfo(
    val latestTag: String,
    val latestVersion: String,
    val hasUpdate: Boolean,
    val releaseUrl: String,
    val notes: String,
)

object GitHubUpdateChecker {

    private const val PRIVATE_OR_UNAVAILABLE_MESSAGE =
        "Репозиторий приватный или релизы недоступны напрямую — используйте загрузку APK по Wi-Fi ниже."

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

    suspend fun checkLatestRelease(
        currentVersion: String,
        repoSlug: String = "belevd/AniStation",
    ): Result<ReleaseUpdateInfo> = withContext(Dispatchers.IO) {
        try {
            val client = NetworkHelper.okHttpClient.newBuilder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .build()

            val request = Request.Builder()
                .url("https://api.github.com/repos/$repoSlug/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AniStationTV/${currentVersion.ifBlank { "1.3" }}")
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

                val root = NetworkHelper.json.parseToJsonElement(rawBody).jsonObject
                val tagName = root["tag_name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (tagName.isBlank()) {
                    return@withContext Result.failure(
                        IOException("Некорректный ответ GitHub Releases: отсутствует tag_name"),
                    )
                }

                val htmlUrl = root["html_url"]?.jsonPrimitive?.contentOrNull?.trim()
                    ?.takeIf { it.isNotBlank() }
                    ?: "https://github.com/$repoSlug/releases/latest"
                val notes = root["body"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                val latestVersion = stripLeadingV(tagName)

                Result.success(
                    ReleaseUpdateInfo(
                        latestTag = tagName,
                        latestVersion = latestVersion,
                        hasUpdate = compareSemVer(currentVersion, tagName) < 0,
                        releaseUrl = htmlUrl,
                        notes = notes,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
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
