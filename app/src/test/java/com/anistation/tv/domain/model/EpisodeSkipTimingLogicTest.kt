package com.anistation.tv.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeSkipTimingLogicTest {

    private fun ep(
        id: String,
        num: Double = 1.0,
        label: String = num.toInt().toString(),
        durationSec: Int? = 1440,
        opStart: Int? = null,
        opEnd: Int? = null,
        edStart: Int? = null,
        edEnd: Int? = null,
        translation: String = "AniDUB",
        player: String = "Kodik",
        providerId: String? = "yummy",
        iframeUrl: String? = null,
    ) = EpisodeSource(
        id = id,
        numberSort = num,
        numberLabel = label,
        durationSec = durationSec,
        openingStartSec = opStart,
        openingEndSec = opEnd,
        endingStartSec = edStart,
        endingEndSec = edEnd,
        translationName = translation,
        playerName = player,
        sourceProviderId = providerId,
        iframeUrl = iframeUrl,
    )

    private fun group(
        id: String,
        translation: String,
        player: String,
        providerId: String?,
        vararg episodes: EpisodeSource,
    ) = EpisodeGroup(
        id = id,
        translationName = translation,
        playerName = player,
        episodes = episodes.toList(),
        sourceProviderId = providerId,
    )

    @Test
    fun nativeTimingsAlwaysWinOverFallbacks() {
        val activeEp = ep("active", opStart = 10, opEnd = 100, edStart = 1320, edEnd = 1410)
        val activeGroup = group("g1", "AniDUB", "Kodik", "yummy", activeEp)
        val libriaGroup = group(
            "g2",
            "AniLibria",
            "Прямой HLS",
            "anilibria",
            ep("lib1", opStart = 20, opEnd = 110, edStart = 1300, edEnd = 1390, translation = "AniLibria", player = "Прямой HLS", providerId = "anilibria"),
        )
        val remoteBundle = RemoteSkipTimingBundle(
            aniboom = AniboomSkipTimings(openingStartSec = 30, openingEndSec = 120, endingStartSec = 1290, endingEndSec = 1380, durationSec = 1440),
            aniSkipSegments = listOf(
                AniSkipSegment("op", 40, 130, 1440),
                AniSkipSegment("ed", 1280, 1370, 1440),
            ),
        )

        val resolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = activeEp,
            allGroups = listOf(activeGroup, libriaGroup),
            remoteBundle = remoteBundle,
            actualDurationSec = 1440,
        )

        assertEquals(10, resolved.openingStartSec)
        assertEquals(100, resolved.openingEndSec)
        assertEquals(SkipTimingSource.NATIVE, resolved.openingSource)
        assertEquals(1320, resolved.endingStartSec)
        assertEquals(1410, resolved.endingEndSec)
        assertEquals(SkipTimingSource.NATIVE, resolved.endingSource)
    }

    @Test
    fun mergesOpeningAndEndingIndependentlyAcrossCascade() {
        // Active SameBand episode has neither OP nor ED
        val activeEp = ep("sb1", translation = "SameBand", player = "SameBand", providerId = "sameband")
        val activeGroup = group("sb", "SameBand", "SameBand", "sameband", activeEp)

        // AniLibria sibling has only OP, no ED
        val libriaEp = ep("lib1", opStart = 65, opEnd = 155, edStart = null, edEnd = null, translation = "AniLibria", player = "Прямой HLS", providerId = "anilibria")
        val libriaGroup = group("lib", "AniLibria", "Прямой HLS", "anilibria", libriaEp)

        // AniSkip has both OP and ED -> should only fill missing ED while keeping AniLibria OP
        val remoteBundle = RemoteSkipTimingBundle(
            aniSkipSegments = listOf(
                AniSkipSegment("op", 70, 160, 1440),
                AniSkipSegment("ed", 1310, 1400, 1440),
            ),
        )

        val resolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = activeEp,
            allGroups = listOf(activeGroup, libriaGroup),
            remoteBundle = remoteBundle,
            actualDurationSec = 1440,
        )

        assertEquals(65, resolved.openingStartSec)
        assertEquals(155, resolved.openingEndSec)
        assertEquals(SkipTimingSource.ANILIBRIA, resolved.openingSource)
        assertEquals(1310, resolved.endingStartSec)
        assertEquals(1400, resolved.endingEndSec)
        assertEquals(SkipTimingSource.ANISKIP, resolved.endingSource)
    }

    @Test
    fun siblingRankingPrefersSameDubbingThenSameProviderThenAniLibria() {
        val activeEp = ep("a1", translation = "AniLibria", player = "Kodik", providerId = "yummy")
        val activeGroup = group("g_active", "AniLibria", "Kodik", "yummy", activeEp)

        val sameDubGroup = group(
            "g_same_dub",
            "AniLibria",
            "Прямой HLS",
            "anilibria",
            ep("d1", opStart = 12, opEnd = 102, translation = "AniLibria", player = "Прямой HLS", providerId = "anilibria"),
        )
        val samePlayerGroup = group(
            "g_same_player",
            "AniDUB",
            "Kodik",
            "yummy",
            ep("d2", opStart = 22, opEnd = 112, edStart = 1340, edEnd = 1430, translation = "AniDUB", player = "Kodik", providerId = "yummy"),
        )

        val resolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = activeEp,
            allGroups = listOf(activeGroup, samePlayerGroup, sameDubGroup),
            actualDurationSec = 1440,
        )

        // Opening should come from same dubbing (AniLibria), ending from same player (Kodik/AniDUB)
        assertEquals(12, resolved.openingStartSec)
        assertEquals(SkipTimingSource.SIBLING_SAME_DUB, resolved.openingSource)
        assertEquals(1340, resolved.endingStartSec)
        assertEquals(SkipTimingSource.SIBLING_SAME_PROVIDER, resolved.endingSource)
    }

    @Test
    fun rejectsMismatchedDurationDonorAndFallsBackToMatchingAniSkipCut() {
        val activeEp = ep("sb1", durationSec = 1436, translation = "SameBand", player = "SameBand", providerId = "sameband")
        val activeGroup = group("sb", "SameBand", "SameBand", "sameband", activeEp)

        // Donor is a 48-minute special cut (2880s) -> must be rejected for 1436s video
        val badSiblingGroup = group(
            "lib",
            "AniLibria",
            "Прямой HLS",
            "anilibria",
            ep("lib1", durationSec = 2880, opStart = 100, opEnd = 190, edStart = 2700, edEnd = 2790, translation = "AniLibria", player = "Прямой HLS", providerId = "anilibria"),
        )

        // AniSkip returns two cuts: 1500s (diff 64s -> rejected) and 1436s (exact match!)
        val remoteBundle = RemoteSkipTimingBundle(
            aniSkipSegments = listOf(
                AniSkipSegment("op", 29, 119, episodeLengthSec = 1500),
                AniSkipSegment("ed", 1388, 1500, episodeLengthSec = 1500),
                AniSkipSegment("mixed-op", 0, 134, episodeLengthSec = 1436),
                AniSkipSegment("mixed-ed", 1401, 1435, episodeLengthSec = 1436),
            ),
        )

        val resolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = activeEp,
            allGroups = listOf(activeGroup, badSiblingGroup),
            remoteBundle = remoteBundle,
            actualDurationSec = 1436,
        )

        assertEquals(0, resolved.openingStartSec)
        assertEquals(134, resolved.openingEndSec)
        assertEquals(SkipTimingSource.ANISKIP, resolved.openingSource)
        assertEquals(1401, resolved.endingStartSec)
        assertEquals(1435, resolved.endingEndSec)
        assertEquals(SkipTimingSource.ANISKIP, resolved.endingSource)
    }

    @Test
    fun aniSkipPrefersExactOpEdOverMixedWhenDurationsComparable() {
        val segments = listOf(
            AniSkipSegment("mixed-op", 0, 120, episodeLengthSec = 1440),
            AniSkipSegment("op", 15, 105, episodeLengthSec = 1442),
            AniSkipSegment("mixed-ed", 1310, 1430, episodeLengthSec = 1440),
            AniSkipSegment("ed", 1330, 1420, episodeLengthSec = 1441),
        )

        val resolved = EpisodeSkipTimingLogic.selectAniSkipTimings(
            segments = segments,
            actualDurationSec = 1440,
        )

        assertEquals(15, resolved.openingStartSec)
        assertEquals(105, resolved.openingEndSec)
        assertEquals(1330, resolved.endingStartSec)
        assertEquals(1420, resolved.endingEndSec)
    }

    @Test
    fun aniboomTakesPrecedenceOverAniSkip() {
        val activeEp = ep("sb1", translation = "SameBand", player = "SameBand", providerId = "sameband")
        val activeGroup = group("sb", "SameBand", "SameBand", "sameband", activeEp)

        val bundle = RemoteSkipTimingBundle(
            aniboom = AniboomSkipTimings(
                openingStartSec = 50,
                openingEndSec = 140,
                endingStartSec = null,
                endingEndSec = null,
                durationSec = 1442,
            ),
            aniSkipSegments = listOf(
                AniSkipSegment("op", 55, 145, 1440),
                AniSkipSegment("ed", 1320, 1410, 1440),
            ),
        )

        val resolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = activeEp,
            allGroups = listOf(activeGroup),
            remoteBundle = bundle,
            actualDurationSec = 1440,
        )

        assertEquals(50, resolved.openingStartSec)
        assertEquals(140, resolved.openingEndSec)
        assertEquals(SkipTimingSource.ANIBOOM, resolved.openingSource)
        assertEquals(1320, resolved.endingStartSec)
        assertEquals(1410, resolved.endingEndSec)
        assertEquals(SkipTimingSource.ANISKIP, resolved.endingSource)
    }

    @Test
    fun findAniboomFallbackEpisodePrefersSameTranslation() {
        val activeEp = ep("k1", translation = "Студийная Банда", player = "Kodik", providerId = "yummy")
        val activeGroup = group("g_kodik", "Студийная Банда", "Kodik", "yummy", activeEp)

        val otherAniboom = ep(
            "ab_other",
            translation = "AniDUB",
            player = "Aniboom",
            providerId = "animego",
            iframeUrl = "https://aniboom.one/embed/other123",
        )
        val sameDubAniboom = ep(
            "ab_same",
            translation = "Студийная Банда",
            player = "Aniboom",
            providerId = "animego",
            iframeUrl = "https://aniboom.one/embed/same456",
        )
        val allGroups = listOf(
            activeGroup,
            group("g_ab_other", "AniDUB", "Aniboom", "animego", otherAniboom),
            group("g_ab_same", "Студийная Банда", "Aniboom", "animego", sameDubAniboom),
        )

        val found = EpisodeSkipTimingLogic.findAniboomFallbackEpisode(
            activeGroup = activeGroup,
            currentEpisode = activeEp,
            allGroups = allGroups,
            isAniboomUrl = { it.contains("aniboom.one/embed/") },
        )

        assertNotNull(found)
        assertEquals("https://aniboom.one/embed/same456", found!!.iframeUrl)
    }

    @Test
    fun formatDebugSummaryProducesReadableRussianLabel() {
        assertEquals("Нет", ResolvedSkipTimings.EMPTY.formatDebugSummary())

        val sameSrc = ResolvedSkipTimings(
            openingStartSec = 90,
            openingEndSec = 180,
            openingSource = SkipTimingSource.ANILIBRIA,
            endingStartSec = 1325,
            endingEndSec = 1415,
            endingSource = SkipTimingSource.ANILIBRIA,
        )
        assertEquals("OP 1:30–3:00 • ED 22:05–23:35 (AniLibria)", sameSrc.formatDebugSummary())

        val mixedSrc = ResolvedSkipTimings(
            openingStartSec = 28,
            openingEndSec = 118,
            openingSource = SkipTimingSource.ANIBOOM,
            endingStartSec = 1388,
            endingEndSec = null,
            endingSource = SkipTimingSource.ANISKIP,
        )
        assertEquals("OP 0:28–1:58 (Aniboom) • ED 23:08 (AniSkip)", mixedSrc.formatDebugSummary())

        assertTrue(mixedSrc.isComplete)
        assertFalse(ResolvedSkipTimings.EMPTY.hasOpening)
        assertNull(ResolvedSkipTimings.EMPTY.openingSource)
    }
}
