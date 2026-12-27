package com.anistation.tv.player

import com.anistation.tv.domain.model.VideoStream
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Kotlin logic for GPU video enhancement:
 * - High-quality source auto-bypass (never alters clean 1080p/2K/4K streams above threshold).
 * - Safe 1080p output cap tailored for TV GPUs (Yandex TV Station / Mali-G52/G57).
 * - Dropped-frame watchdog to prevent stuttering on heavy scenes.
 * - Status formatting for Player UI and Debug HUD.
 */
object VideoEnhanceLogic {

    /** Maximum target output box when upscaling sub-1080p streams on TV GPU. */
    const val UPSCALE_TARGET_MAX_WIDTH = 1920
    const val UPSCALE_TARGET_MAX_HEIGHT = 1080

    /**
     * Returns `true` if a decoded video frame of [width] x [height] should be enhanced under [maxSource].
     *
     * Checks BOTH width and height so widescreen cinemascope 1080p movies (e.g. 1920x800)
     * and 4:3 remasters (e.g. 1440x1080) are accurately recognized as high-quality and skipped
     * when [maxSource] is [VideoEnhanceMaxSource.UP_TO_720P].
     */
    fun shouldProcessDimensions(
        width: Int,
        height: Int,
        maxSource: VideoEnhanceMaxSource,
    ): Boolean {
        if (width <= 0 || height <= 0) return false
        return width <= maxSource.maxWidthPx && height <= maxSource.maxHeightPx
    }

    /**
     * Returns `true` if a stream with nominal [resolutionHeight] (e.g. 360, 480, 720, 1080, 2160)
     * is eligible for enhancement under [maxSource].
     */
    fun shouldProcessResolutionHeight(
        resolutionHeight: Int,
        maxSource: VideoEnhanceMaxSource,
    ): Boolean {
        if (resolutionHeight <= 0) return false
        return resolutionHeight <= maxSource.maxHeightPx
    }

    /**
     * Decides whether ExoPlayer should attach the GL video effect pipeline before `prepare()`.
     *
     * Keeping `setVideoEffects(emptyList())` when enhancement is OFF or when a fixed-resolution
     * stream already exceeds [VideoEnhanceConfig.maxSource] preserves the zero-copy hardware
     * `SurfaceView` video plane (0% GPU shader overhead).
     *
     * For single-entry adaptive HLS/DASH master playlists (where resolution can switch dynamically
     * between 480p/720p/1080p), returns `true` so the GL shader can auto-bypass on 1080p+ frames
     * and instantly engage if the rendition drops to <= 720p.
     */
    fun shouldAttachGlEffect(
        config: VideoEnhanceConfig,
        stream: VideoStream?,
        availableStreamsCount: Int,
        selectedHlsTrackHeight: Int? = null,
    ): Boolean {
        if (!config.mode.isEnabled) return false
        if (stream == null) return true

        if (selectedHlsTrackHeight != null && selectedHlsTrackHeight > 0) {
            return shouldProcessResolutionHeight(selectedHlsTrackHeight, config.maxSource)
        }

        val isFixedRendition = availableStreamsCount > 1 || (!stream.isHls && !stream.isDash)
        if (isFixedRendition && stream.qualityRank > 0) {
            return shouldProcessResolutionHeight(stream.qualityRank, config.maxSource)
        }
        return true
    }

    /**
     * Computes target GL framebuffer size `(outWidth, outHeight)` for an input frame of
     * [inputWidth] x [inputHeight].
     *
     * - Never upscales sources above [VideoEnhanceConfig.maxSource] (returns native size).
     * - Never downscales and never exceeds [UPSCALE_TARGET_MAX_WIDTH] x [UPSCALE_TARGET_MAX_HEIGHT].
     * - For upscaling modes (`ANIME4K_FAST`, `FSR_UPSCALE`) on eligible sub-1080p streams, scales
     *   proportionally up to 1080p (aligned to even pixels), letting the TV's hardware PQ scaler
     *   finish the clean 2x `1080p -> 4K` display step.
     */
    fun computeOutputDimensions(
        inputWidth: Int,
        inputHeight: Int,
        config: VideoEnhanceConfig,
    ): Pair<Int, Int> {
        if (inputWidth <= 0 || inputHeight <= 0) {
            return inputWidth.coerceAtLeast(1) to inputHeight.coerceAtLeast(1)
        }
        if (!config.mode.isEnabled || !config.mode.upscalesSub1080p) {
            return inputWidth to inputHeight
        }
        if (!shouldProcessDimensions(inputWidth, inputHeight, config.maxSource)) {
            return inputWidth to inputHeight
        }
        if (inputWidth >= UPSCALE_TARGET_MAX_WIDTH || inputHeight >= UPSCALE_TARGET_MAX_HEIGHT) {
            return inputWidth to inputHeight
        }

        val scale = min(
            UPSCALE_TARGET_MAX_WIDTH.toFloat() / inputWidth.toFloat(),
            UPSCALE_TARGET_MAX_HEIGHT.toFloat() / inputHeight.toFloat(),
        ).coerceAtLeast(1f)

        val outW = alignEven((inputWidth * scale).roundToInt())
            .coerceIn(inputWidth, UPSCALE_TARGET_MAX_WIDTH)
        val outH = alignEven((inputHeight * scale).roundToInt())
            .coerceIn(inputHeight, UPSCALE_TARGET_MAX_HEIGHT)
        return outW to outH
    }

    private fun alignEven(value: Int): Int {
        val clamped = value.coerceAtLeast(2)
        return if (clamped % 2 == 0) clamped else clamped - 1
    }

    enum class RuntimeState {
        OFF,
        AUTO_SKIPPED_HIGH_QUALITY,
        COMPARE_ORIGINAL,
        ACTIVE,
    }

    data class RuntimeStatus(
        val state: RuntimeState,
        val panelBadgeText: String,
        val settingsRowSubtitle: String,
        val debugHudText: String,
    )

    /**
     * Builds human-readable Russian status labels for the player settings row, live enhancement
     * panel, and Debug HUD based on current config and decoded video dimensions.
     */
    fun resolveRuntimeStatus(
        config: VideoEnhanceConfig,
        activeVideoWidth: Int,
        activeVideoHeight: Int,
        fallbackQualityRank: Int = 0,
    ): RuntimeStatus {
        if (!config.mode.isEnabled) {
            return RuntimeStatus(
                state = RuntimeState.OFF,
                panelBadgeText = "Выкл (оригинал)",
                settingsRowSubtitle = "Выкл",
                debugHudText = "Выкл",
            )
        }

        val intensity = VideoEnhanceMode.sanitizeIntensity(config.intensityPercent)
        val hasMeasuredDimensions = activeVideoWidth > 0 && activeVideoHeight > 0
        val effectiveHeight = when {
            activeVideoHeight > 0 -> activeVideoHeight
            fallbackQualityRank > 0 -> fallbackQualityRank
            else -> 0
        }
        val sourceLabel = if (effectiveHeight > 0) {
            PlayerLogic.formatResolutionLabel(effectiveHeight)
        } else {
            ""
        }

        val eligible = when {
            hasMeasuredDimensions -> shouldProcessDimensions(activeVideoWidth, activeVideoHeight, config.maxSource)
            fallbackQualityRank > 0 -> shouldProcessResolutionHeight(fallbackQualityRank, config.maxSource)
            else -> true
        }

        if (!eligible) {
            val resSuffix = sourceLabel.takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()
            return RuntimeStatus(
                state = RuntimeState.AUTO_SKIPPED_HIGH_QUALITY,
                panelBadgeText = "Автопропуск$resSuffix — уже хорошее качество",
                settingsRowSubtitle = "Автопропуск$resSuffix • ${config.mode.shortLabel}",
                debugHudText = "Автопропуск$resSuffix",
            )
        }

        if (config.bypassCompareOriginal) {
            return RuntimeStatus(
                state = RuntimeState.COMPARE_ORIGINAL,
                panelBadgeText = "Сравнение: оригинал (без обработки)",
                settingsRowSubtitle = "${config.mode.shortLabel} • $intensity% (сравнение)",
                debugHudText = "Оригинал (сравнение)",
            )
        }

        val scaleSuffix = if (hasMeasuredDimensions) {
            val (outW, outH) = computeOutputDimensions(activeVideoWidth, activeVideoHeight, config)
            if (outH > activeVideoHeight || outW > activeVideoWidth) {
                " • ${PlayerLogic.formatResolutionLabel(activeVideoHeight)}→${PlayerLogic.formatResolutionLabel(outH)}"
            } else {
                " • ${PlayerLogic.formatResolutionLabel(activeVideoHeight)}"
            }
        } else {
            ""
        }

        return RuntimeStatus(
            state = RuntimeState.ACTIVE,
            panelBadgeText = "Активно: ${config.mode.shortLabel} $intensity%$scaleSuffix",
            settingsRowSubtitle = "${config.mode.shortLabel} • $intensity%",
            debugHudText = "${config.mode.shortLabel} $intensity%$scaleSuffix",
        )
    }
}

/**
 * Monitors dropped video frames while GPU enhancement is active and triggers a safe fallback
 * (step down to lighter mode or disable) if sustained drops indicate GPU overload on a TV SoC.
 */
class VideoEnhanceWatchdog(
    private val warmupMs: Long = DEFAULT_WARMUP_MS,
    private val windowMs: Long = DEFAULT_WINDOW_MS,
    private val dropThreshold: Int = DEFAULT_DROP_THRESHOLD,
) {
    private var activeSinceMs: Long = 0L
    private var windowStartMs: Long = 0L
    private var windowDrops: Int = 0

    fun reset(nowMs: Long) {
        activeSinceMs = nowMs
        windowStartMs = nowMs
        windowDrops = 0
    }

    /**
     * Records [droppedFrames] observed at [nowMs]. Returns `true` when sustained drops exceed
     * [dropThreshold] within [windowMs] after [warmupMs], resetting the window afterwards.
     */
    fun recordDrops(droppedFrames: Int, nowMs: Long): Boolean {
        if (droppedFrames <= 0) return false
        if (activeSinceMs == 0L) {
            activeSinceMs = nowMs
            windowStartMs = nowMs
            return false
        }
        if (nowMs - activeSinceMs < warmupMs) {
            return false
        }
        if (nowMs - windowStartMs > windowMs) {
            windowStartMs = nowMs
            windowDrops = 0
        }
        windowDrops += droppedFrames
        if (windowDrops >= dropThreshold) {
            windowStartMs = nowMs
            windowDrops = 0
            return true
        }
        return false
    }

    companion object {
        const val DEFAULT_WARMUP_MS = 4_000L
        const val DEFAULT_WINDOW_MS = 6_000L
        const val DEFAULT_DROP_THRESHOLD = 20
    }
}
