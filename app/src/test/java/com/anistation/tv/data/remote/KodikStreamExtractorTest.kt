package com.anistation.tv.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.Base64

class KodikStreamExtractorTest {

    private val extractor = KodikStreamExtractor()

    private fun encodeRot18Base64(url: String): String {
        val b64 = Base64.getEncoder().encodeToString(url.toByteArray(Charsets.ISO_8859_1))
        // Inverse of +18 shift is +8 shift so +18 decodes back to original
        return buildString(b64.length) {
            for (ch in b64) {
                val shifted = when (ch) {
                    in 'A'..'Z' -> ('A'.code + (ch.code - 'A'.code + 8) % 26).toChar()
                    in 'a'..'z' -> ('a'.code + (ch.code - 'a'.code + 8) % 26).toChar()
                    else -> ch
                }
                append(shifted)
            }
        }
    }

    @Test
    fun extractPlayerParams_ignoresSvgAndHtmlAttributesAndParsesVInfoCleanly() {
        val realisticHtml = """
            <html>
            <body>
            <svg><path d="M91.72 50.7L57.6 31a54.42 54.42"/></svg>
            <input id="for-copy" value="https://kodikplayer.com/test"/>
            <script type="text/javascript">
                var type = "seria";
                var videoId = "1638711";
                var urlParams = '{"d":"yummyani.me","d_sign":"sig_d","pd":"kodikplayer.com","pd_sign":"sig_pd","ref":"https%3A%2F%2Fyummyani.me%2F","ref_sign":"sig_ref","translations":false,"advert_debug":true,"first_url":false}';
            </script>
            <script>
                var domain = "yummyani.me";
                var d_sign = "sig_d";
                var pd = "kodikplayer.com";
                var pd_sign = "sig_pd";
                var ref = "https://yummyani.me/";
                var ref_sign = "sig_ref";
            </script>
            <script>
                var vInfo = {};
                vInfo.type = 'seria';
                vInfo.hash = 'f833b382933a8e343e067d7c8d0e0743';
                vInfo.id = '1638711';
            </script>
            </body>
            </html>
        """.trimIndent()

        val params = extractor.extractPlayerParams(realisticHtml)

        assertEquals("yummyani.me", params["d"])
        assertEquals("sig_d", params["d_sign"])
        assertEquals("kodikplayer.com", params["pd"])
        assertEquals("sig_pd", params["pd_sign"])
        assertEquals("https://yummyani.me/", params["ref"])
        assertEquals("sig_ref", params["ref_sign"])
        assertEquals("seria", params["type"])
        assertEquals("1638711", params["id"])
        assertEquals("f833b382933a8e343e067d7c8d0e0743", params["hash"])
        assertFalse("Extra urlParams keys must not pollute /ftor payload", params.containsKey("translations"))
        assertFalse("Extra urlParams keys must not pollute /ftor payload", params.containsKey("advert_debug"))
    }

    @Test
    fun parseEndpointResponse_extractsAllQualitiesAndTimelineTiles() {
        val url360 = "//cloud2.solodcdn.com/useruploads/abc/360.mp4:hls:manifest.m3u8"
        val url480 = "//cloud2.solodcdn.com/useruploads/abc/480.mp4:hls:manifest.m3u8"
        val url720 = "//cloud2.solodcdn.com/useruploads/abc/720.mp4:hls:manifest.m3u8"

        val jsonBody = """
            {
              "default": 360,
              "links": {
                "360": [{"src": "${encodeRot18Base64(url360)}"}],
                "480": [{"src": "${encodeRot18Base64(url480)}"}],
                "720": [{"src": "${encodeRot18Base64(url720)}"}]
              },
              "tiles": {
                "interval": 5,
                "width": 160,
                "x": 5,
                "y": 5,
                "pattern": "https://cloud2.solodcdn.com/useruploads/abc/tiles/tiles{index}.jpg"
              }
            }
        """.trimIndent()

        val result = extractor.parseEndpointResponse(
            rawBody = jsonBody,
            origin = "https://kodikplayer.com",
            playbackHeaders = mapOf("Referer" to "https://kodikplayer.com/"),
        )

        assertEquals(listOf("720p", "480p", "360p"), result.streams.map { it.qualityLabel })
        assertEquals(listOf(720, 480, 360), result.streams.map { it.qualityRank })
        assertEquals("https:$url720", result.streams.first().url)

        val tiles = result.previewTiles
        assertNotNull(tiles)
        assertEquals(5, tiles!!.intervalSec)
        assertEquals(5, tiles.columns)
        assertEquals(5, tiles.rows)
        assertEquals(160, tiles.tileWidthPx)
        assertEquals("https://cloud2.solodcdn.com/useruploads/abc/tiles/tiles{index}.jpg", tiles.pattern)
    }
}
