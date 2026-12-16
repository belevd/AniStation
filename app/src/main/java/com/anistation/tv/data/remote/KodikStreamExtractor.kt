package com.anistation.tv.data.remote

import android.util.Base64
import com.anistation.tv.domain.model.TimelinePreviewTiles
import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import java.net.URLDecoder

data class KodikExtractionResult(
    val streams: List<VideoStream>,
    val previewTiles: TimelinePreviewTiles? = null,
)

/**
 * Direct Kotlin extractor for Kodik iframe players (kodikplayer.com, kodik.info, aniqit.com, etc.).
 * Extracts all direct HLS (.m3u8) qualities, required Referer headers, and timeline preview sprite tiles
 * for native ExoPlayer playback.
 * Uses resilient multi-shift ROT+Base64 decoding and dynamic JS endpoint fallback so Kodik changes keep working.
 */
class KodikStreamExtractor {

    fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("kodik") || lower.contains("aniqit") || lower.contains("kodikplayer")
    }

    suspend fun extract(rawIframeUrl: String): List<VideoStream> =
        extractWithMetadata(rawIframeUrl).streams

    suspend fun extractWithMetadata(rawIframeUrl: String): KodikExtractionResult = withContext(Dispatchers.IO) {
        val initialUrl = NetworkHelper.normalizeUrl(rawIframeUrl)
        if (initialUrl.isBlank()) return@withContext KodikExtractionResult(emptyList())

        val initialHtml = runCatching {
            NetworkHelper.getText(
                url = initialUrl,
                headers = mapOf(
                    "Referer" to "https://yummyani.me/",
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                ),
            )
        }.getOrNull() ?: return@withContext KodikExtractionResult(emptyList())

        var frameUrl = initialUrl
        var html = initialHtml

        // Follow wrapper iframe if Kodik wraps the inner player URL
        val hasDirectVideoInfo = initialHtml.contains("vInfo.") || initialHtml.contains("videoInfo.")
        val nestedFrameMatch = Regex("""(?:iframe\.src|\.src)\s*=\s*\\?["']((?:https?:)?//[^"']+/(?:seria|serial|video|season)/[^"']+)["']""")
            .find(initialHtml)
        if (nestedFrameMatch != null && !hasDirectVideoInfo) {
            val nestedUrl = NetworkHelper.normalizeUrl(nestedFrameMatch.groupValues[1])
            val nestedHtml = runCatching {
                NetworkHelper.getText(
                    url = nestedUrl,
                    headers = mapOf("Referer" to initialUrl),
                )
            }.getOrNull()
            if (!nestedHtml.isNullOrBlank()) {
                frameUrl = nestedUrl
                html = nestedHtml
            }
        }

        val params = extractPlayerParams(html)
        if (params["id"].isNullOrBlank() || params["hash"].isNullOrBlank()) {
            return@withContext KodikExtractionResult(emptyList())
        }

        val parsedUrl = frameUrl.toHttpUrlOrNull() ?: return@withContext KodikExtractionResult(emptyList())
        val origin = "${parsedUrl.scheme}://${parsedUrl.host}"

        // Try standard Kodik JSON endpoints first
        val standardEndpoints = listOf("$origin/ftor", "$origin/gvi")
        for (endpoint in standardEndpoints) {
            val result = fetchLinksFromEndpoint(
                endpoint = endpoint,
                frameUrl = frameUrl,
                origin = origin,
                params = params,
            )
            if (result.streams.isNotEmpty()) {
                return@withContext result.copy(streams = result.streams.sortedByDescending { it.qualityRank })
            }
        }

        // Fallback: discover dynamic POST endpoint from Kodik's app.player_single.*.js
        val dynamicEndpoint = discoverDynamicEndpoint(html, origin, frameUrl)
        if (dynamicEndpoint != null && dynamicEndpoint !in standardEndpoints) {
            val result = fetchLinksFromEndpoint(
                endpoint = dynamicEndpoint,
                frameUrl = frameUrl,
                origin = origin,
                params = params,
            )
            if (result.streams.isNotEmpty()) {
                return@withContext result.copy(streams = result.streams.sortedByDescending { it.qualityRank })
            }
        }

        KodikExtractionResult(emptyList())
    }

    internal fun extractPlayerParams(html: String): MutableMap<String, String> {
        val params = linkedMapOf<String, String>()

        // 1. Parse explicit JS `var` assignments first (unencoded values that Kodik's JS sends to /ftor).
        // Strictly require `var` keyword so HTML attributes like `<path d="...">`, `<script type="...">`,
        // or `<input id="for-copy">` can NEVER pollute the payload.
        fun extractJsVar(name: String): String? =
            Regex("""\bvar\s+$name\s*=\s*['"]([^'"]*)['"]""").find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

        extractJsVar("domain")?.let { params["d"] = it }
        extractJsVar("d")?.let { params.putIfAbsent("d", it) }
        extractJsVar("d_sign")?.let { params["d_sign"] = it }
        extractJsVar("pd")?.let { params["pd"] = it }
        extractJsVar("pd_sign")?.let { params["pd_sign"] = it }
        extractJsVar("ref")?.let { params["ref"] = it }
        extractJsVar("ref_sign")?.let { params["ref_sign"] = it }

        // 2. Fallback to `var urlParams = '{...}'` ONLY for missing signature keys (skipping noise keys
        // like translations/advert_debug/first_url that cause HTTP 500 on /ftor).
        val allowedUrlParamKeys = setOf("d", "d_sign", "pd", "pd_sign", "ref", "ref_sign")
        val urlParamsRegex = Regex("""\bvar\s+urlParams\s*=\s*'(\{.*?\})'""")
            .find(html)
            ?: Regex("""\bvar\s+urlParams\s*=\s*"(\{.*?\})"""").find(html)
        urlParamsRegex?.groupValues?.getOrNull(1)?.let { rawJson ->
            runCatching {
                val obj = NetworkHelper.json.parseToJsonElement(rawJson).jsonObject
                obj.forEach { (k, v) ->
                    if (k in allowedUrlParamKeys && !params.containsKey(k)) {
                        val rawVal = runCatching { v.jsonPrimitive.content }.getOrNull().orEmpty().trim()
                        if (rawVal.isNotBlank()) {
                            val normalized = if (k == "ref" && rawVal.contains("%")) {
                                runCatching { URLDecoder.decode(rawVal, "UTF-8") }.getOrDefault(rawVal)
                            } else {
                                rawVal
                            }
                            params[k] = normalized
                        }
                    }
                }
            }
        }

        // 3. Extract video identifiers from `vInfo.*` (current Kodik) or `videoInfo.*` (legacy Kodik).
        val typeVal = Regex("""\b(?:vInfo|videoInfo)\.type\s*=\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.getOrNull(1)
            ?: extractJsVar("type")
        val idVal = Regex("""\b(?:vInfo|videoInfo)\.id\s*=\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.getOrNull(1)
            ?: extractJsVar("videoId")
        val hashVal = Regex("""\b(?:vInfo|videoInfo)\.hash\s*=\s*['"]([^'"]+)['"]""").find(html)?.groupValues?.getOrNull(1)
            ?: extractJsVar("hash")

        if (!typeVal.isNullOrBlank()) params["type"] = typeVal
        if (!idVal.isNullOrBlank()) params["id"] = idVal
        if (!hashVal.isNullOrBlank()) params["hash"] = hashVal

        params.putIfAbsent("bad_user", "false")
        params.putIfAbsent("cdn_is_working", "true")
        params.putIfAbsent("info", "{}")
        return params
    }

    private suspend fun discoverDynamicEndpoint(html: String, origin: String, frameUrl: String): String? {
        val scriptSrc = Regex("""<script[^>]+src\s*=\s*['"]([^'"]*app\.player_single\.[^'"]+\.js)['"]""")
            .find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
        val scriptUrl = NetworkHelper.normalizeUrl(scriptSrc, defaultHost = origin)
        val js = runCatching {
            NetworkHelper.getText(
                url = scriptUrl,
                headers = mapOf("Referer" to frameUrl),
            )
        }.getOrNull() ?: return null

        val match = Regex("""type\s*:\s*["']POST["']\s*,\s*url\s*:\s*atob\(\s*["']([^"']+)["']\s*\)""")
            .find(js)
            ?: return null
        val encodedPath = match.groupValues[1]
        val decodedPath = decodeBase64Plain(encodedPath)?.trim() ?: return null
        if (!decodedPath.startsWith("/")) return null
        return "$origin$decodedPath"
    }

    private fun fetchLinksFromEndpoint(
        endpoint: String,
        frameUrl: String,
        origin: String,
        params: Map<String, String>,
    ): KodikExtractionResult {
        val formBuilder = FormBody.Builder()
        params.forEach { (k, v) -> formBuilder.add(k, v) }

        val request = Request.Builder()
            .url(endpoint)
            .post(formBuilder.build())
            .header("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
            .header("Referer", frameUrl)
            .header("Origin", origin)
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Accept", "application/json, text/javascript, */*; q=0.01")
            .build()

        val rawBody = runCatching {
            NetworkHelper.okHttpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull() ?: return KodikExtractionResult(emptyList())

        val playbackHeaders = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin,
            "User-Agent" to NetworkHelper.DEFAULT_USER_AGENT,
        )
        return parseEndpointResponse(rawBody, origin, playbackHeaders)
    }

    internal fun parseEndpointResponse(
        rawBody: String,
        origin: String,
        playbackHeaders: Map<String, String>,
    ): KodikExtractionResult {
        val root = runCatching { NetworkHelper.json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            ?: return KodikExtractionResult(emptyList())
        val linksObj: JsonObject = root["links"]?.jsonObject ?: return KodikExtractionResult(emptyList())

        val byRank = linkedMapOf<Int, VideoStream>()
        for ((qualityKey, elem) in linksObj) {
            val arr: JsonArray = runCatching { elem.jsonArray }.getOrNull() ?: continue
            val rank = qualityKey.filter { it.isDigit() }.toIntOrNull() ?: 720
            val decodedUrl = arr.firstNotNullOfOrNull { item ->
                val encodedSrc = runCatching {
                    item.jsonObject["src"]?.jsonPrimitive?.content
                }.getOrNull() ?: return@firstNotNullOfOrNull null
                decodeKodikSrc(encodedSrc)
            } ?: continue

            val finalUrl = NetworkHelper.normalizeUrl(decodedUrl, defaultHost = origin)
            byRank[rank] = VideoStream(
                qualityLabel = "${rank}p",
                qualityRank = rank,
                url = finalUrl,
                headers = playbackHeaders,
                isHls = finalUrl.contains(".m3u8", ignoreCase = true) || finalUrl.contains("hls", ignoreCase = true),
            )
        }

        val tiles = parseTiles(root["tiles"] as? JsonObject, origin, playbackHeaders)
        return KodikExtractionResult(
            streams = byRank.values.sortedByDescending { it.qualityRank },
            previewTiles = tiles,
        )
    }

    private fun parseTiles(
        tilesObj: JsonObject?,
        origin: String,
        playbackHeaders: Map<String, String>,
    ): TimelinePreviewTiles? {
        if (tilesObj == null) return null
        val rawPattern = runCatching { tilesObj["pattern"]?.jsonPrimitive?.content }.getOrNull()?.trim()
            ?.takeIf { it.isNotBlank() && it.contains("{index}") }
            ?: return null
        val interval = runCatching { tilesObj["interval"]?.jsonPrimitive?.intOrNull }.getOrNull()
            ?.takeIf { it > 0 } ?: return null
        val x = runCatching { tilesObj["x"]?.jsonPrimitive?.intOrNull }.getOrNull()
            ?.takeIf { it > 0 } ?: return null
        val y = runCatching { tilesObj["y"]?.jsonPrimitive?.intOrNull }.getOrNull()
            ?.takeIf { it > 0 } ?: return null
        val width = runCatching { tilesObj["width"]?.jsonPrimitive?.intOrNull }.getOrNull()
            ?.takeIf { it > 0 } ?: 160

        return TimelinePreviewTiles(
            pattern = NetworkHelper.normalizeUrl(rawPattern, defaultHost = origin),
            intervalSec = interval,
            columns = x,
            rows = y,
            tileWidthPx = width,
            headers = playbackHeaders,
        )
    }

    internal fun decodeKodikSrc(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("//")) {
            return trimmed
        }

        // Try common Kodik shifts first (18, 13, 0), then every shift 1..25
        val shiftsToTry = listOf(18, 13, 0) + (1..25).filter { it != 18 && it != 13 }
        for (shift in shiftsToTry) {
            val shifted = caesarShift(trimmed, shift)
            val decoded = decodeBase64Plain(shifted)?.trim() ?: continue
            if (isValidVideoUrl(decoded)) {
                return decoded
            }
        }
        return null
    }

    private fun decodeBase64Plain(input: String): String? {
        val padded = input + "=".repeat((4 - input.length % 4) % 4)
        // Use Android Base64 when available, falling back to java.util.Base64 for pure JVM unit tests
        val decodedBytes = runCatching {
            Base64.decode(padded, Base64.DEFAULT)
        }.getOrNull() ?: runCatching {
            java.util.Base64.getDecoder().decode(padded)
        }.getOrNull() ?: return null
        return String(decodedBytes, Charsets.ISO_8859_1)
    }

    private fun caesarShift(input: String, shift: Int): String {
        if (shift == 0) return input
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val shifted = when (ch) {
                in 'A'..'Z' -> ('A'.code + (ch.code - 'A'.code + shift) % 26).toChar()
                in 'a'..'z' -> ('a'.code + (ch.code - 'a'.code + shift) % 26).toChar()
                else -> ch
            }
            sb.append(shifted)
        }
        return sb.toString()
    }

    private fun isValidVideoUrl(candidate: String): Boolean {
        if (!candidate.startsWith("http://") && !candidate.startsWith("https://") && !candidate.startsWith("//")) {
            return false
        }
        return candidate.contains(".m3u8") || candidate.contains(".mp4") || candidate.contains("hls")
    }
}
