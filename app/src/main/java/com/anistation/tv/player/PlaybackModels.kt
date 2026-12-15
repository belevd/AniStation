package com.anistation.tv.player

import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource

/**
 * Playback launch contract shared between DetailsScreen, MainActivity, and AnimePlayerScreen.
 */
data class PlaybackRequest(
    val anime: AnimeItem,
    val episodes: List<EpisodeSource>,
    val startIndex: Int,
    val episodeGroups: List<EpisodeGroup> = emptyList(),
    val initialGroupIndex: Int = 0,
)

/**
 * Video aspect ratio / scaling modes for TV playback (essential for 4:3 classic One Piece episodes).
 */
enum class VideoAspectMode(
    val storedValue: Int,
    val labelRu: String,
    val shortLabel: String,
) {
    FIT(0, "Оригинал (Fit)", "Оригинал"),
    ZOOM(1, "Обрезка 16:9 (Zoom)", "Зум 16:9"),
    FILL(2, "Растянуть (Fill)", "Растянуть"),
    ;

    fun next(): VideoAspectMode = when (this) {
        FIT -> ZOOM
        ZOOM -> FILL
        FILL -> FIT
    }

    companion object {
        fun fromStored(value: Int): VideoAspectMode =
            entries.firstOrNull { it.storedValue == value } ?: FIT
    }
}
