package com.anistation.tv.domain.model

import com.anistation.tv.data.remote.JikanAnimeMetadata
import com.anistation.tv.data.remote.JikanEpisodeMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeMetadataEnricherTest {

    @Test
    fun propagateProviderEpisodeTitles_copiesRussianTitlesAcrossGroupsWithoutOverwritingExisting() {
        val libria = EpisodeGroup(
            id = "libria",
            translationName = "AniLibria",
            playerName = "AniLibria HLS",
            episodes = listOf(
                EpisodeSource("l1", 1.0, "1", title = "Конец путешествия"),
                EpisodeSource("l2", 2.0, "2", title = "Для этого не нужна магия"),
            ),
        )
        val kodik = EpisodeGroup(
            id = "kodik",
            translationName = "SHIZA Project",
            playerName = "Kodik",
            episodes = listOf(
                EpisodeSource("k1", 1.0, "1", title = null),
                EpisodeSource("k2", 2.0, "2", title = "Собственное название"),
            ),
        )

        val result = EpisodeMetadataEnricher.propagateProviderEpisodeTitles(listOf(kodik, libria))
        val enrichedKodik = result[0].episodes
        assertEquals("Конец путешествия", enrichedKodik[0].title)
        assertEquals("Собственное название", enrichedKodik[1].title)
    }

    @Test
    fun applyJikanMetadata_prioritizesRussianTitleOverEnglishAndMergesFillerAndRecapFlags() {
        val jikanMeta = JikanAnimeMetadata(
            malId = 21,
            episodes = listOf(
                JikanEpisodeMeta(number = 1, title = "I'm Luffy!", isFiller = false, isRecap = false),
                JikanEpisodeMeta(number = 2, title = "Enter Zoro", isFiller = false, isRecap = false),
                JikanEpisodeMeta(number = 54, title = "Apis", isFiller = true, isRecap = false),
                JikanEpisodeMeta(number = 100, title = "Flashback", isFiller = false, isRecap = true),
                JikanEpisodeMeta(number = 101, title = "Mixed", isFiller = true, isRecap = true),
            ),
        )

        val input = listOf(
            EpisodeSource("e1", 1.0, "1", title = "Я Луффи!"),
            EpisodeSource("e2", 2.0, "2", title = null),
            EpisodeSource("e54", 54.0, "54", title = null),
            EpisodeSource("e100", 100.0, "100", title = null),
            EpisodeSource("e101", 101.0, "101", title = null),
        )

        val enriched = EpisodeMetadataEnricher.applyJikanMetadataToEpisodes(
            episodes = input,
            metadata = jikanMeta,
            animeTitle = "Ван-Пис",
            otherTitles = listOf("One Piece"),
        )

        // Priority 1 Russian title is preserved; Priority 2 Jikan English title fills missing ones
        assertEquals("Я Луффи!", enriched[0].title)
        assertEquals("Enter Zoro", enriched[1].title)

        // Filler vs Recap distinction
        assertEquals(EpisodeTag.NONE, EpisodeMetadataEnricher.resolveEpisodeTag(enriched[0], "Ван-Пис", listOf("One Piece")))
        val fillerTag = EpisodeMetadataEnricher.resolveEpisodeTag(enriched[2], "Ван-Пис", listOf("One Piece"))
        val recapTag = EpisodeMetadataEnricher.resolveEpisodeTag(enriched[3], "Ван-Пис", listOf("One Piece"))
        val mixedTag = EpisodeMetadataEnricher.resolveEpisodeTag(enriched[4], "Ван-Пис", listOf("One Piece"))

        assertEquals(EpisodeTag.FILLER, fillerTag)
        assertEquals("Филлер", EpisodeMetadataEnricher.formatBadgeLabel(fillerTag))
        assertEquals(" · Филлер", EpisodeMetadataEnricher.formatNextEpisodeWarningSuffix(fillerTag))

        assertEquals(EpisodeTag.RECAP, recapTag)
        assertEquals("Рекап", EpisodeMetadataEnricher.formatBadgeLabel(recapTag))
        assertEquals(" · Рекап", EpisodeMetadataEnricher.formatNextEpisodeWarningSuffix(recapTag))

        // Mixed filler+recap prioritizes "Филлер" label
        assertEquals(EpisodeTag.FILLER_AND_RECAP, mixedTag)
        assertEquals("Филлер", EpisodeMetadataEnricher.formatBadgeLabel(mixedTag))

        // skipFillers skips BOTH fillers and recaps (#45)
        assertTrue(fillerTag.shouldSkipWhenSkipFillersEnabled)
        assertTrue(recapTag.shouldSkipWhenSkipFillersEnabled)
        assertTrue(mixedTag.shouldSkipWhenSkipFillersEnabled)
    }

    @Test
    fun applyJikanMetadata_fallsBackToLocalFillerGuideWhenOfflineOrMissing() {
        val input = listOf(
            EpisodeSource("e53", 53.0, "53"),
            EpisodeSource("e54", 54.0, "54"),
        )

        val enriched = EpisodeMetadataEnricher.applyJikanMetadataToEpisodes(
            episodes = input,
            metadata = null,
            animeTitle = "Ван-Пис",
            otherTitles = listOf("One Piece"),
        )

        assertFalse(enriched[0].isFiller)
        assertTrue(enriched[1].isFiller)
        assertFalse(enriched[1].isRecap)
    }

    @Test
    fun trailerUtils_extractsAndNormalizesYoutubeFormats() {
        assertEquals(
            "https://www.youtube.com/watch?v=S8_YwFLCh4U",
            TrailerUtils.normalizeTrailerUrl("https://youtu.be/S8_YwFLCh4U?si=123"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=S8_YwFLCh4U",
            TrailerUtils.normalizeTrailerUrl("//www.youtube.com/embed/S8_YwFLCh4U?autoplay=1"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=S8_YwFLCh4U",
            TrailerUtils.normalizeTrailerUrl("https://www.youtube.com/watch?v=S8_YwFLCh4U&feature=youtu.be"),
        )
        assertEquals(
            "https://www.youtube.com/watch?v=S8_YwFLCh4U",
            TrailerUtils.normalizeTrailerUrl(null, youtubeId = "S8_YwFLCh4U"),
        )
        assertNull(TrailerUtils.normalizeTrailerUrl("https://example.com/video.mp4"))
        assertNull(TrailerUtils.normalizeTrailerUrl("   "))
    }
}
