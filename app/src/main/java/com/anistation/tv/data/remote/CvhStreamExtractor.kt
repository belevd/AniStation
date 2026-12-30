package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

internal data class CvhPlaylistItem(
    val vkId: String,
    val voiceStudio: String?,
    val voiceType: String?,
    val season: Int,
    val episodeSort: Double,
    val episodeLabel: String,
)

internal data class CvhIframeRequest(
    val animeId: String,
    val episodeRaw: String,
    val dubbingCode: String?,
    val dubbingLabel: String?,
    val season: Int? = null,
)

/**
 * Direct native Kotlin extractor for CDNVideoHub (CVH / ru.yummyani.me/iframeCVH.html).
 *
 * Uses CVH's JSON API (`plapi.cdnvideohub.com/api/v1/player/sv/playlist` + `/video/{vkId}`)
 * to extract direct 1080p adaptive HLS (`okcdn.ru`) and up to 2K/4K MP4 streams without WebView
 * (also avoiding CVH's `window.top === window` anti-direct-open redirect).
 */
class CvhStreamExtractor {

    companion object {
        const val DIRECT_SCHEME_PREFIX = "cvh://video/"
        private const val PLAYLIST_API_BASE = "https://plapi.cdnvideohub.com/api/v1/player/sv/playlist"
        private const val VIDEO_API_BASE = "https://plapi.cdnvideohub.com/api/v1/player/sv/video"
        private const val PUBLISHER_ID = "745"
        private const val AGGREGATOR_MAL = "mali"
        private const val AGGREGATOR_KP = "kp"
        private const val PLAYLIST_TTL_MS = 15L * 60L * 1000L
        private const val MAX_CACHED_PLAYLISTS = 32

        private val API_HEADERS = mapOf(
            "Origin" to "https://ru.yummyani.me",
            "Referer" to "https://ru.yummyani.me/",
            "Accept" to "application/json, text/plain, */*",
        )

        internal val PLAYBACK_HEADERS = mapOf(
            "Referer" to "https://player.cdnvideohub.com/",
            "Origin" to "https://player.cdnvideohub.com",
            "User-Agent" to NetworkHelper.DEFAULT_USER_AGENT,
        )

        private val VOICE_PREFIX_REGEX = Regex(
            """^(?:озвучка|дубляж|субтитры|суб\.?|sub|subs|dub|dubbing|voice)\s*[:\-–]?\s*""",
            RegexOption.IGNORE_CASE,
        )

        private val STUDIO_ALIAS_MAP = mapOf(
            "anilibria" to "anilibria",
            "aniliberty" to "anilibria",
            "анилибрия" to "anilibria",
            "анилиберти" to "anilibria",
            "dreamcast" to "dreamcast",
            "дримкаст" to "dreamcast",
            "anidub" to "anidub",
            "anidubonline" to "anidub",
            "анидаб" to "anidub",
            "animevost" to "animevost",
            "vost" to "animevost",
            "анимевост" to "animevost",
            "anistar" to "anistar",
            "анистар" to "anistar",
            "studioband" to "studioband",
            "студийнаябанда" to "studioband",
            "shiza" to "shiza",
            "shizaproject" to "shiza",
            "шиза" to "shiza",
            "jam" to "jam",
            "jamclub" to "jam",
        )
    }

    private data class CachedPlaylist(
        val items: List<CvhPlaylistItem>,
        val fetchedAtMs: Long,
    )

    private val playlistCache = ConcurrentHashMap<String, CachedPlaylist>()

    fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith(DIRECT_SCHEME_PREFIX) ||
            lower.contains("iframecvh") ||
            lower.contains("cdnvideohub.com")
    }

    suspend fun extract(rawUrl: String): List<VideoStream> = withContext(Dispatchers.IO) {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        if (trimmed.startsWith(DIRECT_SCHEME_PREFIX, ignoreCase = true)) {
            val vkId = trimmed.substring(DIRECT_SCHEME_PREFIX.length)
                .substringBefore('?')
                .substringBefore('#')
                .trim()
            if (vkId.isBlank()) return@withContext emptyList()
            return@withContext fetchStreamsForVkId(vkId)
        }

        val req = parseIframeUrl(trimmed) ?: return@withContext emptyList()
        val items = getOrFetchPlaylist(req.animeId)
        if (items.isEmpty()) return@withContext emptyList()

        val matched = matchPlaylistItem(items, req) ?: return@withContext emptyList()
        fetchStreamsForVkId(matched.vkId)
    }

    /**
     * Fetches CVH episode groups directly by MAL / Shikimori ID so Shikimori and YummyAnime titles
     * can access 1080p+ CVH streams even when YummyAnime did not list CVH iframe entries.
     */
    suspend fun fetchGroupsByMalId(malId: Int): List<EpisodeGroup> = withContext(Dispatchers.IO) {
        if (malId <= 0) return@withContext emptyList()
        val items = getOrFetchPlaylist(malId.toString(), aggregator = AGGREGATOR_MAL)
        buildEpisodeGroups(items)
    }

    /**
     * Fallback CVH lookup by Kinopoisk ID (`aggr=kp`) — catches anime movies and classics
     * (e.g., Ghibli, Makoto Shinkai) that CVH indexes under Kinopoisk instead of MAL.
     */
    suspend fun fetchGroupsByKinopoiskId(kinopoiskId: Int): List<EpisodeGroup> = withContext(Dispatchers.IO) {
        if (kinopoiskId <= 0) return@withContext emptyList()
        val items = getOrFetchPlaylist(kinopoiskId.toString(), aggregator = AGGREGATOR_KP)
        buildEpisodeGroups(items)
    }

    private suspend fun getOrFetchPlaylist(
        animeId: String,
        aggregator: String = AGGREGATOR_MAL,
    ): List<CvhPlaylistItem> {
        val cacheKey = "$aggregator:$animeId"
        val now = System.currentTimeMillis()
        playlistCache[cacheKey]?.let { cached ->
            if (now - cached.fetchedAtMs < PLAYLIST_TTL_MS && cached.items.isNotEmpty()) {
                return cached.items
            }
        }

        val encodedId = URLEncoder.encode(animeId, "UTF-8")
        val url = "$PLAYLIST_API_BASE?pub=$PUBLISHER_ID&aggr=$aggregator&id=$encodedId"
        val (code, root) = runCatching {
            NetworkHelper.requestJson(method = "GET", url = url, headers = API_HEADERS)
        }.getOrNull() ?: return emptyList()

        if (code !in 200..299 || root == null) return emptyList()
        val parsed = parsePlaylistResponse(root as? JsonObject)
        if (parsed.isNotEmpty()) {
            if (playlistCache.size >= MAX_CACHED_PLAYLISTS) {
                val oldestKey = playlistCache.entries.minByOrNull { it.value.fetchedAtMs }?.key
                if (oldestKey != null) playlistCache.remove(oldestKey)
            }
            playlistCache[cacheKey] = CachedPlaylist(parsed, now)
        }
        return parsed
    }

    private suspend fun fetchStreamsForVkId(vkId: String): List<VideoStream> {
        val encodedVkId = URLEncoder.encode(vkId, "UTF-8")
        val url = "$VIDEO_API_BASE/$encodedVkId"
        val (code, root) = runCatching {
            NetworkHelper.requestJson(method = "GET", url = url, headers = API_HEADERS)
        }.getOrNull() ?: return emptyList()

        if (code !in 200..299 || root !is JsonObject) return emptyList()
        return parseVideoResponse(root)
    }

    internal fun parseIframeUrl(rawUrl: String): CvhIframeRequest? {
        val normalized = NetworkHelper.normalizeUrl(rawUrl)
        val parsed = normalized.toHttpUrlOrNull() ?: return null
        val animeId = parsed.queryParameter("anime_id")
            ?: parsed.queryParameter("id")
            ?: parsed.queryParameter("title_id")
            ?: return null
        val episode = parsed.queryParameter("episode")
            ?: parsed.queryParameter("ep")
            ?: "1"
        val dubbingCode = parsed.queryParameter("dubbing_code")?.trim()?.takeIf { it.isNotBlank() }
        val dubbingLabel = parsed.queryParameter("dubbing")?.trim()?.takeIf { it.isNotBlank() }
        val season = parsed.queryParameter("season")?.toIntOrNull()?.takeIf { it > 0 }
        return CvhIframeRequest(
            animeId = animeId.trim(),
            episodeRaw = episode.trim(),
            dubbingCode = dubbingCode,
            dubbingLabel = dubbingLabel,
            season = season,
        )
    }

    internal fun parsePlaylistResponse(root: JsonObject?): List<CvhPlaylistItem> {
        val itemsArr = root?.get("items") as? JsonArray ?: return emptyList()
        return itemsArr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val vkId = obj["vkId"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: obj["unitedVideoId"]?.asLongOrNull()?.toString()
                ?: return@mapNotNull null
            val rawEpisode = obj["episode"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
                ?: obj["episode"]?.asIntOrNull()?.toString()
                ?: "1"
            val epSort = parseEpisodeSort(rawEpisode)
            val epLabel = if (epSort < 90_000.0 && epSort % 1.0 == 0.0) {
                epSort.toInt().toString()
            } else {
                rawEpisode
            }
            CvhPlaylistItem(
                vkId = vkId,
                voiceStudio = obj["voiceStudio"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() },
                voiceType = obj["voiceType"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() },
                season = obj["season"]?.asIntOrNull()?.takeIf { it > 0 } ?: 1,
                episodeSort = epSort,
                episodeLabel = epLabel,
            )
        }
    }

    internal fun matchPlaylistItem(
        items: List<CvhPlaylistItem>,
        req: CvhIframeRequest,
    ): CvhPlaylistItem? {
        if (items.isEmpty()) return null
        val targetSort = parseEpisodeSort(req.episodeRaw)
        val epMatches = items.filter { item ->
            item.episodeSort == targetSort ||
                item.episodeLabel.equals(req.episodeRaw, ignoreCase = true)
        }
        if (epMatches.isEmpty()) return null

        val seasonFiltered = if (req.season != null) {
            epMatches.filter { it.season == req.season }.ifEmpty { epMatches }
        } else {
            epMatches
        }

        val rawQueryStudio = req.dubbingCode ?: req.dubbingLabel
        if (rawQueryStudio.isNullOrBlank()) {
            return seasonFiltered.firstOrNull()
        }

        val queryCombined = listOfNotNull(req.dubbingCode, req.dubbingLabel).joinToString(" ").lowercase()
        val wantsSubtitles = queryCombined.contains("субтитр") ||
            queryCombined.contains("sub") ||
            req.dubbingCode?.startsWith("sub", ignoreCase = true) == true
        val wantsDubbing = queryCombined.contains("дубляж")

        val queryNorms = buildList {
            req.dubbingCode?.let { normalizeStudioKey(it) }?.takeIf { it.isNotBlank() }?.let { add(it) }
            req.dubbingLabel?.let { normalizeStudioKey(it) }?.takeIf { it.isNotBlank() }?.let { add(it) }
        }.distinct()
        val queryAliases = queryNorms.map { STUDIO_ALIAS_MAP[it] ?: it }.distinct()

        var bestItem: CvhPlaylistItem? = null
        var bestScore = 0

        for (item in seasonFiltered) {
            val itemStudioNorm = item.voiceStudio?.let(::normalizeStudioKey).orEmpty()
            val itemAlias = STUDIO_ALIAS_MAP[itemStudioNorm] ?: itemStudioNorm
            val itemVoiceTypeLower = item.voiceType?.lowercase().orEmpty()
            val itemIsSub = itemVoiceTypeLower.contains("субтитр") || itemVoiceTypeLower.contains("sub")

            var score = 0
            if (itemStudioNorm.isNotBlank()) {
                when {
                    itemStudioNorm in queryNorms -> score += 100
                    itemAlias in queryAliases -> score += 92
                    queryNorms.any { q -> q.length >= 3 && (itemStudioNorm.contains(q) || q.contains(itemStudioNorm)) } ->
                        score += 72
                    queryAliases.any { q -> q.length >= 3 && (itemAlias.contains(q) || q.contains(itemAlias)) } ->
                        score += 68
                }
            }

            if (wantsSubtitles) {
                if (itemIsSub) {
                    score += if (score > 0) 35 else 60
                } else if (score == 0) {
                    continue
                }
            } else if (itemIsSub && score == 0) {
                continue
            }

            if (wantsDubbing && itemVoiceTypeLower.contains("дубляж") && score > 0) {
                score += 12
            }

            if (score > bestScore) {
                bestScore = score
                bestItem = item
            }
        }

        return if (bestScore > 0) bestItem else null
    }

    internal fun parseVideoResponse(root: JsonObject): List<VideoStream> {
        val sources = root["sources"] as? JsonObject ?: return emptyList()

        fun sourceUrl(key: String): String? =
            sources[key]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let {
                NetworkHelper.normalizeUrl(it)
            }

        val url4k = sourceUrl("mpeg4kUrl")
        val url2k = sourceUrl("mpeg2kUrl") ?: sourceUrl("mpegQhdUrl")
        val url1080 = sourceUrl("mpegFullHdUrl")
        val url720 = sourceUrl("mpegHighUrl")
        val url480 = sourceUrl("mpegMediumUrl")
        val url360 = sourceUrl("mpegLowUrl")
        val hlsUrl = sourceUrl("hlsUrl")
        val dashUrl = sourceUrl("dashUrl")

        val streams = mutableListOf<VideoStream>()

        if (url4k != null) {
            streams.add(
                VideoStream(
                    qualityLabel = "2160p (4K)",
                    qualityRank = 2160,
                    url = url4k,
                    headers = PLAYBACK_HEADERS,
                    isHls = false,
                ),
            )
        }
        if (url2k != null) {
            streams.add(
                VideoStream(
                    qualityLabel = "1440p (2K)",
                    qualityRank = 1440,
                    url = url2k,
                    headers = PLAYBACK_HEADERS,
                    isHls = false,
                ),
            )
        }

        if (hlsUrl != null) {
            // Adaptive HLS on okcdn.ru includes all tracks up to 1080p (5.5-6.2 Mbps).
            // When no 2K/4K MP4 is present, returning the single adaptive HLS stream allows
            // ExoPlayer to expose every HLS rendition (1080p/720p/480p/360p + Auto) seamlessly.
            val hlsMaxRank = when {
                url1080 != null -> 1080
                url720 != null -> 720
                url480 != null -> 480
                url360 != null -> 360
                else -> 1080
            }
            streams.add(
                VideoStream(
                    qualityLabel = "${hlsMaxRank}p",
                    qualityRank = hlsMaxRank,
                    url = hlsUrl,
                    headers = PLAYBACK_HEADERS,
                    isHls = true,
                ),
            )
        } else {
            if (url1080 != null) {
                streams.add(VideoStream("1080p", 1080, url1080, PLAYBACK_HEADERS, isHls = false))
            }
            if (url720 != null) {
                streams.add(VideoStream("720p", 720, url720, PLAYBACK_HEADERS, isHls = false))
            }
            if (url480 != null) {
                streams.add(VideoStream("480p", 480, url480, PLAYBACK_HEADERS, isHls = false))
            }
            if (url360 != null) {
                streams.add(VideoStream("360p", 360, url360, PLAYBACK_HEADERS, isHls = false))
            }
            if (streams.isEmpty() && dashUrl != null) {
                streams.add(
                    VideoStream(
                        qualityLabel = "1080p",
                        qualityRank = 1080,
                        url = dashUrl,
                        headers = PLAYBACK_HEADERS,
                        isHls = false,
                        isDash = true,
                    ),
                )
            }
        }

        return streams.sortedByDescending { it.qualityRank }
    }

    internal fun buildEpisodeGroups(items: List<CvhPlaylistItem>): List<EpisodeGroup> {
        if (items.isEmpty()) return emptyList()

        // Prefer season 1 when a title has multiple season numbers mixed in, or keep all if single season.
        val distinctSeasons = items.map { it.season }.distinct()
        val scopedItems = if (distinctSeasons.size > 1 && 1 in distinctSeasons) {
            items.filter { it.season == 1 }
        } else {
            items
        }

        val grouped = linkedMapOf<String, MutableList<EpisodeSource>>()
        for (item in scopedItems) {
            val translationName = formatTranslationName(item.voiceStudio, item.voiceType)
            val ep = EpisodeSource(
                id = "cvh_${item.vkId}",
                numberSort = item.episodeSort,
                numberLabel = item.episodeLabel,
                iframeUrl = "$DIRECT_SCHEME_PREFIX${item.vkId}",
                translationName = translationName,
                playerName = "CVH",
            )
            grouped.getOrPut(translationName) { mutableListOf() }.add(ep)
        }

        return grouped.entries.map { (translation, eps) ->
            val sortedDistinct = eps
                .distinctBy { it.numberLabel }
                .sortedBy { it.numberSort }
            EpisodeGroup(
                id = "$translation::CVH",
                translationName = translation,
                playerName = "CVH",
                episodes = sortedDistinct,
                maxQualityHint = "1080p+",
            )
        }.sortedByDescending { it.episodes.size }
    }

    private fun formatTranslationName(voiceStudio: String?, voiceType: String?): String {
        val studio = voiceStudio?.trim().orEmpty()
        val type = voiceType?.trim().orEmpty()
        val isSub = type.contains("субтитр", ignoreCase = true)
        val isDub = type.contains("дубляж", ignoreCase = true)
        return when {
            isSub && studio.isNotBlank() -> "Субтитры $studio"
            isSub -> "Субтитры"
            isDub && studio.isNotBlank() -> "Дубляж $studio"
            studio.isNotBlank() -> "Озвучка $studio"
            type.isNotBlank() && !type.equals("Неизвестный", ignoreCase = true) -> type
            else -> "Оригинал"
        }
    }

    internal fun normalizeStudioKey(raw: String): String {
        var cleaned = raw.trim().lowercase().replace('ё', 'е')
        cleaned = VOICE_PREFIX_REGEX.replace(cleaned, "")
        return cleaned.replace(Regex("[^\\p{L}\\p{N}]+"), "")
    }

    private fun parseEpisodeSort(raw: String): Double {
        val cleaned = raw.replace(",", ".")
        val match = Regex("""\d+(\.\d+)?""").find(cleaned)
        return match?.value?.toDoubleOrNull() ?: 99_999.0
    }
}
