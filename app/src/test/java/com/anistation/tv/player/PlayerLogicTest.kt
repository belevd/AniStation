package com.anistation.tv.player

import com.anistation.tv.domain.model.EpisodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
