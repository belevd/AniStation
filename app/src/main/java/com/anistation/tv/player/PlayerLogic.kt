package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeSource
import kotlin.math.abs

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
}
