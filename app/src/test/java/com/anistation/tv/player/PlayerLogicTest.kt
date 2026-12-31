package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.FillerGuide
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.TimelinePreviewTiles
import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test
    fun findExactEpisodeIndex_matchesExactEpisodeAndNeverFallsBackToNearest() {
        val shortDubEpisodes = listOf(
            episode(1.0, "1"),
            episode(10.0, "10"),
            episode(11.0, "11"),
        )
        val ep154 = episode(154.0, "154")
        assertEquals(-1, PlayerLogic.findExactEpisodeIndex(shortDubEpisodes, ep154))
        assertEquals(-1, PlayerLogic.findExactEpisodeIndex(emptyList(), ep154))

        val fullEpisodes = listOf(
            episode(1.0, "1"),
            episode(154.0, "154"),
            episode(154.5, "OVA 1"),
        )
        assertEquals(1, PlayerLogic.findExactEpisodeIndex(fullEpisodes, ep154))
        assertEquals(1, PlayerLogic.findExactEpisodeIndex(fullEpisodes, episode(154.0, "0154")))
        assertEquals(2, PlayerLogic.findExactEpisodeIndex(fullEpisodes, episode(999.0, "  ova 1 ")))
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

    // region Next-episode stream prefetch (#40)

    @Test
    fun shouldPrefetchNextEpisode_triggersBeforeEndingAndEndWindowOnlyWhenReady() {
        // Too early in 24-minute episode (ending at 1320s -> prefetch at >= 1290s)
        assertFalse(
            PlayerLogic.shouldPrefetchNextEpisode(
                positionSec = 1200,
                durationSec = 1440,
                endingStartSec = 1320,
                hasNextEpisode = true,
                isPlaybackReady = true,
                isWebViewMode = false,
            ),
        )
        // 30s before endingStartSec triggers prefetch
        assertTrue(
            PlayerLogic.shouldPrefetchNextEpisode(
                positionSec = 1290,
                durationSec = 1440,
                endingStartSec = 1320,
                hasNextEpisode = true,
                isPlaybackReady = true,
                isWebViewMode = false,
            ),
        )
        // Without endingStartSec, triggers within 90s of duration end
        assertFalse(
            PlayerLogic.shouldPrefetchNextEpisode(
                positionSec = 1349,
                durationSec = 1440,
                endingStartSec = null,
                hasNextEpisode = true,
                isPlaybackReady = true,
                isWebViewMode = false,
            ),
        )
        assertTrue(
            PlayerLogic.shouldPrefetchNextEpisode(
                positionSec = 1350,
                durationSec = 1440,
                endingStartSec = null,
                hasNextEpisode = true,
                isPlaybackReady = true,
                isWebViewMode = false,
            ),
        )
        // Guarded when no next episode, still resolving, or in WebView mode
        assertFalse(PlayerLogic.shouldPrefetchNextEpisode(1380, 1440, 1320, hasNextEpisode = false, isPlaybackReady = true, isWebViewMode = false))
        assertFalse(PlayerLogic.shouldPrefetchNextEpisode(1380, 1440, 1320, hasNextEpisode = true, isPlaybackReady = false, isWebViewMode = false))
        assertFalse(PlayerLogic.shouldPrefetchNextEpisode(1380, 1440, 1320, hasNextEpisode = true, isPlaybackReady = true, isWebViewMode = true))
    }

    @Test
    fun episodeStreamPrefetcher_cachesOnceAwaitsInFlightHonorsTtlAndInvalidatesOnGroupChange() = runTest {
        var now = 1_000_000L
        var calls = 0
        val ep2 = episode(2.0, "2")
        val ep3 = episode(3.0, "3")
        val directStream = StreamResolution.Direct(
            streams = listOf(VideoStream("1080p", 1080, "https://cdn.example/ep2.m3u8")),
        )

        val prefetcher = EpisodeStreamPrefetcher(
            resolveStream = { _, _ ->
                calls++
                directStream
            },
            ttlMs = 60_000L,
            nowMs = { now },
        )

        // Trigger twice -> executes resolveStream only once
        prefetcher.triggerIfNeeded("yummy", groupIndex = 0, episode = ep2, scope = this)
        testScheduler.advanceUntilIdle()
        prefetcher.triggerIfNeeded("yummy", groupIndex = 0, episode = ep2, scope = this)
        testScheduler.advanceUntilIdle()
        assertEquals(1, calls)
        assertTrue(prefetcher.hasActiveOrCachedFor(0, ep2.id))

        // Consuming returns cached resolution and removes it (single-use)
        val consumed = prefetcher.consumeOrAwait(0, ep2.id)
        assertEquals(directStream, consumed)
        assertNull(prefetcher.consumeOrAwait(0, ep2.id))

        // Expired cache misses cleanly
        prefetcher.triggerIfNeeded("yummy", groupIndex = 0, episode = ep2, scope = this)
        testScheduler.advanceUntilIdle()
        now += 61_000L
        assertNull(prefetcher.consumeOrAwait(0, ep2.id))

        // Changing dubbing group invalidates cached/in-flight prefetch
        prefetcher.triggerIfNeeded("yummy", groupIndex = 0, episode = ep3, scope = this)
        testScheduler.advanceUntilIdle()
        prefetcher.invalidateIfGroupChanged(activeGroupIndex = 1)
        assertFalse(prefetcher.hasActiveOrCachedFor(0, ep3.id))
        assertNull(prefetcher.consumeOrAwait(0, ep3.id))

        // In-flight prefetch is awaited without launching duplicate calls
        val gate = CompletableDeferred<StreamResolution>()
        var inFlightCalls = 0
        val inFlightPrefetcher = EpisodeStreamPrefetcher(
            resolveStream = { _, _ ->
                inFlightCalls++
                gate.await()
            },
        )
        inFlightPrefetcher.triggerIfNeeded("yummy", groupIndex = 0, episode = ep2, scope = this)
        testScheduler.runCurrent()
        assertTrue(inFlightPrefetcher.hasActiveOrCachedFor(0, ep2.id))
        gate.complete(directStream)
        assertEquals(directStream, inFlightPrefetcher.consumeOrAwait(0, ep2.id))
        assertEquals(1, inFlightCalls)

        // Error resolutions are never cached
        val errorPrefetcher = EpisodeStreamPrefetcher(
            resolveStream = { _, _ -> StreamResolution.Error("500") },
        )
        errorPrefetcher.triggerIfNeeded("yummy", groupIndex = 0, episode = ep2, scope = this)
        testScheduler.advanceUntilIdle()
        assertNull(errorPrefetcher.consumeOrAwait(0, ep2.id))
    }

    // endregion

    // region Audio Boost (#42)

    @Test
    fun audioBoostPreset_andControllerManageLifecycleAndUnsupportedDevicesSafely() {
        assertEquals(AudioBoostPreset.OFF, AudioBoostPreset.fromGainDb(0))
        assertEquals(AudioBoostPreset.DB_3, AudioBoostPreset.fromGainDb(3))
        assertEquals(AudioBoostPreset.DB_6, AudioBoostPreset.fromGainDb(6))
        assertEquals(AudioBoostPreset.DB_9, AudioBoostPreset.fromGainDb(9))
        assertEquals(AudioBoostPreset.OFF, AudioBoostPreset.fromGainDb(42))
        assertEquals(600, AudioBoostPreset.DB_6.targetGainMillibels)
        assertEquals(AudioBoostPreset.DB_3, AudioBoostPreset.OFF.next())
        assertEquals(AudioBoostPreset.OFF, AudioBoostPreset.DB_9.next())

        data class FakeHandle(
            val sessionId: Int,
            var gainMb: Int = 0,
            var isBoostEnabled: Boolean = false,
            var released: Boolean = false,
        ) : AudioEnhancerHandle {
            override fun setTargetGain(gainMillibels: Int) {
                gainMb = gainMillibels
            }

            override fun setEnabled(enabled: Boolean) {
                this.isBoostEnabled = enabled
            }

            override fun release() {
                released = true
            }
        }

        val created = mutableListOf<FakeHandle>()
        val controller = AudioBoostController { sid ->
            FakeHandle(sid).also { created.add(it) }
        }

        // Unset session 0 -> no-op, returns true
        assertTrue(controller.apply(audioSessionId = 0, preset = AudioBoostPreset.DB_6))
        assertTrue(created.isEmpty())

        // Valid session applies gain in millibels
        assertTrue(controller.apply(audioSessionId = 10, preset = AudioBoostPreset.DB_6))
        assertEquals(1, created.size)
        assertEquals(600, created[0].gainMb)
        assertTrue(created[0].isBoostEnabled)
        assertTrue(controller.isEffectActive)

        // Updating preset on same session reuses handle without recreating
        assertTrue(controller.apply(audioSessionId = 10, preset = AudioBoostPreset.DB_9))
        assertEquals(1, created.size)
        assertEquals(900, created[0].gainMb)

        // Changing audioSessionId releases old handle and creates new one
        assertTrue(controller.apply(audioSessionId = 25, preset = AudioBoostPreset.DB_3))
        assertTrue(created[0].released)
        assertEquals(2, created.size)
        assertEquals(25, created[1].sessionId)
        assertEquals(300, created[1].gainMb)

        // Turning OFF disables and releases cleanly
        assertTrue(controller.apply(audioSessionId = 25, preset = AudioBoostPreset.OFF))
        assertFalse(created[1].isBoostEnabled)
        assertTrue(created[1].released)
        assertFalse(controller.isEffectActive)

        // Unsupported device throwing exception never crashes
        val failingController = AudioBoostController {
            throw UnsupportedOperationException("No LoudnessEnhancer HAL")
        }
        assertFalse(failingController.apply(audioSessionId = 10, preset = AudioBoostPreset.DB_6))
        assertFalse(failingController.isEffectActive)
        failingController.release()
    }

    // endregion

    // region Debug HUD formatters (#44)

    @Test
    fun debugHudFormatters_normalizeCodecsBitrateFpsBufferPlayerAndCdnHost() {
        assertEquals("1920×1080 (1080p)", PlayerLogic.formatResolutionWithDimensions(1920, 1080))
        assertEquals("3840×2160 (2160p (4K))", PlayerLogic.formatResolutionWithDimensions(3840, 2160))
        assertEquals("—", PlayerLogic.formatResolutionWithDimensions(0, 0))

        assertEquals("H.264", PlayerLogic.formatVideoCodecLabel("video/avc", "avc1.640028"))
        assertEquals("H.265", PlayerLogic.formatVideoCodecLabel("video/hevc", null))
        assertEquals("AV1", PlayerLogic.formatVideoCodecLabel("video/av01", null))
        assertEquals("VP9", PlayerLogic.formatVideoCodecLabel("video/x-vnd.on2.vp9", null))
        assertEquals("AAC", PlayerLogic.formatAudioCodecLabel("audio/mp4a-latm", "mp4a.40.2"))
        assertEquals("Opus", PlayerLogic.formatAudioCodecLabel("audio/opus", null))

        assertEquals("4.5 Мбит/с", PlayerLogic.formatBitrate(4_500_000L))
        assertEquals("320 Кбит/с", PlayerLogic.formatBitrate(320_000L))
        assertEquals("—", PlayerLogic.formatBitrate(0L))

        assertEquals("23.98 fps • drop: 0", PlayerLogic.formatFpsAndDrops(23.976f, 0))
        assertEquals("60 fps • drop: 3", PlayerLogic.formatFpsAndDrops(60.0f, 3))
        assertEquals("— fps • drop: 0", PlayerLogic.formatFpsAndDrops(-1f, 0))

        assertEquals("14.5 с (62%)", PlayerLogic.formatBufferInfo(14_500L, 62))
        assertEquals("cloud.kodik-storage.com", PlayerLogic.extractCdnDomain("https://cloud.kodik-storage.com/hls/master.m3u8?token=abc"))
        assertEquals("—", PlayerLogic.extractCdnDomain(null))

        assertEquals("CVH • HLS", PlayerLogic.formatPlayerExtractor("CVH", isWebViewFallback = false, isDash = false, isHls = true))
        assertEquals("Aksor • DASH", PlayerLogic.formatPlayerExtractor("Aksor", isWebViewFallback = false, isDash = true, isHls = false))
        assertEquals("WebView (iframe)", PlayerLogic.formatPlayerExtractor("Kodik", isWebViewFallback = true, isDash = false, isHls = true))
    }

    @Test
    fun computeSubtitleBottomPaddingFraction_liftsSubtitlesAboveActiveHud() {
        assertEquals(
            0.08f,
            PlayerLogic.computeSubtitleBottomPaddingFraction(
                showControls = false,
                isTimelineFocused = false,
                isQuickSeekVisible = false,
            ),
            0.0001f,
        )
        assertEquals(
            0.24f,
            PlayerLogic.computeSubtitleBottomPaddingFraction(
                showControls = false,
                isTimelineFocused = false,
                isQuickSeekVisible = true,
            ),
            0.0001f,
        )
        assertEquals(
            0.32f,
            PlayerLogic.computeSubtitleBottomPaddingFraction(
                showControls = true,
                isTimelineFocused = false,
                isQuickSeekVisible = false,
            ),
            0.0001f,
        )
        assertEquals(
            0.48f,
            PlayerLogic.computeSubtitleBottomPaddingFraction(
                showControls = true,
                isTimelineFocused = true,
                isQuickSeekVisible = false,
            ),
            0.0001f,
        )
    }

    @Test
    fun shouldShowCinematicPauseScreen_requiresPausedIdleNativeControlsWithNoOverlays() {
        assertTrue(
            PlayerLogic.shouldShowCinematicPauseScreen(
                isPlaying = false,
                isBuffering = false,
                showControls = true,
                isAnyOverlayOpen = false,
                useWebViewFallback = false,
                hasError = false,
                isTimelineFocused = false,
                idleMs = PlayerLogic.PAUSE_SCREEN_IDLE_MS,
            ),
        )
        assertFalse(
            PlayerLogic.shouldShowCinematicPauseScreen(
                isPlaying = false,
                isBuffering = false,
                showControls = true,
                isAnyOverlayOpen = false,
                useWebViewFallback = false,
                hasError = false,
                isTimelineFocused = false,
                idleMs = PlayerLogic.PAUSE_SCREEN_IDLE_MS - 1L,
            ),
        )
        assertFalse(
            PlayerLogic.shouldShowCinematicPauseScreen(
                isPlaying = true,
                isBuffering = false,
                showControls = true,
                isAnyOverlayOpen = false,
                useWebViewFallback = false,
                hasError = false,
                isTimelineFocused = false,
                idleMs = 20_000L,
            ),
        )
        assertFalse(
            PlayerLogic.shouldShowCinematicPauseScreen(
                isPlaying = false,
                isBuffering = false,
                showControls = true,
                isAnyOverlayOpen = true,
                useWebViewFallback = false,
                hasError = false,
                isTimelineFocused = false,
                idleMs = 20_000L,
            ),
        )
        assertFalse(
            PlayerLogic.shouldShowCinematicPauseScreen(
                isPlaying = false,
                isBuffering = false,
                showControls = true,
                isAnyOverlayOpen = false,
                useWebViewFallback = false,
                hasError = false,
                isTimelineFocused = true,
                idleMs = 20_000L,
            ),
        )
    }

    // region opening skip rework

    @Test
    fun normalizeOpeningEpisodeKey_unifiesPaddedLabelsAndHandlesSpecials() {
        assertEquals("1", PlayerLogic.normalizeOpeningEpisodeKey(episode(1.0, "1")))
        assertEquals("1", PlayerLogic.normalizeOpeningEpisodeKey(episode(1.0, "01")))
        assertEquals("12.5", PlayerLogic.normalizeOpeningEpisodeKey(episode(12.5, "12.5 Спешл")))
        assertEquals("ova", PlayerLogic.normalizeOpeningEpisodeKey(episode(0.0, "  OVA ")))
    }

    @Test
    fun shouldAutoSkipOpening_neverSkipsFirstTimeOrSameEpisode_skipsSubsequentEpisodes() {
        // First time opening is shown (no persisted record yet) -> must NOT auto-skip even when enabled
        assertFalse(
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = true,
                alreadySkippedInEpisode = false,
                inOpeningWindow = true,
                openingSeenLoaded = true,
                firstSeenOpeningEpisodeKey = null,
                currentEpisodeKey = "1",
            ),
        )
        // Same episode where opening was first shown (e.g. resumed mid-opening or switched dub) -> still NO auto-skip
        assertFalse(
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = true,
                alreadySkippedInEpisode = false,
                inOpeningWindow = true,
                openingSeenLoaded = true,
                firstSeenOpeningEpisodeKey = "1",
                currentEpisodeKey = "1",
            ),
        )
        // DB state not loaded yet -> wait, do NOT auto-skip prematurely
        assertFalse(
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = true,
                alreadySkippedInEpisode = false,
                inOpeningWindow = true,
                openingSeenLoaded = false,
                firstSeenOpeningEpisodeKey = "1",
                currentEpisodeKey = "2",
            ),
        )
        // Next episode (opening was already shown in ep 1) -> AUTO-SKIP!
        assertTrue(
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = true,
                alreadySkippedInEpisode = false,
                inOpeningWindow = true,
                openingSeenLoaded = true,
                firstSeenOpeningEpisodeKey = "1",
                currentEpisodeKey = "2",
            ),
        )
        // Feature disabled -> never auto-skip
        assertFalse(
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = false,
                alreadySkippedInEpisode = false,
                inOpeningWindow = true,
                openingSeenLoaded = true,
                firstSeenOpeningEpisodeKey = "1",
                currentEpisodeKey = "2",
            ),
        )
        // Already skipped once in this episode (user manually rewound back into opening) -> do not auto-skip again
        assertFalse(
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = true,
                alreadySkippedInEpisode = true,
                inOpeningWindow = true,
                openingSeenLoaded = true,
                firstSeenOpeningEpisodeKey = "1",
                currentEpisodeKey = "2",
            ),
        )
    }

    @Test
    fun resolveSkipOpeningUiState_floatingSevenSecondsThenHiddenUntilControlsOpened() {
        assertEquals(7_000L, PlayerLogic.SKIP_OPENING_VISIBLE_MS)

        // 1. Controls hidden, within first 7s while playing -> visible with progress fill + ticking + OK skips
        val floatingActive = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = false,
            showCinematicPauseScreen = false,
            isTimelineFocused = false,
            isTimelineScrubNearRightEdge = false,
            autoHidden = false,
            isPlaying = true,
            isBuffering = false,
        )
        assertTrue(floatingActive.visible)
        assertTrue(floatingActive.showAutoHideProgress)
        assertTrue(floatingActive.shouldTickAutoHide)
        assertTrue(floatingActive.okKeySkipsWhenControlsHidden)

        // 2. Controls hidden, buffering or paused -> stays visible with progress bar paused
        val floatingPaused = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = false,
            showCinematicPauseScreen = false,
            isTimelineFocused = false,
            isTimelineScrubNearRightEdge = false,
            autoHidden = false,
            isPlaying = false,
            isBuffering = false,
        )
        assertTrue(floatingPaused.visible)
        assertTrue(floatingPaused.showAutoHideProgress)
        assertFalse(floatingPaused.shouldTickAutoHide)
        assertTrue(floatingPaused.okKeySkipsWhenControlsHidden)

        // 3. After 7s elapsed (autoHidden = true) with controls hidden -> hidden and OK opens controls instead of skipping
        val floatingExpired = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = false,
            showCinematicPauseScreen = false,
            isTimelineFocused = false,
            isTimelineScrubNearRightEdge = false,
            autoHidden = true,
            isPlaying = true,
            isBuffering = false,
        )
        assertFalse(floatingExpired.visible)
        assertFalse(floatingExpired.showAutoHideProgress)
        assertFalse(floatingExpired.shouldTickAutoHide)
        assertFalse(floatingExpired.okKeySkipsWhenControlsHidden)

        // 4. User opens player controls menu AFTER 7s elapsed -> button reappears cleanly without auto-hide fill
        val controlsReopened = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = true,
            showCinematicPauseScreen = false,
            isTimelineFocused = false,
            isTimelineScrubNearRightEdge = false,
            autoHidden = true,
            isPlaying = true,
            isBuffering = false,
        )
        assertTrue(controlsReopened.visible)
        assertFalse(controlsReopened.showAutoHideProgress)
        assertFalse(controlsReopened.shouldTickAutoHide)
        assertFalse(controlsReopened.okKeySkipsWhenControlsHidden)

        // 5. Navigating UP onto timeline near start of episode keeps button visible; scrubbing near right edge hides it
        val timelineLeft = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = true,
            showCinematicPauseScreen = false,
            isTimelineFocused = true,
            isTimelineScrubNearRightEdge = false,
            autoHidden = true,
            isPlaying = true,
            isBuffering = false,
        )
        assertTrue(timelineLeft.visible)

        val timelineRight = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = true,
            showCinematicPauseScreen = false,
            isTimelineFocused = true,
            isTimelineScrubNearRightEdge = true,
            autoHidden = true,
            isPlaying = true,
            isBuffering = false,
        )
        assertFalse(timelineRight.visible)

        // 6. Auto-skip active or cinematic pause screen active -> button stays hidden (no flash)
        val autoSkipping = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = true,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = false,
            showCinematicPauseScreen = false,
            isTimelineFocused = false,
            isTimelineScrubNearRightEdge = false,
            autoHidden = false,
            isPlaying = true,
            isBuffering = false,
        )
        assertFalse(autoSkipping.visible)

        val cinematicPause = PlayerLogic.resolveSkipOpeningUiState(
            inOpeningWindow = true,
            openingSeenLoaded = true,
            willAutoSkip = false,
            useWebViewFallback = false,
            isAnyOverlayOpen = false,
            hasError = false,
            showControls = true,
            showCinematicPauseScreen = true,
            isTimelineFocused = false,
            isTimelineScrubNearRightEdge = false,
            autoHidden = false,
            isPlaying = false,
            isBuffering = false,
        )
        assertFalse(cinematicPause.visible)
    }

    // endregion

    // endregion
}
