package com.anistation.tv.data.remote

import android.util.Base64
import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * Direct Kotlin extractor for Kodik iframe players (kodikplayer.com, kodik.info, aniqit.com, etc.).
 * Extracts direct HLS (.m3u8) qualities with required Referer header for native ExoPlayer playback.
 * Uses resilient multi-shift ROT+Base64 decoding so Kodik's occasional ROT13/ROT18 rotations keep working.
 */
class KodikStreamExtractor {

    fun canHandle(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("kodik") || lower.contains("aniqit") || lower.contains("kodikplayer")
    }

    suspend fun extract(rawIframeUrl: String): List<VideoStream> = withContext(Dispatchers.IO) {
        val initialUrl = NetworkHelper.normalizeUrl(rawIframeUrl)
        if (initialUrl.isBlank()) return@withContext emptyList()

        val initialHtml = runCatching {
            NetworkHelper.getText(
                url = initialUrl,
                headers = mapOf(
                    "Referer" to "https://yummyani.me/",
                    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
                ),
            )
        }.getOrNull() ?: return@withContext emptyList()

        var frameUrl = initialUrl
        var html = initialHtml

        // Follow wrapper iframe if Kodik wraps the inner player URL
        val nestedFrameMatch = Regex("""(?:iframe\.src|\.src)\s*=\s*\\?["']((?:https?:)?//[^"']+/(?:seria|serial|video|season)/[^"']+)["']""")
            .find(initialHtml)
        if (nestedFrameMatch != null && !initialHtml.contains("videoInfo")) {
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
            return@withContext emptyList()
        }

        val parsedUrl = frameUrl.toHttpUrlOrNull() ?: return@withContext emptyList()
        val origin = "${parsedUrl.scheme}://${parsedUrl.host}"

        // Try Kodik JSON endpoints in order
        val endpoints = listOf("$origin/ftor", "$origin/gvi")
        for (endpoint in endpoints) {
            val streams = fetchLinksFromEndpoint(
                endpoint = endpoint,
                frameUrl = frameUrl,
                origin = origin,
                params = params,
            )
            if (streams.isNotEmpty()) {
                return@withContext streams.sortedByDescending { it.qualityRank }
            }
        }
        emptyList()
    }

    private fun extractPlayerParams(html: String): MutableMap<String, String> {
        val params = mutableMapOf<String, String>()

        // Standard urlParams JSON block inside Kodik HTML
        val urlParamsRegex = Regex("""var\s+urlParams\s*=\s*['"](\{.*?\})['"]""")
        urlParamsRegex.find(html)?.groupValues?.getOrNull(1)?.let { rawJson ->
            runCatching {
                val obj = NetworkHelper.json.parseToJsonElement(rawJson).jsonObject
                obj.forEach { (k, v) ->
                    v.jsonPrimitive.content.takeIf { it.isNotBlank() }?.let { params[k] = it }
                }
            }
        }

        // Individual JS variable assignments
        val knownKeys = setOf("d", "d_sign", "pd", "pd_sign", "ref", "ref_sign", "type", "id", "hash")
        val assignRegex = Regex("""(?:var\s+|videoInfo\.)?([a-zA-Z0-9_]+)\s*=\s*['"]([^'"]+)['"]""")
        for (match in assignRegex.findAll(html)) {
            val key = match.groupValues[1]
            val value = match.groupValues[2]
            if (key in knownKeys && value.isNotBlank()) {
                params[key] = value
            }
        }

        // Fallback extraction of type/id/hash directly from videoInfo.*
        Regex("""videoInfo\.type\s*=\s*['"]([^'"]+)['"]""").find(html)?.let { params["type"] = it.groupValues[1] }
        Regex("""videoInfo\.id\s*=\s*['"]([^'"]+)['"]""").find(html)?.let { params["id"] = it.groupValues[1] }
        Regex("""videoInfo\.hash\s*=\s*['"]([^'"]+)['"]""").find(html)?.let { params["hash"] = it.groupValues[1] }

        params.putIfAbsent("bad_user", "false")
        params.putIfAbsent("cdn_is_working", "true")
        params.putIfAbsent("info", "{}")
        return params
    }

    private fun fetchLinksFromEndpoint(
        endpoint: String,
        frameUrl: String,
        origin: String,
        params: Map<String, String>,
    ): List<VideoStream> {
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
        }.getOrNull() ?: return emptyList()

        val root = runCatching { NetworkHelper.json.parseToJsonElement(rawBody).jsonObject }.getOrNull()
            ?: return emptyList()
        val linksObj: JsonObject = root["links"]?.jsonObject ?: return emptyList()

        val playbackHeaders = mapOf(
            "Referer" to "$origin/",
            "Origin" to origin,
            "User-Agent" to NetworkHelper.DEFAULT_USER_AGENT,
        )

        val result = mutableListOf<VideoStream>()
        for ((qualityKey, elem) in linksObj) {
            val arr: JsonArray = runCatching { elem.jsonArray }.getOrNull() ?: continue
            val encodedSrc = arr.firstOrNull()?.jsonObject?.get("src")?.jsonPrimitive?.content ?: continue
            val decoded = decodeKodikSrc(encodedSrc) ?: continue
            val finalUrl = NetworkHelper.normalizeUrl(decoded, defaultHost = origin)
            val rank = qualityKey.filter { it.isDigit() }.toIntOrNull() ?: 720
            result.add(
                VideoStream(
                    qualityLabel = "${rank}p",
                    qualityRank = rank,
                    url = finalUrl,
                    headers = playbackHeaders,
                    isHls = finalUrl.contains(".m3u8", ignoreCase = true) || finalUrl.contains("hls", ignoreCase = true),
                ),
            )
        }
        return result
    }

    internal fun decodeKodikSrc(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("//")) {
            return trimmed
        }

        // Try common Kodik shifts first (18, 13), then every shift 0..25
        val shiftsToTry = listOf(18, 13, 0) + (1..25).filter { it != 18 && it != 13 }
        for (shift in shiftsToTry) {
            val shifted = caesarShift(trimmed, shift)
            val padded = shifted + "=".repeat((4 - shifted.length % 4) % 4)
            val decodedBytes = runCatching {
                Base64.decode(padded, Base64.DEFAULT)
            }.getOrNull() ?: continue
            val decoded = String(decodedBytes, Charsets.ISO_8859_1).trim()
            if (isValidVideoUrl(decoded)) {
                return decoded
            }
        }
        return null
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
