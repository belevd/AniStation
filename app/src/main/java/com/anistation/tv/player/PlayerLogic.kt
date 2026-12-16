package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.TimelinePreviewTiles
import kotlin.math.abs
import kotlin.math.ceil

data class PreviewTileCoordinate(
    val sheetIndex: Int,
    val sheetUrl: String,
    val column: Int,
    val row: Int,
    val frameIndex: Int,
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
     * Grace window (in seconds) before [durationSec] where an ending timestamp is extended
     * through the end of the episode so the skip prompt does not flicker off in the final seconds.
     */
    private const val END_OF_EPISODE_GRACE_SEC = 5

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
        val url = tiles.pattern.replace("{index}", sheetIndex.toString().padStart(4, '0'))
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
}
