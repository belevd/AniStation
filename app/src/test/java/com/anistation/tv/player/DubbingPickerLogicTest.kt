package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DubbingPickerLogicTest {

    private fun makeEpisodes(count: Int, prefix: String = "ep"): List<EpisodeSource> =
        (1..count).map { num ->
            EpisodeSource(
                id = "${prefix}_$num",
                numberSort = num.toDouble(),
                numberLabel = num.toString(),
            )
        }

    private fun makeGroup(
        id: String,
        translation: String,
        player: String,
        episodesCount: Int = 12,
        qualityHint: String? = null,
    ): EpisodeGroup = EpisodeGroup(
        id = id,
        translationName = translation,
        playerName = player,
        episodes = makeEpisodes(episodesCount, id),
        maxQualityHint = qualityHint,
    )

    @Test
    fun classifyDubbingType_distinguishesVoiceoverDubbingSubtitlesAndOriginal() {
        // Voiceovers (including studios with "DUB" or "Dubbing" in their brand names)
        assertEquals(DubbingType.VOICEOVER, DubbingPickerLogic.classifyDubbingType("Озвучка AniLibria"))
        assertEquals(DubbingType.VOICEOVER, DubbingPickerLogic.classifyDubbingType("AniDUB"))
        assertEquals(DubbingType.VOICEOVER, DubbingPickerLogic.classifyDubbingType("Озвучка AniDUB"))
        assertEquals(DubbingType.VOICEOVER, DubbingPickerLogic.classifyDubbingType("Озвучка Amazing Dubbing"))
        assertEquals(DubbingType.VOICEOVER, DubbingPickerLogic.classifyDubbingType("SHIZA Project"))

        // Full dubbing
        assertEquals(DubbingType.DUBBING, DubbingPickerLogic.classifyDubbingType("Дубляж Студийная Банда"))
        assertEquals(DubbingType.DUBBING, DubbingPickerLogic.classifyDubbingType("Полный дубляж Flarrow Films"))
        assertEquals(DubbingType.DUBBING, DubbingPickerLogic.classifyDubbingType("Дубл. Reanimedia"))
        assertEquals(DubbingType.DUBBING, DubbingPickerLogic.classifyDubbingType("Дубляж AniLibria"))

        // Subtitles (takes precedence over "Оригинал + субтитры")
        assertEquals(DubbingType.SUBTITLES, DubbingPickerLogic.classifyDubbingType("Субтитры"))
        assertEquals(DubbingType.SUBTITLES, DubbingPickerLogic.classifyDubbingType("Субтитры Crunchyroll"))
        assertEquals(DubbingType.SUBTITLES, DubbingPickerLogic.classifyDubbingType("Русские субтитры"))
        assertEquals(DubbingType.SUBTITLES, DubbingPickerLogic.classifyDubbingType("Суб. AniLibria"))
        assertEquals(DubbingType.SUBTITLES, DubbingPickerLogic.classifyDubbingType("Оригинал + субтитры"))
        assertEquals(DubbingType.SUBTITLES, DubbingPickerLogic.classifyDubbingType("SubVost"))

        // Original
        assertEquals(DubbingType.ORIGINAL, DubbingPickerLogic.classifyDubbingType("Оригинал"))
        assertEquals(DubbingType.ORIGINAL, DubbingPickerLogic.classifyDubbingType("Оригинал (японский)"))
        assertEquals(DubbingType.ORIGINAL, DubbingPickerLogic.classifyDubbingType("Original"))
        assertEquals(DubbingType.ORIGINAL, DubbingPickerLogic.classifyDubbingType("RAW"))
        assertEquals(DubbingType.ORIGINAL, DubbingPickerLogic.classifyDubbingType(""))
    }

    @Test
    fun normalizeStudioKey_mergesKnownStudioSynonymsAndCleansPrefixes() {
        assertEquals("anilibria", DubbingPickerLogic.normalizeStudioKey("Озвучка AniLibria"))
        assertEquals("anilibria", DubbingPickerLogic.normalizeStudioKey("Озвучка AniLiberty"))
        assertEquals("anilibria", DubbingPickerLogic.normalizeStudioKey("AniLibria.TV"))
        assertEquals("anilibria", DubbingPickerLogic.normalizeStudioKey("АниЛибрия (TV)"))

        assertEquals("dreamcast", DubbingPickerLogic.normalizeStudioKey("Озвучка DreamCast"))
        assertEquals("dreamcast", DubbingPickerLogic.normalizeStudioKey("Озвучка Dream Cast"))
        assertEquals("dreamcast", DubbingPickerLogic.normalizeStudioKey("Дримкаст"))

        assertEquals("studioband", DubbingPickerLogic.normalizeStudioKey("Дубляж Студийная Банда"))
        assertEquals("studioband", DubbingPickerLogic.normalizeStudioKey("Дубляж Studio Band"))

        assertEquals("shiza", DubbingPickerLogic.normalizeStudioKey("SHIZA Project"))
        assertEquals("shiza", DubbingPickerLogic.normalizeStudioKey("Озвучка Шиза"))

        assertEquals("crunchyroll", DubbingPickerLogic.normalizeStudioKey("Субтитры (Crunchyroll)"))
        assertEquals("crunchyroll", DubbingPickerLogic.normalizeStudioKey("Субтитры Crunchyroll"))

        assertEquals("", DubbingPickerLogic.normalizeStudioKey("Оригинал"))
        assertEquals("", DubbingPickerLogic.normalizeStudioKey("Оригинал (японский)"))
    }

    @Test
    fun buildPickerEntries_autoModeMergesDuplicatesPicksBestPlayerAndSeparatesTypes() {
        val groups = listOf(
            // Same studio (AniLibria / AniLiberty) across 4 players -> should merge into 1 VOICEOVER row with CVH +3
            makeGroup("kodik_libria", "Озвучка AniLibria", "Kodik", 24, "720p"),
            makeGroup("alloha_libria", "Озвучка AniLibria", "Alloha", 24, "1080p"),
            makeGroup("aksor_libria", "Озвучка AniLibria.TV", "Aksor", 24, "1080p+"),
            makeGroup("cvh_liberty", "Озвучка AniLiberty", "CVH", 24, "1080p+"),
            // Same studio as DUBBING -> must NOT merge with VOICEOVER!
            makeGroup("cvh_libria_dub", "Дубляж AniLibria", "CVH", 24, "1080p+"),
            // Same studio as SUBTITLES -> must NOT merge with VOICEOVER or DUBBING!
            makeGroup("kodik_libria_sub", "Субтитры AniLibria", "Kodik", 24, "720p"),
            // Dream Cast / DreamCast synonym merge with AniLibria HLS outranking CVH -> Aksor -> Alloha -> Kodik
            makeGroup("kodik_dc", "Озвучка DreamCast", "Kodik", 24, "720p"),
            makeGroup("cvh_dc", "Озвучка Dream Cast", "CVH", 24, "1080p+"),
        )

        val entries = DubbingPickerLogic.buildPickerEntries(groups, DubbingFilterState())
        assertEquals(4, entries.size)

        val libriaVoice = entries.first { it.dubbingType == DubbingType.VOICEOVER && it.displayTitle.contains("AniLibria") }
        assertEquals(3, libriaVoice.primaryGroupIndex) // CVH wins over Aksor/Alloha/Kodik
        assertEquals("CVH +3", libriaVoice.playerSummary)
        assertEquals(3, libriaVoice.backupCount)
        assertEquals("1080p+", libriaVoice.qualityBadge)
        assertTrue(libriaVoice.isFullHd)
        assertTrue(libriaVoice.containsGroupIndex(0)) // Kodik backup recognized as member
        assertTrue(libriaVoice.containsGroupIndex(3)) // CVH primary

        val libriaDub = entries.first { it.dubbingType == DubbingType.DUBBING }
        assertEquals(4, libriaDub.primaryGroupIndex)
        assertEquals("CVH", libriaDub.playerSummary)
        assertEquals(0, libriaDub.backupCount)

        val libriaSub = entries.first { it.dubbingType == DubbingType.SUBTITLES }
        assertEquals(5, libriaSub.primaryGroupIndex)
        assertEquals("Kodik", libriaSub.playerSummary)
        assertFalse(libriaSub.isFullHd)

        val dreamCast = entries.first { it.displayTitle.contains("DreamCast") }
        assertEquals(7, dreamCast.primaryGroupIndex) // CVH beats Kodik
        assertEquals("CVH +1", dreamCast.playerSummary)
    }

    @Test
    fun buildPickerEntries_autoModeHonorsExactPlayerHierarchyAndEpisodeCompleteness() {
        val groups = listOf(
            // All 5 players with full 24 episodes -> AniLibria HLS must win
            makeGroup("kodik", "Озвучка AniLibria", "Kodik", 24, "720p"),
            makeGroup("alloha", "Озвучка AniLibria", "Alloha", 24, "1080p"),
            makeGroup("aksor", "Озвучка AniLibria", "Aksor", 24, "1080p+"),
            makeGroup("cvh", "Озвучка AniLiberty", "CVH", 24, "1080p+"),
            makeGroup("anilibria_hls", "Озвучка AniLibria", "AniLibria HLS", 24, "1080p"),
            // Incomplete 3-episode CVH stub vs full 24-episode Kodik -> Kodik must win!
            makeGroup("cvh_stub", "Озвучка SHIZA Project", "CVH", 3, "1080p+"),
            makeGroup("kodik_full", "Озвучка SHIZA", "Kodik", 24, "720p"),
        )

        val entries = DubbingPickerLogic.buildPickerEntries(groups, DubbingFilterState())
        assertEquals(2, entries.size)

        val libria = entries[0]
        assertEquals(4, libria.primaryGroupIndex)
        assertEquals("AniLibria +4", libria.playerSummary)
        assertEquals(listOf(4, 3, 2, 1, 0), libria.memberGroupIndices)

        val shiza = entries[1]
        assertEquals(6, shiza.primaryGroupIndex) // Full 24-ep Kodik beats 3-ep CVH stub
        assertEquals(24, shiza.episodeCount)
        assertEquals("Kodik +1", shiza.playerSummary)
    }

    @Test
    fun buildPickerEntries_specificPlayerFilterShowsTracksDirectlyWithoutMerging() {
        val groups = listOf(
            makeGroup("cvh_libria", "Озвучка AniLiberty", "CVH", 24, "1080p+"),
            makeGroup("kodik_libria", "Озвучка AniLibria", "Kodik", 24, "720p"),
            makeGroup("kodik_libria_alt", "Озвучка AniLiberty", "Kodik", 24, "720p"),
            makeGroup("kodik_sub", "Субтитры", "Kodik", 24, "720p"),
        )

        val kodikEntries = DubbingPickerLogic.buildPickerEntries(
            groups = groups,
            filter = DubbingFilterState(playerKey = DubbingPickerLogic.PLAYER_KODIK),
        )
        // All 3 Kodik rows appear directly without collapsing synonyms
        assertEquals(3, kodikEntries.size)
        assertTrue(kodikEntries.all { it.backupCount == 0 && it.playerSummary == "Kodik" })
        assertEquals(listOf(1, 2, 3), kodikEntries.map { it.primaryGroupIndex })
    }

    @Test
    fun computeAvailableFilters_and_resolveEffectiveFilter_showOnlyPresentOptionsAndFallbackSafely() {
        val groups = listOf(
            makeGroup("cvh_voice", "Озвучка AniLibria", "CVH", 12, "1080p+"),
            makeGroup("kodik_sub", "Субтитры", "Kodik", 12, "720p"),
            makeGroup("aksor_voice", "Озвучка AniLibria", "Aksor", 12, "1080p+"),
        )

        val available = DubbingPickerLogic.computeAvailableFilters(groups)
        assertEquals(listOf(DubbingType.ALL, DubbingType.VOICEOVER, DubbingType.SUBTITLES), available.types)
        assertTrue(available.showTypeRow)
        assertTrue(available.has1080p)
        assertTrue(available.showQualityRow)
        assertEquals(
            listOf(
                DubbingPickerLogic.PLAYER_AUTO,
                DubbingPickerLogic.PLAYER_CVH,
                DubbingPickerLogic.PLAYER_AKSOR,
                DubbingPickerLogic.PLAYER_KODIK,
            ),
            available.players.map { it.key },
        )
        assertTrue(available.showPlayerRow)

        // Saved preference for absent DUBBING & Alloha gracefully falls back to ALL & AUTO on this title
        val savedMissing = DubbingFilterState(
            type = DubbingType.DUBBING,
            quality = DubbingQualityFilter.HD_1080_PLUS,
            playerKey = DubbingPickerLogic.PLAYER_ALLOHA,
        )
        val effective = DubbingPickerLogic.resolveEffectiveFilter(groups, savedMissing)
        assertEquals(DubbingType.ALL, effective.type)
        assertEquals(DubbingQualityFilter.HD_1080_PLUS, effective.quality)
        assertEquals(DubbingPickerLogic.PLAYER_AUTO, effective.playerKey)

        // Saved preference for present SUBTITLES auto-selects subtitle group for a brand-new title
        val defaultIdx = DubbingPickerLogic.findDefaultGroupIndexForFilter(
            groups = groups,
            savedFilter = DubbingFilterState(type = DubbingType.SUBTITLES),
        )
        assertEquals(1, defaultIdx)
    }

    @Test
    fun findFallbackEpisodeGroup_respectsTypeSeparationSynonymsAndPlayerPriority() {
        val groups = listOf(
            makeGroup("cvh_dub", "Дубляж Студийная Банда", "CVH", 12, "1080p+"),
            makeGroup("kodik_voice", "Озвучка Студийная Банда", "Kodik", 12, "720p"),
            makeGroup("kodik_dub", "Дубляж Studio Band", "Kodik", 12, "720p"),
            makeGroup("alloha_dub", "Дубляж Студийная Банда", "Alloha", 12, "1080p"),
        )
        val ep3 = groups[0].episodes[2]

        // Failing CVH Дубляж falls back to Alloha Дубляж first (higher priority than Kodik), NOT Озвучка
        val firstBackup = PlayerLogic.findFallbackEpisodeGroup(
            groups = groups,
            failedGroupIndices = setOf(0),
            currentGroupIndex = 0,
            currentEpisode = ep3,
        )
        assertNotNull(firstBackup)
        assertEquals(3, firstBackup!!.first)
        assertEquals(2, firstBackup.second)

        // After Alloha also fails, falls back to Kodik Дубляж (Studio Band synonym)
        val secondBackup = PlayerLogic.findFallbackEpisodeGroup(
            groups = groups,
            failedGroupIndices = setOf(0, 3),
            currentGroupIndex = 3,
            currentEpisode = ep3,
        )
        assertNotNull(secondBackup)
        assertEquals(2, secondBackup!!.first)

        // After all Дубляж backups fail, returns null instead of crossing over into Озвучка
        val noCrossType = PlayerLogic.findFallbackEpisodeGroup(
            groups = groups,
            failedGroupIndices = setOf(0, 3, 2),
            currentGroupIndex = 2,
            currentEpisode = ep3,
        )
        assertNull(noCrossType)
    }

    @Test
    fun requiredEpisodeFiltering_excludesShortDubbingsPreservesOriginalIndicesAndFallbackPlayerInAutoMerge() {
        // One Piece episode 154 scenario:
        // - Some dubbings only have 10 or 11 episodes
        // - AniLibria has 100 episodes on CVH (1080p+) and 200 episodes on Kodik (720p)
        // - Crunchyroll subs has 200 episodes on both CVH (1080p+) and Kodik (720p)
        // - Full dubbing only has 10 episodes on CVH (1080p+)
        val groups = listOf(
            makeGroup("cvh_short_10", "Озвучка Короткая-10", "CVH", 10, "1080p+"),
            makeGroup("kodik_short_11", "Озвучка Короткая-11", "Kodik", 11, "720p"),
            makeGroup("cvh_libria_100", "Озвучка AniLiberty", "CVH", 100, "1080p+"),
            makeGroup("kodik_libria_200", "Озвучка AniLibria", "Kodik", 200, "720p"),
            makeGroup("cvh_sub_200", "Субтитры Crunchyroll", "CVH", 200, "1080p+"),
            makeGroup("kodik_sub_200", "Субтитры Crunchyroll", "Kodik", 200, "720p"),
            makeGroup("cvh_dub_10", "Дубляж Студийная Банда", "CVH", 10, "1080p+"),
        )
        val ep154 = EpisodeSource(id = "op_154", numberSort = 154.0, numberLabel = "154")

        assertEquals(3, DubbingPickerLogic.countGroupsWithEpisode(groups, ep154))

        // Available filters for ep 154 must exclude DUBBING (only had 10 episodes)
        val available = DubbingPickerLogic.computeAvailableFilters(groups, requiredEpisode = ep154)
        assertEquals(listOf(DubbingType.ALL, DubbingType.VOICEOVER, DubbingType.SUBTITLES), available.types)
        assertTrue(available.has1080p)
        assertEquals(
            listOf(DubbingPickerLogic.PLAYER_AUTO, DubbingPickerLogic.PLAYER_CVH, DubbingPickerLogic.PLAYER_KODIK),
            available.players.map { it.key },
        )

        // Saved DUBBING filter safely falls back to ALL when ep 154 has no DUBBING
        val effective = DubbingPickerLogic.resolveEffectiveFilter(
            groups = groups,
            savedFilter = DubbingFilterState(type = DubbingType.DUBBING),
            requiredEpisode = ep154,
        )
        assertEquals(DubbingType.ALL, effective.type)

        // Auto-merged entries for ep 154:
        // - Short dubbings (indices 0, 1, 6) are completely excluded
        // - AniLibria drops 100-ep CVH (index 2) and points directly to 200-ep Kodik (original index 3)
        // - Crunchyroll subs merges CVH (4) + Kodik (5) -> primary index 4 ("CVH +1")
        val entries = DubbingPickerLogic.buildPickerEntries(
            groups = groups,
            filter = DubbingFilterState(),
            requiredEpisode = ep154,
        )
        assertEquals(2, entries.size)

        val subsEntry = entries.first { it.dubbingType == DubbingType.SUBTITLES }
        assertEquals(4, subsEntry.primaryGroupIndex)
        assertEquals(listOf(4, 5), subsEntry.memberGroupIndices)
        assertEquals("CVH +1", subsEntry.playerSummary)

        val libriaEntry = entries.first { it.dubbingType == DubbingType.VOICEOVER }
        assertEquals(3, libriaEntry.primaryGroupIndex)
        assertEquals(listOf(3), libriaEntry.memberGroupIndices)
        assertEquals("Kodik", libriaEntry.playerSummary)
        assertEquals(0, libriaEntry.backupCount)
        assertFalse(libriaEntry.isFullHd)

        // Without requiredEpisode (DetailsScreen), all 5 unique studios remain visible
        val allTitleEntries = DubbingPickerLogic.buildPickerEntries(groups, DubbingFilterState())
        assertEquals(5, allTitleEntries.size)
    }
}
