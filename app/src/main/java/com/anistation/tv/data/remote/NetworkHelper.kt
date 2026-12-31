package com.anistation.tv.data.remote

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.dnsoverhttps.DnsOverHttps
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

enum class DohProvider(
    val id: String,
    val labelRu: String,
    val dohUrl: String?,
    val bootstrapIps: List<String>,
) {
    OFF("off", "Системный DNS", null, emptyList()),
    CLOUDFLARE(
        "cloudflare",
        "Cloudflare (1.1.1.1)",
        "https://cloudflare-dns.com/dns-query",
        listOf("1.1.1.1", "1.0.0.1"),
    ),
    GOOGLE(
        "google",
        "Google (8.8.8.8)",
        "https://dns.google/dns-query",
        listOf("8.8.8.8", "8.8.4.4"),
    ),
    ADGUARD(
        "adguard",
        "AdGuard DNS",
        "https://dns.adguard-dns.com/dns-query",
        listOf("94.140.14.14", "94.140.15.15"),
    );

    companion object {
        fun fromId(id: String?): DohProvider = entries.firstOrNull { it.id == id } ?: OFF
    }
}

object NetworkHelper {
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 11; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    val json: Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val sharedConnectionPool = ConnectionPool(16, 5, TimeUnit.MINUTES)

    @Volatile
    var okHttpClient: OkHttpClient = buildDefaultClient()
        private set

    @Volatile
    var imageOkHttpClient: OkHttpClient = buildImageClient(okHttpClient)
        private set

    @Volatile
    var activeDohProvider: DohProvider = DohProvider.OFF
        private set

    @Volatile
    private var dohConfiguredOnce: Boolean = false

    @Volatile
    private var pendingDohInit: CompletableDeferred<Unit>? = null

    fun markDohInitPending() {
        synchronized(this) {
            if (!dohConfiguredOnce && pendingDohInit == null) {
                pendingDohInit = CompletableDeferred()
            }
        }
    }

    suspend fun awaitDohConfigured(timeoutMs: Long = 600L) {
        val deferred = pendingDohInit ?: return
        if (deferred.isCompleted) return
        withTimeoutOrNull(timeoutMs) {
            deferred.await()
        }
    }

    private fun buildDefaultClient(): OkHttpClient = OkHttpClient.Builder()
        .connectionPool(sharedConnectionPool)
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 64
                maxRequestsPerHost = 12
            },
        )
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private fun buildImageClient(baseClient: OkHttpClient): OkHttpClient = baseClient.newBuilder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 48
                maxRequestsPerHost = 8
            },
        )
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    @Synchronized
    fun configureDoh(provider: DohProvider) {
        if (dohConfiguredOnce && activeDohProvider == provider) {
            pendingDohInit?.complete(Unit)
            return
        }
        val dohUrl = provider.dohUrl
        if (provider == DohProvider.OFF || dohUrl.isNullOrBlank()) {
            if (activeDohProvider != DohProvider.OFF) {
                val defaultClient = buildDefaultClient()
                okHttpClient = defaultClient
                imageOkHttpClient = buildImageClient(defaultClient)
                activeDohProvider = DohProvider.OFF
            }
            dohConfiguredOnce = true
            pendingDohInit?.complete(Unit)
            return
        }

        val configuredClient = runCatching {
            val bootstrapClient = buildDefaultClient()
            val dohDns = DnsOverHttps.Builder()
                .client(bootstrapClient)
                .url(dohUrl.toHttpUrl())
                .bootstrapDnsHosts(provider.bootstrapIps.map { InetAddress.getByName(it) })
                .build()

            bootstrapClient.newBuilder()
                .dns(dohDns)
                .build()
        }.getOrNull()

        if (configuredClient != null) {
            okHttpClient = configuredClient
            imageOkHttpClient = buildImageClient(configuredClient)
            activeDohProvider = provider
        } else if (activeDohProvider != DohProvider.OFF) {
            val defaultClient = buildDefaultClient()
            okHttpClient = defaultClient
            imageOkHttpClient = buildImageClient(defaultClient)
            activeDohProvider = DohProvider.OFF
        }
        dohConfiguredOnce = true
        pendingDohInit?.complete(Unit)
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
        awaitDohConfigured()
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
        awaitDohConfigured()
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
