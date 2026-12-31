package com.anistation.tv.data.remote

import com.anistation.tv.domain.model.AniboomSkipTimings
import com.anistation.tv.domain.model.TimelinePreviewTiles
import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

data class AniboomExtractionResult(
    val streams: List<VideoStream>,
    val previewTiles: TimelinePreviewTiles? = null,
    val openingStartSec: Int? = null,
    val openingEndSec: Int? = null,
    val endingStartSec: Int? = null,
    val endingEndSec: Int? = null,
    val durationSec: Int? = null,
)

/**
 * Direct native Kotlin extractor for Aniboom embed players (`aniboom.one/embed/...`).
 *
 * Parses the `#video[data-parameters]` JSON payload from the embed HTML, resolves direct
 * 1080p HLS (`.m3u8`) and MPEG-DASH (`.mpd`) streams via `POST sourceEndpoint` (with legacy
 * inline `hls`/`dash` fallback), and extracts built-in opening/ending skip markers plus
 * WebVTT sprite-sheet timeline previews.
 */
class AniboomStreamExtractor(
    private val fetchEmbedHtml: suspend (url: String) -> String? = { embedUrl ->
        runCatching {
            NetworkHelper.getText(
                url = embedUrl,
                headers = mapOf(
                    "Referer" to ANIMEGO_REFERER,
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                    "Accept-Language" to "ru-RU,ru;q=0.9",
                ),
            )
        }.getOrNull()
    },
) {

    private data class CachedSkipEntry(
        val timings: AniboomSkipTimings?,
        val fetchedAtMs: Long,
    )

    private val skipTimingsCache = ConcurrentHashMap<String, CachedSkipEntry>()

    companion object {
        private const val ORIGIN = "https://aniboom.one"
        private const val ANIMEGO_REFERER = "https://animego.me/"
        private const val SKIP_CACHE_TTL_MS = 6L * 60L * 60L * 1000L
        private const val MAX_SKIP_CACHE_ENTRIES = 250

        internal val PLAYBACK_HEADERS = mapOf(
            "Referer" to "$ORIGIN/",
            "Origin" to ORIGIN,
            "Accept-Language" to "ru-RU",
            "User-Agent" to NetworkHelper.DEFAULT_USER_AGENT,
        )

        private val DATA_PARAMETERS_REGEX = Regex(
            """data-parameters\s*=\s*"([^"]+)"""",
            RegexOption.IGNORE_CASE,
        )
        private val VTT_TIME_LINE_REGEX = Regex(
            """^\s*(\d{1,2}:\d{2}(?::\d{2})?(?:\.\d+)?)\s*-->\s*(\d{1,2}:\d{2}(?::\d{2})?(?:\.\d+)?)""",
        )
        private val VTT_XYWH_REGEX = Regex(
            """^(.+?)#xywh=(\d+),(\d+),(\d+),(\d+)\s*$""",
            RegexOption.IGNORE_CASE,
        )
        private val SHEET_INDEX_REGEX = Regex(
            """^(.*?)(\d+)(\.[a-zA-Z0-9]+)$""",
        )
        private val NUMERIC_HTML_ENTITY_REGEX = Regex("""&#(?:x([0-9a-fA-F]+)|(\d+));""")
    }

    fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("aniboom.one/embed/") || lower.contains("aniboom.")
    }

    suspend fun extract(rawEmbedUrl: String): List<VideoStream> =
        extractWithMetadata(rawEmbedUrl).streams

    /**
     * Lightweight HTML-only fetch that extracts opening/ending `skipSegments` and `duration`
     * from Aniboom's `data-parameters` without posting to `sourceEndpoint` or downloading VTT tiles.
     * Used as a Russian-release fallback timing source when watching another player (e.g. SameBand/Kodik).
     */
    suspend fun extractSkipTimings(rawEmbedUrl: String): AniboomSkipTimings? = withContext(Dispatchers.IO) {
        val embedUrl = NetworkHelper.normalizeUrl(rawEmbedUrl, defaultHost = ORIGIN)
        if (embedUrl.isBlank()) return@withContext null

        val now = System.currentTimeMillis()
        skipTimingsCache[embedUrl]?.let { cached ->
            if (now - cached.fetchedAtMs < SKIP_CACHE_TTL_MS) {
                return@withContext cached.timings
            }
        }

        val html = fetchEmbedHtml(embedUrl) ?: return@withContext null
        val paramsObj = parseDataParameters(html) ?: return@withContext null
        val skipTiming = parseSkipSegments(paramsObj["skipSegments"] as? JsonArray)
        val durationSec = paramsObj["duration"]?.asIntOrNull()?.takeIf { it > 0 }
        val result = if (skipTiming.openingStartSec != null || skipTiming.endingStartSec != null) {
            AniboomSkipTimings(
                openingStartSec = skipTiming.openingStartSec,
                openingEndSec = skipTiming.openingEndSec,
                endingStartSec = skipTiming.endingStartSec,
                endingEndSec = skipTiming.endingEndSec,
                durationSec = durationSec,
            )
        } else {
            null
        }
        cacheSkipTimings(embedUrl, result)
        result
    }

    private fun cacheSkipTimings(embedUrl: String, timings: AniboomSkipTimings?) {
        if (skipTimingsCache.size >= MAX_SKIP_CACHE_ENTRIES) {
            skipTimingsCache.clear()
        }
        skipTimingsCache[embedUrl] = CachedSkipEntry(
            timings = timings,
            fetchedAtMs = System.currentTimeMillis(),
        )
    }

    suspend fun extractWithMetadata(rawEmbedUrl: String): AniboomExtractionResult = withContext(Dispatchers.IO) {
        val embedUrl = NetworkHelper.normalizeUrl(rawEmbedUrl, defaultHost = ORIGIN)
        if (embedUrl.isBlank()) return@withContext AniboomExtractionResult(emptyList())

        val html = fetchEmbedHtml(embedUrl)
            ?: return@withContext AniboomExtractionResult(emptyList())

        val paramsObj = parseDataParameters(html)
            ?: return@withContext AniboomExtractionResult(emptyList())

        val skipTiming = parseSkipSegments(paramsObj["skipSegments"] as? JsonArray)
        val durationSec = paramsObj["duration"]?.asIntOrNull()?.takeIf { it > 0 }
        cacheSkipTimings(
            embedUrl = embedUrl,
            timings = if (skipTiming.openingStartSec != null || skipTiming.endingStartSec != null) {
                AniboomSkipTimings(
                    openingStartSec = skipTiming.openingStartSec,
                    openingEndSec = skipTiming.openingEndSec,
                    endingStartSec = skipTiming.endingStartSec,
                    endingEndSec = skipTiming.endingEndSec,
                    durationSec = durationSec,
                )
            } else {
                null
            },
        )
        val vttUrl = paramsObj["thumbnails"]?.asStringOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { NetworkHelper.normalizeUrl(it, defaultHost = ORIGIN) }

        val sourceEndpoint = paramsObj["sourceEndpoint"]?.asStringOrNull()
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { NetworkHelper.normalizeUrl(it, defaultHost = ORIGIN) }

        coroutineScope {
            val vttDeferred = async {
                if (vttUrl == null) return@async null
                runCatching {
                    val vttText = NetworkHelper.getText(
                        url = vttUrl,
                        headers = mapOf(
                            "Referer" to "$ORIGIN/",
                            "Origin" to ORIGIN,
                            "Accept" to "text/vtt, text/plain, */*",
                        ),
                    )
                    parseThumbnailsVtt(vttText, vttUrl)
                }.getOrNull()
            }

            val streams = if (sourceEndpoint != null) {
                val payload = fetchSourceEndpointJson(sourceEndpoint, embedUrl)
                if (payload != null) {
                    parseSourcesObject(payload)
                } else {
                    parseLegacyInlineStreams(paramsObj)
                }
            } else {
                parseLegacyInlineStreams(paramsObj)
            }

            val previewTiles = if (streams.isNotEmpty()) vttDeferred.await() else {
                vttDeferred.cancel()
                null
            }

            AniboomExtractionResult(
                streams = streams,
                previewTiles = previewTiles,
                openingStartSec = skipTiming.openingStartSec,
                openingEndSec = skipTiming.openingEndSec,
                endingStartSec = skipTiming.endingStartSec,
                endingEndSec = skipTiming.endingEndSec,
                durationSec = durationSec,
            )
        }
    }

    private fun fetchSourceEndpointJson(sourceEndpoint: String, embedUrl: String): JsonObject? {
        return runCatching {
            val request = Request.Builder()
                .url(sourceEndpoint)
                .post(ByteArray(0).toRequestBody(null))
                .header("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
                .header("Referer", embedUrl)
                .header("Origin", ORIGIN)
                .header("Accept", "application/json, text/plain, */*")
                .header("Accept-Language", "ru-RU,ru;q=0.9")
                .header("X-Requested-With", "XMLHttpRequest")
                .build()

            NetworkHelper.okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Aniboom sourceEndpoint HTTP ${response.code}")
                }
                val raw = response.body?.string().orEmpty()
                if (raw.isBlank()) return@use null
                NetworkHelper.json.parseToJsonElement(raw) as? JsonObject
            }
        }.getOrNull()
    }

    internal fun parseDataParameters(html: String): JsonObject? {
        val rawAttr = DATA_PARAMETERS_REGEX.find(html)?.groupValues?.getOrNull(1) ?: return null
        val decoded = unescapeHtmlEntities(rawAttr).trim()
        if (decoded.isBlank()) return null
        return runCatching {
            NetworkHelper.json.parseToJsonElement(decoded) as? JsonObject
        }.getOrNull()
    }

    internal fun parseSourcesObject(root: JsonObject): List<VideoStream> {
        val streams = mutableListOf<VideoStream>()
        val seenUrls = mutableSetOf<String>()

        fun addCandidate(rawSrc: String?, preferDash: Boolean) {
            val normalized = rawSrc?.trim()?.takeIf { it.isNotBlank() }?.let {
                NetworkHelper.normalizeUrl(it, defaultHost = ORIGIN)
            } ?: return
            if (!seenUrls.add(normalized)) return

            // Aniboom sometimes serves an .m3u8 URL inside the "dash" field.
            val isDash = normalized.contains(".mpd", ignoreCase = true) ||
                (preferDash && !normalized.contains(".m3u8", ignoreCase = true))
            val isHls = !isDash && (
                normalized.contains(".m3u8", ignoreCase = true) ||
                    normalized.contains("hls", ignoreCase = true)
                )

            streams.add(
                VideoStream(
                    qualityLabel = "1080p",
                    qualityRank = 1080,
                    url = normalized,
                    headers = PLAYBACK_HEADERS,
                    isHls = isHls,
                    isDash = isDash,
                ),
            )
        }

        // Prefer adaptive HLS first for rock-solid ExoPlayer playback on Android TV, keep DASH as secondary.
        val hlsSrc = extractNestedSrc(root["hls"])
        val fallbackHlsSrc = extractNestedSrc(root["fallbackHls"])
        val dashSrc = extractNestedSrc(root["dash"])
        val fallbackDashSrc = extractNestedSrc(root["fallbackDash"])

        addCandidate(hlsSrc, preferDash = false)
        addCandidate(fallbackHlsSrc, preferDash = false)
        addCandidate(dashSrc, preferDash = true)
        addCandidate(fallbackDashSrc, preferDash = true)

        return streams
    }

    private fun parseLegacyInlineStreams(paramsObj: JsonObject): List<VideoStream> =
        parseSourcesObject(paramsObj)

    private fun extractNestedSrc(elem: kotlinx.serialization.json.JsonElement?): String? {
        if (elem == null) return null
        if (elem is JsonObject) {
            return elem["src"]?.asStringOrNull()
        }
        val raw = elem.asStringOrNull()?.trim().orEmpty()
        if (raw.isBlank()) return null
        if (raw.startsWith("{")) {
            val parsed = runCatching { NetworkHelper.json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            return parsed?.get("src")?.asStringOrNull()
        }
        return raw.takeIf { it.startsWith("http") || it.startsWith("//") }
    }

    internal data class SkipTiming(
        val openingStartSec: Int? = null,
        val openingEndSec: Int? = null,
        val endingStartSec: Int? = null,
        val endingEndSec: Int? = null,
    )

    internal fun parseSkipSegments(array: JsonArray?): SkipTiming {
        if (array == null || array.isEmpty()) return SkipTiming()

        var openingStart: Int? = null
        var openingEnd: Int? = null
        var endingStart: Int? = null
        var endingEnd: Int? = null

        for (elem in array) {
            val obj = elem as? JsonObject ?: continue
            val type = obj["type"]?.asStringOrNull()?.trim()?.lowercase().orEmpty()
            val start = runCatching { obj["start"]?.jsonPrimitive?.doubleOrNull }.getOrNull()?.roundToInt() ?: continue
            val end = runCatching { obj["end"]?.jsonPrimitive?.doubleOrNull }.getOrNull()?.roundToInt() ?: continue
            if (start < 0 || end <= start) continue

            when (type) {
                "opening" -> {
                    if (openingStart == null) {
                        openingStart = start
                        openingEnd = end
                    }
                }
                "ending" -> {
                    if (endingStart == null) {
                        endingStart = start
                        endingEnd = end
                    }
                }
            }
        }

        return SkipTiming(
            openingStartSec = openingStart,
            openingEndSec = openingEnd,
            endingStartSec = endingStart,
            endingEndSec = endingEnd,
        )
    }

    internal fun parseThumbnailsVtt(vttText: String, vttUrl: String): TimelinePreviewTiles? {
        if (vttText.isBlank()) return null
        val lines = vttText.lineSequence().map { it.trim() }.toList()
        val baseDir = vttUrl.substringBeforeLast('/', missingDelimiterValue = ORIGIN)

        var intervalSec: Int? = null
        var firstSheetUrl: String? = null
        val distinctX = linkedSetOf<Int>()
        val distinctY = linkedSetOf<Int>()
        var tileWidthPx = 160

        var idx = 0
        while (idx < lines.size) {
            val timeMatch = VTT_TIME_LINE_REGEX.find(lines[idx])
            if (timeMatch != null) {
                if (intervalSec == null) {
                    val startSec = parseVttTimestampSec(timeMatch.groupValues[1])
                    val endSec = parseVttTimestampSec(timeMatch.groupValues[2])
                    if (startSec != null && endSec != null && endSec > startSec) {
                        intervalSec = (endSec - startSec).roundToInt().coerceIn(1, 60)
                    }
                }
                val payloadLine = lines.getOrNull(idx + 1).orEmpty()
                val xywhMatch = VTT_XYWH_REGEX.find(payloadLine)
                if (xywhMatch != null) {
                    val rawPath = xywhMatch.groupValues[1].trim()
                    val fullSheetUrl = when {
                        rawPath.startsWith("http://") || rawPath.startsWith("https://") -> rawPath
                        rawPath.startsWith("//") -> "https:$rawPath"
                        rawPath.startsWith("/") -> NetworkHelper.normalizeUrl(rawPath, defaultHost = ORIGIN)
                        else -> "$baseDir/$rawPath"
                    }
                    val x = xywhMatch.groupValues[2].toIntOrNull() ?: 0
                    val y = xywhMatch.groupValues[3].toIntOrNull() ?: 0
                    val w = xywhMatch.groupValues[4].toIntOrNull() ?: 160

                    if (firstSheetUrl == null) {
                        firstSheetUrl = fullSheetUrl
                        tileWidthPx = w.coerceIn(64, 640)
                    }
                    if (fullSheetUrl == firstSheetUrl) {
                        distinctX.add(x)
                        distinctY.add(y)
                    } else if (distinctX.isNotEmpty() && distinctY.isNotEmpty()) {
                        // Finished scanning the first full sprite sheet
                        break
                    }
                }
                idx += 2
            } else {
                idx += 1
            }
        }

        val sheetUrl = firstSheetUrl ?: return null
        val sheetMatch = SHEET_INDEX_REGEX.find(sheetUrl) ?: return null
        val prefix = sheetMatch.groupValues[1]
        val digits = sheetMatch.groupValues[2]
        val ext = sheetMatch.groupValues[3]
        val cols = distinctX.size
        val rows = distinctY.size
        val step = intervalSec ?: 10
        if (cols <= 0 || rows <= 0 || digits.isEmpty()) return null

        return TimelinePreviewTiles(
            pattern = "$prefix{index}$ext",
            intervalSec = step,
            columns = cols,
            rows = rows,
            tileWidthPx = tileWidthPx,
            headers = PLAYBACK_HEADERS,
            indexPadWidth = digits.length,
        )
    }

    private fun parseVttTimestampSec(raw: String): Double? {
        val parts = raw.trim().split(':')
        return when (parts.size) {
            3 -> {
                val h = parts[0].toDoubleOrNull() ?: return null
                val m = parts[1].toDoubleOrNull() ?: return null
                val s = parts[2].toDoubleOrNull() ?: return null
                h * 3600.0 + m * 60.0 + s
            }
            2 -> {
                val m = parts[0].toDoubleOrNull() ?: return null
                val s = parts[1].toDoubleOrNull() ?: return null
                m * 60.0 + s
            }
            else -> null
        }
    }

    internal fun unescapeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        val namedReplaced = input
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
        val numericReplaced = NUMERIC_HTML_ENTITY_REGEX.replace(namedReplaced) { match ->
            val hex = match.groupValues[1]
            val dec = match.groupValues[2]
            val codePoint = if (hex.isNotEmpty()) hex.toIntOrNull(16) else dec.toIntOrNull(10)
            if (codePoint != null && codePoint in 1..0x10FFFF) {
                String(Character.toChars(codePoint))
            } else {
                match.value
            }
        }
        return numericReplaced.replace("&amp;", "&")
    }
}
