package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.UnifiedCatalogLogic
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.PlayerLogic
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HdStreamSourcesPhaseATest {

    private val aniboom = AniboomStreamExtractor()
    private val animeGo = AnimeGoStreamSource(aniboom)
    private val sameBand = SameBandStreamSource()

    @Test
    fun aniboomParsesDataParametersSkipSegmentsAndSources() {
        val html = """
            <div id="video" data-parameters="{&quot;id&quot;:&quot;lk8qWJADdmo&quot;,&quot;duration&quot;:1566,&quot;skipSegments&quot;:[{&quot;type&quot;:&quot;intro&quot;,&quot;start&quot;:0,&quot;end&quot;:6.5},{&quot;type&quot;:&quot;opening&quot;,&quot;start&quot;:6.5,&quot;end&quot;:96.5},{&quot;type&quot;:&quot;ending&quot;,&quot;start&quot;:1466.5,&quot;end&quot;:1556.5}],&quot;thumbnails&quot;:&quot;https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/thumbnails.vtt&quot;,&quot;sourceEndpoint&quot;:&quot;https://aniboom.one/embed/media/lk8qWJADdmo/sources?_hash=abc&amp;mediaId=17089&quot;}"></div>
        """.trimIndent()

        val params = aniboom.parseDataParameters(html)
        assertNotNull(params)
        assertEquals(
            "https://aniboom.one/embed/media/lk8qWJADdmo/sources?_hash=abc&mediaId=17089",
            params!!["sourceEndpoint"]?.asStringOrNull(),
        )

        val skip = aniboom.parseSkipSegments(params["skipSegments"] as? JsonArray)
        assertEquals(7, skip.openingStartSec)
        assertEquals(97, skip.openingEndSec)
        assertEquals(1467, skip.endingStartSec)
        assertEquals(1557, skip.endingEndSec)

        val sourcesJson = NetworkHelper.json.parseToJsonElement(
            """
            {
              "dash": {"codec": "h264", "src": "https://young.ya-low1.site/lk/lk8qWJADdmo/stream.mpd"},
              "hls": {"src": "https://young.ya-low1.site/lk/lk8qWJADdmo/master.m3u8"},
              "fallbackDash": null,
              "fallbackHls": null
            }
            """.trimIndent(),
        ) as JsonObject

        val streams = aniboom.parseSourcesObject(sourcesJson)
        assertEquals(2, streams.size)
        assertTrue(streams[0].isHls)
        assertFalse(streams[0].isDash)
        assertEquals(1080, streams[0].qualityRank)
        assertEquals("ru-RU", streams[0].headers["Accept-Language"])
        assertTrue(streams[1].isDash)
        assertFalse(streams[1].isHls)
    }

    @Test
    fun aniboomDeduplicatesM3u8ServedInDashField() {
        val sourcesJson = NetworkHelper.json.parseToJsonElement(
            """
            {
              "dash": {"src": "https://cdn.example/master_device.m3u8"},
              "hls": {"src": "https://cdn.example/master_device.m3u8"}
            }
            """.trimIndent(),
        ) as JsonObject

        val streams = aniboom.parseSourcesObject(sourcesJson)
        assertEquals(1, streams.size)
        assertTrue(streams[0].isHls)
        assertFalse(streams[0].isDash)
    }

    @Test
    fun aniboomParsesVttThumbnailsAndResolvesCoordinates() {
        val vtt = """
            WEBVTT

            00:00:00 --> 00:00:10
            https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M1.webp#xywh=0,0,319,179

            00:00:10 --> 00:00:20
            https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M1.webp#xywh=319,0,319,179

            00:00:20 --> 00:00:30
            https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M1.webp#xywh=0,179,319,179

            00:00:30 --> 00:00:40
            https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M1.webp#xywh=319,179,319,179

            00:00:40 --> 00:00:50
            https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M2.webp#xywh=0,0,319,179
        """.trimIndent()

        val tiles = aniboom.parseThumbnailsVtt(
            vtt,
            "https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/thumbnails.vtt",
        )
        assertNotNull(tiles)
        assertEquals("https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M{index}.webp", tiles!!.pattern)
        assertEquals(10, tiles.intervalSec)
        assertEquals(2, tiles.columns)
        assertEquals(2, tiles.rows)
        assertEquals(319, tiles.tileWidthPx)
        assertEquals(1, tiles.indexPadWidth)

        val coord1 = PlayerLogic.resolvePreviewTileCoordinate(tiles, 15_000L)
        assertNotNull(coord1)
        assertEquals("https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M1.webp", coord1!!.sheetUrl)
        assertEquals(1, coord1.column)
        assertEquals(0, coord1.row)

        val coord2 = PlayerLogic.resolvePreviewTileCoordinate(tiles, 45_000L)
        assertNotNull(coord2)
        assertEquals("https://i1.boom-img.com/yj/yjvqm9VGqPb/thumbnails/M2.webp", coord2!!.sheetUrl)
        assertEquals(0, coord2.column)
        assertEquals(0, coord2.row)
    }

    @Test
    fun animeGoParsesSearchPlayerEpisodesAndScoresSeasons() {
        val searchHtml = """
            <div class="ani-grid__item g-col-6">
              <a href="/anime/provozhayuschaya-v-posledniy-put-friren-2430"><img alt="Провожающая в последний путь Фрирен" /></a>
              <div class="fw-lighter small mb-1 text-line-clamp">Sousou no Frieren</div>
              <div class="ani-grid__item-title"><a title="Провожающая в последний путь Фрирен" href="/anime/provozhayuschaya-v-posledniy-put-friren-2430">Провожающая в последний путь Фрирен</a></div>
              <span>2023</span>
            </div>
            <div class="ani-grid__item g-col-6">
              <a href="/anime/provozhayuschaya-v-posledniy-put-friren-2-2911"><img alt="Провожающая в последний путь Фрирен 2" /></a>
              <div class="fw-lighter small mb-1 text-line-clamp">Sousou no Frieren 2nd Season</div>
              <div class="ani-grid__item-title"><a title="Провожающая в последний путь Фрирен 2" href="/anime/provozhayuschaya-v-posledniy-put-friren-2-2911">Провожающая в последний путь Фрирен 2</a></div>
              <span>2026</span>
            </div>
        """.trimIndent()

        val candidates = animeGo.parseSearchHtml(searchHtml)
        assertEquals(2, candidates.size)
        assertEquals("2430", candidates[0].animegoId)
        assertEquals("Sousou no Frieren", candidates[0].originalTitle)
        assertEquals(2023, candidates[0].year)

        val itemSeason1 = AnimeItem(
            providerId = "yummy",
            id = "1",
            title = "Провожающая в последний путь Фрирен",
            originalTitle = "Sousou no Frieren",
            year = 2023,
            shikimoriId = 52991,
        )
        val s1Score = animeGo.scoreCandidate(candidates[0], itemSeason1, emptyList())
        val s2Score = animeGo.scoreCandidate(candidates[1], itemSeason1, emptyList())
        assertTrue("Season 1 ($s1Score) must beat Season 2 ($s2Score)", s1Score > s2Score + 30)

        val playerHtml = """
            <div data-anime-player-episodes-total-value="28">
              <button type="button" data-player="//animego.me/cdn-iframe/52991/Dream Cast/1/1" data-provider-slug="cvh" data-translation-title="Dream Cast"></button>
              <button type="button" data-player="//aniboom.one/embed/vy7q8mlM8bg?episode=1&amp;translation=30&amp;episodes=1&amp;parent=https%3A%2F%2Fanimego.me%2F" data-provider-slug="aniboom" data-translation-id="81" data-translation-title="Dream Cast"></button>
              <button type="button" data-player="//aniboom.one/embed/vy7q8mlM8bg?episode=1&amp;translation=2&amp;episodes=1" data-provider-slug="aniboom" data-translation-id="22" data-translation-title="Crunchyroll.Субтитры"></button>
              <button type="button" data-player="//kodikplayer.com/seria/1211754/abc/720p" data-provider-slug="kodik" data-translation-title="Dream Cast"></button>
            </div>
        """.trimIndent()

        val snapshot = animeGo.parsePlayerHtml(playerHtml)
        assertEquals(52991, snapshot.cvhShikimoriId)
        assertEquals(28, snapshot.totalEpisodes)
        assertEquals(2, snapshot.aniboomTracks.size)

        val groups = animeGo.buildEpisodeGroups("2430", snapshot.aniboomTracks, listOf("1", "2"))
        assertEquals(2, groups.size)
        assertEquals("Озвучка Dream Cast", groups[0].translationName)
        assertEquals("Aniboom", groups[0].playerName)
        assertEquals("1080p", groups[0].maxQualityHint)
        assertEquals("aniboom", groups[0].sourceProviderId)
        assertEquals(
            "https://aniboom.one/embed/vy7q8mlM8bg?translation=30&episode=2",
            groups[0].episodes[1].iframeUrl,
        )
        assertEquals("Crunchyroll.Субтитры", groups[1].translationName)
    }

    @Test
    fun sameBandParsesSearchPlayerPlaylistAndSeasons() {
        val searchHtml = """
            <article class="shortstory col-4">
              <div class="poster" title="Фрирен: провожающая в последний путь">
                <a class="image" href="https://sameband.studio/anime/37-friren-provozhajuschaja-v-poslednij-put.html"></a>
              </div>
            </article>
            <article class="shortstory col-4">
              <div class="poster" title="Фрирен: провожающая в последний путь 2">
                <a class="image" href="https://sameband.studio/anime/104-friren-2.html"></a>
              </div>
            </article>
        """.trimIndent()

        val candidates = sameBand.parseSearchHtml(searchHtml)
        assertEquals(2, candidates.size)

        val item = AnimeItem(
            providerId = "yummy",
            id = "1",
            title = "Провожающая в последний путь Фрирен",
            originalTitle = "Sousou no Frieren",
        )
        assertTrue(
            sameBand.scoreCandidate(candidates[0], item, listOf("Фрирен: провожающая в последний путь")) >
                sameBand.scoreCandidate(candidates[1], item, listOf("Фрирен: провожающая в последний путь")),
        )

        val animeHtml = """<iframe src="/v/play/Sousou_no_Frieren.html"></iframe>"""
        assertEquals("https://sameband.studio/v/play/Sousou_no_Frieren.html", sameBand.extractPlayerUrl(animeHtml))

        val playerHtml = """var player = new Playerjs({id:"player", file:"/v/list/Sousou no Frieren_list.txt"});"""
        assertEquals(
            "https://sameband.studio/v/list/Sousou%20no%20Frieren_list.txt",
            sameBand.extractPlaylistUrl(playerHtml),
        )

        val playlistJson = """
            [
              {
                "file": "[480p]/v/anime/Sousou no Frieren/ep1_480p.m3u8,[720p]/v/anime/Sousou no Frieren/ep1_720p.m3u8,[1080p]/v/anime/Sousou no Frieren/ep1_1080p.m3u8",
                "title": "<img src='/v/anime/Sousou no Frieren/snap1.jpg' class=playlist>1 серия"
              }
            ]
        """.trimIndent()

        val groups = sameBand.parsePlaylistToGroups(
            playlistJson,
            "https://sameband.studio/anime/37-friren-provozhajuschaja-v-poslednij-put.html",
        )
        assertEquals(1, groups.size)
        assertEquals("Озвучка Студийная Банда", groups[0].translationName)
        assertEquals("SameBand HLS", groups[0].playerName)
        assertEquals("1080p", groups[0].maxQualityHint)
        val ep1 = groups[0].episodes[0]
        assertEquals("1", ep1.numberLabel)
        assertEquals("https://sameband.studio/v/anime/Sousou%20no%20Frieren/snap1.jpg", ep1.previewUrl)
        assertEquals(3, ep1.directStreams.size)
        assertEquals(1080, ep1.directStreams[0].qualityRank)
        assertEquals("https://sameband.studio/v/anime/Sousou%20no%20Frieren/ep1_1080p.m3u8", ep1.directStreams[0].url)
        assertTrue(ep1.directStreams[0].isHls)
    }

    @Test
    fun dubbingPickerPrefersAniboomAndSameBandOverKodikAndMergesBackups() {
        val ep = com.anistation.tv.domain.model.EpisodeSource(
            id = "e1",
            numberSort = 1.0,
            numberLabel = "1",
        )
        val kodikDreamCast = EpisodeGroup(
            id = "kodik_dc",
            translationName = "Озвучка Dream Cast",
            playerName = "Kodik",
            episodes = listOf(ep),
            maxQualityHint = "720p",
        )
        val aniboomDreamCast = EpisodeGroup(
            id = "aniboom_dc",
            translationName = "Озвучка Dream Cast",
            playerName = "Aniboom",
            episodes = listOf(ep),
            maxQualityHint = "1080p",
        )
        val kodikBand = EpisodeGroup(
            id = "kodik_sb",
            translationName = "Озвучка Studio Band",
            playerName = "Kodik",
            episodes = listOf(ep),
            maxQualityHint = "720p",
        )
        val sameBandGroup = EpisodeGroup(
            id = "sameband_sb",
            translationName = "Озвучка Студийная Банда",
            playerName = "SameBand HLS",
            episodes = listOf(ep),
            maxQualityHint = "1080p",
        )

        val entries = DubbingPickerLogic.buildPickerEntries(
            groups = listOf(kodikDreamCast, aniboomDreamCast, kodikBand, sameBandGroup),
            filter = DubbingFilterState(),
        )
        assertEquals(2, entries.size)

        val dcEntry = entries.first { it.displayTitle.contains("Dream", ignoreCase = true) }
        assertEquals("Aniboom", dcEntry.primaryGroup.playerName)
        assertTrue(dcEntry.isFullHd)
        assertEquals(1, dcEntry.backupCount)

        val sbEntry = entries.first { it.displayTitle.contains("Банда", ignoreCase = true) || it.displayTitle.contains("Band", ignoreCase = true) }
        assertEquals("SameBand HLS", sbEntry.primaryGroup.playerName)
        assertTrue(sbEntry.isFullHd)
        assertEquals(1, sbEntry.backupCount)
    }

    @Test
    fun unifiedCatalogPreservesKinopoiskIdOnMerge() {
        val shiki = AnimeItem(
            providerId = "shikimori",
            id = "199",
            title = "Унесённые призраками",
            shikimoriId = 199,
            kinopoiskId = null,
        )
        val yummy = AnimeItem(
            providerId = "yummy",
            id = "1486",
            title = "Унесённые призраками",
            shikimoriId = 199,
            kinopoiskId = 370,
        )
        val merged = UnifiedCatalogLogic.mergeAnimeItems(shiki, yummy)
        assertEquals(370, merged.kinopoiskId)
        assertNull(shiki.kinopoiskId)
    }
}
