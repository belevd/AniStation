package com.anistation.tv.domain.model

data class AnimeItem(
    val providerId: String,
    val id: String,
    val title: String,
    val originalTitle: String? = null,
    val posterUrl: String = "",
    val backdropUrl: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val episodesAired: Int? = null,
    val episodesTotal: Int? = null,
    val status: String? = null,
    val type: String? = null,
    val genres: List<String> = emptyList(),
    val description: String = "",
    val shikimoriId: Int? = null,
    val anilibriaAlias: String? = null,
    val kinopoiskId: Int? = null,
) {
    val compositeKey: String get() = "$providerId:$id"
}

data class RelatedAnimeItem(
    val providerId: String,
    val id: String,
    val title: String,
    val relationLabel: String = "",
    val posterUrl: String = "",
    val year: Int? = null,
    val status: String? = null,
)

data class ScheduleEntry(
    val dayOfWeek: Int, // 1 = Monday .. 7 = Sunday
    val item: AnimeItem,
    val nextEpisodeNumber: Int? = null,
    val nextReleaseEpochSec: Long? = null,
)

data class GenreOption(
    val id: String,
    val name: String,
)

data class AnimeDetails(
    val item: AnimeItem,
    val otherTitles: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val ageRating: String? = null,
    val episodeGroups: List<EpisodeGroup> = emptyList(),
    val userListStatus: WatchListType? = null,
    val isFavorite: Boolean = false,
    val relatedAnime: List<RelatedAnimeItem> = emptyList(),
    val recommendations: List<AnimeItem> = emptyList(),
    val trailerUrl: String? = null,
)

data class EpisodeGroup(
    val id: String,
    val translationName: String,
    val playerName: String,
    val episodes: List<EpisodeSource>,
    val maxQualityHint: String? = null,
    val sourceProviderId: String? = null,
) {
    val displayLabel: String
        get() = if (playerName.isNotBlank() && !translationName.contains(playerName, ignoreCase = true)) {
            "$translationName • $playerName"
        } else {
            translationName
        }

    val displayLabelWithQuality: String
        get() {
            val hint = maxQualityHint?.trim().orEmpty()
            return if (hint.isNotEmpty() && !displayLabel.contains(hint, ignoreCase = true)) {
                "$displayLabel • $hint"
            } else {
                displayLabel
            }
        }
}

data class EpisodeSource(
    val id: String,
    val numberSort: Double,
    val numberLabel: String,
    val title: String? = null,
    val previewUrl: String? = null,
    val durationSec: Int? = null,
    val openingStartSec: Int? = null,
    val openingEndSec: Int? = null,
    val endingStartSec: Int? = null,
    val endingEndSec: Int? = null,
    val remoteVideoId: Long? = null,
    val directStreams: List<VideoStream> = emptyList(),
    val iframeUrl: String? = null,
    val translationName: String = "",
    val playerName: String = "",
    val isFiller: Boolean = false,
    val isRecap: Boolean = false,
    val sourceProviderId: String? = null,
)

data class VideoStream(
    val qualityLabel: String,
    val qualityRank: Int, // 2160, 1440, 1080, 720, 480, 360, etc.
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = true,
    val isDash: Boolean = false,
)

data class TimelinePreviewTiles(
    val pattern: String,
    val intervalSec: Int,
    val columns: Int,
    val rows: Int,
    val tileWidthPx: Int = 160,
    val headers: Map<String, String> = emptyMap(),
    val indexPadWidth: Int = 4,
)

sealed interface StreamResolution {
    data class Direct(
        val streams: List<VideoStream>,
        val fallbackIframeUrl: String? = null,
        val previewTiles: TimelinePreviewTiles? = null,
        val openingStartSec: Int? = null,
        val openingEndSec: Int? = null,
        val endingStartSec: Int? = null,
        val endingEndSec: Int? = null,
    ) : StreamResolution

    data class NeedsWebViewSniff(
        val iframeUrl: String,
        val headers: Map<String, String> = emptyMap(),
    ) : StreamResolution

    data class Error(val message: String) : StreamResolution
}

data class CatalogSection(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val providerId: String,
    val items: List<AnimeItem>,
)

data class CatalogFilter(
    val sort: CatalogSort = CatalogSort.POPULAR,
    val status: CatalogStatus = CatalogStatus.ALL,
    val genre: String? = null,
    val type: CatalogType = CatalogType.ALL,
    val yearFrom: Int? = null,
    val yearTo: Int? = null,
)

enum class CatalogType(
    val labelRu: String,
    val yummyParam: String?,
    val libriaParam: String?,
    val shikiParam: String?,
) {
    ALL("Все типы", null, null, null),
    TV("ТВ-сериал", "tv", "TV", "tv"),
    MOVIE("Фильм", "movie", "MOVIE", "movie"),
    OVA("OVA", "ova", "OVA", "ova"),
    SPECIAL("Спешл", "special", "SPECIAL", "special"),
}

enum class CatalogSort(val labelRu: String) {
    POPULAR("Популярные"),
    RATING("Высокий рейтинг"),
    NEWEST("Новинки"),
    UPDATED("Недавно обновлённые"),
}

enum class CatalogStatus(val labelRu: String) {
    ALL("Все"),
    ONGOING("Онгоинги"),
    RELEASED("Вышедшие"),
}

enum class WatchListType(val labelRu: String, val yummyListId: Int) {
    WATCHING("Смотрю", 0),
    COMPLETED("Просмотрено", 1),
    PLANNED("В планах", 2),
    DROPPED("Брошено", 3),
    ON_HOLD("Отложено", 4),
    FAVORITE("Избранное", 5),
    ;

    companion object {
        fun fromYummyId(id: Int?): WatchListType? = entries.firstOrNull { it.yummyListId == id }
    }
}

data class YummyAccount(
    val userId: Long = 0L,
    val nickname: String = "",
    val avatarUrl: String = "",
    val hasUserToken: Boolean = false,
    val hasAppToken: Boolean = false,
) {
    val isLoggedIn: Boolean get() = hasUserToken && userId > 0L
}

data class RemoteWatchEntry(
    val providerId: String,
    val animeId: String,
    val animeTitle: String,
    val posterUrl: String,
    val episodeNumber: String,
    val episodeSort: Double,
    val remoteVideoId: Long?,
    val translationName: String,
    val playerName: String,
    val positionSec: Int,
    val durationSec: Int,
    val updatedAtMs: Long,
)
