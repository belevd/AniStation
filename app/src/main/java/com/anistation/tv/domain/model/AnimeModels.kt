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
) {
    val compositeKey: String get() = "$providerId:$id"
}

data class AnimeDetails(
    val item: AnimeItem,
    val otherTitles: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val ageRating: String? = null,
    val episodeGroups: List<EpisodeGroup> = emptyList(),
    val userListStatus: WatchListType? = null,
    val isFavorite: Boolean = false,
)

data class EpisodeGroup(
    val id: String,
    val translationName: String,
    val playerName: String,
    val episodes: List<EpisodeSource>,
) {
    val displayLabel: String
        get() = if (playerName.isNotBlank() && !translationName.contains(playerName, ignoreCase = true)) {
            "$translationName • $playerName"
        } else {
            translationName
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
)

data class VideoStream(
    val qualityLabel: String,
    val qualityRank: Int, // 1080, 720, 480, 360, etc.
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = true,
)

sealed interface StreamResolution {
    data class Direct(
        val streams: List<VideoStream>,
        val fallbackIframeUrl: String? = null,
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
)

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
