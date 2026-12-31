package com.anistation.tv.data.remote

import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.RelatedAnimeItem
import com.anistation.tv.domain.model.RemoteWatchEntry
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.TrailerUtils
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.domain.provider.AccountSyncProvider
import com.anistation.tv.player.DubbingPickerLogic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.URLEncoder
import java.util.Calendar

/**
 * Thrown when the stored YummyAnime session token is rejected (HTTP 401/403) even after
 * attempting an automatic `/profile/token` refresh.
 */
class YummyAuthExpiredException(message: String) : IOException(message)

/**
 * Full YummyAnime (yummyani.me / api.yani.tv) provider with catalog, search, multi-dub episodes,
 * opening/ending skip timestamps, Kodik/Alloha/CVH playback resolution, and account sync.
 */
class YummyAnimeProvider(
    private val settingsStore: SettingsStore,
    private val kodikExtractor: KodikStreamExtractor = KodikStreamExtractor(),
    private val cvhExtractor: CvhStreamExtractor = CvhStreamExtractor(),
    private val aksorExtractor: AksorStreamExtractor = AksorStreamExtractor(),
    private val aniLibriaProvider: AniLibriaProvider? = null,
) : AccountSyncProvider {

    companion object {
        const val ID = "yummy"
        private const val BASE_URL = "https://api.yani.tv"
        internal const val STATIC_HOST_URL = "https://static.yani.tv"
        private const val ENRICHMENT_TIMEOUT_MS = 3_500L
        private const val VIDEOS_CACHE_TTL_MS = 30L * 60L * 1000L
        private val POSTER_SIZE_KEYS = listOf("medium", "big", "fullsize", "small", "huge")
        private val BACKDROP_POSTER_SIZE_KEYS = listOf("fullsize", "big", "medium", "small", "huge")

        internal fun mergeDirectCvhGroups(
            existingGroups: List<EpisodeGroup>,
            directCvhGroups: List<EpisodeGroup>,
        ): List<EpisodeGroup> {
            if (directCvhGroups.isEmpty()) return existingGroups
            val result = existingGroups.toMutableList()
            for (direct in directCvhGroups) {
                if (direct.episodes.isEmpty()) continue
                val directBucket = DubbingPickerLogic.bucketKeyFor(direct.translationName)
                val existingCvhIdx = result.indexOfFirst { group ->
                    DubbingPickerLogic.canonicalPlayerKey(group.playerName) == DubbingPickerLogic.PLAYER_CVH &&
                        DubbingPickerLogic.bucketKeyFor(group.translationName) == directBucket
                }
                when {
                    existingCvhIdx < 0 -> result.add(direct)
                    direct.episodes.size > result[existingCvhIdx].episodes.size -> {
                        // Prefer direct CVH playlist when it has fuller episode coverage than Yummy's subset
                        result[existingCvhIdx] = direct
                    }
                }
            }
            return result
        }

        internal fun qualityHintForPlayer(playerName: String): String? {
            val lower = playerName.lowercase()
            return when {
                lower.contains("anilibria") || lower.contains("прямой hls") -> "1080p"
                lower.contains("cvh") || lower.contains("aksor") -> "1080p+"
                lower.contains("aniboom") || lower.contains("sameband") -> "1080p"
                lower.contains("alloha") -> "1080p"
                lower.contains("kodik") -> "720p"
                lower.contains("vk") -> "1080p"
                else -> null
            }
        }

        internal fun sortEpisodeGroupsForQuality(
            groups: List<EpisodeGroup>,
            preferredQuality: Int,
        ): List<EpisodeGroup> {
            if (groups.size <= 1) return groups
            val preferHd = preferredQuality == 0 || preferredQuality >= 1080
            val maxEpisodes = groups.maxOfOrNull { it.episodes.size } ?: 0
            val fullCoverageThreshold = (maxEpisodes * 0.75).toInt().coerceAtLeast(1)

            return groups.sortedWith(
                compareByDescending<EpisodeGroup> { group ->
                    val coverageBoost = if (group.episodes.size >= fullCoverageThreshold) 100_000 else 0
                    val lower = group.playerName.lowercase()
                    val playerBoost = if (preferHd) {
                        when {
                            lower.contains("anilibria") || lower.contains("прямой hls") -> 50_000
                            lower.contains("cvh") -> 45_000
                            lower.contains("aniboom") -> 42_000
                            lower.contains("sameband") -> 41_000
                            lower.contains("aksor") -> 40_000
                            lower.contains("alloha") -> 22_000
                            lower.contains("kodik") -> 10_000
                            else -> 5_000
                        }
                    } else {
                        when {
                            lower.contains("anilibria") || lower.contains("прямой hls") -> 30_000
                            lower.contains("kodik") -> 28_000
                            lower.contains("cvh") -> 25_000
                            lower.contains("aniboom") -> 23_000
                            lower.contains("sameband") -> 22_000
                            lower.contains("aksor") -> 20_000
                            lower.contains("alloha") -> 15_000
                            else -> 5_000
                        }
                    }
                    coverageBoost + playerBoost + group.episodes.size
                },
            )
        }

        internal fun isPlaceholderPoster(raw: String): Boolean {
            val lower = raw.lowercase()
            return lower.contains("default-poster") || lower.contains("no-photo")
        }

        private fun isAvifUrl(raw: String): Boolean =
            raw.substringBefore('?').substringBefore('#').lowercase().endsWith(".avif")

        internal fun extractPosterUrl(
            posterElement: JsonElement?,
            preferHighRes: Boolean = false,
        ): String {
            val sizeKeys = if (preferHighRes) BACKDROP_POSTER_SIZE_KEYS else POSTER_SIZE_KEYS
            val chosen: String? = when (posterElement) {
                is JsonObject -> {
                    val candidates = sizeKeys.mapNotNull { key ->
                        posterElement[key]?.asStringOrNull()?.trim()?.takeIf {
                            it.isNotBlank() && !isPlaceholderPoster(it)
                        }
                    }
                    // Prefer jpg/webp over avif for universal Android TV compatibility
                    candidates.firstOrNull { !isAvifUrl(it) } ?: candidates.firstOrNull()
                }
                else -> posterElement?.asStringOrNull()?.trim()?.takeIf {
                    it.isNotBlank() && !isPlaceholderPoster(it)
                }
            }
            if (chosen.isNullOrBlank()) return ""
            return NetworkHelper.normalizeUrl(chosen, STATIC_HOST_URL)
        }
    }

    override val id: String = ID
    override val displayName: String = "YummyAnime"
    override val shortBadge: String = "YUMMY"
    override val description: String = "Огромный каталог (включая весь One Piece), десятки озвучек и синхронизация аккаунта yummyani.me"
    override val accentColorHex: Long = 0xFFFF4D6D
    override val supportsAccountSync: Boolean = true

    @Volatile
    private var cachedGenres: List<GenreOption>? = null

    private val tokenRefreshMutex = Mutex()
    private val videosCacheLock = Any()

    private data class CachedVideoCandidate(
        val remoteVideoId: Long,
        val episodeNumber: String,
        val episodeSort: Double,
        val translationName: String,
        val playerName: String,
    )

    private data class CachedYummyVideos(
        val fetchedAtMs: Long,
        val candidates: List<CachedVideoCandidate>,
    )

    private val videosCache = object : LinkedHashMap<String, CachedYummyVideos>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedYummyVideos>?): Boolean =
            size > 48
    }

    private fun cacheVideosForAnime(animeId: String, groups: List<EpisodeGroup>) {
        val candidates = groups.flatMap { group ->
            group.episodes.mapNotNull { ep ->
                val vid = ep.remoteVideoId ?: return@mapNotNull null
                CachedVideoCandidate(
                    remoteVideoId = vid,
                    episodeNumber = ep.numberLabel.trim(),
                    episodeSort = ep.numberSort,
                    translationName = ep.translationName.ifBlank { group.translationName },
                    playerName = ep.playerName.ifBlank { group.playerName },
                )
            }
        }
        if (candidates.isEmpty()) return
        synchronized(videosCacheLock) {
            videosCache[animeId] = CachedYummyVideos(
                fetchedAtMs = System.currentTimeMillis(),
                candidates = candidates,
            )
        }
    }

    private suspend fun buildHeaders(
        overrideAppToken: String? = null,
        overrideBearerToken: String? = null,
    ): Map<String, String> {
        val settings = settingsStore.current()
        val appToken = overrideAppToken ?: settings.yummyAppToken
        val bearer = overrideBearerToken ?: settings.yummyUserToken
        return buildMap {
            put("Accept", "application/json")
            put("Lang", "ru")
            if (appToken.isNotBlank()) {
                put("X-Application", appToken)
            }
            if (bearer.isNotBlank()) {
                put("Authorization", "Bearer $bearer")
            }
        }
    }

    private suspend fun requestAuthenticatedElement(
        method: String,
        path: String,
        jsonBody: String? = null,
        overrideAppToken: String? = null,
        overrideBearerToken: String? = null,
        allowTokenRefresh: Boolean = true,
    ): JsonElement {
        val settingsBefore = settingsStore.current()
        val usedBearer = overrideBearerToken ?: settingsBefore.yummyUserToken
        val (code, root) = NetworkHelper.requestJson(
            method = method,
            url = "$BASE_URL$path",
            headers = buildHeaders(overrideAppToken, overrideBearerToken),
            jsonBody = jsonBody,
        )
        if (
            code == 401 &&
            allowTokenRefresh &&
            overrideBearerToken == null &&
            usedBearer.isNotBlank() &&
            !path.startsWith("/profile/token") &&
            !path.startsWith("/profile/login")
        ) {
            val refreshedToken = tryRefreshExpiredToken(usedBearer)
            val (retryCode, retryRoot) = NetworkHelper.requestJson(
                method = method,
                url = "$BASE_URL$path",
                headers = buildHeaders(overrideAppToken, overrideBearerToken = refreshedToken),
                jsonBody = jsonBody,
            )
            return unwrapYummyResponse(retryCode, retryRoot, hadBearerToken = true)
        }
        return unwrapYummyResponse(code, root, hadBearerToken = usedBearer.isNotBlank())
    }

    private suspend fun tryRefreshExpiredToken(expiredToken: String): String =
        tokenRefreshMutex.withLock {
            val currentToken = settingsStore.current().yummyUserToken
            if (currentToken.isNotBlank() && currentToken != expiredToken) {
                return@withLock currentToken
            }
            val (code, root) = NetworkHelper.requestJson(
                method = "GET",
                url = "$BASE_URL/profile/token",
                headers = buildHeaders(overrideBearerToken = expiredToken),
            )
            if (code == 401 || code == 403) {
                throw YummyAuthExpiredException("Сессия YummyAnime истекла — войдите снова")
            }
            val resp = unwrapYummyResponse(code, root, hadBearerToken = true)
            val newToken = extractToken(resp)
                ?: throw YummyAuthExpiredException("Не удалось обновить токен YummyAnime — войдите снова")
            val settings = settingsStore.current()
            settingsStore.saveYummySession(
                userToken = newToken,
                userId = settings.yummyUserId,
                nickname = settings.yummyNickname,
                avatarUrl = settings.yummyAvatarUrl,
            )
            newToken
        }

    private suspend fun getResponseElement(
        path: String,
        overrideAppToken: String? = null,
        overrideBearerToken: String? = null,
        allowTokenRefresh: Boolean = true,
    ): JsonElement = requestAuthenticatedElement(
        method = "GET",
        path = path,
        overrideAppToken = overrideAppToken,
        overrideBearerToken = overrideBearerToken,
        allowTokenRefresh = allowTokenRefresh,
    )

    private fun unwrapYummyResponse(
        code: Int,
        root: JsonElement?,
        hadBearerToken: Boolean = false,
    ): JsonElement {
        val obj = root as? JsonObject
        val errMsg = obj?.get("error")?.asStringOrNull()
        if (code == 401 && hadBearerToken) {
            throw YummyAuthExpiredException("Сессия YummyAnime истекла — войдите снова")
        }
        if (code !in 200..299 || errMsg != null) {
            val detail = errMsg ?: obj?.get("error_title")?.asStringOrNull() ?: "HTTP $code"
            throw IOException("YummyAnime API: $detail")
        }
        return obj?.get("response") ?: root ?: throw IOException("Empty response from YummyAnime")
    }

    override suspend fun getHomeSections(): List<CatalogSection> = coroutineScope {
        val popularDeferred = async {
            runCatching {
                parseAnimeList(getResponseElement("/anime?sort=views&sort_forward=false&limit=18"))
            }
        }
        val ongoingDeferred = async {
            runCatching {
                parseAnimeList(getResponseElement("/anime?status=ongoing&sort=views&sort_forward=false&limit=18"))
            }
        }
        val topRatedDeferred = async {
            runCatching {
                parseAnimeList(getResponseElement("/anime?sort=top&limit=18"))
            }
        }

        val popularRes = popularDeferred.await()
        val ongoingRes = ongoingDeferred.await()
        val topRatedRes = topRatedDeferred.await()

        val errors = listOfNotNull(
            popularRes.exceptionOrNull(),
            ongoingRes.exceptionOrNull(),
            topRatedRes.exceptionOrNull(),
        )
        errors.firstOrNull { it is CancellationException }?.let { throw it }

        val sections = buildList {
            popularRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("yummy_popular", "Популярное на YummyAnime", "Самые просматриваемые тайтлы", ID, it))
            }
            ongoingRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("yummy_ongoing", "Сейчас выходят", "Актуальные онгоинги", ID, it))
            }
            topRatedRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("yummy_top", "Топ по рейтингу", "Лучшее по оценкам зрителей", ID, it))
            }
        }

        if (sections.isEmpty() && errors.isNotEmpty()) {
            throw errors.first()
        }
        sections
    }

    override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> {
        val limit = 24
        val offset = page * limit
        val sortParams = when (filter.sort) {
            CatalogSort.POPULAR -> listOf("sort=views", "sort_forward=false")
            CatalogSort.RATING -> listOf("sort=top")
            CatalogSort.NEWEST -> listOf("sort=year", "sort_forward=false")
            CatalogSort.UPDATED -> listOf("sort=views", "sort_forward=false")
        }
        val params = buildList {
            add("limit=$limit")
            add("offset=$offset")
            addAll(sortParams)
            when (filter.status) {
                CatalogStatus.ONGOING -> add("status=ongoing")
                CatalogStatus.RELEASED -> add("status=released")
                CatalogStatus.ALL -> Unit
            }
            filter.genre?.takeIf { it.isNotBlank() }?.let {
                add("genres=${URLEncoder.encode(it, "UTF-8")}")
            }
            filter.type.yummyParam?.let { add("types=$it") }
            filter.yearFrom?.let { add("from_year=$it") }
            filter.yearTo?.let { add("to_year=$it") }
        }
        val elem = getResponseElement("/anime?${params.joinToString("&")}")
        return parseAnimeList(elem)
    }

    override suspend fun search(query: String, page: Int): List<AnimeItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val limit = 24
        val offset = page * limit
        val elem = getResponseElement("/search?q=$encoded&limit=$limit&offset=$offset")
        return parseAnimeList(elem)
    }

    override suspend fun getAnimeDetails(animeId: String): AnimeDetails = coroutineScope {
        val detailDeferred = async { getResponseElement("/anime/$animeId?need_videos=true").jsonObject }
        val recommendationsDeferred = async {
            runCatching { getRecommendations(animeId) }.getOrElse { emptyList() }
        }

        val detailObj = detailDeferred.await()
        val baseItem = parseAnimeObject(detailObj)

        val otherTitles = (detailObj["other_titles"] as? JsonArray)
            ?.mapNotNull { it.asStringOrNull() }
            ?: emptyList()
        val studios = (detailObj["studios"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("title")?.asStringOrNull() }
            ?: emptyList()
        val ageRating = (detailObj["min_age"] as? JsonObject)?.get("title")?.asStringOrNull()

        val userObj = detailObj["user"] as? JsonObject
        val listObj = userObj?.get("list") as? JsonObject
        val nestedListObj = listObj?.get("list") as? JsonObject
        val rawListId = nestedListObj?.get("id")?.asIntOrNull()
            ?: listObj?.get("list_id")?.asIntOrNull()
        val listStatus = WatchListType.fromYummyId(rawListId)?.takeIf { it != WatchListType.FAVORITE }
        val isFav = listObj?.get("is_fav")?.asBooleanOrNull() ?: false

        var videosArray = detailObj["videos"] as? JsonArray
        if (videosArray == null || videosArray.isEmpty()) {
            videosArray = runCatching {
                getResponseElement("/anime/$animeId/videos") as? JsonArray
            }.getOrNull()
        }

        val relatedAnime = (detailObj["viewing_order"] as? JsonArray)
            ?.mapNotNull { elem ->
                val relObj = elem as? JsonObject ?: return@mapNotNull null
                val relId = relObj["anime_id"]?.asLongOrNull()?.toString()
                    ?: relObj["id"]?.asLongOrNull()?.toString()
                    ?: return@mapNotNull null
                if (relId == baseItem.id || relId == animeId) return@mapNotNull null
                val relTitle = relObj["title"]?.asStringOrNull()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val relLabel = (relObj["data"] as? JsonObject)?.get("text")?.asStringOrNull().orEmpty()
                val relPoster = extractPosterUrl(relObj["poster"])
                val relYear = relObj["year"]?.asIntOrNull()?.takeIf { it > 1900 }
                val relStatus = (relObj["anime_status"] as? JsonObject)?.get("title")?.asStringOrNull()
                RelatedAnimeItem(
                    providerId = ID,
                    id = relId,
                    title = relTitle,
                    relationLabel = relLabel,
                    posterUrl = relPoster,
                    year = relYear,
                    status = relStatus,
                )
            }
            ?.distinctBy { it.id }
            ?: emptyList()

        val yummyGroups = parseVideoGroups(videosArray)
        cacheVideosForAnime(baseItem.id, yummyGroups)
        if (animeId != baseItem.id) {
            cacheVideosForAnime(animeId, yummyGroups)
        }

        val aniLibriaDeferred = async {
            val libria = aniLibriaProvider ?: return@async emptyList<EpisodeGroup>()
            if (baseItem.anilibriaAlias.isNullOrBlank() && baseItem.shikimoriId == null) {
                return@async emptyList<EpisodeGroup>()
            }
            withTimeoutOrNull(ENRICHMENT_TIMEOUT_MS) {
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

        val directCvhDeferred = async {
            val shikiId = baseItem.shikimoriId
            val kpId = baseItem.kinopoiskId
            if (shikiId == null && kpId == null) return@async emptyList<EpisodeGroup>()
            withTimeoutOrNull(ENRICHMENT_TIMEOUT_MS) {
                val byMal = if (shikiId != null) {
                    runCatching { cvhExtractor.fetchGroupsByMalId(shikiId) }.getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                if (byMal.isNotEmpty() || kpId == null) {
                    byMal
                } else {
                    runCatching { cvhExtractor.fetchGroupsByKinopoiskId(kpId) }.getOrDefault(emptyList())
                }
            }.orEmpty()
        }

        val preferredQuality = runCatching { settingsStore.current().preferredQuality }.getOrDefault(2160)
        val withDirectCvh = mergeDirectCvhGroups(yummyGroups, directCvhDeferred.await())
        val mergedGroups = (withDirectCvh + aniLibriaDeferred.await())
            .distinctBy { it.id }
        val groups = sortEpisodeGroupsForQuality(mergedGroups, preferredQuality)
        val recommendations = recommendationsDeferred.await()
        val trailerUrl = extractTrailerUrl(detailObj)

        AnimeDetails(
            item = baseItem,
            otherTitles = otherTitles,
            studios = studios,
            ageRating = ageRating,
            episodeGroups = groups,
            userListStatus = listStatus,
            isFavorite = isFav,
            relatedAnime = relatedAnime,
            recommendations = recommendations,
            trailerUrl = trailerUrl,
        )
    }

    override suspend fun getRecommendations(animeId: String): List<AnimeItem> {
        val elem = getResponseElement("/anime/$animeId/recommendations?limit=12")
        return parseAnimeList(elem).take(12)
    }

    override suspend fun getSchedule(): List<ScheduleEntry> {
        val elem = getResponseElement("/anime/schedule")
        val arr = elem as? JsonArray ?: return emptyList()
        val nowSec = System.currentTimeMillis() / 1000L
        val minSec = nowSec - 24L * 3600L
        val maxSec = nowSec + 7L * 24L * 3600L
        val cal = Calendar.getInstance()

        return arr.mapNotNull { entry ->
            val rawObj = entry as? JsonObject ?: return@mapNotNull null
            val animeObj = (rawObj["anime"] as? JsonObject) ?: rawObj
            val episodesObj = (animeObj["episodes"] as? JsonObject) ?: (rawObj["episodes"] as? JsonObject)
            val nextDate = episodesObj?.get("next_date")?.asLongOrNull()?.takeIf { it > 0L } ?: return@mapNotNull null
            if (nextDate < minSec || nextDate > maxSec) return@mapNotNull null

            val item = runCatching { parseAnimeObject(animeObj) }.getOrNull() ?: return@mapNotNull null
            val aired = episodesObj["aired"]?.asIntOrNull() ?: item.episodesAired
            cal.timeInMillis = nextDate * 1000L
            val isoDay = when (cal.get(Calendar.DAY_OF_WEEK)) {
                Calendar.MONDAY -> 1
                Calendar.TUESDAY -> 2
                Calendar.WEDNESDAY -> 3
                Calendar.THURSDAY -> 4
                Calendar.FRIDAY -> 5
                Calendar.SATURDAY -> 6
                Calendar.SUNDAY -> 7
                else -> 1
            }
            ScheduleEntry(
                dayOfWeek = isoDay,
                item = item,
                nextEpisodeNumber = (aired ?: 0) + 1,
                nextReleaseEpochSec = nextDate,
            )
        }.sortedBy { it.nextReleaseEpochSec ?: Long.MAX_VALUE }
    }

    override suspend fun getGenres(): List<GenreOption> {
        cachedGenres?.let { return it }
        val elem = getResponseElement("/anime/genres")
        val arr = when (elem) {
            is JsonArray -> elem
            is JsonObject -> elem["genres"] as? JsonArray
            else -> null
        } ?: return emptyList()

        val parsed = arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val value = obj["value"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = obj["title"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            GenreOption(id = value, name = title)
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }

        if (parsed.isNotEmpty()) {
            cachedGenres = parsed
        }
        return parsed
    }

    override suspend fun getLatestEpisodeCount(animeId: String): Int? {
        val obj = getResponseElement("/anime/$animeId").jsonObject
        val episodesObj = obj["episodes"] as? JsonObject
        val aired = episodesObj?.get("aired")?.asIntOrNull()?.takeIf { it > 0 }
        val total = episodesObj?.get("count")?.asIntOrNull()?.takeIf { it > 0 }
        return aired ?: total
    }

    override suspend fun findByExternalIds(
        shikimoriId: Int?,
        anilibriaAlias: String?,
        title: String,
    ): AnimeItem? {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isBlank()) return null
        val results = runCatching { search(trimmedTitle, page = 0) }.getOrElse { emptyList() }
        if (results.isEmpty()) return null

        if (shikimoriId != null && shikimoriId > 0) {
            results.firstOrNull { it.shikimoriId == shikimoriId }?.let { return it }
        }
        if (!anilibriaAlias.isNullOrBlank()) {
            results.firstOrNull { it.anilibriaAlias.equals(anilibriaAlias.trim(), ignoreCase = true) }?.let { return it }
        }

        val normTarget = normalizeTitle(trimmedTitle)
        return results.firstOrNull {
            normalizeTitle(it.title) == normTarget ||
                (it.originalTitle != null && normalizeTitle(it.originalTitle) == normTarget)
        }
    }

    override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
        if (episode.directStreams.isNotEmpty()) {
            return StreamResolution.Direct(episode.directStreams, episode.iframeUrl)
        }
        val rawUrl = episode.iframeUrl?.trim().orEmpty()
        if (rawUrl.isBlank()) {
            return StreamResolution.Error("Нет ссылки на видеоплеер для серии ${episode.numberLabel}")
        }

        val isSyntheticCvh = rawUrl.startsWith(CvhStreamExtractor.DIRECT_SCHEME_PREFIX, ignoreCase = true)
        val iframeUrl = if (isSyntheticCvh) rawUrl else NetworkHelper.normalizeUrl(rawUrl)
        if (iframeUrl.isBlank()) {
            return StreamResolution.Error("Нет ссылки на видеоплеер для серии ${episode.numberLabel}")
        }

        if (cvhExtractor.canHandle(iframeUrl)) {
            val extracted = runCatching { cvhExtractor.extract(iframeUrl) }.getOrDefault(emptyList())
            if (extracted.isNotEmpty()) {
                return StreamResolution.Direct(
                    streams = extracted,
                    fallbackIframeUrl = if (isSyntheticCvh) null else iframeUrl,
                )
            }
            if (isSyntheticCvh) {
                return StreamResolution.Error("Поток CVH временно недоступен для серии ${episode.numberLabel}")
            }
        }

        if (aksorExtractor.canHandle(iframeUrl)) {
            val extracted = runCatching { aksorExtractor.extract(iframeUrl) }.getOrDefault(emptyList())
            if (extracted.isNotEmpty()) {
                return StreamResolution.Direct(
                    streams = extracted,
                    fallbackIframeUrl = iframeUrl,
                )
            }
        }

        if (kodikExtractor.canHandle(iframeUrl)) {
            val extracted = runCatching { kodikExtractor.extractWithMetadata(iframeUrl) }
                .getOrElse { KodikExtractionResult(emptyList()) }
            if (extracted.streams.isNotEmpty()) {
                return StreamResolution.Direct(
                    streams = extracted.streams,
                    fallbackIframeUrl = iframeUrl,
                    previewTiles = extracted.previewTiles,
                )
            }
        }

        return StreamResolution.NeedsWebViewSniff(
            iframeUrl = iframeUrl,
            headers = mapOf("Referer" to "https://yummyani.me/"),
        )
    }

    // --- Account Sync Implementation ---

    override suspend fun login(login: String, password: String, appToken: String?): Result<YummyAccount> = runCatching {
        val body = buildJsonObject {
            put("login", login.trim())
            put("password", password)
            put("need_json", true)
        }.toString()

        val (code, root) = NetworkHelper.requestJson(
            method = "POST",
            url = "$BASE_URL/profile/login",
            headers = buildHeaders(overrideAppToken = appToken, overrideBearerToken = ""),
            jsonBody = body,
        )
        val resp = unwrapYummyResponse(code, root)
        val token = extractToken(resp)
            ?: throw IOException("Не удалось получить токен авторизации (возможно, требуется токен приложения X-Application или капча)")

        if (!appToken.isNullOrBlank()) {
            settingsStore.saveYummyAppToken(appToken)
        }
        verifyAndPersistToken(token, appToken)
    }

    override suspend fun loginWithBearerToken(bearerToken: String, appToken: String?): Result<YummyAccount> = runCatching {
        val cleanBearer = bearerToken.trim().removePrefix("Bearer ").trim()
        if (cleanBearer.isBlank()) throw IOException("Пустой токен авторизации")
        if (!appToken.isNullOrBlank()) {
            settingsStore.saveYummyAppToken(appToken)
        }
        verifyAndPersistToken(cleanBearer, appToken)
    }

    private suspend fun verifyAndPersistToken(
        bearerToken: String,
        appToken: String?,
        allowRefreshFromStored: Boolean = false,
    ): YummyAccount {
        val profileElem = getResponseElement(
            path = "/profile",
            overrideAppToken = appToken,
            overrideBearerToken = if (allowRefreshFromStored) null else bearerToken,
            allowTokenRefresh = allowRefreshFromStored,
        )
        val effectiveBearer = if (allowRefreshFromStored) {
            settingsStore.current().yummyUserToken.ifBlank { bearerToken }
        } else {
            bearerToken
        }
        val profileObj = profileElem.jsonObject
        val userId = profileObj["id"]?.asLongOrNull() ?: 0L
        val nickname = profileObj["nickname"]?.asStringOrNull()
            ?: profileObj["name"]?.asStringOrNull()
            ?: "Пользователь"
        val avatarsObj = profileObj["avatars"] as? JsonObject
        val avatarUrl = NetworkHelper.normalizeUrl(
            avatarsObj?.get("big")?.asStringOrNull()
                ?: avatarsObj?.get("full")?.asStringOrNull()
                ?: avatarsObj?.get("small")?.asStringOrNull(),
            STATIC_HOST_URL,
        )

        settingsStore.saveYummySession(
            userToken = effectiveBearer,
            appToken = appToken,
            userId = userId,
            nickname = nickname,
            avatarUrl = avatarUrl,
        )
        return settingsStore.current().yummyAccount
    }

    override suspend fun fetchProfile(): Result<YummyAccount> = runCatching {
        val settings = settingsStore.current()
        if (settings.yummyUserToken.isBlank()) {
            return@runCatching settings.yummyAccount
        }
        verifyAndPersistToken(
            bearerToken = settings.yummyUserToken,
            appToken = settings.yummyAppToken.ifBlank { null },
            allowRefreshFromStored = true,
        )
    }

    override suspend fun refreshSessionToken(): Result<String> = runCatching {
        val resp = getResponseElement("/profile/token", allowTokenRefresh = false)
        val newToken = extractToken(resp)
            ?: throw YummyAuthExpiredException("Не удалось обновить токен YummyAnime — войдите снова")
        val settings = settingsStore.current()
        settingsStore.saveYummySession(
            userToken = newToken,
            userId = settings.yummyUserId,
            nickname = settings.yummyNickname,
            avatarUrl = settings.yummyAvatarUrl,
        )
        newToken
    }

    override suspend fun fetchWatchHistory(limit: Int): Result<List<RemoteWatchEntry>> = runCatching {
        val historyElem = runCatching {
            getResponseElement("/video/watch-history?limit=$limit")
        }.getOrNull()
        val historyEntries = historyElem?.let { parseWatchHistoryArray(it) }.orEmpty()
        if (historyEntries.isNotEmpty()) {
            return@runCatching historyEntries
        }
        val lastWatchesElem = getResponseElement("/video/last-watches")
        parseWatchHistoryArray(lastWatchesElem)
    }

    internal fun parseWatchHistoryArray(elem: JsonElement): List<RemoteWatchEntry> {
        val array = elem as? JsonArray ?: return emptyList()
        return array.mapNotNull { entry ->
            val obj = entry as? JsonObject ?: return@mapNotNull null
            val animeObj = (obj["anime"] as? JsonObject) ?: obj
            val animeId = animeObj["anime_id"]?.asLongOrNull()?.toString()
                ?: obj["anime_id"]?.asLongOrNull()?.toString()
                ?: return@mapNotNull null
            val title = animeObj["title"]?.asStringOrNull() ?: "Аниме #$animeId"
            val poster = extractPosterUrl(animeObj["poster"])
            val videoObj = obj["video"] as? JsonObject
            val dataObj = videoObj?.get("data") as? JsonObject
            val screenshotObj = obj["screenshot"] as? JsonObject

            // YummyAnime /video/last-watches uses `ep_title` & `screenshot.episode`,
            // while nested video payloads may use `video.number` / `number`.
            // NEVER fabricate episode "1" when episode number is absent — skip unparseable entries!
            val rawEpisode = videoObj?.get("number")?.asStringOrNull()
                ?: obj["number"]?.asStringOrNull()
                ?: obj["ep_title"]?.asStringOrNull()
                ?: screenshotObj?.get("episode")?.asStringOrNull()
            val number = extractEpisodeNumberLabel(rawEpisode) ?: return@mapNotNull null
            val episodeSort = parseEpisodeSort(number)
            if (episodeSort <= 0.0 || episodeSort >= 90_000.0) return@mapNotNull null

            val remoteVideoId = videoObj?.get("video_id")?.asLongOrNull()
                ?: obj["video_id"]?.asLongOrNull()
            val posSec = (obj["end_time"]?.asIntOrNull() ?: obj["time"]?.asIntOrNull() ?: 0)
                .coerceAtLeast(0)
            val durSec = (obj["duration"]?.asIntOrNull() ?: videoObj?.get("duration")?.asIntOrNull() ?: 0)
                .coerceAtLeast(0)
            // NEVER fabricate System.currentTimeMillis() when date is missing — 0L prevents clobbering newer local progress.
            val rawDateSec = obj["date"]?.asLongOrNull()
                ?: obj["created_at"]?.asLongOrNull()
                ?: 0L
            val updatedAtMs = when {
                rawDateSec <= 0L -> 0L
                rawDateSec > 10_000_000_000L -> rawDateSec
                else -> rawDateSec * 1000L
            }

            RemoteWatchEntry(
                providerId = ID,
                animeId = animeId,
                animeTitle = title,
                posterUrl = poster,
                episodeNumber = number,
                episodeSort = episodeSort,
                remoteVideoId = remoteVideoId,
                translationName = dataObj?.get("dubbing")?.asStringOrNull().orEmpty(),
                playerName = cleanPlayerName(dataObj?.get("player")?.asStringOrNull().orEmpty()),
                positionSec = posSec,
                durationSec = durSec,
                updatedAtMs = updatedAtMs,
            )
        }
    }

    private fun extractEpisodeNumberLabel(raw: String?): String? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = Regex("""\d+(?:[.,]\d+)?""").find(cleaned) ?: return null
        return match.value.replace(',', '.')
    }

    override suspend fun pushEpisodeProgress(
        remoteVideoId: Long,
        positionSec: Int,
        durationSec: Int,
    ): Result<Unit> = runCatching {
        val settings = settingsStore.current()
        if (settings.yummyUserToken.isBlank()) return@runCatching
        val body = buildJsonObject {
            put("time", positionSec.coerceAtLeast(0))
            if (durationSec > 0) put("duration", durationSec)
            put("date", System.currentTimeMillis() / 1000L)
        }.toString()
        requestAuthenticatedElement(
            method = "PUT",
            path = "/video/$remoteVideoId",
            jsonBody = body,
        )
        Unit
    }

    override suspend fun resolveRemoteVideoId(
        animeId: String,
        episodeNumber: String,
        translationName: String?,
        playerName: String?,
    ): Long? {
        val cleanAnimeId = animeId.trim()
        val cleanEpisode = episodeNumber.trim()
        if (cleanAnimeId.isEmpty() || cleanEpisode.isEmpty()) return null

        val nowMs = System.currentTimeMillis()
        var candidates = synchronized(videosCacheLock) {
            videosCache[cleanAnimeId]
                ?.takeIf { nowMs - it.fetchedAtMs <= VIDEOS_CACHE_TTL_MS }
                ?.candidates
        }
        if (candidates == null) {
            val videosArray = runCatching {
                getResponseElement("/anime/$cleanAnimeId/videos") as? JsonArray
            }.getOrNull() ?: return null
            val groups = parseVideoGroups(videosArray)
            cacheVideosForAnime(cleanAnimeId, groups)
            candidates = synchronized(videosCacheLock) {
                videosCache[cleanAnimeId]?.candidates
            }.orEmpty()
        }
        if (candidates.isEmpty()) return null

        val targetSort = parseEpisodeSort(cleanEpisode)
        val matching = candidates.filter { cand ->
            cand.episodeNumber.equals(cleanEpisode, ignoreCase = true) ||
                (targetSort < 90_000.0 && cand.episodeSort == targetSort)
        }
        if (matching.isEmpty()) return null

        val normTargetTrans = translationName?.trim()?.takeIf { it.isNotBlank() }?.let(::normalizeTitle)
        val normTargetPlayer = playerName?.trim()?.takeIf { it.isNotBlank() }?.lowercase()

        return matching.maxByOrNull { cand ->
            var score = 0
            if (normTargetTrans != null) {
                val candTrans = normalizeTitle(cand.translationName)
                if (candTrans == normTargetTrans) {
                    score += 100
                } else if (candTrans.isNotEmpty() && (candTrans.contains(normTargetTrans) || normTargetTrans.contains(candTrans))) {
                    score += 60
                }
            }
            if (normTargetPlayer != null) {
                val candPlayer = cand.playerName.lowercase()
                if (candPlayer == normTargetPlayer || candPlayer.contains(normTargetPlayer)) {
                    score += 20
                }
            }
            if (cand.playerName.contains("kodik", ignoreCase = true)) {
                score += 5
            }
            score
        }?.remoteVideoId
    }

    override suspend fun fetchUserList(userId: Long, listType: WatchListType): Result<List<AnimeItem>> = runCatching {
        val elem = getResponseElement("/users/$userId/lists/${listType.yummyListId}")
        when (elem) {
            is JsonArray -> parseAnimeList(elem)
            is JsonObject -> {
                val animes = elem["animes"] ?: elem["items"] ?: elem["list"]
                if (animes != null) parseAnimeList(animes) else emptyList()
            }
            else -> emptyList()
        }
    }

    override suspend fun setAnimeListStatus(animeId: String, listType: WatchListType?): Result<Unit> = runCatching {
        val settings = settingsStore.current()
        if (settings.yummyUserToken.isBlank()) return@runCatching
        if (listType == null) {
            requestAuthenticatedElement(
                method = "DELETE",
                path = "/anime/$animeId/list",
            )
        } else {
            val body = buildJsonObject {
                put("list", listType.yummyListId)
            }.toString()
            requestAuthenticatedElement(
                method = "PUT",
                path = "/anime/$animeId/list",
                jsonBody = body,
            )
        }
        Unit
    }

    override suspend fun setFavorite(animeId: String, favorite: Boolean): Result<Unit> = runCatching {
        val settings = settingsStore.current()
        if (settings.yummyUserToken.isBlank()) return@runCatching
        requestAuthenticatedElement(
            method = if (favorite) "PUT" else "DELETE",
            path = "/anime/$animeId/list/fav",
        )
        Unit
    }

    // --- Parsing Helpers ---

    private fun parseAnimeList(element: JsonElement): List<AnimeItem> {
        val arr = element as? JsonArray ?: return emptyList()
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val animeObj = (obj["anime"] as? JsonObject) ?: obj
            runCatching { parseAnimeObject(animeObj) }.getOrNull()
        }
    }

    private fun parseAnimeObject(obj: JsonObject): AnimeItem {
        val animeId = obj["anime_id"]?.asLongOrNull()?.toString()
            ?: obj["id"]?.asLongOrNull()?.toString()
            ?: obj["anime_url"]?.asStringOrNull()
            ?: "0"
        val title = obj["title"]?.asStringOrNull() ?: "Без названия"
        val ratingObj = obj["rating"] as? JsonObject
        val rating = ratingObj?.get("average")?.asDoubleOrNull()?.takeIf { it > 0.0 }
            ?: ratingObj?.get("shikimori_rating")?.asDoubleOrNull()?.takeIf { it > 0.0 }
            ?: ratingObj?.get("myanimelist_rating")?.asDoubleOrNull()?.takeIf { it > 0.0 }

        val episodesObj = obj["episodes"] as? JsonObject
        val aired = episodesObj?.get("aired")?.asIntOrNull()
        val total = episodesObj?.get("count")?.asIntOrNull()?.takeIf { it > 0 }

        val genres = (obj["genres"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("title")?.asStringOrNull() }
            ?: emptyList()

        val status = (obj["anime_status"] as? JsonObject)?.get("title")?.asStringOrNull()
        val type = (obj["type"] as? JsonObject)?.get("name")?.asStringOrNull()
        val posterUrl = extractPosterUrl(obj["poster"], preferHighRes = false)
        val highResPosterUrl = extractPosterUrl(obj["poster"], preferHighRes = true)
        val backdrop = (obj["random_screenshots"] as? JsonArray)
            ?.firstOrNull()
            ?.let { elem ->
                when (elem) {
                    is JsonObject -> elem["sizes"]?.jsonObject?.get("full")?.asStringOrNull()
                        ?: elem["full"]?.asStringOrNull()
                    else -> elem.asStringOrNull()
                }
            }?.takeUnless { isPlaceholderPoster(it) }
            ?.let { NetworkHelper.normalizeUrl(it, STATIC_HOST_URL) }

        val remoteIdsObj = obj["remote_ids"] as? JsonObject
        val shikimoriId = remoteIdsObj?.get("shikimori_id")?.asIntOrNull()?.takeIf { it > 0 }
        val anilibriaAlias = remoteIdsObj?.get("anilibria_alias")?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }
        val kinopoiskId = remoteIdsObj?.get("kp_id")?.asIntOrNull()?.takeIf { it > 0 }

        return AnimeItem(
            providerId = ID,
            id = animeId,
            title = title,
            posterUrl = posterUrl,
            backdropUrl = backdrop ?: highResPosterUrl.ifBlank { posterUrl },
            year = obj["year"]?.asIntOrNull()?.takeIf { it > 1900 },
            rating = rating,
            episodesAired = aired,
            episodesTotal = total,
            status = status,
            type = type,
            genres = genres,
            description = obj["description"]?.asStringOrNull().orEmpty(),
            shikimoriId = shikimoriId,
            anilibriaAlias = anilibriaAlias,
            kinopoiskId = kinopoiskId,
        )
    }

    private fun parseVideoGroups(videosArray: JsonArray?): List<EpisodeGroup> {
        if (videosArray == null || videosArray.isEmpty()) return emptyList()

        val grouped = linkedMapOf<Pair<String, String>, MutableList<EpisodeSource>>()
        for (elem in videosArray) {
            val obj = elem as? JsonObject ?: continue
            val videoId = obj["video_id"]?.asLongOrNull() ?: continue
            val dataObj = obj["data"] as? JsonObject
            val rawPlayer = dataObj?.get("player")?.asStringOrNull() ?: "Плеер"
            val playerName = cleanPlayerName(rawPlayer)
            val dubbing = dataObj?.get("dubbing")?.asStringOrNull()?.trim().orEmpty().ifBlank { "Оригинал" }
            val numberStr = obj["number"]?.asStringOrNull()?.trim().orEmpty().ifBlank { "1" }
            val iframeUrl = NetworkHelper.normalizeUrl(obj["iframe_url"]?.asStringOrNull())
            if (iframeUrl.isBlank()) continue

            val skipsObj = obj["skips"] as? JsonObject
            val openingObj = skipsObj?.get("opening") as? JsonObject
            val endingObj = skipsObj?.get("ending") as? JsonObject

            val openStart = openingObj?.get("time")?.asIntOrNull()
            val openLen = openingObj?.get("length")?.asIntOrNull()
            val endStart = endingObj?.get("time")?.asIntOrNull()
            val endLen = endingObj?.get("length")?.asIntOrNull()

            val episode = EpisodeSource(
                id = videoId.toString(),
                numberSort = parseEpisodeSort(numberStr),
                numberLabel = numberStr,
                durationSec = obj["duration"]?.asIntOrNull()?.takeIf { it > 0 },
                openingStartSec = openStart,
                openingEndSec = if (openStart != null && openLen != null && openLen > 0) openStart + openLen else null,
                endingStartSec = endStart,
                endingEndSec = if (endStart != null && endLen != null && endLen > 0) endStart + endLen else null,
                remoteVideoId = videoId,
                iframeUrl = iframeUrl,
                translationName = dubbing,
                playerName = playerName,
            )

            grouped.getOrPut(dubbing to playerName) { mutableListOf() }.add(episode)
        }

        return grouped.entries.map { (key, list) ->
            val (dubbing, player) = key
            val sortedDistinct = list
                .distinctBy { it.numberLabel }
                .sortedBy { it.numberSort }
            EpisodeGroup(
                id = "$dubbing::$player",
                translationName = dubbing,
                playerName = player,
                episodes = sortedDistinct,
                maxQualityHint = qualityHintForPlayer(player),
            )
        }
    }

    private fun extractTrailerUrl(detailObj: JsonObject): String? {
        val candidateElems = listOfNotNull(detailObj["trailer"], detailObj["promo"])
        for (elem in candidateElems) {
            val normalized = when (elem) {
                is JsonObject -> {
                    val rawUrl = elem["url"]?.asStringOrNull() ?: elem["link"]?.asStringOrNull()
                    val ytId = elem["youtube_id"]?.asStringOrNull() ?: elem["id"]?.asStringOrNull()
                    TrailerUtils.normalizeTrailerUrl(rawUrl, ytId)
                }
                else -> TrailerUtils.normalizeTrailerUrl(elem.asStringOrNull())
            }
            if (normalized != null) return normalized
        }
        return null
    }

    private fun extractToken(elem: JsonElement): String? {
        return when (elem) {
            is JsonPrimitive -> elem.content.takeIf { it.isNotBlank() && it != "null" }
            is JsonObject -> elem["token"]?.asStringOrNull()
                ?: elem["access_token"]?.asStringOrNull()
                ?: (elem["response"] as? JsonObject)?.get("token")?.asStringOrNull()
            else -> null
        }
    }

    private fun cleanPlayerName(raw: String): String =
        raw.removePrefix("Плеер ").removePrefix("плеер ").trim().ifBlank { "Плеер" }

    private fun parseEpisodeSort(raw: String): Double {
        val cleaned = raw.replace(",", ".")
        val match = Regex("""\d+(\.\d+)?""").find(cleaned)
        return match?.value?.toDoubleOrNull() ?: 99999.0
    }
}

internal fun JsonElement?.asStringOrNull(): String? {
    if (this == null || this is JsonNull) return null
    return runCatching { this.jsonPrimitive.content }.getOrNull()?.takeIf { it != "null" }
}

internal fun JsonElement?.asIntOrNull(): Int? {
    if (this == null || this is JsonNull) return null
    return runCatching { this.jsonPrimitive.intOrNull }.getOrNull()
}

internal fun JsonElement?.asLongOrNull(): Long? {
    if (this == null || this is JsonNull) return null
    return runCatching { this.jsonPrimitive.longOrNull }.getOrNull()
}

internal fun JsonElement?.asDoubleOrNull(): Double? {
    if (this == null || this is JsonNull) return null
    return runCatching { this.jsonPrimitive.doubleOrNull }.getOrNull()
}

internal fun JsonElement?.asBooleanOrNull(): Boolean? {
    if (this == null || this is JsonNull) return null
    return runCatching { this.jsonPrimitive.booleanOrNull }.getOrNull()
}

internal fun normalizeTitle(raw: String): String =
    raw.lowercase()
        .replace('ё', 'е')
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
