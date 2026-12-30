package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.WatchListType

sealed interface HeroSlide {
    val item: AnimeItem
    val key: String get() = item.compositeKey

    data class NewEpisode(
        override val item: AnimeItem,
        val watchState: AnimeWatchStateEntity,
        val nextEpisodeNumber: Int,
        val newEpisodesCount: Int,
    ) : HeroSlide

    data class Recommendation(
        override val item: AnimeItem,
    ) : HeroSlide
}

/**
 * Pure Hero Banner slide pool selection, filtering, and auto-rotation rules (#34).
 */
object HomeHeroLogic {

    const val MAX_SLIDES = 6
    const val AUTO_ROTATE_INTERVAL_MS = 9_000L
    const val HERO_HEIGHT_DP = 280

    fun buildHeroSlides(
        selectedProviderFilter: String?,
        continueWatching: List<AnimeWatchStateEntity>,
        allWatchStates: List<AnimeWatchStateEntity>,
        allLibrary: List<LibraryAnimeEntity>,
        sections: List<CatalogSection>,
        targetCount: Int = MAX_SLIDES,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
        personalRecommendations: List<AnimeItem> = emptyList(),
    ): List<HeroSlide> {
        val maxSlides = targetCount.coerceAtLeast(1)
        val libraryByKey = allLibrary.associateBy { it.compositeKey }
        val droppedCanonicals = allLibrary.asSequence()
            .filter { it.listType == WatchListType.DROPPED.name }
            .map {
                AnimeIdentityLogic.lookupCanonicalId(
                    providerId = it.providerId,
                    animeId = it.animeId,
                    canonicalByProviderKey = canonicalByProviderKey,
                    fallbackKey = it.compositeKey,
                )
            }
            .toSet()

        fun canonicalForItem(item: AnimeItem): String {
            val mapped = canonicalByProviderKey[AnimeIdentityLogic.providerKey(item.providerId, item.id)]
            val fromItem = AnimeIdentityLogic.canonicalIdFor(item)
            return if (mapped != null) {
                AnimeIdentityLogic.preferredCanonicalId(mapped, fromItem)
            } else {
                fromItem
            }
        }

        val sectionItemsByKey = linkedMapOf<String, AnimeItem>()
        val filteredSections = if (selectedProviderFilter == null) {
            sections
        } else {
            sections.filter { it.providerId == selectedProviderFilter }
        }
        for (section in filteredSections) {
            for (item in section.items) {
                sectionItemsByKey.putIfAbsent(item.compositeKey, item)
            }
        }

        val slides = mutableListOf<HeroSlide>()
        val seenKeys = mutableSetOf<String>()
        val seenCanonicals = mutableSetOf<String>()
        val seenNormalizedTitles = mutableSetOf<String>()

        // 1. Highest priority: New episodes for active watched titles (not dismissed, not dropped, not completed)
        val newEpisodeCandidates = continueWatching
            .asSequence()
            .filter { selectedProviderFilter == null || it.providerId == selectedProviderFilter }
            .filter { it.newEpisodesCount > 0 }
            .filter { !it.isDismissedFromContinueWatching && !it.isSeriesCompleted }
            .filter { ws ->
                val cid = AnimeIdentityLogic.lookupCanonicalId(
                    providerId = ws.providerId,
                    animeId = ws.animeId,
                    canonicalByProviderKey = canonicalByProviderKey,
                    fallbackKey = ws.compositeKey,
                )
                libraryByKey[ws.compositeKey]?.listType != WatchListType.DROPPED.name &&
                    cid !in droppedCanonicals
            }
            .sortedByDescending { it.updatedAtMs }

        for (entry in newEpisodeCandidates) {
            if (slides.size >= maxSlides) break
            val entryCanonical = AnimeIdentityLogic.lookupCanonicalId(
                providerId = entry.providerId,
                animeId = entry.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = entry.compositeKey,
            )
            if (entry.compositeKey in seenKeys || entryCanonical in seenCanonicals) continue
            seenKeys.add(entry.compositeKey)
            seenCanonicals.add(entryCanonical)

            val enrichedItem = sectionItemsByKey[entry.compositeKey] ?: AnimeItem(
                providerId = entry.providerId,
                id = entry.animeId,
                title = entry.title,
                posterUrl = entry.posterUrl,
                backdropUrl = entry.posterUrl,
            )
            seenCanonicals.add(canonicalForItem(enrichedItem))
            seenNormalizedTitles.add(normalizeHeroTitle(enrichedItem.title))
            enrichedItem.originalTitle?.let { seenNormalizedTitles.add(normalizeHeroTitle(it)) }

            val baseKnown = if (entry.knownEpisodesCount > 0) {
                entry.knownEpisodesCount
            } else {
                entry.lastEpisodeSort.toInt().coerceAtLeast(0)
            }
            val nextEpNum = (baseKnown + entry.newEpisodesCount).coerceAtLeast(1)

            slides.add(
                HeroSlide.NewEpisode(
                    item = enrichedItem,
                    watchState = entry,
                    nextEpisodeNumber = nextEpNum,
                    newEpisodesCount = entry.newEpisodesCount,
                ),
            )
        }

        if (slides.size >= maxSlides) {
            return slides
        }

        // Build exclusion sets for recommendations: exclude watched, dropped, and actively watching titles
        val excludedKeys = mutableSetOf<String>()
        val excludedCanonicals = mutableSetOf<String>()
        val excludedTitles = mutableSetOf<String>()

        for (entry in continueWatching) {
            excludedKeys.add(entry.compositeKey)
            excludedCanonicals.add(
                AnimeIdentityLogic.lookupCanonicalId(
                    providerId = entry.providerId,
                    animeId = entry.animeId,
                    canonicalByProviderKey = canonicalByProviderKey,
                    fallbackKey = entry.compositeKey,
                ),
            )
            excludedTitles.add(normalizeHeroTitle(entry.title))
        }
        for (ws in allWatchStates) {
            if (ws.isSeriesCompleted || ws.isCompleted || !ws.isDismissedFromContinueWatching) {
                excludedKeys.add(ws.compositeKey)
                excludedCanonicals.add(
                    AnimeIdentityLogic.lookupCanonicalId(
                        providerId = ws.providerId,
                        animeId = ws.animeId,
                        canonicalByProviderKey = canonicalByProviderKey,
                        fallbackKey = ws.compositeKey,
                    ),
                )
                excludedTitles.add(normalizeHeroTitle(ws.title))
            }
        }
        for (lib in allLibrary) {
            if (
                lib.listType == WatchListType.WATCHING.name ||
                lib.listType == WatchListType.COMPLETED.name ||
                lib.listType == WatchListType.DROPPED.name
            ) {
                excludedKeys.add(lib.compositeKey)
                excludedCanonicals.add(
                    AnimeIdentityLogic.lookupCanonicalId(
                        providerId = lib.providerId,
                        animeId = lib.animeId,
                        canonicalByProviderKey = canonicalByProviderKey,
                        fallbackKey = lib.compositeKey,
                    ),
                )
                excludedTitles.add(normalizeHeroTitle(lib.title))
            }
        }

        // 2a. Prioritize personalized recommendations (ADR-0012) before generic catalog shelves
        if (personalRecommendations.isNotEmpty() && selectedProviderFilter == null) {
            for (item in personalRecommendations) {
                if (slides.size >= maxSlides) break
                if (item.compositeKey in seenKeys || item.compositeKey in excludedKeys) continue
                val itemCanonical = canonicalForItem(item)
                if (itemCanonical in seenCanonicals || itemCanonical in excludedCanonicals) continue
                val normTitle = normalizeHeroTitle(item.title)
                val normOrig = item.originalTitle?.let(::normalizeHeroTitle)
                if (normTitle.isNotEmpty() && (normTitle in seenNormalizedTitles || normTitle in excludedTitles)) {
                    continue
                }
                if (!normOrig.isNullOrEmpty() && (normOrig in seenNormalizedTitles || normOrig in excludedTitles)) {
                    continue
                }
                seenKeys.add(item.compositeKey)
                seenCanonicals.add(itemCanonical)
                if (normTitle.isNotEmpty()) seenNormalizedTitles.add(normTitle)
                if (!normOrig.isNullOrEmpty()) seenNormalizedTitles.add(normOrig)
                slides.add(HeroSlide.Recommendation(item = item))
            }
        }

        // 2b. Fill remaining slots up to maxSlides with round-robin recommendations from filtered sections
        val maxItemsInAnySection = filteredSections.maxOfOrNull { it.items.size } ?: 0
        for (idx in 0 until maxItemsInAnySection) {
            if (slides.size >= maxSlides) break
            for (section in filteredSections) {
                if (slides.size >= maxSlides) break
                val item = section.items.getOrNull(idx) ?: continue
                if (item.compositeKey in seenKeys || item.compositeKey in excludedKeys) continue

                val itemCanonical = canonicalForItem(item)
                if (itemCanonical in seenCanonicals || itemCanonical in excludedCanonicals) continue

                val normTitle = normalizeHeroTitle(item.title)
                val normOrig = item.originalTitle?.let(::normalizeHeroTitle)
                if (normTitle.isNotEmpty() && (normTitle in seenNormalizedTitles || normTitle in excludedTitles)) {
                    continue
                }
                if (!normOrig.isNullOrEmpty() && (normOrig in seenNormalizedTitles || normOrig in excludedTitles)) {
                    continue
                }

                seenKeys.add(item.compositeKey)
                seenCanonicals.add(itemCanonical)
                if (normTitle.isNotEmpty()) seenNormalizedTitles.add(normTitle)
                if (!normOrig.isNullOrEmpty()) seenNormalizedTitles.add(normOrig)
                slides.add(HeroSlide.Recommendation(item = item))
            }
        }

        return slides
    }

    fun shouldAutoRotateHero(
        slideCount: Int,
        heroHasFocus: Boolean,
        isTopLayer: Boolean,
        isBannerVisible: Boolean,
        hasOpenDialog: Boolean = false,
    ): Boolean = slideCount > 1 && !heroHasFocus && isTopLayer && isBannerVisible && !hasOpenDialog

    fun nextSlideIndex(currentIndex: Int, slideCount: Int): Int {
        if (slideCount <= 1) return 0
        return (currentIndex + 1).mod(slideCount)
    }

    fun prevSlideIndex(currentIndex: Int, slideCount: Int): Int {
        if (slideCount <= 1) return 0
        return (currentIndex - 1).mod(slideCount)
    }

    internal fun normalizeHeroTitle(raw: String): String =
        raw.lowercase()
            .replace('ё', 'е')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
}
