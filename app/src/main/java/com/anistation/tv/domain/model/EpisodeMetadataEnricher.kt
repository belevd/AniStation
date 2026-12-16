package com.anistation.tv.domain.model

import com.anistation.tv.data.remote.JikanAnimeMetadata
import com.anistation.tv.data.remote.JikanEpisodeMeta

enum class EpisodeTag {
    NONE,
    FILLER,
    RECAP,
    FILLER_AND_RECAP,
    ;

    val isFiller: Boolean get() = this == FILLER || this == FILLER_AND_RECAP
    val isRecap: Boolean get() = this == RECAP || this == FILLER_AND_RECAP
    val shouldSkipWhenSkipFillersEnabled: Boolean get() = this != NONE
}

/**
 * Pure episode enrichment & filler/recap resolution shared across DetailsScreen,
 * AnimePlayerScreen, and AnimeRepository (#43, #45).
 */
object EpisodeMetadataEnricher {

    fun integerEpisodeNumber(numberSort: Double): Int? {
        if (!numberSort.isFinite() ||
            numberSort <= 0.0 ||
            numberSort > Int.MAX_VALUE ||
            numberSort % 1.0 != 0.0
        ) {
            return null
        }
        return numberSort.toInt()
    }

    private fun episodeMatchKey(ep: EpisodeSource): String {
        val intNum = integerEpisodeNumber(ep.numberSort)
        return if (intNum != null) {
            "num:$intNum"
        } else {
            "lbl:${ep.numberLabel.trim().lowercase()}"
        }
    }

    /**
     * Propagates non-blank provider episode titles (for instance AniLibria's Russian `name`
     * field) across all dubbing/player groups of the same title when episode numbers match (#43).
     * Never overwrites a group's own existing non-blank episode title.
     */
    fun propagateProviderEpisodeTitles(groups: List<EpisodeGroup>): List<EpisodeGroup> {
        if (groups.size <= 1) return groups
        val titlesByKey = linkedMapOf<String, String>()
        for (group in groups) {
            for (ep in group.episodes) {
                val epTitle = ep.title?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val key = episodeMatchKey(ep)
                titlesByKey.putIfAbsent(key, epTitle)
            }
        }
        if (titlesByKey.isEmpty()) return groups

        return groups.map { group ->
            var changed = false
            val updatedEpisodes = group.episodes.map { ep ->
                if (!ep.title.isNullOrBlank()) {
                    ep
                } else {
                    val sharedTitle = titlesByKey[episodeMatchKey(ep)]
                    if (sharedTitle != null) {
                        changed = true
                        ep.copy(title = sharedTitle)
                    } else {
                        ep
                    }
                }
            }
            if (changed) group.copy(episodes = updatedEpisodes) else group
        }
    }

    /**
     * Merges Jikan episode titles (Priority 2 fallback when provider title is absent)
     * and online filler/recap flags (with [FillerGuide] fallback when Jikan data is missing).
     */
    fun applyJikanMetadataToEpisodes(
        episodes: List<EpisodeSource>,
        metadata: JikanAnimeMetadata?,
        animeTitle: String,
        otherTitles: List<String>,
    ): List<EpisodeSource> {
        if (episodes.isEmpty()) return episodes
        val byNum: Map<Int, JikanEpisodeMeta> = metadata?.episodesByNumber.orEmpty()

        return episodes.map { ep ->
            val intNum = integerEpisodeNumber(ep.numberSort)
            val jikanEp = if (intNum != null) byNum[intNum] else null

            val resolvedTitle = ep.title?.trim()?.takeIf { it.isNotBlank() }
                ?: jikanEp?.title?.trim()?.takeIf { it.isNotBlank() }

            val resolvedFiller: Boolean
            val resolvedRecap: Boolean
            if (jikanEp != null) {
                resolvedFiller = jikanEp.isFiller
                resolvedRecap = jikanEp.isRecap
            } else {
                resolvedFiller = ep.isFiller || FillerGuide.isFiller(animeTitle, otherTitles, ep.numberSort)
                resolvedRecap = ep.isRecap
            }

            if (resolvedTitle == ep.title && resolvedFiller == ep.isFiller && resolvedRecap == ep.isRecap) {
                ep
            } else {
                ep.copy(
                    title = resolvedTitle,
                    isFiller = resolvedFiller,
                    isRecap = resolvedRecap,
                )
            }
        }
    }

    fun applyJikanMetadataToGroups(
        groups: List<EpisodeGroup>,
        metadata: JikanAnimeMetadata?,
        animeTitle: String,
        otherTitles: List<String>,
    ): List<EpisodeGroup> {
        if (groups.isEmpty()) return groups
        return groups.map { group ->
            val updated = applyJikanMetadataToEpisodes(
                episodes = group.episodes,
                metadata = metadata,
                animeTitle = animeTitle,
                otherTitles = otherTitles,
            )
            if (updated === group.episodes) group else group.copy(episodes = updated)
        }
    }

    fun resolveEpisodeTag(
        episode: EpisodeSource,
        animeTitle: String,
        otherTitles: List<String>,
        metadata: JikanAnimeMetadata? = null,
    ): EpisodeTag {
        val intNum = integerEpisodeNumber(episode.numberSort)
        val jikanEp = if (intNum != null) metadata?.episodesByNumber?.get(intNum) else null

        val isFiller: Boolean
        val isRecap: Boolean
        if (jikanEp != null) {
            isFiller = jikanEp.isFiller
            isRecap = jikanEp.isRecap
        } else {
            isFiller = episode.isFiller || FillerGuide.isFiller(animeTitle, otherTitles, episode.numberSort)
            isRecap = episode.isRecap
        }

        return when {
            isFiller && isRecap -> EpisodeTag.FILLER_AND_RECAP
            isFiller -> EpisodeTag.FILLER
            isRecap -> EpisodeTag.RECAP
            else -> EpisodeTag.NONE
        }
    }

    fun formatBadgeLabel(tag: EpisodeTag): String? = when (tag) {
        EpisodeTag.FILLER, EpisodeTag.FILLER_AND_RECAP -> "Филлер"
        EpisodeTag.RECAP -> "Рекап"
        EpisodeTag.NONE -> null
    }

    fun formatNextEpisodeWarningSuffix(tag: EpisodeTag): String = when (tag) {
        EpisodeTag.FILLER, EpisodeTag.FILLER_AND_RECAP -> " · Филлер"
        EpisodeTag.RECAP -> " · Рекап"
        EpisodeTag.NONE -> ""
    }
}
