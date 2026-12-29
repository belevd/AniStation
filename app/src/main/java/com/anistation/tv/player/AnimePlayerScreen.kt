package com.anistation.tv.player

import android.annotation.SuppressLint
import android.os.Looper
import android.util.TypedValue
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.remote.JikanAnimeMetadata
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.EpisodeTag
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.TimelinePreviewTiles
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.ui.components.DubbingFilterBar
import com.anistation.tv.ui.components.DubbingPickerEmptyState
import com.anistation.tv.ui.components.DubbingPickerEntryRow
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

private enum class ControlsFocusTarget {
    PLAY_PAUSE,
    EPISODES_BUTTON,
    SETTINGS_BUTTON,
    TIMELINE,
}

private enum class SettingsRowTarget {
    DEFAULT,
    DUBBING,
    QUALITY,
    VIDEO_ENHANCE,
    AUDIO_BOOST,
    SUBTITLES,
    SLEEP,
}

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
        override val detail: String = when {
            stream.isDash -> "DASH поток"
            stream.isHls -> "HLS поток"
            else -> "MP4 поток"
        }
        override val rank: Int = stream.qualityRank
    }

    data class HlsTrackChoice(
        val group: Tracks.Group,
        val trackIndex: Int,
        val height: Int,
        val bitrateBps: Int,
    ) : PlayerQualityOption {
        override val id: String = "track:${height}_$trackIndex"
        override val label: String = PlayerLogic.formatResolutionLabel(height)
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
private fun applySubtitleStyle(playerView: PlayerView, sizeSp: Int, bgOpacityPercent: Int) {
    val subtitleView = playerView.subtitleView ?: return
    val clampedOpacity = bgOpacityPercent.coerceIn(0, 100)
    val clampedSizeSp = sizeSp.coerceIn(14, 36)
    val bgColor = android.graphics.Color.argb((clampedOpacity * 255) / 100, 0, 0, 0)
    val captionStyle = CaptionStyleCompat(
        android.graphics.Color.WHITE,
        bgColor,
        android.graphics.Color.TRANSPARENT,
        CaptionStyleCompat.EDGE_TYPE_OUTLINE,
        android.graphics.Color.BLACK,
        null,
    )
    subtitleView.setApplyEmbeddedStyles(false)
    subtitleView.setApplyEmbeddedFontSizes(false)
    subtitleView.setStyle(captionStyle)
    subtitleView.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, clampedSizeSp.toFloat())
    subtitleView.setBottomPaddingFraction(0.08f)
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
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())

    val aspectMode = VideoAspectMode.fromStored(settings.aspectRatioMode)
    val currentAudioBoost = AudioBoostPreset.fromGainDb(settings.audioBoostDb)
    val currentVideoEnhanceMode = VideoEnhanceMode.fromStored(settings.videoEnhanceMode)
    val currentVideoEnhanceIntensity = VideoEnhanceMode.sanitizeIntensity(settings.videoEnhanceIntensity)
    val currentVideoEnhanceMaxSource = VideoEnhanceMaxSource.fromStored(settings.videoEnhanceMaxSource)
    val resizeModeInt = when (aspectMode) {
        VideoAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        VideoAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        VideoAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    }

    val allAltTitles = remember(request) {
        (listOfNotNull(request.anime.originalTitle) + request.otherTitles).distinct()
    }
    var jikanMetadata by remember(request.anime.compositeKey) {
        mutableStateOf<JikanAnimeMetadata?>(null)
    }
    LaunchedEffect(request.anime.compositeKey, request.anime.shikimoriId) {
        val shikiId = request.anime.shikimoriId?.takeIf { it > 0 } ?: return@LaunchedEffect
        val loaded = runCatching {
            repository.loadJikanMetadata(
                malId = shikiId,
                includeTrailer = false,
                includeEpisodes = true,
            )
        }.getOrNull()
        if (loaded != null) {
            jikanMetadata = loaded
        }
    }

    var activeGroupIndex by remember(request) {
        mutableIntStateOf(
            if (request.episodeGroups.isNotEmpty()) {
                request.initialGroupIndex.coerceIn(0, request.episodeGroups.lastIndex)
            } else {
                0
            },
        )
    }
    val effectiveEpisodeGroups by remember(request, allAltTitles) {
        derivedStateOf {
            val propagated = EpisodeMetadataEnricher.propagateProviderEpisodeTitles(request.episodeGroups)
            EpisodeMetadataEnricher.applyJikanMetadataToGroups(
                groups = propagated,
                metadata = jikanMetadata,
                animeTitle = request.anime.title,
                otherTitles = allAltTitles,
            )
        }
    }
    val effectiveFallbackEpisodes by remember(request, allAltTitles) {
        derivedStateOf {
            EpisodeMetadataEnricher.applyJikanMetadataToEpisodes(
                episodes = request.episodes,
                metadata = jikanMetadata,
                animeTitle = request.anime.title,
                otherTitles = allAltTitles,
            )
        }
    }
    val activeEpisodes by remember(request) {
        derivedStateOf {
            effectiveEpisodeGroups.getOrNull(activeGroupIndex)?.episodes ?: effectiveFallbackEpisodes
        }
    }
    var currentIndex by remember(request) {
        mutableIntStateOf(request.startIndex.coerceIn(0, (activeEpisodes.size - 1).coerceAtLeast(0)))
    }
    val currentEpisode by remember(request) {
        derivedStateOf {
            activeEpisodes.getOrNull(currentIndex)
        }
    }
    val compatibleGroupsCount by remember(request) {
        derivedStateOf {
            DubbingPickerLogic.countGroupsWithEpisode(request.episodeGroups, currentEpisode)
        }
    }
    val nextEpisodeIndex by remember(request) {
        derivedStateOf {
            PlayerLogic.findNextPlayableEpisodeIndex(
                episodes = activeEpisodes,
                currentIndex = currentIndex,
                skipFillers = settings.skipFillers,
            ) { ep ->
                EpisodeMetadataEnricher.resolveEpisodeTag(
                    episode = ep,
                    animeTitle = request.anime.title,
                    otherTitles = allAltTitles,
                ).shouldSkipWhenSkipFillersEnabled
            }
        }
    }
    val hasNextEpisode = nextEpisodeIndex != null

    var isResolving by remember { mutableStateOf(true) }
    var loadedEpisodeId by remember { mutableStateOf<String?>(null) }
    var completedEpisodeId by remember { mutableStateOf<String?>(null) }
    var resolveStatus by remember { mutableStateOf("Подготовка потока...") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var availableStreams by remember { mutableStateOf<List<VideoStream>>(emptyList()) }
    var selectedStream by remember { mutableStateOf<VideoStream?>(null) }
    var previewTiles by remember { mutableStateOf<TimelinePreviewTiles?>(null) }
    val previewLoader = remember(previewTiles) { previewTiles?.let { TimelinePreviewLoader(it) } }
    DisposableEffect(previewLoader) {
        onDispose { previewLoader?.clear() }
    }
    var hlsTrackOptions by remember { mutableStateOf<List<PlayerQualityOption.HlsTrackChoice>>(emptyList()) }
    var selectedHlsTrackHeight by remember { mutableStateOf<Int?>(null) } // null = Auto adaptive
    var userSelectedAutoQuality by remember { mutableStateOf(false) }
    var activeVideoWidth by remember { mutableIntStateOf(0) }
    var activeVideoHeight by remember { mutableIntStateOf(0) }
    var fallbackIframeUrl by remember { mutableStateOf<String?>(null) }
    var useWebViewFallback by remember { mutableStateOf(false) }
    var lastFailedEpisodeNumber by remember(request) { mutableStateOf<String?>(null) }
    val failedGroupIndicesForEpisode = remember(request) { mutableSetOf<Int>() }

    // Next-episode stream prefetch (#40)
    val streamPrefetcher = remember(request) {
        EpisodeStreamPrefetcher(resolveStream = repository::resolveStream)
    }
    DisposableEffect(streamPrefetcher) {
        onDispose { streamPrefetcher.invalidateAll() }
    }
    var forceFreshResolveSeq by remember(request) { mutableIntStateOf(0) }
    var bypassPrefetchKey by remember(request) { mutableStateOf<String?>(null) }
    var usedPrefetchForCurrentEpisode by remember(request) { mutableStateOf(false) }

    // Audio boost controller (#42)
    val audioBoostController = remember { AudioBoostController() }
    DisposableEffect(audioBoostController) {
        onDispose { audioBoostController.release() }
    }
    var lastWarnedAudioBoostUnsupported by remember { mutableStateOf(false) }

    // Real-time GPU Video Enhancement / Upscaler (Media3 GlEffect)
    var showVideoEnhanceMenu by remember { mutableStateOf(false) }
    var compareOriginalActive by remember { mutableStateOf(false) }
    val currentVideoEnhanceConfig = VideoEnhanceConfig(
        mode = currentVideoEnhanceMode,
        intensityPercent = currentVideoEnhanceIntensity,
        maxSource = currentVideoEnhanceMaxSource,
        bypassCompareOriginal = compareOriginalActive && showVideoEnhanceMenu,
    )
    val videoEnhanceConfigRef = remember { AtomicReference(currentVideoEnhanceConfig) }
    SideEffect {
        videoEnhanceConfigRef.set(currentVideoEnhanceConfig)
    }
    val videoEnhanceEffect = remember { AnimeUpscalerGlEffect(videoEnhanceConfigRef) }
    val videoEnhanceWatchdog = remember { VideoEnhanceWatchdog() }
    var glEffectAttached by remember { mutableStateOf(false) }
    var glEffectUpscaleTarget by remember { mutableStateOf(false) }
    var videoEnhanceFailedForSession by remember { mutableStateOf(false) }
    LaunchedEffect(showVideoEnhanceMenu) {
        if (!showVideoEnhanceMenu && compareOriginalActive) {
            compareOriginalActive = false
        }
    }
    val runtimeEnhanceStatus = VideoEnhanceLogic.resolveRuntimeStatus(
        config = currentVideoEnhanceConfig,
        activeVideoWidth = activeVideoWidth,
        activeVideoHeight = activeVideoHeight,
        fallbackQualityRank = selectedHlsTrackHeight ?: selectedStream?.qualityRank ?: 0,
    )

    // Optional Debug HUD state (#44)
    var showDebugHud by remember(settings.debugHudEnabled) { mutableStateOf(settings.debugHudEnabled) }
    var debugStats by remember { mutableStateOf(PlayerDebugStats()) }
    var bandwidthEstimateBps by remember { mutableLongStateOf(0L) }
    var droppedFramesAccumulated by remember { mutableIntStateOf(0) }

    var isPlaying by remember { mutableStateOf(false) }
    var isBuffering by remember { mutableStateOf(true) }
    var isPlaybackEnded by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var pendingSeekMs by remember { mutableStateOf<Long?>(null) }

    var showControls by remember { mutableStateOf(true) }
    var showEpisodeDrawer by remember { mutableStateOf(false) }
    var showDubbingDrawer by remember { mutableStateOf(false) }
    var showQualityMenu by remember { mutableStateOf(false) }
    var showAudioBoostMenu by remember { mutableStateOf(false) }
    var showSubtitleMenu by remember { mutableStateOf(false) }
    var showSleepMenu by remember { mutableStateOf(false) }
    var showSettingsDrawer by remember { mutableStateOf(false) }
    var returnToSettingsOnSubClose by remember { mutableStateOf(false) }
    var controlsFocusTarget by remember { mutableStateOf(ControlsFocusTarget.PLAY_PAUSE) }
    var settingsRowFocusTarget by remember { mutableStateOf(SettingsRowTarget.DEFAULT) }
    var focusRestoreSeq by remember { mutableIntStateOf(0) }
    var skipOpeningButtonFocused by remember { mutableStateOf(false) }
    var endingButtonFocused by remember { mutableStateOf(false) }
    var countdownCardFocused by remember { mutableStateOf(false) }
    var focusedControlLabel by remember { mutableStateOf<String?>(null) }

    // Timeline scrub state (#28)
    var isTimelineFocused by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableStateOf<Long?>(null) }
    var scrubDirection by remember { mutableIntStateOf(0) }
    var scrubLastEventTs by remember { mutableLongStateOf(0L) }
    var scrubBurstCount by remember { mutableIntStateOf(0) }
    var loadedPreviewFrame by remember { mutableStateOf<TimelinePreviewFrame?>(null) }
    var isLoadingPreviewFrame by remember { mutableStateOf(false) }

    // Non-interactive quick-seek HUD state when controls are hidden (#29)
    var quickSeekHudText by remember { mutableStateOf<String?>(null) }
    var quickSeekHudTargetMs by remember { mutableLongStateOf(0L) }
    var quickSeekHudSeq by remember { mutableIntStateOf(0) }

    var sleepTimerMode by remember { mutableStateOf(SleepTimerMode.OFF) }
    var sleepRemainingSec by remember { mutableIntStateOf(0) }
    var sleepRemainingEpisodes by remember { mutableIntStateOf(0) }
    var sleepTimerTriggered by remember { mutableStateOf(false) }
    var sleepEpisodeCountedForEpisode by remember { mutableStateOf(false) }
    var lastInteractionTs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastSeekDirection by remember { mutableIntStateOf(0) }
    var lastSeekEventTs by remember { mutableLongStateOf(0L) }
    var seekBurstCount by remember { mutableIntStateOf(0) }
    var resumeToast by remember { mutableStateOf<String?>(null) }
    var resumeToastSeq by remember { mutableIntStateOf(0) }
    var nextEpisodeCountdown by remember { mutableIntStateOf(-1) }
    var openingSkippedForEpisode by remember { mutableStateOf(false) }
    var endingDismissedForEpisode by remember { mutableStateOf(false) }
    var endingAutoCountdownStarted by remember { mutableStateOf(false) }

    val playPauseFocus = remember { FocusRequester() }
    val episodesButtonFocus = remember { FocusRequester() }
    val settingsButtonFocus = remember { FocusRequester() }
    val timelineFocus = remember { FocusRequester() }
    val topBarBackFocus = remember { FocusRequester() }
    val rootFocus = remember { FocusRequester() }
    val qualityMenuFocus = remember { FocusRequester() }
    val videoEnhanceMenuFocus = remember { FocusRequester() }
    val audioBoostMenuFocus = remember { FocusRequester() }
    val subtitleMenuFocus = remember { FocusRequester() }
    val sleepMenuFocus = remember { FocusRequester() }
    val sleepTriggeredFocus = remember { FocusRequester() }
    val countdownPlayNowFocus = remember { FocusRequester() }
    val episodeDrawerFocus = remember { FocusRequester() }
    val settingsDrawerFocus = remember { FocusRequester() }
    val settingsDubbingFocus = remember { FocusRequester() }
    val settingsQualityFocus = remember { FocusRequester() }
    val settingsVideoEnhanceFocus = remember { FocusRequester() }
    val settingsAudioBoostFocus = remember { FocusRequester() }
    val settingsSubtitlesFocus = remember { FocusRequester() }
    val settingsSleepFocus = remember { FocusRequester() }
    val errorPrimaryFocus = remember { FocusRequester() }

    val exoPlayer = remember {
        ExoPlayer.Builder(context)
            .setLooper(Looper.getMainLooper())
            .build()
            .apply {
                playWhenReady = true
            }
    }
    var audioSessionId by remember(exoPlayer) { mutableIntStateOf(exoPlayer.audioSessionId) }

    fun touchControls(target: ControlsFocusTarget? = null) {
        if (target != null) {
            controlsFocusTarget = target
        }
        val wasHidden = !showControls
        showControls = true
        lastInteractionTs = System.currentTimeMillis()
        if (!wasHidden && target != null) {
            focusRestoreSeq += 1
        }
    }

    fun hideControlsFromUser() {
        scrubPositionMs = null
        scrubBurstCount = 0
        isTimelineFocused = false
        showControls = false
    }

    fun closeSubMenuToSettingsOrControls(settingsRow: SettingsRowTarget = SettingsRowTarget.DEFAULT) {
        if (returnToSettingsOnSubClose) {
            returnToSettingsOnSubClose = false
            settingsRowFocusTarget = settingsRow
            showSettingsDrawer = true
        } else {
            touchControls(ControlsFocusTarget.PLAY_PAUSE)
        }
    }

    fun showToast(message: String) {
        resumeToast = message
        resumeToastSeq += 1
    }

    fun performSmartSeek(direction: Int, openControls: Boolean) {
        val now = System.currentTimeMillis()
        if (now - lastSeekEventTs <= PlayerLogic.SEEK_BURST_WINDOW_MS && lastSeekDirection == direction) {
            seekBurstCount += 1
        } else {
            seekBurstCount = 1
        }
        lastSeekDirection = direction
        lastSeekEventTs = now

        val stepSec = PlayerLogic.computeAcceleratedSeekStepSec(seekBurstCount)
        val deltaMs = direction * stepSec * 1000L
        val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs.coerceAtLeast(0L)
        val targetMs = (exoPlayer.currentPosition + deltaMs).let { pos ->
            if (maxDur > 0L) pos.coerceIn(0L, maxDur) else pos.coerceAtLeast(0L)
        }
        exoPlayer.seekTo(targetMs)
        positionMs = targetMs
        val sign = if (direction > 0) "+" else "-"
        if (openControls) {
            showToast("$sign$stepSec сек")
            touchControls()
        } else {
            quickSeekHudText = "$sign$stepSec сек"
            quickSeekHudTargetMs = targetMs
            quickSeekHudSeq += 1
        }
    }

    fun persistProgressNow(pushCloud: Boolean, markCompleted: Boolean = false) {
        val ep = currentEpisode ?: return
        val effectiveCompleted = markCompleted || completedEpisodeId == ep.id
        if (!effectiveCompleted && (isResolving || loadedEpisodeId != ep.id)) return
        if (effectiveCompleted) {
            completedEpisodeId = ep.id
        }
        val rawPos = if (useWebViewFallback) positionMs else exoPlayer.currentPosition.coerceAtLeast(0L)
        val rawDur = if (useWebViewFallback) durationMs else exoPlayer.duration.coerceAtLeast(0L)
        val effectiveDur = rawDur.takeIf { it > 0L } ?: ((ep.durationSec ?: 0) * 1000L)
        val effectivePos = if (effectiveCompleted) {
            PlayerLogic.completedPositionMsForSkip(effectiveDur, rawPos)
        } else {
            rawPos
        }
        if (effectivePos > 3_000L || effectiveDur > 0L) {
            val remainingEpisodes = if (currentIndex in activeEpisodes.indices) {
                activeEpisodes.drop(currentIndex + 1)
                    .filter { epItem ->
                        !settings.skipFillers || !EpisodeMetadataEnricher.resolveEpisodeTag(
                            episode = epItem,
                            animeTitle = request.anime.title,
                            otherTitles = allAltTitles,
                        ).shouldSkipWhenSkipFillersEnabled
                    }
                    .map { it.numberLabel }
            } else {
                emptyList()
            }
            val totalHint = maxOf(activeEpisodes.size, request.anime.episodesAired ?: 0)
            repository.saveWatchProgressAsync(
                anime = request.anime,
                episode = ep,
                positionMs = effectivePos,
                durationMs = effectiveDur,
                pushCloud = pushCloud,
                totalEpisodesHint = totalHint,
                hasNextEpisodeHint = hasNextEpisode,
                remainingEpisodeNumbers = remainingEpisodes,
            )
        }
    }

    fun triggerSleepTimer(markCompleted: Boolean) {
        if (markCompleted) {
            currentEpisode?.let { completedEpisodeId = it.id }
        }
        exoPlayer.pause()
        persistProgressNow(pushCloud = true, markCompleted = markCompleted)
        nextEpisodeCountdown = -1
        sleepTimerTriggered = true
        sleepTimerMode = SleepTimerMode.OFF
        sleepRemainingSec = 0
        sleepRemainingEpisodes = 0
        showControls = false
        showSubtitleMenu = false
        showAudioBoostMenu = false
        showSleepMenu = false
        showQualityMenu = false
        showDubbingDrawer = false
        showEpisodeDrawer = false
        showSettingsDrawer = false
        returnToSettingsOnSubClose = false
    }

    fun consumeSleepEpisodeOnEnd(): Boolean {
        if (sleepRemainingEpisodes <= 0 || sleepEpisodeCountedForEpisode) return false
        sleepEpisodeCountedForEpisode = true
        sleepRemainingEpisodes -= 1
        if (sleepRemainingEpisodes <= 0) {
            triggerSleepTimer(markCompleted = true)
            return true
        }
        return false
    }

    fun advanceToNextPlayableEpisode(markCompleted: Boolean): Boolean {
        if (markCompleted && consumeSleepEpisodeOnEnd()) {
            return false
        }
        val targetIndex = nextEpisodeIndex ?: return false
        nextEpisodeCountdown = -1
        persistProgressNow(pushCloud = true, markCompleted = markCompleted)
        if (targetIndex > currentIndex + 1) {
            activeEpisodes.getOrNull(targetIndex)?.let { targetEp ->
                showToast("Филлеры пропущены → Серия ${targetEp.numberLabel}")
            }
        }
        currentIndex = targetIndex
        return true
    }

    fun applyHlsQualityPreference(preferredHeight: Int?, tracksOverride: List<PlayerQualityOption.HlsTrackChoice> = hlsTrackOptions) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (preferredHeight == null || preferredHeight <= 0) {
            builder.clearVideoSizeConstraints()
            builder.setForceHighestSupportedBitrate(false)
            selectedHlsTrackHeight = null
        } else {
            val exactTrack = tracksOverride.firstOrNull { it.height == preferredHeight }
                ?: tracksOverride.filter { it.height <= preferredHeight }.maxByOrNull { it.height }
                ?: tracksOverride.minByOrNull { kotlin.math.abs(it.height - preferredHeight) }
            if (exactTrack != null) {
                builder.clearVideoSizeConstraints()
                builder.setForceHighestSupportedBitrate(false)
                builder.addOverride(TrackSelectionOverride(exactTrack.group.mediaTrackGroup, exactTrack.trackIndex))
                selectedHlsTrackHeight = exactTrack.height
            } else {
                builder.setMaxVideoSize(Int.MAX_VALUE, preferredHeight)
                builder.setForceHighestSupportedBitrate(true)
                selectedHlsTrackHeight = preferredHeight
            }
        }
        exoPlayer.trackSelectionParameters = builder.build()
    }

    fun trySwitchToBackupGroup(ep: com.anistation.tv.domain.model.EpisodeSource): Boolean {
        val epKey = ep.numberLabel.trim().ifBlank { ep.numberSort.toString() }
        if (lastFailedEpisodeNumber != epKey) {
            failedGroupIndicesForEpisode.clear()
            lastFailedEpisodeNumber = epKey
        }
        failedGroupIndicesForEpisode.add(activeGroupIndex)
        val backup = PlayerLogic.findFallbackEpisodeGroup(
            groups = request.episodeGroups,
            failedGroupIndices = failedGroupIndicesForEpisode,
            currentGroupIndex = activeGroupIndex,
            currentEpisode = ep,
        ) ?: return false

        val (backupGroupIdx, backupEpIdx) = backup
        val backupGroup = request.episodeGroups.getOrNull(backupGroupIdx) ?: return false
        val currentPos = exoPlayer.currentPosition.coerceAtLeast(positionMs)
        if (currentPos > 3_000L) {
            pendingSeekMs = currentPos
        }
        val fromPlayer = ep.playerName.ifBlank { "Источник" }
        val hintSuffix = backupGroup.maxQualityHint?.let { " ($it)" }.orEmpty()
        showToast("$fromPlayer недоступен → ${backupGroup.playerName}$hintSuffix")
        activeGroupIndex = backupGroupIdx
        currentIndex = backupEpIdx
        return true
    }

    fun startStreamInExoPlayer(
        stream: VideoStream,
        seekToMs: Long,
        resetTrackConstraint: Boolean = true,
        preservePlayWhenReady: Boolean = false,
    ) {
        val targetPlayWhenReady = if (preservePlayWhenReady) exoPlayer.playWhenReady else true
        val headers = buildMap {
            put("User-Agent", NetworkHelper.DEFAULT_USER_AGENT)
            putAll(stream.headers)
        }
        val okFactory = OkHttpDataSource.Factory(NetworkHelper.okHttpClient)
            .setDefaultRequestProperties(headers)
        val mediaSourceFactory = DefaultMediaSourceFactory(okFactory)
        val mediaItemBuilder = MediaItem.Builder().setUri(stream.url)
        when {
            stream.isDash -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_MPD)
            stream.isHls -> mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val mediaSource = mediaSourceFactory.createMediaSource(mediaItemBuilder.build())

        exoPlayer.stop()
        isPlaybackEnded = false
        if (resetTrackConstraint) {
            hlsTrackOptions = emptyList()
        }
        activeVideoWidth = 0
        activeVideoHeight = 0

        val effectiveTrackHeight = if (resetTrackConstraint) null else selectedHlsTrackHeight
        val shouldAttachEffects = !videoEnhanceFailedForSession && VideoEnhanceLogic.shouldAttachGlEffect(
            config = videoEnhanceConfigRef.get(),
            stream = stream,
            availableStreamsCount = availableStreams.size,
            selectedHlsTrackHeight = effectiveTrackHeight,
        )
        val effectsApplied = runCatching {
            exoPlayer.setVideoEffects(if (shouldAttachEffects) listOf(videoEnhanceEffect) else emptyList())
        }.isSuccess
        if (effectsApplied) {
            glEffectAttached = shouldAttachEffects
            glEffectUpscaleTarget = shouldAttachEffects && videoEnhanceConfigRef.get().mode.upscalesSub1080p
        } else {
            glEffectAttached = false
            glEffectUpscaleTarget = false
            if (shouldAttachEffects) {
                videoEnhanceFailedForSession = true
                runCatching { exoPlayer.setVideoEffects(emptyList()) }
                showToast("Улучшение изображения не поддерживается устройством")
            }
        }
        videoEnhanceWatchdog.reset(System.currentTimeMillis())

        if (resetTrackConstraint) {
            userSelectedAutoQuality = settings.preferredQuality <= 0
            val paramsBuilder = exoPlayer.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            if (settings.preferredQuality > 0) {
                paramsBuilder.setMaxVideoSize(Int.MAX_VALUE, settings.preferredQuality)
                // Immediately aim for the sharpest rendition <= preferredQuality (e.g. 1080p/2K/4K)
                // instead of ramping slowly from 360p/480p on TV startup.
                paramsBuilder.setForceHighestSupportedBitrate(true)
                selectedHlsTrackHeight = if (availableStreams.size <= 1) settings.preferredQuality else null
            } else {
                paramsBuilder.clearVideoSizeConstraints()
                paramsBuilder.setForceHighestSupportedBitrate(false)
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
        exoPlayer.playWhenReady = targetPlayWhenReady
    }

    // ExoPlayer listener
    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing && !isResolving && loadedEpisodeId == currentEpisode?.id) {
                    persistProgressNow(pushCloud = true)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                isPlaybackEnded = playbackState == Player.STATE_ENDED
                if (playbackState == Player.STATE_READY && !isResolving && loadedEpisodeId == currentEpisode?.id) {
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                }
                if (playbackState == Player.STATE_ENDED && !isResolving && loadedEpisodeId == currentEpisode?.id) {
                    if (consumeSleepEpisodeOnEnd()) {
                        return
                    }
                    persistProgressNow(pushCloud = true, markCompleted = true)
                    if (nextEpisodeIndex != null && settings.autoPlayNextEpisode) {
                        if (nextEpisodeCountdown < 0) {
                            endingAutoCountdownStarted = true
                            nextEpisodeCountdown = 5
                        }
                    } else {
                        showControls = true
                    }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                val parsed = extractHlsVideoTracks(tracks)
                if (parsed.isNotEmpty()) {
                    val isFirstTracks = hlsTrackOptions.isEmpty()
                    hlsTrackOptions = parsed
                    if (isFirstTracks && !userSelectedAutoQuality && settings.preferredQuality > 0 && parsed.size > 1) {
                        applyHlsQualityPreference(settings.preferredQuality, tracksOverride = parsed)
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0) {
                    activeVideoWidth = videoSize.width
                }
                if (videoSize.height > 0) {
                    activeVideoHeight = videoSize.height
                }
            }

            override fun onAudioSessionIdChanged(audioSessionIdValue: Int) {
                audioSessionId = audioSessionIdValue
            }

            override fun onPlayerError(error: PlaybackException) {
                val isVideoEffectError = glEffectAttached && (
                    error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSOR_INIT_FAILED
                    )
                if (isVideoEffectError) {
                    videoEnhanceFailedForSession = true
                    glEffectAttached = false
                    glEffectUpscaleTarget = false
                    scope.launch { repository.settingsStore.setVideoEnhanceMode(VideoEnhanceMode.OFF) }
                    showToast("Улучшение изображения не поддерживается устройством — отключено")
                    val stream = selectedStream
                    if (stream != null) {
                        val pos = exoPlayer.currentPosition.coerceAtLeast(positionMs)
                        startStreamInExoPlayer(stream, pos, resetTrackConstraint = false, preservePlayWhenReady = true)
                        errorMessage = null
                        return
                    }
                }
                val ep = currentEpisode
                if (ep != null && usedPrefetchForCurrentEpisode) {
                    usedPrefetchForCurrentEpisode = false
                    val pos = exoPlayer.currentPosition.coerceAtLeast(positionMs)
                    if (pos > 3_000L) {
                        pendingSeekMs = pos
                    }
                    bypassPrefetchKey = "$activeGroupIndex:${ep.id}"
                    forceFreshResolveSeq += 1
                    errorMessage = null
                    return
                }
                if (ep != null && trySwitchToBackupGroup(ep)) {
                    errorMessage = null
                    return
                }
                if (fallbackIframeUrl != null && !useWebViewFallback) {
                    useWebViewFallback = true
                    errorMessage = null
                } else {
                    errorMessage = "Ошибка воспроизведения: ${error.errorCodeName}"
                    showControls = true
                }
            }
        }
        val analyticsListener = object : AnalyticsListener {
            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                if (bitrateEstimate > 0L) {
                    bandwidthEstimateBps = bitrateEstimate
                }
            }

            override fun onDroppedVideoFrames(
                eventTime: AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                if (droppedFrames > 0) {
                    droppedFramesAccumulated += droppedFrames
                    if (glEffectAttached && !useWebViewFallback && isPlaying && !isBuffering) {
                        val cfg = videoEnhanceConfigRef.get()
                        if (cfg.effectiveShaderModeIdFor(activeVideoWidth, activeVideoHeight) != 0) {
                            val now = System.currentTimeMillis()
                            if (videoEnhanceWatchdog.recordDrops(droppedFrames, now)) {
                                val nextMode = cfg.mode.stepDownMode()
                                videoEnhanceWatchdog.reset(now)
                                scope.launch { repository.settingsStore.setVideoEnhanceMode(nextMode) }
                                showToast("Пропуски кадров: улучшение изображения отключено")
                            }
                        }
                    }
                }
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.addAnalyticsListener(analyticsListener)
        onDispose {
            persistProgressNow(pushCloud = true)
            exoPlayer.removeListener(listener)
            exoPlayer.removeAnalyticsListener(analyticsListener)
            exoPlayer.release()
        }
    }

    // Apply LoudnessEnhancer Audio Boost whenever audioSessionId or preset changes (#42)
    LaunchedEffect(audioSessionId, currentAudioBoost, useWebViewFallback) {
        if (useWebViewFallback) {
            audioBoostController.release()
        } else {
            val applied = audioBoostController.apply(audioSessionId, currentAudioBoost)
            if (!applied && currentAudioBoost != AudioBoostPreset.OFF && !lastWarnedAudioBoostUnsupported) {
                lastWarnedAudioBoostUnsupported = true
                showToast("Усиление звука не поддерживается устройством")
            } else if (applied) {
                lastWarnedAudioBoostUnsupported = false
            }
        }
    }

    // Re-prepare ExoPlayer ONLY when toggling GL pipeline attachment (OFF <-> ON / zero-copy skip)
    // or when sub-1080p output FBO resolution changes (CAS 720p <-> Anime4K/FSR 1080p).
    // Intensity, A/B compare, and Anime4K <-> FSR switches apply instantaneously on the next frame.
    LaunchedEffect(
        currentVideoEnhanceMode,
        currentVideoEnhanceMaxSource,
        selectedStream,
        selectedHlsTrackHeight,
        useWebViewFallback,
        videoEnhanceFailedForSession,
    ) {
        val stream = selectedStream ?: return@LaunchedEffect
        if (isResolving || useWebViewFallback || exoPlayer.playbackState == Player.STATE_IDLE) {
            return@LaunchedEffect
        }
        val desiredAttach = !videoEnhanceFailedForSession && VideoEnhanceLogic.shouldAttachGlEffect(
            config = currentVideoEnhanceConfig,
            stream = stream,
            availableStreamsCount = availableStreams.size,
            selectedHlsTrackHeight = selectedHlsTrackHeight,
        )
        val desiredUpscaleTarget = desiredAttach && currentVideoEnhanceMode.upscalesSub1080p
        val needsOutputFboReconfigure = desiredAttach &&
            glEffectAttached &&
            (desiredUpscaleTarget != glEffectUpscaleTarget) &&
            VideoEnhanceLogic.shouldProcessDimensions(
                activeVideoWidth,
                activeVideoHeight,
                currentVideoEnhanceMaxSource,
            ) &&
            activeVideoHeight in 1 until VideoEnhanceLogic.UPSCALE_TARGET_MAX_HEIGHT
        if (desiredAttach != glEffectAttached || needsOutputFboReconfigure) {
            val resumePos = exoPlayer.currentPosition.coerceAtLeast(positionMs)
            startStreamInExoPlayer(
                stream = stream,
                seekToMs = resumePos,
                resetTrackConstraint = false,
                preservePlayWhenReady = true,
            )
        }
    }

    // Invalidate stale prefetch cache whenever dubbing/group changes (#40)
    LaunchedEffect(activeGroupIndex) {
        streamPrefetcher.invalidateIfGroupChanged(activeGroupIndex)
    }

    // Resolve stream whenever activeGroupIndex, currentIndex, or fresh-fallback sequence changes
    LaunchedEffect(activeGroupIndex, currentIndex, forceFreshResolveSeq) {
        withContext(Dispatchers.Main.immediate) {
        val ep = currentEpisode ?: return@withContext
        val preservedSeek = pendingSeekMs
        pendingSeekMs = null

        val loadKey = "$activeGroupIndex:${ep.id}"
        val bypassPrefetch = (bypassPrefetchKey == loadKey) && (forceFreshResolveSeq > 0)
        if (!bypassPrefetch) {
            bypassPrefetchKey = null
        }

        loadedEpisodeId = null
        completedEpisodeId = null
        isResolving = true
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        isPlaying = false
        isPlaybackEnded = false
        errorMessage = null
        useWebViewFallback = false
        availableStreams = emptyList()
        selectedStream = null
        previewTiles = null
        scrubPositionMs = null
        isTimelineFocused = false
        loadedPreviewFrame = null
        isLoadingPreviewFrame = false
        quickSeekHudText = null
        droppedFramesAccumulated = 0
        bandwidthEstimateBps = 0L
        fallbackIframeUrl = ep.iframeUrl?.let { NetworkHelper.normalizeUrl(it) }
        nextEpisodeCountdown = -1
        openingSkippedForEpisode = false
        endingDismissedForEpisode = false
        endingAutoCountdownStarted = false
        sleepEpisodeCountedForEpisode = false
        lastSeekDirection = 0
        lastSeekEventTs = 0L
        seekBurstCount = 0
        positionMs = preservedSeek ?: 0L
        durationMs = 0L
        resolveStatus = "Загрузка серии ${ep.numberLabel}..."

        val resumeMs = if (preservedSeek != null) {
            preservedSeek
        } else {
            val savedProgress = repository.getEpisodeProgress(request.anime.providerId, request.anime.id, ep.numberLabel)
            if (savedProgress != null && !savedProgress.isWatched && savedProgress.positionMs > 10_000L) {
                savedProgress.positionMs
            } else {
                0L
            }
        }

        val epKey = ep.numberLabel.trim().ifBlank { ep.numberSort.toString() }
        if (lastFailedEpisodeNumber != null && lastFailedEpisodeNumber != epKey) {
            failedGroupIndicesForEpisode.clear()
            lastFailedEpisodeNumber = null
        }

        val prefetchedResolution = if (bypassPrefetch) {
            null
        } else {
            streamPrefetcher.consumeOrAwait(activeGroupIndex, ep.id)
        }
        val resolution = if (prefetchedResolution != null) {
            usedPrefetchForCurrentEpisode = true
            prefetchedResolution
        } else {
            usedPrefetchForCurrentEpisode = false
            repository.resolveStream(request.anime.providerId, ep)
        }

        when (resolution) {
            is StreamResolution.Direct -> {
                availableStreams = resolution.streams
                previewTiles = resolution.previewTiles
                fallbackIframeUrl = resolution.fallbackIframeUrl ?: fallbackIframeUrl
                val chosen = pickPreferredStream(resolution.streams, settings.preferredQuality)
                selectedStream = chosen
                if (chosen != null) {
                    loadedEpisodeId = ep.id
                    startStreamInExoPlayer(chosen, resumeMs)
                    if (preservedSeek == null && resumeMs > 10_000L) {
                        showToast("Продолжено с ${formatTimeMs(resumeMs)}")
                    }
                } else if (usedPrefetchForCurrentEpisode) {
                    usedPrefetchForCurrentEpisode = false
                    bypassPrefetchKey = loadKey
                    forceFreshResolveSeq += 1
                    return@withContext
                } else if (!trySwitchToBackupGroup(ep)) {
                    errorMessage = "Потоки видео не найдены"
                }
                isResolving = false
            }

            is StreamResolution.NeedsWebViewSniff -> {
                fallbackIframeUrl = resolution.iframeUrl
                resolveStatus = "Извлечение HD-потока (${ep.playerName})..."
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
                        loadedEpisodeId = ep.id
                        startStreamInExoPlayer(chosen, resumeMs)
                        if (preservedSeek == null && resumeMs > 10_000L) {
                            showToast("Продолжено с ${formatTimeMs(resumeMs)}")
                        }
                    }
                } else if (usedPrefetchForCurrentEpisode) {
                    usedPrefetchForCurrentEpisode = false
                    bypassPrefetchKey = loadKey
                    forceFreshResolveSeq += 1
                    return@withContext
                } else if (!trySwitchToBackupGroup(ep)) {
                    // Seamless fallback to interactive embedded player
                    loadedEpisodeId = ep.id
                    useWebViewFallback = true
                }
                isResolving = false
            }

            is StreamResolution.Error -> {
                usedPrefetchForCurrentEpisode = false
                if (!trySwitchToBackupGroup(ep)) {
                    errorMessage = resolution.message
                }
                isResolving = false
            }
        }
        }
    }

    // Clear resume toast automatically
    LaunchedEffect(resumeToast, resumeToastSeq) {
        if (resumeToast != null) {
            delay(3500)
            resumeToast = null
        }
    }

    // Auto-clear non-interactive quick-seek HUD (#29)
    LaunchedEffect(quickSeekHudSeq) {
        if (quickSeekHudText != null) {
            delay(1500)
            quickSeekHudText = null
        }
    }

    // Load cropped sprite-sheet preview frame while scrubbing along timeline (#28).
    // Uses coordinate-scoped coroutine cancellation so stale frames can never overwrite newer ones.
    val activeScrubCoord = remember(scrubPositionMs, previewTiles, isTimelineFocused) {
        val target = scrubPositionMs
        val tiles = previewTiles
        if (isTimelineFocused && target != null && tiles != null) {
            PlayerLogic.resolvePreviewTileCoordinate(tiles, target)
        } else {
            null
        }
    }
    LaunchedEffect(activeScrubCoord, previewLoader) {
        if (activeScrubCoord == null || previewLoader == null) {
            loadedPreviewFrame = null
            isLoadingPreviewFrame = false
            return@LaunchedEffect
        }
        if (loadedPreviewFrame?.frameIndex == activeScrubCoord.frameIndex) {
            isLoadingPreviewFrame = false
            return@LaunchedEffect
        }
        isLoadingPreviewFrame = true
        val frame = previewLoader.loadFrame(activeScrubCoord)
        loadedPreviewFrame = frame?.takeIf { it.frameIndex == activeScrubCoord.frameIndex }
        isLoadingPreviewFrame = false
    }

    // Time-based sleep timer countdown
    LaunchedEffect(sleepTimerMode, sleepTimerTriggered) {
        withContext(Dispatchers.Main.immediate) {
            if (sleepTimerMode.durationMinutes == null || sleepTimerTriggered) return@withContext
            while (sleepTimerMode.durationMinutes != null && !sleepTimerTriggered && sleepRemainingSec > 0) {
                delay(1000)
                if (sleepTimerMode.durationMinutes == null || sleepTimerTriggered) break
                sleepRemainingSec = (sleepRemainingSec - 1).coerceAtLeast(0)
                if (sleepRemainingSec == 0) {
                    triggerSleepTimer(markCompleted = false)
                }
            }
        }
    }

    // Poll position, prefetch next episode, sample debug HUD, auto-hide controls, periodic save, and auto-skip opening
    LaunchedEffect(useWebViewFallback, activeGroupIndex, currentIndex, settings.skipFillers, settings.debugHudEnabled, showDebugHud) {
        withContext(Dispatchers.Main.immediate) {
        var tick = 0
        while (true) {
            delay(500)
            val ep = currentEpisode
            val isPlaybackReady = !useWebViewFallback && !isResolving && loadedEpisodeId == ep?.id && errorMessage == null
            if (isPlaybackReady && ep != null) {
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration
                if (dur > 0L) durationMs = dur

                // Auto-skip opening if enabled in settings
                val posSec = (positionMs / 1000L).toInt()
                if (
                    settings.autoSkipOpening &&
                    !openingSkippedForEpisode &&
                    ep.openingStartSec != null &&
                    ep.openingEndSec != null &&
                    posSec in ep.openingStartSec until ep.openingEndSec
                ) {
                    openingSkippedForEpisode = true
                    exoPlayer.seekTo(ep.openingEndSec * 1000L)
                    showToast("Опенинг пропущен")
                }

                // Background prefetch for the next playable episode (#40)
                val nextEp = nextEpisodeIndex?.let { activeEpisodes.getOrNull(it) }
                if (
                    nextEp != null &&
                    PlayerLogic.shouldPrefetchNextEpisode(
                        positionSec = posSec,
                        durationSec = (durationMs / 1000L).toInt(),
                        endingStartSec = ep.endingStartSec,
                        hasNextEpisode = true,
                        isPlaybackReady = true,
                        isWebViewMode = useWebViewFallback,
                    )
                ) {
                    streamPrefetcher.triggerIfNeeded(
                        providerId = request.anime.providerId,
                        groupIndex = activeGroupIndex,
                        episode = nextEp,
                        scope = scope,
                    )
                }

                // Periodic progress save every ~10 seconds
                tick++
                if (tick % 20 == 0 && exoPlayer.isPlaying) {
                    persistProgressNow(pushCloud = (tick % 60 == 0))
                }
            }

            // Sample playback telemetry for Debug HUD when enabled (#44)
            if (settings.debugHudEnabled && showDebugHud) {
                val vFmt = exoPlayer.videoFormat
                val aFmt = exoPlayer.audioFormat
                val vWidth = vFmt?.width?.takeIf { it > 0 } ?: exoPlayer.videoSize.width
                val vHeight = vFmt?.height?.takeIf { it > 0 } ?: exoPlayer.videoSize.height
                val vCodec = PlayerLogic.formatVideoCodecLabel(vFmt?.sampleMimeType, vFmt?.codecs)
                val aCodec = PlayerLogic.formatAudioCodecLabel(aFmt?.sampleMimeType, aFmt?.codecs)
                val vBitrate = vFmt?.bitrate?.takeIf { it > 0 }?.toLong()
                    ?: hlsTrackOptions.firstOrNull { it.height == vHeight }?.bitrateBps?.takeIf { it > 0 }?.toLong()
                    ?: bandwidthEstimateBps
                val aBitrate = aFmt?.bitrate?.takeIf { it > 0 }?.toLong() ?: 0L
                val totalBitrate = if (vBitrate > 0L) vBitrate + aBitrate else 0L
                val dropped = maxOf(
                    exoPlayer.videoDecoderCounters?.let { counters ->
                        counters.ensureUpdated()
                        counters.droppedBufferCount
                    } ?: 0,
                    droppedFramesAccumulated,
                )
                val bufferedAheadMs = (exoPlayer.bufferedPosition - exoPlayer.currentPosition).coerceAtLeast(0L)
                val activeStream = selectedStream
                val activePlayerName = ep?.playerName?.takeIf { it.isNotBlank() }
                    ?: request.episodeGroups.getOrNull(activeGroupIndex)?.playerName

                debugStats = PlayerDebugStats(
                    resolutionText = if (useWebViewFallback) {
                        "WebView"
                    } else {
                        PlayerLogic.formatResolutionWithDimensions(vWidth, vHeight)
                    },
                    codecsText = if (useWebViewFallback) "WebView" else "$vCodec / $aCodec",
                    bitrateText = if (useWebViewFallback) "—" else PlayerLogic.formatBitrate(totalBitrate),
                    fpsAndDropsText = if (useWebViewFallback) {
                        "—"
                    } else {
                        PlayerLogic.formatFpsAndDrops(vFmt?.frameRate ?: -1f, dropped)
                    },
                    bufferText = if (useWebViewFallback) {
                        "—"
                    } else {
                        PlayerLogic.formatBufferInfo(bufferedAheadMs, exoPlayer.bufferedPercentage)
                    },
                    videoEnhanceText = if (useWebViewFallback) {
                        "WebView"
                    } else {
                        VideoEnhanceLogic.resolveRuntimeStatus(
                            config = videoEnhanceConfigRef.get(),
                            activeVideoWidth = vWidth,
                            activeVideoHeight = vHeight,
                            fallbackQualityRank = selectedHlsTrackHeight ?: activeStream?.qualityRank ?: 0,
                        ).debugHudText
                    },
                    playerExtractorText = PlayerLogic.formatPlayerExtractor(
                        playerName = activePlayerName,
                        isWebViewFallback = useWebViewFallback,
                        isDash = activeStream?.isDash == true,
                        isHls = activeStream?.isHls == true,
                    ),
                    cdnDomainText = PlayerLogic.extractCdnDomain(
                        if (useWebViewFallback) fallbackIframeUrl else activeStream?.url ?: fallbackIframeUrl,
                    ),
                )
            }

            // Auto-hide controls after 5s of inactivity while playing (never while scrubbing timeline)
            if (
                showControls &&
                !isTimelineFocused &&
                scrubPositionMs == null &&
                !showEpisodeDrawer &&
                !showDubbingDrawer &&
                !showQualityMenu &&
                !showVideoEnhanceMenu &&
                !showAudioBoostMenu &&
                !showSubtitleMenu &&
                !showSleepMenu &&
                !showSettingsDrawer &&
                !sleepTimerTriggered &&
                isPlaying &&
                errorMessage == null &&
                System.currentTimeMillis() - lastInteractionTs > 5_000L
            ) {
                showControls = false
            }
        }
        }
    }

    val currentPosSec = (positionMs / 1000L).toInt()
    val activeEp = currentEpisode
    val inOpeningWindow = !isResolving &&
        loadedEpisodeId == activeEp?.id &&
        errorMessage == null &&
        activeEp?.openingStartSec != null &&
        activeEp.openingEndSec != null &&
        currentPosSec in activeEp.openingStartSec until activeEp.openingEndSec
    val inEndingWindow = !isResolving &&
        loadedEpisodeId == activeEp?.id &&
        errorMessage == null &&
        PlayerLogic.isInEndingWindow(
            positionSec = currentPosSec,
            durationSec = (durationMs / 1000L).toInt(),
            endingStartSec = activeEp?.endingStartSec,
            endingEndSec = activeEp?.endingEndSec,
        )

    // Auto-start next episode countdown when entering the ending window while actively playing
    LaunchedEffect(
        inEndingWindow,
        endingDismissedForEpisode,
        endingAutoCountdownStarted,
        settings.autoPlayNextEpisode,
        useWebViewFallback,
        hasNextEpisode,
        isPlaying,
        sleepTimerTriggered,
    ) {
        if (
            inEndingWindow &&
            !endingDismissedForEpisode &&
            !useWebViewFallback &&
            !sleepTimerTriggered &&
            hasNextEpisode &&
            isPlaying &&
            settings.autoPlayNextEpisode &&
            !endingAutoCountdownStarted
        ) {
            endingAutoCountdownStarted = true
            nextEpisodeCountdown = 5
        }
    }

    // Next episode countdown timer (pauses when drawer/menu open or paused; cancels if rewound out of ending)
    val isAnyOverlayOpen = showDubbingDrawer ||
        showEpisodeDrawer ||
        showQualityMenu ||
        showVideoEnhanceMenu ||
        showAudioBoostMenu ||
        showSubtitleMenu ||
        showSleepMenu ||
        showSettingsDrawer ||
        sleepTimerTriggered
    LaunchedEffect(
        nextEpisodeCountdown,
        inEndingWindow,
        isPlaybackEnded,
        isPlaying,
        isAnyOverlayOpen,
    ) {
        withContext(Dispatchers.Main.immediate) {
            if (nextEpisodeCountdown < 0) return@withContext
            val playbackEnded = isPlaybackEnded || exoPlayer.playbackState == Player.STATE_ENDED
            if (!inEndingWindow && !playbackEnded) {
                nextEpisodeCountdown = -1
                endingAutoCountdownStarted = false
                return@withContext
            }
            if (isAnyOverlayOpen || (!isPlaying && !playbackEnded)) {
                return@withContext
            }
            if (nextEpisodeCountdown > 0) {
                delay(1000)
                nextEpisodeCountdown -= 1
            } else if (nextEpisodeCountdown == 0) {
                advanceToNextPlayableEpisode(markCompleted = true)
                nextEpisodeCountdown = -1
            }
        }
    }

    val isCountdownVisible = nextEpisodeCountdown >= 0 &&
        hasNextEpisode &&
        !isAnyOverlayOpen &&
        !useWebViewFallback &&
        errorMessage == null

    // Safeguard: if a floating Skip Opening / Next Episode button disappears while focused (#24),
    // restore focus immediately to the active controls or root anchor so the remote never goes dead.
    LaunchedEffect(inOpeningWindow, showControls, isAnyOverlayOpen) {
        if (!inOpeningWindow && skipOpeningButtonFocused) {
            skipOpeningButtonFocused = false
            if (showControls && !isAnyOverlayOpen) {
                controlsFocusTarget = ControlsFocusTarget.PLAY_PAUSE
            }
            focusRestoreSeq += 1
        }
    }
    LaunchedEffect(inEndingWindow, endingDismissedForEpisode, nextEpisodeCountdown, showControls, isAnyOverlayOpen) {
        val endingBtnVisible = inEndingWindow &&
            !endingDismissedForEpisode &&
            !useWebViewFallback &&
            !isAnyOverlayOpen &&
            hasNextEpisode &&
            nextEpisodeCountdown < 0
        if (!endingBtnVisible && endingButtonFocused) {
            endingButtonFocused = false
            if (showControls && !isAnyOverlayOpen) {
                controlsFocusTarget = ControlsFocusTarget.PLAY_PAUSE
            }
            focusRestoreSeq += 1
        }
        if (!isCountdownVisible && countdownCardFocused) {
            countdownCardFocused = false
            if (showControls && !isAnyOverlayOpen) {
                controlsFocusTarget = ControlsFocusTarget.PLAY_PAUSE
            }
            focusRestoreSeq += 1
        }
    }

    BackHandler {
        when {
            sleepTimerTriggered -> {
                persistProgressNow(pushCloud = true)
                onClose()
            }
            showSubtitleMenu -> {
                showSubtitleMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.SUBTITLES)
            }
            showAudioBoostMenu -> {
                showAudioBoostMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.AUDIO_BOOST)
            }
            showVideoEnhanceMenu -> {
                compareOriginalActive = false
                showVideoEnhanceMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.VIDEO_ENHANCE)
            }
            showSleepMenu -> {
                showSleepMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.SLEEP)
            }
            showDubbingDrawer -> {
                showDubbingDrawer = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.DUBBING)
            }
            showQualityMenu -> {
                showQualityMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.QUALITY)
            }
            showSettingsDrawer -> {
                showSettingsDrawer = false
                returnToSettingsOnSubClose = false
                settingsRowFocusTarget = SettingsRowTarget.DEFAULT
                touchControls(ControlsFocusTarget.SETTINGS_BUTTON)
            }
            showEpisodeDrawer -> {
                showEpisodeDrawer = false
                touchControls(ControlsFocusTarget.EPISODES_BUTTON)
            }
            isTimelineFocused || scrubPositionMs != null -> {
                scrubPositionMs = null
                isTimelineFocused = false
                touchControls(ControlsFocusTarget.PLAY_PAUSE)
            }
            nextEpisodeCountdown >= 0 -> {
                nextEpisodeCountdown = -1
                endingDismissedForEpisode = true
                if (showControls) {
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                } else {
                    focusRestoreSeq += 1
                }
            }
            showControls && !isResolving && errorMessage == null && !useWebViewFallback -> {
                // #30: Explicitly hide controls panel (both when playing AND when paused, without unpausing).
                // A subsequent Back press when controls are hidden exits to DetailsScreen.
                hideControlsFromUser()
            }
            else -> {
                persistProgressNow(pushCloud = true)
                onClose()
            }
        }
    }

    LaunchedEffect(
        showControls,
        isCountdownVisible,
        showQualityMenu,
        showVideoEnhanceMenu,
        showAudioBoostMenu,
        showSubtitleMenu,
        showSleepMenu,
        showSettingsDrawer,
        sleepTimerTriggered,
        showDubbingDrawer,
        showEpisodeDrawer,
        errorMessage,
        useWebViewFallback,
        focusRestoreSeq,
    ) {
        when {
            sleepTimerTriggered -> {
                withFrameNanos {}
                runCatching { sleepTriggeredFocus.requestFocus() }
            }
            showSubtitleMenu -> {
                withFrameNanos {}
                runCatching { subtitleMenuFocus.requestFocus() }
            }
            showVideoEnhanceMenu -> {
                withFrameNanos {}
                runCatching { videoEnhanceMenuFocus.requestFocus() }
            }
            showAudioBoostMenu -> {
                withFrameNanos {}
                runCatching { audioBoostMenuFocus.requestFocus() }
            }
            showSleepMenu -> {
                withFrameNanos {}
                runCatching { sleepMenuFocus.requestFocus() }
            }
            showQualityMenu -> {
                withFrameNanos {}
                runCatching { qualityMenuFocus.requestFocus() }
            }
            showSettingsDrawer -> {
                withFrameNanos {}
                val targetRequester = when (settingsRowFocusTarget) {
                    SettingsRowTarget.DUBBING -> settingsDubbingFocus
                    SettingsRowTarget.QUALITY -> settingsQualityFocus
                    SettingsRowTarget.VIDEO_ENHANCE -> settingsVideoEnhanceFocus
                    SettingsRowTarget.AUDIO_BOOST -> settingsAudioBoostFocus
                    SettingsRowTarget.SUBTITLES -> settingsSubtitlesFocus
                    SettingsRowTarget.SLEEP -> settingsSleepFocus
                    SettingsRowTarget.DEFAULT -> settingsDrawerFocus
                }
                val focused = runCatching { targetRequester.requestFocus() }.isSuccess
                if (!focused) {
                    runCatching { settingsDrawerFocus.requestFocus() }
                }
                settingsRowFocusTarget = SettingsRowTarget.DEFAULT
            }
            showDubbingDrawer || showEpisodeDrawer -> Unit // Focused inside drawer after LazyColumn composes
            errorMessage != null -> {
                withFrameNanos {}
                runCatching { errorPrimaryFocus.requestFocus() }
            }
            showControls && useWebViewFallback -> {
                withFrameNanos {}
                runCatching { topBarBackFocus.requestFocus() }
            }
            showControls -> {
                withFrameNanos {}
                val targetRequester = when (controlsFocusTarget) {
                    ControlsFocusTarget.PLAY_PAUSE -> playPauseFocus
                    ControlsFocusTarget.EPISODES_BUTTON -> episodesButtonFocus
                    ControlsFocusTarget.SETTINGS_BUTTON -> settingsButtonFocus
                    ControlsFocusTarget.TIMELINE -> timelineFocus
                }
                val focused = runCatching { targetRequester.requestFocus() }.isSuccess
                if (!focused) {
                    withFrameNanos {}
                    runCatching { targetRequester.requestFocus() }
                        .onFailure { runCatching { playPauseFocus.requestFocus() } }
                }
                controlsFocusTarget = ControlsFocusTarget.PLAY_PAUSE
            }
            isCountdownVisible && !showControls -> {
                withFrameNanos {}
                val focused = runCatching { countdownPlayNowFocus.requestFocus() }.isSuccess
                if (!focused) {
                    withFrameNanos {}
                    runCatching { countdownPlayNowFocus.requestFocus() }
                }
            }
            else -> {
                withFrameNanos {}
                runCatching { rootFocus.requestFocus() }
            }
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

    val currentQualityBadge = remember(availableStreams, selectedStream, selectedHlsTrackHeight, activeVideoHeight, userSelectedAutoQuality) {
        when {
            availableStreams.size > 1 -> {
                if (activeVideoHeight > 0) PlayerLogic.formatResolutionLabel(activeVideoHeight)
                else selectedStream?.qualityLabel ?: "Качество"
            }
            userSelectedAutoQuality && activeVideoHeight > 0 ->
                "Авто (${PlayerLogic.formatResolutionLabel(activeVideoHeight)})"
            activeVideoHeight > 0 -> PlayerLogic.formatResolutionLabel(activeVideoHeight)
            selectedHlsTrackHeight != null -> PlayerLogic.formatResolutionLabel(selectedHlsTrackHeight!!)
            selectedStream != null -> selectedStream!!.qualityLabel
            else -> "Качество"
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = event.nativeKeyEvent.keyCode

                val noModalOpen = !showEpisodeDrawer &&
                    !showDubbingDrawer &&
                    !showQualityMenu &&
                    !showVideoEnhanceMenu &&
                    !showAudioBoostMenu &&
                    !showSubtitleMenu &&
                    !showSleepMenu &&
                    !showSettingsDrawer &&
                    !sleepTimerTriggered

                // When the 2-button Next Episode countdown card is visible and controls are hidden,
                // let Left/Right/OK navigate and activate its buttons normally instead of hijacking D-pad for quick-seek.
                if (!showControls && noModalOpen && !useWebViewFallback && errorMessage == null && !isCountdownVisible) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            if (!isResolving) {
                                performSmartSeek(direction = +1, openControls = false)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            if (!isResolving) {
                                performSmartSeek(direction = -1, openControls = false)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            if (!isResolving) {
                                performSmartSeek(direction = +1, openControls = false)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            if (!isResolving) {
                                performSmartSeek(direction = -1, openControls = false)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> {
                            if (inOpeningWindow && activeEp?.openingEndSec != null) {
                                val targetMs = activeEp.openingEndSec * 1000L
                                exoPlayer.seekTo(targetMs)
                                positionMs = targetMs
                                openingSkippedForEpisode = true
                                showToast("Опенинг пропущен")
                                focusRestoreSeq += 1
                            } else if ((nextEpisodeCountdown >= 0 || (inEndingWindow && !endingDismissedForEpisode)) && hasNextEpisode) {
                                advanceToNextPlayableEpisode(markCompleted = true)
                            } else {
                                touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (!PlayerLogic.shouldOpenControlsOnHiddenVerticalDpad(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent true
                            }
                            quickSeekHudText = null
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            return@onPreviewKeyEvent true
                        }
                    }
                }

                when (code) {
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        if (noModalOpen && !useWebViewFallback && !isResolving && errorMessage == null) {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            performSmartSeek(direction = +1, openControls = showControls)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        if (noModalOpen && !useWebViewFallback && !isResolving && errorMessage == null) {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            performSmartSeek(direction = -1, openControls = showControls)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (!sleepTimerTriggered) {
                            if (exoPlayer.isPlaying) {
                                exoPlayer.pause()
                                touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            } else {
                                exoPlayer.play()
                                if (showControls) touchControls()
                            }
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        if (!sleepTimerTriggered) {
                            exoPlayer.pause()
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        if (!sleepTimerTriggered) {
                            exoPlayer.play()
                            if (showControls) touchControls()
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        if (!sleepTimerTriggered && hasNextEpisode) {
                            advanceToNextPlayableEpisode(markCompleted = inEndingWindow)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        if (!sleepTimerTriggered && currentIndex > 0) {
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
        // Sibling focus anchor when controls & overlays are hidden.
        // MUST be a sibling (not an ancestor modifier on the outer Box) so Compose's FocusDirection.Exit
        // on KEYCODE_BACK never intercepts the first Back press when a child button or settings row is focused (#30).
        Box(
            modifier = Modifier
                .size(1.dp)
                .testTag("player_root_focus")
                .focusRequester(rootFocus)
                .focusProperties {
                    canFocus = !showControls && !isAnyOverlayOpen && errorMessage == null && !isCountdownVisible
                }
                .focusable(),
        )
        // 1. Video Surface (Native Media3 ExoPlayer OR WebView fallback)
        if (useWebViewFallback && fallbackIframeUrl != null) {
            if (!sleepTimerTriggered) {
                EmbeddedWebViewPlayer(
                    url = fallbackIframeUrl!!,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            val subtitleStyleKey = settings.subtitleSizeSp to settings.subtitleBgOpacity
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        isFocusable = false
                        isFocusableInTouchMode = false
                        resizeMode = resizeModeInt
                        keepScreenOn = true
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = exoPlayer
                        applySubtitleStyle(this, subtitleStyleKey.first, subtitleStyleKey.second)
                        tag = subtitleStyleKey
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    if (view.resizeMode != resizeModeInt) {
                        view.resizeMode = resizeModeInt
                    }
                    if (view.tag != subtitleStyleKey) {
                        applySubtitleStyle(view, subtitleStyleKey.first, subtitleStyleKey.second)
                        view.tag = subtitleStyleKey
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 2. Loading / Buffering indicator
        if ((isResolving || (isBuffering && !useWebViewFallback && errorMessage == null)) && !sleepTimerTriggered) {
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

        // 3. Resume toast pill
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

        // 3a. Optional non-interactive Debug HUD telemetry overlay (#44)
        if (settings.debugHudEnabled && showDebugHud && !isAnyOverlayOpen && !sleepTimerTriggered) {
            PlayerDebugHudOverlay(
                stats = debugStats,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(
                        top = if (showControls) 72.dp else 20.dp,
                        end = 24.dp,
                    ),
            )
        }

        // 3b. Brief non-interactive Quick-Seek HUD when controls are hidden (#29)
        AnimatedVisibility(
            visible = !showControls && quickSeekHudText != null && !isAnyOverlayOpen && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 44.dp)
                .testTag("player_quick_seek_hud"),
        ) {
            val hudProgress = if (durationMs > 0L) (quickSeekHudTargetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
            Column(
                modifier = Modifier
                    .width(340.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xDD090B12))
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = quickSeekHudText.orEmpty(),
                        color = AniColors.AccentCoral,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    Text(
                        text = "${formatTimeMs(quickSeekHudTargetMs)} / ${formatTimeMs(durationMs)}",
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.22f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(hudProgress)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(AniColors.AccentCoral),
                    )
                }
            }
        }

        // 4. Cinema Player OSD Controls
        AnimatedVisibility(
            visible = showControls && !isAnyOverlayOpen && errorMessage == null,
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
                // Top Bar: purely informational in Media3 mode; minimal 3-button bar in WebView fallback mode
                val activeGroupLabel = request.episodeGroups.getOrNull(activeGroupIndex)?.displayLabel
                    ?: activeEp?.translationName
                if (!useWebViewFallback) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopStart)
                            .padding(horizontal = 32.dp, vertical = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = request.anime.title,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subtitle = buildList {
                                activeEp?.let { add("Серия ${it.numberLabel}") }
                                activeGroupLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                                add(currentQualityBadge)
                                add("${playbackSpeed}x")
                            }.joinToString(" • ")
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        val sleepPillLabel = when {
                            sleepTimerMode.durationMinutes != null && sleepRemainingSec > 0 -> {
                                val mins = (sleepRemainingSec + 59) / 60
                                "Сон: ${mins}м"
                            }
                            sleepTimerMode.episodesCount != null && sleepRemainingEpisodes > 0 -> {
                                if (sleepRemainingEpisodes == 1) "После серии" else "Сон: $sleepRemainingEpisodes сер."
                            }
                            else -> null
                        }
                        val hasSpeedBadge = playbackSpeed != 1.0f
                        val hasAudioBoostBadge = currentAudioBoost != AudioBoostPreset.OFF

                        if (sleepPillLabel != null || hasSpeedBadge || hasAudioBoostBadge) {
                            Spacer(Modifier.width(16.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (hasAudioBoostBadge) {
                                    PlayerStatusPill(
                                        icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                        text = currentAudioBoost.shortLabel,
                                        accentColor = AniColors.AccentEmerald,
                                    )
                                }
                                if (hasSpeedBadge) {
                                    PlayerStatusPill(
                                        icon = Icons.Rounded.Speed,
                                        text = "${playbackSpeed}x",
                                        accentColor = AniColors.AccentCyan,
                                    )
                                }
                                if (sleepPillLabel != null) {
                                    PlayerStatusPill(
                                        icon = Icons.Rounded.Bedtime,
                                        text = sleepPillLabel,
                                        accentColor = AniColors.AccentGold,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.TopStart)
                            .padding(horizontal = 32.dp, vertical = 22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TvActionButton(
                                text = "Назад",
                                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                                modifier = Modifier.focusRequester(topBarBackFocus),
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
                                    activeEp?.let { add("Серия ${it.numberLabel}") }
                                    activeGroupLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    add("WebView режим")
                                }.joinToString(" • ")
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Spacer(Modifier.width(16.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvActionButton(
                                text = "Серии",
                                icon = Icons.AutoMirrored.Rounded.List,
                                onClick = { showEpisodeDrawer = true },
                            )
                            TvActionButton(
                                text = "Настройки",
                                icon = Icons.Rounded.Tune,
                                onClick = { showSettingsDrawer = true },
                            )
                        }
                    }
                }

                // Bottom Bar (for Native ExoPlayer — focusable timeline + clean transport row)
                if (!useWebViewFallback) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart)
                            .padding(horizontal = 32.dp, vertical = 24.dp),
                    ) {
                        // Focused transport action caption (shown above timeline when a button is focused)
                        if (!isTimelineFocused && !focusedControlLabel.isNullOrBlank()) {
                            Row(
                                modifier = Modifier
                                    .padding(start = 6.dp, bottom = 6.dp)
                                    .testTag("player_focused_control_caption"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(AniColors.FocusCoralStart),
                                )
                                Text(
                                    text = focusedControlLabel.orEmpty(),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // Focusable Timeline Bar with Frame Preview (#28, #35)
                        PlayerTimelineScrubBar(
                            positionMs = positionMs,
                            durationMs = durationMs,
                            scrubPositionMs = scrubPositionMs,
                            isFocused = isTimelineFocused,
                            canFocus = showControls && !isAnyOverlayOpen && errorMessage == null,
                            previewFrame = loadedPreviewFrame,
                            expectedFrameIndex = activeScrubCoord?.frameIndex,
                            isLoadingPreview = isLoadingPreviewFrame,
                            hasPreviewTiles = previewTiles != null,
                            focusRequester = timelineFocus,
                            downFocusRequester = playPauseFocus,
                            onFocusChanged = { focused ->
                                isTimelineFocused = focused
                                if (focused) {
                                    focusedControlLabel = null
                                    lastInteractionTs = System.currentTimeMillis()
                                    if (scrubPositionMs == null) {
                                        scrubPositionMs = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
                                    }
                                    scrubBurstCount = 0
                                } else {
                                    // Leaving timeline without OK cancels scrub without seeking
                                    scrubPositionMs = null
                                    scrubBurstCount = 0
                                }
                            },
                            onScrubStep = { direction ->
                                if (durationMs > 0L) {
                                    val now = System.currentTimeMillis()
                                    if (now - scrubLastEventTs < 95L) return@PlayerTimelineScrubBar
                                    if (now - scrubLastEventTs <= 650L && scrubDirection == direction) {
                                        scrubBurstCount += 1
                                    } else {
                                        scrubBurstCount = 1
                                    }
                                    scrubDirection = direction
                                    scrubLastEventTs = now
                                    lastInteractionTs = now
                                    val stepSec = PlayerLogic.computeTimelineScrubStepSec(scrubBurstCount, durationMs)
                                    val baseMs = scrubPositionMs ?: positionMs
                                    scrubPositionMs = (baseMs + direction * stepSec * 1000L).coerceIn(0L, durationMs)
                                }
                            },
                            onConfirmScrub = {
                                val targetMs = scrubPositionMs
                                if (targetMs != null && durationMs > 0L) {
                                    val clamped = targetMs.coerceIn(0L, durationMs)
                                    exoPlayer.seekTo(clamped)
                                    positionMs = clamped
                                    showToast("Перемотка на ${formatTimeMs(clamped)}")
                                }
                                scrubPositionMs = null
                                scrubBurstCount = 0
                                touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            },
                            onCancelScrub = {
                                scrubPositionMs = null
                                scrubBurstCount = 0
                                touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            },
                            onHideControls = {
                                hideControlsFromUser()
                            },
                        )

                        Spacer(Modifier.height(14.dp))

                        // Transport Buttons Row (clean row without +85s button — #27)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusProperties { up = timelineFocus },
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
                                    modifier = Modifier.focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = "Предыдущая серия" },
                                    onClick = {
                                        persistProgressNow(pushCloud = true)
                                        currentIndex -= 1
                                        touchControls()
                                    },
                                )
                                PlayerIconButton(
                                    icon = Icons.Rounded.FastRewind,
                                    contentDescription = "Назад −10 сек",
                                    modifier = Modifier.focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = "Назад −10 сек" },
                                    onClick = {
                                        performSmartSeek(direction = -1, openControls = true)
                                    },
                                )
                                val playPauseLabel = if (isPlaying) "Пауза" else "Воспроизвести"
                                PlayerIconButton(
                                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = playPauseLabel,
                                    primary = true,
                                    modifier = Modifier
                                        .testTag("player_play_pause_button")
                                        .focusRequester(playPauseFocus)
                                        .focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = playPauseLabel },
                                    onClick = {
                                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                        touchControls()
                                    },
                                )
                                PlayerIconButton(
                                    icon = Icons.Rounded.FastForward,
                                    contentDescription = "Вперёд +10 сек",
                                    modifier = Modifier.focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = "Вперёд +10 сек" },
                                    onClick = {
                                        performSmartSeek(direction = +1, openControls = true)
                                    },
                                )
                                PlayerIconButton(
                                    icon = Icons.Rounded.SkipNext,
                                    contentDescription = "Следующая серия",
                                    enabled = hasNextEpisode,
                                    modifier = Modifier.focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = "Следующая серия" },
                                    onClick = {
                                        advanceToNextPlayableEpisode(markCompleted = inEndingWindow)
                                        touchControls()
                                    },
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TvActionButton(
                                    text = "Серии",
                                    icon = Icons.AutoMirrored.Rounded.List,
                                    modifier = Modifier
                                        .focusRequester(episodesButtonFocus)
                                        .focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = "Список серий" },
                                    onClick = { showEpisodeDrawer = true },
                                )
                                TvActionButton(
                                    text = "Настройки",
                                    icon = Icons.Rounded.Tune,
                                    modifier = Modifier
                                        .focusRequester(settingsButtonFocus)
                                        .focusProperties { up = timelineFocus },
                                    onFocused = { focusedControlLabel = "Настройки плеера" },
                                    onClick = {
                                        settingsRowFocusTarget = SettingsRowTarget.DEFAULT
                                        showSettingsDrawer = true
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Netflix-style Skip Opening Floating Button (above OSD scrim)
        AnimatedVisibility(
            visible = inOpeningWindow && !useWebViewFallback && !isAnyOverlayOpen,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = if (showControls) 168.dp else 44.dp),
        ) {
            TvActionButton(
                text = "Пропустить опенинг →",
                primary = true,
                modifier = Modifier.onFocusChanged { skipOpeningButtonFocused = it.isFocused },
                onClick = {
                    activeEp?.openingEndSec?.let { endSec ->
                        val targetMs = endSec * 1000L
                        exoPlayer.seekTo(targetMs)
                        positionMs = targetMs
                        openingSkippedForEpisode = true
                        skipOpeningButtonFocused = false
                        showToast("Опенинг пропущен")
                        if (showControls) {
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                        } else {
                            focusRestoreSeq += 1
                        }
                    }
                },
            )
        }

        // 6. Manual Next Episode Floating Button at Ending (when auto-play countdown is off/inactive)
        AnimatedVisibility(
            visible = inEndingWindow &&
                !endingDismissedForEpisode &&
                !useWebViewFallback &&
                !isAnyOverlayOpen &&
                hasNextEpisode &&
                nextEpisodeCountdown < 0,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = if (showControls) 168.dp else 44.dp),
        ) {
            val nextEp = nextEpisodeIndex?.let { activeEpisodes.getOrNull(it) }
            val nextBtnLabel = buildManualNextEpisodeButtonLabel(
                nextEpisode = nextEp,
                animeTitle = request.anime.title,
                otherTitles = allAltTitles,
                skipFillers = settings.skipFillers,
            )
            TvActionButton(
                text = nextBtnLabel,
                primary = true,
                modifier = Modifier
                    .testTag("player_manual_next_episode_button")
                    .onFocusChanged { endingButtonFocused = it.isFocused },
                onClick = {
                    endingButtonFocused = false
                    advanceToNextPlayableEpisode(markCompleted = true)
                },
            )
        }

        // 7. Auto-Play Next Episode Overlay (above OSD scrim)
        AnimatedVisibility(
            visible = isCountdownVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 36.dp, bottom = if (showControls) 168.dp else 48.dp)
                .onFocusChanged { countdownCardFocused = it.hasFocus },
        ) {
            val isSleepStopNext = sleepRemainingEpisodes == 1
            val nextEp = nextEpisodeIndex?.let { activeEpisodes.getOrNull(it) }
            PlayerNextEpisodeCountdownCard(
                countdownSec = nextEpisodeCountdown,
                isSleepStopNext = isSleepStopNext,
                nextEpisode = nextEp,
                animeTitle = request.anime.title,
                otherTitles = allAltTitles,
                skipFillers = settings.skipFillers,
                playNowFocusRequester = countdownPlayNowFocus,
                onMoveDown = {
                    if (showControls) {
                        touchControls(ControlsFocusTarget.TIMELINE)
                    } else {
                        touchControls(ControlsFocusTarget.PLAY_PAUSE)
                    }
                },
                onPlayNow = { advanceToNextPlayableEpisode(markCompleted = true) },
                onCancel = {
                    nextEpisodeCountdown = -1
                    endingDismissedForEpisode = true
                    countdownCardFocused = false
                    if (showControls) {
                        touchControls(ControlsFocusTarget.PLAY_PAUSE)
                    } else {
                        focusRestoreSeq += 1
                    }
                },
            )
        }

        // 8. Error overlay
        if (errorMessage != null && !isAnyOverlayOpen) {
            val hasAlternativeGroups = compatibleGroupsCount > 1
            val hasWebViewFallback = fallbackIframeUrl != null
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
                    if (hasAlternativeGroups) {
                        TvActionButton(
                            text = "Другая озвучка / плеер",
                            icon = Icons.Rounded.RecordVoiceOver,
                            primary = true,
                            modifier = Modifier.focusRequester(errorPrimaryFocus),
                            onClick = {
                                returnToSettingsOnSubClose = false
                                showDubbingDrawer = true
                            },
                        )
                    }
                    if (hasWebViewFallback) {
                        TvActionButton(
                            text = "Открыть в WebView плеере",
                            icon = Icons.Rounded.OpenInBrowser,
                            primary = !hasAlternativeGroups,
                            modifier = if (!hasAlternativeGroups) Modifier.focusRequester(errorPrimaryFocus) else Modifier,
                            onClick = {
                                errorMessage = null
                                loadedEpisodeId = currentEpisode?.id
                                useWebViewFallback = true
                            },
                        )
                    }
                    TvActionButton(
                        text = "Назад",
                        modifier = if (!hasAlternativeGroups && !hasWebViewFallback) Modifier.focusRequester(errorPrimaryFocus) else Modifier,
                        onClick = {
                            persistProgressNow(pushCloud = true)
                            onClose()
                        },
                    )
                }
            }
        }

        // 9. Quality Selector Overlay (works for separate streams AND adaptive HLS playlists)
        if (showQualityMenu && !sleepTimerTriggered) {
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
                                text = "Сейчас воспроизводится: ${PlayerLogic.formatResolutionLabel(activeVideoHeight)}",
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
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == focusTargetIdx) Modifier.focusRequester(qualityMenuFocus) else Modifier),
                                onClick = {
                                    when (option) {
                                        PlayerQualityOption.Auto -> {
                                            userSelectedAutoQuality = true
                                            applyHlsQualityPreference(null)
                                            scope.launch { repository.settingsStore.setPreferredQuality(0) }
                                            showToast("Качество: Авто")
                                        }
                                        is PlayerQualityOption.HlsTrackChoice -> {
                                            userSelectedAutoQuality = false
                                            applyHlsQualityPreference(option.height)
                                            scope.launch { repository.settingsStore.setPreferredQuality(option.height) }
                                            showToast("Качество: ${option.label}")
                                        }
                                        is PlayerQualityOption.StreamChoice -> {
                                            userSelectedAutoQuality = false
                                            if (option.stream.url != selectedStream?.url) {
                                                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                                                selectedStream = option.stream
                                                startStreamInExoPlayer(option.stream, pos, resetTrackConstraint = false)
                                            }
                                            scope.launch { repository.settingsStore.setPreferredQuality(option.stream.qualityRank) }
                                            showToast("Качество: ${option.label}")
                                        }
                                    }
                                    showQualityMenu = false
                                    closeSubMenuToSettingsOrControls(SettingsRowTarget.QUALITY)
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TvActionButton(
                            text = "Закрыть",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                showQualityMenu = false
                                closeSubMenuToSettingsOrControls(SettingsRowTarget.QUALITY)
                            },
                        )
                    }
                }
            }
        }

        // 10. Quick In-Player Dubbing & Player Switcher Drawer (scoped to current episode for seamless switching)
        if (showDubbingDrawer && !sleepTimerTriggered) {
            InPlayerDubbingDrawer(
                groups = request.episodeGroups,
                activeGroupIndex = activeGroupIndex,
                savedFilter = settings.dubbingFilterState,
                currentEpisode = currentEpisode,
                onSelectType = { type ->
                    scope.launch { repository.settingsStore.setDubbingTypeFilter(type) }
                },
                onSelectQuality = { quality ->
                    scope.launch { repository.settingsStore.setDubbingQualityFilter(quality) }
                },
                onSelectPlayer = { playerKey ->
                    scope.launch { repository.settingsStore.setDubbingPlayerFilter(playerKey) }
                },
                onResetFilters = {
                    scope.launch { repository.settingsStore.resetDubbingFilters() }
                },
                onSelectGroupIndex = { idx ->
                    val group = request.episodeGroups.getOrNull(idx) ?: return@InPlayerDubbingDrawer
                    if (group.episodes.isEmpty()) {
                        showToast("Нет доступных серий в этой озвучке")
                        return@InPlayerDubbingDrawer
                    }
                    if (idx == activeGroupIndex) {
                        repository.saveDubbingPreferenceAsync(
                            providerId = request.anime.providerId,
                            animeId = request.anime.id,
                            group = group,
                        )
                        showDubbingDrawer = false
                        closeSubMenuToSettingsOrControls(SettingsRowTarget.DUBBING)
                    } else {
                        val ep = currentEpisode
                        val matchedIndex = if (ep != null) {
                            PlayerLogic.findExactEpisodeIndex(group.episodes, ep)
                        } else {
                            0
                        }
                        if (matchedIndex < 0) {
                            val epNum = ep?.numberLabel?.trim().orEmpty()
                            showToast(
                                if (epNum.isNotEmpty()) {
                                    "Серия $epNum недоступна в этой озвучке"
                                } else {
                                    "Текущая серия недоступна в этой озвучке"
                                },
                            )
                            return@InPlayerDubbingDrawer
                        }
                        val savedPos = if (useWebViewFallback) positionMs else exoPlayer.currentPosition.coerceAtLeast(0L)
                        persistProgressNow(pushCloud = true)
                        repository.saveDubbingPreferenceAsync(
                            providerId = request.anime.providerId,
                            animeId = request.anime.id,
                            group = group,
                        )
                        pendingSeekMs = savedPos.takeIf { it > 0L }
                        failedGroupIndicesForEpisode.clear()
                        lastFailedEpisodeNumber = null
                        activeGroupIndex = idx
                        currentIndex = matchedIndex
                        showDubbingDrawer = false
                        returnToSettingsOnSubClose = false
                        errorMessage = null
                        showToast("Озвучка: ${group.displayLabel}")
                        touchControls(ControlsFocusTarget.PLAY_PAUSE)
                    }
                },
                onClose = {
                    showDubbingDrawer = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.DUBBING)
                },
            )
        }

        // 11. Quick In-Player Episode Drawer
        if (showEpisodeDrawer && !sleepTimerTriggered) {
            InPlayerEpisodeDrawer(
                episodes = activeEpisodes,
                currentIndex = currentIndex,
                animeTitle = request.anime.title,
                otherTitles = allAltTitles,
                episodeDrawerFocus = episodeDrawerFocus,
                onSelectEpisode = { idx ->
                    persistProgressNow(pushCloud = true)
                    currentIndex = idx
                    showEpisodeDrawer = false
                    touchControls()
                },
                onClose = {
                    showEpisodeDrawer = false
                    touchControls(ControlsFocusTarget.EPISODES_BUTTON)
                },
            )
        }

        // 12. Subtitle Styling Modal
        if (showSubtitleMenu && !sleepTimerTriggered) {
            val currentSizePreset = SubtitleSizePreset.fromSp(settings.subtitleSizeSp)
            val currentBgPreset = SubtitleBgPreset.fromOpacity(settings.subtitleBgOpacity)
            val selectedSizeIdx = SubtitleSizePreset.entries.indexOf(currentSizePreset).coerceAtLeast(0)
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
                            .width(520.dp)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("Субтитры", style = MaterialTheme.typography.headlineSmall)

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color(0xFF1A2236))
                                .padding(vertical = 12.dp, horizontal = 16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val previewBgAlpha = settings.subtitleBgOpacity.coerceIn(0, 100) / 100f
                            Text(
                                text = "Пример отображения субтитров",
                                color = Color.White,
                                fontSize = settings.subtitleSizeSp.coerceIn(14, 34).sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = previewBgAlpha))
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }

                        Text(
                            text = "Размер шрифта",
                            style = MaterialTheme.typography.labelLarge,
                            color = AniColors.TextSecondary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SubtitleSizePreset.entries.chunked(2).forEachIndexed { rowIdx, rowPresets ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    rowPresets.forEachIndexed { colIdx, preset ->
                                        val idx = rowIdx * 2 + colIdx
                                        val isSelected = preset == currentSizePreset
                                        TvActionButton(
                                            text = preset.labelRu,
                                            selected = isSelected,
                                            modifier = Modifier
                                                .weight(1f)
                                                .then(if (idx == selectedSizeIdx) Modifier.focusRequester(subtitleMenuFocus) else Modifier),
                                            onClick = {
                                                scope.launch { repository.settingsStore.setSubtitleSizeSp(preset.sp) }
                                                showToast("Субтитры: ${preset.labelRu}")
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Фон подложки",
                            style = MaterialTheme.typography.labelLarge,
                            color = AniColors.TextSecondary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SubtitleBgPreset.entries.forEach { preset ->
                                val isSelected = preset == currentBgPreset
                                TvActionButton(
                                    text = preset.labelRu,
                                    selected = isSelected,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        scope.launch { repository.settingsStore.setSubtitleBgOpacity(preset.opacityPercent) }
                                        showToast("Фон субтитров: ${preset.labelRu}")
                                    },
                                )
                            }
                        }

                        Spacer(Modifier.height(2.dp))
                        TvActionButton(
                            text = "Закрыть",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                showSubtitleMenu = false
                                closeSubMenuToSettingsOrControls(SettingsRowTarget.SUBTITLES)
                            },
                        )
                    }
                }
            }
        }

        // 12a. Live Translucent Image Enhancement Side Panel (leaves video visible for real-time tuning)
        if (showVideoEnhanceMenu && !sleepTimerTriggered) {
            val badgeAccent = when (runtimeEnhanceStatus.state) {
                VideoEnhanceLogic.RuntimeState.ACTIVE -> AniColors.AccentEmerald
                VideoEnhanceLogic.RuntimeState.AUTO_SKIPPED_HIGH_QUALITY -> AniColors.AccentCyan
                VideoEnhanceLogic.RuntimeState.COMPARE_ORIGINAL -> AniColors.AccentGold
                VideoEnhanceLogic.RuntimeState.OFF -> AniColors.TextSecondary
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("player_video_enhance_panel"),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .fillMaxHeight()
                        .background(Color(0xDE0E1320))
                        .border(1.dp, AniColors.BorderSubtle)
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Улучшение изображения", style = MaterialTheme.typography.headlineSmall)
                        TvActionButton(
                            text = "Закрыть",
                            onClick = {
                                compareOriginalActive = false
                                showVideoEnhanceMenu = false
                                closeSubMenuToSettingsOrControls(SettingsRowTarget.VIDEO_ENHANCE)
                            },
                        )
                    }

                    Spacer(Modifier.height(8.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("player_video_enhance_status_badge")
                            .clip(RoundedCornerShape(10.dp))
                            .background(badgeAccent.copy(alpha = 0.14f))
                            .border(1.dp, badgeAccent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = runtimeEnhanceStatus.panelBadgeText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }

                    Spacer(Modifier.height(12.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PlayerSettingsRow(
                            icon = Icons.Rounded.AutoAwesome,
                            title = "Улучшение изображения",
                            subtitle = if (currentVideoEnhanceMode.isEnabled) {
                                "Включено • нажмите, чтобы выключить"
                            } else {
                                "Выключено • нажмите, чтобы включить"
                            },
                            active = currentVideoEnhanceMode.isEnabled,
                            showChevron = false,
                            modifier = Modifier
                                .testTag("player_video_enhance_toggle")
                                .focusRequester(videoEnhanceMenuFocus),
                            onClick = {
                                val nextMode = currentVideoEnhanceMode.toggle()
                                videoEnhanceFailedForSession = false
                                compareOriginalActive = false
                                scope.launch { repository.settingsStore.setVideoEnhanceMode(nextMode) }
                                showToast(
                                    if (nextMode.isEnabled) {
                                        "Улучшение изображения: Вкл"
                                    } else {
                                        "Улучшение изображения: Выкл"
                                    },
                                )
                            },
                        )

                        if (currentVideoEnhanceMode.isEnabled) {
                            VideoEnhanceIntensityStepper(
                                intensityPercent = currentVideoEnhanceIntensity,
                                modifier = Modifier.testTag("player_video_enhance_intensity"),
                                onStep = { deltaSteps ->
                                    val nextIntensity = VideoEnhanceMode.stepIntensity(
                                        current = currentVideoEnhanceIntensity,
                                        deltaSteps = deltaSteps,
                                    )
                                    if (nextIntensity != currentVideoEnhanceIntensity) {
                                        compareOriginalActive = false
                                        scope.launch {
                                            repository.settingsStore.setVideoEnhanceIntensity(nextIntensity)
                                        }
                                    }
                                },
                                onCycle = {
                                    val nextIntensity = if (currentVideoEnhanceIntensity >= VideoEnhanceMode.MAX_INTENSITY) {
                                        VideoEnhanceMode.MIN_INTENSITY
                                    } else {
                                        VideoEnhanceMode.stepIntensity(currentVideoEnhanceIntensity, +1)
                                    }
                                    compareOriginalActive = false
                                    scope.launch {
                                        repository.settingsStore.setVideoEnhanceIntensity(nextIntensity)
                                    }
                                },
                            )

                            PlayerSettingsRow(
                                icon = Icons.Rounded.HighQuality,
                                title = "Порог качества",
                                subtitle = currentVideoEnhanceMaxSource.labelRu,
                                active = currentVideoEnhanceMaxSource == VideoEnhanceMaxSource.UP_TO_720P,
                                showChevron = false,
                                modifier = Modifier.testTag("player_video_enhance_max_source"),
                                onClick = {
                                    val nextThreshold = currentVideoEnhanceMaxSource.next()
                                    compareOriginalActive = false
                                    scope.launch {
                                        repository.settingsStore.setVideoEnhanceMaxSource(nextThreshold)
                                    }
                                    showToast("Обрабатывать видео: ${nextThreshold.shortLabel}")
                                },
                            )

                            if (
                                runtimeEnhanceStatus.state == VideoEnhanceLogic.RuntimeState.ACTIVE ||
                                runtimeEnhanceStatus.state == VideoEnhanceLogic.RuntimeState.COMPARE_ORIGINAL
                            ) {
                                PlayerSettingsRow(
                                    icon = Icons.Rounded.Tune,
                                    title = if (compareOriginalActive) "Показан оригинал (До)" else "Сравнить: До / После",
                                    subtitle = if (compareOriginalActive) {
                                        "Нажмите, чтобы вернуть улучшение"
                                    } else {
                                        "Мгновенно переключить на оригинал без перезагрузки"
                                    },
                                    active = compareOriginalActive,
                                    showChevron = false,
                                    modifier = Modifier.testTag("player_video_enhance_compare"),
                                    onClick = {
                                        compareOriginalActive = !compareOriginalActive
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 12b. Audio Boost (Night Mode) Selector Modal (#42)
        if (showAudioBoostMenu && !sleepTimerTriggered) {
            val selectedBoostIdx = AudioBoostPreset.entries
                .indexOf(currentAudioBoost)
                .coerceAtLeast(0)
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
                            .width(380.dp)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Усиление звука", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            text = "Поднимает громкость тихих диалогов поверх аудиопотока (Ночной режим)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextSecondary,
                        )
                        AudioBoostPreset.entries.forEachIndexed { idx, preset ->
                            val isSelected = preset == currentAudioBoost
                            TvActionButton(
                                text = preset.labelRu,
                                selected = isSelected,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("player_audio_boost_option_${preset.gainDb}")
                                    .then(if (idx == selectedBoostIdx) Modifier.focusRequester(audioBoostMenuFocus) else Modifier),
                                onClick = {
                                    scope.launch { repository.settingsStore.setAudioBoostDb(preset.gainDb) }
                                    showToast("Усиление звука: ${preset.shortLabel}")
                                    showAudioBoostMenu = false
                                    closeSubMenuToSettingsOrControls(SettingsRowTarget.AUDIO_BOOST)
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TvActionButton(
                            text = "Закрыть",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                showAudioBoostMenu = false
                                closeSubMenuToSettingsOrControls(SettingsRowTarget.AUDIO_BOOST)
                            },
                        )
                    }
                }
            }
        }

        // 13. Sleep Timer Selector Modal
        if (showSleepMenu && !sleepTimerTriggered) {
            val selectedSleepIdx = SleepTimerMode.entries
                .indexOf(sleepTimerMode)
                .coerceAtLeast(0)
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
                            .width(360.dp)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Таймер сна", style = MaterialTheme.typography.headlineSmall)
                        val activeStatus = when {
                            sleepTimerMode.durationMinutes != null && sleepRemainingSec > 0 ->
                                "Осталось: ${formatTimeMs(sleepRemainingSec * 1000L)}"
                            sleepTimerMode.episodesCount != null && sleepRemainingEpisodes > 0 ->
                                "Осталось серий: $sleepRemainingEpisodes"
                            else -> "Остановит плеер и сохранит прогресс"
                        }
                        Text(
                            text = activeStatus,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (sleepTimerMode != SleepTimerMode.OFF) AniColors.AccentCyan else AniColors.TextSecondary,
                        )
                        SleepTimerMode.entries.forEachIndexed { idx, mode ->
                            val isSelected = mode == sleepTimerMode
                            TvActionButton(
                                text = mode.labelRu,
                                selected = isSelected,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .then(if (idx == selectedSleepIdx) Modifier.focusRequester(sleepMenuFocus) else Modifier),
                                onClick = {
                                    sleepTimerMode = mode
                                    sleepTimerTriggered = false
                                    sleepEpisodeCountedForEpisode = false
                                    when {
                                        mode == SleepTimerMode.OFF -> {
                                            sleepRemainingSec = 0
                                            sleepRemainingEpisodes = 0
                                            showToast("Таймер сна выключен")
                                        }
                                        mode.episodesCount != null -> {
                                            sleepRemainingEpisodes = mode.episodesCount
                                            sleepRemainingSec = 0
                                            showToast("Таймер сна: ${mode.labelRu}")
                                        }
                                        mode.durationMinutes != null -> {
                                            sleepRemainingSec = mode.durationMinutes * 60
                                            sleepRemainingEpisodes = 0
                                            showToast("Таймер сна: ${mode.labelRu}")
                                        }
                                    }
                                    showSleepMenu = false
                                    closeSubMenuToSettingsOrControls(SettingsRowTarget.SLEEP)
                                },
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        TvActionButton(
                            text = "Закрыть",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                showSleepMenu = false
                                closeSubMenuToSettingsOrControls(SettingsRowTarget.SLEEP)
                            },
                        )
                    }
                }
            }
        }

        // 14. Unified Player Settings Side Drawer
        if (showSettingsDrawer && !sleepTimerTriggered) {
            val activeGroup = request.episodeGroups.getOrNull(activeGroupIndex)
            val sleepSettingsSubtitle = when {
                sleepTimerMode.durationMinutes != null && sleepRemainingSec > 0 -> {
                    val mins = (sleepRemainingSec + 59) / 60
                    "$mins мин"
                }
                sleepTimerMode.episodesCount != null && sleepRemainingEpisodes > 0 -> {
                    if (sleepRemainingEpisodes == 1) "После серии" else "Через $sleepRemainingEpisodes сер."
                }
                else -> "Выкл"
            }
            val firstFocusTarget = when {
                request.episodeGroups.size > 1 -> "dubbing"
                !useWebViewFallback -> "quality"
                else -> "sleep"
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Column(
                    modifier = Modifier
                        .width(400.dp)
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
                        Text("Настройки", style = MaterialTheme.typography.headlineSmall)
                        TvActionButton(
                            text = "Закрыть",
                            onClick = {
                                showSettingsDrawer = false
                                returnToSettingsOnSubClose = false
                                settingsRowFocusTarget = SettingsRowTarget.DEFAULT
                                touchControls(ControlsFocusTarget.SETTINGS_BUTTON)
                            },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (request.episodeGroups.size > 1) {
                            PlayerSettingsRow(
                                icon = Icons.Rounded.RecordVoiceOver,
                                title = "Озвучка и плеер",
                                subtitle = activeGroup?.displayLabelWithQuality
                                    ?: activeEp?.translationName
                                    ?: "По умолчанию",
                                showChevron = true,
                                modifier = Modifier
                                    .focusRequester(settingsDubbingFocus)
                                    .then(
                                        if (firstFocusTarget == "dubbing") {
                                            Modifier.focusRequester(settingsDrawerFocus)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                onClick = {
                                    returnToSettingsOnSubClose = true
                                    showSettingsDrawer = false
                                    showDubbingDrawer = true
                                },
                            )
                        }

                        if (!useWebViewFallback) {
                            PlayerSettingsRow(
                                icon = Icons.Rounded.HighQuality,
                                title = "Качество видео",
                                subtitle = currentQualityBadge,
                                showChevron = true,
                                modifier = Modifier
                                    .focusRequester(settingsQualityFocus)
                                    .then(
                                        if (firstFocusTarget == "quality") {
                                            Modifier.focusRequester(settingsDrawerFocus)
                                        } else {
                                            Modifier
                                        },
                                    ),
                                onClick = {
                                    returnToSettingsOnSubClose = true
                                    showSettingsDrawer = false
                                    showQualityMenu = true
                                },
                            )

                            PlayerSettingsRow(
                                icon = Icons.Rounded.AutoAwesome,
                                title = "Улучшение изображения",
                                subtitle = runtimeEnhanceStatus.settingsRowSubtitle,
                                active = runtimeEnhanceStatus.state == VideoEnhanceLogic.RuntimeState.ACTIVE,
                                showChevron = true,
                                modifier = Modifier
                                    .testTag("player_settings_video_enhance_row")
                                    .focusRequester(settingsVideoEnhanceFocus),
                                onClick = {
                                    returnToSettingsOnSubClose = true
                                    showSettingsDrawer = false
                                    showVideoEnhanceMenu = true
                                },
                            )

                            PlayerSettingsRow(
                                icon = Icons.Rounded.AspectRatio,
                                title = "Формат кадра",
                                subtitle = aspectMode.labelRu,
                                active = aspectMode != VideoAspectMode.FIT,
                                showChevron = false,
                                onClick = {
                                    val nextMode = aspectMode.next()
                                    scope.launch { repository.settingsStore.setAspectRatioMode(nextMode.storedValue) }
                                    showToast("Формат кадра: ${nextMode.labelRu}")
                                },
                            )

                            PlayerSettingsRow(
                                icon = Icons.Rounded.Speed,
                                title = "Скорость воспроизведения",
                                subtitle = "${playbackSpeed}x",
                                active = playbackSpeed != 1.0f,
                                showChevron = false,
                                onClick = {
                                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                                    val nextIdx = (speeds.indexOf(playbackSpeed) + 1) % speeds.size
                                    playbackSpeed = speeds[nextIdx]
                                    exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                                    showToast("Скорость: ${playbackSpeed}x")
                                },
                            )

                            PlayerSettingsRow(
                                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                                title = "Усиление звука",
                                subtitle = currentAudioBoost.labelRu,
                                active = currentAudioBoost != AudioBoostPreset.OFF,
                                showChevron = true,
                                modifier = Modifier
                                    .testTag("player_settings_audio_boost_row")
                                    .focusRequester(settingsAudioBoostFocus),
                                onClick = {
                                    returnToSettingsOnSubClose = true
                                    showSettingsDrawer = false
                                    showAudioBoostMenu = true
                                },
                            )

                            PlayerSettingsRow(
                                icon = Icons.Rounded.Subtitles,
                                title = "Субтитры",
                                subtitle = "${settings.subtitleSizeSp} sp • ${SubtitleBgPreset.fromOpacity(settings.subtitleBgOpacity).labelRu}",
                                showChevron = true,
                                modifier = Modifier.focusRequester(settingsSubtitlesFocus),
                                onClick = {
                                    returnToSettingsOnSubClose = true
                                    showSettingsDrawer = false
                                    showSubtitleMenu = true
                                },
                            )
                        }

                        if (settings.debugHudEnabled) {
                            PlayerSettingsRow(
                                icon = Icons.Rounded.BugReport,
                                title = "Статистика (Debug HUD)",
                                subtitle = if (showDebugHud) "Вкл • поверх видео" else "Выкл",
                                active = showDebugHud,
                                showChevron = false,
                                modifier = Modifier.testTag("player_settings_debug_hud_row"),
                                onClick = {
                                    showDebugHud = !showDebugHud
                                    showToast(if (showDebugHud) "Debug HUD: Вкл" else "Debug HUD: Выкл")
                                },
                            )
                        }

                        PlayerSettingsRow(
                            icon = Icons.Rounded.Bedtime,
                            title = "Таймер сна",
                            subtitle = sleepSettingsSubtitle,
                            active = sleepTimerMode != SleepTimerMode.OFF,
                            showChevron = true,
                            modifier = Modifier
                                .focusRequester(settingsSleepFocus)
                                .then(
                                    if (firstFocusTarget == "sleep") {
                                        Modifier.focusRequester(settingsDrawerFocus)
                                    } else {
                                        Modifier
                                    },
                                ),
                            onClick = {
                                returnToSettingsOnSubClose = true
                                showSettingsDrawer = false
                                showSleepMenu = true
                            },
                        )

                        if (fallbackIframeUrl != null) {
                            PlayerSettingsRow(
                                icon = Icons.Rounded.OpenInBrowser,
                                title = "Режим плеера",
                                subtitle = if (useWebViewFallback) "WebView (резервный)" else "Media3 (нативный)",
                                active = useWebViewFallback,
                                showChevron = false,
                                onClick = {
                                    if (!useWebViewFallback) {
                                        exoPlayer.pause()
                                        useWebViewFallback = true
                                        showSettingsDrawer = false
                                        returnToSettingsOnSubClose = false
                                        showToast("Режим плеера: WebView (резервный)")
                                        touchControls()
                                    } else {
                                        val stream = selectedStream
                                        if (stream != null) {
                                            useWebViewFallback = false
                                            if (exoPlayer.playbackState == Player.STATE_IDLE) {
                                                startStreamInExoPlayer(stream, positionMs)
                                            } else {
                                                exoPlayer.play()
                                            }
                                            showSettingsDrawer = false
                                            returnToSettingsOnSubClose = false
                                            showToast("Режим плеера: Media3 (нативный)")
                                            touchControls()
                                        } else {
                                            showToast("Нативный поток недоступен для этой озвучки")
                                        }
                                    }
                                },
                            )
                        }

                        Spacer(Modifier.height(4.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(AniColors.BorderSubtle),
                        )
                        Spacer(Modifier.height(4.dp))

                        PlayerSettingsRow(
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            title = "Выйти из плеера",
                            subtitle = "Сохранить прогресс и закрыть",
                            subtle = true,
                            showChevron = false,
                            onClick = {
                                showSettingsDrawer = false
                                returnToSettingsOnSubClose = false
                                persistProgressNow(pushCloud = true)
                                onClose()
                            },
                        )
                    }
                }
            }
        }

        // 15. Sleep Timer Triggered Overlay
        if (sleepTimerTriggered) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xDD000000)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = AniColors.BgSurface,
                    border = BorderStroke(1.5.dp, AniColors.AccentCoral),
                ) {
                    Column(
                        modifier = Modifier
                            .width(440.dp)
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = null,
                            tint = AniColors.AccentGold,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Таймер сна сработал",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Воспроизведение остановлено, прогресс сохранён",
                            style = MaterialTheme.typography.bodyLarge,
                            color = AniColors.TextSecondary,
                        )
                        Spacer(Modifier.height(22.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvActionButton(
                                text = "Продолжить просмотр",
                                primary = true,
                                modifier = Modifier.focusRequester(sleepTriggeredFocus),
                                onClick = {
                                    sleepTimerTriggered = false
                                    if (exoPlayer.playbackState == Player.STATE_ENDED) {
                                        if (!advanceToNextPlayableEpisode(markCompleted = true)) {
                                            exoPlayer.seekTo(0L)
                                            exoPlayer.play()
                                        }
                                    } else {
                                        exoPlayer.play()
                                    }
                                    touchControls()
                                },
                            )
                            TvActionButton(
                                text = "Выйти",
                                onClick = {
                                    persistProgressNow(pushCloud = true)
                                    onClose()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

internal fun buildNextEpisodeWarningSuffix(
    nextEpisode: EpisodeSource?,
    animeTitle: String,
    otherTitles: List<String>,
    skipFillers: Boolean,
): String {
    if (nextEpisode == null || skipFillers) return ""
    val tag = EpisodeMetadataEnricher.resolveEpisodeTag(nextEpisode, animeTitle, otherTitles)
    return EpisodeMetadataEnricher.formatNextEpisodeWarningSuffix(tag)
}

internal fun buildManualNextEpisodeButtonLabel(
    nextEpisode: EpisodeSource?,
    animeTitle: String,
    otherTitles: List<String>,
    skipFillers: Boolean,
): String {
    val suffix = buildNextEpisodeWarningSuffix(nextEpisode, animeTitle, otherTitles, skipFillers)
    return if (nextEpisode != null && suffix.isNotEmpty()) {
        "Следующая: Серия ${nextEpisode.numberLabel}$suffix →"
    } else {
        "Следующая серия →"
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerNextEpisodeCountdownCard(
    countdownSec: Int,
    isSleepStopNext: Boolean,
    nextEpisode: EpisodeSource?,
    animeTitle: String,
    otherTitles: List<String>,
    skipFillers: Boolean,
    playNowFocusRequester: FocusRequester = remember { FocusRequester() },
    onMoveDown: (() -> Unit)? = null,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        val focused = runCatching { playNowFocusRequester.requestFocus() }.isSuccess
        if (!focused) {
            withFrameNanos {}
            runCatching { playNowFocusRequester.requestFocus() }
        }
    }

    val warningSuffix = buildNextEpisodeWarningSuffix(nextEpisode, animeTitle, otherTitles, skipFillers)
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xEE121624),
        border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        modifier = Modifier
            .testTag("player_next_episode_card")
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    if (onMoveDown != null) {
                        onMoveDown()
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            },
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = if (isSleepStopNext) {
                    "Таймер сна через $countdownSec сек"
                } else {
                    "Следующая серия через $countdownSec сек"
                },
                style = MaterialTheme.typography.labelLarge,
                color = AniColors.AccentGold,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isSleepStopNext) {
                    "Остановка после текущей серии"
                } else {
                    "Серия ${nextEpisode?.numberLabel.orEmpty()}$warningSuffix"
                },
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.testTag("player_next_episode_title"),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.focusProperties {
                    up = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                },
            ) {
                TvActionButton(
                    text = if (isSleepStopNext) "Остановить сейчас" else "Включить сейчас",
                    primary = true,
                    modifier = Modifier
                        .focusRequester(playNowFocusRequester)
                        .focusProperties {
                            left = FocusRequester.Cancel
                            right = cancelFocusRequester
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        }
                        .testTag("player_countdown_play_now"),
                    onClick = onPlayNow,
                )
                TvActionButton(
                    text = "Отмена",
                    modifier = Modifier
                        .focusRequester(cancelFocusRequester)
                        .focusProperties {
                            left = playNowFocusRequester
                            right = FocusRequester.Cancel
                            up = FocusRequester.Cancel
                            down = FocusRequester.Cancel
                        }
                        .testTag("player_countdown_cancel"),
                    onClick = onCancel,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "◀ ▶ выбор • OK подтвердить • Назад — отмена",
                style = MaterialTheme.typography.bodySmall,
                color = AniColors.TextSecondary,
            )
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
internal fun InPlayerEpisodeDrawer(
    episodes: List<EpisodeSource>,
    currentIndex: Int,
    animeTitle: String,
    otherTitles: List<String>,
    episodeDrawerFocus: FocusRequester = remember { FocusRequester() },
    onSelectEpisode: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val episodeListState = rememberLazyListState(
        initialFirstVisibleItemIndex = currentIndex.coerceAtLeast(0),
    )
    LaunchedEffect(currentIndex, episodes.size) {
        if (episodes.isNotEmpty()) {
            episodeListState.scrollToItem(currentIndex.coerceIn(0, episodes.lastIndex))
        }
        withFrameNanos {}
        runCatching { episodeDrawerFocus.requestFocus() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .testTag("player_episode_drawer"),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(400.dp)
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
                TvActionButton(
                    text = "Закрыть",
                    onClick = onClose,
                )
            }
            Spacer(Modifier.height(14.dp))
            LazyColumn(
                state = episodeListState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                itemsIndexed(episodes, key = { idx, ep -> "${idx}_${ep.id}" }) { idx, ep ->
                    val isCurrent = idx == currentIndex
                    val tag = EpisodeMetadataEnricher.resolveEpisodeTag(ep, animeTitle, otherTitles)
                    PlayerEpisodeDrawerRow(
                        episode = ep,
                        episodeTag = tag,
                        isCurrent = isCurrent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("player_episode_row_${ep.numberLabel}")
                            .then(if (isCurrent) Modifier.focusRequester(episodeDrawerFocus) else Modifier),
                        onClick = { onSelectEpisode(idx) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerEpisodeDrawerRow(
    episode: EpisodeSource,
    episodeTag: EpisodeTag,
    isCurrent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "playerEpRowScale")
    val badgeLabel = EpisodeMetadataEnricher.formatBadgeLabel(episodeTag)
    val badgeColor = if (episodeTag.isFiller) AniColors.AccentGold else AniColors.AccentCyan

    val idleBg = if (isCurrent) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        isCurrent -> AniColors.GlassBorderSelected
        episodeTag.isFiller -> AniColors.AccentGold.copy(alpha = 0.35f)
        episodeTag.isRecap -> AniColors.AccentCyan.copy(alpha = 0.35f)
        else -> AniColors.GlassBorder
    }
    val titleColor = Color.White
    val subtitleColor = when {
        focused -> Color.White.copy(alpha = 0.88f)
        isCurrent -> Color(0xFFE2E8F0)
        else -> AniColors.TextSecondary
    }

    Column(
        modifier = modifier
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(12.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Серия ${episode.numberLabel}",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isCurrent || focused) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isCurrent || badgeLabel != null) {
                Spacer(Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (isCurrent) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(
                                    if (focused) Color(0x33FFFFFF)
                                    else AniColors.AccentCoralSoft,
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("player_episode_current_badge_${episode.numberLabel}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = if (focused) Color.White else AniColors.FocusCoralEnd,
                                modifier = Modifier.size(12.dp),
                            )
                            Text(
                                text = "Сейчас",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (focused) Color.White else AniColors.FocusCoralEnd,
                                maxLines = 1,
                            )
                        }
                    }
                    if (badgeLabel != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (focused) Color(0x30FFFFFF)
                                    else badgeColor.copy(alpha = 0.16f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = if (focused) Color(0x66FFFFFF) else badgeColor.copy(alpha = 0.55f),
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                .testTag("player_episode_badge_${episode.numberLabel}"),
                        ) {
                            Text(
                                text = badgeLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (focused) Color.White else badgeColor,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
        val epTitle = episode.title?.trim().orEmpty()
        if (epTitle.isNotEmpty()) {
            Text(
                text = epTitle,
                fontSize = 12.sp,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun InPlayerDubbingDrawer(
    groups: List<EpisodeGroup>,
    activeGroupIndex: Int,
    savedFilter: DubbingFilterState,
    currentEpisode: EpisodeSource? = null,
    onSelectType: (DubbingType) -> Unit,
    onSelectQuality: (DubbingQualityFilter) -> Unit,
    onSelectPlayer: (String) -> Unit,
    onResetFilters: () -> Unit,
    onSelectGroupIndex: (Int) -> Unit,
    onClose: () -> Unit,
) {
    val safeActiveIndex = activeGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
    val compatibleGroupCount = remember(groups, currentEpisode) {
        DubbingPickerLogic.countGroupsWithEpisode(groups, currentEpisode)
    }
    val availableFilters = remember(groups, currentEpisode) {
        DubbingPickerLogic.computeAvailableFilters(groups, currentEpisode)
    }
    var hasLocalOverride by remember(groups, currentEpisode) { mutableStateOf(false) }
    var filterState by remember(groups, currentEpisode) {
        mutableStateOf(DubbingPickerLogic.resolveEffectiveFilter(groups, savedFilter, currentEpisode))
    }
    LaunchedEffect(savedFilter, groups, currentEpisode) {
        if (!hasLocalOverride) {
            filterState = DubbingPickerLogic.resolveEffectiveFilter(groups, savedFilter, currentEpisode)
        }
    }

    val entries = remember(groups, filterState, currentEpisode) {
        DubbingPickerLogic.buildPickerEntries(groups, filterState, currentEpisode)
    }
    val selectedEntryIdx = remember(entries, safeActiveIndex) {
        entries.indexOfFirst { it.containsGroupIndex(safeActiveIndex) }
    }
    val dubbingListState = rememberLazyListState()
    val entryFocusRequesters = remember(entries) {
        entries.associate { it.id to FocusRequester() }
    }
    val emptyResetFocusRequester = remember { FocusRequester() }
    val closeFocusRequester = remember { FocusRequester() }
    var focusRestoreSeq by remember { mutableIntStateOf(0) }

    LaunchedEffect(focusRestoreSeq) {
        if (entries.isEmpty()) {
            withFrameNanos {}
            if (filterState.hasActiveFilter) {
                runCatching { emptyResetFocusRequester.requestFocus() }
            } else {
                runCatching { closeFocusRequester.requestFocus() }
            }
            return@LaunchedEffect
        }
        val targetIdx = if (selectedEntryIdx >= 0) selectedEntryIdx else 0
        val targetId = entries[targetIdx].id
        dubbingListState.scrollToItem((targetIdx - 1).coerceAtLeast(0))
        withFrameNanos {}
        val focused = runCatching {
            entryFocusRequesters[targetId]?.requestFocus()
        }.isSuccess
        if (!focused) {
            dubbingListState.scrollToItem(targetIdx)
            withFrameNanos {}
            runCatching { entryFocusRequesters[targetId]?.requestFocus() }
        }
    }

    val epLabel = currentEpisode?.numberLabel?.trim()?.takeIf { it.isNotEmpty() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000)),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Column(
            modifier = Modifier
                .width(500.dp)
                .fillMaxHeight()
                .background(AniColors.BgSurface)
                .border(1.dp, AniColors.BorderSubtle)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Озвучка и плеер", style = MaterialTheme.typography.headlineSmall)
                    val subtitleCount = when {
                        epLabel != null && compatibleGroupCount < groups.size -> {
                            if (filterState.isAutoPlayer && entries.size != compatibleGroupCount) {
                                "Серия $epLabel • Показано: ${entries.size} (ист.: $compatibleGroupCount из ${groups.size})"
                            } else {
                                "Серия $epLabel • Доступно: ${entries.size} из ${groups.size}"
                            }
                        }
                        epLabel != null -> {
                            if (filterState.isAutoPlayer && entries.size != compatibleGroupCount) {
                                "Серия $epLabel • Показано: ${entries.size} (ист.: $compatibleGroupCount)"
                            } else {
                                "Серия $epLabel • Всего: ${entries.size}"
                            }
                        }
                        filterState.isAutoPlayer && entries.size != groups.size -> {
                            "Показано: ${entries.size} (ист.: ${groups.size})"
                        }
                        else -> {
                            "Всего: ${entries.size}"
                        }
                    }
                    Text(
                        text = subtitleCount,
                        style = MaterialTheme.typography.bodySmall,
                        color = AniColors.TextMuted,
                    )
                }
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.focusRequester(closeFocusRequester),
                    onClick = onClose,
                )
            }

            DubbingFilterBar(
                availableFilters = availableFilters,
                filterState = filterState,
                compact = true,
                onSelectType = { type ->
                    hasLocalOverride = true
                    filterState = filterState.copy(type = type)
                    onSelectType(type)
                },
                onSelectQuality = { quality ->
                    hasLocalOverride = true
                    filterState = filterState.copy(quality = quality)
                    onSelectQuality(quality)
                },
                onSelectPlayer = { playerKey ->
                    hasLocalOverride = true
                    filterState = filterState.copy(playerKey = playerKey)
                    onSelectPlayer(playerKey)
                },
            )

            if (entries.isEmpty()) {
                if (filterState.hasActiveFilter) {
                    DubbingPickerEmptyState(
                        resetFocusRequester = emptyResetFocusRequester,
                        onResetFilters = {
                            hasLocalOverride = true
                            filterState = DubbingFilterState()
                            onResetFilters()
                            focusRestoreSeq += 1
                        },
                    )
                } else {
                    Text(
                        text = if (epLabel != null) {
                            "Нет доступных озвучек для серии $epLabel"
                        } else {
                            "Нет доступных озвучек"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
            } else {
                LazyColumn(
                    state = dubbingListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(horizontal = 3.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = entries,
                        key = { _, entry -> entry.id },
                    ) { _, entry ->
                        DubbingPickerEntryRow(
                            entry = entry,
                            isSelected = entry.containsGroupIndex(safeActiveIndex),
                            focusRequester = entryFocusRequesters[entry.id],
                            compact = true,
                            onClick = { onSelectGroupIndex(entry.primaryGroupIndex) },
                        )
                    }
                    if (
                        epLabel != null &&
                        compatibleGroupCount == 1 &&
                        groups.size > 1 &&
                        !filterState.hasActiveFilter &&
                        entries.size == 1
                    ) {
                        item(key = "single_episode_hint") {
                            Text(
                                text = "Другие озвучки не содержат серию $epLabel",
                                style = MaterialTheme.typography.bodySmall,
                                color = AniColors.TextMuted,
                                modifier = Modifier
                                    .testTag("dub_picker_single_episode_hint")
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerTimelineScrubBar(
    positionMs: Long,
    durationMs: Long,
    scrubPositionMs: Long?,
    isFocused: Boolean,
    canFocus: Boolean = true,
    previewFrame: TimelinePreviewFrame?,
    expectedFrameIndex: Int?,
    isLoadingPreview: Boolean,
    hasPreviewTiles: Boolean,
    focusRequester: FocusRequester,
    downFocusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onScrubStep: (direction: Int) -> Unit,
    onConfirmScrub: () -> Unit,
    onCancelScrub: () -> Unit,
    onHideControls: () -> Unit = {},
) {
    val activePosMs = (if (isFocused && scrubPositionMs != null) scrubPositionMs else positionMs)
        .coerceIn(0L, durationMs.coerceAtLeast(0L))
    val activeFraction = if (durationMs > 0L) (activePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val playbackFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Floating preview card above the timeline bar while focused (#28)
        if (isFocused && durationMs > 0L) {
            val deltaMs = activePosMs - positionMs
            val deltaText = when {
                abs(deltaMs) < 1000L -> null
                deltaMs > 0L -> "+${formatTimeMs(deltaMs)}"
                else -> "-${formatTimeMs(abs(deltaMs))}"
            }
            val matchingBitmap = previewFrame?.takeIf {
                expectedFrameIndex != null && it.frameIndex == expectedFrameIndex && !it.bitmap.isRecycled
            }?.bitmap
            val showImageBox = hasPreviewTiles && (matchingBitmap != null || isLoadingPreview)
            val cardWidth = if (showImageBox) 196.dp else 172.dp

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val trackAreaWidth = (maxWidth - 116.dp).coerceAtLeast(cardWidth)
                val targetCenterX = 58.dp + trackAreaWidth * activeFraction
                val clampedX = (targetCenterX - cardWidth / 2f).coerceIn(0.dp, (maxWidth - cardWidth).coerceAtLeast(0.dp))

                Surface(
                    modifier = Modifier
                        .offset(x = clampedX)
                        .width(cardWidth)
                        .testTag("player_timeline_preview"),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xEE0D111C),
                    border = BorderStroke(1.5.dp, AniColors.AccentCoral),
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (showImageBox) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(102.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(Color(0xFF090B12)),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (matchingBitmap != null) {
                                    Image(
                                        bitmap = matchingBitmap.asImageBitmap(),
                                        contentDescription = "Превью кадра ${formatTimeMs(activePosMs)}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        color = AniColors.AccentCoral,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatTimeMs(activePosMs),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            if (deltaText != null) {
                                Text(
                                    text = deltaText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = AniColors.AccentCyan,
                                )
                            }
                        }
                        Text(
                            text = "◀ ▶ выбор • OK переход",
                            fontSize = 10.sp,
                            color = AniColors.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("player_timeline_bar")
                .focusRequester(focusRequester)
                .focusProperties {
                    this.canFocus = canFocus
                    up = FocusRequester.Cancel
                    down = downFocusRequester
                }
                .onFocusChanged { state -> onFocusChanged(state.isFocused) }
                .onPreviewKeyEvent { event ->
                    if (!isFocused || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            onScrubStep(-1)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            onScrubStep(+1)
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                            onConfirmScrub()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            onCancelScrub()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (PlayerLogic.shouldHideControlsOnTimelineUp(isFocused, event.nativeKeyEvent.repeatCount)) {
                                onHideControls()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatTimeMs(activePosMs),
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (isFocused) AniColors.FocusCoralEnd else Color(0xFFE2E8F0),
            )
            Spacer(Modifier.width(14.dp))
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(22.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                val trackHeight = if (isFocused) 10.dp else 5.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = 0.24f)),
                ) {
                    if (isFocused && scrubPositionMs != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(playbackFraction)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.White.copy(alpha = 0.40f)),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(activeFraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .then(
                                if (isFocused) {
                                    Modifier.background(AniColors.FocusCoralBrush)
                                } else {
                                    Modifier.background(Color.White.copy(alpha = 0.85f))
                                },
                            ),
                    )
                }

                if (isFocused && durationMs > 0L) {
                    val thumbSize = 20.dp
                    val thumbX = (maxWidth * activeFraction - thumbSize / 2f)
                        .coerceIn(0.dp, (maxWidth - thumbSize).coerceAtLeast(0.dp))
                    Box(
                        modifier = Modifier
                            .offset(x = thumbX)
                            .size(thumbSize)
                            .clip(CircleShape)
                            .background(Color.White)
                            .border(3.dp, AniColors.FocusCoralStart, CircleShape),
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Text(
                text = formatTimeMs(durationMs),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFF94A3B8),
            )
        }
    }
}

@Composable
private fun VideoEnhanceIntensityStepper(
    intensityPercent: Int,
    modifier: Modifier = Modifier,
    onStep: (deltaSteps: Int) -> Unit,
    onCycle: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "enhanceScale")
    val clamped = VideoEnhanceMode.sanitizeIntensity(intensityPercent)
    val fraction = clamped / 100f

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        onStep(-1)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        onStep(+1)
                        true
                    }
                    else -> false
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onCycle,
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(AniColors.GlassSurface, RoundedCornerShape(12.dp))
                },
            )
            .border(
                width = 1.5.dp,
                color = if (focused) Color.White.copy(alpha = 0.28f) else AniColors.GlassBorder,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Интенсивность эффекта",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            )
            Text(
                text = "◀  $clamped%  ▶",
                color = if (focused) Color.White else AniColors.FocusCoralEnd,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color(0x40FFFFFF) else Color(0x28FFFFFF)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (focused) Color.White else AniColors.AccentCoral),
            )
        }

        Text(
            text = "◀ / ▶ на пульте для плавной настройки • OK для шага +10%",
            color = if (focused) Color.White.copy(alpha = 0.88f) else AniColors.TextSecondary,
            fontSize = 11.sp,
        )
    }
}

@Composable
internal fun PlayerDebugHudOverlay(
    stats: PlayerDebugStats,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(308.dp)
            .testTag("player_debug_hud")
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xC8090B12))
            .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = "DEBUG HUD",
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = AniColors.AccentCyan,
            letterSpacing = 0.8.sp,
        )
        DebugHudRow("Видео", stats.resolutionText)
        DebugHudRow("Кодеки", stats.codecsText)
        DebugHudRow("Битрейт", stats.bitrateText)
        DebugHudRow("Кадры", stats.fpsAndDropsText)
        DebugHudRow("Буфер", stats.bufferText)
        DebugHudRow("Улучшение", stats.videoEnhanceText)
        DebugHudRow("Плеер", stats.playerExtractorText)
        DebugHudRow("CDN", stats.cdnDomainText)
    }
}

@Composable
private fun DebugHudRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            color = AniColors.TextSecondary,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = value,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PlayerStatusPill(
    icon: ImageVector,
    text: String,
    accentColor: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xCC121624))
            .border(1.dp, accentColor.copy(alpha = 0.65f), RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun PlayerSettingsRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    subtle: Boolean = false,
    showChevron: Boolean = true,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "settingsRowScale")

    val idleBg = when {
        subtle -> Color.Transparent
        active -> AniColors.GlassSurfaceSelected
        else -> AniColors.GlassSurface
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        active -> AniColors.GlassBorderSelected
        subtle -> Color.Transparent
        else -> AniColors.GlassBorder
    }
    val iconTint = when {
        focused -> Color.White
        active -> AniColors.FocusCoralEnd
        subtle -> AniColors.TextMuted
        else -> AniColors.TextSecondary
    }
    val titleColor = when {
        focused -> Color.White
        subtle -> AniColors.TextSecondary
        else -> AniColors.TextPrimary
    }
    val subtitleColor = when {
        focused -> Color.White.copy(alpha = 0.88f)
        active -> AniColors.AccentCyan
        else -> AniColors.TextSecondary
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(12.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused || active) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron) {
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = if (focused) Color.White else AniColors.TextMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    onFocused: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.16f else 1f,
        animationSpec = tween(130),
        label = "playerIconScale",
    )

    LaunchedEffect(focused) {
        if (focused) {
            onFocused?.invoke()
        }
    }

    val tint = when {
        !enabled -> Color.White.copy(alpha = 0.28f)
        focused -> Color.White
        primary -> Color.White.copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.78f)
    }

    // Single-Spotlight Kinopoisk TV style: bare icon when unfocused (zero competing circles),
    // signature coral gradient circle + smooth scale & glow only when focused.
    Box(
        modifier = modifier
            .size(if (primary) 54.dp else 44.dp)
            .clickable(enabled = enabled, interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .then(
                if (focused && enabled) {
                    Modifier.background(AniColors.FocusCoralBrush, CircleShape)
                } else {
                    Modifier
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(if (primary) 30.dp else 24.dp),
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
                isFocusable = false
                isFocusableInTouchMode = false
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
        onRelease = { view ->
            view.stopLoading()
            view.onPause()
            view.destroy()
        },
        modifier = modifier,
    )
}
