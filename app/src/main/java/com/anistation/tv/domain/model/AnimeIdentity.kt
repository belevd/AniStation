package com.anistation.tv.domain.model

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.local.LibraryAnimeEntity

/**
 * Pure cross-provider anime identity resolution and state merge logic (ADR-0011).
 *
 * Canonical ID hierarchy (strongest -> weakest):
 * 1. `shiki:<shikimoriId>` — universal ID shared with Shikimori / MAL / Jikan / recommendations
 * 2. `libria:<anilibriaAlias>` — stable AniLibria release alias before shikimoriId is discovered
 * 3. `raw:<providerId>:<animeId>` — provider-local fallback until an external ID is discovered
 */
object AnimeIdentityLogic {

    private const val PREFIX_SHIKI = "shiki:"
    private const val PREFIX_LIBRIA = "libria:"
    private const val PREFIX_RAW = "raw:"
    private const val SHIKIMORI_PROVIDER_ID = "shikimori"

    private val NON_ALNUM_REGEX = Regex("[^\\p{L}\\p{N}]+")

    fun providerKey(providerId: String, animeId: String): String =
        "${providerId.trim()}:${animeId.trim()}"

    fun effectiveShikimoriId(
        providerId: String,
        animeId: String,
        shikimoriId: Int?,
    ): Int? {
        val explicit = shikimoriId?.takeIf { it > 0 }
        if (explicit != null) return explicit
        if (providerId.equals(SHIKIMORI_PROVIDER_ID, ignoreCase = true)) {
            return animeId.trim().toIntOrNull()?.takeIf { it > 0 }
        }
        return null
    }

    fun normalizeAlias(alias: String?): String? =
        alias?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    fun normalizeTitle(raw: String): String =
        raw.lowercase()
            .replace('ё', 'е')
            .replace(NON_ALNUM_REGEX, " ")
            .trim()

    fun canonicalId(
        providerId: String,
        animeId: String,
        shikimoriId: Int? = null,
        anilibriaAlias: String? = null,
    ): String {
        val shiki = effectiveShikimoriId(providerId, animeId, shikimoriId)
        if (shiki != null) return "$PREFIX_SHIKI$shiki"
        val alias = normalizeAlias(anilibriaAlias)
        if (alias != null) return "$PREFIX_LIBRIA$alias"
        return "$PREFIX_RAW${providerId.trim().lowercase()}:${animeId.trim()}"
    }

    fun canonicalIdFor(item: AnimeItem): String = canonicalId(
        providerId = item.providerId,
        animeId = item.id,
        shikimoriId = item.shikimoriId,
        anilibriaAlias = item.anilibriaAlias,
    )

    fun extractShikimoriIdFromCanonical(canonicalId: String): Int? =
        if (canonicalId.startsWith(PREFIX_SHIKI)) {
            canonicalId.removePrefix(PREFIX_SHIKI).toIntOrNull()?.takeIf { it > 0 }
        } else {
            null
        }

    fun canonicalRank(canonicalId: String): Int = when {
        canonicalId.startsWith(PREFIX_SHIKI) -> 3
        canonicalId.startsWith(PREFIX_LIBRIA) -> 2
        canonicalId.startsWith(PREFIX_RAW) -> 1
        else -> 0
    }

    fun isStrongCanonicalId(canonicalId: String): Boolean = canonicalRank(canonicalId) >= 2

    fun preferredCanonicalId(first: String, second: String): String {
        val rankFirst = canonicalRank(first)
        val rankSecond = canonicalRank(second)
        return when {
            rankFirst > rankSecond -> first
            rankSecond > rankFirst -> second
            else -> if (first <= second) first else second
        }
    }

    fun lookupCanonicalId(
        providerId: String,
        animeId: String,
        canonicalByProviderKey: Map<String, String>,
        fallbackKey: String = providerKey(providerId, animeId),
    ): String = canonicalByProviderKey[providerKey(providerId, animeId)]
        ?: effectiveShikimoriId(providerId, animeId, null)?.let { "$PREFIX_SHIKI$it" }
        ?: fallbackKey

    /**
     * Merges multiple watch states belonging to the same canonical anime (across providers)
     * into a single coherent record, keeping the most recently watched source as active.
     */
    fun mergeWatchStatesForTitle(
        entries: List<AnimeWatchStateEntity>,
    ): AnimeWatchStateEntity? {
        if (entries.isEmpty()) return null
        if (entries.size == 1) return entries.first()

        val sorted = entries.sortedWith(
            compareByDescending<AnimeWatchStateEntity> { it.updatedAtMs }
                .thenByDescending { it.lastEpisodeSort },
        )
        val winner = sorted.first()
        val maxKnown = entries.maxOf { it.knownEpisodesCount }
        val maxNew = if (winner.isSeriesCompleted) 0 else entries.maxOf { it.newEpisodesCount }
        return winner.copy(
            knownEpisodesCount = maxKnown,
            newEpisodesCount = maxNew,
        )
    }

    /**
     * Deduplicates watch states of a profile by canonical anime ID while preserving recency order.
     */
    fun deduplicateWatchStates(
        states: List<AnimeWatchStateEntity>,
        canonicalByProviderKey: Map<String, String>,
        limit: Int? = null,
    ): List<AnimeWatchStateEntity> {
        if (states.size <= 1) return if (limit != null) states.take(limit) else states

        val grouped = linkedMapOf<String, MutableList<AnimeWatchStateEntity>>()
        for (state in states) {
            val groupKey = lookupCanonicalId(
                providerId = state.providerId,
                animeId = state.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = state.compositeKey,
            )
            grouped.getOrPut(groupKey) { mutableListOf() }.add(state)
        }

        val merged = grouped.values.mapNotNull { mergeWatchStatesForTitle(it) }
            .sortedByDescending { it.updatedAtMs }
        return if (limit != null) merged.take(limit) else merged
    }

    /**
     * Merges multiple library rows belonging to the same canonical anime into one record.
     */
    fun mergeLibraryEntriesForTitle(
        entries: List<LibraryAnimeEntity>,
    ): LibraryAnimeEntity? {
        if (entries.isEmpty()) return null
        if (entries.size == 1) return entries.first()

        val sorted = entries.sortedByDescending { it.updatedAtMs }
        val winner = sorted.first()
        val bestYear = winner.year ?: sorted.firstNotNullOfOrNull { it.year }
        val bestRating = winner.rating?.takeIf { it > 0.0 }
            ?: sorted.firstNotNullOfOrNull { it.rating?.takeIf { r -> r > 0.0 } }
        return winner.copy(
            year = bestYear,
            rating = bestRating,
        )
    }

    /**
     * Deduplicates library entries of a profile by canonical anime ID while preserving recency order.
     */
    fun deduplicateLibraryEntries(
        entries: List<LibraryAnimeEntity>,
        canonicalByProviderKey: Map<String, String>,
    ): List<LibraryAnimeEntity> {
        if (entries.size <= 1) return entries

        val grouped = linkedMapOf<String, MutableList<LibraryAnimeEntity>>()
        for (entry in entries) {
            val groupKey = lookupCanonicalId(
                providerId = entry.providerId,
                animeId = entry.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = entry.compositeKey,
            )
            grouped.getOrPut(groupKey) { mutableListOf() }.add(entry)
        }

        return grouped.values.mapNotNull { mergeLibraryEntriesForTitle(it) }
            .sortedByDescending { it.updatedAtMs }
    }

    /**
     * Merges per-episode progress rows across all linked providers of the same anime.
     * An episode watched on any linked provider stays watched everywhere; position comes from
     * the most recently updated record.
     */
    fun mergeEpisodeProgress(
        entries: List<EpisodeProgressEntity>,
    ): List<EpisodeProgressEntity> {
        if (entries.size <= 1) return entries

        val grouped = linkedMapOf<String, MutableList<EpisodeProgressEntity>>()
        for (ep in entries) {
            val key = if (ep.episodeSort > 0.0) {
                "sort:${ep.episodeSort}"
            } else {
                "num:${ep.episodeNumber.trim()}"
            }
            grouped.getOrPut(key) { mutableListOf() }.add(ep)
        }

        return grouped.values.map { group ->
            if (group.size == 1) {
                group.first()
            } else {
                val freshest = group.maxByOrNull { it.updatedAtMs }!!
                val anyWatched = group.any { it.isWatched }
                freshest.copy(isWatched = anyWatched)
            }
        }.sortedBy { it.episodeSort }
    }
}
