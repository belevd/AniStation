package com.anistation.tv.data.recommendation

import androidx.room.withTransaction
import com.anistation.tv.data.AnimeIdentityStore
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.RecommendationFeedbackEntity
import com.anistation.tv.data.remote.ShikimoriBatchAnime
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.domain.recommendation.RawRecommendationCandidate
import com.anistation.tv.domain.recommendation.RecommendationItem
import com.anistation.tv.domain.recommendation.RecommendationRanker
import com.anistation.tv.domain.recommendation.UserTasteProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Local hybrid recommendation orchestrator (ADR-0012).
 *
 * Combines:
 * - Layer A (Live): YummyAnime `/recommendations` + Shikimori `/similar` for top user seeds
 * - Layer B (Offline CF): binary `ANCF v1` item-to-item index with Shikimori GraphQL / YummyAnime hydration
 * - Persistent per-profile Room cache (`recommendation_cache`) & feedback (`recommendation_feedback`)
 */
class RecommendationEngine(
    private val registry: ProviderRegistry,
    private val db: AppDatabase,
    private val identityStore: AnimeIdentityStore,
    val cfModelStore: CfModelStore,
) {
    private val refreshMutex = Mutex()

    suspend fun refreshForProfile(
        profileId: String,
        enabledProviders: Set<String>,
        force: Boolean = false,
        limit: Int = RecommendationRanker.DEFAULT_LIMIT,
        nowMs: Long = System.currentTimeMillis(),
    ): List<RecommendationItem> = refreshMutex.withLock {
        val recDao = db.recommendationDao()
        val cfIndex = cfModelStore.getIndexOrNull()
        val expectedModelVersion = cfIndex?.let { "hybrid-cf-${it.header.builtAtEpochSec}" } ?: "live-v1"

        if (!force) {
            val cached = recDao.getCacheForProfile(profileId)
            val latestComputedAtMs = cached.maxOfOrNull { it.computedAtMs } ?: 0L
            val cachedModelVersion = cached.firstOrNull()?.modelVersion
            val latestTasteMutationMs = getLatestTasteMutationMs(profileId)
            val isFreshByTtl = latestComputedAtMs > 0L && nowMs - latestComputedAtMs < CACHE_TTL_MS
            val isUpToDateWithTaste = latestTasteMutationMs <= latestComputedAtMs
            val isUpToDateWithModel = cachedModelVersion == expectedModelVersion
            if (cached.isNotEmpty() && isFreshByTtl && isUpToDateWithTaste && isUpToDateWithModel) {
                return@withLock cached.map(RecommendationItem::fromCacheEntity)
            }
        }

        val profile = buildProfileFor(profileId)
        if (profile.isColdStart) {
            recDao.deleteCacheForProfile(profileId)
            return@withLock emptyList()
        }

        val canonicalMap = identityStore.getCanonicalByProviderKeyMap()
        val liveCandidates = collectLiveCandidates(
            profile = profile,
            enabledProviders = enabledProviders,
            canonicalMap = canonicalMap,
        )

        val cfCandidates = if (cfIndex != null) {
            collectCfCandidates(
                profile = profile,
                cfIndex = cfIndex,
                liveCandidates = liveCandidates,
                enabledProviders = enabledProviders,
                canonicalMap = canonicalMap,
            )
        } else {
            emptyList()
        }

        val allCandidates = liveCandidates + cfCandidates
        val ranked = RecommendationRanker.rankCandidates(
            profile = profile,
            candidates = allCandidates,
            limit = limit,
        )

        if (ranked.isNotEmpty()) {
            runCatching {
                identityStore.registerInformativeItems(ranked.map { it.item }, nowMs = nowMs)
            }
            val entities = ranked.mapIndexed { idx, rec ->
                rec.toCacheEntity(
                    profileId = profileId,
                    rankOrder = idx,
                    computedAtMs = nowMs,
                    modelVersion = expectedModelVersion,
                )
            }
            db.withTransaction {
                recDao.deleteCacheForProfile(profileId)
                recDao.upsertCache(entities)
            }
        } else if (force) {
            // Keep stale cache on transient offline errors unless explicitly empty
            val existing = recDao.getCacheForProfile(profileId)
            if (existing.isNotEmpty()) {
                return@withLock existing.map(RecommendationItem::fromCacheEntity)
            }
        }

        ranked
    }

    suspend fun dismiss(
        profileId: String,
        item: RecommendationItem,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        db.withTransaction {
            db.recommendationDao().upsertFeedback(
                RecommendationFeedbackEntity(
                    profileId = profileId,
                    canonicalId = item.canonicalId,
                    action = RecommendationRanker.ACTION_DISMISSED,
                    title = item.item.title,
                    updatedAtMs = nowMs,
                ),
            )
            db.recommendationDao().deleteCacheItem(profileId = profileId, canonicalId = item.canonicalId)
        }
    }

    private suspend fun getLatestTasteMutationMs(profileId: String): Long {
        val watchMax = db.watchHistoryDao().getAllWatchStatesForProfile(profileId).maxOfOrNull { it.updatedAtMs } ?: 0L
        val libMax = db.libraryDao().getAllForProfile(profileId).maxOfOrNull { it.updatedAtMs } ?: 0L
        val fbMax = db.recommendationDao().getFeedbackForProfile(profileId).maxOfOrNull { it.updatedAtMs } ?: 0L
        return maxOf(watchMax, libMax, fbMax)
    }

    suspend fun evictFromCache(profileId: String, canonicalId: String) {
        db.recommendationDao().deleteCacheItem(profileId = profileId, canonicalId = canonicalId)
    }

    suspend fun buildProfileFor(profileId: String): UserTasteProfile {
        val watchStates = db.watchHistoryDao().getAllWatchStatesForProfile(profileId)
        val library = db.libraryDao().getAllForProfile(profileId)
        val feedback = db.recommendationDao().getFeedbackForProfile(profileId)
        val links = db.animeIdentityDao().getAllLinks()
        return RecommendationRanker.buildTasteProfile(
            watchStates = watchStates,
            libraryEntries = library,
            feedbackEntries = feedback,
            identityLinks = links,
        )
    }

    private suspend fun collectLiveCandidates(
        profile: UserTasteProfile,
        enabledProviders: Set<String>,
        canonicalMap: Map<String, String>,
    ): List<RawRecommendationCandidate> = coroutineScope {
        val activeIds = registry.activeProviders(enabledProviders).map { it.id }.toSet()
        val yummy = registry.get(YummyAnimeProvider.ID).takeIf { it != null && YummyAnimeProvider.ID in activeIds }
        val shiki = registry.get(ShikimoriProvider.ID).takeIf { it != null && ShikimoriProvider.ID in activeIds }
        val semaphore = Semaphore(3)

        val topSeeds = profile.positiveSeeds.take(MAX_LIVE_SEEDS)
        val results = topSeeds.map { seed ->
            async(Dispatchers.IO) {
                semaphore.withPermit {
                    val found = mutableListOf<AnimeItem>()

                    // 1. Primary (RU-stable): YummyAnime recommendations
                    if (yummy != null) {
                        val yummyId = identityStore.resolveYummyAnimeId(seed.providerId, seed.animeId)
                            ?: if (seed.shikimoriId != null || seed.title.isNotBlank()) {
                                withTimeoutOrNull(3_000L) {
                                    runCatching {
                                        yummy.findByExternalIds(
                                            shikimoriId = seed.shikimoriId,
                                            anilibriaAlias = seed.anilibriaAlias,
                                            title = seed.title,
                                        )?.also { matched ->
                                            identityStore.registerItem(matched)
                                        }?.id
                                    }.getOrNull()
                                }
                            } else {
                                null
                            }

                        if (!yummyId.isNullOrBlank()) {
                            val recs = withTimeoutOrNull(4_000L) {
                                runCatching { yummy.getRecommendations(yummyId) }.getOrDefault(emptyList())
                            }.orEmpty()
                            found.addAll(recs)
                        }
                    }

                    // 2. Enrichment: Shikimori /similar (when enabled & reachable)
                    if (shiki != null && seed.shikimoriId != null && seed.shikimoriId > 0) {
                        val recs = withTimeoutOrNull(3_500L) {
                            runCatching { shiki.getRecommendations(seed.shikimoriId.toString()) }
                                .getOrDefault(emptyList())
                        }.orEmpty()
                        found.addAll(recs)
                    }

                    // 3. Fallback: seed's own provider recommendations (e.g. custom/test provider)
                    if (found.isEmpty() && seed.providerId.isNotBlank() && seed.animeId.isNotBlank()) {
                        val ownProvider = registry.get(seed.providerId)
                        if (ownProvider != null && ownProvider !== yummy && ownProvider !== shiki) {
                            val recs = withTimeoutOrNull(3_500L) {
                                runCatching { ownProvider.getRecommendations(seed.animeId) }
                                    .getOrDefault(emptyList())
                            }.orEmpty()
                            found.addAll(recs)
                        }
                    }

                    found.map { item ->
                        val cid = resolveCandidateCanonical(item, canonicalMap)
                        RawRecommendationCandidate(
                            item = item,
                            canonicalId = cid,
                            similarToSeedTitle = seed.title,
                            similarWeight = seed.weight,
                        )
                    }
                }
            }
        }.awaitAll()

        results.flatten()
    }

    private suspend fun collectCfCandidates(
        profile: UserTasteProfile,
        cfIndex: CfBinaryIndex,
        liveCandidates: List<RawRecommendationCandidate>,
        enabledProviders: Set<String>,
        canonicalMap: Map<String, String>,
    ): List<RawRecommendationCandidate> {
        val posSeeds = profile.positiveSeeds.mapNotNull { seed ->
            val malId = seed.shikimoriId?.takeIf { it > 0 } ?: return@mapNotNull null
            malId to seed.weight
        }
        if (posSeeds.isEmpty()) return emptyList()

        val negSeeds = profile.negativeSeeds.mapNotNull { seed ->
            val malId = seed.shikimoriId?.takeIf { it > 0 } ?: return@mapNotNull null
            malId to seed.weight
        }
        val excludedMalIds = profile.excludedCanonicals
            .mapNotNull(AnimeIdentityLogic::extractShikimoriIdFromCanonical)
            .toSet()

        val cfScores = cfIndex.scoreCandidates(
            positiveSeeds = posSeeds,
            negativeSeeds = negSeeds,
            excludedMalIds = excludedMalIds,
            maxCandidates = 50,
        )
        if (cfScores.isEmpty()) return emptyList()

        val liveByMalId = mutableMapOf<Int, AnimeItem>()
        for (cand in liveCandidates) {
            val malId = AnimeIdentityLogic.effectiveShikimoriId(cand.item.providerId, cand.item.id, cand.item.shikimoriId)
                ?: AnimeIdentityLogic.extractShikimoriIdFromCanonical(cand.canonicalId)
            if (malId != null && malId > 0) {
                liveByMalId.putIfAbsent(malId, cand.item)
            }
        }

        val result = mutableListOf<RawRecommendationCandidate>()
        val missingMalIds = mutableListOf<Int>()

        for ((malId, score) in cfScores) {
            val existingItem = liveByMalId[malId]
            if (existingItem != null) {
                result.add(
                    RawRecommendationCandidate(
                        item = existingItem,
                        canonicalId = "shiki:$malId",
                        cfScore = score,
                    ),
                )
            } else {
                missingMalIds.add(malId)
            }
        }

        if (missingMalIds.isNotEmpty()) {
            val hydrated = hydrateMissingCfCandidates(
                malIds = missingMalIds.take(MAX_CF_HYDRATE),
                enabledProviders = enabledProviders,
            )
            for ((malId, batch) in hydrated) {
                val score = cfScores[malId] ?: continue
                result.add(
                    RawRecommendationCandidate(
                        item = batch.item,
                        canonicalId = resolveCandidateCanonical(batch.item, canonicalMap),
                        cfScore = score,
                        franchiseKey = batch.franchise,
                    ),
                )
            }
        }

        return result
    }

    private suspend fun hydrateMissingCfCandidates(
        malIds: List<Int>,
        enabledProviders: Set<String>,
    ): Map<Int, ShikimoriBatchAnime> {
        if (malIds.isEmpty()) return emptyMap()
        val activeIds = registry.activeProviders(enabledProviders).map { it.id }.toSet()
        val hydrated = linkedMapOf<Int, ShikimoriBatchAnime>()

        // 1. Batch GraphQL hydration via Shikimori (1 single request for up to 30 titles + franchise metadata)
        val shikiProvider = registry.get(ShikimoriProvider.ID) as? ShikimoriProvider
        if (shikiProvider != null && ShikimoriProvider.ID in activeIds) {
            val batch = withTimeoutOrNull(5_000L) {
                runCatching { shikiProvider.fetchAnimesBatchGraphQl(malIds) }.getOrDefault(emptyList())
            }.orEmpty()
            for (entry in batch) {
                val id = entry.item.shikimoriId ?: continue
                hydrated[id] = entry
            }
        }

        // 2. Fallback hydration via local identity links + YummyAnime when Shikimori is blocked/disabled
        val remaining = malIds.filterNot { it in hydrated }.take(8)
        val yummyProvider = registry.get(YummyAnimeProvider.ID)
            ?.takeIf { YummyAnimeProvider.ID in activeIds }
        if (remaining.isNotEmpty()) {
            coroutineScope {
                val sem = Semaphore(3)
                remaining.map { malId ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val links = runCatching { db.animeIdentityDao().getLinksByShikimoriId(malId) }
                                .getOrDefault(emptyList())
                            val yummyLink = links.firstOrNull { it.providerId == YummyAnimeProvider.ID }
                            val knownTitle = links.firstOrNull { it.normalizedTitle.isNotBlank() }?.normalizedTitle.orEmpty()
                            val knownAlias = links.firstNotNullOfOrNull { it.anilibriaAlias }

                            val item = when {
                                yummyProvider != null && yummyLink != null -> withTimeoutOrNull(3_000L) {
                                    runCatching { yummyProvider.getAnimeDetails(yummyLink.animeId).item }.getOrNull()
                                }
                                yummyProvider != null -> withTimeoutOrNull(3_000L) {
                                    runCatching {
                                        yummyProvider.findByExternalIds(
                                            shikimoriId = malId,
                                            anilibriaAlias = knownAlias,
                                            title = knownTitle,
                                        )
                                    }.getOrNull()
                                }
                                else -> null
                            }
                            item?.let { malId to ShikimoriBatchAnime(item = it) }
                        }
                    }
                }.awaitAll().filterNotNull().forEach { (id, entry) ->
                    hydrated.putIfAbsent(id, entry)
                }
            }
        }

        return hydrated
    }

    private fun resolveCandidateCanonical(
        item: AnimeItem,
        canonicalMap: Map<String, String>,
    ): String {
        val stored = canonicalMap[AnimeIdentityLogic.providerKey(item.providerId, item.id)]
        val fromItem = AnimeIdentityLogic.canonicalIdFor(item)
        return if (stored != null) {
            AnimeIdentityLogic.preferredCanonicalId(stored, fromItem)
        } else {
            fromItem
        }
    }

    companion object {
        private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val MAX_LIVE_SEEDS = 6
        private const val MAX_CF_HYDRATE = 15
    }
}
