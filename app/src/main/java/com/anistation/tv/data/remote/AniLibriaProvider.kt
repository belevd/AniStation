package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.domain.provider.AnimeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.IOException
import java.net.URLEncoder

/**
 * AniLibria / AniLiberty (aniliberty.top/api/v1) provider.
 * Features direct 1080p/720p/480p HLS streams and built-in opening/ending skip timestamps.
 */
class AniLibriaProvider : AnimeProvider {

    companion object {
        const val ID = "anilibria"
        private const val BASE_URL = "https://aniliberty.top/api/v1"
        private const val HOST_URL = "https://aniliberty.top"
    }

    override val id: String = ID
    override val displayName: String = "AniLibria"
    override val shortBadge: String = "LIBRIA"
    override val description: String = "Прямые потоки HLS 1080p без прослоек, фирменная озвучка и таймкоды опенингов"
    override val accentColorHex: Long = 0xFF22C55E

    @Volatile
    private var cachedGenres: List<GenreOption>? = null

    private suspend fun getJson(path: String): JsonElement {
        val (code, elem) = NetworkHelper.requestJson(
            method = "GET",
            url = "$BASE_URL$path",
            headers = mapOf("Accept" to "application/json"),
        )
        if (code !in 200..299 || elem == null) {
            throw IOException("AniLibria API HTTP $code")
        }
        return elem
    }

    override suspend fun getHomeSections(): List<CatalogSection> = coroutineScope {
        val latestDeferred = async {
            runCatching {
                parseReleaseArray(getJson("/anime/releases/latest?limit=18"))
            }
        }
        val popularDeferred = async {
            runCatching {
                val root = getJson("/anime/catalog/releases?limit=18&page=1&f[sorting]=RATING_DESC")
                val arr = (root as? JsonObject)?.get("data") ?: root
                parseReleaseArray(arr)
            }
        }

        val latestRes = latestDeferred.await()
        val popularRes = popularDeferred.await()

        val errors = listOfNotNull(
            latestRes.exceptionOrNull(),
            popularRes.exceptionOrNull(),
        )
        errors.firstOrNull { it is CancellationException }?.let { throw it }

        val sections = buildList {
            latestRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("libria_latest", "Свежие серии AniLibria", "Прямой 1080p HLS", ID, it))
            }
            popularRes.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
                add(CatalogSection("libria_popular", "Популярное на AniLibria", "Высокий рейтинг сообщества", ID, it))
            }
        }

        if (sections.isEmpty() && errors.isNotEmpty()) {
            throw errors.first()
        }
        sections
    }

    override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> {
        val sorting = when (filter.sort) {
            CatalogSort.POPULAR -> "RATING_DESC"
            CatalogSort.RATING -> "RATING_DESC"
            CatalogSort.NEWEST -> "YEAR_DESC"
            CatalogSort.UPDATED -> "FRESH_AT_DESC"
        }
        val params = buildList {
            add("limit=24")
            add("page=${page + 1}")
            add("f[sorting]=$sorting")
            when (filter.status) {
                CatalogStatus.ONGOING -> add("f[publish_statuses]=IS_ONGOING")
                CatalogStatus.RELEASED -> add("f[publish_statuses]=IS_NOT_ONGOING")
                CatalogStatus.ALL -> Unit
            }
            filter.genre?.takeIf { it.isNotBlank() }?.let {
                add("f[genres]=${URLEncoder.encode(it, "UTF-8")}")
            }
            filter.type.libriaParam?.let { add("f[types]=$it") }
            filter.yearFrom?.let { add("f[years][from_year]=$it") }
            filter.yearTo?.let { add("f[years][to_year]=$it") }
        }
        val root = getJson("/anime/catalog/releases?${params.joinToString("&")}")
        val arr = (root as? JsonObject)?.get("data") ?: root
        return parseReleaseArray(arr)
    }

    override suspend fun search(query: String, page: Int): List<AnimeItem> {
        if (page > 0) return emptyList()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val root = getJson("/app/search/releases?query=$encoded")
        return parseReleaseArray(root)
    }

    override suspend fun getAnimeDetails(animeId: String): AnimeDetails {
        val obj = getJson("/anime/releases/$animeId").jsonObject
        val item = parseReleaseObject(obj)
        val nameObj = obj["name"] as? JsonObject
        val altTitles = buildList {
            nameObj?.get("english")?.asStringOrNull()?.takeIf { it.isNotBlank() }?.let { add(it) }
            nameObj?.get("alternative")?.asStringOrNull()?.takeIf { it.isNotBlank() }?.let { add(it) }
        }
        val ageRating = (obj["age_rating"] as? JsonObject)?.get("label")?.asStringOrNull()

        val episodesArr = obj["episodes"] as? JsonArray ?: JsonArray(emptyList())
        val episodes = episodesArr.mapNotNull { epElem ->
            val epObj = epElem as? JsonObject ?: return@mapNotNull null
            val ordinal = epObj["ordinal"]?.asDoubleOrNull() ?: epObj["sort_order"]?.asDoubleOrNull() ?: return@mapNotNull null
            val numLabel = if (ordinal % 1.0 == 0.0) ordinal.toInt().toString() else ordinal.toString()

            val streams = buildList {
                epObj["hls_1080"]?.asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                    add(VideoStream("1080p", 1080, NetworkHelper.normalizeUrl(it, HOST_URL), isHls = true))
                }
                epObj["hls_720"]?.asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                    add(VideoStream("720p", 720, NetworkHelper.normalizeUrl(it, HOST_URL), isHls = true))
                }
                epObj["hls_480"]?.asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                    add(VideoStream("480p", 480, NetworkHelper.normalizeUrl(it, HOST_URL), isHls = true))
                }
            }
            if (streams.isEmpty()) return@mapNotNull null

            val openingObj = epObj["opening"] as? JsonObject
            val endingObj = epObj["ending"] as? JsonObject
            val previewObj = epObj["preview"] as? JsonObject
            val optPreview = previewObj?.get("optimized") as? JsonObject
            val previewPath = optPreview?.get("preview")?.asStringOrNull()
                ?: previewObj?.get("preview")?.asStringOrNull()
                ?: previewObj?.get("src")?.asStringOrNull()

            EpisodeSource(
                id = epObj["id"]?.asStringOrNull() ?: "${animeId}_$numLabel",
                numberSort = ordinal,
                numberLabel = numLabel,
                title = epObj["name"]?.asStringOrNull(),
                previewUrl = previewPath?.let { NetworkHelper.normalizeUrl(it, HOST_URL) },
                durationSec = epObj["duration"]?.asIntOrNull(),
                openingStartSec = openingObj?.get("start")?.asIntOrNull(),
                openingEndSec = openingObj?.get("stop")?.asIntOrNull(),
                endingStartSec = endingObj?.get("start")?.asIntOrNull(),
                endingEndSec = endingObj?.get("stop")?.asIntOrNull(),
                directStreams = streams,
                translationName = "AniLibria",
                playerName = "Прямой HLS",
            )
        }.sortedBy { it.numberSort }

        val maxRank = episodes.flatMap { it.directStreams }.maxOfOrNull { it.qualityRank } ?: 1080
        val groups = if (episodes.isNotEmpty()) {
            listOf(
                EpisodeGroup(
                    id = "anilibria::hls",
                    translationName = "AniLibria",
                    playerName = "Прямой HLS",
                    episodes = episodes,
                    maxQualityHint = "${maxRank}p",
                ),
            )
        } else {
            emptyList()
        }

        return AnimeDetails(
            item = item.copy(episodesAired = episodes.size.takeIf { it > 0 } ?: item.episodesAired),
            otherTitles = altTitles,
            studios = listOf("AniLibria"),
            ageRating = ageRating,
            episodeGroups = groups,
        )
    }

    override suspend fun resolveStream(episode: EpisodeSource): StreamResolution {
        return if (episode.directStreams.isNotEmpty()) {
            StreamResolution.Direct(episode.directStreams)
        } else {
            StreamResolution.Error("У серии ${episode.numberLabel} отсутствуют HLS-потоки")
        }
    }

    override suspend fun getSchedule(): List<ScheduleEntry> {
        val elem = getJson("/anime/schedule/week")
        val arr = elem as? JsonArray ?: return emptyList()
        return arr.mapNotNull { entry ->
            val entryObj = entry as? JsonObject ?: return@mapNotNull null
            val releaseObj = (entryObj["release"] as? JsonObject) ?: entryObj
            val publishDay = (releaseObj["publish_day"] as? JsonObject)?.get("value")?.asIntOrNull()
                ?: (entryObj["publish_day"] as? JsonObject)?.get("value")?.asIntOrNull()
                ?: return@mapNotNull null
            if (publishDay !in 1..7) return@mapNotNull null
            val item = runCatching { parseReleaseObject(releaseObj) }.getOrNull() ?: return@mapNotNull null
            val nextEp = entryObj["next_release_episode_number"]?.asIntOrNull()
                ?: (releaseObj["latest_episode"] as? JsonObject)?.get("ordinal")?.asIntOrNull()?.plus(1)
            ScheduleEntry(
                dayOfWeek = publishDay,
                item = item,
                nextEpisodeNumber = nextEp,
            )
        }
    }

    override suspend fun getGenres(): List<GenreOption> {
        cachedGenres?.let { return it }
        val elem = getJson("/anime/catalog/references/genres")
        val arr = elem as? JsonArray ?: return emptyList()
        val parsed = arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = obj["name"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            GenreOption(id = id, name = name)
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
        if (parsed.isNotEmpty()) {
            cachedGenres = parsed
        }
        return parsed
    }

    override suspend fun findByExternalIds(
        shikimoriId: Int?,
        anilibriaAlias: String?,
        title: String,
    ): AnimeItem? {
        if (!anilibriaAlias.isNullOrBlank()) {
            val encodedAlias = URLEncoder.encode(anilibriaAlias.trim(), "UTF-8")
            val byAlias = runCatching {
                val obj = getJson("/anime/releases/$encodedAlias").jsonObject
                parseReleaseObject(obj)
            }.getOrNull()
            if (byAlias != null) return byAlias
        }

        val trimmedTitle = title.trim()
        if (trimmedTitle.isBlank()) return null
        val results = runCatching { search(trimmedTitle, page = 0) }.getOrElse { emptyList() }
        if (results.isEmpty()) return null

        if (shikimoriId != null && shikimoriId > 0) {
            results.firstOrNull { it.shikimoriId == shikimoriId }?.let { return it }
        }
        val normTarget = normalizeTitle(trimmedTitle)
        return results.firstOrNull {
            it.title.equals(trimmedTitle, ignoreCase = true) ||
                it.originalTitle.equals(trimmedTitle, ignoreCase = true) ||
                normalizeTitle(it.title) == normTarget ||
                (it.originalTitle != null && normalizeTitle(it.originalTitle) == normTarget)
        }
    }

    private fun parseReleaseArray(element: JsonElement): List<AnimeItem> {
        val arr = element as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            runCatching { parseReleaseObject(obj) }.getOrNull()
        }
    }

    private fun parseReleaseObject(obj: JsonObject): AnimeItem {
        val id = obj["id"]?.asLongOrNull()?.toString() ?: "0"
        val nameObj = obj["name"] as? JsonObject
        val title = nameObj?.get("main")?.asStringOrNull() ?: "Релиз #$id"
        val english = nameObj?.get("english")?.asStringOrNull()

        val posterObj = obj["poster"] as? JsonObject
        val optPoster = posterObj?.get("optimized") as? JsonObject
        val posterPath = optPoster?.get("preview")?.asStringOrNull()
            ?: posterObj?.get("preview")?.asStringOrNull()
            ?: posterObj?.get("src")?.asStringOrNull()
        val posterUrl = NetworkHelper.normalizeUrl(posterPath, HOST_URL)

        val rating = (obj["rating"] as? JsonObject)?.get("average")?.asDoubleOrNull()?.takeIf { it > 0.0 }
            ?: (obj["shikimori"] as? JsonObject)?.get("rating")?.asDoubleOrNull()?.takeIf { it > 0.0 }

        val genres = (obj["genres"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.get("name")?.asStringOrNull() }
            ?: emptyList()

        val isOngoing = obj["is_ongoing"]?.asBooleanOrNull() ?: false
        val type = (obj["type"] as? JsonObject)?.get("description")?.asStringOrNull()
        val shikimoriId = (obj["shikimori"] as? JsonObject)?.get("id")?.asIntOrNull()?.takeIf { it > 0 }
            ?: obj["shikimori"]?.asIntOrNull()?.takeIf { it > 0 }
        val alias = obj["alias"]?.asStringOrNull()?.trim()?.takeIf { it.isNotBlank() }

        return AnimeItem(
            providerId = ID,
            id = id,
            title = title,
            originalTitle = english,
            posterUrl = posterUrl,
            backdropUrl = posterUrl,
            year = obj["year"]?.asIntOrNull(),
            rating = rating,
            episodesTotal = obj["episodes_total"]?.asIntOrNull(),
            status = if (isOngoing) "Онгоинг" else "Вышел",
            type = type,
            genres = genres,
            description = obj["description"]?.asStringOrNull().orEmpty(),
            shikimoriId = shikimoriId,
            anilibriaAlias = alias,
        )
    }
}
