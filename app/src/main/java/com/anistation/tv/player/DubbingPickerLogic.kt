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
    val hasDubbingOnlyFilterRow: Boolean get() = showTypeRow || showQualityRow
}

/**
 * Selectable player/balancer source for the currently active dubbing studio
 * (Level 2 in the hierarchy: Озвучка -> Источник потока -> Качество видео).
 */
data class DubbingPlayerSourceOption(
    val groupIndex: Int,
    val playerKey: String,
    val playerLabel: String,
    val qualityBadge: String?,
    val isFullHd: Boolean,
    val episodeCount: Int,
    val isSelected: Boolean,
    val isAutoRecommended: Boolean,
)

/**
 * Single row displayed in the TV dubbing picker.
 *
 * Duplicate tracks for the same translation/studio across players (and across voiceover/dubbing
 * labels of the same studio) are collapsed into one entry whose [primaryGroupIndex] points to the
 * highest-ranked HD player while [memberGroupIndices] tracks all merged backups for selection state,
 * manual stream-source switching, and automatic runtime fallback.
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
    val bucketKey: String = "",
    val affinityScore: Int = 0,
    val isUserPreferred: Boolean = false,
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

    const val AFFINITY_FAVORITE_THRESHOLD = 4
    const val EXPLICIT_CHOICE_WEIGHT = 4
    const val MAX_EXPLICIT_CHOICES_PER_BUCKET = 20
    const val SAVED_PREF_WEIGHT = 3
    const val WATCH_HISTORY_WEIGHT = 2

    private val SUBTITLE_MARKER_REGEX = Regex(
        """субтитр|(?:^|[\s(\[/])суб\.?(?:[\s)\]/.,:-]|$)|\b(?:sub|subs|subtitles?|fansub|subvost)\b""",
        RegexOption.IGNORE_CASE,
    )

    // Exclude "дубляжная" (studio name «ТО Дубляжная») via negative lookahead (?!н)
    private val RUSSIAN_DUBBING_MARKER_REGEX = Regex(
        """дубляж(?!н)|дублир|(?:^|[\s(\[/])дубл\.?(?:[\s)\]/.,:-]|$)""",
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
        """^(?:(?:полный|проф\.?|профессиональный|студийный|русские|рус\.?|любительский)\s+)*(?:озвучка|дубляж(?!н)|дубл\.?|субтитры|суб\.?|оригинал|закадровый|многоголосый|двухголосый|одноголосый|subtitles?|subs?|dubbing|voice)(?:[\s:\-–—.(]+|$)""",
        RegexOption.IGNORE_CASE,
    )

    private val ORG_LEADING_PREFIX_REGEX = Regex(
        """^(?:творческое\s+объединение|то|студия|studio|команда|team)\s+""",
        RegexOption.IGNORE_CASE,
    )

    private val ORG_TRAILING_SUFFIX_REGEX = Regex(
        """\s+(?:studio|студия|project|проджект|team|online|онлайн|voices?|tv|тв|club|клуб|dub|dubbing)$""",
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
        "дубляжная" to "dublyazhnaya",
        "тодубляжная" to "dublyazhnaya",
        "dublyazhnaya" to "dublyazhnaya",
        "freedub" to "freedub",
        "freedubstudio" to "freedub",
        "фридаб" to "freedub",
        "shiroikitsune" to "shiroikitsune",
        "широйкицуне" to "shiroikitsune",
        "kitsune" to "kitsune",
        "kitsunestudio" to "kitsune",
        "кицуне" to "kitsune",
        "комнатадиди" to "komnatadidi",
        "komnatadidi" to "komnatadidi",
        "окане" to "okane",
        "okane" to "okane",
        "rizava" to "rizava",
        "studiorizava" to "rizava",
        "lampstudio" to "lamp",
        "лампстудио" to "lamp",
        "samuraidub" to "samuraidub",
        "rokudub" to "rokudub",
        "winmedia" to "winmedia",
        "haronmedia" to "haronmedia",
        "anifame" to "anifame",
        "anirise" to "anirise",
        "moonwalkers" to "moonwalkers",
        "dubclub" to "dubclub",
        "кладбищетоповыхрелизов" to "ktr",
        "ктр" to "ktr",
        "ktr" to "ktr",
    )

    private val CYRILLIC_TRANSLIT = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d",
        'е' to "e", 'ё' to "e", 'ж' to "zh", 'з' to "z", 'и' to "i",
        'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m", 'н' to "n",
        'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t",
        'у' to "u", 'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch",
        'ш' to "sh", 'щ' to "shch", 'ъ' to "", 'ы' to "y", 'ь' to "",
        'э' to "e", 'ю' to "yu", 'я' to "ya",
    )

    private enum class MergeTrackKind(val key: String) {
        RUSSIAN_AUDIO("ru"),
        SUBTITLES("sub"),
        ORIGINAL("orig"),
        ;

        companion object {
            fun fromDubbingType(type: DubbingType): MergeTrackKind = when (type) {
                DubbingType.SUBTITLES -> SUBTITLES
                DubbingType.ORIGINAL -> ORIGINAL
                DubbingType.VOICEOVER, DubbingType.DUBBING, DubbingType.ALL -> RUSSIAN_AUDIO
            }
        }
    }

    private data class MergeBucketKey(
        val trackKind: MergeTrackKind,
        val studioKey: String,
    ) {
        val serialized: String get() = "${trackKind.key}:$studioKey"
    }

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
     * aliases (AniLibria/AniLiberty, DreamCast/Dream Cast, Студийная Банда/Studio Band, etc.),
     * strips organizational prefixes/suffixes («ТО», «Studio», «Project», «Online»), and transliterates
     * Cyrillic to Latin so unknown studios still deduplicate across sources.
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

        // First check full compact key against explicit synonym dictionary (protects names like "Studio Band")
        val rawCompact = NON_ALNUM_REGEX.replace(cleaned, "")
        if (type == DubbingType.ORIGINAL && rawCompact in GENERIC_ORIGINAL_KEYS) {
            return ""
        }
        STUDIO_SYNONYMS[rawCompact]?.let { return it }

        // Strip common organizational prefixes/suffixes when a meaningful core (>= 3 chars) remains
        var stripped = cleaned
        val withoutPrefix = ORG_LEADING_PREFIX_REGEX.replace(stripped, "").trim()
        if (NON_ALNUM_REGEX.replace(withoutPrefix, "").length >= 3) {
            stripped = withoutPrefix
        }
        val withoutSuffix = ORG_TRAILING_SUFFIX_REGEX.replace(stripped, "").trim()
        if (NON_ALNUM_REGEX.replace(withoutSuffix, "").length >= 3) {
            stripped = withoutSuffix
        }

        val compact = NON_ALNUM_REGEX.replace(stripped, "")
        if (type == DubbingType.ORIGINAL && compact in GENERIC_ORIGINAL_KEYS) {
            return ""
        }
        STUDIO_SYNONYMS[compact]?.let { return it }

        val translit = transliterateCyrillicToLatin(compact)
        return STUDIO_SYNONYMS[translit] ?: translit
    }

    /**
     * Stable canonical bucket key combining track kind (`ru` / `sub` / `orig`) and normalized studio,
     * unifying `Озвучка` and `Дубляж` of the same studio into a single canonical identity.
     */
    fun bucketKeyFor(translationName: String): String {
        val type = classifyDubbingType(translationName)
        val kind = MergeTrackKind.fromDubbingType(type)
        val studioKey = normalizeStudioKey(translationName, type)
        return "${kind.key}:$studioKey"
    }

    /**
     * Aggregates personal dubbing affinity scores from explicit user choices, saved per-anime
     * dubbing preferences, and watch history for the active profile.
     */
    fun computeAffinityScores(
        explicitChoiceCounts: Map<String, Int> = emptyMap(),
        savedPreferenceTranslations: List<Pair<String, String>> = emptyList(), // (animeKey, translationName)
        watchHistoryTranslations: List<Pair<String, String>> = emptyList(), // (animeKey, translationName)
    ): Map<String, Int> {
        val scores = mutableMapOf<String, Int>()

        for ((rawKey, count) in explicitChoiceCounts) {
            val key = rawKey.trim()
            val clampedCount = count.coerceIn(0, MAX_EXPLICIT_CHOICES_PER_BUCKET)
            if (key.isEmpty() || clampedCount <= 0) continue
            scores[key] = (scores[key] ?: 0) + clampedCount * EXPLICIT_CHOICE_WEIGHT
        }

        val countedAnimeKeys = mutableSetOf<String>()
        for ((animeKey, translationName) in savedPreferenceTranslations) {
            if (translationName.isBlank()) continue
            val key = bucketKeyFor(translationName)
            scores[key] = (scores[key] ?: 0) + SAVED_PREF_WEIGHT
            if (animeKey.isNotBlank()) countedAnimeKeys.add(animeKey)
        }

        for ((animeKey, translationName) in watchHistoryTranslations) {
            if (translationName.isBlank()) continue
            if (animeKey.isNotBlank() && animeKey in countedAnimeKeys) continue
            val key = bucketKeyFor(translationName)
            scores[key] = (scores[key] ?: 0) + WATCH_HISTORY_WEIGHT
            if (animeKey.isNotBlank()) countedAnimeKeys.add(animeKey)
        }

        return scores
    }

    private fun transliterateCyrillicToLatin(input: String): String {
        if (input.none { it in 'а'..'я' || it == 'ё' }) return input
        val sb = StringBuilder(input.length + 4)
        for (ch in input) {
            val mapped = CYRILLIC_TRANSLIT[ch]
            if (mapped != null) sb.append(mapped) else sb.append(ch)
        }
        return sb.toString()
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

        val distinctBuckets = indexed.map {
            MergeBucketKey(MergeTrackKind.fromDubbingType(it.type), it.studioKey)
        }.distinct().size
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
     * - Unifies `Озвучка` and `Дубляж` of the same studio into a single canonical bucket so a
     *   studio never appears twice just because different balancers disagree on its label.
     * - Deduplicates same-studio tracks within the same player as well, picking the best primary
     *   player by episode coverage & quality (`AniLibria -> CVH -> Aniboom -> SameBand -> Aksor -> Alloha -> Kodik`).
     * - Ranks user-preferred studios (from [affinityScores]) above unknown studios while still
     *   respecting full episode coverage.
     */
    fun buildPickerEntries(
        groups: List<EpisodeGroup>,
        filter: DubbingFilterState = DubbingFilterState(),
        requiredEpisode: EpisodeSource? = null,
        affinityScores: Map<String, Int> = emptyMap(),
    ): List<DubbingPickerEntry> {
        if (groups.isEmpty()) return emptyList()

        val indexedAll = indexGroups(groups, requiredEpisode)
        if (indexedAll.isEmpty()) return emptyList()

        val overallMaxEpisodes = indexedAll.maxOfOrNull { it.group.episodes.size } ?: 0

        if (!filter.isAutoPlayer) {
            val playerFiltered = indexedAll.filter { item ->
                val matchesQuality = filter.quality == DubbingQualityFilter.ALL || item.isFullHd
                val matchesPlayer = item.playerKey == filter.playerKey
                matchesQuality && matchesPlayer
            }
            if (playerFiltered.isEmpty()) return emptyList()

            val perBucket = linkedMapOf<MergeBucketKey, MutableList<IndexedGroup>>()
            for (item in playerFiltered) {
                val bKey = MergeBucketKey(MergeTrackKind.fromDubbingType(item.type), item.studioKey)
                perBucket.getOrPut(bKey) { mutableListOf() }.add(item)
            }

            return perBucket.entries.mapNotNull { (bucketKey, members) ->
                val effectiveType = resolveBucketDubbingType(bucketKey, members)
                if (filter.type != DubbingType.ALL && effectiveType != filter.type && members.none { it.type == filter.type }) {
                    return@mapNotNull null
                }
                val bucketMax = members.maxOfOrNull { it.group.episodes.size } ?: 0
                val ranked = members.sortedWith(memberComparator(bucketMax))
                val primary = ranked.first()
                val score = affinityScores[bucketKey.serialized] ?: 0
                val playerLabel = canonicalPlayerLabel(primary.group.playerName)
                DubbingPickerEntry(
                    id = "raw:${primary.group.id}:${primary.index}",
                    primaryGroupIndex = primary.index,
                    primaryGroup = primary.group,
                    memberGroupIndices = ranked.map { it.index },
                    displayTitle = chooseDisplayTitle(bucketKey, effectiveType, ranked, primary),
                    dubbingType = effectiveType,
                    qualityBadge = primary.qualityBadge,
                    isFullHd = primary.isFullHd,
                    episodeCount = primary.group.episodes.size,
                    playerSummary = playerLabel,
                    backupCount = 0,
                    bucketKey = bucketKey.serialized,
                    affinityScore = score,
                    isUserPreferred = score >= AFFINITY_FAVORITE_THRESHOLD,
                )
            }.sortedWith(entryComparator(overallMaxEpisodes))
        }

        // Group ALL compatible tracks by canonical studio bucket FIRST so voiceover/dubbing
        // labels of the same studio merge cleanly before applying the type & quality filters.
        val allBuckets = linkedMapOf<MergeBucketKey, MutableList<IndexedGroup>>()
        for (item in indexedAll) {
            val key = MergeBucketKey(MergeTrackKind.fromDubbingType(item.type), item.studioKey)
            allBuckets.getOrPut(key) { mutableListOf() }.add(item)
        }

        val entries = allBuckets.entries.mapNotNull { (bucketKey, rawMembers) ->
            val qualityMembers = if (filter.quality == DubbingQualityFilter.HD_1080_PLUS) {
                rawMembers.filter { it.isFullHd }
            } else {
                rawMembers
            }
            if (qualityMembers.isEmpty()) return@mapNotNull null

            val effectiveType = resolveBucketDubbingType(bucketKey, rawMembers)
            if (
                filter.type != DubbingType.ALL &&
                effectiveType != filter.type &&
                qualityMembers.none { it.type == filter.type }
            ) {
                return@mapNotNull null
            }

            // Collapse duplicate groups from the same player within this studio bucket
            val bucketMaxEpisodes = qualityMembers.maxOfOrNull { it.group.episodes.size } ?: 0
            val dedupedByPlayer = deduplicateMembersByPlayer(qualityMembers, bucketMaxEpisodes)
            val rankedMembers = dedupedByPlayer.sortedWith(memberComparator(bucketMaxEpisodes))
            val primary = rankedMembers.first()
            val backupCount = (rankedMembers.size - 1).coerceAtLeast(0)
            val primaryPlayerLabel = canonicalPlayerLabel(primary.group.playerName)
            val playerSummary = if (backupCount > 0) {
                "$primaryPlayerLabel +$backupCount"
            } else {
                primaryPlayerLabel
            }
            val score = affinityScores[bucketKey.serialized] ?: 0

            DubbingPickerEntry(
                id = "merged:${bucketKey.serialized}:${primary.index}",
                primaryGroupIndex = primary.index,
                primaryGroup = primary.group,
                // Keep ranked primary/backup indices first, followed by any duplicate raw indices
                memberGroupIndices = (rankedMembers.map { it.index } + rawMembers.map { it.index }).distinct(),
                displayTitle = chooseDisplayTitle(bucketKey, effectiveType, rankedMembers, primary),
                dubbingType = effectiveType,
                qualityBadge = primary.qualityBadge,
                isFullHd = primary.isFullHd,
                episodeCount = primary.group.episodes.size,
                playerSummary = playerSummary,
                backupCount = backupCount,
                bucketKey = bucketKey.serialized,
                affinityScore = score,
                isUserPreferred = score >= AFFINITY_FAVORITE_THRESHOLD,
            )
        }

        return entries.sortedWith(entryComparator(overallMaxEpisodes))
    }

    /**
     * Returns all distinct player/balancer sources available for the currently active dubbing studio
     * (Level 2 of the choice hierarchy: Озвучка -> Источник потока -> Качество видео).
     */
    fun findAlternativePlayersForActiveGroup(
        groups: List<EpisodeGroup>,
        activeGroupIndex: Int,
        requiredEpisode: EpisodeSource? = null,
    ): List<DubbingPlayerSourceOption> {
        val activeGroup = groups.getOrNull(activeGroupIndex) ?: return emptyList()
        val activeType = classifyDubbingType(activeGroup.translationName)
        val targetBucket = MergeBucketKey(
            trackKind = MergeTrackKind.fromDubbingType(activeType),
            studioKey = normalizeStudioKey(activeGroup.translationName, activeType),
        )

        val indexed = indexGroups(groups, requiredEpisode).filter { item ->
            MergeBucketKey(MergeTrackKind.fromDubbingType(item.type), item.studioKey) == targetBucket
        }
        if (indexed.isEmpty()) return emptyList()

        val bucketMax = indexed.maxOfOrNull { it.group.episodes.size } ?: 0
        val byPlayer = linkedMapOf<String, IndexedGroup>()
        for (item in indexed.sortedWith(memberComparator(bucketMax))) {
            val existing = byPlayer[item.playerKey]
            if (existing == null) {
                byPlayer[item.playerKey] = item
            } else if (item.index == activeGroupIndex && existing.index != activeGroupIndex) {
                // Keep the currently playing index selected if two groups share the same player
                byPlayer[item.playerKey] = item
            }
        }

        val ranked = byPlayer.values.sortedWith(memberComparator(bucketMax))
        val activePlayerKey = canonicalPlayerKey(activeGroup.playerName)
        val autoRecommendedIndex = ranked.firstOrNull()?.index

        return ranked.map { item ->
            DubbingPlayerSourceOption(
                groupIndex = item.index,
                playerKey = item.playerKey,
                playerLabel = canonicalPlayerLabel(item.group.playerName),
                qualityBadge = item.qualityBadge,
                isFullHd = item.isFullHd,
                episodeCount = item.group.episodes.size,
                isSelected = item.index == activeGroupIndex || item.playerKey == activePlayerKey,
                isAutoRecommended = item.index == autoRecommendedIndex,
            )
        }
    }

    /**
     * Picks the best initial group index for a brand-new anime with no per-anime saved preference
     * yet, honoring the user's [savedFilter] and/or personal dubbing [affinityScores].
     *
     * Returns `-1` when neither filter nor user affinity suggests an override.
     */
    fun findDefaultGroupIndexForFilter(
        groups: List<EpisodeGroup>,
        savedFilter: DubbingFilterState,
        affinityScores: Map<String, Int> = emptyMap(),
    ): Int {
        if (groups.isEmpty()) return -1
        val hasAffinity = affinityScores.values.any { it >= AFFINITY_FAVORITE_THRESHOLD }
        if (!savedFilter.hasActiveFilter && !hasAffinity) return -1

        val effective = resolveEffectiveFilter(groups, savedFilter)
        val entries = buildPickerEntries(groups, effective, affinityScores = affinityScores)
        if (entries.isEmpty()) return -1

        if (savedFilter.hasActiveFilter) {
            return entries.firstOrNull { it.episodeCount > 0 }?.primaryGroupIndex ?: -1
        }
        // Only auto-pick by affinity when the user actually has a favored studio present with full coverage
        val overallMax = entries.maxOfOrNull { it.episodeCount } ?: 0
        val topFav = entries.firstOrNull {
            it.isUserPreferred && hasFullCoverage(it.episodeCount, overallMax)
        }
        return topFav?.primaryGroupIndex ?: -1
    }

    private fun resolveBucketDubbingType(
        bucketKey: MergeBucketKey,
        members: List<IndexedGroup>,
    ): DubbingType = when (bucketKey.trackKind) {
        MergeTrackKind.SUBTITLES -> DubbingType.SUBTITLES
        MergeTrackKind.ORIGINAL -> DubbingType.ORIGINAL
        MergeTrackKind.RUSSIAN_AUDIO -> {
            if (members.any { it.type == DubbingType.DUBBING }) {
                DubbingType.DUBBING
            } else {
                DubbingType.VOICEOVER
            }
        }
    }

    private fun deduplicateMembersByPlayer(
        members: List<IndexedGroup>,
        bucketMaxEpisodes: Int,
    ): List<IndexedGroup> {
        if (members.size <= 1) return members
        val sorted = members.sortedWith(memberComparator(bucketMaxEpisodes))
        val byPlayer = linkedMapOf<String, IndexedGroup>()
        for (item in sorted) {
            byPlayer.putIfAbsent(item.playerKey, item)
        }
        return byPlayer.values.toList()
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
            .thenByDescending { it.affinityScore }
            .thenByDescending { if (it.isFullHd) 1 else 0 }
            .thenByDescending { playerPriority(canonicalPlayerKey(it.primaryGroup.playerName)) }
            .thenByDescending { it.episodeCount }
            .thenByDescending { it.backupCount }
            .thenBy { it.primaryGroupIndex }

    private fun chooseDisplayTitle(
        bucketKey: MergeBucketKey,
        effectiveType: DubbingType,
        members: List<IndexedGroup>,
        primary: IndexedGroup,
    ): String {
        if (members.size <= 1) {
            return primary.group.translationName.trim().ifBlank { effectiveType.labelRu }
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
                    when (effectiveType) {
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

        return bestName?.ifBlank { effectiveType.labelRu } ?: effectiveType.labelRu
    }
}
