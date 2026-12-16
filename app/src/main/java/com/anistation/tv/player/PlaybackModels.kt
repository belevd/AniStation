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
    val otherTitles: List<String> = emptyList(),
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

/**
 * TV-readable subtitle font size presets (in SP).
 */
enum class SubtitleSizePreset(val sp: Int, val labelRu: String) {
    SMALL(18, "Мелкий (18)"),
    MEDIUM(22, "Средний (22)"),
    LARGE(28, "Крупный (28)"),
    XLARGE(34, "Огромный (34)"),
    ;

    companion object {
        fun fromSp(sp: Int): SubtitleSizePreset =
            entries.firstOrNull { it.sp == sp } ?: MEDIUM
    }
}

/**
 * Subtitle background opacity presets (0..100%) for legibility over bright anime scenes.
 */
enum class SubtitleBgPreset(val opacityPercent: Int, val labelRu: String) {
    NONE(0, "Без фона"),
    SEMI(65, "Полупрозрачный"),
    SOLID(90, "Плотный тёмный"),
    ;

    companion object {
        fun fromOpacity(opacity: Int): SubtitleBgPreset =
            entries.firstOrNull { it.opacityPercent == opacity } ?: SEMI
    }
}

/**
 * Audio loudness boost presets (dB) backed by Android [android.media.audiofx.LoudnessEnhancer].
 */
enum class AudioBoostPreset(
    val gainDb: Int,
    val labelRu: String,
    val shortLabel: String,
) {
    OFF(0, "Выкл (0 дБ)", "Выкл"),
    DB_3(3, "+3 дБ (Лёгкое)", "+3 дБ"),
    DB_6(6, "+6 дБ (Речь / Ночь)", "+6 дБ"),
    DB_9(9, "+9 дБ (Максимум)", "+9 дБ"),
    ;

    val targetGainMillibels: Int get() = gainDb * 100

    fun next(): AudioBoostPreset {
        val all = entries
        return all[(all.indexOf(this) + 1) % all.size]
    }

    companion object {
        fun fromGainDb(gainDb: Int): AudioBoostPreset =
            entries.firstOrNull { it.gainDb == gainDb } ?: OFF
    }
}

/**
 * In-player sleep timer modes.
 */
enum class SleepTimerMode(val labelRu: String, val durationMinutes: Int? = null, val episodesCount: Int? = null) {
    OFF("Выкл"),
    AFTER_CURRENT_EPISODE("После текущей серии", episodesCount = 1),
    AFTER_2_EPISODES("Через 2 серии", episodesCount = 2),
    MINUTES_30("Через 30 минут", durationMinutes = 30),
    MINUTES_60("Через 60 минут", durationMinutes = 60),
}
