package com.anistation.tv.player

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.VideoStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

/**
 * Universal fallback stream extractor for iframe players (Alloha, VK, Sibnet, or Kodik/CVH/Aksor fallback).
 * Loads the iframe URL inside a detached Android WebView (wrapped in an `<iframe>` when needed so
 * `window.top !== window` checks pass), triggers playback via JS, collects `.m3u8` / `.mpd` / `.mp4`
 * candidates briefly to prefer master / 1080p+ manifests over lower-resolution variants, and returns
 * direct streams with exact Referer/Origin headers for Media3 ExoPlayer.
 */
object WebViewStreamSniffer {

    private val adKeywords = listOf(
        "doubleclick", "googlesyndication", "adservice", "adfox", "yandex.ru/ads",
        "mc.yandex", "vast", "preroll", "banner", "tracker", "metrics",
        "bumper", "ad_", "/ads/", "googlesyndication",
    )

    private const val SETTLE_WINDOW_MS = 1_600L

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun sniffStreams(
        context: Context,
        iframeUrl: String,
        headers: Map<String, String> = mapOf("Referer" to "https://yummyani.me/"),
        timeoutMs: Long = 13_000L,
    ): List<VideoStream> {
        val firstHit = CompletableDeferred<Unit>()
        val highQualityHit = CompletableDeferred<Unit>()
        val candidates = Collections.synchronizedList(mutableListOf<VideoStream>())
        var webView: WebView? = null

        return try {
            withContext(Dispatchers.Main) {
                val wv = WebView(context.applicationContext)
                webView = wv
                wv.settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    userAgentString = NetworkHelper.DEFAULT_USER_AGENT
                }

                wv.webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse? {
                        val url = request?.url?.toString().orEmpty()
                        if (isCandidateMediaUrl(url)) {
                            val reqHeaders = buildMap {
                                put("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
                                val ref = request?.requestHeaders?.get("Referer")
                                    ?: request?.requestHeaders?.get("referer")
                                    ?: iframeUrl
                                put("Referer", ref)
                                request?.requestHeaders?.get("Origin")?.let { put("Origin", it) }
                            }
                            val lower = url.lowercase()
                            val isDash = lower.contains(".mpd")
                            val isHls = !isDash && (lower.contains(".m3u8") || lower.contains("hls"))
                            val rank = detectQualityRank(url)
                            val stream = VideoStream(
                                qualityLabel = detectQualityLabel(url),
                                qualityRank = rank,
                                url = url,
                                headers = reqHeaders,
                                isHls = isHls,
                                isDash = isDash,
                            )
                            candidates.add(stream)
                            if (!firstHit.isCompleted) {
                                firstHit.complete(Unit)
                            }
                            if (!highQualityHit.isCompleted && isMasterOrHighRes(url, rank)) {
                                highQualityHit.complete(Unit)
                            }
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        // Auto-click common play buttons inside embedded anime players
                        view?.evaluateJavascript(
                            """
                            (function() {
                              var selectors = ['.play_button', '.vjs-big-play-button', '.plyr__control--overlaid', '[class*="play"]', 'button'];
                              for (var i = 0; i < selectors.length; i++) {
                                var el = document.querySelector(selectors[i]);
                                if (el) { try { el.click(); } catch(e) {} }
                              }
                              var v = document.querySelector('video');
                              if (v) { try { v.muted = true; v.play(); } catch(e) {} }
                            })();
                            """.trimIndent(),
                            null,
                        )
                    }
                }

                if (needsIframeHostWrapper(iframeUrl)) {
                    val escaped = iframeUrl.replace("\"", "&quot;")
                    val html = """
                        <!doctype html>
                        <html><body style="margin:0;padding:0;background:#000;">
                        <iframe src="$escaped" allow="autoplay; fullscreen" style="width:100vw;height:100vh;border:0;"></iframe>
                        </body></html>
                    """.trimIndent()
                    val baseHost = headers["Referer"]?.takeIf { it.startsWith("http") } ?: "https://yummyani.me/"
                    wv.loadDataWithBaseURL(baseHost, html, "text/html", "UTF-8", null)
                } else {
                    wv.loadUrl(iframeUrl, headers)
                }
            }

            val gotFirst = withTimeoutOrNull(timeoutMs) { firstHit.await() } != null
            if (gotFirst && !highQualityHit.isCompleted) {
                // Brief settle window so adaptive master.m3u8 / 1080p+ manifests requested right
                // after an initial playlist probe can win over lower-res variants.
                withTimeoutOrNull(SETTLE_WINDOW_MS) { highQualityHit.await() }
                if (!highQualityHit.isCompleted) {
                    delay(150L)
                }
            }

            rankSniffedStreams(synchronized(candidates) { candidates.toList() })
        } finally {
            withContext(Dispatchers.Main) {
                webView?.apply {
                    stopLoading()
                    destroy()
                }
            }
        }
    }

    private fun needsIframeHostWrapper(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("iframecvh") || lower.contains("iframevk")
    }

    internal fun rankSniffedStreams(raw: List<VideoStream>): List<VideoStream> {
        if (raw.isEmpty()) return emptyList()
        return raw
            .distinctBy { it.url }
            .sortedWith(
                compareByDescending<VideoStream> { streamScore(it) }
                    .thenByDescending { it.qualityRank },
            )
    }

    private fun streamScore(stream: VideoStream): Int {
        val lower = stream.url.lowercase()
        val masterBoost = when {
            lower.contains("master.m3u8") || lower.contains("manifest.m3u8") || lower.contains("index.m3u8") -> 5_000
            stream.isDash -> 4_500
            stream.isHls && !hasExplicitLowRes(lower) -> 3_500
            else -> 1_000
        }
        return masterBoost + stream.qualityRank
    }

    private fun isMasterOrHighRes(url: String, rank: Int): Boolean {
        val lower = url.lowercase()
        return rank >= 1080 ||
            lower.contains("master.m3u8") ||
            lower.contains("manifest.m3u8") ||
            lower.contains(".mpd")
    }

    private fun hasExplicitLowRes(lowerUrl: String): Boolean =
        lowerUrl.contains("360") || lowerUrl.contains("480") || lowerUrl.contains("240") || lowerUrl.contains("144")

    private fun isCandidateMediaUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (adKeywords.any { lower.contains(it) }) return false
        if (lower.contains(".ts") && !lower.contains(".m3u8")) return false
        if (lower.contains(".m4s") && !lower.contains(".mpd")) return false
        return lower.contains(".m3u8") ||
            lower.contains(".mpd") ||
            (lower.contains(".mp4") && !lower.contains("preview") && !lower.contains("thumb"))
    }

    internal fun detectQualityLabel(url: String): String {
        val lower = url.lowercase()
        return when {
            lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> "2160p (4K)"
            lower.contains("1440") || lower.contains("2k") || lower.contains("qhd") -> "1440p (2K)"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") -> "480p"
            lower.contains("360") -> "360p"
            lower.contains("master.m3u8") || lower.contains(".mpd") -> "Auto (HD)"
            else -> "Auto"
        }
    }

    internal fun detectQualityRank(url: String): Int {
        val lower = url.lowercase()
        return when {
            lower.contains("2160") || lower.contains("4k") || lower.contains("uhd") -> 2160
            lower.contains("1440") || lower.contains("2k") || lower.contains("qhd") -> 1440
            lower.contains("1080") -> 1080
            lower.contains("720") -> 720
            lower.contains("480") -> 480
            lower.contains("360") -> 360
            lower.contains("master.m3u8") || lower.contains(".mpd") -> 1080
            else -> 720
        }
    }
}
