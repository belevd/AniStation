package com.anistation.tv.domain.model

import android.content.Context
import android.content.Intent
import android.net.Uri
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Pure YouTube trailer ID/URL normalization and TV-safe system Intent launcher (#43).
 */
object TrailerUtils {

    private val YOUTUBE_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,20}$")

    fun extractYoutubeVideoId(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        if (YOUTUBE_ID_REGEX.matches(trimmed)) {
            return trimmed
        }

        val normalized = when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> "https://$trimmed"
        }
        val url = normalized.toHttpUrlOrNull() ?: return null
        val host = url.host.lowercase()
        val path = url.pathSegments.filter { it.isNotBlank() }

        return when {
            host == "youtu.be" || host.endsWith(".youtu.be") -> {
                path.firstOrNull()?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
            }
            host.contains("youtube.com") || host.contains("youtube-nocookie.com") -> {
                val queryV = url.queryParameter("v")?.trim()?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
                if (queryV != null) return queryV
                when (path.firstOrNull()?.lowercase()) {
                    "embed", "shorts", "live", "v" -> {
                        path.getOrNull(1)?.takeIf { YOUTUBE_ID_REGEX.matches(it) }
                    }
                    else -> null
                }
            }
            else -> null
        }
    }

    fun buildYoutubeWatchUrl(videoId: String): String =
        "https://www.youtube.com/watch?v=$videoId"

    fun normalizeTrailerUrl(rawUrl: String?, youtubeId: String? = null): String? {
        val cleanId = youtubeId?.let(::extractYoutubeVideoId) ?: extractYoutubeVideoId(rawUrl)
        return cleanId?.let(::buildYoutubeWatchUrl)
    }

    /**
     * Resolves an external video-client Intent (SmartTube / YouTube / system handler) without
     * falling back to an embedded WebView. Returns `null` when no capable app exists.
     */
    fun resolvePlayIntent(context: Context, trailerUrl: String?): Intent? {
        val normalizedUrl = normalizeTrailerUrl(trailerUrl) ?: return null
        val pm = context.packageManager ?: return null

        val httpsIntent = Intent(Intent.ACTION_VIEW, Uri.parse(normalizedUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolveHttps = runCatching {
            httpsIntent.resolveActivity(pm) != null
        }.getOrDefault(false)
        if (canResolveHttps) {
            return httpsIntent
        }

        val videoId = extractYoutubeVideoId(normalizedUrl) ?: return null
        val vndIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId")).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canResolveVnd = runCatching {
            vndIntent.resolveActivity(pm) != null
        }.getOrDefault(false)
        return if (canResolveVnd) vndIntent else null
    }

    fun launchTrailer(context: Context, intent: Intent): Result<Unit> = runCatching {
        context.startActivity(intent)
    }
}
