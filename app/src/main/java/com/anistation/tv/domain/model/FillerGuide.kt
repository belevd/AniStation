package com.anistation.tv.domain.model

import java.util.Locale

/**
 * Local filler episode guide for major long-running shonen anime series.
 *
 * Used by the player to flag filler episodes and optionally skip them during auto-advance.
 */
object FillerGuide {

    private val MOVIE_OR_SPECIAL_MARKERS = listOf(
        "фильм",
        "movie",
        "film",
        "спешл",
        "спэшл",
        "special",
        "ova",
        "ова",
    )

    private val ONE_PIECE_FILLERS: List<IntRange> = listOf(
        54..60,
        98..99,
        102..102,
        131..143,
        196..206,
        220..225,
        279..283,
        291..292,
        303..303,
        317..319,
        326..336,
        382..384,
        406..407,
        426..429,
        457..458,
        492..492,
        542..542,
        575..578,
        590..590,
        626..627,
        747..750,
        780..782,
        895..896,
        907..907,
        1029..1030,
    )

    private val NARUTO_FILLERS: List<IntRange> = listOf(
        26..26,
        97..97,
        101..106,
        136..140,
        143..219,
    )

    private val NARUTO_SHIPPUDEN_FILLERS: List<IntRange> = listOf(
        57..71,
        91..111,
        144..151,
        170..171,
        176..196,
        223..242,
        257..260,
        271..271,
        279..281,
        284..295,
        303..320,
        347..361,
        376..377,
        388..390,
        394..413,
        416..416,
        422..423,
        427..450,
        464..468,
        480..483,
    )

    private val BLEACH_FILLERS: List<IntRange> = listOf(
        33..33,
        50..50,
        64..108,
        128..137,
        147..149,
        168..189,
        204..205,
        213..214,
        227..265,
        287..287,
        298..299,
        303..305,
        311..341,
        355..355,
    )

    /**
     * Returns `true` if local filler metadata is available for the given anime title/aliases.
     */
    fun hasFillerData(
        title: String,
        otherTitles: List<String> = emptyList(),
    ): Boolean = resolveFillerRanges(title, otherTitles) != null

    /**
     * Returns `true` if [episodeNumber] is a known filler episode for the given anime.
     *
     * Fractional or non-positive episode numbers (such as specials like `12.5`) always return `false`.
     */
    fun isFiller(
        title: String,
        otherTitles: List<String> = emptyList(),
        episodeNumber: Double,
    ): Boolean {
        if (!episodeNumber.isFinite() ||
            episodeNumber <= 0.0 ||
            episodeNumber > Int.MAX_VALUE ||
            episodeNumber % 1.0 != 0.0
        ) {
            return false
        }
        val ranges = resolveFillerRanges(title, otherTitles) ?: return false
        val episode = episodeNumber.toInt()
        return ranges.any { episode in it }
    }

    private fun resolveFillerRanges(
        title: String,
        otherTitles: List<String>,
    ): List<IntRange>? {
        val normalizedTitles = buildList(otherTitles.size + 1) {
            val primary = title.trim().lowercase(Locale.ROOT)
            if (primary.isNotEmpty()) add(primary)
            for (other in otherTitles) {
                val trimmed = other.trim().lowercase(Locale.ROOT)
                if (trimmed.isNotEmpty()) add(trimmed)
            }
        }
        if (normalizedTitles.isEmpty()) return null

        if (normalizedTitles.any { t -> MOVIE_OR_SPECIAL_MARKERS.any { marker -> t.contains(marker) } }) {
            return null
        }

        if (normalizedTitles.any {
                it.contains("one piece") || it.contains("ван-пис") || it.contains("ван пис")
            }
        ) {
            return ONE_PIECE_FILLERS
        }

        val isShippuden = normalizedTitles.any {
            it.contains("ураганные") || it.contains("shippuden") || it.contains("shippuuden")
        }
        if (isShippuden) {
            return NARUTO_SHIPPUDEN_FILLERS
        }

        if (normalizedTitles.any { it.contains("наруто") || it.contains("naruto") }) {
            return NARUTO_FILLERS
        }

        val isBleach = normalizedTitles.any { it.contains("блич") || it.contains("bleach") }
        val isBleachTybw = normalizedTitles.any {
            it.contains("тысячелет") || it.contains("thousand") || it.contains("tybw")
        }
        if (isBleach && !isBleachTybw) {
            return BLEACH_FILLERS
        }

        return null
    }
}
