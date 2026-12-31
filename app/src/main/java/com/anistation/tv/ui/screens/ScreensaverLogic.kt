package com.anistation.tv.ui.screens

import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.recommendation.RecommendationItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

enum class ScreensaverSourceMode(
    val storedKey: String,
    val labelRu: String,
    val subtitleRu: String,
) {
    MIX(
        storedKey = "mix",
        labelRu = "Микс (рекомендуется)",
        subtitleRu = "Рекомендации, новинки сезона, популярное и «В планах»",
    ),
    RECOMMENDATIONS(
        storedKey = "recommendations",
        labelRu = "Персональные рекомендации",
        subtitleRu = "Тайтлы, подобранные по вашей истории просмотров",
    ),
    NEW_AND_ONGOING(
        storedKey = "ongoing",
        labelRu = "Новинки и онгоинги",
        subtitleRu = "Свежие серии и актуальные тайтлы текущего сезона",
    ),
    PLANNED(
        storedKey = "planned",
        labelRu = "Из «В планах»",
        subtitleRu = "Напоминание об отложенных тайтлах из вашей библиотеки",
    ),
    ;

    companion object {
        fun fromStored(raw: String?): ScreensaverSourceMode {
            val normalized = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return entries.firstOrNull { it.storedKey == normalized } ?: MIX
        }
    }
}

enum class ScreensaverSide {
    ART_RIGHT,
    ART_LEFT,
}

data class ScreensaverSlide(
    val item: AnimeItem,
    val badgeLabel: String,
    val candidateBackdropUrls: List<String>,
    val posterUrl: String,
    val hasKnownLandscapeArt: Boolean,
    val side: ScreensaverSide,
) {
    val key: String get() = item.compositeKey

    val primaryImageUrl: String
        get() = candidateBackdropUrls.firstOrNull()?.takeIf { it.isNotBlank() } ?: posterUrl
}

/**
 * Pure JVM-testable logic for the AniStation TV Ambient Screensaver:
 * - slide pool assembly & deduplication across recommendations, ongoings, popular, and planned
 * - landscape 16:9 prioritization and intrinsic aspect ratio classification
 * - randomized-but-balanced left/right placement for OLED burn-in mitigation & freshness
 * - idle timer eligibility & timeout sanitization
 */
object ScreensaverLogic {

    const val DEFAULT_TIMEOUT_MINUTES = 2
    val ALLOWED_TIMEOUT_MINUTES = listOf(0, 1, 2, 3, 5)

    const val MAX_KEEP_SCREEN_ON_MS = 10L * 60L * 1000L
    const val SLIDE_DURATION_MS = 15_000L
    const val MAX_SLIDES = 24
    const val MIN_LANDSCAPE_PREFERRED_COUNT = 8
    const val LANDSCAPE_ASPECT_THRESHOLD = 1.25f

    fun sanitizeTimeoutMinutes(minutes: Int): Int =
        if (minutes in ALLOWED_TIMEOUT_MINUTES) minutes else DEFAULT_TIMEOUT_MINUTES

    fun timeoutLabelRu(minutes: Int): String = when (sanitizeTimeoutMinutes(minutes)) {
        0 -> "Выкл"
        1 -> "1 мин"
        2 -> "2 мин"
        3 -> "3 мин"
        5 -> "5 мин"
        else -> "$minutes мин"
    }

    fun isLandscapeArtwork(widthPx: Float, heightPx: Float): Boolean {
        if (!widthPx.isFinite() || !heightPx.isFinite()) return false
        if (widthPx <= 0f || heightPx <= 0f) return false
        return (widthPx / heightPx) >= LANDSCAPE_ASPECT_THRESHOLD
    }

    fun shouldRunIdleTimer(
        timeoutMinutes: Int,
        isAppResumed: Boolean,
        hasWindowFocus: Boolean,
        isScreensaverActive: Boolean,
        isPlayerActive: Boolean,
        isSettingsActive: Boolean,
    ): Boolean {
        if (sanitizeTimeoutMinutes(timeoutMinutes) <= 0) return false
        if (!isAppResumed) return false
        if (!hasWindowFocus) return false
        if (isScreensaverActive) return false
        if (isPlayerActive) return false
        if (isSettingsActive) return false
        return true
    }

    fun formatClockTime(epochMs: Long): String {
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        return formatter.format(Date(epochMs))
    }

    fun formatClockDateRu(epochMs: Long): String {
        val locale = Locale.forLanguageTag("ru")
        val raw = SimpleDateFormat("EEE, d MMM", locale)
            .format(Date(epochMs))
            .replace(".", "")
            .trim()
        return raw.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
        }
    }

    fun buildMetadataLine(item: AnimeItem): String {
        val parts = mutableListOf<String>()
        item.rating?.takeIf { it > 0.0 }?.let { score ->
            parts.add(String.format(Locale.US, "★ %.1f", score))
        }
        item.year?.takeIf { it > 1900 }?.let { yr ->
            parts.add(yr.toString())
        }
        item.genres.take(2).takeIf { it.isNotEmpty() }?.let { genres ->
            parts.add(genres.joinToString(", "))
        }
        return parts.joinToString("  •  ")
    }

    fun resolveShikimoriId(
        item: AnimeItem,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): Int? {
        item.shikimoriId?.takeIf { it > 0 }?.let { return it }
        if (item.providerId == "shikimori") {
            item.id.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        }
        val mapped = canonicalByProviderKey[AnimeIdentityLogic.providerKey(item.providerId, item.id)]
        if (mapped != null && mapped.startsWith("shiki:")) {
            mapped.removePrefix("shiki:").toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        }
        return null
    }

    /**
     * Generates a randomized sequence of left/right layout sides while preventing
     * monotonous runs of more than 2 identical sides in a row.
     */
    fun assignBalancedSides(count: Int, random: Random = Random.Default): List<ScreensaverSide> {
        if (count <= 0) return emptyList()
        val result = ArrayList<ScreensaverSide>(count)
        for (i in 0 until count) {
            val side = if (i >= 2 && result[i - 1] == result[i - 2]) {
                if (result[i - 1] == ScreensaverSide.ART_RIGHT) {
                    ScreensaverSide.ART_LEFT
                } else {
                    ScreensaverSide.ART_RIGHT
                }
            } else {
                if (random.nextBoolean()) ScreensaverSide.ART_RIGHT else ScreensaverSide.ART_LEFT
            }
            result.add(side)
        }
        return result
    }

    private data class CandidateEntry(
        val item: AnimeItem,
        val badgeLabel: String,
    )

    fun buildSlidePool(
        mode: ScreensaverSourceMode,
        sections: List<CatalogSection>,
        recommendations: List<RecommendationItem>,
        continueWatching: List<AnimeWatchStateEntity>,
        allWatchStates: List<AnimeWatchStateEntity>,
        allLibrary: List<LibraryAnimeEntity>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
        extraScreenshotsByKey: Map<String, List<String>> = emptyMap(),
        maxSlides: Int = MAX_SLIDES,
        random: Random = Random.Default,
    ): List<ScreensaverSlide> {
        val targetCount = maxSlides.coerceAtLeast(1)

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
        for (section in sections) {
            for (item in section.items) {
                sectionItemsByKey.putIfAbsent(item.compositeKey, item)
            }
        }

        // Exclude completed and dropped titles (except when explicitly browsing PLANNED)
        val excludedKeys = mutableSetOf<String>()
        val excludedCanonicals = mutableSetOf<String>()
        val excludedTitles = mutableSetOf<String>()

        for (ws in allWatchStates) {
            if (ws.isSeriesCompleted || ws.isCompleted) {
                excludedKeys.add(ws.compositeKey)
                excludedCanonicals.add(
                    AnimeIdentityLogic.lookupCanonicalId(
                        providerId = ws.providerId,
                        animeId = ws.animeId,
                        canonicalByProviderKey = canonicalByProviderKey,
                        fallbackKey = ws.compositeKey,
                    ),
                )
                excludedTitles.add(normalizeScreensaverTitle(ws.title))
            }
        }
        for (lib in allLibrary) {
            if (lib.listType == WatchListType.COMPLETED.name || lib.listType == WatchListType.DROPPED.name) {
                excludedKeys.add(lib.compositeKey)
                excludedCanonicals.add(
                    AnimeIdentityLogic.lookupCanonicalId(
                        providerId = lib.providerId,
                        animeId = lib.animeId,
                        canonicalByProviderKey = canonicalByProviderKey,
                        fallbackKey = lib.compositeKey,
                    ),
                )
                excludedTitles.add(normalizeScreensaverTitle(lib.title))
            }
        }

        val ongoingSections = sections.filter(::isOngoingSection)
        val otherSections = sections.filterNot(::isOngoingSection)

        val newEpisodeCandidates = continueWatching
            .asSequence()
            .filter { it.newEpisodesCount > 0 && !it.isDismissedFromContinueWatching && !it.isSeriesCompleted }
            .sortedByDescending { it.updatedAtMs }
            .map { ws ->
                val enriched = sectionItemsByKey[ws.compositeKey] ?: AnimeItem(
                    providerId = ws.providerId,
                    id = ws.animeId,
                    title = ws.title,
                    posterUrl = ws.posterUrl,
                    backdropUrl = ws.posterUrl,
                )
                val baseKnown = if (ws.knownEpisodesCount > 0) {
                    ws.knownEpisodesCount
                } else {
                    ws.lastEpisodeSort.toInt().coerceAtLeast(0)
                }
                val nextEp = (baseKnown + ws.newEpisodesCount).coerceAtLeast(1)
                CandidateEntry(
                    item = enriched,
                    badgeLabel = if (ws.newEpisodesCount == 1) {
                        "Вышла $nextEp серия"
                    } else {
                        "+${ws.newEpisodesCount} новых серий"
                    },
                )
            }
            .toList()

        val recommendationCandidates = recommendations.map { rec ->
            CandidateEntry(
                item = rec.item,
                badgeLabel = "Рекомендация",
            )
        }

        val ongoingCandidates = ongoingSections
            .flatMap { it.items }
            .map { item -> CandidateEntry(item = item, badgeLabel = "Новинка сезона") }

        val popularCandidates = otherSections
            .flatMap { section ->
                val badge = if (section.id.contains("top", ignoreCase = true) ||
                    section.title.contains("рейтинг", ignoreCase = true)
                ) {
                    "Высокий рейтинг"
                } else {
                    "Популярное"
                }
                section.items.map { item -> CandidateEntry(item = item, badgeLabel = badge) }
            }

        val plannedCandidates = allLibrary
            .asSequence()
            .filter { it.listType == WatchListType.PLANNED.name }
            .sortedByDescending { it.updatedAtMs }
            .map { lib ->
                val enriched = sectionItemsByKey[lib.compositeKey] ?: AnimeItem(
                    providerId = lib.providerId,
                    id = lib.animeId,
                    title = lib.title,
                    posterUrl = lib.posterUrl,
                    backdropUrl = lib.posterUrl,
                    year = lib.year,
                    rating = lib.rating,
                )
                CandidateEntry(item = enriched, badgeLabel = "Из «В планах»")
            }
            .toList()

        val primaryBuckets: List<List<CandidateEntry>> = when (mode) {
            ScreensaverSourceMode.MIX -> listOf(
                newEpisodeCandidates,
                recommendationCandidates,
                ongoingCandidates,
                plannedCandidates,
                popularCandidates,
            )
            ScreensaverSourceMode.RECOMMENDATIONS -> listOf(
                recommendationCandidates,
                popularCandidates,
                ongoingCandidates,
            )
            ScreensaverSourceMode.NEW_AND_ONGOING -> listOf(
                newEpisodeCandidates,
                ongoingCandidates,
                popularCandidates,
            )
            ScreensaverSourceMode.PLANNED -> listOf(
                plannedCandidates,
                recommendationCandidates,
                ongoingCandidates,
            )
        }

        // Interleave buckets for diversity while respecting exclusions and deduplicating
        val interleaved = mutableListOf<CandidateEntry>()
        val maxBucketLen = primaryBuckets.maxOfOrNull { it.size } ?: 0
        for (idx in 0 until maxBucketLen) {
            for (bucket in primaryBuckets) {
                val entry = bucket.getOrNull(idx) ?: continue
                interleaved.add(entry)
            }
        }

        val seenKeys = mutableSetOf<String>()
        val seenCanonicals = mutableSetOf<String>()
        val seenTitles = mutableSetOf<String>()
        val uniqueCandidates = mutableListOf<CandidateEntry>()

        fun acceptCandidate(entry: CandidateEntry, allowExcluded: Boolean) {
            val item = entry.item
            if (item.posterUrl.isBlank() && item.backdropUrl.isNullOrBlank()) return
            if (item.compositeKey in seenKeys) return
            val canonical = canonicalForItem(item)
            if (canonical in seenCanonicals) return
            val normTitle = normalizeScreensaverTitle(item.title)
            val normOrig = item.originalTitle?.let(::normalizeScreensaverTitle)
            if (normTitle.isNotEmpty() && normTitle in seenTitles) return
            if (!normOrig.isNullOrEmpty() && normOrig in seenTitles) return

            if (!allowExcluded && entry.badgeLabel != "Из «В планах»" && !entry.badgeLabel.startsWith("Вышла") && !entry.badgeLabel.startsWith("+")) {
                if (item.compositeKey in excludedKeys || canonical in excludedCanonicals) return
                if (normTitle.isNotEmpty() && normTitle in excludedTitles) return
                if (!normOrig.isNullOrEmpty() && normOrig in excludedTitles) return
            }

            seenKeys.add(item.compositeKey)
            seenCanonicals.add(canonical)
            if (normTitle.isNotEmpty()) seenTitles.add(normTitle)
            if (!normOrig.isNullOrEmpty()) seenTitles.add(normOrig)
            uniqueCandidates.add(entry)
        }

        for (entry in interleaved) {
            acceptCandidate(entry, allowExcluded = false)
        }
        // Fallback: if user completed nearly everything, allow remaining unique catalog items so screensaver is never empty
        if (uniqueCandidates.isEmpty()) {
            for (entry in interleaved) {
                acceptCandidate(entry, allowExcluded = true)
            }
        }

        val landscapePool = mutableListOf<Pair<CandidateEntry, List<String>>>()
        val verticalOnlyPool = mutableListOf<CandidateEntry>()

        for (entry in uniqueCandidates) {
            val item = entry.item
            val extraShots = extraScreenshotsByKey[item.compositeKey].orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            val distinctBackdrop = item.backdropUrl
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != item.posterUrl.trim() }

            val landscapeUrls = buildList {
                if (extraShots.isNotEmpty()) {
                    // Pick a fresh random order of screenshots per screensaver session
                    addAll(extraShots.shuffled(random))
                }
                if (distinctBackdrop != null && distinctBackdrop !in this) {
                    add(distinctBackdrop)
                }
            }

            if (landscapeUrls.isNotEmpty()) {
                landscapePool.add(entry to landscapeUrls)
            } else {
                verticalOnlyPool.add(entry)
            }
        }

        val shuffledLandscape = landscapePool.shuffled(random)
        val shuffledVertical = verticalOnlyPool.shuffled(random)

        val chosenRaw: List<Triple<CandidateEntry, List<String>, Boolean>> =
            if (shuffledLandscape.size >= MIN_LANDSCAPE_PREFERRED_COUNT) {
                shuffledLandscape
                    .take(targetCount)
                    .map { (entry, urls) -> Triple(entry, urls, true) }
            } else {
                buildList {
                    shuffledLandscape.forEach { (entry, urls) ->
                        add(Triple(entry, urls, true))
                    }
                    shuffledVertical.forEach { entry ->
                        add(Triple(entry, emptyList(), false))
                    }
                }.take(targetCount)
            }

        val sides = assignBalancedSides(chosenRaw.size, random = random)
        return chosenRaw.mapIndexed { index, (entry, landscapeUrls, hasLandscape) ->
            ScreensaverSlide(
                item = entry.item,
                badgeLabel = entry.badgeLabel,
                candidateBackdropUrls = landscapeUrls,
                posterUrl = entry.item.posterUrl.ifBlank { entry.item.backdropUrl.orEmpty() },
                hasKnownLandscapeArt = hasLandscape,
                side = sides[index],
            )
        }
    }

    private fun isOngoingSection(section: CatalogSection): Boolean {
        val id = section.id.lowercase(Locale.ROOT)
        val title = section.title.lowercase(Locale.ROOT)
        return "ongoing" in id || "latest" in id || "выходят" in title || "онгоинг" in title || "свежие" in title
    }

    internal fun normalizeScreensaverTitle(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{Nd}]+"), " ")
            .trim()
}
