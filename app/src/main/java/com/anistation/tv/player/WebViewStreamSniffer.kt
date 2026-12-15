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
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Universal fallback stream extractor for iframe players (Alloha, CVH, Aksor, Sibnet, or Kodik fallback).
 * Loads the iframe URL inside a detached Android WebView, triggers playback via JS,
 * and sniffs outgoing .m3u8 / .mp4 media requests along with exact Referer headers for ExoPlayer.
 */
object WebViewStreamSniffer {

    private val adKeywords = listOf(
        "doubleclick", "googlesyndication", "adservice", "adfox", "yandex.ru/ads",
        "mc.yandex", "vast", "preroll", "banner", "tracker", "metrics",
    )

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun sniffStreams(
        context: Context,
        iframeUrl: String,
        headers: Map<String, String> = mapOf("Referer" to "https://yummyani.me/"),
        timeoutMs: Long = 13_000L,
    ): List<VideoStream> {
        val found = CompletableDeferred<VideoStream>()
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
                        if (!found.isCompleted && isCandidateMediaUrl(url)) {
                            val reqHeaders = buildMap {
                                put("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
                                val ref = request?.requestHeaders?.get("Referer")
                                    ?: request?.requestHeaders?.get("referer")
                                    ?: iframeUrl
                                put("Referer", ref)
                                request?.requestHeaders?.get("Origin")?.let { put("Origin", it) }
                            }
                            found.complete(
                                VideoStream(
                                    qualityLabel = detectQualityLabel(url),
                                    qualityRank = detectQualityRank(url),
                                    url = url,
                                    headers = reqHeaders,
                                    isHls = url.contains(".m3u8", ignoreCase = true) || url.contains("hls", ignoreCase = true),
                                ),
                            )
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

                wv.loadUrl(iframeUrl, headers)
            }

            val stream = withTimeoutOrNull(timeoutMs) { found.await() }
            if (stream != null) listOf(stream) else emptyList()
        } finally {
            withContext(Dispatchers.Main) {
                webView?.apply {
                    stopLoading()
                    destroy()
                }
            }
        }
    }

    private fun isCandidateMediaUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (adKeywords.any { lower.contains(it) }) return false
        if (lower.contains(".ts") && !lower.contains(".m3u8")) return false
        return lower.contains(".m3u8") ||
            (lower.contains(".mp4") && !lower.contains("preview") && !lower.contains("thumb"))
    }

    private fun detectQualityLabel(url: String): String = when {
        url.contains("1080") -> "1080p"
        url.contains("720") -> "720p"
        url.contains("480") -> "480p"
        url.contains("360") -> "360p"
        else -> "Auto"
    }

    private fun detectQualityRank(url: String): Int = when {
        url.contains("1080") -> 1080
        url.contains("720") -> 720
        url.contains("480") -> 480
        url.contains("360") -> 360
        else -> 720
    }
}
