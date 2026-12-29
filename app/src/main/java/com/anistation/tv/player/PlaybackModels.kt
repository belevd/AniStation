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

/**
 * Real-time GPU video enhancement / upscaling modes powered by Media3 [androidx.media3.effect.GlEffect].
 * Tuned for Android TV / Yandex TV Station (Mali-G52/G57) 24fps anime playback.
 */
enum class VideoEnhanceMode(
    val storedKey: String,
    val labelRu: String,
    val shortLabel: String,
    val descriptionRu: String,
    val shaderModeId: Int,
    val upscalesSub1080p: Boolean,
) {
    OFF(
        storedKey = "off",
        labelRu = "Выкл (оригинал)",
        shortLabel = "Выкл",
        descriptionRu = "Нативный аппаратный вывод без нагрузки на GPU",
        shaderModeId = 0,
        upscalesSub1080p = false,
    ),
    CAS_DEBAND(
        storedKey = "cas_deband",
        labelRu = "Чёткость (CAS + Deband)",
        shortLabel = "Чёткость",
        descriptionRu = "Чистит шум заливок и повышает чёткость без ореолов (минимальная нагрузка)",
        shaderModeId = 1,
        upscalesSub1080p = false,
    ),
    ANIME4K_FAST(
        storedKey = "anime4k_fast",
        labelRu = "Аниме (Anime4K Fast)",
        shortLabel = "Аниме 4K",
        descriptionRu = "Кубический апскейл 720p → 1080p, гладкие заливки и чёткие тёмные контуры",
        shaderModeId = 2,
        upscalesSub1080p = true,
    ),
    FSR_UPSCALE(
        storedKey = "fsr",
        labelRu = "Апскейл (FSR)",
        shortLabel = "FSR",
        descriptionRu = "Кубический апскейл 720p → 1080p, сглаживание лесенок и мягкий микроконтраст",
        shaderModeId = 3,
        upscalesSub1080p = true,
    ),
    ;

    val isEnabled: Boolean get() = this != OFF

    /**
     * Lower-cost fallback mode used if sustained frame drops are detected on weaker TV GPUs.
     */
    fun stepDownMode(): VideoEnhanceMode = when (this) {
        FSR_UPSCALE, ANIME4K_FAST -> CAS_DEBAND
        CAS_DEBAND, OFF -> OFF
    }

    companion object {
        const val MIN_INTENSITY = 10
        const val MAX_INTENSITY = 100
        const val INTENSITY_STEP = 10
        const val DEFAULT_INTENSITY = 50

        fun fromStored(key: String?): VideoEnhanceMode {
            val normalized = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.storedKey == normalized } ?: OFF
        }

        fun sanitizeIntensity(value: Int): Int {
            val clamped = value.coerceIn(MIN_INTENSITY, MAX_INTENSITY)
            return ((clamped + (INTENSITY_STEP / 2)) / INTENSITY_STEP) * INTENSITY_STEP
        }

        fun stepIntensity(current: Int, deltaSteps: Int): Int =
            sanitizeIntensity(sanitizeIntensity(current) + deltaSteps * INTENSITY_STEP)

        fun formatSummary(mode: VideoEnhanceMode, intensityPercent: Int): String =
            if (!mode.isEnabled) {
                mode.shortLabel
            } else {
                "${mode.shortLabel} • ${sanitizeIntensity(intensityPercent)}%"
            }
    }
}

/**
 * Resolution threshold controlling which streams are eligible for GPU video enhancement.
 * High-quality sources above the threshold are automatically left untouched (zero alteration).
 */
enum class VideoEnhanceMaxSource(
    val storedKey: String,
    val labelRu: String,
    val shortLabel: String,
    val descriptionRu: String,
    val maxWidthPx: Int,
    val maxHeightPx: Int,
    val maxNominalHeight: Int,
) {
    UP_TO_720P(
        storedKey = "720p",
        labelRu = "Только ≤ 720p (автопропуск 1080p+)",
        shortLabel = "≤ 720p",
        descriptionRu = "1080p, 2K и 4K идут напрямую без обработки",
        maxWidthPx = 1360,
        maxHeightPx = 760,
        maxNominalHeight = 720,
    ),
    UP_TO_1080P(
        storedKey = "1080p",
        labelRu = "До 1080p (автопропуск 2K/4K)",
        shortLabel = "≤ 1080p",
        descriptionRu = "Улучшает также сжатое 1080p; 2K и 4K не трогает",
        maxWidthPx = 2000,
        maxHeightPx = 1120,
        maxNominalHeight = 1080,
    ),
    ;

    fun next(): VideoEnhanceMaxSource = when (this) {
        UP_TO_720P -> UP_TO_1080P
        UP_TO_1080P -> UP_TO_720P
    }

    companion object {
        fun fromStored(key: String?): VideoEnhanceMaxSource {
            val normalized = key?.trim()?.lowercase().orEmpty()
            return entries.firstOrNull { it.storedKey == normalized } ?: UP_TO_720P
        }
    }
}

/**
 * Live parameters read atomically by the GL shader program on each rendered frame
 * so mode, intensity, threshold, and A/B compare changes apply instantaneously without reloading.
 */
data class VideoEnhanceConfig(
    val mode: VideoEnhanceMode = VideoEnhanceMode.OFF,
    val intensityPercent: Int = VideoEnhanceMode.DEFAULT_INTENSITY,
    val maxSource: VideoEnhanceMaxSource = VideoEnhanceMaxSource.UP_TO_720P,
    val bypassCompareOriginal: Boolean = false,
) {
    val normalizedIntensity: Float
        get() = (VideoEnhanceMode.sanitizeIntensity(intensityPercent) / 100f).coerceIn(0.1f, 1.0f)

    fun effectiveShaderModeIdFor(inputWidth: Int, inputHeight: Int): Int {
        if (bypassCompareOriginal || !mode.isEnabled) return 0
        if (!VideoEnhanceLogic.shouldProcessDimensions(inputWidth, inputHeight, maxSource)) return 0
        return mode.shaderModeId
    }
}
