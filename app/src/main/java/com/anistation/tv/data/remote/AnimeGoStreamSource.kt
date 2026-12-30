package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.provider.StreamSourceProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

internal data class AnimeGoSearchCandidate(
    val animegoId: String,
    val slugPath: String,
    val russianTitle: String,
    val originalTitle: String?,
    val year: Int?,
)

internal data class AnimeGoAniboomTrack(
    val embedUrl: String,
    val translationId: String,
    val translationTitle: String,
)

internal data class AnimeGoPlayerSnapshot(
    val cvhShikimoriId: Int?,
    val totalEpisodes: Int?,
    val aniboomTracks: List<AnimeGoAniboomTrack>,
)

/**
 * Stream-only HD source powered by AnimeGO (`animego.me`) + Aniboom (`aniboom.one`).
 *
 * Matches titles by query + exact Shikimori ID verification (when CVH links are present in
 * `/player/{id}`), builds 1080p Aniboom episode groups across all available dubbings/subtitles,
 * and resolves direct HLS/DASH streams + skip markers + timeline preview tiles natively.
 */
class AnimeGoStreamSource(
    private val aniboomExtractor: AniboomStreamExtractor = AniboomStreamExtractor(),
) : StreamSourceProvider {

    companion object {
        const val ID = "aniboom"
        private const val BASE_URL = "https://animego.me"
        private const val CACHE_TTL_MS = 15L * 60L * 1000L
        private const val MAX_CACHE_ENTRIES = 48

        private val GRID_ITEM_SPLIT_REGEX = Regex("""<div\b[^>]*class="[^"]*\bani-grid__item(?:\s|")""")
        private val ANIME_LINK_REGEX = Regex("""href="(/anime/[a-z0-9-]+-(\d+))"[^>]*>""", RegexOption.IGNORE_CASE)
        private val LINK_TITLE_REGEX = Regex(
            """<a\b[^>]*title="([^"]+)"[^>]*href="(/anime/[a-z0-9-]+-(\d+))"|<a\b[^>]*href="(/anime/[a-z0-9-]+-(\d+))"[^>]*title="([^"]+)"""",
            RegexOption.IGNORE_CASE,
        )
        private val IMG_ALT_REGEX = Regex("""<img\b[^>]*alt="([^"]+)"""", RegexOption.IGNORE_CASE)
        private val ORIG_TITLE_REGEX = Regex(
            """<div\b[^>]*class="[^"]*fw-lighter[^"]*small[^"]*"[^>]*>\s*([^<]+?)\s*</div>""",
            RegexOption.IGNORE_CASE,
        )
        private val YEAR_REGEX = Regex("""\b(19[6-9]\d|20[0-3]\d)\b""")

        private val BUTTON_TAG_REGEX = Regex("""<button\b[^>]*data-player="[^"]*"[^>]*>""", RegexOption.IGNORE_CASE)
        private val ATTR_REGEX = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")
        private val CVH_SHIKI_ID_REGEX = Regex("""cdn-iframe/(\d+)/""", RegexOption.IGNORE_CASE)
        private val TOTAL_EPISODES_REGEX = Regex("""data-anime-player-episodes-total-value="(\d+)"""", RegexOption.IGNORE_CASE)
        private val EPISODE_NUMBER_REGEX = Regex("""data-episode-number="([^"]+)"""", RegexOption.IGNORE_CASE)

        private val SEASON_NUMBER_REGEX = Regex(
            """(?:\b(\d+)\s*(?:й|ий|ой|nd|rd|th)?\s*(?:сезон|season|part|часть)\b|\b(?:сезон|season|part|часть)\s*(\d+)\b|\s(\d+)$)""",
            RegexOption.IGNORE_CASE,
        )
        private val SUB_MARKER_REGEX = Regex("""субтитр|\bsub(?:s|titles?)?\b""", RegexOption.IGNORE_CASE)
        private val DUB_MARKER_REGEX = Regex("""дубляж|\bdubbing\b""", RegexOption.IGNORE_CASE)
    }

    override val id: String = ID
    override val displayName: String = "AnimeGO / Aniboom"
    override val shortBadge: String = "ANIBOOM"
    override val description: String =
        "Прямые 1080p HLS/DASH потоки для большинства озвучек, таймкоды опенингов и превью таймлайна"
    override val accentColorHex: Long = 0xFF06B6D4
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

        val allCandidates = linkedMapOf<String, AnimeGoSearchCandidate>()
        for (query in queries) {
            val found = runCatching { searchCandidates(query) }.getOrDefault(emptyList())
            found.forEach { allCandidates.putIfAbsent(it.animegoId, it) }
            val topScore = allCandidates.values.maxOfOrNull { scoreCandidate(it, item, otherTitles) } ?: 0
            if (topScore >= 95) break
        }

        if (allCandidates.isEmpty()) return@withContext emptyList()

        val ranked = allCandidates.values
            .map { it to scoreCandidate(it, item, otherTitles) }
            .filter { (_, score) -> score >= 45 }
            .sortedByDescending { it.second }
            .take(3)

        val expectedShikiId = item.shikimoriId?.takeIf { it > 0 }

        for ((candidate, score) in ranked) {
            val snapshot = runCatching { fetchPlayerSnapshot(candidate) }.getOrNull() ?: continue
            if (snapshot.aniboomTracks.isEmpty()) continue

            if (expectedShikiId != null && snapshot.cvhShikimoriId != null) {
                if (snapshot.cvhShikimoriId != expectedShikiId) {
                    continue
                }
            } else if (score < 78) {
                // Without Shikimori ID confirmation, require a strong title/season match.
                continue
            }

            val episodeNumbers = runCatching { fetchEpisodeNumbers(candidate) }
                .getOrDefault(emptyList())
                .ifEmpty {
                    val count = (snapshot.totalEpisodes ?: item.episodesAired ?: item.episodesTotal ?: 1)
                        .coerceIn(1, 2000)
                    (1..count).map { it.toString() }
                }

            val groups = buildEpisodeGroups(
                animegoId = candidate.animegoId,
                tracks = snapshot.aniboomTracks,
                episodeNumbers = episodeNumbers,
            )

            if (groups.isNotEmpty()) {
                if (groupsCache.size >= MAX_CACHE_ENTRIES) {
                    groupsCache.clear()
                }
                groupsCache[cacheKey] = CachedGroups(groups, now)
                return@withContext groups
            }
        }

        emptyList()
    }

    override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
        val iframeUrl = episode.iframeUrl?.trim().orEmpty()
        if (iframeUrl.isBlank()) {
            return StreamResolution.Error("Не найдена ссылка Aniboom для серии ${episode.numberLabel}")
        }
        val extracted = runCatching { aniboomExtractor.extractWithMetadata(iframeUrl) }.getOrNull()
        if (extracted != null && extracted.streams.isNotEmpty()) {
            return StreamResolution.Direct(
                streams = extracted.streams,
                fallbackIframeUrl = iframeUrl,
                previewTiles = extracted.previewTiles,
                openingStartSec = extracted.openingStartSec,
                openingEndSec = extracted.openingEndSec,
                endingStartSec = extracted.endingStartSec,
                endingEndSec = extracted.endingEndSec,
            )
        }
        return StreamResolution.Error("Aniboom: поток 1080p недоступен для серии ${episode.numberLabel}")
    }

    private suspend fun searchCandidates(query: String): List<AnimeGoSearchCandidate> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val html = NetworkHelper.getText(
            url = "$BASE_URL/search/anime?q=$encoded",
            headers = mapOf(
                "Referer" to "$BASE_URL/",
                "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                "Accept-Language" to "ru-RU,ru;q=0.9",
            ),
        )
        return parseSearchHtml(html)
    }

    private suspend fun fetchPlayerSnapshot(candidate: AnimeGoSearchCandidate): AnimeGoPlayerSnapshot? {
        val (code, elem) = NetworkHelper.requestJson(
            method = "GET",
            url = "$BASE_URL/player/${candidate.animegoId}",
            headers = mapOf(
                "Referer" to "$BASE_URL${candidate.slugPath}",
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*",
                "Accept-Language" to "ru-RU,ru;q=0.9",
            ),
        )
        if (code !in 200..299 || elem !is JsonObject) return null
        val contentHtml = (elem["data"] as? JsonObject)?.get("content")?.asStringOrNull()
            ?: elem["content"]?.asStringOrNull()
            ?: return null
        return parsePlayerHtml(contentHtml)
    }

    private suspend fun fetchEpisodeNumbers(candidate: AnimeGoSearchCandidate): List<String> {
        val (code, elem) = NetworkHelper.requestJson(
            method = "GET",
            url = "$BASE_URL/player/${candidate.animegoId}/episodes",
            headers = mapOf(
                "Referer" to "$BASE_URL${candidate.slugPath}",
                "X-Requested-With" to "XMLHttpRequest",
                "Accept" to "application/json, text/plain, */*",
            ),
        )
        if (code !in 200..299 || elem !is JsonObject) return emptyList()
        val contentHtml = (elem["data"] as? JsonObject)?.get("content")?.asStringOrNull()
            ?: elem["content"]?.asStringOrNull()
            ?: return emptyList()
        return parseEpisodesHtml(contentHtml)
    }

    internal fun parseSearchHtml(html: String): List<AnimeGoSearchCandidate> {
        val blocks = GRID_ITEM_SPLIT_REGEX.split(html)
        if (blocks.size <= 1) return emptyList()

        val seen = mutableSetOf<String>()
        val results = mutableListOf<AnimeGoSearchCandidate>()
        for (block in blocks.drop(1)) {
            val titledMatch = LINK_TITLE_REGEX.find(block)
            val slugPath: String
            val animegoId: String
            var ruTitle: String

            if (titledMatch != null) {
                if (titledMatch.groupValues[2].isNotEmpty()) {
                    ruTitle = aniboomExtractor.unescapeHtmlEntities(titledMatch.groupValues[1]).trim()
                    slugPath = titledMatch.groupValues[2]
                    animegoId = titledMatch.groupValues[3]
                } else {
                    slugPath = titledMatch.groupValues[4]
                    animegoId = titledMatch.groupValues[5]
                    ruTitle = aniboomExtractor.unescapeHtmlEntities(titledMatch.groupValues[6]).trim()
                }
            } else {
                val linkMatch = ANIME_LINK_REGEX.find(block) ?: continue
                slugPath = linkMatch.groupValues[1]
                animegoId = linkMatch.groupValues[2]
                ruTitle = IMG_ALT_REGEX.find(block)?.groupValues?.getOrNull(1)
                    ?.let { aniboomExtractor.unescapeHtmlEntities(it).trim() }
                    .orEmpty()
            }

            if (animegoId.isBlank() || !seen.add(animegoId)) continue
            val origTitle = ORIG_TITLE_REGEX.find(block)?.groupValues?.getOrNull(1)
                ?.let { aniboomExtractor.unescapeHtmlEntities(it).trim() }
                ?.takeIf { it.isNotBlank() }
            if (ruTitle.isBlank()) ruTitle = origTitle.orEmpty()
            if (ruTitle.isBlank()) continue

            val year = YEAR_REGEX.find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
            results.add(
                AnimeGoSearchCandidate(
                    animegoId = animegoId,
                    slugPath = slugPath,
                    russianTitle = ruTitle,
                    originalTitle = origTitle,
                    year = year,
                ),
            )
        }
        return results
    }

    internal fun parsePlayerHtml(html: String): AnimeGoPlayerSnapshot {
        val cvhShikiId = CVH_SHIKI_ID_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val totalEpisodes = TOTAL_EPISODES_REGEX.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()

        val tracks = mutableListOf<AnimeGoAniboomTrack>()
        val seenKeys = mutableSetOf<String>()

        for (btnMatch in BUTTON_TAG_REGEX.findAll(html)) {
            val tag = btnMatch.value
            val attrs = mutableMapOf<String, String>()
            for (attr in ATTR_REGEX.findAll(tag)) {
                attrs[attr.groupValues[1].lowercase()] = aniboomExtractor.unescapeHtmlEntities(attr.groupValues[2])
            }

            val rawPlayer = attrs["data-player"]?.trim().orEmpty()
            val slug = attrs["data-provider-slug"]?.trim()?.lowercase().orEmpty()
            val isAniboom = slug == "aniboom" || rawPlayer.contains("aniboom.one/embed/", ignoreCase = true)
            if (!isAniboom || rawPlayer.isBlank()) continue

            val normalizedUrl = NetworkHelper.normalizeUrl(rawPlayer, defaultHost = "https://aniboom.one")
            val parsedUrl = normalizedUrl.toHttpUrlOrNull()
            val urlTranslation = parsedUrl?.queryParameter("translation")?.takeIf { it.isNotBlank() }
            val translationId = urlTranslation
                ?: attrs["data-translation-id"]?.takeIf { it.isNotBlank() }
                ?: attrs["data-ptranslation"]?.takeIf { it.isNotBlank() }
                ?: tracks.size.toString()

            val title = attrs["data-translation-title"]?.trim().orEmpty()
                .ifBlank { "Озвучка #$translationId" }

            val dedupKey = "${parsedUrl?.encodedPath.orEmpty()}::$translationId"
            if (!seenKeys.add(dedupKey)) continue

            tracks.add(
                AnimeGoAniboomTrack(
                    embedUrl = normalizedUrl,
                    translationId = translationId,
                    translationTitle = title,
                ),
            )
        }

        return AnimeGoPlayerSnapshot(
            cvhShikimoriId = cvhShikiId,
            totalEpisodes = totalEpisodes,
            aniboomTracks = tracks,
        )
    }

    internal fun parseEpisodesHtml(html: String): List<String> =
        EPISODE_NUMBER_REGEX.findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

    internal fun buildEpisodeGroups(
        animegoId: String,
        tracks: List<AnimeGoAniboomTrack>,
        episodeNumbers: List<String>,
    ): List<EpisodeGroup> {
        if (tracks.isEmpty() || episodeNumbers.isEmpty()) return emptyList()

        return tracks.mapNotNull { track ->
            val formattedTranslation = formatTranslationName(track.translationTitle)
            val episodes = episodeNumbers.map { epNum ->
                val epEmbedUrl = buildEpisodeEmbedUrl(track.embedUrl, epNum)
                EpisodeSource(
                    id = "aniboom_${animegoId}_${track.translationId}_$epNum",
                    numberSort = parseEpisodeSort(epNum),
                    numberLabel = epNum,
                    iframeUrl = epEmbedUrl,
                    translationName = formattedTranslation,
                    playerName = "Aniboom",
                    sourceProviderId = ID,
                )
            }.sortedBy { it.numberSort }

            if (episodes.isEmpty()) return@mapNotNull null

            EpisodeGroup(
                id = "aniboom::${animegoId}::${track.translationId}",
                translationName = formattedTranslation,
                playerName = "Aniboom",
                episodes = episodes,
                maxQualityHint = "1080p",
                sourceProviderId = ID,
            )
        }
    }

    internal fun buildEpisodeEmbedUrl(templateEmbedUrl: String, episodeNumber: String): String {
        val parsed = templateEmbedUrl.toHttpUrlOrNull() ?: return templateEmbedUrl
        val builder = parsed.newBuilder()
            .removeAllQueryParameters("episode")
            .removeAllQueryParameters("episodes")
            .removeAllQueryParameters("parent")
            .addQueryParameter("episode", episodeNumber)
        return builder.build().toString()
    }

    internal fun scoreCandidate(
        candidate: AnimeGoSearchCandidate,
        item: AnimeItem,
        otherTitles: List<String>,
    ): Int {
        val targetTitles = buildList {
            add(item.title)
            item.originalTitle?.let { add(it) }
            addAll(otherTitles)
        }.map { AnimeIdentityLogic.normalizeTitle(it) }.filter { it.length >= 2 }.distinct()

        val candTitles = listOfNotNull(candidate.russianTitle, candidate.originalTitle)
            .map { AnimeIdentityLogic.normalizeTitle(it) }
            .filter { it.length >= 2 }
            .distinct()

        var bestTitleScore = 0
        for (target in targetTitles) {
            for (cand in candTitles) {
                val s = when {
                    target == cand -> 100
                    cand.contains(target) && target.length >= 5 -> 74
                    target.contains(cand) && cand.length >= 5 -> 70
                    else -> tokenOverlapScore(target, cand)
                }
                if (s > bestTitleScore) bestTitleScore = s
            }
        }
        if (bestTitleScore == 0) return 0

        val targetSeason = detectSeasonNumber(listOfNotNull(item.title, item.originalTitle))
        val candSeason = detectSeasonNumber(listOfNotNull(candidate.russianTitle, candidate.originalTitle))
        val seasonAdj = when {
            targetSeason == candSeason -> 8
            targetSeason != null && candSeason != null -> -45
            (targetSeason != null && targetSeason > 1) || (candSeason != null && candSeason > 1) -> -35
            else -> 0
        }

        val yearAdj = when {
            item.year != null && candidate.year != null && item.year == candidate.year -> 10
            item.year != null && candidate.year != null && kotlin.math.abs(item.year - candidate.year) >= 2 -> -15
            else -> 0
        }

        return (bestTitleScore + seasonAdj + yearAdj).coerceAtLeast(0)
    }

    internal fun formatTranslationName(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "Озвучка"
        val lower = trimmed.lowercase()
        return when {
            lower.startsWith("озвучка ") || lower.startsWith("дубляж ") || lower.startsWith("субтитры ") -> trimmed
            SUB_MARKER_REGEX.containsMatchIn(lower) -> trimmed
            DUB_MARKER_REGEX.containsMatchIn(lower) -> trimmed
            else -> "Озвучка $trimmed"
        }
    }

    private fun buildSearchQueries(item: AnimeItem, otherTitles: List<String>): List<String> =
        buildList {
            item.originalTitle?.trim()?.takeIf { it.length >= 2 }?.let { add(it) }
            item.title.trim().takeIf { it.length >= 2 }?.let { add(it) }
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
        return (ratio * 72.0).toInt()
    }

    private fun parseEpisodeSort(raw: String): Double {
        val cleaned = raw.replace(',', '.')
        val match = Regex("""\d+(\.\d+)?""").find(cleaned)
        return match?.value?.toDoubleOrNull() ?: 99_999.0
    }
}
