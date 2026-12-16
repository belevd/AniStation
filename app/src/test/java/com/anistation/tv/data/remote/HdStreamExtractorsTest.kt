package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.player.PlayerLogic
import com.anistation.tv.player.WebViewStreamSniffer
import com.anistation.tv.player.pickPreferredStream
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HdStreamExtractorsTest {

    private val cvh = CvhStreamExtractor()
    private val aksor = AksorStreamExtractor()

    private fun dummyEpisodes(count: Int, player: String, dub: String): List<EpisodeSource> =
        (1..count).map { ep ->
            EpisodeSource(
                id = "${player}_${dub}_$ep",
                numberSort = ep.toDouble(),
                numberLabel = ep.toString(),
                translationName = dub,
                playerName = player,
            )
        }

    // region CvhStreamExtractor

    @Test
    fun cvh_canHandle_and_parseIframeUrl() {
        val url = "//ru.yummyani.me/iframeCVH.html?dubbing_code=AniLiberty&anime_id=21&episode=1100&dubbing=%D0%9E%D0%B7%D0%B2%D1%83%D1%87%D0%BA%D0%B0+AniLibria"
        assertTrue(cvh.canHandle(url))
        assertTrue(cvh.canHandle("cvh://video/16124664044208"))
        assertFalse(cvh.canHandle("https://kodikplayer.com/season/123/abc/720p"))

        val req = cvh.parseIframeUrl(url)
        assertNotNull(req)
        assertEquals("21", req!!.animeId)
        assertEquals("1100", req.episodeRaw)
        assertEquals("AniLiberty", req.dubbingCode)
        assertEquals("Озвучка AniLibria", req.dubbingLabel)
    }

    @Test
    fun cvh_matchPlaylistItem_matchesAliasesAndSubtitlesAndRejectsWrongDubbing() {
        val playlistJson = """
            {
              "items": [
                {"vkId": "1001", "voiceStudio": "AniLiberty", "voiceType": "Многоголосый", "season": 1, "episode": 1},
                {"vkId": "1002", "voiceStudio": "AniLiberty", "voiceType": "Дубляж", "season": 1, "episode": 1},
                {"vkId": "1003", "voiceStudio": null, "voiceType": "Субтитры", "season": 1, "episode": 1},
                {"vkId": "1004", "voiceStudio": "Dream Cast", "voiceType": "Многоголосый", "season": 1, "episode": 1}
              ]
            }
        """.trimIndent()
        val items = cvh.parsePlaylistResponse(NetworkHelper.json.parseToJsonElement(playlistJson).jsonObject)
        assertEquals(4, items.size)

        // AniLibria alias matches AniLiberty
        val matchedLibria = cvh.matchPlaylistItem(
            items,
            CvhIframeRequest(animeId = "52991", episodeRaw = "1", dubbingCode = "AniLibria", dubbingLabel = "Озвучка AniLibria"),
        )
        assertEquals("1001", matchedLibria?.vkId)

        // Dubbing preference tie-breaker picks Дубляж
        val matchedLibriaDub = cvh.matchPlaylistItem(
            items,
            CvhIframeRequest(animeId = "52991", episodeRaw = "1", dubbingCode = "AniLiberty", dubbingLabel = "Дубляж AniLibria"),
        )
        assertEquals("1002", matchedLibriaDub?.vkId)

        // Subtitles match null-studio Субтитры entry
        val matchedSub = cvh.matchPlaylistItem(
            items,
            CvhIframeRequest(animeId = "21", episodeRaw = "1", dubbingCode = "SubVost", dubbingLabel = "Субтитры SubVost"),
        )
        assertEquals("1003", matchedSub?.vkId)

        // Space-insensitive DreamCast <-> Dream Cast
        val matchedDream = cvh.matchPlaylistItem(
            items,
            CvhIframeRequest(animeId = "52991", episodeRaw = "1", dubbingCode = "DreamCast", dubbingLabel = "Озвучка DreamCast"),
        )
        assertEquals("1004", matchedDream?.vkId)

        // Unknown requested studio returns null instead of playing a wrong voiceover
        val missingStudio = cvh.matchPlaylistItem(
            items,
            CvhIframeRequest(animeId = "52991", episodeRaw = "1", dubbingCode = "UnknownStudioXYZ", dubbingLabel = "Озвучка UnknownStudioXYZ"),
        )
        assertNull(missingStudio)
    }

    @Test
    fun cvh_parseVideoResponse_extracts4k2kAndAdaptive1080pHls() {
        val json4k = """
            {
              "sources": {
                "hlsUrl": "https://vd574.okcdn.ru/video.m3u8?id=1",
                "mpeg4kUrl": "https://vd574.okcdn.ru/4k.mp4",
                "mpeg2kUrl": "https://vd574.okcdn.ru/2k.mp4",
                "mpegFullHdUrl": "https://vd574.okcdn.ru/1080.mp4",
                "mpegHighUrl": "https://vd574.okcdn.ru/720.mp4"
              }
            }
        """.trimIndent()
        val streams4k = cvh.parseVideoResponse(NetworkHelper.json.parseToJsonElement(json4k).jsonObject)
        assertEquals(listOf(2160, 1440, 1080), streams4k.map { it.qualityRank })
        assertEquals("2160p (4K)", streams4k[0].qualityLabel)
        assertFalse(streams4k[0].isHls)
        assertEquals("1440p (2K)", streams4k[1].qualityLabel)
        assertTrue(streams4k[2].isHls)

        // Standard 1080p HLS-only case returns single adaptive HLS stream for ExoPlayer ABR + track list
        val json1080 = """
            {
              "sources": {
                "hlsUrl": "https://vd574.okcdn.ru/video.m3u8?id=2",
                "mpegFullHdUrl": "https://vd574.okcdn.ru/1080.mp4",
                "mpegHighUrl": "https://vd574.okcdn.ru/720.mp4"
              }
            }
        """.trimIndent()
        val streams1080 = cvh.parseVideoResponse(NetworkHelper.json.parseToJsonElement(json1080).jsonObject)
        assertEquals(1, streams1080.size)
        assertEquals(1080, streams1080[0].qualityRank)
        assertTrue(streams1080[0].isHls)

        // MP4 fallback when hlsUrl is absent
        val jsonMp4Only = """
            {
              "sources": {
                "mpegFullHdUrl": "https://vd574.okcdn.ru/1080.mp4",
                "mpegHighUrl": "https://vd574.okcdn.ru/720.mp4",
                "mpegMediumUrl": "https://vd574.okcdn.ru/480.mp4"
              }
            }
        """.trimIndent()
        val streamsMp4 = cvh.parseVideoResponse(NetworkHelper.json.parseToJsonElement(jsonMp4Only).jsonObject)
        assertEquals(listOf(1080, 720, 480), streamsMp4.map { it.qualityRank })
        assertTrue(streamsMp4.none { it.isHls })
    }

    @Test
    fun cvh_buildEpisodeGroups_groupsVoicesWith1080pHintAndSyntheticUrls() {
        val items = listOf(
            CvhPlaylistItem("11", "AniLibria", "Многоголосый", 1, 1.0, "1"),
            CvhPlaylistItem("12", "AniLibria", "Многоголосый", 1, 2.0, "2"),
            CvhPlaylistItem("21", null, "Субтитры", 1, 1.0, "1"),
        )
        val groups = cvh.buildEpisodeGroups(items)
        assertEquals(2, groups.size)
        assertEquals("Озвучка AniLibria", groups[0].translationName)
        assertEquals("CVH", groups[0].playerName)
        assertEquals("1080p+", groups[0].maxQualityHint)
        assertEquals("cvh://video/11", groups[0].episodes[0].iframeUrl)
        assertEquals("Субтитры", groups[1].translationName)
    }

    // endregion

    // region AksorStreamExtractor

    @Test
    fun aksor_extractVideoId_and_parseApiResponse_supportsDash4k2k1080p() {
        val url = "https://player.aksor.tv/video/36c45284528fe5b4f30a39d9f008d1b8"
        assertTrue(aksor.canHandle(url))
        assertEquals("36c45284528fe5b4f30a39d9f008d1b8", aksor.extractVideoId(url))

        val apiJson = """
            {
              "id": "36c45284528fe5b4f30a39d9f008d1b8",
              "qualities": {
                "q720": "https://cdn.example/720.mpd",
                "q1080": "https://cdn.example/1080.mpd",
                "q2k": "https://cdn.example/1440.mpd",
                "q4k": "https://cdn.example/2160.mpd",
                "q360": null
              }
            }
        """.trimIndent()
        val streams = aksor.parseApiResponse(NetworkHelper.json.parseToJsonElement(apiJson).jsonObject)
        assertEquals(listOf(2160, 1440, 1080, 720), streams.map { it.qualityRank })
        assertEquals(listOf("2160p (4K)", "1440p (2K)", "1080p", "720p"), streams.map { it.qualityLabel })
        assertTrue(streams.all { it.isDash && !it.isHls })
    }

    // endregion

    // region HD-first sorting, sniffer ranking, quality selection, and backup fallback

    @Test
    fun sortEpisodeGroupsForQuality_prioritizesHdPlayersWithFullCoverageOverKodik720p() {
        val groups = listOf(
            EpisodeGroup("kodik", "Озвучка AniLibria", "Kodik", dummyEpisodes(28, "Kodik", "Озвучка AniLibria"), "720p"),
            EpisodeGroup("alloha", "Озвучка AniLibria", "Alloha", dummyEpisodes(28, "Alloha", "Озвучка AniLibria"), "1080p"),
            EpisodeGroup("aksor", "Озвучка AniLibria", "Aksor", dummyEpisodes(28, "Aksor", "Озвучка AniLibria"), "1080p+"),
            EpisodeGroup("cvh", "Озвучка AniLibria", "CVH", dummyEpisodes(28, "CVH", "Озвучка AniLibria"), "1080p+"),
            EpisodeGroup("libria", "Озвучка AniLibria", "AniLibria HLS", dummyEpisodes(28, "AniLibria HLS", "Озвучка AniLibria"), "1080p"),
            EpisodeGroup("cvh_stub", "Озвучка Stub", "CVH", dummyEpisodes(2, "CVH", "Озвучка Stub"), "1080p+"),
        )

        val sortedHd = YummyAnimeProvider.sortEpisodeGroupsForQuality(groups, preferredQuality = 2160)
        assertEquals(
            listOf("libria", "cvh", "aksor", "alloha", "kodik", "cvh_stub"),
            sortedHd.map { it.id },
        )

        // When user explicitly caps at 720p, Kodik ranks above CVH/Alloha while keeping AniLibria HLS top
        val sorted720 = YummyAnimeProvider.sortEpisodeGroupsForQuality(groups, preferredQuality = 720)
        assertEquals("libria", sorted720[0].id)
        assertEquals("kodik", sorted720[1].id)
        assertEquals("cvh_stub", sorted720.last().id)
    }

    @Test
    fun mergeDirectCvhGroups_addsMissingSubtitlesAndUpgradesPartialYummyCvhSubsets() {
        val yummyGroups = listOf(
            EpisodeGroup("Озвучка Amedia::CVH", "Озвучка Amedia", "CVH", dummyEpisodes(100, "CVH", "Озвучка Amedia"), "1080p+"),
            EpisodeGroup("Субтитры::Kodik", "Субтитры", "Kodik", dummyEpisodes(1155, "Kodik", "Субтитры"), "720p"),
        )
        val directCvh = listOf(
            EpisodeGroup("Озвучка Amedia::CVH", "Озвучка Amedia", "CVH", dummyEpisodes(1035, "CVH", "Озвучка Amedia"), "1080p+"),
            EpisodeGroup("Субтитры::CVH", "Субтитры", "CVH", dummyEpisodes(1155, "CVH", "Субтитры"), "1080p+"),
        )

        val merged = YummyAnimeProvider.mergeDirectCvhGroups(yummyGroups, directCvh)
        assertEquals(3, merged.size)
        assertEquals(1035, merged.first { it.id == "Озвучка Amedia::CVH" }.episodes.size)
        assertEquals(1155, merged.first { it.id == "Субтитры::CVH" }.episodes.size)
    }

    @Test
    fun webViewSniffer_rankSniffedStreams_prefersMasterAndHighestResolution() {
        val raw = listOf(
            VideoStream("480p", 480, "https://cdn.example/480/index.m3u8", isHls = true),
            VideoStream("720p", 720, "https://cdn.example/720/video.mp4", isHls = false),
            VideoStream("Auto (HD)", 1080, "https://cdn.example/master.m3u8", isHls = true),
            VideoStream("2160p (4K)", 2160, "https://cdn.example/2160/master.m3u8", isHls = true),
        )
        val ranked = WebViewStreamSniffer.rankSniffedStreams(raw)
        assertEquals("https://cdn.example/2160/master.m3u8", ranked[0].url)
        assertEquals("https://cdn.example/master.m3u8", ranked[1].url)
    }

    @Test
    fun pickPreferredStream_selects4k2k1080pAndFormatsLabelsCleanly() {
        val streams = listOf(
            VideoStream("2160p (4K)", 2160, "https://cdn/2160.mpd", isHls = false, isDash = true),
            VideoStream("1440p (2K)", 1440, "https://cdn/1440.mpd", isHls = false, isDash = true),
            VideoStream("1080p", 1080, "https://cdn/1080.m3u8", isHls = true),
            VideoStream("720p", 720, "https://cdn/720.m3u8", isHls = true),
        )
        assertEquals(2160, pickPreferredStream(streams, 2160)?.qualityRank)
        assertEquals(2160, pickPreferredStream(streams, 0)?.qualityRank)
        assertEquals(1440, pickPreferredStream(streams, 1440)?.qualityRank)
        assertEquals(1080, pickPreferredStream(streams, 1080)?.qualityRank)
        assertEquals(720, pickPreferredStream(streams, 720)?.qualityRank)

        assertEquals("2160p (4K)", PlayerLogic.formatResolutionLabel(2160))
        assertEquals("1440p (2K)", PlayerLogic.formatResolutionLabel(1440))
        assertEquals("1080p", PlayerLogic.formatResolutionLabel(1080))
        assertEquals("Авто", PlayerLogic.formatResolutionLabel(0))
    }

    @Test
    fun findFallbackEpisodeGroup_switchesToSameDubbingBackupWithoutChangingVoiceover() {
        val groups = listOf(
            EpisodeGroup("cvh_libria", "Озвучка AniLiberty", "CVH", dummyEpisodes(12, "CVH", "Озвучка AniLiberty"), "1080p+"),
            EpisodeGroup("kodik_other", "Озвучка AniStar", "Kodik", dummyEpisodes(12, "Kodik", "Озвучка AniStar"), "720p"),
            EpisodeGroup("kodik_libria", "Озвучка AniLibria", "Kodik", dummyEpisodes(12, "Kodik", "Озвучка AniLibria"), "720p"),
        )
        val ep5 = groups[0].episodes[4]
        val backup = PlayerLogic.findFallbackEpisodeGroup(
            groups = groups,
            failedGroupIndices = setOf(0),
            currentGroupIndex = 0,
            currentEpisode = ep5,
        )
        assertNotNull(backup)
        assertEquals(2, backup!!.first) // AniLibria on Kodik, NOT AniStar
        assertEquals(4, backup.second)  // Episode 5

        // Once both AniLibria groups fail, returns null instead of silently switching to AniStar
        val noBackup = PlayerLogic.findFallbackEpisodeGroup(
            groups = groups,
            failedGroupIndices = setOf(0, 2),
            currentGroupIndex = 2,
            currentEpisode = ep5,
        )
        assertNull(noBackup)
    }

    // endregion
}
