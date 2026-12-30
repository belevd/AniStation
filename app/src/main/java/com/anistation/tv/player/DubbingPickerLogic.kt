package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource

/**
 * Translation / audio track category for TV dubbing picker filters and duplicate merging.
 */
enum class DubbingType(
    val storedKey: String,
    val labelRu: String,
) {
    ALL("all", "Все"),
    VOICEOVER("voiceover", "Озвучка"),
    DUBBING("dubbing", "Дубляж"),
    SUBTITLES("subtitles", "Субтитры"),
    ORIGINAL("original", "Оригинал"),
    ;

    companion object {
        val concreteTypes: List<DubbingType> = listOf(VOICEOVER, DUBBING, SUBTITLES, ORIGINAL)

        fun fromStored(raw: String?): DubbingType =
            entries.firstOrNull { it.storedKey.equals(raw?.trim(), ignoreCase = true) } ?: ALL
    }
}

/**
 * Video quality filter chip in the dubbing & player picker.
 */
enum class DubbingQualityFilter(
    val storedKey: String,
    val labelRu: String,
) {
    ALL("all", "Все"),
    HD_1080_PLUS("1080p", "1080p+"),
    ;

    companion object {
        fun fromStored(raw: String?): DubbingQualityFilter =
            entries.firstOrNull { it.storedKey.equals(raw?.trim(), ignoreCase = true) } ?: ALL
    }
}

/**
 * Player chip option in the dubbing & player picker.
 */
data class DubbingPlayerOption(
    val key: String,
    val label: String,
) {
    val isAuto: Boolean get() = key == DubbingPickerLogic.PLAYER_AUTO
}

/**
 * Active (or persisted) filter selection for the dubbing & player picker.
 */
data class DubbingFilterState(
    val type: DubbingType = DubbingType.ALL,
    val quality: DubbingQualityFilter = DubbingQualityFilter.ALL,
    val playerKey: String = DubbingPickerLogic.PLAYER_AUTO,
) {
    val isAutoPlayer: Boolean get() = playerKey == DubbingPickerLogic.PLAYER_AUTO

    val hasActiveFilter: Boolean
        get() = type != DubbingType.ALL || quality != DubbingQualityFilter.ALL || !isAutoPlayer
}

/**
 * Available filter chips derived from a title's actual [EpisodeGroup] list so only present
 * categories and players are shown on TV.
 */
data class DubbingAvailableFilters(
    val types: List<DubbingType>,
    val has1080p: Boolean,
    val players: List<DubbingPlayerOption>,
    val hasMergeableDuplicates: Boolean,
) {
    val showTypeRow: Boolean get() = types.size > 2 // ALL + at least 2 concrete types
    val showQualityRow: Boolean get() = has1080p
    val showPlayerRow: Boolean get() = players.size > 2 || hasMergeableDuplicates
    val hasAnyFilterRow: Boolean get() = showTypeRow || showQualityRow || showPlayerRow
}

/**
 * Single row displayed in the TV dubbing & player picker.
 *
 * - In `Авто (лучший)` mode, duplicate tracks for the same translation/studio & [DubbingType]
 *   across players are collapsed into one entry whose [primaryGroupIndex] points to the highest-
 *   ranked player while [memberGroupIndices] tracks all merged backups for selection state & fallback.
 * - When a specific player chip is chosen, each matching [EpisodeGroup] is returned directly without merging.
 */
data class DubbingPickerEntry(
    val id: String,
    val primaryGroupIndex: Int,
    val primaryGroup: EpisodeGroup,
    val memberGroupIndices: List<Int>,
    val displayTitle: String,
    val dubbingType: DubbingType,
    val qualityBadge: String?,
    val isFullHd: Boolean,
    val episodeCount: Int,
    val playerSummary: String,
    val backupCount: Int,
) {
    fun containsGroupIndex(groupIndex: Int): Boolean = groupIndex in memberGroupIndices
}

/**
 * Pure, deterministic classification, synonym normalization, smart duplicate merging, and filtering
 * engine shared by DetailsScreen, AnimePlayerScreen, and runtime auto-fallback.
 */
object DubbingPickerLogic {

    const val PLAYER_AUTO = "auto"
    const val PLAYER_ANILIBRIA = "anilibria"
    const val PLAYER_CVH = "cvh"
    const val PLAYER_ANIBOOM = "aniboom"
    const val PLAYER_SAMEBAND = "sameband"
    const val PLAYER_AKSOR = "aksor"
    const val PLAYER_ALLOHA = "alloha"
    const val PLAYER_KODIK = "kodik"

    val AUTO_PLAYER_OPTION = DubbingPlayerOption(PLAYER_AUTO, "Авто (лучший)")

    private val KNOWN_PLAYER_ORDER = listOf(
        PLAYER_ANILIBRIA,
        PLAYER_CVH,
        PLAYER_ANIBOOM,
        PLAYER_SAMEBAND,
        PLAYER_AKSOR,
        PLAYER_ALLOHA,
        PLAYER_KODIK,
    )

    private val SUBTITLE_MARKER_REGEX = Regex(
        """субтитр|(?:^|[\s(\[/])суб\.?(?:[\s)\]/.,:-]|$)|\b(?:sub|subs|subtitles?|fansub|subvost)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val RUSSIAN_DUBBING_MARKER_REGEX = Regex(
        """дубляж|дублир|(?:^|[\s(\[/])дубл\.?(?:[\s)\]/.,:-]|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val ENGLISH_DUBBING_MARKER_REGEX = Regex(
        """\b(?:full\s+dub|pro\s+dub|dubbing)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val VOICEOVER_PREFIX_CHECK_REGEX = Regex(
        """^\s*озвучка\b""",
        RegexOption.IGNORE_CASE,
    )

    private val ORIGINAL_MARKER_REGEX = Regex(
        """оригинал|без\s+перевода|японск|\b(?:original|raw)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val PAREN_NOISE_REGEX = Regex(
        """\s*\((?:озвучка|дубляж|субтитры|суб\.?|оригинал|многоголосый|двухголосый|одноголосый|закадровый|tv|тв|рус\.?|rus|sub|subs|dub|fandub)\)\s*""",
        RegexOption.IGNORE_CASE,
    )

    private val LEADING_TYPE_PREFIX_REGEX = Regex(
        """^(?:(?:полный|проф\.?|профессиональный|студийный|русские|рус\.?|любительский)\s+)*(?:озвучка|дубляж|дубл\.?|субтитры|суб\.?|оригинал|закадровый|многоголосый|двухголосый|одноголосый|subtitles?|subs?|dubbing|voice)(?:[\s:\-–—.(]+|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val DOMAIN_SUFFIX_REGEX = Regex(
        """\.(?:tv|top|org|ru|online|me|net|com|club)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val DIGIT_CYRILLIC_X_REGEX = Regex("""(\d)х(\d)""")

    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")

    private val STUDIO_SYNONYMS = mapOf(
        "anilibria" to "anilibria",
        "anilibriatv" to "anilibria",
        "aniliberty" to "anilibria",
        "anilibertytop" to "anilibria",
        "анилибрия" to "anilibria",
        "анилибриятв" to "anilibria",
        "анилибрияtv" to "anilibria",
        "анилиберти" to "anilibria",
        "dreamcast" to "dreamcast",
        "дримкаст" to "dreamcast",
        "anidub" to "anidub",
        "anidubonline" to "anidub",
        "анидаб" to "anidub",
        "анидабонлайн" to "anidub",
        "animevost" to "animevost",
        "animevostorg" to "animevost",
        "vost" to "animevost",
        "анимевост" to "animevost",
        "вост" to "animevost",
        "anistar" to "anistar",
        "anistarme" to "anistar",
        "анистар" to "anistar",
        "studioband" to "studioband",
        "студийнаябанда" to "studioband",
        "студбанда" to "studioband",
        "shiza" to "shiza",
        "shizaproject" to "shiza",
        "шиза" to "shiza",
        "шизапроджект" to "shiza",
        "jam" to "jam",
        "jamclub" to "jam",
        "джем" to "jam",
        "джемклаб" to "jam",
        "animaunt" to "animaunt",
        "animaunttv" to "animaunt",
        "анимаунт" to "animaunt",
        "amedia" to "amedia",
        "амедиа" to "amedia",
        "амедиатека" to "amedia",
        "anifilm" to "anifilm",
        "анифильм" to "anifilm",
        "amazingdubbing" to "amazingdubbing",
        "амейзингдубляж" to "amazingdubbing",
        "амазингдубляж" to "amazingdubbing",
        "flarrowfilms" to "flarrowfilms",
        "фларроуфилмс" to "flarrowfilms",
        "флэрроуфилмс" to "flarrowfilms",
        "redheadsound" to "redheadsound",
        "rhs" to "redheadsound",
        "редхедсаунд" to "redheadsound",
        "crunchyroll" to "crunchyroll",
        "кранчиролл" to "crunchyroll",
        "кранчирол" to "crunchyroll",
        "wakanim" to "wakanim",
        "ваканим" to "wakanim",
        "reanimedia" to "reanimedia",
        "реанимедиа" to "reanimedia",
        "animedia" to "animedia",
        "анимедиа" to "animedia",
        "sovetromantica" to "sovetromantica",
        "советромантика" to "sovetromantica",
        "kansai" to "kansai",
        "kansaistudio" to "kansai",
        "кансай" to "kansai",
        "onibaku" to "onibaku",
        "онибаку" to "onibaku",
        "persona99" to "persona99",
        "персона99" to "persona99",
        "2x2" to "2x2",
        "ancord" to "ancord",
        "анкорд" to "ancord",
        "cuba77" to "cuba77",
        "куба77" to "cuba77",
        "onwave" to "onwave",
        "онвейв" to "onwave",
        "tvshows" to "tvshows",
        "твшоус" to "tvshows",
        "newcomers" to "newcomers",
        "ньюкамерс" to "newcomers",
        "fronda" to "fronda",
        "фронда" to "fronda",
        "kazoku" to "kazoku",
        "kazokuproject" to "kazoku",
        "казоку" to "kazoku",
        "youkai" to "youkai",
        "youkaistudio" to "youkai",
        "екай" to "youkai",
        "йокай" to "youkai",
        "deep" to "deep",
        "дип" to "deep",
        "ruanime" to "ruanime",
        "руаниме" to "ruanime",
        "anibaza" to "anibaza",
        "анибаза" to "anibaza",
        "aniplague" to "aniplague",
        "аниплаг" to "aniplague",
        "anilot" to "anilot",
        "анилот" to "anilot",
        "coldfilm" to "coldfilm",
        "колдфилм" to "coldfilm",
    )

    private val GENERIC_ORIGINAL_KEYS = setOf(
        "",
        "оригинал",
        "оригинальная",
        "оригинальнаядорожка",
        "original",
        "raw",
        "японский",
        "японская",
        "японскийоригинал",
        "japanese",
        "jp",
        "jpn",
        "безперевода",
    )

    private data class MergeBucketKey(
        val type: DubbingType,
        val studioKey: String,
    )

    private data class IndexedGroup(
        val index: Int,
        val group: EpisodeGroup,
        val type: DubbingType,
        val studioKey: String,
        val playerKey: String,
        val qualityBadge: String?,
        val isFullHd: Boolean,
    )

    /**
     * Classifies a raw translation name into one of the 4 concrete [DubbingType] buckets:
     * [DubbingType.SUBTITLES], [DubbingType.DUBBING], [DubbingType.ORIGINAL], or [DubbingType.VOICEOVER].
     */
    fun classifyDubbingType(translationName: String): DubbingType {
        val trimmed = translationName.trim()
        if (trimmed.isEmpty()) return DubbingType.ORIGINAL

        val lower = trimmed.lowercase().replace('ё', 'е')
        if (SUBTITLE_MARKER_REGEX.containsMatchIn(lower)) {
            return DubbingType.SUBTITLES
        }
        if (RUSSIAN_DUBBING_MARKER_REGEX.containsMatchIn(lower)) {
            return DubbingType.DUBBING
        }
        if (
            !VOICEOVER_PREFIX_CHECK_REGEX.containsMatchIn(lower) &&
            !lower.contains("amazing dubbing") &&
            ENGLISH_DUBBING_MARKER_REGEX.containsMatchIn(lower)
        ) {
            return DubbingType.DUBBING
        }
        if (ORIGINAL_MARKER_REGEX.containsMatchIn(lower)) {
            return DubbingType.ORIGINAL
        }
        return DubbingType.VOICEOVER
    }

    /**
     * Normalizes a studio/translation label into a canonical comparison key that merges known studio
     * aliases (AniLibria/AniLiberty, DreamCast/Dream Cast, Студийная Банда/Studio Band, etc.).
     */
    fun normalizeStudioKey(raw: String, type: DubbingType = classifyDubbingType(raw)): String {
        var cleaned = raw.trim().lowercase().replace('ё', 'е')
        cleaned = DIGIT_CYRILLIC_X_REGEX.replace(cleaned, "$1x$2")
        cleaned = PAREN_NOISE_REGEX.replace(cleaned, " ").trim()
        cleaned = DOMAIN_SUFFIX_REGEX.replace(cleaned, "")
        // Strip leading type prefixes repeatedly (e.g. "Русские субтитры: ...")
        repeat(2) {
            val next = LEADING_TYPE_PREFIX_REGEX.replace(cleaned, "").trim()
            if (next == cleaned) return@repeat
            cleaned = next
        }
        val compact = NON_ALNUM_REGEX.replace(cleaned, "")
        if (type == DubbingType.ORIGINAL && compact in GENERIC_ORIGINAL_KEYS) {
            return ""
        }
        return STUDIO_SYNONYMS[compact] ?: compact
    }

    /**
     * Maps raw player names from providers into a canonical key (`anilibria`, `cvh`, `aksor`,
     * `alloha`, `kodik`, or a normalized custom key).
     */
    fun canonicalPlayerKey(rawPlayerName: String): String {
        val lower = rawPlayerName.trim().lowercase()
        return when {
            lower.isBlank() -> "other"
            lower.contains("anilibria") || lower.contains("aniliberty") || lower.contains("прямой hls") -> PLAYER_ANILIBRIA
            lower.contains("cvh") || lower.contains("cdnvideohub") -> PLAYER_CVH
            lower.contains("aniboom") -> PLAYER_ANIBOOM
            lower.contains("sameband") -> PLAYER_SAMEBAND
            lower.contains("aksor") -> PLAYER_AKSOR
            lower.contains("alloha") -> PLAYER_ALLOHA
            lower.contains("kodik") -> PLAYER_KODIK
            else -> NON_ALNUM_REGEX.replace(lower, "_").trim('_').ifBlank { "other" }
        }
    }

    /**
     * Compact TV display label for a player chip or badge.
     */
    fun canonicalPlayerLabel(rawPlayerName: String): String = when (canonicalPlayerKey(rawPlayerName)) {
        PLAYER_ANILIBRIA -> "AniLibria"
        PLAYER_CVH -> "CVH"
        PLAYER_ANIBOOM -> "Aniboom"
        PLAYER_SAMEBAND -> "SameBand"
        PLAYER_AKSOR -> "Aksor"
        PLAYER_ALLOHA -> "Alloha"
        PLAYER_KODIK -> "Kodik"
        else -> rawPlayerName.trim().ifBlank { "Плеер" }
    }

    /**
     * Deterministic HD-first player priority:
     * `AniLibria HLS -> CVH -> Aniboom -> SameBand -> Aksor -> Alloha -> Kodik -> Other`.
     */
    fun playerPriority(playerKey: String): Int = when (playerKey) {
        PLAYER_ANILIBRIA -> 500
        PLAYER_CVH -> 450
        PLAYER_ANIBOOM -> 420
        PLAYER_SAMEBAND -> 410
        PLAYER_AKSOR -> 350
        PLAYER_ALLOHA -> 250
        PLAYER_KODIK -> 150
        else -> 50
    }

    /**
     * Resolves a human-readable quality badge (`1080p+`, `1080p`, `720p`, `2K`, `4K`) from
     * explicit hints, direct stream metadata, or known player capabilities.
     */
    fun resolveQualityBadge(group: EpisodeGroup): String? {
        val explicit = group.maxQualityHint?.trim().orEmpty()
        if (explicit.isNotEmpty()) return explicit

        val directMaxRank = group.episodes
            .asSequence()
            .flatMap { it.directStreams.asSequence() }
            .maxOfOrNull { it.qualityRank }
        if (directMaxRank != null && directMaxRank > 0) {
            return when {
                directMaxRank >= 2160 -> "4K"
                directMaxRank >= 1440 -> "2K"
                else -> "${directMaxRank}p"
            }
        }

        return when (canonicalPlayerKey(group.playerName)) {
            PLAYER_ANILIBRIA, PLAYER_ANIBOOM, PLAYER_SAMEBAND -> "1080p"
            PLAYER_CVH, PLAYER_AKSOR -> "1080p+"
            PLAYER_ALLOHA -> "1080p"
            PLAYER_KODIK -> "720p"
            else -> if (group.playerName.contains("vk", ignoreCase = true)) "1080p" else null
        }
    }

    /**
     * Returns `true` when [group] provides 1080p (Full HD) or higher video quality.
     */
    fun isFullHdGroup(group: EpisodeGroup): Boolean {
        val badge = resolveQualityBadge(group)?.lowercase().orEmpty()
        if (badge.isNotEmpty()) {
            return badge.contains("1080") ||
                badge.contains("1440") ||
                badge.contains("2160") ||
                badge.contains("2k") ||
                badge.contains("4k") ||
                badge.contains("fhd") ||
                badge.contains("uhd")
        }
        return false
    }

    /**
     * Returns `true` when [group] contains an episode matching [episode].
     */
    fun groupHasEpisode(group: EpisodeGroup, episode: EpisodeSource): Boolean =
        group.episodes.any { PlayerLogic.isSameEpisode(it, episode) }

    /**
     * Counts how many groups in [groups] contain [episode] (or are non-empty when [episode] is `null`).
     */
    fun countGroupsWithEpisode(
        groups: List<EpisodeGroup>,
        episode: EpisodeSource?,
    ): Int = if (episode == null) {
        groups.count { it.episodes.isNotEmpty() }
    } else {
        groups.count { groupHasEpisode(it, episode) }
    }

    /**
     * Computes which filter chips should be displayed for [groups] (showing only types and players
     * actually present on this title, optionally scoped to groups containing [requiredEpisode]).
     */
    fun computeAvailableFilters(
        groups: List<EpisodeGroup>,
        requiredEpisode: EpisodeSource? = null,
    ): DubbingAvailableFilters {
        val indexed = indexGroups(groups, requiredEpisode)
        val presentTypes = indexed.mapTo(mutableSetOf()) { it.type }
        val orderedTypes = buildList {
            add(DubbingType.ALL)
            DubbingType.concreteTypes.forEach { concrete ->
                if (concrete in presentTypes) add(concrete)
            }
        }

        val has1080p = indexed.any { it.isFullHd }

        val playersByKey = linkedMapOf<String, String>()
        indexed.forEach { item ->
            playersByKey.putIfAbsent(item.playerKey, canonicalPlayerLabel(item.group.playerName))
        }
        val orderedPlayers = buildList {
            add(AUTO_PLAYER_OPTION)
            KNOWN_PLAYER_ORDER.forEach { key ->
                playersByKey[key]?.let { label -> add(DubbingPlayerOption(key, label)) }
            }
            playersByKey.entries
                .filter { (key, _) -> key !in KNOWN_PLAYER_ORDER }
                .sortedBy { it.value.lowercase() }
                .forEach { (key, label) -> add(DubbingPlayerOption(key, label)) }
        }

        val distinctBuckets = indexed.map { MergeBucketKey(it.type, it.studioKey) }.distinct().size
        val hasMergeableDuplicates = distinctBuckets < indexed.size

        return DubbingAvailableFilters(
            types = orderedTypes,
            has1080p = has1080p,
            players = orderedPlayers,
            hasMergeableDuplicates = hasMergeableDuplicates,
        )
    }

    /**
     * Resolves a persisted [savedFilter] against what is actually available on this title so a user
     * never lands on a dead/empty dialog when opening an anime that lacks their saved type, 1080p+,
     * or specific player (while leaving the saved preference untouched in settings).
     */
    fun resolveEffectiveFilter(
        groups: List<EpisodeGroup>,
        savedFilter: DubbingFilterState,
        requiredEpisode: EpisodeSource? = null,
    ): DubbingFilterState {
        val available = computeAvailableFilters(groups, requiredEpisode)
        val effectiveType = if (savedFilter.type in available.types) {
            savedFilter.type
        } else {
            DubbingType.ALL
        }
        val effectiveQuality = if (savedFilter.quality == DubbingQualityFilter.HD_1080_PLUS && available.has1080p) {
            DubbingQualityFilter.HD_1080_PLUS
        } else {
            DubbingQualityFilter.ALL
        }
        val effectivePlayer = if (available.players.any { it.key == savedFilter.playerKey }) {
            savedFilter.playerKey
        } else {
            PLAYER_AUTO
        }
        return DubbingFilterState(
            type = effectiveType,
            quality = effectiveQuality,
            playerKey = effectivePlayer,
        )
    }

    /**
     * Builds the list of [DubbingPickerEntry] rows for the given [groups] and [filter].
     *
     * - Applies [filter.type] and [filter.quality] first.
     * - When `filter.playerKey == PLAYER_AUTO`: merges duplicate translations/studio aliases within
     *   the same [DubbingType], picks the best primary player by episode coverage & quality
     *   (`AniLibria HLS -> CVH -> Aksor -> Alloha -> Kodik`), and formats backup counts (`CVH +3`).
     * - When a specific player chip is selected: returns that player's matching tracks directly
     *   without collapsing.
     */
    fun buildPickerEntries(
        groups: List<EpisodeGroup>,
        filter: DubbingFilterState = DubbingFilterState(),
        requiredEpisode: EpisodeSource? = null,
    ): List<DubbingPickerEntry> {
        if (groups.isEmpty()) return emptyList()

        val filtered = indexGroups(groups, requiredEpisode).filter { item ->
            val matchesType = filter.type == DubbingType.ALL || item.type == filter.type
            val matchesQuality = filter.quality == DubbingQualityFilter.ALL || item.isFullHd
            val matchesPlayer = filter.isAutoPlayer || item.playerKey == filter.playerKey
            matchesType && matchesQuality && matchesPlayer
        }
        if (filtered.isEmpty()) return emptyList()

        val overallMaxEpisodes = filtered.maxOfOrNull { it.group.episodes.size } ?: 0

        if (!filter.isAutoPlayer) {
            return filtered.map { item ->
                val playerLabel = canonicalPlayerLabel(item.group.playerName)
                DubbingPickerEntry(
                    id = "raw:${item.group.id}:${item.index}",
                    primaryGroupIndex = item.index,
                    primaryGroup = item.group,
                    memberGroupIndices = listOf(item.index),
                    displayTitle = item.group.translationName.trim().ifBlank { item.type.labelRu },
                    dubbingType = item.type,
                    qualityBadge = item.qualityBadge,
                    isFullHd = item.isFullHd,
                    episodeCount = item.group.episodes.size,
                    playerSummary = playerLabel,
                    backupCount = 0,
                )
            }
        }

        val buckets = linkedMapOf<MergeBucketKey, MutableList<IndexedGroup>>()
        for (item in filtered) {
            val key = MergeBucketKey(item.type, item.studioKey)
            buckets.getOrPut(key) { mutableListOf() }.add(item)
        }

        val entries = buckets.entries.map { (bucketKey, members) ->
            val bucketMaxEpisodes = members.maxOfOrNull { it.group.episodes.size } ?: 0
            val rankedMembers = members.sortedWith(memberComparator(bucketMaxEpisodes))
            val primary = rankedMembers.first()
            val backupCount = (rankedMembers.size - 1).coerceAtLeast(0)
            val primaryPlayerLabel = canonicalPlayerLabel(primary.group.playerName)
            val playerSummary = if (backupCount > 0) {
                "$primaryPlayerLabel +$backupCount"
            } else {
                primaryPlayerLabel
            }

            DubbingPickerEntry(
                id = "merged:${bucketKey.type.storedKey}:${bucketKey.studioKey}:${primary.index}",
                primaryGroupIndex = primary.index,
                primaryGroup = primary.group,
                memberGroupIndices = rankedMembers.map { it.index },
                displayTitle = chooseDisplayTitle(bucketKey, rankedMembers, primary),
                dubbingType = bucketKey.type,
                qualityBadge = primary.qualityBadge,
                isFullHd = primary.isFullHd,
                episodeCount = primary.group.episodes.size,
                playerSummary = playerSummary,
                backupCount = backupCount,
            )
        }

        return entries.sortedWith(entryComparator(overallMaxEpisodes))
    }

    /**
     * Picks the best initial group index for a brand-new anime with no per-anime saved preference
     * yet, respecting the user's persisted [savedFilter] when it has an active filter.
     *
     * Returns `-1` when no filter is active or no matching group is found.
     */
    fun findDefaultGroupIndexForFilter(
        groups: List<EpisodeGroup>,
        savedFilter: DubbingFilterState,
    ): Int {
        if (groups.isEmpty() || !savedFilter.hasActiveFilter) return -1
        val effective = resolveEffectiveFilter(groups, savedFilter)
        val entries = buildPickerEntries(groups, effective)
        return entries.firstOrNull { it.episodeCount > 0 }?.primaryGroupIndex ?: -1
    }

    private fun indexGroups(
        groups: List<EpisodeGroup>,
        requiredEpisode: EpisodeSource? = null,
    ): List<IndexedGroup> =
        groups.mapIndexedNotNull { idx, group ->
            if (requiredEpisode != null && !groupHasEpisode(group, requiredEpisode)) {
                return@mapIndexedNotNull null
            }
            val type = classifyDubbingType(group.translationName)
            IndexedGroup(
                index = idx,
                group = group,
                type = type,
                studioKey = normalizeStudioKey(group.translationName, type),
                playerKey = canonicalPlayerKey(group.playerName),
                qualityBadge = resolveQualityBadge(group),
                isFullHd = isFullHdGroup(group),
            )
        }

    private fun hasFullCoverage(episodeCount: Int, maxEpisodes: Int): Boolean {
        if (episodeCount <= 0) return false
        if (maxEpisodes <= 0) return true
        return episodeCount * 4 >= maxEpisodes * 3
    }

    private fun memberComparator(bucketMaxEpisodes: Int): Comparator<IndexedGroup> =
        compareByDescending<IndexedGroup> { hasFullCoverage(it.group.episodes.size, bucketMaxEpisodes) }
            .thenByDescending { if (it.isFullHd) 1 else 0 }
            .thenByDescending { playerPriority(it.playerKey) }
            .thenByDescending { it.group.episodes.size }
            .thenBy { it.index }

    private fun entryComparator(overallMaxEpisodes: Int): Comparator<DubbingPickerEntry> =
        compareByDescending<DubbingPickerEntry> { hasFullCoverage(it.episodeCount, overallMaxEpisodes) }
            .thenByDescending { if (it.isFullHd) 1 else 0 }
            .thenByDescending { playerPriority(canonicalPlayerKey(it.primaryGroup.playerName)) }
            .thenByDescending { it.episodeCount }
            .thenByDescending { it.backupCount }
            .thenBy { it.primaryGroupIndex }

    private fun chooseDisplayTitle(
        bucketKey: MergeBucketKey,
        members: List<IndexedGroup>,
        primary: IndexedGroup,
    ): String {
        if (members.size <= 1) {
            return primary.group.translationName.trim().ifBlank { bucketKey.type.labelRu }
        }

        val bestName = members
            .map { it.group.translationName.trim() }
            .filter { it.isNotBlank() }
            .maxWithOrNull(
                compareBy<String> { name ->
                    val lower = name.lowercase()
                    var score = 0
                    // Prefer well-known canonical spellings when aliases merge
                    if (bucketKey.studioKey == "anilibria" && lower.contains("anilibria")) score += 40
                    if (bucketKey.studioKey == "dreamcast" && lower.contains("dreamcast")) score += 20
                    if (bucketKey.studioKey == "studioband" && lower.contains("студийная банда")) score += 20
                    // Prefer clean labels without parenthetical suffixes
                    if (!name.contains('(')) score += 10
                    // Prefer explicit Russian type prefix when present
                    when (bucketKey.type) {
                        DubbingType.VOICEOVER -> if (lower.startsWith("озвучка")) score += 15
                        DubbingType.DUBBING -> if (lower.startsWith("дубляж")) score += 15
                        DubbingType.SUBTITLES -> if (lower.startsWith("субтитр")) score += 15
                        DubbingType.ORIGINAL -> if (lower == "оригинал") score += 25
                        DubbingType.ALL -> Unit
                    }
                    // Mild tie-breaker towards primary group's own title
                    if (name == primary.group.translationName.trim()) score += 5
                    score
                }.thenByDescending { it.length },
            )

        return bestName?.ifBlank { bucketKey.type.labelRu } ?: bucketKey.type.labelRu
    }
}
