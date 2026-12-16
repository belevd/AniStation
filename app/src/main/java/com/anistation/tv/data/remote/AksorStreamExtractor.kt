package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/**
 * Direct native Kotlin extractor for Aksor Player (`player.aksor.tv/video/{id}`).
 *
 * Calls `GET https://player.aksor.tv/api/video/{id}` and extracts direct 1080p / 2K / 4K
 * MPEG-DASH (`.mpd`) and HLS/MP4 streams for hardware-accelerated Media3 ExoPlayer playback.
 */
class AksorStreamExtractor {

    companion object {
        private const val ORIGIN = "https://player.aksor.tv"
        private val VIDEO_ID_REGEX = Regex("""aksor\.tv/video/([^/?#]+)""", RegexOption.IGNORE_CASE)

        internal val PLAYBACK_HEADERS = mapOf(
            "Referer" to "$ORIGIN/",
            "Origin" to ORIGIN,
            "User-Agent" to NetworkHelper.DEFAULT_USER_AGENT,
        )
    }

    fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("aksor.tv/video/")
    }

    internal fun extractVideoId(rawUrl: String): String? =
        VIDEO_ID_REGEX.find(rawUrl.trim())?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }

    suspend fun extract(rawUrl: String): List<VideoStream> = withContext(Dispatchers.IO) {
        val normalized = NetworkHelper.normalizeUrl(rawUrl)
        val videoId = extractVideoId(normalized) ?: return@withContext emptyList()

        val (code, root) = runCatching {
            NetworkHelper.requestJson(
                method = "GET",
                url = "$ORIGIN/api/video/$videoId",
                headers = mapOf(
                    "Referer" to "$ORIGIN/video/$videoId",
                    "Origin" to ORIGIN,
                    "Accept" to "application/json",
                ),
            )
        }.getOrNull() ?: return@withContext emptyList()

        if (code !in 200..299 || root !is JsonObject) return@withContext emptyList()
        parseApiResponse(root)
    }

    internal fun parseApiResponse(root: JsonObject): List<VideoStream> {
        val qualitiesObj = root["qualities"] as? JsonObject ?: return emptyList()
        val byRank = linkedMapOf<Int, VideoStream>()

        for ((rawKey, elem) in qualitiesObj) {
            val rawUrl = elem.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val finalUrl = NetworkHelper.normalizeUrl(rawUrl, defaultHost = ORIGIN)
            if (finalUrl.isBlank()) continue

            val (rank, label) = parseQualityKey(rawKey)
            val isDash = finalUrl.contains(".mpd", ignoreCase = true)
            val isHls = !isDash && (
                finalUrl.contains(".m3u8", ignoreCase = true) ||
                    finalUrl.contains("hls", ignoreCase = true)
                )

            val existing = byRank[rank]
            // Prefer HLS/DASH over unknown duplicate for the same rank
            if (existing == null || (!existing.isHls && !existing.isDash && (isHls || isDash))) {
                byRank[rank] = VideoStream(
                    qualityLabel = label,
                    qualityRank = rank,
                    url = finalUrl,
                    headers = PLAYBACK_HEADERS,
                    isHls = isHls,
                    isDash = isDash,
                )
            }
        }

        return byRank.values.sortedByDescending { it.qualityRank }
    }

    internal fun parseQualityKey(rawKey: String): Pair<Int, String> {
        val key = rawKey.trim().lowercase()
        return when {
            key == "q4k" || key == "4k" || key.contains("2160") -> 2160 to "2160p (4K)"
            key == "q2k" || key == "2k" || key.contains("1440") -> 1440 to "1440p (2K)"
            else -> {
                val digits = key.filter { it.isDigit() }.toIntOrNull() ?: 1080
                digits to "${digits}p"
            }
        }
    }
}
