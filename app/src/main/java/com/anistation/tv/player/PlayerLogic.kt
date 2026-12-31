package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.TimelinePreviewTiles
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil

data class PreviewTileCoordinate(
    val sheetIndex: Int,
    val sheetUrl: String,
    val column: Int,
    val row: Int,
    val frameIndex: Int,
)

data class PlayerDebugStats(
    val resolutionText: String = "—",
    val codecsText: String = "—",
    val bitrateText: String = "—",
    val fpsAndDropsText: String = "—",
    val bufferText: String = "—",
    val videoEnhanceText: String = "Выкл",
    val playerExtractorText: String = "—",
    val cdnDomainText: String = "—",
    val skipTimingsText: String = "Нет",
)

/**
 * Pure playback logic helpers extracted for deterministic behavior and unit testing.
 */
object PlayerLogic {

    /**
     * Standard anime opening length (in seconds) used for manual opening skip when no timestamps exist.
     */
    const val MANUAL_OPENING_SKIP_SEC = 85

    /**
     * Maximum elapsed time (in milliseconds) between consecutive seek presses to count as a burst.
     */
    const val SEEK_BURST_WINDOW_MS = 900L

    /**
     * Idle timeout before auto-hiding controls in native Media3 mode while playing.
     */
    const val NATIVE_CONTROLS_AUTO_HIDE_MS = 5_000L

    /**
     * Idle timeout before auto-hiding top bar scrim in WebView fallback mode.
     */
    const val WEBVIEW_CONTROLS_AUTO_HIDE_MS = 6_000L

    /**
     * Idle timeout (in milliseconds) while paused before showing the minimal cinematic pause overlay.
     */
    const val PAUSE_SCREEN_IDLE_MS = 6_000L

    /**
     * Duration (in milliseconds) the floating Skip Opening button remains visible on screen
     * before auto-hiding with a progress-bar fill animation.
     */
    const val SKIP_OPENING_VISIBLE_MS = 7_000L

    /**
     * Normalized episode key used to identify the first episode where an anime's opening was shown,
     * stable across dubbings/providers (e.g. `"01"` and `"1"` both normalize to `"1"`).
     */
    fun normalizeOpeningEpisodeKey(episode: EpisodeSource): String {
        if (episode.numberSort > 0.0) {
            val asLong = episode.numberSort.toLong()
            return if (episode.numberSort == asLong.toDouble()) {
                asLong.toString()
            } else {
                episode.numberSort.toString()
            }
        }
        return episode.numberLabel.trim().lowercase(Locale.ROOT).ifEmpty { episode.id }
    }

    /**
     * Returns `true` when the active opening should be skipped automatically.
     *
     * Never auto-skips on the first time an opening is shown for a given anime/profile:
     * requires [openingSeenLoaded] and a previously recorded [firstSeenOpeningEpisodeKey]
     * from a different episode than [currentEpisodeKey].
     */
    fun shouldAutoSkipOpening(
        autoSkipEnabled: Boolean,
        alreadySkippedInEpisode: Boolean,
        inOpeningWindow: Boolean,
        openingSeenLoaded: Boolean,
        firstSeenOpeningEpisodeKey: String?,
        currentEpisodeKey: String,
    ): Boolean {
        if (!autoSkipEnabled || alreadySkippedInEpisode || !inOpeningWindow || !openingSeenLoaded) {
            return false
        }
        val seenKey = firstSeenOpeningEpisodeKey?.trim().orEmpty()
        val curKey = currentEpisodeKey.trim()
        return seenKey.isNotEmpty() && curKey.isNotEmpty() && seenKey != curKey
    }

    data class SkipOpeningUiState(
        val visible: Boolean,
        val showAutoHideProgress: Boolean,
        val shouldTickAutoHide: Boolean,
        val okKeySkipsWhenControlsHidden: Boolean,
    )

    /**
     * Computes visibility, auto-hide progress animation, timer ticking, and hidden-mode OK shortcut
     * behavior for the Skip Opening floating button.
     */
    fun resolveSkipOpeningUiState(
        inOpeningWindow: Boolean,
        openingSeenLoaded: Boolean,
        willAutoSkip: Boolean,
        useWebViewFallback: Boolean,
        isAnyOverlayOpen: Boolean,
        hasError: Boolean,
        showControls: Boolean,
        showCinematicPauseScreen: Boolean,
        isTimelineFocused: Boolean,
        isTimelineScrubNearRightEdge: Boolean,
        autoHidden: Boolean,
        isPlaying: Boolean,
        isBuffering: Boolean,
    ): SkipOpeningUiState {
        val eligible = inOpeningWindow &&
            openingSeenLoaded &&
            !willAutoSkip &&
            !useWebViewFallback &&
            !isAnyOverlayOpen &&
            !hasError &&
            !showCinematicPauseScreen
        if (!eligible) {
            return SkipOpeningUiState(
                visible = false,
                showAutoHideProgress = false,
                shouldTickAutoHide = false,
                okKeySkipsWhenControlsHidden = false,
            )
        }
        if (showControls) {
            val blockedByPreviewCard = isTimelineFocused && isTimelineScrubNearRightEdge
            return SkipOpeningUiState(
                visible = !blockedByPreviewCard,
                showAutoHideProgress = false,
                shouldTickAutoHide = false,
                okKeySkipsWhenControlsHidden = false,
            )
        }
        if (autoHidden) {
            return SkipOpeningUiState(
                visible = false,
                showAutoHideProgress = false,
                shouldTickAutoHide = false,
                okKeySkipsWhenControlsHidden = false,
            )
        }
        return SkipOpeningUiState(
            visible = true,
            showAutoHideProgress = true,
            shouldTickAutoHide = isPlaying && !isBuffering,
            okKeySkipsWhenControlsHidden = true,
        )
    }

    /**
     * Returns `true` when the player has been paused and idle long enough with no active overlay,
     * error, or timeline scrub to transition into the clean cinematic pause screen.
     */
    fun shouldShowCinematicPauseScreen(
        isPlaying: Boolean,
        isBuffering: Boolean,
        showControls: Boolean,
        isAnyOverlayOpen: Boolean,
        useWebViewFallback: Boolean,
        hasError: Boolean,
        isTimelineFocused: Boolean,
        idleMs: Long,
    ): Boolean = !isPlaying &&
        !isBuffering &&
        showControls &&
        !isAnyOverlayOpen &&
        !useWebViewFallback &&
        !hasError &&
        !isTimelineFocused &&
        idleMs >= PAUSE_SCREEN_IDLE_MS

    /**
     * Dynamic subtitle bottom padding fraction so subtitles lift cleanly above the active HUD.
     */
    fun computeSubtitleBottomPaddingFraction(
        showControls: Boolean,
        isTimelineFocused: Boolean,
        isQuickSeekVisible: Boolean,
    ): Float = when {
        showControls && isTimelineFocused -> 0.48f
        showControls -> 0.32f
        isQuickSeekVisible -> 0.24f
        else -> 0.08f
    }

    /**
     * Grace window (in seconds) before [durationSec] where an ending timestamp is extended
     * through the end of the episode so the skip prompt does not flicker off in the final seconds.
     */
    private const val END_OF_EPISODE_GRACE_SEC = 5

    /**
     * Lead window (in seconds) before the end of an episode when next-episode stream prefetch starts.
     */
    const val PREFETCH_LEAD_BEFORE_END_SEC = 90

    /**
     * Lead window (in seconds) before [EpisodeSource.endingStartSec] when next-episode stream prefetch starts.
     */
    const val PREFETCH_LEAD_BEFORE_ENDING_SEC = 30

    /**
     * Returns `true` when playback has entered the pre-end or pre-ending window and background
     * `resolveStream` prefetch for the next playable episode should begin (#40).
     */
    fun shouldPrefetchNextEpisode(
        positionSec: Int,
        durationSec: Int,
        endingStartSec: Int?,
        hasNextEpisode: Boolean,
        isPlaybackReady: Boolean,
        isWebViewMode: Boolean,
    ): Boolean {
        if (!hasNextEpisode || !isPlaybackReady || isWebViewMode || positionSec < 0) {
            return false
        }
        val nearEnding = endingStartSec != null &&
            endingStartSec > 0 &&
            positionSec >= (endingStartSec - PREFETCH_LEAD_BEFORE_ENDING_SEC).coerceAtLeast(0)
        val nearEnd = durationSec > 0 &&
            (durationSec - positionSec) <= PREFETCH_LEAD_BEFORE_END_SEC
        return nearEnding || nearEnd
    }

    /**
     * Computes the accelerated seek step (in seconds) based on consecutive D-pad press [burstCount]:
     * - `<= 2` presses: 10s
     * - `3..5` presses: 30s
     * - `>= 6` presses: 60s
     */
    fun computeAcceleratedSeekStepSec(burstCount: Int): Int = when {
        burstCount <= 2 -> 10
        burstCount <= 5 -> 30
        else -> 60
    }

    /**
     * Finds the next playable episode index after [currentIndex].
     *
     * - Returns `null` if there are no episodes after [currentIndex].
     * - When [skipFillers] is `false`, returns `currentIndex + 1`.
     * - When [skipFillers] is `true`, scans forward from `currentIndex + 1` and returns the first
     *   index where [isFiller] returns `false`, or `null` if all remaining episodes are fillers.
     */
    fun findNextPlayableEpisodeIndex(
        episodes: List<EpisodeSource>,
        currentIndex: Int,
        skipFillers: Boolean,
        isFiller: (EpisodeSource) -> Boolean,
    ): Int? {
        val nextIndex = currentIndex + 1
        if (nextIndex < 0 || nextIndex >= episodes.size) return null
        if (!skipFillers) return nextIndex

        for (index in nextIndex..episodes.lastIndex) {
            if (!isFiller(episodes[index])) {
                return index
            }
        }
        return null
    }

    /**
     * Returns `true` when [positionSec] is inside the episode's ending window.
     *
     * - Returns `false` if [endingStartSec] is `null`, non-positive, or not yet reached.
     * - When [endingEndSec] is present and greater than [endingStartSec], returns `true` for
     *   `endingStartSec until endingEndSec`. If [durationSec] is known and [endingEndSec] falls
     *   within [END_OF_EPISODE_GRACE_SEC] seconds of [durationSec], the window remains open
     *   through [durationSec] inclusive to prevent last-second UI flicker.
     * - When [endingEndSec] is `null` (or not greater than [endingStartSec]), the window stays
     *   open from [endingStartSec] through [durationSec] (or indefinitely when [durationSec] <= 0).
     */
    fun isInEndingWindow(
        positionSec: Int,
        durationSec: Int,
        endingStartSec: Int?,
        endingEndSec: Int?,
    ): Boolean {
        if (endingStartSec == null || endingStartSec <= 0 || positionSec < endingStartSec) {
            return false
        }
        return if (endingEndSec != null && endingEndSec > endingStartSec) {
            if (durationSec > 0 && endingEndSec >= durationSec - END_OF_EPISODE_GRACE_SEC) {
                positionSec <= durationSec
            } else {
                positionSec in endingStartSec until endingEndSec
            }
        } else {
            durationSec <= 0 || positionSec <= durationSec
        }
    }

    /**
     * Finds the best matching episode index in [targetEpisodes] when switching translation/dub groups.
     *
     * Matching priority:
     * 1. Exact case-insensitive match on trimmed [EpisodeSource.numberLabel].
     * 2. Exact numeric match on [EpisodeSource.numberSort].
     * 3. Episode with the smallest absolute delta from [currentEpisodeSort].
     *
     * Returns `0` when [targetEpisodes] is empty.
     */
    fun findMatchingEpisodeIndex(
        targetEpisodes: List<EpisodeSource>,
        currentEpisodeNumber: String,
        currentEpisodeSort: Double,
    ): Int {
        if (targetEpisodes.isEmpty()) return 0

        val normalizedCurrentNumber = currentEpisodeNumber.trim()
        if (normalizedCurrentNumber.isNotEmpty()) {
            val exactLabelIndex = targetEpisodes.indexOfFirst {
                it.numberLabel.trim().equals(normalizedCurrentNumber, ignoreCase = true)
            }
            if (exactLabelIndex >= 0) return exactLabelIndex
        }

        val exactSortIndex = targetEpisodes.indexOfFirst { it.numberSort == currentEpisodeSort }
        if (exactSortIndex >= 0) return exactSortIndex

        var bestIndex = 0
        var bestDistance = Double.POSITIVE_INFINITY
        targetEpisodes.forEachIndexed { index, episode ->
            val distance = abs(episode.numberSort - currentEpisodeSort)
            if (distance < bestDistance) {
                bestDistance = distance
                bestIndex = index
            }
        }
        return bestIndex
    }

    /**
     * Finds the exact matching episode index in [targetEpisodes] for [currentEpisode], or `-1`
     * when [targetEpisodes] does not contain that episode (never falling back to an unrelated
     * nearest episode).
     *
     * Matching priority:
     * 1. Exact case-insensitive match on trimmed [EpisodeSource.numberLabel].
     * 2. Exact match via [isSameEpisode] (covers padded labels like `"01"` vs `"1"` via `numberSort`).
     */
    fun findExactEpisodeIndex(
        targetEpisodes: List<EpisodeSource>,
        currentEpisode: EpisodeSource,
    ): Int {
        if (targetEpisodes.isEmpty()) return -1

        val normalizedCurrentNumber = currentEpisode.numberLabel.trim()
        if (normalizedCurrentNumber.isNotEmpty()) {
            val exactLabelIndex = targetEpisodes.indexOfFirst {
                it.numberLabel.trim().equals(normalizedCurrentNumber, ignoreCase = true)
            }
            if (exactLabelIndex >= 0) return exactLabelIndex
        }

        return targetEpisodes.indexOfFirst { isSameEpisode(it, currentEpisode) }
    }

    /**
     * Returns `true` when two [EpisodeSource] entries represent the same episode number
     * across different dubbing/player groups (so playback position can safely be carried over).
     */
    fun isSameEpisode(first: EpisodeSource, second: EpisodeSource): Boolean {
        val a = first.numberLabel.trim()
        val b = second.numberLabel.trim()
        if (a.isNotEmpty() && a.equals(b, ignoreCase = true)) return true
        return first.numberSort == second.numberSort
    }

    /**
     * Returns the position in milliseconds to persist when skipping to the next episode from
     * an ending window so that local progress storage records the episode as watched (`isWatched = true`).
     */
    fun completedPositionMsForSkip(durationMs: Long, fallbackPositionMs: Long): Long =
        if (durationMs > 0L) durationMs else fallbackPositionMs

    /**
     * Resolves the best matching [EpisodeGroup] index for a saved dubbing/subtitle & player preference.
     *
     * Priority:
     * 1. Exact [EpisodeGroup.id] match (when [preferredGroupId] is non-blank and has episodes).
     * 2. Case-insensitive match on both [EpisodeGroup.translationName] and [EpisodeGroup.playerName].
     * 3. Case-insensitive match on [EpisodeGroup.translationName] alone.
     *
     * Returns `-1` when no matching group exists so callers can fall back gracefully.
     */
    fun findPreferredEpisodeGroupIndex(
        groups: List<EpisodeGroup>,
        preferredGroupId: String?,
        preferredTranslation: String?,
        preferredPlayer: String?,
    ): Int {
        if (groups.isEmpty()) return -1

        val normGroupId = preferredGroupId?.trim().orEmpty()
        if (normGroupId.isNotEmpty()) {
            val byId = groups.indexOfFirst { it.id == normGroupId && it.episodes.isNotEmpty() }
            if (byId >= 0) return byId
        }

        val normTrans = preferredTranslation?.trim().orEmpty()
        val normPlayer = preferredPlayer?.trim().orEmpty()
        if (normTrans.isEmpty()) return -1

        if (normPlayer.isNotEmpty()) {
            val exact = groups.indexOfFirst {
                it.translationName.trim().equals(normTrans, ignoreCase = true) &&
                    it.playerName.trim().equals(normPlayer, ignoreCase = true) &&
                    it.episodes.isNotEmpty()
            }
            if (exact >= 0) return exact
        }

        return groups.indexOfFirst {
            it.translationName.trim().equals(normTrans, ignoreCase = true) && it.episodes.isNotEmpty()
        }
    }

    /**
     * Accelerated step (in seconds) while scrubbing along the focusable player timeline.
     * Starts at 5s (matching Kodik's 5s preview sprite interval) and ramps smoothly on sustained holds.
     */
    fun computeTimelineScrubStepSec(burstCount: Int, durationMs: Long): Int {
        val base = when {
            burstCount <= 3 -> 5
            burstCount <= 8 -> 10
            burstCount <= 16 -> 30
            else -> 60
        }
        return if (durationMs in 1L..180_000L) minOf(base, 10) else base
    }

    /**
     * Returns `true` when pressing `DPAD_UP` on the focused timeline should hide the player
     * control panel (#35). Ignores key repeats (`repeatCount > 0`) so holding Up never triggers
     * accidental hides or open/close oscillation.
     */
    fun shouldHideControlsOnTimelineUp(isTimelineFocused: Boolean, repeatCount: Int): Boolean =
        isTimelineFocused && repeatCount == 0

    /**
     * Returns `true` when pressing `DPAD_UP` / `DPAD_DOWN` with controls hidden should open
     * the player control panel (#29, #35). Ignores key repeats (`repeatCount > 0`) so holding Up
     * after hiding controls from the timeline never re-opens the panel in a loop.
     */
    fun shouldOpenControlsOnHiddenVerticalDpad(repeatCount: Int): Boolean =
        repeatCount == 0

    /**
     * Maps a playback timestamp [positionMs] to the exact sprite sheet URL and (col, row) tile
     * for Kodik-style tiled timeline previews.
     */
    fun resolvePreviewTileCoordinate(
        tiles: TimelinePreviewTiles,
        positionMs: Long,
    ): PreviewTileCoordinate? {
        if (tiles.intervalSec <= 0 || tiles.columns <= 0 || tiles.rows <= 0 || !tiles.pattern.contains("{index}")) {
            return null
        }
        val perSheet = tiles.columns * tiles.rows
        val posSec = (positionMs.coerceAtLeast(0L) / 1000L).toInt()
        val frameNum = maxOf(1, ceil(posSec.toDouble() / tiles.intervalSec.toDouble()).toInt())
        val sheetIndex = maxOf(1, ceil(frameNum.toDouble() / perSheet.toDouble()).toInt())
        val indexInSheet = (frameNum - 1) % perSheet
        val col = indexInSheet % tiles.columns
        val row = indexInSheet / tiles.columns
        val padWidth = tiles.indexPadWidth.coerceAtLeast(1)
        val url = tiles.pattern.replace("{index}", sheetIndex.toString().padStart(padWidth, '0'))
        return PreviewTileCoordinate(
            sheetIndex = sheetIndex,
            sheetUrl = url,
            column = col,
            row = row,
            frameIndex = frameNum,
        )
    }

    /**
     * Formats video vertical resolution into a clear TV label (`2160p (4K)`, `1440p (2K)`, `1080p`, etc.).
     */
    fun formatResolutionLabel(height: Int): String = when {
        height >= 2160 -> "${height}p (4K)"
        height >= 1440 -> "${height}p (2K)"
        height > 0 -> "${height}p"
        else -> "Авто"
    }

    /**
     * Finds a backup `(groupIndex, episodeIndex)` for [currentEpisode] when the active player fails
     * to extract or play a stream (e.g., CVH/Aksor episode unavailable -> seamlessly fall back to
     * another player carrying the same dubbing/translation such as AniLibria HLS, Aksor, Alloha, or Kodik).
     */
    fun findFallbackEpisodeGroup(
        groups: List<EpisodeGroup>,
        failedGroupIndices: Set<Int>,
        currentGroupIndex: Int,
        currentEpisode: EpisodeSource,
    ): Pair<Int, Int>? {
        if (groups.size <= 1) return null
        val currentGroup = groups.getOrNull(currentGroupIndex)
        val currentRawName = currentGroup?.translationName?.ifBlank { currentEpisode.translationName }
            ?: currentEpisode.translationName
        val currentType = DubbingPickerLogic.classifyDubbingType(currentRawName)
        val targetStudio = DubbingPickerLogic.normalizeStudioKey(currentRawName, currentType)

        var bestCandidate: Triple<Int, Int, Int>? = null // (score, groupIdx, epIdx)

        groups.forEachIndexed { idx, group ->
            if (idx == currentGroupIndex || idx in failedGroupIndices || group.episodes.isEmpty()) return@forEachIndexed
            val epIdx = group.episodes.indexOfFirst { isSameEpisode(it, currentEpisode) }
            if (epIdx < 0) return@forEachIndexed

            val candidateType = DubbingPickerLogic.classifyDubbingType(group.translationName)
            // Keep types strictly separated (never fall back from Дубляж -> Субтитры or Озвучка -> Субтитры)
            if (candidateType != currentType) return@forEachIndexed

            val candidateStudio = DubbingPickerLogic.normalizeStudioKey(group.translationName, candidateType)
            val sameStudio = targetStudio == candidateStudio && (
                targetStudio.isNotBlank() ||
                    currentType == DubbingType.SUBTITLES ||
                    currentType == DubbingType.ORIGINAL
                )
            val partialStudio = !sameStudio &&
                targetStudio.length >= 3 &&
                candidateStudio.length >= 3 &&
                (candidateStudio.contains(targetStudio) || targetStudio.contains(candidateStudio))
            val bothSubtitles = currentType == DubbingType.SUBTITLES && candidateType == DubbingType.SUBTITLES

            // Require at least a matching studio/translation (or both subtitles/original) so we never
            // silently switch the viewer to a completely unrelated voiceover.
            if (!sameStudio && !partialStudio && !bothSubtitles) {
                return@forEachIndexed
            }

            val transBoost = when {
                sameStudio -> 10_000
                partialStudio -> 6_000
                else -> 3_000
            }
            val playerKey = DubbingPickerLogic.canonicalPlayerKey(group.playerName)
            val playerReliabilityBoost = DubbingPickerLogic.playerPriority(playerKey)
            val totalScore = transBoost + playerReliabilityBoost
            if (bestCandidate == null || totalScore > bestCandidate!!.first) {
                bestCandidate = Triple(totalScore, idx, epIdx)
            }
        }

        return bestCandidate?.let { it.second to it.third }
    }

    fun formatResolutionWithDimensions(width: Int, height: Int): String = when {
        width > 0 && height > 0 -> "${width}×${height} (${formatResolutionLabel(height)})"
        height > 0 -> formatResolutionLabel(height)
        else -> "—"
    }

    fun formatVideoCodecLabel(mimeType: String?, codecs: String?): String {
        val mime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val codec = codecs?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            mime == "video/avc" || codec.startsWith("avc") || codec.startsWith("h264") -> "H.264"
            mime == "video/hevc" || codec.startsWith("hev") || codec.startsWith("hvc") -> "H.265"
            mime == "video/av01" || codec.startsWith("av01") -> "AV1"
            mime == "video/x-vnd.on2.vp9" || codec.startsWith("vp9") || codec.startsWith("vp09") -> "VP9"
            mime == "video/x-vnd.on2.vp8" || codec.startsWith("vp8") -> "VP8"
            codec.isNotBlank() -> codec.substringBefore('.').uppercase(Locale.ROOT)
            mime.contains('/') -> mime.substringAfter('/').uppercase(Locale.ROOT)
            else -> "—"
        }
    }

    fun formatAudioCodecLabel(mimeType: String?, codecs: String?): String {
        val mime = mimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
        val codec = codecs?.trim()?.lowercase(Locale.ROOT).orEmpty()
        return when {
            mime == "audio/mp4a-latm" || codec.startsWith("mp4a") -> "AAC"
            mime == "audio/opus" || codec.startsWith("opus") -> "Opus"
            mime == "audio/vorbis" || codec.startsWith("vorbis") -> "Vorbis"
            mime == "audio/ac3" || codec.startsWith("ac-3") -> "AC3"
            mime == "audio/eac3" || codec.startsWith("ec-3") -> "E-AC3"
            mime == "audio/flac" || codec.startsWith("flac") -> "FLAC"
            mime == "audio/mpeg" -> "MP3"
            codec.isNotBlank() -> codec.substringBefore('.').uppercase(Locale.ROOT)
            mime.contains('/') -> mime.substringAfter('/').uppercase(Locale.ROOT)
            else -> "—"
        }
    }

    fun formatBitrate(bitrateBps: Long): String {
        if (bitrateBps <= 0L) return "—"
        return if (bitrateBps >= 1_000_000L) {
            String.format(Locale.US, "%.1f Мбит/с", bitrateBps / 1_000_000.0)
        } else {
            "${(bitrateBps / 1_000L).coerceAtLeast(1L)} Кбит/с"
        }
    }

    fun formatFpsAndDrops(fps: Float, droppedFrames: Int): String {
        val safeDrops = droppedFrames.coerceAtLeast(0)
        val fpsText = if (fps > 0f) {
            val rounded = kotlin.math.round(fps)
            if (abs(fps - rounded) < 0.005f) {
                "${rounded.toInt()} fps"
            } else {
                String.format(Locale.US, "%.2f fps", fps)
            }
        } else {
            "— fps"
        }
        return "$fpsText • drop: $safeDrops"
    }

    fun formatBufferInfo(bufferedAheadMs: Long, bufferedPercent: Int): String {
        val sec = bufferedAheadMs.coerceAtLeast(0L) / 1000.0
        val pct = bufferedPercent.coerceIn(0, 100)
        return String.format(Locale.US, "%.1f с (%d%%)", sec, pct)
    }

    fun extractCdnDomain(url: String?): String {
        val clean = url?.trim().orEmpty()
        if (clean.isEmpty()) return "—"
        val okHost = clean.toHttpUrlOrNull()?.host?.takeIf { it.isNotBlank() }
        if (okHost != null) return okHost
        return runCatching { URI(clean).host?.takeIf { it.isNotBlank() } }.getOrNull() ?: "—"
    }

    fun formatPlayerExtractor(
        playerName: String?,
        isWebViewFallback: Boolean,
        isDash: Boolean,
        isHls: Boolean,
    ): String {
        if (isWebViewFallback) return "WebView (iframe)"
        val source = playerName?.trim()?.takeIf { it.isNotBlank() } ?: "ExoPlayer"
        val proto = when {
            isDash -> "DASH"
            isHls -> "HLS"
            else -> "MP4"
        }
        return "$source • $proto"
    }
}
