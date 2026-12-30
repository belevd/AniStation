package com.anistation.tv.domain.recommendation

import com.anistation.tv.data.local.RecommendationCacheEntity
import com.anistation.tv.domain.model.AnimeItem

sealed interface RecommendationReason {
    data class SimilarTo(val animeTitle: String) : RecommendationReason
    data object CommunityTaste : RecommendationReason
    data class PreferredGenre(val genre: String) : RecommendationReason
    data object TrendingForYou : RecommendationReason

    fun labelRu(): String = when (this) {
        is SimilarTo -> "Похоже на «$animeTitle»"
        CommunityTaste -> "По вашим вкусам"
        is PreferredGenre -> "Любимый жанр: $genre"
        TrendingForYou -> "Может понравиться"
    }

    fun toStoragePair(): Pair<String, String> = when (this) {
        is SimilarTo -> TYPE_SIMILAR_TO to animeTitle
        CommunityTaste -> TYPE_COMMUNITY_TASTE to ""
        is PreferredGenre -> TYPE_PREFERRED_GENRE to genre
        TrendingForYou -> TYPE_TRENDING to ""
    }

    companion object {
        const val TYPE_SIMILAR_TO = "SIMILAR_TO"
        const val TYPE_COMMUNITY_TASTE = "COMMUNITY_TASTE"
        const val TYPE_PREFERRED_GENRE = "PREFERRED_GENRE"
        const val TYPE_TRENDING = "TRENDING"

        fun fromStorage(type: String, arg: String): RecommendationReason = when (type) {
            TYPE_SIMILAR_TO -> if (arg.isNotBlank()) SimilarTo(arg) else TrendingForYou
            TYPE_COMMUNITY_TASTE -> CommunityTaste
            TYPE_PREFERRED_GENRE -> if (arg.isNotBlank()) PreferredGenre(arg) else TrendingForYou
            else -> TrendingForYou
        }
    }
}

data class RecommendationItem(
    val canonicalId: String,
    val item: AnimeItem,
    val score: Float,
    val reason: RecommendationReason,
) {
    fun toCacheEntity(
        profileId: String,
        rankOrder: Int,
        computedAtMs: Long,
        modelVersion: String,
    ): RecommendationCacheEntity {
        val (reasonType, reasonArg) = reason.toStoragePair()
        return RecommendationCacheEntity(
            profileId = profileId,
            canonicalId = canonicalId,
            providerId = item.providerId,
            animeId = item.id,
            title = item.title,
            originalTitle = item.originalTitle,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            year = item.year,
            rating = item.rating,
            status = item.status,
            shikimoriId = item.shikimoriId,
            anilibriaAlias = item.anilibriaAlias,
            score = score,
            reasonType = reasonType,
            reasonArg = reasonArg,
            rankOrder = rankOrder,
            computedAtMs = computedAtMs,
            modelVersion = modelVersion,
        )
    }

    companion object {
        fun fromCacheEntity(entity: RecommendationCacheEntity): RecommendationItem = RecommendationItem(
            canonicalId = entity.canonicalId,
            item = AnimeItem(
                providerId = entity.providerId,
                id = entity.animeId,
                title = entity.title,
                originalTitle = entity.originalTitle,
                posterUrl = entity.posterUrl,
                backdropUrl = entity.backdropUrl ?: entity.posterUrl,
                year = entity.year,
                rating = entity.rating,
                status = entity.status,
                shikimoriId = entity.shikimoriId,
                anilibriaAlias = entity.anilibriaAlias,
            ),
            score = entity.score,
            reason = RecommendationReason.fromStorage(entity.reasonType, entity.reasonArg),
        )
    }
}

data class TasteSeed(
    val canonicalId: String,
    val providerId: String,
    val animeId: String,
    val title: String,
    val shikimoriId: Int? = null,
    val anilibriaAlias: String? = null,
    val weight: Float,
    val updatedAtMs: Long,
)

data class UserTasteProfile(
    val positiveSeeds: List<TasteSeed>,
    val negativeSeeds: List<TasteSeed>,
    val weightsByCanonical: Map<String, Float>,
    val excludedCanonicals: Set<String>,
    val excludedNormalizedTitles: Set<String>,
    val knownFranchises: Set<String>,
) {
    val isColdStart: Boolean get() = positiveSeeds.isEmpty()
}

data class RawRecommendationCandidate(
    val item: AnimeItem,
    val canonicalId: String,
    val similarToSeedTitle: String? = null,
    val similarWeight: Float = 0f,
    val cfScore: Float? = null,
    val franchiseKey: String? = null,
    val matchedGenre: String? = null,
    val genreAffinityScore: Float = 0f,
)
