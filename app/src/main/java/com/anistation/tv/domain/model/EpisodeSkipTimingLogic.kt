package com.anistation.tv.domain.model

import kotlin.math.abs

enum class SkipTimingSource(val label: String) {
    NATIVE("Источник"),
    SIBLING_SAME_DUB("Та же озвучка"),
    SIBLING_SAME_PROVIDER("Другая озвучка"),
    ANILIBRIA("AniLibria"),
    YUMMY("YummyAnime"),
    ANIBOOM("Aniboom"),
    ANISKIP("AniSkip"),
}

data class ResolvedSkipTimings(
    val openingStartSec: Int? = null,
    val openingEndSec: Int? = null,
    val openingSource: SkipTimingSource? = null,
    val endingStartSec: Int? = null,
    val endingEndSec: Int? = null,
    val endingSource: SkipTimingSource? = null,
) {
    val hasOpening: Boolean
        get() = openingStartSec != null &&
            openingEndSec != null &&
            openingStartSec >= 0 &&
            openingEndSec > openingStartSec

    val hasEnding: Boolean
        get() = endingStartSec != null &&
            endingStartSec > 0 &&
            (endingEndSec == null || endingEndSec > endingStartSec)

    val isComplete: Boolean
        get() = hasOpening && hasEnding

    fun mergeMissingFrom(fallback: ResolvedSkipTimings): ResolvedSkipTimings {
        val useFallbackOpening = !hasOpening && fallback.hasOpening
        val useFallbackEnding = !hasEnding && fallback.hasEnding
        if (!useFallbackOpening && !useFallbackEnding) return this
        return ResolvedSkipTimings(
            openingStartSec = if (useFallbackOpening) fallback.openingStartSec else openingStartSec,
            openingEndSec = if (useFallbackOpening) fallback.openingEndSec else openingEndSec,
            openingSource = if (useFallbackOpening) fallback.openingSource else openingSource,
            endingStartSec = if (useFallbackEnding) fallback.endingStartSec else endingStartSec,
            endingEndSec = if (useFallbackEnding) fallback.endingEndSec else endingEndSec,
            endingSource = if (useFallbackEnding) fallback.endingSource else endingSource,
        )
    }

    fun formatDebugSummary(): String {
        if (!hasOpening && !hasEnding) return "Нет"
        val opPart = if (hasOpening) {
            "OP ${formatSec(openingStartSec!!)}–${formatSec(openingEndSec!!)}"
        } else {
            null
        }
        val edPart = if (hasEnding) {
            val endStr = endingEndSec?.let { "–${formatSec(it)}" }.orEmpty()
            "ED ${formatSec(endingStartSec!!)}$endStr"
        } else {
            null
        }
        return when {
            opPart != null && edPart != null && openingSource == endingSource -> {
                val src = openingSource?.label?.let { " ($it)" }.orEmpty()
                "$opPart • $edPart$src"
            }
            opPart != null && edPart != null -> {
                val opSrc = openingSource?.label?.let { " ($it)" }.orEmpty()
                val edSrc = endingSource?.label?.let { " ($it)" }.orEmpty()
                "$opPart$opSrc • $edPart$edSrc"
            }
            opPart != null -> {
                val opSrc = openingSource?.label?.let { " ($it)" }.orEmpty()
                "$opPart$opSrc"
            }
            else -> {
                val edSrc = endingSource?.label?.let { " ($it)" }.orEmpty()
                "$edPart$edSrc"
            }
        }
    }

    companion object {
        val EMPTY = ResolvedSkipTimings()

        private fun formatSec(sec: Int): String {
            val safe = sec.coerceAtLeast(0)
            val mins = safe / 60
            val remSec = safe % 60
            return "$mins:${remSec.toString().padStart(2, '0')}"
        }
    }
}

data class AniSkipSegment(
    val skipType: String,
    val startSec: Int,
    val endSec: Int,
    val episodeLengthSec: Int = 0,
)

data class AniboomSkipTimings(
    val openingStartSec: Int? = null,
    val openingEndSec: Int? = null,
    val endingStartSec: Int? = null,
    val endingEndSec: Int? = null,
    val durationSec: Int? = null,
)

data class RemoteSkipTimingBundle(
    val extraGroups: List<EpisodeGroup> = emptyList(),
    val aniboom: AniboomSkipTimings? = null,
    val aniSkipSegments: List<AniSkipSegment> = emptyList(),
)

/**
 * Pure multi-source skip timing cascade resolver.
 *
 * Priority order (applied independently for opening and ending):
 * 1. Active episode's own timings (`EpisodeSource` + `StreamResolution.Direct`)
 * 2. Sibling groups already loaded for the same anime (YummyAnime / AniLibria / other dubs)
 * 3. Lazy Aniboom embed `skipSegments` from a sibling AnimeGO group
 * 4. AniSkip API v2 crowdsourced skip times by MAL/Shikimori ID
 */
object EpisodeSkipTimingLogic {

    const val MAX_OPENING_DURATION_DIFF_SEC = 60
    const val MAX_ENDING_DURATION_DIFF_SEC = 45
    const val CLOSE_DURATION_TOLERANCE_SEC = 10
    const val MIN_ENDING_MARGIN_BEFORE_END_SEC = 5

    fun episodeMatchKey(ep: EpisodeSource): String {
        val intNum = EpisodeMetadataEnricher.integerEpisodeNumber(ep.numberSort)
        return if (intNum != null) {
            "num:$intNum"
        } else {
            "lbl:${ep.numberLabel.trim().lowercase()}"
        }
    }

    fun fromNative(
        episode: EpisodeSource?,
        streamDirect: ResolvedSkipTimings = ResolvedSkipTimings.EMPTY,
    ): ResolvedSkipTimings {
        val epOpeningStart = episode?.openingStartSec
        val epOpeningEnd = episode?.openingEndSec
        val epEndingStart = episode?.endingStartSec
        val epEndingEnd = episode?.endingEndSec

        val fromEp = ResolvedSkipTimings(
            openingStartSec = epOpeningStart,
            openingEndSec = epOpeningEnd,
            openingSource = if (epOpeningStart != null && epOpeningEnd != null && epOpeningStart >= 0 && epOpeningEnd > epOpeningStart) {
                SkipTimingSource.NATIVE
            } else {
                null
            },
            endingStartSec = epEndingStart,
            endingEndSec = epEndingEnd,
            endingSource = if (epEndingStart != null && epEndingStart > 0 && (epEndingEnd == null || epEndingEnd > epEndingStart)) {
                SkipTimingSource.NATIVE
            } else {
                null
            },
        )
        return fromEp.mergeMissingFrom(streamDirect)
    }

    fun isValidFallbackOpening(
        startSec: Int?,
        endSec: Int?,
        actualDurationSec: Int,
        donorDurationSec: Int?,
    ): Boolean {
        if (startSec == null || endSec == null) return false
        if (startSec < 0 || endSec <= startSec) return false
        if (actualDurationSec > 0) {
            if (endSec >= actualDurationSec) return false
            if (donorDurationSec != null && donorDurationSec > 0) {
                if (abs(donorDurationSec - actualDurationSec) > MAX_OPENING_DURATION_DIFF_SEC) {
                    return false
                }
            }
        }
        return true
    }

    fun isValidFallbackEnding(
        startSec: Int?,
        endSec: Int?,
        actualDurationSec: Int,
        donorDurationSec: Int?,
    ): Boolean {
        if (startSec == null || startSec <= 0) return false
        if (endSec != null && endSec <= startSec) return false
        if (actualDurationSec > 0) {
            if (startSec >= actualDurationSec - MIN_ENDING_MARGIN_BEFORE_END_SEC) return false
            if (donorDurationSec != null && donorDurationSec > 0) {
                if (abs(donorDurationSec - actualDurationSec) > MAX_ENDING_DURATION_DIFF_SEC) {
                    return false
                }
            }
        }
        return true
    }

    private data class RankedSibling(
        val episode: EpisodeSource,
        val source: SkipTimingSource,
        val sourceRank: Int,
        val durationBucket: Int,
        val durationDiff: Int,
    )

    fun findSiblingTimings(
        activeGroup: EpisodeGroup?,
        currentEpisode: EpisodeSource?,
        allGroups: List<EpisodeGroup>,
        actualDurationSec: Int,
    ): ResolvedSkipTimings {
        if (currentEpisode == null || allGroups.isEmpty()) return ResolvedSkipTimings.EMPTY
        val effectiveDurationSec = actualDurationSec.takeIf { it > 0 } ?: (currentEpisode.durationSec ?: 0)
        val targetKey = episodeMatchKey(currentEpisode)
        val activeTranslation = (currentEpisode.translationName.ifBlank { activeGroup?.translationName.orEmpty() }).trim()
        val activePlayer = (currentEpisode.playerName.ifBlank { activeGroup?.playerName.orEmpty() }).trim()
        val activeProvider = (currentEpisode.sourceProviderId ?: activeGroup?.sourceProviderId)?.trim().orEmpty()

        val candidates = mutableListOf<RankedSibling>()
        for (group in allGroups) {
            if (activeGroup != null && (group === activeGroup || group.id == activeGroup.id)) continue
            val match = group.episodes.firstOrNull { ep ->
                ep.id != currentEpisode.id && episodeMatchKey(ep) == targetKey
            } ?: continue

            val hasAnyTiming = (match.openingStartSec != null && match.openingEndSec != null) ||
                match.endingStartSec != null
            if (!hasAnyTiming) continue

            val candTranslation = (match.translationName.ifBlank { group.translationName }).trim()
            val candPlayer = (match.playerName.ifBlank { group.playerName }).trim()
            val candProvider = (match.sourceProviderId ?: group.sourceProviderId)?.trim().orEmpty()

            val (sourceRank, sourceLabel) = when {
                activeTranslation.isNotBlank() && candTranslation.equals(activeTranslation, ignoreCase = true) ->
                    0 to SkipTimingSource.SIBLING_SAME_DUB
                activeProvider.isNotBlank() && candProvider.equals(activeProvider, ignoreCase = true) &&
                    activePlayer.isNotBlank() && candPlayer.equals(activePlayer, ignoreCase = true) ->
                    1 to SkipTimingSource.SIBLING_SAME_PROVIDER
                activeProvider.isNotBlank() && candProvider.equals(activeProvider, ignoreCase = true) ->
                    2 to SkipTimingSource.SIBLING_SAME_PROVIDER
                candProvider.equals("anilibria", ignoreCase = true) ||
                    candTranslation.equals("AniLibria", ignoreCase = true) ->
                    3 to SkipTimingSource.ANILIBRIA
                candProvider.equals("yummy", ignoreCase = true) ->
                    4 to SkipTimingSource.YUMMY
                else ->
                    5 to SkipTimingSource.SIBLING_SAME_PROVIDER
            }

            val donorDur = match.durationSec?.takeIf { it > 0 }
            val (durationBucket, durationDiff) = if (effectiveDurationSec > 0 && donorDur != null) {
                val diff = abs(donorDur - effectiveDurationSec)
                val bucket = if (diff <= CLOSE_DURATION_TOLERANCE_SEC) 0 else 2
                bucket to diff
            } else {
                1 to Int.MAX_VALUE / 2
            }

            candidates.add(
                RankedSibling(
                    episode = match,
                    source = sourceLabel,
                    sourceRank = sourceRank,
                    durationBucket = durationBucket,
                    durationDiff = durationDiff,
                ),
            )
        }

        if (candidates.isEmpty()) return ResolvedSkipTimings.EMPTY

        val sorted = candidates.sortedWith(
            compareBy<RankedSibling> { it.durationBucket }
                .thenBy { it.sourceRank }
                .thenBy { it.durationDiff },
        )

        val bestOpening = sorted.firstOrNull { cand ->
            isValidFallbackOpening(
                startSec = cand.episode.openingStartSec,
                endSec = cand.episode.openingEndSec,
                actualDurationSec = effectiveDurationSec,
                donorDurationSec = cand.episode.durationSec,
            )
        }
        val bestEnding = sorted.firstOrNull { cand ->
            isValidFallbackEnding(
                startSec = cand.episode.endingStartSec,
                endSec = cand.episode.endingEndSec,
                actualDurationSec = effectiveDurationSec,
                donorDurationSec = cand.episode.durationSec,
            )
        }

        return ResolvedSkipTimings(
            openingStartSec = bestOpening?.episode?.openingStartSec,
            openingEndSec = bestOpening?.episode?.openingEndSec,
            openingSource = bestOpening?.source,
            endingStartSec = bestEnding?.episode?.endingStartSec,
            endingEndSec = bestEnding?.episode?.endingEndSec,
            endingSource = bestEnding?.source,
        )
    }

    /**
     * Finds the best sibling episode whose `iframeUrl` is an Aniboom embed so we can lazily fetch
     * `skipSegments` from its HTML when opening or ending timings are still missing.
     */
    fun findAniboomFallbackEpisode(
        activeGroup: EpisodeGroup?,
        currentEpisode: EpisodeSource?,
        allGroups: List<EpisodeGroup>,
        isAniboomUrl: (String) -> Boolean,
    ): EpisodeSource? {
        if (currentEpisode == null || allGroups.isEmpty()) return null
        val targetKey = episodeMatchKey(currentEpisode)
        val activeTranslation = (currentEpisode.translationName.ifBlank { activeGroup?.translationName.orEmpty() }).trim()

        var fallbackMatch: EpisodeSource? = null
        for (group in allGroups) {
            if (activeGroup != null && (group === activeGroup || group.id == activeGroup.id)) continue
            val match = group.episodes.firstOrNull { ep ->
                ep.id != currentEpisode.id &&
                    episodeMatchKey(ep) == targetKey &&
                    !ep.iframeUrl.isNullOrBlank() &&
                    isAniboomUrl(ep.iframeUrl)
            } ?: continue

            val candTranslation = (match.translationName.ifBlank { group.translationName }).trim()
            if (activeTranslation.isNotBlank() && candTranslation.equals(activeTranslation, ignoreCase = true)) {
                return match
            }
            if (fallbackMatch == null) {
                fallbackMatch = match
            }
        }
        return fallbackMatch
    }

    fun selectAniboomTimings(
        aniboom: AniboomSkipTimings?,
        actualDurationSec: Int,
    ): ResolvedSkipTimings {
        if (aniboom == null) return ResolvedSkipTimings.EMPTY
        val validOp = isValidFallbackOpening(
            startSec = aniboom.openingStartSec,
            endSec = aniboom.openingEndSec,
            actualDurationSec = actualDurationSec,
            donorDurationSec = aniboom.durationSec,
        )
        val validEd = isValidFallbackEnding(
            startSec = aniboom.endingStartSec,
            endSec = aniboom.endingEndSec,
            actualDurationSec = actualDurationSec,
            donorDurationSec = aniboom.durationSec,
        )
        return ResolvedSkipTimings(
            openingStartSec = if (validOp) aniboom.openingStartSec else null,
            openingEndSec = if (validOp) aniboom.openingEndSec else null,
            openingSource = if (validOp) SkipTimingSource.ANIBOOM else null,
            endingStartSec = if (validEd) aniboom.endingStartSec else null,
            endingEndSec = if (validEd) aniboom.endingEndSec else null,
            endingSource = if (validEd) SkipTimingSource.ANIBOOM else null,
        )
    }

    fun selectAniSkipTimings(
        segments: List<AniSkipSegment>,
        actualDurationSec: Int,
    ): ResolvedSkipTimings {
        if (segments.isEmpty()) return ResolvedSkipTimings.EMPTY

        fun pickBest(
            primaryType: String,
            mixedType: String,
            validator: (AniSkipSegment) -> Boolean,
        ): AniSkipSegment? {
            val matching = segments.filter { seg ->
                val t = seg.skipType.trim().lowercase()
                (t == primaryType || t == mixedType) && validator(seg)
            }
            if (matching.isEmpty()) return null
            return matching.minWithOrNull(
                compareBy<AniSkipSegment>(
                    // Prefer closest duration match when both actualDurationSec and segment.episodeLengthSec are known
                    { seg ->
                        if (actualDurationSec > 0 && seg.episodeLengthSec > 0) {
                            if (abs(seg.episodeLengthSec - actualDurationSec) <= CLOSE_DURATION_TOLERANCE_SEC) 0 else 2
                        } else {
                            1
                        }
                    },
                    // Prefer exact "op"/"ed" over "mixed-op"/"mixed-ed"
                    { seg -> if (seg.skipType.trim().lowercase() == primaryType) 0 else 1 },
                    // Tie-break by smallest duration difference
                    { seg ->
                        if (actualDurationSec > 0 && seg.episodeLengthSec > 0) {
                            abs(seg.episodeLengthSec - actualDurationSec)
                        } else {
                            Int.MAX_VALUE / 2
                        }
                    },
                ),
            )
        }

        val bestOp = pickBest("op", "mixed-op") { seg ->
            isValidFallbackOpening(
                startSec = seg.startSec,
                endSec = seg.endSec,
                actualDurationSec = actualDurationSec,
                donorDurationSec = seg.episodeLengthSec.takeIf { it > 0 },
            )
        }
        val bestEd = pickBest("ed", "mixed-ed") { seg ->
            isValidFallbackEnding(
                startSec = seg.startSec,
                endSec = seg.endSec,
                actualDurationSec = actualDurationSec,
                donorDurationSec = seg.episodeLengthSec.takeIf { it > 0 },
            )
        }

        return ResolvedSkipTimings(
            openingStartSec = bestOp?.startSec,
            openingEndSec = bestOp?.endSec,
            openingSource = if (bestOp != null) SkipTimingSource.ANISKIP else null,
            endingStartSec = bestEd?.startSec,
            endingEndSec = bestEd?.endSec,
            endingSource = if (bestEd != null) SkipTimingSource.ANISKIP else null,
        )
    }

    fun resolveEffectiveTimings(
        activeGroup: EpisodeGroup?,
        currentEpisode: EpisodeSource?,
        allGroups: List<EpisodeGroup>,
        streamDirect: ResolvedSkipTimings = ResolvedSkipTimings.EMPTY,
        remoteBundle: RemoteSkipTimingBundle? = null,
        actualDurationSec: Int = 0,
    ): ResolvedSkipTimings {
        val effectiveDurationSec = actualDurationSec.takeIf { it > 0 } ?: (currentEpisode?.durationSec ?: 0)
        var resolved = fromNative(currentEpisode, streamDirect)
        if (resolved.isComplete) return resolved

        val combinedGroups = if (remoteBundle != null && remoteBundle.extraGroups.isNotEmpty()) {
            val existingIds = allGroups.mapTo(HashSet()) { it.id }
            allGroups + remoteBundle.extraGroups.filter { it.id !in existingIds }
        } else {
            allGroups
        }

        resolved = resolved.mergeMissingFrom(
            findSiblingTimings(
                activeGroup = activeGroup,
                currentEpisode = currentEpisode,
                allGroups = combinedGroups,
                actualDurationSec = effectiveDurationSec,
            ),
        )
        if (resolved.isComplete) return resolved

        if (remoteBundle?.aniboom != null) {
            resolved = resolved.mergeMissingFrom(
                selectAniboomTimings(
                    aniboom = remoteBundle.aniboom,
                    actualDurationSec = effectiveDurationSec,
                ),
            )
            if (resolved.isComplete) return resolved
        }

        if (remoteBundle != null && remoteBundle.aniSkipSegments.isNotEmpty()) {
            resolved = resolved.mergeMissingFrom(
                selectAniSkipTimings(
                    segments = remoteBundle.aniSkipSegments,
                    actualDurationSec = effectiveDurationSec,
                ),
            )
        }

        return resolved
    }
}
