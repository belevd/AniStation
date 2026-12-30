package com.anistation.tv.domain.model

import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.player.DubbingPickerLogic

/**
 * Pure domain logic for the seamless unified catalog & multi-source stream aggregation (ADR-0011 Stage 2).
 *
 * Provider priority for catalog presentation (stable path):
 * 1. YummyAnime (fastest & most reliable in RU without DoH, carries shikimoriId + anilibriaAlias)
 * 2. AniLibria (direct HLS ongoings & weekly schedule)
 * 3. Shikimori (rich metadata, related/similar graphs, fallback)
 */
object UnifiedCatalogLogic {

    const val UNIFIED_PROVIDER_ID = "unified"

    /**
     * Lower rank = higher priority when merging duplicate cards in Home / Search / Schedule.
     */
    fun catalogPresentationRank(providerId: String): Int = when (providerId) {
        YummyAnimeProvider.ID -> 0
        AniLibriaProvider.ID -> 1
        ShikimoriProvider.ID -> 2
        else -> 3
    }

    /**
     * Provider fallback order for paginated Catalog browsing (YummyAnime primary -> Shikimori -> AniLibria).
     */
    fun catalogBrowseOrder(providers: List<AnimeProvider>): List<AnimeProvider> =
        providers.sortedBy { provider ->
            when (provider.id) {
                YummyAnimeProvider.ID -> 0
                ShikimoriProvider.ID -> 1
                AniLibriaProvider.ID -> 2
                else -> 3
            }
        }

    /**
     * Computes a deduplication key for an [AnimeItem] across providers, using:
     * 1. Stored canonicalId (if strong: `shiki:` or `libria:`)
     * 2. Item's own `shikimoriId` or `anilibriaAlias`
     * 3. Normalized title (to collapse duplicates when one provider lacks external IDs)
     */
    fun dedupKeyFor(
        item: AnimeItem,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): String {
        val stored = canonicalByProviderKey[AnimeIdentityLogic.providerKey(item.providerId, item.id)]
        val fromItem = AnimeIdentityLogic.canonicalIdFor(item)
        val bestCanonical = if (stored != null) {
            AnimeIdentityLogic.preferredCanonicalId(stored, fromItem)
        } else {
            fromItem
        }
        if (AnimeIdentityLogic.isStrongCanonicalId(bestCanonical)) {
            return bestCanonical
        }
        val normTitle = AnimeIdentityLogic.normalizeTitle(item.title)
        if (normTitle.length >= 3) {
            return "title:$normTitle"
        }
        return bestCanonical
    }

    /**
     * Merges two [AnimeItem]s representing the same title from different providers,
     * keeping the higher-priority provider as primary navigation target and enriching missing fields.
     */
    fun mergeAnimeItems(first: AnimeItem, second: AnimeItem): AnimeItem {
        val (primary, secondary) = if (
            catalogPresentationRank(first.providerId) <= catalogPresentationRank(second.providerId)
        ) {
            first to second
        } else {
            second to first
        }
        return primary.copy(
            originalTitle = primary.originalTitle?.takeIf { it.isNotBlank() } ?: secondary.originalTitle,
            posterUrl = primary.posterUrl.ifBlank { secondary.posterUrl },
            backdropUrl = primary.backdropUrl?.takeIf { it.isNotBlank() } ?: secondary.backdropUrl,
            year = primary.year ?: secondary.year,
            rating = primary.rating?.takeIf { it > 0.0 } ?: secondary.rating,
            episodesAired = maxOfNullable(primary.episodesAired, secondary.episodesAired),
            episodesTotal = primary.episodesTotal ?: secondary.episodesTotal,
            status = primary.status?.takeIf { it.isNotBlank() } ?: secondary.status,
            type = primary.type?.takeIf { it.isNotBlank() } ?: secondary.type,
            genres = primary.genres.ifEmpty { secondary.genres },
            description = primary.description.ifBlank { secondary.description },
            shikimoriId = AnimeIdentityLogic.effectiveShikimoriId(primary.providerId, primary.id, primary.shikimoriId)
                ?: AnimeIdentityLogic.effectiveShikimoriId(secondary.providerId, secondary.id, secondary.shikimoriId),
            anilibriaAlias = AnimeIdentityLogic.normalizeAlias(primary.anilibriaAlias)
                ?: AnimeIdentityLogic.normalizeAlias(secondary.anilibriaAlias),
            kinopoiskId = primary.kinopoiskId?.takeIf { it > 0 }
                ?: secondary.kinopoiskId?.takeIf { it > 0 },
        )
    }

    /**
     * Deduplicates a list of [AnimeItem]s across providers, preserving order of first appearance
     * while enriching merged entries with metadata from all matching providers.
     */
    fun deduplicateAnimeItems(
        items: List<AnimeItem>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): List<AnimeItem> {
        if (items.size <= 1) return items

        val mergedList = mutableListOf<AnimeItem>()
        val indexByCompositeKey = mutableMapOf<String, Int>()
        val indexByStrongKey = mutableMapOf<String, Int>()
        val indexByTitleKey = mutableMapOf<String, Int>()

        for (item in items) {
            val compositeKey = item.compositeKey
            val strongKey = strongCanonicalOrNull(item, canonicalByProviderKey)
            val titleKey = AnimeIdentityLogic.normalizeTitle(item.title).takeIf { it.length >= 3 }
            val origTitleKey = item.originalTitle?.let(AnimeIdentityLogic::normalizeTitle)?.takeIf { it.length >= 3 }

            val existingIdx = indexByCompositeKey[compositeKey]
                ?: (strongKey?.let { indexByStrongKey[it] })
                ?: (titleKey?.let { indexByTitleKey[it] })
                ?: (origTitleKey?.let { indexByTitleKey[it] })

            if (existingIdx != null) {
                val merged = mergeAnimeItems(mergedList[existingIdx], item)
                mergedList[existingIdx] = merged
                indexByCompositeKey[compositeKey] = existingIdx
                indexByCompositeKey[merged.compositeKey] = existingIdx
                strongCanonicalOrNull(merged, canonicalByProviderKey)?.let { indexByStrongKey[it] = existingIdx }
                AnimeIdentityLogic.normalizeTitle(merged.title).takeIf { it.length >= 3 }?.let {
                    indexByTitleKey[it] = existingIdx
                }
                merged.originalTitle?.let(AnimeIdentityLogic::normalizeTitle)?.takeIf { it.length >= 3 }?.let {
                    indexByTitleKey[it] = existingIdx
                }
            } else {
                val newIdx = mergedList.size
                mergedList.add(item)
                indexByCompositeKey[compositeKey] = newIdx
                if (strongKey != null) indexByStrongKey[strongKey] = newIdx
                if (titleKey != null) indexByTitleKey[titleKey] = newIdx
                if (origTitleKey != null) indexByTitleKey[origTitleKey] = newIdx
            }
        }
        return mergedList
    }

    private enum class HomeBucket(
        val id: String,
        val title: String,
        val subtitle: String,
    ) {
        POPULAR("unified_popular", "Популярное сейчас", "Лучшие и самые просматриваемые тайтлы"),
        ONGOING("unified_ongoing", "Сейчас выходят", "Свежие серии и актуальные онгоинги"),
        TOP("unified_top", "Высокий рейтинг", "Лучшее по оценкам зрителей"),
    }

    private fun classifyHomeSection(section: CatalogSection): HomeBucket? {
        val id = section.id.lowercase()
        val title = section.title.lowercase()
        return when {
            "ongoing" in id || "latest" in id || "выходят" in title || "онгоинг" in title || "свежие" in title ->
                HomeBucket.ONGOING
            "top" in id || "рейтинг" in title ->
                HomeBucket.TOP
            "popular" in id || "популярн" in title ->
                HomeBucket.POPULAR
            else -> null
        }
    }

    /**
     * Merges provider-specific home shelves ("Популярное на YummyAnime", "Популярное на AniLibria",
     * "Популярное на Shikimori", etc.) into clean, deduplicated unified shelves.
     *
     * Items are interleaved by provider priority (YummyAnime -> AniLibria -> Shikimori) so the
     * unified shelf stays rich and diverse without repeating the same anime across sources.
     */
    fun buildUnifiedHomeSections(
        rawSections: List<CatalogSection>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): List<CatalogSection> {
        if (rawSections.isEmpty()) return emptyList()

        val sortedSections = rawSections.sortedBy { catalogPresentationRank(it.providerId) }
        val bucketSections = linkedMapOf<HomeBucket, MutableList<CatalogSection>>()
        val extraSections = mutableListOf<CatalogSection>()

        for (section in sortedSections) {
            val bucket = classifyHomeSection(section)
            if (bucket != null) {
                bucketSections.getOrPut(bucket) { mutableListOf() }.add(section)
            } else {
                extraSections.add(section)
            }
        }

        val result = mutableListOf<CatalogSection>()
        for (bucket in HomeBucket.entries) {
            val group = bucketSections[bucket].orEmpty()
            if (group.isEmpty()) continue
            val interleaved = interleaveSectionItems(group)
            val deduped = deduplicateAnimeItems(interleaved, canonicalByProviderKey)
            if (deduped.isNotEmpty()) {
                result.add(
                    CatalogSection(
                        id = bucket.id,
                        title = bucket.title,
                        subtitle = bucket.subtitle,
                        providerId = UNIFIED_PROVIDER_ID,
                        items = deduped,
                    ),
                )
            }
        }

        for (extra in extraSections) {
            val deduped = deduplicateAnimeItems(extra.items, canonicalByProviderKey)
            if (deduped.isNotEmpty()) {
                result.add(extra.copy(items = deduped))
            }
        }

        return result
    }

    /**
     * Deduplicates merged weekly schedule entries for a single day while preserving
     * `nextEpisodeNumber` and `nextReleaseEpochSec` from whichever provider supplies them.
     */
    fun deduplicateScheduleEntries(
        entries: List<ScheduleEntry>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): List<ScheduleEntry> {
        if (entries.size <= 1) return entries

        val sorted = entries.sortedBy { catalogPresentationRank(it.item.providerId) }
        val merged = mutableListOf<ScheduleEntry>()
        val indexByCompositeKey = mutableMapOf<String, Int>()
        val indexByStrongKey = mutableMapOf<String, Int>()
        val indexByTitleKey = mutableMapOf<String, Int>()

        for (entry in sorted) {
            val compositeKey = entry.item.compositeKey
            val strongKey = strongCanonicalOrNull(entry.item, canonicalByProviderKey)
            val titleKey = AnimeIdentityLogic.normalizeTitle(entry.item.title).takeIf { it.length >= 3 }
            val origKey = entry.item.originalTitle?.let(AnimeIdentityLogic::normalizeTitle)?.takeIf { it.length >= 3 }

            val existingIdx = indexByCompositeKey[compositeKey]
                ?: (strongKey?.let { indexByStrongKey[it] })
                ?: (titleKey?.let { indexByTitleKey[it] })
                ?: (origKey?.let { indexByTitleKey[it] })

            if (existingIdx != null) {
                val prev = merged[existingIdx]
                val combinedItem = mergeAnimeItems(prev.item, entry.item)
                merged[existingIdx] = prev.copy(
                    item = combinedItem,
                    nextEpisodeNumber = prev.nextEpisodeNumber ?: entry.nextEpisodeNumber,
                    nextReleaseEpochSec = prev.nextReleaseEpochSec ?: entry.nextReleaseEpochSec,
                )
                indexByCompositeKey[compositeKey] = existingIdx
                indexByCompositeKey[combinedItem.compositeKey] = existingIdx
                strongCanonicalOrNull(combinedItem, canonicalByProviderKey)?.let { indexByStrongKey[it] = existingIdx }
            } else {
                val idx = merged.size
                merged.add(entry)
                indexByCompositeKey[compositeKey] = idx
                if (strongKey != null) indexByStrongKey[strongKey] = idx
                if (titleKey != null) indexByTitleKey[titleKey] = idx
                if (origKey != null) indexByTitleKey[origKey] = idx
            }
        }
        return merged
    }

    /**
     * Stamps [providerId] onto an [EpisodeGroup] and all its [EpisodeSource]s if not already set,
     * ensuring the player routes `resolveStream()` to the exact source that owns that dubbing.
     */
    fun tagEpisodeGroupsWithSource(
        groups: List<EpisodeGroup>,
        providerId: String,
    ): List<EpisodeGroup> = groups.map { group ->
        val effectiveProvider = group.sourceProviderId ?: providerId
        group.copy(
            sourceProviderId = effectiveProvider,
            episodes = group.episodes.map { ep ->
                if (ep.sourceProviderId == null) ep.copy(sourceProviderId = effectiveProvider) else ep
            },
        )
    }

    /**
     * Merges primary and extra-provider episode groups cleanly without duplicates,
     * deduplicating by canonical `(playerKey, studioBucketKey)` and keeping the fuller/direct HLS
     * version whenever two providers supply the same player & dubbing (e.g., `AniLibria HLS` vs
     * `Прямой HLS`, or `Плеер CVH` vs `CVH`).
     */
    fun mergeEpisodeGroups(
        primaryGroups: List<EpisodeGroup>,
        extraGroups: List<EpisodeGroup>,
    ): List<EpisodeGroup> {
        if (extraGroups.isEmpty()) return primaryGroups
        val bySignature = linkedMapOf<String, EpisodeGroup>()
        val seenIds = mutableSetOf<String>()

        fun addOrUpgradeGroup(group: EpisodeGroup) {
            if (group.episodes.isEmpty()) return
            if (group.id in seenIds) return
            seenIds.add(group.id)
            val sig = groupSignature(group)
            val existing = bySignature[sig]
            if (existing == null) {
                bySignature[sig] = group
            } else {
                val newDirect = group.episodes.any { it.directStreams.isNotEmpty() }
                val oldDirect = existing.episodes.any { it.directStreams.isNotEmpty() }
                val shouldReplace = when {
                    group.episodes.size > existing.episodes.size -> true
                    group.episodes.size < existing.episodes.size -> false
                    newDirect && !oldDirect -> true
                    else -> false
                }
                if (shouldReplace) {
                    bySignature[sig] = group
                }
            }
        }

        // Prioritize direct HLS AniLibria groups when present alongside primary groups
        val directExtra = extraGroups.filter { it.sourceProviderId == AniLibriaProvider.ID }
        val otherExtra = extraGroups.filter { it.sourceProviderId != AniLibriaProvider.ID }

        for (g in primaryGroups) addOrUpgradeGroup(g)
        for (g in directExtra) addOrUpgradeGroup(g)
        for (g in otherExtra) addOrUpgradeGroup(g)

        return YummyAnimeProvider.sortEpisodeGroupsForQuality(
            groups = bySignature.values.toList(),
            preferredQuality = 2160,
        )
    }

    private fun groupSignature(group: EpisodeGroup): String {
        val playerKey = DubbingPickerLogic.canonicalPlayerKey(group.playerName)
        val bucketKey = DubbingPickerLogic.bucketKeyFor(group.translationName)
        return "$playerKey|$bucketKey"
    }

    private fun strongCanonicalOrNull(
        item: AnimeItem,
        canonicalByProviderKey: Map<String, String>,
    ): String? {
        val stored = canonicalByProviderKey[AnimeIdentityLogic.providerKey(item.providerId, item.id)]
        val fromItem = AnimeIdentityLogic.canonicalIdFor(item)
        val best = if (stored != null) {
            AnimeIdentityLogic.preferredCanonicalId(stored, fromItem)
        } else {
            fromItem
        }
        return best.takeIf { AnimeIdentityLogic.isStrongCanonicalId(it) }
    }

    private fun interleaveSectionItems(sections: List<CatalogSection>): List<AnimeItem> {
        if (sections.size == 1) return sections.first().items
        val maxLen = sections.maxOf { it.items.size }
        val out = ArrayList<AnimeItem>(sections.sumOf { it.items.size })
        for (i in 0 until maxLen) {
            for (section in sections) {
                section.items.getOrNull(i)?.let(out::add)
            }
        }
        return out
    }

    private fun maxOfNullable(a: Int?, b: Int?): Int? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }
}
