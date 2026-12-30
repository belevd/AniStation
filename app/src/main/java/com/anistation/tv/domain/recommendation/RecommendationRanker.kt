package com.anistation.tv.domain.recommendation

import com.anistation.tv.data.local.AnimeIdentityLinkEntity
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.local.RecommendationFeedbackEntity
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.UnifiedCatalogLogic
import com.anistation.tv.domain.model.WatchListType
import java.util.Calendar
import kotlin.math.max

/**
 * Pure, unit-tested hybrid recommendation profile builder and ranker (ADR-0012).
 *
 * Combines:
 * - Collaborative Filtering score (weight 0.45 when available)
 * - Live content/similar signals from YummyAnime + Shikimori (weight 0.35, renormalized to 0.64 without CF)
 * - Quality & freshness score (weight 0.20, renormalized to 0.36 without CF)
 */
object RecommendationRanker {

    const val ACTION_DISMISSED = "DISMISSED"

    const val WEIGHT_FAVORITE = 5.0f
    const val WEIGHT_COMPLETED = 3.0f
    const val WEIGHT_WATCHING = 2.0f
    const val WEIGHT_PLANNED = 1.0f
    const val WEIGHT_STARTED = 0.5f
    const val WEIGHT_ON_HOLD = 0.0f
    const val WEIGHT_DROPPED = -3.0f
    const val WEIGHT_DISMISSED = -5.0f

    const val MAX_SEEDS = 8
    const val DEFAULT_LIMIT = 20
    const val MAX_PER_FRANCHISE = 1

    private val SEQUEL_MARKER_REGEX = Regex(
        """(?i)(?:\b(?:season|сезон|part|часть|cour)\s*(?:[2-9]|\d{2,})\b|\b(?:[2-9]|\d{2,})\s*(?:сезон|часть|nd|rd|th)\b|\b(?:ii|iii|iv|v)\s*$|:\s*(?:финал|final|второй|третий|четвёртый|четвертый))""",
    )

    private val FRANCHISE_SUFFIX_REGEX = Regex(
        """(?i)(?:\s*[:\-–—]\s*(?:season|сезон|part|часть|финал|final|ova|ona|фильм|movie|special|спешл).*$|\s+(?:season|сезон|part|часть)\s*\d+.*$|\s+\d+\s*(?:сезон|часть).*$|\s+(?:ii|iii|iv|v)\s*$)""",
    )

    /**
     * Builds an isolated taste profile for a single local user profile from deduplicated
     * watch states, library entries, explicit feedback, and known cross-provider links.
     */
    fun buildTasteProfile(
        watchStates: List<AnimeWatchStateEntity>,
        libraryEntries: List<LibraryAnimeEntity>,
        feedbackEntries: List<RecommendationFeedbackEntity>,
        identityLinks: List<AnimeIdentityLinkEntity> = emptyList(),
        maxSeeds: Int = MAX_SEEDS,
    ): UserTasteProfile {
        val canonicalByProviderKey = identityLinks.associate {
            AnimeIdentityLogic.providerKey(it.providerId, it.animeId) to it.canonicalId
        }
        val shikiByCanonical = mutableMapOf<String, Int>()
        val aliasByCanonical = mutableMapOf<String, String>()
        for (link in identityLinks) {
            link.shikimoriId?.takeIf { it > 0 }?.let { shikiByCanonical.putIfAbsent(link.canonicalId, it) }
            link.anilibriaAlias?.takeIf { it.isNotBlank() }?.let { aliasByCanonical.putIfAbsent(link.canonicalId, it) }
        }

        val excludedCanonicals = mutableSetOf<String>()
        val excludedNormalizedTitles = mutableSetOf<String>()
        val knownFranchises = mutableSetOf<String>()

        data class SeedAccumulator(
            val canonicalId: String,
            var providerId: String,
            var animeId: String,
            var title: String,
            var shikimoriId: Int?,
            var anilibriaAlias: String?,
            var weight: Float,
            var updatedAtMs: Long,
        )

        val accumulators = linkedMapOf<String, SeedAccumulator>()

        fun registerSignal(
            canonicalId: String,
            providerId: String,
            animeId: String,
            title: String,
            weight: Float,
            updatedAtMs: Long,
            excludeFromRecommendations: Boolean = true,
        ) {
            if (excludeFromRecommendations) {
                excludedCanonicals.add(canonicalId)
                val norm = AnimeIdentityLogic.normalizeTitle(title)
                if (norm.length >= 3) excludedNormalizedTitles.add(norm)
            }
            if (weight > 0f) {
                extractBaseFranchise(title)?.let(knownFranchises::add)
            }
            val shiki = shikiByCanonical[canonicalId]
                ?: AnimeIdentityLogic.extractShikimoriIdFromCanonical(canonicalId)
                ?: AnimeIdentityLogic.effectiveShikimoriId(providerId, animeId, null)
            val alias = aliasByCanonical[canonicalId]

            val existing = accumulators[canonicalId]
            if (existing == null) {
                accumulators[canonicalId] = SeedAccumulator(
                    canonicalId = canonicalId,
                    providerId = providerId,
                    animeId = animeId,
                    title = title,
                    shikimoriId = shiki,
                    anilibriaAlias = alias,
                    weight = weight,
                    updatedAtMs = updatedAtMs,
                )
            } else {
                // Strongest explicit negative signal (DISMISSED / DROPPED) overrides older positive watch state
                existing.weight = when {
                    weight <= WEIGHT_DROPPED -> minOf(existing.weight, weight)
                    existing.weight <= WEIGHT_DROPPED -> existing.weight
                    else -> max(existing.weight, weight)
                }
                if (updatedAtMs > existing.updatedAtMs) {
                    existing.updatedAtMs = updatedAtMs
                    if (title.isNotBlank()) existing.title = title
                }
                if (existing.shikimoriId == null && shiki != null) existing.shikimoriId = shiki
                if (existing.anilibriaAlias == null && alias != null) existing.anilibriaAlias = alias
            }
        }

        // 1. Watch history signals (state-based, not event-count based, so 1000 episodes don't dominate)
        for (ws in watchStates) {
            val cid = AnimeIdentityLogic.lookupCanonicalId(
                providerId = ws.providerId,
                animeId = ws.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = ws.compositeKey,
            )
            val weight = when {
                ws.isSeriesCompleted -> WEIGHT_COMPLETED
                ws.lastEpisodeSort >= 2.0 || ws.isCompleted -> WEIGHT_WATCHING
                else -> WEIGHT_STARTED
            }
            registerSignal(
                canonicalId = cid,
                providerId = ws.providerId,
                animeId = ws.animeId,
                title = ws.title,
                weight = weight,
                updatedAtMs = ws.updatedAtMs,
            )
        }

        // 2. Library / favorites signals
        for (lib in libraryEntries) {
            val cid = AnimeIdentityLogic.lookupCanonicalId(
                providerId = lib.providerId,
                animeId = lib.animeId,
                canonicalByProviderKey = canonicalByProviderKey,
                fallbackKey = lib.compositeKey,
            )
            val listWeight = when (runCatching { WatchListType.valueOf(lib.listType) }.getOrNull()) {
                WatchListType.FAVORITE -> WEIGHT_FAVORITE
                WatchListType.COMPLETED -> WEIGHT_COMPLETED
                WatchListType.WATCHING -> WEIGHT_WATCHING
                WatchListType.PLANNED -> WEIGHT_PLANNED
                WatchListType.ON_HOLD -> WEIGHT_ON_HOLD
                WatchListType.DROPPED -> WEIGHT_DROPPED
                null -> 0f
            }
            val effectiveWeight = if (lib.isFavorite && listWeight > WEIGHT_DROPPED) {
                WEIGHT_FAVORITE
            } else {
                listWeight
            }
            registerSignal(
                canonicalId = cid,
                providerId = lib.providerId,
                animeId = lib.animeId,
                title = lib.title,
                weight = effectiveWeight,
                updatedAtMs = lib.updatedAtMs,
            )
        }

        // 3. Explicit negative feedback ("Not interested")
        for (fb in feedbackEntries) {
            if (fb.action == ACTION_DISMISSED) {
                excludedCanonicals.add(fb.canonicalId)
                val norm = AnimeIdentityLogic.normalizeTitle(fb.title)
                if (norm.length >= 3) excludedNormalizedTitles.add(norm)
                val shiki = shikiByCanonical[fb.canonicalId]
                    ?: AnimeIdentityLogic.extractShikimoriIdFromCanonical(fb.canonicalId)
                accumulators[fb.canonicalId] = SeedAccumulator(
                    canonicalId = fb.canonicalId,
                    providerId = "",
                    animeId = "",
                    title = fb.title,
                    shikimoriId = shiki,
                    anilibriaAlias = aliasByCanonical[fb.canonicalId],
                    weight = WEIGHT_DISMISSED,
                    updatedAtMs = fb.updatedAtMs,
                )
            }
        }

        val allSeeds = accumulators.values.map {
            TasteSeed(
                canonicalId = it.canonicalId,
                providerId = it.providerId,
                animeId = it.animeId,
                title = it.title,
                shikimoriId = it.shikimoriId,
                anilibriaAlias = it.anilibriaAlias,
                weight = it.weight,
                updatedAtMs = it.updatedAtMs,
            )
        }

        val positiveSeeds = allSeeds
            .filter { it.weight > 0f }
            .sortedWith(
                compareByDescending<TasteSeed> { it.weight }
                    .thenByDescending { it.updatedAtMs },
            )
            .take(maxSeeds.coerceAtLeast(1))

        val negativeSeeds = allSeeds
            .filter { it.weight < 0f }
            .sortedBy { it.weight }

        return UserTasteProfile(
            positiveSeeds = positiveSeeds,
            negativeSeeds = negativeSeeds,
            weightsByCanonical = allSeeds.associate { it.canonicalId to it.weight },
            excludedCanonicals = excludedCanonicals,
            excludedNormalizedTitles = excludedNormalizedTitles,
            knownFranchises = knownFranchises,
        )
    }

    /**
     * Ranks, deduplicates, and filters candidate recommendations into the final personalized shelf.
     */
    fun rankCandidates(
        profile: UserTasteProfile,
        candidates: List<RawRecommendationCandidate>,
        limit: Int = DEFAULT_LIMIT,
        currentYear: Int = Calendar.getInstance().get(Calendar.YEAR),
    ): List<RecommendationItem> {
        if (profile.isColdStart || candidates.isEmpty()) return emptyList()

        data class MergedBucket(
            var item: com.anistation.tv.domain.model.AnimeItem,
            val canonicalId: String,
            var bestSeedTitle: String? = null,
            var bestSeedWeight: Float = 0f,
            var totalSimilarWeight: Float = 0f,
            var similarHitCount: Int = 0,
            var cfScore: Float? = null,
            var franchiseKey: String? = null,
            var bestGenre: String? = null,
            var genreAffinityScore: Float = 0f,
        )

        val buckets = linkedMapOf<String, MergedBucket>()
        val titleToBucketKey = mutableMapOf<String, String>()

        for (cand in candidates) {
            val normTitle = AnimeIdentityLogic.normalizeTitle(cand.item.title)
            val normOrig = cand.item.originalTitle?.let(AnimeIdentityLogic::normalizeTitle)

            // Hard exclusions (watched, watching, planned, dropped, dismissed)
            if (cand.canonicalId in profile.excludedCanonicals) continue
            if (normTitle.length >= 3 && normTitle in profile.excludedNormalizedTitles) continue
            if (!normOrig.isNullOrBlank() && normOrig.length >= 3 && normOrig in profile.excludedNormalizedTitles) continue

            // Filter out unwatched sequels (e.g. "Season 3" of an anime the user never watched)
            val baseFranchise = cand.franchiseKey?.lowercase()?.takeIf { it.isNotBlank() }
                ?: extractBaseFranchise(cand.item.title)
            if (isUnwatchedSequel(cand.item.title, baseFranchise, profile.knownFranchises)) {
                continue
            }

            val existingKey = when {
                cand.canonicalId in buckets -> cand.canonicalId
                normTitle.length >= 3 && normTitle in titleToBucketKey -> titleToBucketKey[normTitle]
                !normOrig.isNullOrBlank() && normOrig.length >= 3 && normOrig in titleToBucketKey -> titleToBucketKey[normOrig]
                else -> null
            }

            if (existingKey == null) {
                val b = MergedBucket(
                    item = cand.item,
                    canonicalId = cand.canonicalId,
                    bestSeedTitle = cand.similarToSeedTitle,
                    bestSeedWeight = cand.similarWeight,
                    totalSimilarWeight = cand.similarWeight,
                    similarHitCount = if (cand.similarWeight > 0f) 1 else 0,
                    cfScore = cand.cfScore,
                    franchiseKey = baseFranchise,
                    bestGenre = cand.matchedGenre,
                    genreAffinityScore = cand.genreAffinityScore,
                )
                buckets[cand.canonicalId] = b
                if (normTitle.length >= 3) titleToBucketKey[normTitle] = cand.canonicalId
                if (!normOrig.isNullOrBlank() && normOrig.length >= 3) titleToBucketKey[normOrig] = cand.canonicalId
            } else {
                val b = buckets.getValue(existingKey)
                b.item = UnifiedCatalogLogic.mergeAnimeItems(b.item, cand.item)
                if (cand.similarWeight > 0f) {
                    b.totalSimilarWeight += cand.similarWeight
                    b.similarHitCount += 1
                    if (cand.similarWeight > b.bestSeedWeight && !cand.similarToSeedTitle.isNullOrBlank()) {
                        b.bestSeedWeight = cand.similarWeight
                        b.bestSeedTitle = cand.similarToSeedTitle
                    }
                }
                if (cand.cfScore != null) {
                    b.cfScore = max(b.cfScore ?: 0f, cand.cfScore)
                }
                if (b.franchiseKey.isNullOrBlank() && !baseFranchise.isNullOrBlank()) {
                    b.franchiseKey = baseFranchise
                }
                if (cand.genreAffinityScore > b.genreAffinityScore) {
                    b.genreAffinityScore = cand.genreAffinityScore
                    b.bestGenre = cand.matchedGenre
                }
            }
        }

        if (buckets.isEmpty()) return emptyList()

        val maxSimWeight = buckets.values.maxOf { it.totalSimilarWeight }.coerceAtLeast(1f)
        val maxCfScore = buckets.values.mapNotNull { it.cfScore }.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f

        val scored = buckets.values.map { b ->
            val simNorm = (b.totalSimilarWeight / maxSimWeight).coerceIn(0f, 1f)
            // Bonus when multiple different seed titles point to the same candidate
            val multiSeedBonus = ((b.similarHitCount - 1).coerceIn(0, 3) * 0.08f)
            val contentScore = (simNorm * 0.85f + b.genreAffinityScore.coerceIn(0f, 1f) * 0.15f + multiSeedBonus)
                .coerceIn(0f, 1f)

            val ratingNorm = ((b.item.rating ?: 7.0).toFloat() / 10f).coerceIn(0f, 1f)
            val recencyBonus = when {
                b.item.year != null && b.item.year!! >= currentYear - 1 -> 0.12f
                b.item.year != null && b.item.year!! >= currentYear - 3 -> 0.06f
                else -> 0f
            }
            val qualityScore = (ratingNorm * 0.88f + recencyBonus).coerceIn(0f, 1f)

            val cfNorm = b.cfScore?.let { (it / maxCfScore).coerceIn(0f, 1f) }
            val finalScore = if (cfNorm != null) {
                0.45f * cfNorm + 0.35f * contentScore + 0.20f * qualityScore
            } else {
                // Renormalized weights for fresh titles absent from offline CF matrix
                0.64f * contentScore + 0.36f * qualityScore
            }

            val reason = when {
                !b.bestSeedTitle.isNullOrBlank() && simNorm >= 0.25f ->
                    RecommendationReason.SimilarTo(b.bestSeedTitle!!)
                cfNorm != null && cfNorm >= 0.20f ->
                    RecommendationReason.CommunityTaste
                !b.bestGenre.isNullOrBlank() && b.genreAffinityScore >= 0.25f ->
                    RecommendationReason.PreferredGenre(b.bestGenre!!)
                !b.bestSeedTitle.isNullOrBlank() ->
                    RecommendationReason.SimilarTo(b.bestSeedTitle!!)
                else ->
                    RecommendationReason.TrendingForYou
            }

            Triple(
                RecommendationItem(
                    canonicalId = b.canonicalId,
                    item = b.item,
                    score = finalScore,
                    reason = reason,
                ),
                b.franchiseKey,
                b.item.rating ?: 0.0,
            )
        }.sortedWith(
            compareByDescending<Triple<RecommendationItem, String?, Double>> { it.first.score }
                .thenByDescending { it.third },
        )

        // Diversity pass: avoid flooding the shelf with multiple entries from the same franchise
        val selected = mutableListOf<RecommendationItem>()
        val franchiseCounts = mutableMapOf<String, Int>()
        val overflow = mutableListOf<RecommendationItem>()

        for ((rec, franchise, _) in scored) {
            if (selected.size >= limit) break
            val fKey = franchise?.takeIf { it.length >= 3 }
            val currentCount = if (fKey != null) franchiseCounts[fKey] ?: 0 else 0
            if (fKey == null || currentCount < MAX_PER_FRANCHISE) {
                selected.add(rec)
                if (fKey != null) franchiseCounts[fKey] = currentCount + 1
            } else {
                overflow.add(rec)
            }
        }

        // If diversity cap left the row very short (< 6 items), gently allow a 2nd franchise item
        if (selected.size < minOf(limit, 6)) {
            for (rec in overflow) {
                if (selected.size >= minOf(limit, 6)) break
                selected.add(rec)
            }
        }

        return selected.take(limit)
    }

    internal fun extractBaseFranchise(title: String): String? {
        val stripped = FRANCHISE_SUFFIX_REGEX.replace(title.trim(), "").trim()
        val norm = AnimeIdentityLogic.normalizeTitle(stripped)
        return norm.takeIf { it.length >= 3 }
    }

    internal fun isUnwatchedSequel(
        title: String,
        baseFranchise: String?,
        knownFranchises: Set<String>,
    ): Boolean {
        if (!SEQUEL_MARKER_REGEX.containsMatchIn(title)) return false
        if (baseFranchise.isNullOrBlank()) return true
        return knownFranchises.none { known ->
            known == baseFranchise ||
                (known.length >= 5 && (known.contains(baseFranchise) || baseFranchise.contains(known)))
        }
    }
}
