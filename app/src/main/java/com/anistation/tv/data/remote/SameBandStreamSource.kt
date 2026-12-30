package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.domain.provider.StreamSourceProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

internal data class SameBandSearchCandidate(
    val url: String,
    val title: String,
)

/**
 * Stream-only HD source for StudioBand (`sameband.studio`).
 *
 * Searches StudioBand's catalog, fetches the anime page -> player HTML -> JSON playlist,
 * and builds a direct 1080p/720p/480p HLS [EpisodeGroup] with zero WebView overhead.
 */
class SameBandStreamSource : StreamSourceProvider {

    companion object {
        const val ID = "sameband"
        private const val BASE_URL = "https://sameband.studio"
        private const val CACHE_TTL_MS = 15L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 48

        internal val PLAYBACK_HEADERS = mapOf(
            "Referer" to "$BASE_URL/",
            "Origin" to BASE_URL,
            "User-Agent" to NetworkHelper.DEFAULT_USER_AGENT,
        )

        private val ARTICLE_SPLIT_REGEX = Regex("""<article\b[^>]*class="[^"]*shortstory\b""", RegexOption.IGNORE_CASE)
        private val POSTER_TITLE_REGEX = Regex("""class="poster"[^>]*title="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val ANIME_HREF_REGEX = Regex("""href="(https?://sameband\.studio/anime/[^"]+\.html|/anime/[^"]+\.html)"""", RegexOption.IGNORE_CASE)
        private val IMG_ALT_REGEX = Regex("""<img\b[^>]*alt="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val PLAYER_IFRAME_REGEX = Regex("""src="((?:https?://sameband\.studio)?/v/play/[^"]+\.html)"""", RegexOption.IGNORE_CASE)
        private val PLAYLIST_FILE_REGEX = Regex("""file\s*:\s*["']([^"']+\.txt[^"']*)["']""", RegexOption.IGNORE_CASE)
        private val QUALITY_ENTRY_REGEX = Regex("""^\[(\d{3,4})p\](.+)$""")
        private val SNAPSHOT_SRC_REGEX = Regex("""src=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
        private val EPISODE_TITLE_NUM_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(?:серия|эпизод|ova|special)""", RegexOption.IGNORE_CASE)
        private val SEASON_NUMBER_REGEX = Regex(
            """(?:\b(\d+)\s*(?:й|ий|ой|nd|rd|th)?\s*(?:сезон|season|part|часть)\b|\b(?:сезон|season|part|часть)\s*(\d+)\b|\s(\d+)$)""",
            RegexOption.IGNORE_CASE,
        )
    }

    override val id: String = ID
    override val displayName: String = "SameBand (Студийная Банда)"
    override val shortBadge = "SBAND"
    override val description: String =
        "Прямые 1080p HLS-потоки официального сайта Студийной Банды без посредников"
    override val accentColorHex: Long = 0xFFEC4899
    override val maxQualityBadge: String = "1080p"

    private data class CachedGroups(
        val groups: List<EpisodeGroup>,
        val fetchedAtMs: Long,
    )

    private val groupsCache = ConcurrentHashMap<String, CachedGroups>()

    override suspend fun fetchEpisodeGroups(
        item: AnimeItem,
        otherTitles: List<String>,
    ): List<EpisodeGroup> = withContext(Dispatchers.IO) {
        val cacheKey = item.shikimoriId?.takeIf { it > 0 }?.let { "shiki:$it" }
            ?: "raw:${item.providerId}:${item.id}"
        val now = System.currentTimeMillis()
        groupsCache[cacheKey]?.takeIf { now - it.fetchedAtMs < CACHE_TTL_MS }?.let {
            return@withContext it.groups
        }

        val queries = buildSearchQueries(item, otherTitles)
        if (queries.isEmpty()) return@withContext emptyList()

        val allCandidates = linkedMapOf<String, SameBandSearchCandidate>()
        for (query in queries) {
            val found = runCatching { searchCandidates(query) }.getOrDefault(emptyList())
            found.forEach { allCandidates.putIfAbsent(it.url, it) }
            val topScore = allCandidates.values.maxOfOrNull { scoreCandidate(it, item, otherTitles) } ?: 0
            if (topScore >= 95) break
        }

        val best = allCandidates.values
            .map { it to scoreCandidate(it, item, otherTitles) }
            .filter { (_, score) -> score >= 75 }
            .maxByOrNull { it.second }
            ?.first
            ?: return@withContext emptyList()

        val animeHtml = runCatching {
            NetworkHelper.getText(
                url = best.url,
                headers = mapOf("Referer" to "$BASE_URL/"),
            )
        }.getOrNull() ?: return@withContext emptyList()

        val playerUrl = extractPlayerUrl(animeHtml) ?: return@withContext emptyList()
        val playerHtml = runCatching {
            NetworkHelper.getText(
                url = playerUrl,
                headers = mapOf("Referer" to best.url),
            )
        }.getOrNull() ?: return@withContext emptyList()

        val playlistUrl = extractPlaylistUrl(playerHtml) ?: return@withContext emptyList()
        val playlistRaw = runCatching {
            NetworkHelper.getText(
                url = playlistUrl,
                headers = mapOf("Referer" to playerUrl),
            )
        }.getOrNull() ?: return@withContext emptyList()

        val groups = parsePlaylistToGroups(playlistRaw, best.url)
        if (groups.isNotEmpty()) {
            if (groupsCache.size >= MAX_CACHE_ENTRIES) {
                groupsCache.clear()
            }
            groupsCache[cacheKey] = CachedGroups(groups, now)
        }
        groups
    }

    override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
        if (episode.directStreams.isNotEmpty()) {
            return StreamResolution.Direct(episode.directStreams)
        }
        return StreamResolution.Error("SameBand: прямые потоки не найдены для серии ${episode.numberLabel}")
    }

    private fun searchCandidates(query: String): List<SameBandSearchCandidate> {
        val form = FormBody.Builder()
            .add("do", "search")
            .add("subaction", "search")
            .add("search_start", "0")
            .add("full_search", "0")
            .add("result_from", "1")
            .add("story", query)
            .build()

        val request = Request.Builder()
            .url("$BASE_URL/index.php?do=search")
            .post(form)
            .header("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
            .header("Referer", "$BASE_URL/")
            .header("Origin", BASE_URL)
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            .build()

        val html = NetworkHelper.okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("SameBand search HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
        return parseSearchHtml(html)
    }

    internal fun parseSearchHtml(html: String): List<SameBandSearchCandidate> {
        val blocks = ARTICLE_SPLIT_REGEX.split(html)
        if (blocks.size <= 1) return emptyList()

        val seen = mutableSetOf<String>()
        val results = mutableListOf<SameBandSearchCandidate>()
        for (block in blocks.drop(1)) {
            val hrefRaw = ANIME_HREF_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim() ?: continue
            val url = NetworkHelper.normalizeUrl(hrefRaw, defaultHost = BASE_URL)
            if (!seen.add(url)) continue
            val title = POSTER_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim()
                ?: IMG_ALT_REGEX.find(block)?.groupValues?.getOrNull(1)?.trim()
                ?: continue
            if (title.isBlank()) continue
            results.add(SameBandSearchCandidate(url = url, title = unescapeBasicHtml(title)))
        }
        return results
    }

    internal fun extractPlayerUrl(animeHtml: String): String? {
        val raw = PLAYER_IFRAME_REGEX.find(animeHtml)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return encodePathSpaces(NetworkHelper.normalizeUrl(raw, defaultHost = BASE_URL))
    }

    internal fun extractPlaylistUrl(playerHtml: String): String? {
        val raw = PLAYLIST_FILE_REGEX.find(playerHtml)?.groupValues?.getOrNull(1)?.trim() ?: return null
        return encodePathSpaces(NetworkHelper.normalizeUrl(raw, defaultHost = BASE_URL))
    }

    internal fun parsePlaylistToGroups(playlistRaw: String, animeUrl: String): List<EpisodeGroup> {
        val arr = runCatching { NetworkHelper.json.parseToJsonElement(playlistRaw) as? JsonArray }
            .getOrNull() ?: return emptyList()
        if (arr.isEmpty()) return emptyList()

        val slugId = animeUrl.substringAfterLast('/').substringBeforeLast('.').ifBlank { "release" }
        val episodes = arr.mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val rawFile = obj["file"]?.asStringOrNull()?.trim().orEmpty()
            if (rawFile.isBlank()) return@mapIndexedNotNull null

            val streams = parseStreamsSpec(rawFile)
            if (streams.isEmpty()) return@mapIndexedNotNull null

            val rawTitleHtml = obj["title"]?.asStringOrNull().orEmpty()
            val previewUrl = SNAPSHOT_SRC_REGEX.find(rawTitleHtml)?.groupValues?.getOrNull(1)
                ?.trim()
                ?.takeIf { it.isNotBlank() }
                ?.let { encodePathSpaces(NetworkHelper.normalizeUrl(it, defaultHost = BASE_URL)) }

            val epLabel = EPISODE_TITLE_NUM_REGEX.find(rawTitleHtml)?.groupValues?.getOrNull(1)
                ?: (idx + 1).toString()
            val epSort = epLabel.toDoubleOrNull() ?: (idx + 1).toDouble()

            EpisodeSource(
                id = "sameband_${slugId}_$epLabel",
                numberSort = epSort,
                numberLabel = epLabel,
                previewUrl = previewUrl,
                directStreams = streams,
                translationName = "Озвучка Студийная Банда",
                playerName = "SameBand HLS",
                sourceProviderId = ID,
            )
        }.sortedBy { it.numberSort }

        if (episodes.isEmpty()) return emptyList()

        val maxRank = episodes.flatMap { it.directStreams }.maxOfOrNull { it.qualityRank } ?: 1080
        return listOf(
            EpisodeGroup(
                id = "sameband::$slugId",
                translationName = "Озвучка Студийная Банда",
                playerName = "SameBand HLS",
                episodes = episodes,
                maxQualityHint = "${maxRank}p",
                sourceProviderId = ID,
            ),
        )
    }

    internal fun parseStreamsSpec(rawFile: String): List<VideoStream> {
        val byRank = linkedMapOf<Int, VideoStream>()
        for (part in rawFile.split(',')) {
            val trimmed = part.trim()
            if (trimmed.isBlank()) continue
            val match = QUALITY_ENTRY_REGEX.find(trimmed)
            val rank: Int
            val rawPath: String
            if (match != null) {
                rank = match.groupValues[1].toIntOrNull() ?: 1080
                rawPath = match.groupValues[2].trim()
            } else {
                rank = 1080
                rawPath = trimmed
            }
            if (rawPath.isBlank()) continue
            val finalUrl = encodePathSpaces(NetworkHelper.normalizeUrl(rawPath, defaultHost = BASE_URL))
            val isHls = finalUrl.contains(".m3u8", ignoreCase = true)
            byRank[rank] = VideoStream(
                qualityLabel = "${rank}p",
                qualityRank = rank,
                url = finalUrl,
                headers = PLAYBACK_HEADERS,
                isHls = isHls,
            )
        }
        return byRank.values.sortedByDescending { it.qualityRank }
    }

    internal fun scoreCandidate(
        candidate: SameBandSearchCandidate,
        item: AnimeItem,
        otherTitles: List<String>,
    ): Int {
        val targetTitles = buildList {
            add(item.title)
            item.originalTitle?.let { add(it) }
            addAll(otherTitles)
        }.map { AnimeIdentityLogic.normalizeTitle(it) }.filter { it.length >= 2 }.distinct()

        val candNorm = AnimeIdentityLogic.normalizeTitle(candidate.title)
        if (candNorm.length < 2) return 0

        var bestTitleScore = 0
        for (target in targetTitles) {
            val s = when {
                target == candNorm -> 100
                candNorm.contains(target) && target.length >= 5 -> 78
                target.contains(candNorm) && candNorm.length >= 5 -> 76
                else -> tokenOverlapScore(target, candNorm)
            }
            if (s > bestTitleScore) bestTitleScore = s
        }
        if (bestTitleScore == 0) return 0

        val targetSeason = detectSeasonNumber(listOfNotNull(item.title, item.originalTitle))
        val candSeason = detectSeasonNumber(listOf(candidate.title))
        val seasonAdj = when {
            targetSeason == candSeason -> 10
            targetSeason != null && candSeason != null -> -50
            (targetSeason != null && targetSeason > 1) || (candSeason != null && candSeason > 1) -> -40
            else -> 0
        }

        return (bestTitleScore + seasonAdj).coerceAtLeast(0)
    }

    internal fun encodePathSpaces(url: String): String =
        url.replace(" ", "%20")

    private fun buildSearchQueries(item: AnimeItem, otherTitles: List<String>): List<String> =
        buildList {
            val ruTitle = item.title.trim()
            if (ruTitle.length >= 3) {
                add(ruTitle)
                // SameBand DLE search works best with concise keywords when titles have colons/subtitles.
                val shortKeyword = ruTitle.substringBefore(':').substringBefore('/').trim()
                if (shortKeyword.length >= 4 && !shortKeyword.equals(ruTitle, ignoreCase = true)) {
                    add(shortKeyword)
                }
            }
            item.originalTitle?.trim()?.takeIf { it.length >= 3 }?.let { add(it) }
            otherTitles.firstOrNull { it.trim().length >= 3 }?.trim()?.let { add(it) }
        }.distinctBy { it.lowercase() }.take(3)

    private fun detectSeasonNumber(titles: List<String>): Int? {
        for (raw in titles) {
            val match = SEASON_NUMBER_REGEX.find(raw.trim()) ?: continue
            val num = (match.groupValues[1].ifEmpty { match.groupValues[2].ifEmpty { match.groupValues[3] } })
                .toIntOrNull()
            if (num != null && num in 2..20) return num
        }
        return null
    }

    private fun tokenOverlapScore(a: String, b: String): Int {
        val aTokens = a.split(' ').filter { it.length >= 3 }.toSet()
        val bTokens = b.split(' ').filter { it.length >= 3 }.toSet()
        if (aTokens.isEmpty() || bTokens.isEmpty()) return 0
        val overlap = aTokens.intersect(bTokens).size
        if (overlap == 0) return 0
        val ratio = (2.0 * overlap) / (aTokens.size + bTokens.size).toDouble()
        return (ratio * 82.0).toInt()
    }

    private fun unescapeBasicHtml(input: String): String = input
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&")
}
