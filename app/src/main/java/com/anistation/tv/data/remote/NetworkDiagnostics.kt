package com.anistation.tv.data.remote

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

data class EndpointDiagnostic(
    val name: String,
    val host: String,
    val reachable: Boolean,
    val httpCode: Int?,
    val latencyMs: Long,
    val error: String?,
)

object NetworkDiagnostics {

    private data class DiagnosticTarget(
        val name: String,
        val host: String,
        val url: String,
        val userAgent: String = NetworkHelper.DEFAULT_USER_AGENT,
        val allow4xx: Boolean = false,
    )

    private val targets = listOf(
        DiagnosticTarget(
            name = "YummyAnime API",
            host = "api.yani.tv",
            url = "https://api.yani.tv/anime?limit=1",
        ),
        DiagnosticTarget(
            name = "AniLibria API",
            host = "aniliberty.top",
            url = "https://aniliberty.top/api/v1/anime/releases/latest?limit=1",
        ),
        DiagnosticTarget(
            name = "Shikimori API",
            host = "shikimori.io",
            url = "https://shikimori.io/api/animes?limit=1",
            userAgent = "AniStationTV/1.3",
        ),
        DiagnosticTarget(
            name = "Kodik Балансер",
            host = "kodikplayer.com",
            url = "https://kodikplayer.com/",
            allow4xx = true,
        ),
        DiagnosticTarget(
            name = "AnimeGO / Aniboom",
            host = "animego.me",
            url = "https://animego.me/",
            allow4xx = true,
        ),
        DiagnosticTarget(
            name = "SameBand (StudioBand)",
            host = "sameband.studio",
            url = "https://sameband.studio/",
            allow4xx = true,
        ),
    )

    suspend fun runDiagnostics(): List<EndpointDiagnostic> = withContext(Dispatchers.IO) {
        val client = NetworkHelper.okHttpClient.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()

        coroutineScope {
            targets.map { target ->
                async { probeEndpoint(client, target) }
            }.awaitAll()
        }
    }

    private fun probeEndpoint(
        client: OkHttpClient,
        target: DiagnosticTarget,
    ): EndpointDiagnostic {
        val startedNs = System.nanoTime()
        return try {
            val request = Request.Builder()
                .url(target.url)
                .header("User-Agent", target.userAgent)
                .get()
                .build()

            client.newCall(request).execute().use { response ->
                val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
                val code = response.code
                val reachable = if (target.allow4xx) {
                    code in 200..499
                } else {
                    code in 200..399
                }
                EndpointDiagnostic(
                    name = target.name,
                    host = target.host,
                    reachable = reachable,
                    httpCode = code,
                    latencyMs = elapsedMs,
                    error = if (reachable) null else "HTTP $code",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(0L)
            EndpointDiagnostic(
                name = target.name,
                host = target.host,
                reachable = false,
                httpCode = null,
                latencyMs = elapsedMs,
                error = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName,
            )
        }
    }
}
