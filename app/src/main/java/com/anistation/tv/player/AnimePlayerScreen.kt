package com.anistation.tv.player

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class PlaybackRequest(
    val anime: AnimeItem,
    val episodes: List<EpisodeSource>,
    val startIndex: Int,
)

private sealed interface PlayerQualityOption {
    val id: String
    val label: String
    val detail: String?
    val rank: Int

    data object Auto : PlayerQualityOption {
        override val id: String = "auto"
        override val label: String = "Авто"
        override val detail: String = "Подстраивается под сеть"
        override val rank: Int = 0
    }

    data class StreamChoice(val stream: VideoStream) : PlayerQualityOption {
        override val id: String = "stream:${stream.url}"
        override val label: String = stream.qualityLabel
        override val detail: String = if (stream.isHls) "HLS поток" else "MP4 поток"
        override val rank: Int = stream.qualityRank
    }

    data class HlsTrackChoice(
        val group: Tracks.Group,
        val trackIndex: Int,
        val height: Int,
        val bitrateBps: Int,
    ) : PlayerQualityOption {
        override val id: String = "track:${height}_$trackIndex"
        override val label: String = "${height}p"
        override val detail: String? = bitrateBps.takeIf { it > 0 }?.let {
            val mbps = it / 1_000_000.0
            if (mbps >= 1.0) String.format(java.util.Locale.US, "%.1f Мбит/с", mbps)
            else "${it / 1000} Кбит/с"
        }
        override val rank: Int = height
    }
}

@OptIn(UnstableApi::class)
private fun extractHlsVideoTracks(tracks: Tracks): List<PlayerQualityOption.HlsTrackChoice> {
    val byHeight = linkedMapOf<Int, PlayerQualityOption.HlsTrackChoice>()
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_VIDEO) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val fmt = group.getTrackFormat(i)
            val height = fmt.height
            if (height <= 0) continue
            val existing = byHeight[height]
            if (existing == null || fmt.bitrate > existing.bitrateBps) {
                byHeight[height] = PlayerQualityOption.HlsTrackChoice(
                    group = group,
                    trackIndex = i,
                    height = height,
                    bitrateBps = fmt.bitrate,
                )
            }
        }
    }
    return byHeight.values.sortedByDescending { it.height }
}

@OptIn(UnstableApi::class)
@Composable
fun AnimePlayerScreen(
    request: PlaybackRequest,
    repository: AnimeRepository,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = com.anistation.tv.data.local.AppSettings())

    var currentIndex by remember { mutableIntStateOf(request.startIndex.coerceIn(0, (request.episodes.size - 1).coerceAtLeast(0))) }
    val currentEpisode = request.episodes.getOrNull(currentIndex)

    var isResolving by remember { mutableStateOf(true) }
    var resolveStatus by remember { mutableStateOf("Подготовка потока...") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var availableStreams by remember { mutableStateOf<List<VideoStream>>(emptyList()) }
    var selectedStream by remember { mutableStateOf<VideoStream?>(null) }
    var hlsTrackOptions by remember { mutableStateOf<List<PlayerQualityOption.HlsTrackChoice>>(emptyList()) }
    var selectedHlsTrackHeight by remember { mutableStateOf<Int?>(null) } // null = Auto adaptive
    var activeVideoHeight by remember { mutableIntStateOf(0) }
    var fallbackIframeUrl by remember { mutableStateOf<String?>(null) }
    var useWebViewFallback by remember { mutableStateOf(false) }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    var showControls by remember { mutableStateOf(true) }
    var showEpisodeDrawer by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var lastInteractionTs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var resumeToast by remember { mutableStateOf<String?>(null) }
    var nextEpisodeCountdown by remember { mutableIntStateOf(-1) }
    var openingSkippedForEpisode by remember { mutableStateOf(false) }

    val playPauseFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val qualityMenuFocus = remember { FocusRequester() }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    fun touchControls() {
        showControls = true
        lastInteractionTs = System.currentTimeMillis()
    }

    fun persistProgressNow(pushCloud: Boolean) {
        val ep = currentEpisode ?: return
        val pos = if (useWebViewFallback) positionMs else exoPlayer.currentPosition.coerceAtLeast(0L)
        val dur = if (useWebViewFallback) durationMs else exoPlayer.duration.coerceAtLeast(0L)
        if (pos > 3_000L || dur > 0L) {
            scope.launch {
                repository.saveWatchProgress(
                    anime = request.anime,
                    episode = ep,
                    positionMs = pos,
                    durationMs = dur,
                    pushCloud = pushCloud,
                )
            }
        }
    }

    fun applyHlsQualityPreference(preferredHeight: Int?) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (preferredHeight == null || preferredHeight <= 0) {
            builder.clearVideoSizeConstraints()
            selectedHlsTrackHeight = null
        } else {
            val exactTrack = hlsTrackOptions.firstOrNull { it.height == preferredHeight }
                ?: hlsTrackOptions.filter { it.height <= preferredHeight }.maxByOrNull { it.height }
                ?: hlsTrackOptions.minByOrNull { kotlin.math.abs(it.height - preferredHeight) }
            if (exactTrack != null) {
                builder.addOverride(TrackSelectionOverride(exactTrack.group.mediaTrackGroup, exactTrack.trackIndex))
                selectedHlsTrackHeight = exactTrack.height
            } else {
                builder.setMaxVideoSize(Int.MAX_VALUE, preferredHeight)
                selectedHlsTrackHeight = preferredHeight
            }
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun startStreamInExoPlayer(stream: VideoStream, seekToMs: Long, resetTrackConstraint: Boolean = true) {
        val headers = buildMap {
            put("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
            putAll(stream.headers)
        }
        val okFactory = OkHttpDataSource.Factory(NetworkHelper.okHttpClient)
            .setDefaultRequestProperties(headers)
        val mediaSourceFactory = DefaultMediaSourceFactory(okFactory)
        val mediaSource = mediaSourceFactory.createMediaSource(MediaItem.fromUri(stream.url))

        exoPlayer.stop()
        hlsTrackOptions = emptyList()
        activeVideoHeight = 0
        if (resetTrackConstraint) {
            val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            if (settings.preferredQuality > 0 && availableStreams.size <= 1) {
                paramsBuilder.setMaxVideoSize(Int.MAX_VALUE, settings.preferredQuality)
                selectedHlsTrackHeight = settings.preferredQuality
            } else {
                paramsBuilder.clearVideoSizeConstraints()
                selectedHlsTrackHeight = null
            }
            exoPlayer.trackSelectionParameters = paramsBuilder.build()
        }
        exoPlayer.setMediaSource(mediaSource)
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
        if (seekToMs > 0L) {
            exoPlayer.seekTo(seekToMs)
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    // ExoPlayer listener
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    persistProgressNow(pushCloud = true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                if (playbackState == Player.STATE_ENDED) {
                    persistProgressNow(pushCloud = true)
                    if (currentIndex + 1 < request.episodes.size && settings.autoPlayNextEpisode) {
                        nextEpisodeCountdown = 5
                    } else {
                        showControls = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val parsed = extractHlsVideoTracks(tracks)
                if (parsed.isNotEmpty()) {
                    hlsTrackOptions = parsed
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) {
                    activeVideoHeight = videoSize.height
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (fallbackIframeUrl != null && !useWebViewFallback) {
                    useWebViewFallback = true
                    errorMessage = null
                } else {
                    errorMessage = "Ошибка воспроизведения: ${error.errorCodeName}"
                    showControls = true
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            persistProgressNow(pushCloud = true)
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Resolve stream whenever currentIndex changes
    LaunchedEffect(currentIndex) {
        val ep = currentEpisode ?: return@LaunchedEffect
        isResolving = true
        errorMessage = null
        useWebViewFallback = false
        availableStreams = emptyList()
        selectedStream = null
        fallbackIframeUrl = ep.iframeUrl?.let { NetworkHelper.normalizeUrl(it) }
        nextEpisodeCountdown = -1
        openingSkippedForEpisode = false
        resolveStatus = "Загрузка серии ${ep.numberLabel}..."

        val savedProgress = repository.getEpisodeProgress(request.anime.providerId, request.anime.id, ep.numberLabel)
        val resumeMs = if (savedProgress != null && !savedProgress.isWatched && savedProgress.positionMs > 10_000L) {
            savedProgress.positionMs
        } else {
            0L
        }

        when (val resolution = repository.resolveStream(request.anime.providerId, ep)) {
            is StreamResolution.Direct -> {
                availableStreams = resolution.streams
                fallbackIframeUrl = resolution.fallbackIframeUrl ?: fallbackIframeUrl
                val chosen = pickPreferredStream(resolution.streams, settings.preferredQuality)
                selectedStream = chosen
                if (chosen != null) {
                    startStreamInExoPlayer(chosen, resumeMs)
                    if (resumeMs > 10_000L) {
                        resumeToast = "Продолжено с ${formatTimeMs(resumeMs)}"
                    }
                } else {
                    errorMessage = "Потоки видео не найдены"
                }
                isResolving = false
            }

            is StreamResolution.NeedsWebViewSniff -> {
                fallbackIframeUrl = resolution.iframeUrl
                resolveStatus = "Извлечение HLS-потока (${ep.playerName})..."
                val sniffed = WebViewStreamSniffer.sniffStreams(
                    context = context,
                    iframeUrl = resolution.iframeUrl,
                    headers = resolution.headers,
                )
                if (sniffed.isNotEmpty()) {
                    availableStreams = sniffed
                    val chosen = pickPreferredStream(sniffed, settings.preferredQuality)
                    selectedStream = chosen
                    if (chosen != null) {
                        startStreamInExoPlayer(chosen, resumeMs)
                        if (resumeMs > 10_000L) {
                            resumeToast = "Продолжено с ${formatTimeMs(resumeMs)}"
                        }
                    }
                } else {
                    // Seamless fallback to interactive embedded player
                    useWebViewFallback = true
                }
                isResolving = false
            }

            is StreamResolution.Error -> {
                errorMessage = resolution.message
                isResolving = false
            }
        }
    }

    // Clear resume toast automatically
    LaunchedEffect(resumeToast) {
        if (resumeToast != null) {
            delay(3500)
            resumeToast = null
        }
    }

    // Poll position, auto-hide controls, periodic save, and auto-skip opening
    LaunchedEffect(useWebViewFallback, currentIndex) {
        var tick = 0
        while (true) {
            delay(500)
            if (!useWebViewFallback) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur

                // Auto-skip opening if enabled in settings
                val ep = currentEpisode
                val posSec = (positionMs / 1000L).toInt()
                if (
                    settings.autoSkipOpening &&
                    !openingSkippedForEpisode &&
                    ep?.openingStartSec != null &&
                    ep.openingEndSec != null &&
                    posSec in ep.openingStartSec until ep.openingEndSec
                ) {
                    openingSkippedForEpisode = true
                    exoPlayer.seekTo(ep.openingEndSec * 1000L)
                    resumeToast = "Опенинг пропущен"
                }

                // Periodic progress save every ~10 seconds
                tick++
                if (tick % 20 == 0 && exoPlayer.isPlaying) {
                    persistProgressNow(pushCloud = (tick % 60 == 0))
                }
            }

            // Auto-hide controls after 5s of inactivity while playing
            if (
                showControls &&
                !showEpisodeDrawer &&
                !showQualityMenu &&
                isPlaying &&
                errorMessage == null &&
                System.currentTimeMillis() - lastInteractionTs > 5_000L
            ) {
                showControls = false
            }
        }
    }

    // Next episode countdown timer
    LaunchedEffect(nextEpisodeCountdown) {
        if (nextEpisodeCountdown > 0) {
            delay(1000)
            nextEpisodeCountdown -= 1
        } else if (nextEpisodeCountdown == 0) {
            if (currentIndex + 1 < request.episodes.size) {
                persistProgressNow(pushCloud = true)
                currentIndex += 1
            }
            nextEpisodeCountdown = -1
        }
    }

    BackHandler {
        when {
            showEpisodeDrawer -> showEpisodeDrawer = false
            showQualityMenu -> showQualityMenu = false
            nextEpisodeCountdown >= 0 -> nextEpisodeCountdown = -1
            showControls && !isResolving && errorMessage == null && !useWebViewFallback -> showControls = false
            else -> {
                persistProgressNow(pushCloud = true)
                onClose()
            }
        }
    }

    LaunchedEffect(showControls, showQualityMenu) {
        if (showQualityMenu) {
            runCatching { qualityMenuFocus.requestFocus() }
        } else if (showControls && !showEpisodeDrawer) {
            runCatching { playPauseFocus.requestFocus() }
        } else if (!showControls) {
            runCatching { rootFocus.requestFocus() }
        }
    }

    val qualityOptions = remember(availableStreams, hlsTrackOptions) {
        buildList<PlayerQualityOption> {
            if (availableStreams.size > 1) {
                availableStreams.sortedByDescending { it.qualityRank }.forEach {
                    add(PlayerQualityOption.StreamChoice(it))
                }
            } else if (hlsTrackOptions.isNotEmpty()) {
                add(PlayerQualityOption.Auto)
                addAll(hlsTrackOptions)
            } else {
                add(PlayerQualityOption.Auto)
                selectedStream?.let { add(PlayerQualityOption.StreamChoice(it)) }
            }
        }
    }

    val currentQualityBadge = remember(availableStreams, selectedStream, selectedHlsTrackHeight, activeVideoHeight) {
        when {
            availableStreams.size > 1 -> selectedStream?.qualityLabel ?: "Качество"
            selectedHlsTrackHeight != null -> "${selectedHlsTrackHeight}p"
            activeVideoHeight > 0 -> "Авто (${activeVideoHeight}p)"
            selectedStream != null -> selectedStream!!.qualityLabel
            else -> "Качество"
        }
    }

    val currentPosSec = (positionMs / 1000L).toInt()
    val inOpeningWindow = currentEpisode?.openingStartSec != null &&
        currentEpisode.openingEndSec != null &&
        currentPosSec in currentEpisode.openingStartSec until currentEpisode.openingEndSec

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = event.nativeKeyEvent.keyCode

                if (!showControls && !showEpisodeDrawer && !showQualityMenu && !useWebViewFallback) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs.coerceAtLeast(0L)))
                            touchControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                            touchControls()
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> {
                            if (inOpeningWindow && currentEpisode?.openingEndSec != null) {
                                exoPlayer.seekTo(currentEpisode.openingEndSec * 1000L)
                                resumeToast = "Опенинг пропущен"
                            } else if (nextEpisodeCountdown >= 0 && currentIndex + 1 < request.episodes.size) {
                                nextEpisodeCountdown = -1
                                currentIndex += 1
                            } else {
                                touchControls()
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            touchControls()
                            return@onPreviewKeyEvent true
                        }
                    }
                }

                when (code) {
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        touchControls()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        if (currentIndex + 1 < request.episodes.size) {
                            persistProgressNow(pushCloud = true)
                            currentIndex += 1
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        if (currentIndex > 0) {
                            persistProgressNow(pushCloud = true)
                            currentIndex -= 1
                        }
                        true
                    }
                    else -> {
                        lastInteractionTs = System.currentTimeMillis()
                        false
                    }
                }
            },
    ) {
        // 1. Video Surface (Native Media3 ExoPlayer OR WebView fallback)
        if (useWebViewFallback && fallbackIframeUrl != null) {
            EmbeddedWebViewPlayer(
                url = fallbackIframeUrl!!,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        keepScreenOn = true
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = exoPlayer
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 2. Loading / Buffering indicator
        if (isResolving || (isBuffering && !useWebViewFallback && errorMessage == null)) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xBB090B12))
                    .padding(horizontal = 28.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(color = AniColors.AccentCoral, strokeWidth = 3.dp)
                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (isResolving) resolveStatus else "Буферизация...",
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
        }

        // 3. Error overlay
        if (errorMessage != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(18.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.AccentCoral, RoundedCornerShape(18.dp))
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Не удалось воспроизвести", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(errorMessage.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = AniColors.TextSecondary)
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (fallbackIframeUrl != null) {
                        TvActionButton(
                            text = "Открыть в WebView плеере",
                            icon = Icons.Rounded.OpenInBrowser,
                            primary = true,
                            onClick = {
                                errorMessage = null
                                useWebViewFallback = true
                            },
                        )
                    }
                    TvActionButton(
                        text = "Назад",
                        onClick = onClose,
                    )
                }
            }
        }

        // 4. Resume toast pill
        AnimatedVisibility(
            visible = resumeToast != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xDD121624))
                    .border(1.dp, AniColors.AccentCoral, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(resumeToast.orEmpty(), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
            }
        }

        // 5. Netflix-style Skip Opening Floating Button
        AnimatedVisibility(
            visible = inOpeningWindow && !useWebViewFallback && !showEpisodeDrawer,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = if (showControls) 150.dp else 44.dp),
        ) {
            TvActionButton(
                text = "Пропустить опенинг →",
                primary = true,
                onClick = {
                    currentEpisode?.openingEndSec?.let { endSec ->
                        exoPlayer.seekTo(endSec * 1000L)
                        openingSkippedForEpisode = true
                    }
                },
            )
        }

        // 6. Auto-Play Next Episode Overlay
        AnimatedVisibility(
            visible = nextEpisodeCountdown >= 0 && currentIndex + 1 < request.episodes.size,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = 48.dp),
        ) {
            val nextEp = request.episodes.getOrNull(currentIndex + 1)
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xEE121624),
                border = BorderStroke(1.5.dp, AniColors.AccentCoral),
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        text = "Следующая серия через $nextEpisodeCountdown сек",
                        style = MaterialTheme.typography.labelLarge,
                        color = AniColors.AccentGold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Серия ${nextEp?.numberLabel.orEmpty()}",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvActionButton(
                            text = "Включить сейчас",
                            primary = true,
                            onClick = {
                                nextEpisodeCountdown = -1
                                persistProgressNow(pushCloud = true)
                                currentIndex += 1
                            },
                        )
                        TvActionButton(
                            text = "Отмена",
                            onClick = { nextEpisodeCountdown = -1 },
                        )
                    }
                }
            }
        }

        // 7. Cinema Player OSD Controls
        AnimatedVisibility(
            visible = showControls && !showEpisodeDrawer && !showQualityMenu,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color(0xCC090B12),
                                Color.Transparent,
                                Color.Transparent,
                                Color(0xEE090B12),
                            ),
                        ),
                    ),
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopStart)
                        .padding(horizontal = 32.dp, vertical = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlayerIconButton(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Выйти",
                            onClick = {
                                persistProgressNow(pushCloud = true)
                                onClose()
                            },
                        )
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(
                                text = request.anime.title,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = buildList {
                                currentEpisode?.let { add("Серия ${it.numberLabel}") }
                                currentEpisode?.translationName?.takeIf { it.isNotBlank() }?.let { add(it) }
                                if (!useWebViewFallback) add(currentQualityBadge)
                                if (useWebViewFallback) add("WebView режим")
                            }.joinToString(" • ")
                            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFCBD5E1))
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (fallbackIframeUrl != null) {
                            TvActionButton(
                                text = if (useWebViewFallback) "Нативный плеер" else "WebView плеер",
                                icon = Icons.Rounded.OpenInBrowser,
                                onClick = {
                                    if (useWebViewFallback && selectedStream != null) {
                                        useWebViewFallback = false
                                    } else {
                                        useWebViewFallback = !useWebViewFallback
                                    }
                                    touchControls()
                                },
                            )
                        }
                        TvActionButton(
                            text = "Серии (${request.episodes.size})",
                            icon = Icons.AutoMirrored.Rounded.List,
                            onClick = { showEpisodeDrawer = true },
                        )
                    }
                }

                // Bottom Bar (for Native ExoPlayer)
                if (!useWebViewFallback) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 32.dp, vertical = 24.dp),
                    ) {
                        // Timeline Bar
                        val progress = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(formatTimeMs(positionMs), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            Spacer(Modifier.width(14.dp))
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color.White.copy(alpha = 0.25f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(progress)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(AniColors.AccentCoral),
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(formatTimeMs(durationMs), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFFCBD5E1))
                        }

                        Spacer(Modifier.height(16.dp))

                        // Transport Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                PlayerIconButton(
                                    icon = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Предыдущая серия",
                                    enabled = currentIndex > 0,
                                    onClick = {
                                        persistProgressNow(pushCloud = true)
                                        currentIndex -= 1
                                        touchControls()
                                    },
                                )
                                PlayerIconButton(
                                    icon = Icons.Rounded.FastRewind,
                                    contentDescription = "-10 сек",
                                    onClick = {
                                        exoPlayer.seekTo((exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                                        touchControls()
                                    },
                                )
                                PlayerIconButton(
                                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Пауза" else "Играть",
                                    primary = true,
                                    modifier = Modifier.focusRequester(playPauseFocus),
                                    onClick = {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        touchControls()
                                    },
                                )
                                PlayerIconButton(
                                    icon = Icons.Rounded.FastForward,
                                    contentDescription = "+10 сек",
                                    onClick = {
                                        exoPlayer.seekTo((exoPlayer.currentPosition + 10_000L).coerceAtMost(durationMs.coerceAtLeast(0L)))
                                        touchControls()
                                    },
                                )
                                PlayerIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Следующая серия",
                                    enabled = currentIndex + 1 < request.episodes.size,
                                    onClick = {
                                        persistProgressNow(pushCloud = true)
                                        currentIndex += 1
                                        touchControls()
                                    },
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TvActionButton(
                                    text = currentQualityBadge,
                                    icon = Icons.Rounded.HighQuality,
                                    onClick = { showQualityMenu = true },
                                )
                                TvActionButton(
                                    text = "${playbackSpeed}x",
                                    icon = Icons.Rounded.Speed,
                                    onClick = {
                                        val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                        val nextIdx = (speeds.indexOf(playbackSpeed) + 1) % speeds.size
                                        playbackSpeed = speeds[nextIdx]
                                        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                                        touchControls()
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 8. Quality Selector Overlay (works for separate streams AND adaptive HLS playlists)
        if (showQualityMenu) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xBB000000)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = AniColors.BgSurface,
                    border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
                ) {
                    Column(
                        modifier = Modifier
                            .width(340.dp)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Качество видео", style = MaterialTheme.typography.headlineSmall)
                        if (activeVideoHeight > 0) {
                            Text(
                                text = "Сейчас воспроизводится: ${activeVideoHeight}p",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.AccentCyan,
                            )
                        }
                        val focusTargetIdx = qualityOptions.indexOfFirst { opt ->
                            when (opt) {
                                PlayerQualityOption.Auto -> availableStreams.size <= 1 && selectedHlsTrackHeight == null
                                is PlayerQualityOption.StreamChoice -> opt.stream.url == selectedStream?.url && (availableStreams.size > 1 || selectedHlsTrackHeight != null)
                                is PlayerQualityOption.HlsTrackChoice -> selectedHlsTrackHeight == opt.height
                            }
                        }.coerceAtLeast(0)
                        qualityOptions.forEachIndexed { idx, option ->
                            val isSelected = when (option) {
                                PlayerQualityOption.Auto -> availableStreams.size <= 1 && selectedHlsTrackHeight == null
                                is PlayerQualityOption.StreamChoice -> option.stream.url == selectedStream?.url && (availableStreams.size > 1 || selectedHlsTrackHeight != null)
                                is PlayerQualityOption.HlsTrackChoice -> selectedHlsTrackHeight == option.height
                            }
                            val label = if (option.detail != null) "${option.label}  •  ${option.detail}" else option.label
                            TvActionButton(
                                text = label,
                                selected = isSelected,
                                primary = isSelected,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == focusTargetIdx) Modifier.focusRequester(qualityMenuFocus) else Modifier),
                                onClick = {
                                    when (option) {
                                        PlayerQualityOption.Auto -> {
                                            applyHlsQualityPreference(null)
                                            scope.launch { repository.settingsStore.setPreferredQuality(0) }
                                            resumeToast = "Качество: Авто"
                                        }
                                        is PlayerQualityOption.HlsTrackChoice -> {
                                            applyHlsQualityPreference(option.height)
                                            scope.launch { repository.settingsStore.setPreferredQuality(option.height) }
                                            resumeToast = "Качество: ${option.label}"
                                        }
                                        is PlayerQualityOption.StreamChoice -> {
                                            if (option.stream.url != selectedStream?.url) {
                                                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                                selectedStream = option.stream
                                                startStreamInExoPlayer(option.stream, pos, resetTrackConstraint = false)
                                            }
                                            scope.launch { repository.settingsStore.setPreferredQuality(option.stream.qualityRank) }
                                            resumeToast = "Качество: ${option.label}"
                                        }
                                    }
                                    showQualityMenu = false
                                    touchControls()
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TvActionButton(
                            text = "Закрыть",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { showQualityMenu = false },
                        )
                    }
                }
            }
        }

        // 9. Quick In-Player Episode Drawer
        if (showEpisodeDrawer) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Column(
                    modifier = Modifier
                        .width(360.dp)
                        .fillMaxHeight()
                        .background(AniColors.BgSurface)
                        .border(1.dp, AniColors.BorderSubtle)
                        .padding(20.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Список серий", style = MaterialTheme.typography.headlineSmall)
                        TvActionButton(text = "Закрыть", onClick = { showEpisodeDrawer = false })
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(request.episodes) { idx, ep ->
                            val isCurrent = idx == currentIndex
                            TvActionButton(
                                text = buildString {
                                    append("Серия ${ep.numberLabel}")
                                    ep.title?.takeIf { it.isNotBlank() }?.let { append(" — $it") }
                                },
                                selected = isCurrent,
                                primary = isCurrent,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    persistProgressNow(pushCloud = true)
                                    currentIndex = idx
                                    showEpisodeDrawer = false
                                    touchControls()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun pickPreferredStream(streams: List<VideoStream>, preferredQuality: Int): VideoStream? {
    if (streams.isEmpty()) return null
    if (preferredQuality <= 0) {
        // Auto mode: pick highest quality stream (adaptive HLS or best available resolution)
        return streams.maxByOrNull { it.qualityRank }
    }
    return streams.firstOrNull { it.qualityRank == preferredQuality }
        ?: streams.filter { it.qualityRank <= preferredQuality }.maxByOrNull { it.qualityRank }
        ?: streams.minByOrNull { it.qualityRank }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val bg = when {
        !enabled -> Color(0x33FFFFFF)
        focused -> Color.White
        primary -> AniColors.AccentCoral
        else -> Color(0x55181E30)
    }
    val tint = when {
        !enabled -> Color(0x66FFFFFF)
        focused -> AniColors.BgObsidian
        else -> Color.White
    }

    Box(
        modifier = modifier
            .size(if (primary) 54.dp else 44.dp)
            .clip(CircleShape)
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, if (focused) AniColors.AccentCoral else Color(0x44FFFFFF), CircleShape)
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(enabled = enabled, interactionSource = interactionSource),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(if (primary) 28.dp else 22.dp),
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmbeddedWebViewPlayer(
    url: String,
    modifier: Modifier = Modifier,
) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
                setBackgroundColor(android.graphics.Color.BLACK)
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    mediaPlaybackRequiresUserGesture = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    userAgentString = NetworkHelper.DEFAULT_USER_AGENT
                }
                webChromeClient = WebChromeClient()
                webViewClient = WebViewClient()
                loadUrl(url, mapOf("Referer" to "https://yummyani.me/"))
            }
        },
        update = { view ->
            if (view.url != url) {
                view.loadUrl(url, mapOf("Referer" to "https://yummyani.me/"))
            }
        },
        modifier = modifier,
    )
}
