package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.FillerGuide
import com.anistation.tv.domain.model.TimelinePreviewTiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLogicTest {

    private fun episode(numberSort: Double, numberLabel: String): EpisodeSource = EpisodeSource(
        id = "ep_$numberLabel",
        numberSort = numberSort,
        numberLabel = numberLabel,
    )

    // region isInEndingWindow

    @Test
    fun isInEndingWindow_beforeEnding_returnsFalse() {
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1319,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
    }

    @Test
    fun isInEndingWindow_insideEnding_returnsTrue() {
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1320,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1365,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1409,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
    }

    @Test
    fun isInEndingWindow_afterEndingWithPostCreditsScene_returnsFalse() {
        // Post-credits scene from 1410s to 1440s (endingEndSec is > 5s before durationSec)
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1410,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1425,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
    }

    @Test
    fun isInEndingWindow_endingNearEndOfEpisode_extendsThroughDurationWithoutFlicker() {
        // endingEndSec = 1437 is within 5s of durationSec = 1440
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1437,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1437,
            ),
        )
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1440,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1437,
            ),
        )
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1441,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1437,
            ),
        )
    }

    @Test
    fun isInEndingWindow_nullEndingEndSec_openUntilEpisodeEnd() {
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1319,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = null,
            ),
        )
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1320,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = null,
            ),
        )
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1440,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = null,
            ),
        )
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1441,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = null,
            ),
        )
        // Unknown duration (durationSec <= 0) stays true once endingStartSec is reached
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1500,
                durationSec = 0,
                endingStartSec = 1320,
                endingEndSec = null,
            ),
        )
    }

    @Test
    fun isInEndingWindow_nullEndingStartSec_returnsFalse() {
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1350,
                durationSec = 1440,
                endingStartSec = null,
                endingEndSec = 1440,
            ),
        )
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1350,
                durationSec = 1440,
                endingStartSec = null,
                endingEndSec = null,
            ),
        )
    }

    @Test
    fun isInEndingWindow_zeroAndNegativeValues_handledSafely() {
        // Zero endingStartSec
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 10,
                durationSec = 1440,
                endingStartSec = 0,
                endingEndSec = 90,
            ),
        )
        // Negative endingStartSec
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 10,
                durationSec = 1440,
                endingStartSec = -30,
                endingEndSec = 90,
            ),
        )
        // Negative positionSec
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = -5,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
        // Unknown/negative duration with valid bounded ending
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1350,
                durationSec = -1,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
        assertFalse(
            PlayerLogic.isInEndingWindow(
                positionSec = 1410,
                durationSec = 0,
                endingStartSec = 1320,
                endingEndSec = 1410,
            ),
        )
    }

    // endregion

    // region findMatchingEpisodeIndex

    @Test
    fun findMatchingEpisodeIndex_emptyList_returnsZero() {
        assertEquals(0, PlayerLogic.findMatchingEpisodeIndex(emptyList(), "1", 1.0))
    }

    @Test
    fun findMatchingEpisodeIndex_exactLabelMatch_caseInsensitiveAndTrimmed() {
        val episodes = listOf(
            episode(1.0, "1"),
            episode(2.0, "2"),
            episode(2.5, "OVA 1"),
            episode(3.0, "3"),
        )

        assertEquals(2, PlayerLogic.findMatchingEpisodeIndex(episodes, "  ova 1 ", 99.0))
        assertEquals(1, PlayerLogic.findMatchingEpisodeIndex(episodes, "2", 2.0))
    }

    @Test
    fun findMatchingEpisodeIndex_numericSortMatch_whenLabelsDiffer() {
        val episodes = listOf(
            episode(1.0, "1"),
            episode(2.0, "2"),
            episode(12.5, "12.5 Спешл"),
        )

        // "01" does not match "1" by string, falls back to exact numberSort == 1.0
        assertEquals(0, PlayerLogic.findMatchingEpisodeIndex(episodes, "01", 1.0))
        // "002" matches numberSort == 2.0
        assertEquals(1, PlayerLogic.findMatchingEpisodeIndex(episodes, "002", 2.0))
        // Fractional special episode matches by numberSort == 12.5
        assertEquals(2, PlayerLogic.findMatchingEpisodeIndex(episodes, "12.5", 12.5))
    }

    @Test
    fun findMatchingEpisodeIndex_nearestEpisodeFallback_whenDubHasFewerEpisodes() {
        // One Piece scenario: watching ep 1100 in subs, switching to a dub that only has up to ep 950
        val dubEpisodes = listOf(
            episode(1.0, "1"),
            episode(500.0, "500"),
            episode(950.0, "950"),
        )

        assertEquals(2, PlayerLogic.findMatchingEpisodeIndex(dubEpisodes, "1100", 1100.0))

        // Middle gap scenario: closest to 4.0 among [1, 2, 5, 10] is 5 (delta 1 vs delta 2)
        val sparseEpisodes = listOf(
            episode(1.0, "1"),
            episode(2.0, "2"),
            episode(5.0, "5"),
            episode(10.0, "10"),
        )
        assertEquals(2, PlayerLogic.findMatchingEpisodeIndex(sparseEpisodes, "4", 4.0))
    }

    // endregion

    // region VideoAspectMode

    @Test
    fun videoAspectMode_next_cyclesFitZoomFillFit() {
        assertEquals(VideoAspectMode.ZOOM, VideoAspectMode.FIT.next())
        assertEquals(VideoAspectMode.FILL, VideoAspectMode.ZOOM.next())
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.FILL.next())
    }

    @Test
    fun videoAspectMode_fromStored_mapsKnownValuesAndFallsBackToFit() {
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromStored(0))
        assertEquals(VideoAspectMode.ZOOM, VideoAspectMode.fromStored(1))
        assertEquals(VideoAspectMode.FILL, VideoAspectMode.fromStored(2))

        // Unknown stored values fall back to FIT
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromStored(-1))
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromStored(3))
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromStored(99))
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromStored(Int.MIN_VALUE))
        assertEquals(VideoAspectMode.FIT, VideoAspectMode.fromStored(Int.MAX_VALUE))
    }

    // endregion

    // region completedPositionMsForSkip

    @Test
    fun completedPositionMsForSkip_positiveDuration_returnsDuration() {
        assertEquals(
            1_440_000L,
            PlayerLogic.completedPositionMsForSkip(
                durationMs = 1_440_000L,
                fallbackPositionMs = 1_325_000L,
            ),
        )
    }

    @Test
    fun completedPositionMsForSkip_zeroOrNegativeDuration_returnsFallbackPosition() {
        assertEquals(
            1_325_000L,
            PlayerLogic.completedPositionMsForSkip(
                durationMs = 0L,
                fallbackPositionMs = 1_325_000L,
            ),
        )
        assertEquals(
            900_000L,
            PlayerLogic.completedPositionMsForSkip(
                durationMs = -1L,
                fallbackPositionMs = 900_000L,
            ),
        )
    }

    @Test
    fun isSameEpisode_distinguishesExactMatchFromNearestFallback() {
        val ep1100 = episode(1100.0, "1100")
        val ep1100OtherDub = episode(1100.0, " 1100 ")
        val ep1Padded = episode(1.0, "01")
        val ep1Plain = episode(1.0, "1")
        val ep950 = episode(950.0, "950")

        assertTrue(PlayerLogic.isSameEpisode(ep1100, ep1100OtherDub))
        assertTrue(PlayerLogic.isSameEpisode(ep1Padded, ep1Plain))
        assertFalse(PlayerLogic.isSameEpisode(ep1100, ep950))
    }

    @Test
    fun isInEndingWindow_malformedEndBeforeStart_fallsBackToOpenEnded() {
        assertTrue(
            PlayerLogic.isInEndingWindow(
                positionSec = 1350,
                durationSec = 1440,
                endingStartSec = 1320,
                endingEndSec = 1200,
            ),
        )
    }

    // endregion

    // region FillerGuide

    @Test
    fun fillerGuide_onePiece_matchesRussianAndEnglishTitlesAndRanges() {
        assertTrue(FillerGuide.hasFillerData("Ван-Пис"))
        assertTrue(FillerGuide.hasFillerData("Ван Пис"))
        assertTrue(FillerGuide.hasFillerData("One Piece"))
        assertTrue(FillerGuide.hasFillerData("Большой куш", otherTitles = listOf("One Piece")))

        // Canon episodes
        for (ep in listOf(1.0, 53.0, 61.0, 195.0, 207.0, 1000.0, 1028.0, 1031.0, 1082.0)) {
            assertFalse("Expected One Piece ep $ep to be canon", FillerGuide.isFiller("Ван-Пис", episodeNumber = ep))
            assertFalse("Expected One Piece ep $ep to be canon", FillerGuide.isFiller("One Piece", episodeNumber = ep))
        }

        // Warship Island (54..60), G-8 (196..206), Uta's Past (1029..1030), single-episode fillers
        for (ep in (54..60) + (196..206) + (1029..1030) + listOf(102, 303, 492, 542, 590, 907)) {
            assertTrue("Expected One Piece ep $ep to be filler", FillerGuide.isFiller("Ван-Пис", episodeNumber = ep.toDouble()))
            assertTrue("Expected One Piece ep $ep to be filler", FillerGuide.isFiller("One Piece", episodeNumber = ep.toDouble()))
        }

        // Fractional / non-positive episodes are never marked as filler
        assertFalse(FillerGuide.isFiller("One Piece", episodeNumber = 0.0))
        assertFalse(FillerGuide.isFiller("One Piece", episodeNumber = -54.0))
        assertFalse(FillerGuide.isFiller("One Piece", episodeNumber = 54.5))
        assertFalse(FillerGuide.isFiller("One Piece", episodeNumber = 196.5))
        assertFalse(FillerGuide.isFiller("One Piece", episodeNumber = Double.NaN))
    }

    @Test
    fun fillerGuide_onePiece_excludesMoviesAndSpecials() {
        val movieTitles = listOf(
            "Ван-Пис: Фильм 1",
            "One Piece Movie: Red",
            "Ван-Пис Спешл",
            "One Piece Special: 3D2Y",
        )
        for (movieTitle in movieTitles) {
            assertFalse("Expected no filler data for $movieTitle", FillerGuide.hasFillerData(movieTitle))
            assertFalse("Expected ep 54 not filler for $movieTitle", FillerGuide.isFiller(movieTitle, episodeNumber = 54.0))
        }
        // Movie marker in otherTitles also excludes
        assertFalse(FillerGuide.hasFillerData("Ван-Пис: Золото", otherTitles = listOf("One Piece Film: Gold Movie")))
    }

    @Test
    fun fillerGuide_narutoAndShippuden_distinguishesSeriesAccurately() {
        assertTrue(FillerGuide.hasFillerData("Наруто"))
        assertTrue(FillerGuide.hasFillerData("Naruto"))

        // Original Naruto fillers vs canon
        assertTrue(FillerGuide.isFiller("Наруто", episodeNumber = 26.0))
        assertTrue(FillerGuide.isFiller("Naruto", episodeNumber = 101.0))
        assertTrue(FillerGuide.isFiller("Naruto", episodeNumber = 143.0))
        assertTrue(FillerGuide.isFiller("Naruto", episodeNumber = 219.0))
        assertFalse(FillerGuide.isFiller("Naruto", episodeNumber = 1.0))
        assertFalse(FillerGuide.isFiller("Naruto", episodeNumber = 57.0)) // Shippuden filler, original canon
        assertFalse(FillerGuide.isFiller("Naruto", episodeNumber = 142.0))
        assertFalse(FillerGuide.isFiller("Naruto", episodeNumber = 220.0))

        // Naruto Shippuden (both Russian and English, even when otherTitles includes "Naruto")
        assertTrue(FillerGuide.hasFillerData("Наруто: Ураганные хроники"))
        assertTrue(FillerGuide.hasFillerData("Naruto Shippuden"))
        assertTrue(FillerGuide.hasFillerData("Naruto: Shippuuden", otherTitles = listOf("Naruto")))

        assertTrue(FillerGuide.isFiller("Наруто: Ураганные хроники", episodeNumber = 57.0))
        assertTrue(FillerGuide.isFiller("Naruto Shippuden", episodeNumber = 100.0))
        assertTrue(FillerGuide.isFiller("Naruto: Shippuuden", otherTitles = listOf("Naruto"), episodeNumber = 271.0))
        assertTrue(FillerGuide.isFiller("Naruto Shippuden", episodeNumber = 483.0))
        assertFalse(FillerGuide.isFiller("Naruto Shippuden", episodeNumber = 26.0)) // Original Naruto filler, Shippuden canon
        assertFalse(FillerGuide.isFiller("Naruto Shippuden", episodeNumber = 56.0))
        assertFalse(FillerGuide.isFiller("Naruto Shippuden", episodeNumber = 500.0))
    }

    @Test
    fun fillerGuide_bleach_matchesOriginalAndExcludesTybw() {
        assertTrue(FillerGuide.hasFillerData("Блич"))
        assertTrue(FillerGuide.hasFillerData("Bleach"))

        assertTrue(FillerGuide.isFiller("Блич", episodeNumber = 33.0))
        assertTrue(FillerGuide.isFiller("Bleach", episodeNumber = 64.0))
        assertTrue(FillerGuide.isFiller("Bleach", episodeNumber = 108.0))
        assertTrue(FillerGuide.isFiller("Bleach", episodeNumber = 227.0))
        assertTrue(FillerGuide.isFiller("Блич", episodeNumber = 355.0))
        assertFalse(FillerGuide.isFiller("Bleach", episodeNumber = 1.0))
        assertFalse(FillerGuide.isFiller("Bleach", episodeNumber = 63.0))
        assertFalse(FillerGuide.isFiller("Bleach", episodeNumber = 109.0))
        assertFalse(FillerGuide.isFiller("Bleach", episodeNumber = 366.0))

        // TYBW has no filler ranges
        assertFalse(FillerGuide.hasFillerData("Блич: Тысячелетняя кровавая война"))
        assertFalse(FillerGuide.hasFillerData("Bleach: Thousand-Year Blood War"))
        assertFalse(FillerGuide.isFiller("Bleach: Thousand-Year Blood War", episodeNumber = 33.0))
    }

    @Test
    fun fillerGuide_unknownAnime_returnsFalse() {
        assertFalse(FillerGuide.hasFillerData("Атака титанов", otherTitles = listOf("Attack on Titan")))
        assertFalse(FillerGuide.isFiller("Attack on Titan", episodeNumber = 54.0))
        assertFalse(FillerGuide.hasFillerData(""))
        assertFalse(FillerGuide.isFiller("", episodeNumber = 1.0))
    }

    // endregion

    // region computeAcceleratedSeekStepSec

    @Test
    fun computeAcceleratedSeekStepSec_scalesAcrossBurstCounts() {
        assertEquals(85, PlayerLogic.MANUAL_OPENING_SKIP_SEC)
        assertEquals(900L, PlayerLogic.SEEK_BURST_WINDOW_MS)

        assertEquals(10, PlayerLogic.computeAcceleratedSeekStepSec(0))
        assertEquals(10, PlayerLogic.computeAcceleratedSeekStepSec(1))
        assertEquals(10, PlayerLogic.computeAcceleratedSeekStepSec(2))
        assertEquals(30, PlayerLogic.computeAcceleratedSeekStepSec(3))
        assertEquals(30, PlayerLogic.computeAcceleratedSeekStepSec(5))
        assertEquals(60, PlayerLogic.computeAcceleratedSeekStepSec(6))
        assertEquals(60, PlayerLogic.computeAcceleratedSeekStepSec(10))
    }

    // endregion

    // region findNextPlayableEpisodeIndex

    @Test
    fun findNextPlayableEpisodeIndex_skipFillersDisabled_advancesToImmediateNext() {
        val episodes = listOf(
            episode(195.0, "195"),
            episode(196.0, "196"), // filler
            episode(197.0, "197"), // filler
            episode(207.0, "207"), // canon
        )

        val next = PlayerLogic.findNextPlayableEpisodeIndex(
            episodes = episodes,
            currentIndex = 0,
            skipFillers = false,
        ) { FillerGuide.isFiller("One Piece", episodeNumber = it.numberSort) }

        assertEquals(1, next)
    }

    @Test
    fun findNextPlayableEpisodeIndex_skipFillersEnabled_skipsMultiEpisodeFillerBlock() {
        val episodes = listOf(
            episode(195.0, "195"), // canon
            episode(196.0, "196"), // G-8 filler
            episode(197.0, "197"), // G-8 filler
            episode(206.0, "206"), // G-8 filler
            episode(207.0, "207"), // canon
        )

        val next = PlayerLogic.findNextPlayableEpisodeIndex(
            episodes = episodes,
            currentIndex = 0,
            skipFillers = true,
        ) { FillerGuide.isFiller("One Piece", episodeNumber = it.numberSort) }

        assertEquals(4, next)
    }

    @Test
    fun findNextPlayableEpisodeIndex_allRemainingFillers_returnsNull() {
        val episodes = listOf(
            episode(195.0, "195"), // canon
            episode(196.0, "196"), // filler
            episode(197.0, "197"), // filler
            episode(198.0, "198"), // filler
        )

        val next = PlayerLogic.findNextPlayableEpisodeIndex(
            episodes = episodes,
            currentIndex = 0,
            skipFillers = true,
        ) { FillerGuide.isFiller("One Piece", episodeNumber = it.numberSort) }

        assertNull(next)
    }

    @Test
    fun findNextPlayableEpisodeIndex_lastEpisodeOrEmpty_returnsNull() {
        val episodes = listOf(
            episode(1.0, "1"),
            episode(2.0, "2"),
        )

        assertNull(
            PlayerLogic.findNextPlayableEpisodeIndex(
                episodes = episodes,
                currentIndex = 1,
                skipFillers = false,
            ) { false },
        )
        assertNull(
            PlayerLogic.findNextPlayableEpisodeIndex(
                episodes = episodes,
                currentIndex = 1,
                skipFillers = true,
            ) { false },
        )
        assertNull(
            PlayerLogic.findNextPlayableEpisodeIndex(
                episodes = emptyList(),
                currentIndex = 0,
                skipFillers = true,
            ) { false },
        )
    }

    // endregion

    // region SubtitleSizePreset & SubtitleBgPreset

    @Test
    fun subtitleSizePreset_fromSp_mapsKnownValuesAndFallsBackToMedium() {
        assertEquals(SubtitleSizePreset.SMALL, SubtitleSizePreset.fromSp(18))
        assertEquals(SubtitleSizePreset.MEDIUM, SubtitleSizePreset.fromSp(22))
        assertEquals(SubtitleSizePreset.LARGE, SubtitleSizePreset.fromSp(28))
        assertEquals(SubtitleSizePreset.XLARGE, SubtitleSizePreset.fromSp(34))

        assertEquals(SubtitleSizePreset.MEDIUM, SubtitleSizePreset.fromSp(0))
        assertEquals(SubtitleSizePreset.MEDIUM, SubtitleSizePreset.fromSp(-1))
        assertEquals(SubtitleSizePreset.MEDIUM, SubtitleSizePreset.fromSp(24))
        assertEquals(SubtitleSizePreset.MEDIUM, SubtitleSizePreset.fromSp(99))
    }

    @Test
    fun subtitleBgPreset_fromOpacity_mapsKnownValuesAndFallsBackToSemi() {
        assertEquals(SubtitleBgPreset.NONE, SubtitleBgPreset.fromOpacity(0))
        assertEquals(SubtitleBgPreset.SEMI, SubtitleBgPreset.fromOpacity(65))
        assertEquals(SubtitleBgPreset.SOLID, SubtitleBgPreset.fromOpacity(90))

        assertEquals(SubtitleBgPreset.SEMI, SubtitleBgPreset.fromOpacity(-1))
        assertEquals(SubtitleBgPreset.SEMI, SubtitleBgPreset.fromOpacity(50))
        assertEquals(SubtitleBgPreset.SEMI, SubtitleBgPreset.fromOpacity(100))
    }

    // endregion

    // region findPreferredEpisodeGroupIndex (#26)

    @Test
    fun findPreferredEpisodeGroupIndex_prioritizesGroupIdThenExactPairThenTranslation() {
        val ep = listOf(episode(1.0, "1"))
        val groups = listOf(
            EpisodeGroup("AniLibria::Kodik", "AniLibria", "Kodik", ep),
            EpisodeGroup("Субтитры Манипулятор::Kodik", "Субтитры Манипулятор", "Kodik", ep),
            EpisodeGroup("Субтитры Манипулятор::CVH", "Субтитры Манипулятор", "CVH", ep),
        )

        // Exact groupId match
        assertEquals(
            2,
            PlayerLogic.findPreferredEpisodeGroupIndex(groups, "Субтитры Манипулятор::CVH", "Субтитры Манипулятор", "CVH"),
        )
        // Exact translation + player match without groupId
        assertEquals(
            1,
            PlayerLogic.findPreferredEpisodeGroupIndex(groups, null, "субтитры манипулятор", "kodik"),
        )
        // Fallback to translation match when preferred player disappeared
        assertEquals(
            1,
            PlayerLogic.findPreferredEpisodeGroupIndex(groups, "Субтитры Манипулятор::Alloha", "Субтитры Манипулятор", "Alloha"),
        )
        // Missing dubbing returns -1 so UI falls back gracefully
        assertEquals(
            -1,
            PlayerLogic.findPreferredEpisodeGroupIndex(groups, "Missing::Kodik", "Missing", "Kodik"),
        )
    }

    // endregion

    // region Timeline scrub & preview tile math (#28)

    @Test
    fun resolvePreviewTileCoordinate_mapsPositionsToZeroPaddedSheetsAndGridCells() {
        val tiles = TimelinePreviewTiles(
            pattern = "https://cdn.example/tiles{index}.jpg",
            intervalSec = 5,
            columns = 5,
            rows = 5,
            tileWidthPx = 160,
        )

        val atStart = PlayerLogic.resolvePreviewTileCoordinate(tiles, 0L)!!
        assertEquals(1, atStart.sheetIndex)
        assertEquals("https://cdn.example/tiles0001.jpg", atStart.sheetUrl)
        assertEquals(0, atStart.column)
        assertEquals(0, atStart.row)

        val at10s = PlayerLogic.resolvePreviewTileCoordinate(tiles, 10_000L)!!
        assertEquals(1, at10s.sheetIndex)
        assertEquals(1, at10s.column)
        assertEquals(0, at10s.row)

        // 25th frame (125s) is the bottom-right cell of sheet 1
        val at125s = PlayerLogic.resolvePreviewTileCoordinate(tiles, 125_000L)!!
        assertEquals(1, at125s.sheetIndex)
        assertEquals(4, at125s.column)
        assertEquals(4, at125s.row)

        // 26th frame (130s) wraps cleanly to sheet 2, cell (0, 0)
        val at130s = PlayerLogic.resolvePreviewTileCoordinate(tiles, 130_000L)!!
        assertEquals(2, at130s.sheetIndex)
        assertEquals("https://cdn.example/tiles0002.jpg", at130s.sheetUrl)
        assertEquals(0, at130s.column)
        assertEquals(0, at130s.row)

        // Invalid tiles config returns null safely
        assertNull(
            PlayerLogic.resolvePreviewTileCoordinate(
                tiles.copy(intervalSec = 0),
                10_000L,
            ),
        )
    }

    @Test
    fun computeTimelineScrubStepSec_acceleratesSmoothlyAndClampsShortVideos() {
        assertEquals(5, PlayerLogic.computeTimelineScrubStepSec(1, 1_440_000L))
        assertEquals(10, PlayerLogic.computeTimelineScrubStepSec(5, 1_440_000L))
        assertEquals(30, PlayerLogic.computeTimelineScrubStepSec(12, 1_440_000L))
        assertEquals(60, PlayerLogic.computeTimelineScrubStepSec(20, 1_440_000L))
        // Short clip <= 3 min caps at 10s
        assertEquals(10, PlayerLogic.computeTimelineScrubStepSec(20, 120_000L))
    }

    @Test
    fun timelineUpAndHiddenVerticalDpad_ignoreRepeatsToPreventOscillation() {
        // #35: First DPAD_UP on focused timeline hides controls; repeats or unfocused do not
        assertTrue(PlayerLogic.shouldHideControlsOnTimelineUp(isTimelineFocused = true, repeatCount = 0))
        assertFalse(PlayerLogic.shouldHideControlsOnTimelineUp(isTimelineFocused = true, repeatCount = 1))
        assertFalse(PlayerLogic.shouldHideControlsOnTimelineUp(isTimelineFocused = true, repeatCount = 5))
        assertFalse(PlayerLogic.shouldHideControlsOnTimelineUp(isTimelineFocused = false, repeatCount = 0))

        // Holding Up after hiding controls must not reopen controls on repeat events
        assertTrue(PlayerLogic.shouldOpenControlsOnHiddenVerticalDpad(repeatCount = 0))
        assertFalse(PlayerLogic.shouldOpenControlsOnHiddenVerticalDpad(repeatCount = 1))
        assertFalse(PlayerLogic.shouldOpenControlsOnHiddenVerticalDpad(repeatCount = 4))
    }

    // endregion
}
