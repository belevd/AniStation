package com.anistation.tv.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

object NetworkHelper {
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    fun normalizeUrl(raw: String?, defaultHost: String = "https://yummyani.me"): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        return when {
            value.startsWith("https://") || value.startsWith("http://") -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> defaultHost.trimEnd('/') + value
            else -> value
        }
    }

    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> reqBuilder.header(k, v) }
        okHttpClient.newCall(reqBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code}: ${body.take(240)}")
            }
            body
        }
    }

    suspend fun requestJson(
        method: String,
        url: String,
        headers: Map<String, String> = emptyMap(),
        jsonBody: String? = null,
    ): Pair<Int, JsonElement?> = withContext(Dispatchers.IO) {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val body: RequestBody? = when {
            jsonBody != null -> jsonBody.toRequestBody(mediaType)
            method in setOf("POST", "PUT", "PATCH") -> "{}".toRequestBody(mediaType)
            else -> null
        }

        val headerBuilder = Headers.Builder().add("User-Agent", DEFAULT_USER_AGENT)
        headers.forEach { (k, v) -> if (v.isNotBlank()) headerBuilder.set(k, v) }

        val request = Request.Builder()
            .url(url)
            .headers(headerBuilder.build())
            .method(method, body)
            .build()

        okHttpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val parsed = if (raw.isNotBlank()) {
                runCatching { json.parseToJsonElement(raw) }.getOrNull()
            } else {
                null
            }
            response.code to parsed
        }
    }
}
