package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.RelatedAnimeItem
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.TrailerUtils
import com.anistation.tv.domain.provider.AnimeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLEncoder
import java.util.ArrayDeque
import java.util.Calendar

data class ShikimoriBatchAnime(
    val item: AnimeItem,
    val franchise: String? = null,
)

/**
 * Shikimori (shikimori.io/api) metadata, catalog, related & recommendations provider.
 * Resolves playable episode streams via YummyAnime / Kodik matching by Shikimori ID or title.
 */
class ShikimoriProvider(
    private val yummyProvider: YummyAnimeProvider,
    private val aniLibriaProvider: AniLibriaProvider? = null,
    private val cvhExtractor: CvhStreamExtractor = CvhStreamExtractor(),
) : AnimeProvider {

    companion object {
        const val ID = "shikimori"
        private const val PRIMARY_HOST = "https://shikimori.io"
        private const val FALLBACK_HOST = "https://shikimori.one"
        private const val USER_AGENT = "AniStationTV/1.12 (Android TV)"
        private const val MAX_REQUESTS_PER_MINUTE = 80
        private const val NETWORK_ERROR_MESSAGE =
            "Shikimori (shikimori.io) недоступен в вашей сети. Попробуйте включить DNS-over-HTTPS (Cloudflare или AdGuard) в Настройках."
        private val BBCODE_TAG_REGEX = Regex("""\[/?[a-zA-Z0-9_]+(?:=[^\]]*)?\]""")
    }

    override val id: String = ID
    override val displayName: String = "Shikimori"
    override val shortBadge: String = "SHIKI"
    override val description: String =
        "Крупнейшая база аниме с рейтингами, связями и рекомендациями; воспроизведение через YummyAnime / Kodik"
    override val accentColorHex: Long = 0xFF8B5CF6

    @Volatile
    private var cachedGenres: List<GenreOption>? = null

    @Volatile
    private var activeHost: String = PRIMARY_HOST

    private val rateLimitMutex = Mutex()
    private var lastRequestTs: Long = 0L
    private val minuteRequestTimestamps = ArrayDeque<Long>()

    private suspend fun awaitRateLimitSlot() {
        rateLimitMutex.withLock {
            val now = System.currentTimeMillis()
            // Enforce sliding minute quota (80 req / 60s, safely under Shikimori's 90/min limit)
            while (minuteRequestTimestamps.isNotEmpty() && now - minuteRequestTimestamps.first() >= 60_000L) {
                minuteRequestTimestamps.removeFirst()
            }
            if (minuteRequestTimestamps.size >= MAX_REQUESTS_PER_MINUTE) {
                val oldest = minuteRequestTimestamps.first()
                val minuteWaitMs = (60_050L - (now - oldest)).coerceAtLeast(0L)
                if (minuteWaitMs > 0L) delay(minuteWaitMs)
            }
            val afterMinuteWait = System.currentTimeMillis()
            val spacingWaitMs = 320L - (afterMinuteWait - lastRequestTs)
            if (spacingWaitMs > 0L) delay(spacingWaitMs)

            val ts = System.currentTimeMillis()
            lastRequestTs = ts
            while (minuteRequestTimestamps.isNotEmpty() && ts - minuteRequestTimestamps.first() >= 60_000L) {
                minuteRequestTimestamps.removeFirst()
            }
            minuteRequestTimestamps.addLast(ts)
        }
    }

    private suspend fun executeRequest(
        host: String,
        path: String,
        method: String = "GET",
        jsonBody: String? = null,
    ): Pair<Int, JsonElement?> {
        repeat(2) { attempt ->
            awaitRateLimitSlot()
            val (code, elem) = NetworkHelper.requestJson(
                method = method,
                url = "$host/api$path",
                headers = mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept" to "application/json",
                ),
                jsonBody = jsonBody,
            )
            if (code == 429 && attempt == 0) {
                delay(1_200L)
                return@repeat
            }
            return code to elem
        }
        return 429 to null
    }

    private fun mapHttpError(code: Int): IOException = when (code) {
        403 -> IOException(
            "Shikimori отклонил запрос (HTTP 403 / защита Cloudflare). Попробуйте включить DNS-over-HTTPS или использовать YummyAnime / AniLibria.",
        )
        429 -> IOException(
            "Shikimori временно ограничил частоту запросов (HTTP 429). Повторите через несколько секунд.",
        )
        in 500..599 -> IOException(
            "Сервер Shikimori временно недоступен (HTTP $code). Повторите попытку позже.",
        )
        else -> IOException("Shikimori API HTTP $code")
    }

    private suspend fun getJson(path: String): JsonElement {
        val primaryResult = try {
            executeRequest(PRIMARY_HOST, path)
        } catch (e: CancellationException) {
            throw e
        } catch (primaryErr: IOException) {
            // Network/DNS/connect/TLS failure on shikimori.io -> try shikimori.one fallback mirror
            val fallbackResult = try {
                executeRequest(FALLBACK_HOST, path)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                throw IOException(NETWORK_ERROR_MESSAGE, primaryErr)
            }
            val (fbCode, fbElem) = fallbackResult
            if (fbCode in 200..299 && fbElem != null) {
                activeHost = FALLBACK_HOST
                return fbElem
            }
            throw mapHttpError(fbCode)
        }

        val (code, elem) = primaryResult
        if (code in 200..299 && elem != null) {
            activeHost = PRIMARY_HOST
            return elem
        }
        throw mapHttpError(code)
    }

    override suspend fun getHomeSections(): List<CatalogSection> = coroutineScope {
        val popularDeferred = async {
            runCatching {
                parseAnimeArray(getJson("/animes?limit=18&order=popularity"))
            }
        }
        val ongoingDeferred = async {
            runCatching {
                parseAnimeArray(getJson("/animes?limit=18&status=ongoing&order=popularity"))
            }
        }
        val topDeferred = async {
            runCatching {
                parseAnimeArray(getJson("/animes?limit=18&order=ranked"))
            }
        }

        val popularRes = popularDeferred.await()
        val ongoingRes = ongoingDeferred.await()
        val topRes = topDeferred.await()

        val errors = listOfNotNull(
            popularRes.exceptionOrNull(),
            ongoingRes.exceptionOrNull(),
            topRes.exceptionOrNull(),
        )
        errors.firstOrNull { it is CancellationException }?.let { throw it }

        val sections = buildList {
            popularRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("shiki_popular", "Популярное на Shikimori", "Самые популярные тайтлы", ID, it))
            }
            ongoingRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("shiki_ongoing", "Онгоинги Shikimori", "Текущий сезон", ID, it))
            }
            topRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("shiki_top", "Топ рейтинга Shikimori", "Лучшее по оценкам сообщества", ID, it))
            }
        }

        if (sections.isEmpty() && errors.isNotEmpty()) {
            throw errors.first()
        }
        sections
    }

    override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> {
        val orderParam = when (filter.sort) {
            CatalogSort.POPULAR -> "popularity"
            CatalogSort.RATING -> "ranked"
            CatalogSort.NEWEST -> "aired_on"
            CatalogSort.UPDATED -> "aired_on"
        }
        val params = buildList {
            add("limit=24")
            add("page=${page + 1}")
            add("order=$orderParam")
            when (filter.status) {
                CatalogStatus.ONGOING -> add("status=ongoing")
                CatalogStatus.RELEASED -> add("status=released")
                CatalogStatus.ALL -> Unit
            }
            filter.genre?.takeIf { it.isNotBlank() }?.let {
                add("genre=${URLEncoder.encode(it, "UTF-8")}")
            }
            filter.type.shikiParam?.let { add("kind=$it") }
            if (filter.yearFrom != null || filter.yearTo != null) {
                val currentYear = Calendar.getInstance().get(Calendar.YEAR)
                val from = filter.yearFrom ?: 1960
                val to = filter.yearTo ?: (currentYear + 1)
                add("season=${from}_${to}")
            }
        }
        return parseAnimeArray(getJson("/animes?${params.joinToString("&")}"))
    }

    override suspend fun search(query: String, page: Int): List<AnimeItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        return parseAnimeArray(getJson("/animes?search=$encoded&limit=24&page=${page + 1}"))
    }

    override suspend fun getGenres(): List<GenreOption> {
        cachedGenres?.let { return it }
        val elem = getJson("/genres")
        val arr = elem as? JsonArray ?: return emptyList()
        val parsed = arr.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val entryType = obj["entry_type"]?.asStringOrNull() ?: obj["kind"]?.asStringOrNull()
            if (!entryType.equals("anime", ignoreCase = true)) return@mapNotNull null
            val id = obj["id"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val russian = obj["russian"]?.asStringOrNull()?.trim().orEmpty()
            val name = obj["name"]?.asStringOrNull()?.trim().orEmpty()
            val label = russian.ifBlank { name }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            GenreOption(id = id, name = label)
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }

        if (parsed.isNotEmpty()) {
            cachedGenres = parsed
        }
        return parsed
    }

    override suspend fun getRecommendations(animeId: String): List<AnimeItem> {
        val elem = getJson("/animes/$animeId/similar")
        return parseAnimeArray(elem).take(12)
    }

    /**
     * Batch-hydrates up to 30 anime by MAL/Shikimori IDs via Shikimori GraphQL in a single HTTP request,
     * returning localized titles, posters, ratings, genres, and franchise keys for recommendation ranking (ADR-0012).
     */
    suspend fun fetchAnimesBatchGraphQl(ids: List<Int>): List<ShikimoriBatchAnime> {
        val cleanIds = ids.filter { it > 0 }.distinct().take(30)
        if (cleanIds.isEmpty()) return emptyList()

        val idCsv = cleanIds.joinToString(",")
        val query = """
            query {
              animes(ids: "$idCsv", limit: ${cleanIds.size}) {
                id
                name
                russian
                score
                status
                kind
                episodes
                episodesAired
                franchise
                airedOn { year }
                poster { originalUrl mainUrl }
                genres { russian name }
              }
            }
        """.trimIndent()

        val payload = buildJsonObject { put("query", query) }.toString()
        val (code, elem) = try {
            executeRequest(PRIMARY_HOST, "/graphql", method = "POST", jsonBody = payload)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            executeRequest(FALLBACK_HOST, "/graphql", method = "POST", jsonBody = payload)
        }
        if (code !in 200..299 || elem == null) return emptyList()

        val dataObj = (elem as? JsonObject)?.get("data") as? JsonObject ?: return emptyList()
        val arr = dataObj["animes"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val shikiId = obj["id"]?.asIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            val russian = obj["russian"]?.asStringOrNull()?.trim().orEmpty()
            val name = obj["name"]?.asStringOrNull()?.trim().orEmpty()
            val title = russian.ifBlank { name }.ifBlank { "Аниме #$shikiId" }
            val origTitle = name.takeIf { it.isNotBlank() && it != title }
            val posterObj = obj["poster"] as? JsonObject
            val cardPosterPath = posterObj?.get("mainUrl")?.asStringOrNull()
                ?: posterObj?.get("originalUrl")?.asStringOrNull()
            val backdropPath = posterObj?.get("originalUrl")?.asStringOrNull()
                ?: posterObj?.get("mainUrl")?.asStringOrNull()
            val posterUrl = NetworkHelper.normalizeUrl(cardPosterPath, activeHost)
            val backdropUrl = NetworkHelper.normalizeUrl(backdropPath, activeHost).ifBlank { posterUrl }
            val year = (obj["airedOn"] as? JsonObject)?.get("year")?.asIntOrNull()?.takeIf { it > 1900 }
            val genres = (obj["genres"] as? JsonArray)?.mapNotNull { g ->
                val gObj = g as? JsonObject ?: return@mapNotNull null
                gObj["russian"]?.asStringOrNull()?.takeIf(String::isNotBlank)
                    ?: gObj["name"]?.asStringOrNull()?.takeIf(String::isNotBlank)
            }.orEmpty()
            val franchise = obj["franchise"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }

            ShikimoriBatchAnime(
                item = AnimeItem(
                    providerId = ID,
                    id = shikiId.toString(),
                    title = title,
                    originalTitle = origTitle,
                    posterUrl = posterUrl,
                    backdropUrl = backdropUrl,
                    year = year,
                    rating = obj["score"]?.asDoubleOrNull()?.takeIf { it > 0.0 },
                    episodesAired = obj["episodesAired"]?.asIntOrNull()?.takeIf { it > 0 },
                    episodesTotal = obj["episodes"]?.asIntOrNull()?.takeIf { it > 0 },
                    status = mapStatus(obj["status"]?.asStringOrNull()),
                    type = mapKind(obj["kind"]?.asStringOrNull()),
                    genres = genres,
                    shikimoriId = shikiId,
                ),
                franchise = franchise,
            )
        }
    }

    /**
     * Batch-fetches original 16:9 anime screenshots for up to 30 Shikimori IDs in a single
     * GraphQL request for the Ambient Screensaver, falling back gracefully on network errors.
     */
    suspend fun fetchScreenshotsBatchGraphQl(ids: List<Int>): Map<Int, List<String>> {
        val cleanIds = ids.filter { it > 0 }.distinct().take(30)
        if (cleanIds.isEmpty()) return emptyMap()

        val idCsv = cleanIds.joinToString(",")
        val query = """
            query {
              animes(ids: "$idCsv", limit: ${cleanIds.size}) {
                id
                screenshots { originalUrl }
              }
            }
        """.trimIndent()

        val payload = buildJsonObject { put("query", query) }.toString()
        val (code, elem) = try {
            executeRequest(PRIMARY_HOST, "/graphql", method = "POST", jsonBody = payload)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            executeRequest(FALLBACK_HOST, "/graphql", method = "POST", jsonBody = payload)
        }
        if (code !in 200..299 || elem == null) return emptyMap()

        val dataObj = (elem as? JsonObject)?.get("data") as? JsonObject ?: return emptyMap()
        val arr = dataObj["animes"] as? JsonArray ?: return emptyMap()
        val result = linkedMapOf<Int, List<String>>()
        for (entry in arr) {
            val obj = entry as? JsonObject ?: continue
            val shikiId = obj["id"]?.asIntOrNull()?.takeIf { it > 0 } ?: continue
            val shots = (obj["screenshots"] as? JsonArray)?.mapNotNull { s ->
                val rawUrl = (s as? JsonObject)?.get("originalUrl")?.asStringOrNull()
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: return@mapNotNull null
                NetworkHelper.normalizeUrl(rawUrl, activeHost)
            }.orEmpty().distinct()
            if (shots.isNotEmpty()) {
                result[shikiId] = shots
            }
        }
        return result
    }

    override suspend fun getLatestEpisodeCount(animeId: String): Int? {
        val obj = getJson("/animes/$animeId").jsonObject
        val aired = obj["episodes_aired"]?.asIntOrNull()?.takeIf { it > 0 }
        val total = obj["episodes"]?.asIntOrNull()?.takeIf { it > 0 }
        return aired ?: total
    }

    override suspend fun getAnimeDetails(animeId: String): AnimeDetails = coroutineScope {
        val detailDeferred = async { getJson("/animes/$animeId").jsonObject }
        val relatedDeferred = async {
            runCatching { parseRelatedArray(getJson("/animes/$animeId/related")) }.getOrElse { emptyList() }
        }
        val similarDeferred = async {
            runCatching { getRecommendations(animeId) }.getOrElse { emptyList() }
        }

        val detailObj = detailDeferred.await()
        val baseItem = parseAnimeObject(detailObj)

        val otherTitles = buildList {
            detailObj["name"]?.asStringOrNull()?.takeIf { it.isNotBlank() && it != baseItem.title }?.let { add(it) }
            (detailObj["english"] as? JsonArray)?.mapNotNull { it.asStringOrNull()?.takeIf(String::isNotBlank) }?.let { addAll(it) }
            (detailObj["japanese"] as? JsonArray)?.mapNotNull { it.asStringOrNull()?.takeIf(String::isNotBlank) }?.let { addAll(it) }
            (detailObj["synonyms"] as? JsonArray)?.mapNotNull { it.asStringOrNull()?.takeIf(String::isNotBlank) }?.let { addAll(it) }
        }.distinct()

        val studios = (detailObj["studios"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("name")?.asStringOrNull()?.takeIf(String::isNotBlank) }
            ?.distinct()
            ?: emptyList()

        val ageRating = mapAgeRating(detailObj["rating"]?.asStringOrNull())
        val shikiTrailerUrl = extractTrailerUrl(detailObj["videos"])

        // Resolve playable episodes through YummyAnime / Kodik using Shikimori ID or title
        val yummyMatch = runCatching {
            val shikiId = baseItem.shikimoriId
            yummyProvider.findByExternalIds(
                shikimoriId = shikiId,
                anilibriaAlias = null,
                title = baseItem.title,
            ) ?: baseItem.originalTitle?.let { orig ->
                yummyProvider.findByExternalIds(
                    shikimoriId = shikiId,
                    anilibriaAlias = null,
                    title = orig,
                )
            }
        }.getOrNull()

        val yummyDetails = if (yummyMatch != null) {
            runCatching { yummyProvider.getAnimeDetails(yummyMatch.id) }.getOrNull()
        } else {
            null
        }
        val episodeGroups = yummyDetails?.episodeGroups.orEmpty().ifEmpty {
            // Fallback directly to CVH (by MAL/Shikimori ID) + AniLibria 1080p when YummyAnime has no match
            val cvhDeferred = async {
                val shikiId = baseItem.shikimoriId ?: return@async emptyList()
                withTimeoutOrNull(3_500L) {
                    runCatching { cvhExtractor.fetchGroupsByMalId(shikiId) }.getOrDefault(emptyList())
                }.orEmpty()
            }
            val libriaDeferred = async {
                val libria = aniLibriaProvider ?: return@async emptyList()
                withTimeoutOrNull(3_500L) {
                    runCatching {
                        val matched = libria.findByExternalIds(
                            shikimoriId = baseItem.shikimoriId,
                            anilibriaAlias = baseItem.anilibriaAlias,
                            title = baseItem.title,
                        ) ?: return@runCatching emptyList()
                        libria.getAnimeDetails(matched.id).episodeGroups.map { group ->
                            val maxRank = group.episodes.flatMap { it.directStreams }.maxOfOrNull { it.qualityRank } ?: 1080
                            group.copy(
                                id = "anilibria_direct::hls",
                                translationName = "Озвучка AniLibria",
                                playerName = "AniLibria HLS",
                                maxQualityHint = "${maxRank}p",
                            )
                        }
                    }.getOrDefault(emptyList())
                }.orEmpty()
            }
            YummyAnimeProvider.sortEpisodeGroupsForQuality(
                groups = (libriaDeferred.await() + cvhDeferred.await()).distinctBy { it.id },
                preferredQuality = 2160,
            )
        }

        val enrichedItem = if (yummyMatch?.anilibriaAlias != null && baseItem.anilibriaAlias == null) {
            baseItem.copy(anilibriaAlias = yummyMatch.anilibriaAlias)
        } else {
            baseItem
        }

        AnimeDetails(
            item = enrichedItem,
            otherTitles = otherTitles,
            studios = studios,
            ageRating = ageRating,
            episodeGroups = episodeGroups,
            relatedAnime = relatedDeferred.await(),
            recommendations = similarDeferred.await(),
            trailerUrl = shikiTrailerUrl ?: yummyDetails?.trailerUrl,
        )
    }

    override suspend fun resolveStream(episode: EpisodeSource): StreamResolution =
        yummyProvider.resolveStream(episode)

    override suspend fun findByExternalIds(
        shikimoriId: Int?,
        anilibriaAlias: String?,
        title: String,
    ): AnimeItem? {
        if (shikimoriId != null && shikimoriId > 0) {
            val direct = runCatching {
                val obj = getJson("/animes/$shikimoriId").jsonObject
                parseAnimeObject(obj)
            }.getOrNull()
            if (direct != null) return direct
        }

        val trimmedTitle = title.trim()
        if (trimmedTitle.isBlank()) return null
        val results = runCatching { search(trimmedTitle, page = 0) }.getOrElse { emptyList() }
        if (results.isEmpty()) return null

        val normTarget = normalizeTitle(trimmedTitle)
        results.firstOrNull {
            normalizeTitle(it.title) == normTarget ||
                (it.originalTitle != null && normalizeTitle(it.originalTitle) == normTarget)
        }?.let { return it }

        if (normTarget.length >= 4) {
            results.firstOrNull {
                val nt = normalizeTitle(it.title)
                val no = it.originalTitle?.let(::normalizeTitle)
                nt.contains(normTarget) || normTarget.contains(nt) ||
                    (no != null && (no.contains(normTarget) || normTarget.contains(no)))
            }?.let { return it }
        }

        return null
    }

    // --- Parsing Helpers ---

    private fun parseAnimeArray(element: JsonElement): List<AnimeItem> {
        val arr = element as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            runCatching { parseAnimeObject(obj) }.getOrNull()
        }
    }

    private fun parseAnimeObject(obj: JsonObject): AnimeItem {
        val shikiId = obj["id"]?.asIntOrNull()
        val id = shikiId?.toString() ?: "0"
        val russian = obj["russian"]?.asStringOrNull()?.trim().orEmpty()
        val origName = obj["name"]?.asStringOrNull()?.trim().orEmpty()
        val title = russian.ifBlank { origName }.ifBlank { "Аниме #$id" }
        val originalTitle = origName.takeIf { it.isNotBlank() && it != title }

        val posterUrl = extractPosterUrl(obj["image"], preferHighRes = false)
        val highResPosterUrl = extractPosterUrl(obj["image"], preferHighRes = true)
        val backdropUrl = (obj["screenshots"] as? JsonArray)
            ?.firstOrNull()
            ?.let { elem ->
                (elem as? JsonObject)?.let { s ->
                    s["original"]?.asStringOrNull() ?: s["preview"]?.asStringOrNull()
                }
            }
            ?.let { NetworkHelper.normalizeUrl(it, activeHost) }
            ?: highResPosterUrl.ifBlank { posterUrl }

        val rawStatus = obj["status"]?.asStringOrNull()
        val episodesTotal = obj["episodes"]?.asIntOrNull()?.takeIf { it > 0 }
        val episodesAired = obj["episodes_aired"]?.asIntOrNull()?.takeIf { it > 0 }
            ?: if (rawStatus.equals("released", ignoreCase = true)) episodesTotal else null

        val genres = (obj["genres"] as? JsonArray)
            ?.mapNotNull { g ->
                val gObj = g as? JsonObject ?: return@mapNotNull null
                gObj["russian"]?.asStringOrNull()?.takeIf(String::isNotBlank)
                    ?: gObj["name"]?.asStringOrNull()?.takeIf(String::isNotBlank)
            }
            ?: emptyList()

        val rawDescription = obj["description"]?.asStringOrNull().orEmpty()
        val cleanDescription = stripBbCode(rawDescription)

        return AnimeItem(
            providerId = ID,
            id = id,
            title = title,
            originalTitle = originalTitle,
            posterUrl = posterUrl,
            backdropUrl = backdropUrl,
            year = extractYear(obj),
            rating = obj["score"]?.asDoubleOrNull()?.takeIf { it > 0.0 },
            episodesAired = episodesAired,
            episodesTotal = episodesTotal,
            status = mapStatus(rawStatus),
            type = mapKind(obj["kind"]?.asStringOrNull()),
            genres = genres,
            description = cleanDescription,
            shikimoriId = shikiId?.takeIf { it > 0 },
        )
    }

    private fun parseRelatedArray(element: JsonElement): List<RelatedAnimeItem> {
        val arr = element as? JsonArray ?: return emptyList()
        return arr.mapNotNull { entry ->
            val entryObj = entry as? JsonObject ?: return@mapNotNull null
            val animeObj = entryObj["anime"] as? JsonObject ?: return@mapNotNull null
            val relId = animeObj["id"]?.asIntOrNull()?.toString() ?: return@mapNotNull null
            val russian = animeObj["russian"]?.asStringOrNull()?.trim().orEmpty()
            val name = animeObj["name"]?.asStringOrNull()?.trim().orEmpty()
            val title = russian.ifBlank { name }.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val relLabel = entryObj["relation_russian"]?.asStringOrNull()?.takeIf(String::isNotBlank)
                ?: entryObj["relation"]?.asStringOrNull().orEmpty()
            RelatedAnimeItem(
                providerId = ID,
                id = relId,
                title = title,
                relationLabel = relLabel,
                posterUrl = extractPosterUrl(animeObj["image"]),
                year = extractYear(animeObj),
                status = mapStatus(animeObj["status"]?.asStringOrNull()),
            )
        }.distinctBy { it.id }
    }

    private fun extractTrailerUrl(videosElem: JsonElement?): String? {
        val arr = videosElem as? JsonArray ?: return null
        var fallbackUrl: String? = null
        for (entry in arr) {
            val obj = entry as? JsonObject ?: continue
            val rawUrl = obj["url"]?.asStringOrNull() ?: obj["player_url"]?.asStringOrNull()
            val normalized = TrailerUtils.normalizeTrailerUrl(rawUrl) ?: continue
            val kind = obj["kind"]?.asStringOrNull()?.lowercase().orEmpty()
            if (kind == "pv") {
                return normalized
            }
            if (fallbackUrl == null) {
                fallbackUrl = normalized
            }
        }
        return fallbackUrl
    }

    private fun extractPosterUrl(
        imageElem: JsonElement?,
        preferHighRes: Boolean = false,
    ): String {
        val obj = imageElem as? JsonObject ?: return ""
        val path = if (preferHighRes) {
            obj["original"]?.asStringOrNull()
                ?: obj["preview"]?.asStringOrNull()
                ?: obj["x96"]?.asStringOrNull()
        } else {
            obj["preview"]?.asStringOrNull()
                ?: obj["original"]?.asStringOrNull()
                ?: obj["x96"]?.asStringOrNull()
        }
        return NetworkHelper.normalizeUrl(path, activeHost)
    }

    private fun extractYear(obj: JsonObject): Int? {
        val dateStr = obj["aired_on"]?.asStringOrNull()
            ?: obj["released_on"]?.asStringOrNull()
            ?: return null
        return dateStr.take(4).toIntOrNull()?.takeIf { it > 1900 }
    }

    private fun mapStatus(raw: String?): String? = when (raw?.lowercase()) {
        "ongoing" -> "Онгоинг"
        "released" -> "Вышел"
        "anons" -> "Анонс"
        else -> raw
    }

    private fun mapKind(raw: String?): String? = when (raw?.lowercase()) {
        "tv" -> "ТВ-сериал"
        "movie" -> "Фильм"
        "ova" -> "OVA"
        "ona" -> "ONA"
        "special" -> "Спешл"
        "tv_special" -> "ТВ-спешл"
        "music" -> "Клип"
        "pv" -> "Промо"
        "cm" -> "Реклама"
        else -> raw?.uppercase()
    }

    private fun mapAgeRating(raw: String?): String? = when (raw?.lowercase()) {
        "g" -> "0+"
        "pg" -> "6+"
        "pg_13" -> "13+"
        "r" -> "17+"
        "r_plus" -> "18+"
        "rx" -> "18+"
        "none", null, "" -> null
        else -> raw.uppercase()
    }

    private fun stripBbCode(raw: String): String {
        if (raw.isBlank()) return ""
        return BBCODE_TAG_REGEX.replace(raw, "").trim()
    }
}
