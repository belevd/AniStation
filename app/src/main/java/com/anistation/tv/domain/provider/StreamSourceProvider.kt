package com.anistation.tv.domain.provider

import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution

/**
 * Modular contract for stream-only HD video sources (ADR-0011 Stage 2).
 *
 * Unlike [AnimeProvider], a [StreamSourceProvider] does not maintain a full catalog/home/schedule UI:
 * it resolves extra HD episode groups for a title already opened from the unified catalog and
 * extracts direct streams on playback.
 */
interface StreamSourceProvider {
    val id: String
    val displayName: String
    val shortBadge: String
    val description: String
    val accentColorHex: Long
    val maxQualityBadge: String

    suspend fun fetchEpisodeGroups(
        item: AnimeItem,
        otherTitles: List<String> = emptyList(),
    ): List<EpisodeGroup>

    suspend fun resolveStream(episode: EpisodeSource): StreamResolution
}

/**
 * Registry of optional stream-only HD sources (e.g., AnimeGO/Aniboom, SameBand/StudioBand).
 */
class StreamSourceRegistry(
    val allSources: List<StreamSourceProvider>,
) {
    private val byId: Map<String, StreamSourceProvider> = allSources.associateBy { it.id }

    fun get(id: String): StreamSourceProvider? = byId[id]

    fun activeSources(enabledIds: Set<String>): List<StreamSourceProvider> =
        allSources.filter { it.id in enabledIds }

    val defaultEnabledIds: Set<String>
        get() = allSources.mapTo(linkedSetOf()) { it.id }
}
