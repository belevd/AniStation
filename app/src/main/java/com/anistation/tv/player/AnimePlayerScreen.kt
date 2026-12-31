package com.anistation.tv.player

import android.os.Looper
import android.util.TypedValue
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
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
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSkipTimingLogic
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.RemoteSkipTimingBundle
import com.anistation.tv.domain.model.ResolvedSkipTimings
import com.anistation.tv.domain.model.SkipTimingSource
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.TimelinePreviewTiles
import com.anistation.tv.domain.model.VideoStream
import com.anistation.tv.ui.components.formatTimeMs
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
    SKIP_OPENING,
    MANUAL_NEXT,
    COUNTDOWN,
}

private enum class SettingsRowTarget {
    DEFAULT,
    DUBBING,
    STREAM_SOURCE,
    QUALITY,
    VIDEO_ENHANCE,
    AUDIO_BOOST,
    SUBTITLES,
    SLEEP,
}

internal class PlayerFocusHandles {
    val playPause = FocusRequester()
    val episodesButton = FocusRequester()
    val settingsButton = FocusRequester()
    val timeline = FocusRequester()
    val skipOpening = FocusRequester()
    val manualNext = FocusRequester()
    val topBarBack = FocusRequester()
    val root = FocusRequester()
    val qualityMenu = FocusRequester()
    val streamSourceMenu = FocusRequester()
    val videoEnhanceMenu = FocusRequester()
    val audioBoostMenu = FocusRequester()
    val subtitleMenu = FocusRequester()
    val sleepMenu = FocusRequester()
    val sleepTriggered = FocusRequester()
    val countdownPlayNow = FocusRequester()
    val episodeDrawer = FocusRequester()
    val settingsDrawer = FocusRequester()
    val settingsDubbing = FocusRequester()
    val settingsStreamSource = FocusRequester()
    val settingsQuality = FocusRequester()
    val settingsVideoEnhance = FocusRequester()
    val settingsAudioBoost = FocusRequester()
    val settingsSubtitles = FocusRequester()
    val settingsSleep = FocusRequester()
    val errorPrimary = FocusRequester()
}

private data class SubtitleViewConfig(
    val sizeSp: Int,
    val bgOpacityPercent: Int,
    val bottomPaddingFraction: Float,
)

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
private fun applySubtitleStyle(
    playerView: PlayerView,
    sizeSp: Int,
    bgOpacityPercent: Int,
    bottomPaddingFraction: Float,
) {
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
    subtitleView.setBottomPaddingFraction(bottomPaddingFraction)
}

@OptIn(UnstableApi::class)
private fun samplePlayerDebugStats(
    exoPlayer: ExoPlayer,
    useWebViewFallback: Boolean,
    hlsTrackOptions: List<PlayerQualityOption.HlsTrackChoice>,
    bandwidthEstimateBps: Long,
    droppedFramesAccumulated: Int,
    selectedStream: VideoStream?,
    selectedHlsTrackHeight: Int?,
    fallbackIframeUrl: String?,
    activePlayerName: String?,
    videoEnhanceConfig: VideoEnhanceConfig,
    skipTimings: ResolvedSkipTimings = ResolvedSkipTimings.EMPTY,
): PlayerDebugStats {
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

    return PlayerDebugStats(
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
                config = videoEnhanceConfig,
                activeVideoWidth = vWidth,
                activeVideoHeight = vHeight,
                fallbackQualityRank = selectedHlsTrackHeight ?: selectedStream?.qualityRank ?: 0,
            ).debugHudText
        },
        playerExtractorText = PlayerLogic.formatPlayerExtractor(
            playerName = activePlayerName,
            isWebViewFallback = useWebViewFallback,
            isDash = selectedStream?.isDash == true,
            isHls = selectedStream?.isHls == true,
        ),
        cdnDomainText = PlayerLogic.extractCdnDomain(
            if (useWebViewFallback) fallbackIframeUrl else selectedStream?.url ?: fallbackIframeUrl,
        ),
        skipTimingsText = skipTimings.formatDebugSummary(),
    )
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
    val dubbingAffinityScores by remember {
        repository.observeDubbingAffinityScores()
    }.collectAsState(initial = emptyMap())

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
    var streamDirectTimings by remember { mutableStateOf(ResolvedSkipTimings.EMPTY) }
    var remoteSkipBundle by remember { mutableStateOf<RemoteSkipTimingBundle?>(null) }
    var remoteSkipBundleKey by remember { mutableStateOf<String?>(null) }
    val previewLoader = remember(previewTiles) { previewTiles?.let { TimelinePreviewLoader(it) } }
    DisposableEffect(previewLoader) {
        onDispose { previewLoader?.clear() }
    }
    var hlsTrackOptions by remember { mutableStateOf<List<PlayerQualityOption.HlsTrackChoice>>(emptyList()) }
    var selectedHlsTrackHeight by remember { mutableStateOf<Int?>(null) }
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

    // Optional Debug HUD state (#44) — read only inside leaf composable via provider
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
    var showCinematicPauseScreen by remember { mutableStateOf(false) }
    var showBottomEpisodeCarousel by remember { mutableStateOf(false) }
    var showEpisodeDrawer by remember { mutableStateOf(false) }
    var showDubbingDrawer by remember { mutableStateOf(false) }
    var showStreamSourceMenu by remember { mutableStateOf(false) }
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

    // Hoisted scroll state for Settings Drawer so submenu round-trips preserve scroll position
    val settingsDrawerScrollState = rememberScrollState()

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
    var quickSeekAccumulatedSec by remember { mutableIntStateOf(0) }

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
    var openingSeenLoaded by remember(request.anime.compositeKey, settings.activeProfileId) {
        mutableStateOf(false)
    }
    var firstSeenOpeningEpisodeKey by remember(request.anime.compositeKey, settings.activeProfileId) {
        mutableStateOf<String?>(null)
    }
    var skipOpeningAutoHidden by remember(request) { mutableStateOf(false) }
    val skipOpeningAutoHideProgress = remember(request) { Animatable(0f) }
    var endingDismissedForEpisode by remember { mutableStateOf(false) }
    var endingAutoCountdownStarted by remember { mutableStateOf(false) }

    LaunchedEffect(request.anime.compositeKey, settings.activeProfileId) {
        openingSeenLoaded = false
        firstSeenOpeningEpisodeKey = repository.getFirstSeenOpeningEpisodeKey(request.anime)
        openingSeenLoaded = true
    }

    val focus = remember { PlayerFocusHandles() }

    val exoPlayer = remember {
        ExoPlayer.Builder(context)
            .setLooper(Looper.getMainLooper())
            .build()
            .apply {
                playWhenReady = true
            }
    }
    var audioSessionId by remember(exoPlayer) { mutableIntStateOf(exoPlayer.audioSessionId) }

    // Reset interaction timestamp when entering WebView fallback so auto-hide counts a full 6s
    LaunchedEffect(useWebViewFallback) {
        if (useWebViewFallback) {
            lastInteractionTs = System.currentTimeMillis()
        }
    }

    val episodeProgressList by remember(request.anime.providerId, request.anime.id) {
        repository.observeEpisodeProgress(request.anime.providerId, request.anime.id)
    }.collectAsState(initial = emptyList())
    val episodeProgressByNumber = remember(episodeProgressList) {
        episodeProgressList.associateBy { it.episodeNumber.trim() }
    }

    fun touchControls(target: ControlsFocusTarget? = null) {
        if (target != null) {
            controlsFocusTarget = target
        }
        val wasHidden = !showControls || showCinematicPauseScreen
        showCinematicPauseScreen = false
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
        focusedControlLabel = null
        showCinematicPauseScreen = false
        showBottomEpisodeCarousel = false
        showControls = false
    }

    fun resetSettingsDrawerScroll() {
        scope.launch { settingsDrawerScrollState.scrollTo(0) }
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
        val inBurst = now - lastSeekEventTs <= PlayerLogic.SEEK_BURST_WINDOW_MS && lastSeekDirection == direction
        if (inBurst) {
            seekBurstCount += 1
        } else {
            seekBurstCount = 1
            quickSeekAccumulatedSec = 0
        }
        lastSeekDirection = direction
        lastSeekEventTs = now

        val stepSec = PlayerLogic.computeAcceleratedSeekStepSec(seekBurstCount)
        quickSeekAccumulatedSec += stepSec
        val deltaMs = direction * stepSec * 1000L
        val maxDur = exoPlayer.duration.takeIf { it > 0L } ?: durationMs.coerceAtLeast(0L)
        val targetMs = (exoPlayer.currentPosition + deltaMs).let { pos ->
            if (maxDur > 0L) pos.coerceIn(0L, maxDur) else pos.coerceAtLeast(0L)
        }
        exoPlayer.seekTo(targetMs)
        positionMs = targetMs
        val sign = if (direction > 0) "+" else "-"
        val label = "$sign${quickSeekAccumulatedSec} сек"
        if (openControls) {
            showToast(label)
            touchControls()
        } else {
            quickSeekHudText = label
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
        showStreamSourceMenu = false
        showDubbingDrawer = false
        showEpisodeDrawer = false
        showSettingsDrawer = false
        returnToSettingsOnSubClose = false
        resetSettingsDrawerScroll()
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

    fun applyHlsQualityPreference(
        preferredHeight: Int?,
        tracksOverride: List<PlayerQualityOption.HlsTrackChoice> = hlsTrackOptions,
    ) {
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (preferredHeight == null || preferredHeight <= 0) {
            builder.clearVideoSizeConstraints()
            builder.setForceHighestSupportedBitrate(false)
            selectedHlsTrackHeight = null
        } else {
            val exactTrack = tracksOverride.firstOrNull { it.height == preferredHeight }
                ?: tracksOverride.filter { it.height <= preferredHeight }.maxByOrNull { it.height }
                ?: tracksOverride.minByOrNull { abs(it.height - preferredHeight) }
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

    fun trySwitchToBackupGroup(ep: EpisodeSource): Boolean {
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

    // Re-prepare ExoPlayer ONLY when toggling GL pipeline attachment or sub-1080p FBO resolution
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
            streamDirectTimings = ResolvedSkipTimings.EMPTY
            remoteSkipBundle = null
            remoteSkipBundleKey = null
            scrubPositionMs = null
            isTimelineFocused = false
            loadedPreviewFrame = null
            isLoadingPreviewFrame = false
            quickSeekHudText = null
            quickSeekAccumulatedSec = 0
            droppedFramesAccumulated = 0
            bandwidthEstimateBps = 0L
            fallbackIframeUrl = ep.iframeUrl?.let { NetworkHelper.normalizeUrl(it) }
            nextEpisodeCountdown = -1
            openingSkippedForEpisode = false
            skipOpeningAutoHidden = false
            skipOpeningAutoHideProgress.snapTo(0f)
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
                    streamDirectTimings = ResolvedSkipTimings(
                        openingStartSec = resolution.openingStartSec,
                        openingEndSec = resolution.openingEndSec,
                        openingSource = if (
                            resolution.openingStartSec != null &&
                            resolution.openingEndSec != null &&
                            resolution.openingStartSec >= 0 &&
                            resolution.openingEndSec > resolution.openingStartSec
                        ) {
                            SkipTimingSource.NATIVE
                        } else {
                            null
                        },
                        endingStartSec = resolution.endingStartSec,
                        endingEndSec = resolution.endingEndSec,
                        endingSource = if (
                            resolution.endingStartSec != null &&
                            resolution.endingStartSec > 0 &&
                            (resolution.endingEndSec == null || resolution.endingEndSec > resolution.endingStartSec)
                        ) {
                            SkipTimingSource.NATIVE
                        } else {
                            null
                        },
                    )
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
            quickSeekAccumulatedSec = 0
        }
    }

    // Load cropped sprite-sheet preview frame while scrubbing along timeline (#28)
    val activeScrubCoord by remember {
        derivedStateOf {
            val target = scrubPositionMs
            val tiles = previewTiles
            if (isTimelineFocused && target != null && tiles != null) {
                PlayerLogic.resolvePreviewTileCoordinate(tiles, target)
            } else {
                null
            }
        }
    }
    LaunchedEffect(activeScrubCoord, previewLoader) {
        val coord = activeScrubCoord
        if (coord == null || previewLoader == null) {
            loadedPreviewFrame = null
            isLoadingPreviewFrame = false
            return@LaunchedEffect
        }
        if (loadedPreviewFrame?.frameIndex == coord.frameIndex) {
            isLoadingPreviewFrame = false
            return@LaunchedEffect
        }
        isLoadingPreviewFrame = true
        val frame = previewLoader.loadFrame(coord)
        loadedPreviewFrame = frame?.takeIf { it.frameIndex == coord.frameIndex }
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

    // Effective OP/ED timings cascade (Native -> Sibling groups -> Aniboom HTML -> AniSkip v2).
    // Uses derivedStateOf over non-2Hz state so it never recomposes on positionMs ticks.
    val effectiveSkipTimings by remember(request) {
        derivedStateOf {
            val ep = currentEpisode
            val activeGroup = effectiveEpisodeGroups.getOrNull(activeGroupIndex)
            val bundleKey = if (ep != null) "$activeGroupIndex:${ep.id}" else null
            val bundle = if (bundleKey != null && remoteSkipBundleKey == bundleKey) {
                remoteSkipBundle
            } else {
                null
            }
            EpisodeSkipTimingLogic.resolveEffectiveTimings(
                activeGroup = activeGroup,
                currentEpisode = ep,
                allGroups = effectiveEpisodeGroups,
                streamDirect = streamDirectTimings,
                remoteBundle = bundle,
                actualDurationSec = (durationMs / 1000L).toInt(),
            )
        }
    }

    // Async multi-source fallback for missing OP/ED timings (cached extra groups -> Aniboom HTML -> AniSkip v2).
    // Runs in parallel with stream loading for non-Aniboom sources; for Aniboom streams waits for stream resolve first.
    // Re-checks once real durationMs is known in case a duration-mismatched sibling donor gets rejected.
    val hasRealDuration by remember { derivedStateOf { durationMs > 0L } }
    LaunchedEffect(activeGroupIndex, currentEpisode?.id, isResolving, hasRealDuration) {
        val ep = currentEpisode ?: return@LaunchedEffect
        val activeGroup = effectiveEpisodeGroups.getOrNull(activeGroupIndex)
        val isAniboomCurrent = ep.iframeUrl?.let { repository.aniboomExtractor.canHandle(it) } == true
        if (isAniboomCurrent && isResolving) return@LaunchedEffect

        val bundleKey = "$activeGroupIndex:${ep.id}"
        if (remoteSkipBundleKey == bundleKey) return@LaunchedEffect

        val localResolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = ep,
            allGroups = effectiveEpisodeGroups,
            streamDirect = streamDirectTimings,
            actualDurationSec = (durationMs / 1000L).toInt(),
        )
        if (localResolved.isComplete) {
            return@LaunchedEffect
        }

        val fetched = runCatching {
            repository.loadRemoteSkipTimings(
                anime = request.anime,
                currentEpisode = ep,
                activeGroup = activeGroup,
                allGroups = effectiveEpisodeGroups,
                streamDirectTimings = streamDirectTimings,
                actualDurationSec = (durationMs / 1000L).toInt(),
            )
        }.getOrNull()

        if (currentEpisode?.id == ep.id) {
            remoteSkipBundle = fetched
            remoteSkipBundleKey = bundleKey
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

                    val posSec = (positionMs / 1000L).toInt()
                    val effEndingStart = effectiveSkipTimings.endingStartSec

                    val nextEp = nextEpisodeIndex?.let { activeEpisodes.getOrNull(it) }
                    if (
                        nextEp != null &&
                        PlayerLogic.shouldPrefetchNextEpisode(
                            positionSec = posSec,
                            durationSec = (durationMs / 1000L).toInt(),
                            endingStartSec = effEndingStart,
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

                    tick++
                    if (tick % 20 == 0 && exoPlayer.isPlaying) {
                        persistProgressNow(pushCloud = (tick % 60 == 0))
                    }
                }

                if (settings.debugHudEnabled && showDebugHud) {
                    val activePlayerName = ep?.playerName?.takeIf { it.isNotBlank() }
                        ?: request.episodeGroups.getOrNull(activeGroupIndex)?.playerName
                    debugStats = samplePlayerDebugStats(
                        exoPlayer = exoPlayer,
                        useWebViewFallback = useWebViewFallback,
                        hlsTrackOptions = hlsTrackOptions,
                        bandwidthEstimateBps = bandwidthEstimateBps,
                        droppedFramesAccumulated = droppedFramesAccumulated,
                        selectedStream = selectedStream,
                        selectedHlsTrackHeight = selectedHlsTrackHeight,
                        fallbackIframeUrl = fallbackIframeUrl,
                        activePlayerName = activePlayerName,
                        videoEnhanceConfig = videoEnhanceConfigRef.get(),
                        skipTimings = effectiveSkipTimings,
                    )
                }

                // Auto-hide controls on inactivity (5s playing in native mode; 6s idle in WebView fallback mode)
                val idleMs = System.currentTimeMillis() - lastInteractionTs
                val shouldAutoHideNative = !useWebViewFallback && isPlaying && idleMs > PlayerLogic.NATIVE_CONTROLS_AUTO_HIDE_MS
                val shouldAutoHideWebView = useWebViewFallback && !isResolving && idleMs > PlayerLogic.WEBVIEW_CONTROLS_AUTO_HIDE_MS
                if (
                    showControls &&
                    !isTimelineFocused &&
                    scrubPositionMs == null &&
                    !showEpisodeDrawer &&
                    !showDubbingDrawer &&
                    !showStreamSourceMenu &&
                    !showQualityMenu &&
                    !showVideoEnhanceMenu &&
                    !showAudioBoostMenu &&
                    !showSubtitleMenu &&
                    !showSleepMenu &&
                    !showSettingsDrawer &&
                    !sleepTimerTriggered &&
                    errorMessage == null &&
                    (shouldAutoHideNative || shouldAutoHideWebView)
                ) {
                    showControls = false
                }
            }
        }
    }

    // Derived states prevent 2Hz root recompositions on positionMs / durationMs ticks
    val hasDuration by remember { derivedStateOf { durationMs > 0L } }

    val inOpeningWindow by remember {
        derivedStateOf {
            val ep = currentEpisode
            val posSec = (positionMs / 1000L).toInt()
            val opStart = effectiveSkipTimings.openingStartSec
            val opEnd = effectiveSkipTimings.openingEndSec
            !isResolving &&
                loadedEpisodeId == ep?.id &&
                errorMessage == null &&
                opStart != null &&
                opEnd != null &&
                posSec in opStart until opEnd
        }
    }
    val inEndingWindow by remember {
        derivedStateOf {
            val ep = currentEpisode
            val posSec = (positionMs / 1000L).toInt()
            val durSec = (durationMs / 1000L).toInt()
            val endStart = effectiveSkipTimings.endingStartSec
            val endEnd = effectiveSkipTimings.endingEndSec
            !isResolving &&
                loadedEpisodeId == ep?.id &&
                errorMessage == null &&
                PlayerLogic.isInEndingWindow(
                    positionSec = posSec,
                    durationSec = durSec,
                    endingStartSec = endStart,
                    endingEndSec = endEnd,
                )
        }
    }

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

    val isAnyOverlayOpen = showDubbingDrawer ||
        showStreamSourceMenu ||
        showEpisodeDrawer ||
        showBottomEpisodeCarousel ||
        showQualityMenu ||
        showVideoEnhanceMenu ||
        showAudioBoostMenu ||
        showSubtitleMenu ||
        showSleepMenu ||
        showSettingsDrawer ||
        sleepTimerTriggered

    // Cinematic Pause Screen (Netflix / Kinopoisk TV): after 6s idle while paused, fade controls
    // into a clean title/progress pause view without disturbing playback state.
    LaunchedEffect(
        isPlaying,
        isBuffering,
        showControls,
        isAnyOverlayOpen,
        useWebViewFallback,
        errorMessage,
        isTimelineFocused,
        lastInteractionTs,
    ) {
        val eligibleNow = PlayerLogic.shouldShowCinematicPauseScreen(
            isPlaying = isPlaying,
            isBuffering = isBuffering,
            showControls = showControls,
            isAnyOverlayOpen = isAnyOverlayOpen,
            useWebViewFallback = useWebViewFallback,
            hasError = errorMessage != null,
            isTimelineFocused = isTimelineFocused,
            idleMs = PlayerLogic.PAUSE_SCREEN_IDLE_MS,
        )
        if (!eligibleNow) {
            showCinematicPauseScreen = false
            return@LaunchedEffect
        }
        delay(PlayerLogic.PAUSE_SCREEN_IDLE_MS)
        val elapsedMs = System.currentTimeMillis() - lastInteractionTs
        if (
            PlayerLogic.shouldShowCinematicPauseScreen(
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                showControls = showControls,
                isAnyOverlayOpen = isAnyOverlayOpen,
                useWebViewFallback = useWebViewFallback,
                hasError = errorMessage != null,
                isTimelineFocused = isTimelineFocused,
                idleMs = elapsedMs,
            )
        ) {
            showCinematicPauseScreen = true
        }
    }

    // Next episode countdown timer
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

    val currentOpeningEpisodeKey = currentEpisode?.let(PlayerLogic::normalizeOpeningEpisodeKey).orEmpty()
    val willAutoSkipOpening = PlayerLogic.shouldAutoSkipOpening(
        autoSkipEnabled = settings.autoSkipOpening,
        alreadySkippedInEpisode = openingSkippedForEpisode,
        inOpeningWindow = inOpeningWindow,
        openingSeenLoaded = openingSeenLoaded,
        firstSeenOpeningEpisodeKey = firstSeenOpeningEpisodeKey,
        currentEpisodeKey = currentOpeningEpisodeKey,
    )

    // First-time opening tracking & smart auto-skip: never auto-skip the very first opening shown
    // for an anime in the active profile; auto-skip only on subsequent episodes.
    LaunchedEffect(
        inOpeningWindow,
        openingSeenLoaded,
        settings.autoSkipOpening,
        openingSkippedForEpisode,
        currentEpisode?.id,
        useWebViewFallback,
        errorMessage,
    ) {
        if (!inOpeningWindow || !openingSeenLoaded || useWebViewFallback || errorMessage != null) {
            return@LaunchedEffect
        }
        val ep = currentEpisode ?: return@LaunchedEffect
        val epKey = PlayerLogic.normalizeOpeningEpisodeKey(ep)
        if (firstSeenOpeningEpisodeKey == null) {
            firstSeenOpeningEpisodeKey = epKey
            repository.markOpeningSeenIfAbsentAsync(request.anime, epKey)
            return@LaunchedEffect
        }
        val effOpeningEnd = effectiveSkipTimings.openingEndSec ?: return@LaunchedEffect
        if (
            PlayerLogic.shouldAutoSkipOpening(
                autoSkipEnabled = settings.autoSkipOpening,
                alreadySkippedInEpisode = openingSkippedForEpisode,
                inOpeningWindow = true,
                openingSeenLoaded = true,
                firstSeenOpeningEpisodeKey = firstSeenOpeningEpisodeKey,
                currentEpisodeKey = epKey,
            )
        ) {
            openingSkippedForEpisode = true
            val targetMs = effOpeningEnd * 1000L
            exoPlayer.seekTo(targetMs)
            positionMs = targetMs
            showToast("Опенинг пропущен")
        }
    }

    LaunchedEffect(inOpeningWindow) {
        if (!inOpeningWindow) {
            skipOpeningAutoHidden = false
            skipOpeningAutoHideProgress.snapTo(0f)
        }
    }

    val isTimelineScrubNearRightEdge by remember {
        derivedStateOf {
            if (!isTimelineFocused || durationMs <= 0L) {
                false
            } else {
                val activeMs = (scrubPositionMs ?: positionMs).coerceIn(0L, durationMs)
                (activeMs.toFloat() / durationMs.toFloat()) > 0.55f
            }
        }
    }

    val skipOpeningUiState = PlayerLogic.resolveSkipOpeningUiState(
        inOpeningWindow = inOpeningWindow,
        openingSeenLoaded = openingSeenLoaded,
        willAutoSkip = willAutoSkipOpening,
        useWebViewFallback = useWebViewFallback,
        isAnyOverlayOpen = isAnyOverlayOpen,
        hasError = errorMessage != null,
        showControls = showControls,
        showCinematicPauseScreen = showCinematicPauseScreen,
        isTimelineFocused = isTimelineFocused,
        isTimelineScrubNearRightEdge = isTimelineScrubNearRightEdge,
        autoHidden = skipOpeningAutoHidden,
        isPlaying = isPlaying,
        isBuffering = isBuffering,
    )

    // Smooth 7-second progress-bar countdown before auto-hiding the floating Skip Opening button
    LaunchedEffect(skipOpeningUiState.shouldTickAutoHide, activeGroupIndex, currentIndex) {
        if (!skipOpeningUiState.shouldTickAutoHide) return@LaunchedEffect
        val remainingFraction = (1f - skipOpeningAutoHideProgress.value).coerceIn(0f, 1f)
        val remainingMs = (remainingFraction * PlayerLogic.SKIP_OPENING_VISIBLE_MS).toInt()
        if (remainingMs <= 0) {
            skipOpeningAutoHidden = true
            return@LaunchedEffect
        }
        skipOpeningAutoHideProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing),
        )
        skipOpeningAutoHidden = true
    }

    val isSkipOpeningEligible = inOpeningWindow &&
        openingSeenLoaded &&
        !willAutoSkipOpening &&
        !useWebViewFallback &&
        !isAnyOverlayOpen &&
        errorMessage == null &&
        !showCinematicPauseScreen
    val isManualNextEligible = inEndingWindow &&
        !endingDismissedForEpisode &&
        !useWebViewFallback &&
        !isAnyOverlayOpen &&
        errorMessage == null &&
        hasNextEpisode &&
        nextEpisodeCountdown < 0
    val isCountdownEligible = nextEpisodeCountdown >= 0 &&
        hasNextEpisode &&
        !isAnyOverlayOpen &&
        !useWebViewFallback &&
        errorMessage == null

    // Skip Opening button stays visible for first 7s (with progress fill) and reappears whenever player controls are open.
    val showSkipOpening = skipOpeningUiState.visible
    val showManualNext = isManualNextEligible && !isTimelineFocused
    val isCountdownVisible = isCountdownEligible && !isTimelineFocused

    // Safeguard: if a floating CTA disappears while focused, restore focus immediately (#24)
    LaunchedEffect(showSkipOpening, showControls, isAnyOverlayOpen) {
        if (!showSkipOpening && skipOpeningButtonFocused) {
            skipOpeningButtonFocused = false
            if (showControls && !isAnyOverlayOpen) {
                controlsFocusTarget = ControlsFocusTarget.PLAY_PAUSE
            }
            focusRestoreSeq += 1
        }
    }
    LaunchedEffect(showManualNext, isCountdownVisible, showControls, isAnyOverlayOpen) {
        if (!showManualNext && endingButtonFocused) {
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
            showStreamSourceMenu -> {
                showStreamSourceMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.STREAM_SOURCE)
            }
            showQualityMenu -> {
                showQualityMenu = false
                closeSubMenuToSettingsOrControls(SettingsRowTarget.QUALITY)
            }
            showSettingsDrawer -> {
                showSettingsDrawer = false
                returnToSettingsOnSubClose = false
                settingsRowFocusTarget = SettingsRowTarget.DEFAULT
                resetSettingsDrawerScroll()
                touchControls(ControlsFocusTarget.SETTINGS_BUTTON)
            }
            showEpisodeDrawer -> {
                showEpisodeDrawer = false
                touchControls(ControlsFocusTarget.EPISODES_BUTTON)
            }
            showBottomEpisodeCarousel -> {
                showBottomEpisodeCarousel = false
                touchControls(ControlsFocusTarget.PLAY_PAUSE)
            }
            showCinematicPauseScreen -> {
                showCinematicPauseScreen = false
                hideControlsFromUser()
            }
            isTimelineFocused || scrubPositionMs != null -> {
                scrubPositionMs = null
                isTimelineFocused = false
                touchControls(ControlsFocusTarget.PLAY_PAUSE)
            }
            nextEpisodeCountdown >= 0 -> {
                nextEpisodeCountdown = -1
                endingDismissedForEpisode = true
                countdownCardFocused = false
                if (showControls) {
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                } else {
                    focusRestoreSeq += 1
                }
            }
            showControls && !isResolving && errorMessage == null -> {
                // First Back hides controls/scrim (native playing, native paused, and WebView mode).
                // Subsequent Back when controls are hidden exits to DetailsScreen.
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
        showCinematicPauseScreen,
        isCountdownVisible,
        showStreamSourceMenu,
        showQualityMenu,
        showVideoEnhanceMenu,
        showAudioBoostMenu,
        showSubtitleMenu,
        showSleepMenu,
        showSettingsDrawer,
        sleepTimerTriggered,
        showDubbingDrawer,
        showEpisodeDrawer,
        showBottomEpisodeCarousel,
        errorMessage,
        useWebViewFallback,
        focusRestoreSeq,
    ) {
        when {
            sleepTimerTriggered -> {
                withFrameNanos {}
                runCatching { focus.sleepTriggered.requestFocus() }
            }
            showSubtitleMenu -> {
                withFrameNanos {}
                runCatching { focus.subtitleMenu.requestFocus() }
            }
            showVideoEnhanceMenu -> {
                withFrameNanos {}
                runCatching { focus.videoEnhanceMenu.requestFocus() }
            }
            showAudioBoostMenu -> {
                withFrameNanos {}
                runCatching { focus.audioBoostMenu.requestFocus() }
            }
            showSleepMenu -> {
                withFrameNanos {}
                runCatching { focus.sleepMenu.requestFocus() }
            }
            showStreamSourceMenu -> {
                withFrameNanos {}
                runCatching { focus.streamSourceMenu.requestFocus() }
            }
            showQualityMenu -> {
                withFrameNanos {}
                runCatching { focus.qualityMenu.requestFocus() }
            }
            showSettingsDrawer -> {
                withFrameNanos {}
                val targetRequester = when (settingsRowFocusTarget) {
                    SettingsRowTarget.DUBBING -> focus.settingsDubbing
                    SettingsRowTarget.STREAM_SOURCE -> focus.settingsStreamSource
                    SettingsRowTarget.QUALITY -> focus.settingsQuality
                    SettingsRowTarget.VIDEO_ENHANCE -> focus.settingsVideoEnhance
                    SettingsRowTarget.AUDIO_BOOST -> focus.settingsAudioBoost
                    SettingsRowTarget.SUBTITLES -> focus.settingsSubtitles
                    SettingsRowTarget.SLEEP -> focus.settingsSleep
                    SettingsRowTarget.DEFAULT -> focus.settingsDrawer
                }
                val focused = runCatching { targetRequester.requestFocus() }.isSuccess
                if (!focused) {
                    runCatching { focus.settingsDrawer.requestFocus() }
                }
                settingsRowFocusTarget = SettingsRowTarget.DEFAULT
            }
            showDubbingDrawer || showEpisodeDrawer || showBottomEpisodeCarousel -> Unit
            errorMessage != null -> {
                withFrameNanos {}
                runCatching { focus.errorPrimary.requestFocus() }
            }
            showCinematicPauseScreen -> {
                withFrameNanos {}
                runCatching { focus.root.requestFocus() }
            }
            showControls && useWebViewFallback -> {
                withFrameNanos {}
                runCatching { focus.topBarBack.requestFocus() }
            }
            showControls -> {
                withFrameNanos {}
                val targetRequester = when (controlsFocusTarget) {
                    ControlsFocusTarget.PLAY_PAUSE -> focus.playPause
                    ControlsFocusTarget.EPISODES_BUTTON -> focus.episodesButton
                    ControlsFocusTarget.SETTINGS_BUTTON -> focus.settingsButton
                    ControlsFocusTarget.TIMELINE -> focus.timeline
                    ControlsFocusTarget.SKIP_OPENING -> focus.skipOpening
                    ControlsFocusTarget.MANUAL_NEXT -> focus.manualNext
                    ControlsFocusTarget.COUNTDOWN -> focus.countdownPlayNow
                }
                val focused = runCatching { targetRequester.requestFocus() }.isSuccess
                if (!focused) {
                    withFrameNanos {}
                    runCatching { targetRequester.requestFocus() }
                        .onFailure { runCatching { focus.playPause.requestFocus() } }
                }
                controlsFocusTarget = ControlsFocusTarget.PLAY_PAUSE
            }
            isCountdownVisible && !showControls -> {
                withFrameNanos {}
                val focused = runCatching { focus.countdownPlayNow.requestFocus() }.isSuccess
                if (!focused) {
                    withFrameNanos {}
                    runCatching { focus.countdownPlayNow.requestFocus() }
                }
            }
            else -> {
                withFrameNanos {}
                runCatching { focus.root.requestFocus() }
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

    val currentQualityBadge = remember(
        availableStreams,
        selectedStream,
        selectedHlsTrackHeight,
        activeVideoHeight,
        userSelectedAutoQuality,
    ) {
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

    val activeEp = currentEpisode
    val activeGroupLabel = request.episodeGroups.getOrNull(activeGroupIndex)?.displayLabel
        ?: activeEp?.translationName
    val isQuickSeekVisible = !showControls && quickSeekHudText != null && !isAnyOverlayOpen && errorMessage == null
    val subtitleBottomPadding = PlayerLogic.computeSubtitleBottomPaddingFraction(
        showControls = showControls && !isAnyOverlayOpen && errorMessage == null,
        isTimelineFocused = isTimelineFocused,
        isQuickSeekVisible = isQuickSeekVisible,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val code = event.nativeKeyEvent.keyCode

                val noModalOpen = !showEpisodeDrawer &&
                    !showBottomEpisodeCarousel &&
                    !showDubbingDrawer &&
                    !showStreamSourceMenu &&
                    !showQualityMenu &&
                    !showVideoEnhanceMenu &&
                    !showAudioBoostMenu &&
                    !showSubtitleMenu &&
                    !showSleepMenu &&
                    !showSettingsDrawer &&
                    !sleepTimerTriggered

                // Wake from Cinematic Pause Screen on any remote button press
                if (showCinematicPauseScreen && noModalOpen && errorMessage == null) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_SPACE,
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                        KeyEvent.KEYCODE_MEDIA_PLAY,
                        -> {
                            showCinematicPauseScreen = false
                            exoPlayer.play()
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_DPAD_LEFT,
                        KeyEvent.KEYCODE_DPAD_RIGHT,
                        -> {
                            showCinematicPauseScreen = false
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                            return@onPreviewKeyEvent true
                        }
                    }
                }

                // Re-open top bar scrim in WebView fallback mode when hidden
                if (!showControls && noModalOpen && useWebViewFallback && errorMessage == null) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (PlayerLogic.shouldOpenControlsOnHiddenVerticalDpad(event.nativeKeyEvent.repeatCount)) {
                                touchControls()
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> {
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                touchControls()
                            }
                            return@onPreviewKeyEvent true
                        }
                    }
                }

                // When controls are hidden in native mode (and countdown card isn't taking D-pad focus)
                if (!showControls && noModalOpen && !useWebViewFallback && errorMessage == null && !isCountdownVisible) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            if (!isResolving) {
                                performSmartSeek(direction = +1, openControls = false)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                            if (event.nativeKeyEvent.repeatCount > 0 && System.currentTimeMillis() - lastSeekEventTs < 220L) {
                                return@onPreviewKeyEvent true
                            }
                            if (!isResolving) {
                                performSmartSeek(direction = -1, openControls = false)
                            }
                            return@onPreviewKeyEvent true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> {
                            val effectiveOpeningEnd = effectiveSkipTimings.openingEndSec
                            if (skipOpeningUiState.okKeySkipsWhenControlsHidden && effectiveOpeningEnd != null) {
                                val targetMs = effectiveOpeningEnd * 1000L
                                exoPlayer.seekTo(targetMs)
                                positionMs = targetMs
                                openingSkippedForEpisode = true
                                if (activeEp != null && firstSeenOpeningEpisodeKey == null) {
                                    val epKey = PlayerLogic.normalizeOpeningEpisodeKey(activeEp)
                                    firstSeenOpeningEpisodeKey = epKey
                                    repository.markOpeningSeenIfAbsentAsync(request.anime, epKey)
                                }
                                showToast("Опенинг пропущен")
                                focusRestoreSeq += 1
                            } else if ((nextEpisodeCountdown >= 0 || (inEndingWindow && !endingDismissedForEpisode)) && hasNextEpisode) {
                                advanceToNextPlayableEpisode(markCompleted = true)
                                if (!sleepTimerTriggered) {
                                    focusRestoreSeq += 1
                                }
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
                            quickSeekAccumulatedSec = 0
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
        // Sibling focus anchor when controls & overlays are hidden (never an ancestor .focusable()!)
        Box(
            modifier = Modifier
                .size(1.dp)
                .testTag("player_root_focus")
                .focusRequester(focus.root)
                .focusProperties {
                    canFocus = (!showControls || showCinematicPauseScreen) &&
                        !isAnyOverlayOpen &&
                        errorMessage == null &&
                        !isCountdownVisible
                }
                .focusable(),
        )

        // 1. Video Surface (Native Media3 ExoPlayer OR WebView fallback)
        PlayerBoxSlot {
        if (useWebViewFallback && fallbackIframeUrl != null) {
            if (!sleepTimerTriggered) {
                EmbeddedWebViewPlayer(
                    url = fallbackIframeUrl!!,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            val subtitleConfig = SubtitleViewConfig(
                sizeSp = settings.subtitleSizeSp,
                bgOpacityPercent = settings.subtitleBgOpacity,
                bottomPaddingFraction = subtitleBottomPadding,
            )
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
                        applySubtitleStyle(
                            playerView = this,
                            sizeSp = subtitleConfig.sizeSp,
                            bgOpacityPercent = subtitleConfig.bgOpacityPercent,
                            bottomPaddingFraction = subtitleConfig.bottomPaddingFraction,
                        )
                        tag = subtitleConfig
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    if (view.resizeMode != resizeModeInt) {
                        view.resizeMode = resizeModeInt
                    }
                    val prev = view.tag as? SubtitleViewConfig
                    if (prev == null || prev.sizeSp != subtitleConfig.sizeSp || prev.bgOpacityPercent != subtitleConfig.bgOpacityPercent) {
                        applySubtitleStyle(
                            playerView = view,
                            sizeSp = subtitleConfig.sizeSp,
                            bgOpacityPercent = subtitleConfig.bgOpacityPercent,
                            bottomPaddingFraction = subtitleConfig.bottomPaddingFraction,
                        )
                        view.tag = subtitleConfig
                    } else if (prev.bottomPaddingFraction != subtitleConfig.bottomPaddingFraction) {
                        view.subtitleView?.setBottomPaddingFraction(subtitleConfig.bottomPaddingFraction)
                        view.tag = subtitleConfig
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
        }

        // 2–8. Playback HUD, Floating Actions, Carousel & Error Overlays
        PlayerBoxSlot {
        // 2. Loading / Buffering indicator
        if ((isResolving || (isBuffering && !useWebViewFallback && errorMessage == null)) && !sleepTimerTriggered) {
            PlayerBufferingOverlay(
                isResolving = isResolving,
                resolveStatus = resolveStatus,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        // 3. Resume toast pill
        PlayerResumeToast(
            message = resumeToast,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp),
        )

        // 3a. Optional non-interactive Debug HUD telemetry overlay (#44)
        if (settings.debugHudEnabled && showDebugHud && !isAnyOverlayOpen && !sleepTimerTriggered) {
            PlayerDebugHudContainer(
                statsProvider = { debugStats },
                showControls = showControls,
                modifier = Modifier.align(Alignment.TopEnd),
            )
        }

        // 3b. Brief non-interactive Quick-Seek HUD when controls are hidden (#29, ADR-0013)
        PlayerQuickSeekHud(
            visible = isQuickSeekVisible,
            hudText = quickSeekHudText,
            targetMsProvider = { quickSeekHudTargetMs },
            durationMsProvider = { durationMs },
            liftedAboveFloatingCta = !showControls && (showSkipOpening || showManualNext || isCountdownVisible),
            previewSpec = previewTiles,
            previewLoader = previewLoader,
            modifier = Modifier.align(Alignment.BottomCenter),
        )

        // 3c. Cinematic Pause Screen after 6s idle while paused (ADR-0013)
        PlayerCinematicPauseOverlay(
            visible = showCinematicPauseScreen && !isAnyOverlayOpen && errorMessage == null,
            animeTitle = request.anime.title,
            episodeNumber = activeEp?.numberLabel,
            episodeTitle = activeEp?.title,
            dubbingLabel = activeGroupLabel,
            qualityBadge = currentQualityBadge,
            positionMsProvider = { positionMs },
            durationMsProvider = { durationMs },
            modifier = Modifier.align(Alignment.Center),
        )

        // 4. Cinema Player OSD Controls
        PlayerOsdOverlay(
            visible = showControls && !showCinematicPauseScreen && !isAnyOverlayOpen && errorMessage == null,
            useWebViewFallback = useWebViewFallback,
            animeTitle = request.anime.title,
            activeEpisodeNumber = activeEp?.numberLabel,
            activeGroupLabel = activeGroupLabel,
            currentQualityBadge = currentQualityBadge,
            playbackSpeed = playbackSpeed,
            currentAudioBoost = currentAudioBoost,
            sleepTimerMode = sleepTimerMode,
            sleepRemainingSecProvider = { sleepRemainingSec },
            sleepRemainingEpisodes = sleepRemainingEpisodes,
            isPlaying = isPlaying,
            canSkipPrevious = currentIndex > 0,
            hasNextEpisode = hasNextEpisode,
            positionMsProvider = { positionMs },
            durationMsProvider = { durationMs },
            scrubPositionMs = scrubPositionMs,
            isTimelineFocused = isTimelineFocused,
            canFocusTimeline = showControls && !isAnyOverlayOpen && errorMessage == null,
            previewFrame = loadedPreviewFrame,
            expectedFrameIndex = activeScrubCoord?.frameIndex,
            isLoadingPreview = isLoadingPreviewFrame,
            hasPreviewTiles = previewTiles != null,
            focusedControlLabel = focusedControlLabel,
            topBarBackFocus = focus.topBarBack,
            timelineFocus = focus.timeline,
            playPauseFocus = focus.playPause,
            episodesButtonFocus = focus.episodesButton,
            settingsButtonFocus = focus.settingsButton,
            onFocusedControlLabelChange = { focusedControlLabel = it },
            onTimelineFocusChanged = { focused ->
                isTimelineFocused = focused
                if (focused) {
                    focusedControlLabel = null
                    lastInteractionTs = System.currentTimeMillis()
                    if (scrubPositionMs == null) {
                        scrubPositionMs = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
                    }
                    scrubBurstCount = 0
                } else {
                    scrubPositionMs = null
                    scrubBurstCount = 0
                }
            },
            onScrubStep = { direction ->
                if (durationMs > 0L) {
                    val now = System.currentTimeMillis()
                    if (now - scrubLastEventTs < 95L) return@PlayerOsdOverlay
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
            onTimelineMoveUp = {
                when {
                    isSkipOpeningEligible -> {
                        scrubPositionMs = null
                        scrubBurstCount = 0
                        isTimelineFocused = false
                        touchControls(ControlsFocusTarget.SKIP_OPENING)
                    }
                    isManualNextEligible -> {
                        scrubPositionMs = null
                        scrubBurstCount = 0
                        isTimelineFocused = false
                        touchControls(ControlsFocusTarget.MANUAL_NEXT)
                    }
                    isCountdownEligible -> {
                        scrubPositionMs = null
                        scrubBurstCount = 0
                        isTimelineFocused = false
                        touchControls(ControlsFocusTarget.COUNTDOWN)
                    }
                    else -> hideControlsFromUser()
                }
            },
            onSkipPrevious = {
                persistProgressNow(pushCloud = true)
                currentIndex -= 1
                touchControls(ControlsFocusTarget.PLAY_PAUSE)
            },
            onRewind = { performSmartSeek(direction = -1, openControls = true) },
            onTogglePlayPause = {
                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                touchControls()
            },
            onFastForward = { performSmartSeek(direction = +1, openControls = true) },
            onSkipNext = {
                advanceToNextPlayableEpisode(markCompleted = inEndingWindow)
                if (!sleepTimerTriggered) {
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                }
            },
            onOpenEpisodes = { showEpisodeDrawer = true },
            onOpenSettings = {
                settingsRowFocusTarget = SettingsRowTarget.DEFAULT
                showSettingsDrawer = true
            },
            onCloseWebView = {
                persistProgressNow(pushCloud = true)
                onClose()
            },
            episodesCount = activeEpisodes.size,
            canOpenBottomCarousel = activeEpisodes.size > 1 && !useWebViewFallback,
            onOpenBottomCarousel = {
                showCinematicPauseScreen = false
                showBottomEpisodeCarousel = true
            },
            upFallbackFocus = if (showSkipOpening) focus.skipOpening else null,
        )

        // 4b. YouTube TV-style Bottom Up-Next Episode Carousel (▼ from transport bar, ADR-0013)
        if (showBottomEpisodeCarousel && !sleepTimerTriggered) {
            PlayerBottomEpisodeCarousel(
                episodes = activeEpisodes,
                currentIndex = currentIndex,
                dubbingLabel = activeGroupLabel,
                animeTitle = request.anime.title,
                otherTitles = allAltTitles,
                episodeProgressByNumber = episodeProgressByNumber,
                onSelectEpisode = { idx ->
                    persistProgressNow(pushCloud = true)
                    currentIndex = idx
                    showBottomEpisodeCarousel = false
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                },
                onReturnToControls = {
                    showBottomEpisodeCarousel = false
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                },
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }

        // 5. Skip Opening Floating Button (7s progress-bar auto-hide; reappears when controls menu is open)
        PlayerFloatingSkipOpeningPill(
            visible = showSkipOpening,
            showControls = showControls && !showCinematicPauseScreen,
            autoHideProgressProvider = { skipOpeningAutoHideProgress.value },
            showAutoHideProgress = skipOpeningUiState.showAutoHideProgress,
            focusRequester = focus.skipOpening,
            onFocusChanged = { focused ->
                skipOpeningButtonFocused = focused
                if (focused) {
                    lastInteractionTs = System.currentTimeMillis()
                }
            },
            onMoveDown = {
                skipOpeningButtonFocused = false
                if (showControls) {
                    touchControls(if (hasDuration) ControlsFocusTarget.TIMELINE else ControlsFocusTarget.PLAY_PAUSE)
                } else {
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                }
            },
            onClick = {
                effectiveSkipTimings.openingEndSec?.let { endSec ->
                    val targetMs = endSec * 1000L
                    exoPlayer.seekTo(targetMs)
                    positionMs = targetMs
                    openingSkippedForEpisode = true
                    if (activeEp != null && firstSeenOpeningEpisodeKey == null) {
                        val epKey = PlayerLogic.normalizeOpeningEpisodeKey(activeEp)
                        firstSeenOpeningEpisodeKey = epKey
                        repository.markOpeningSeenIfAbsentAsync(request.anime, epKey)
                    }
                    skipOpeningButtonFocused = false
                    showToast("Опенинг пропущен")
                    if (showControls) {
                        touchControls(ControlsFocusTarget.PLAY_PAUSE)
                    } else {
                        focusRestoreSeq += 1
                    }
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd),
        )

        // 6. Manual Next Episode Floating Button at Ending
        PlayerFloatingManualNextPill(
            visible = showManualNext,
            showControls = showControls,
            nextEpisode = nextEpisodeIndex?.let { activeEpisodes.getOrNull(it) },
            animeTitle = request.anime.title,
            otherTitles = allAltTitles,
            skipFillers = settings.skipFillers,
            focusRequester = focus.manualNext,
            onFocusChanged = { endingButtonFocused = it },
            onMoveDown = {
                endingButtonFocused = false
                if (showControls) {
                    touchControls(if (hasDuration) ControlsFocusTarget.TIMELINE else ControlsFocusTarget.PLAY_PAUSE)
                } else {
                    touchControls(ControlsFocusTarget.PLAY_PAUSE)
                }
            },
            onClick = {
                endingButtonFocused = false
                advanceToNextPlayableEpisode(markCompleted = true)
                if (!sleepTimerTriggered) {
                    if (showControls) {
                        touchControls(ControlsFocusTarget.PLAY_PAUSE)
                    } else {
                        focusRestoreSeq += 1
                    }
                }
            },
            modifier = Modifier.align(Alignment.BottomEnd),
        )

        // 7. Auto-Play Next Episode Overlay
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
                playNowFocusRequester = focus.countdownPlayNow,
                autoFocusOnAppear = !showControls,
                onMoveDown = {
                    countdownCardFocused = false
                    if (showControls) {
                        touchControls(if (hasDuration) ControlsFocusTarget.TIMELINE else ControlsFocusTarget.PLAY_PAUSE)
                    } else {
                        touchControls(ControlsFocusTarget.PLAY_PAUSE)
                    }
                },
                onPlayNow = {
                    countdownCardFocused = false
                    advanceToNextPlayableEpisode(markCompleted = true)
                    if (!sleepTimerTriggered) {
                        if (showControls) {
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                        } else {
                            focusRestoreSeq += 1
                        }
                    }
                },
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
            PlayerErrorOverlay(
                errorMessage = errorMessage.orEmpty(),
                hasAlternativeGroups = compatibleGroupsCount > 1,
                hasWebViewFallback = fallbackIframeUrl != null,
                primaryFocusRequester = focus.errorPrimary,
                onSwitchDubbing = {
                    returnToSettingsOnSubClose = false
                    showDubbingDrawer = true
                },
                onOpenWebView = {
                    errorMessage = null
                    loadedEpisodeId = currentEpisode?.id
                    useWebViewFallback = true
                },
                onBack = {
                    persistProgressNow(pushCloud = true)
                    onClose()
                },
                modifier = Modifier.align(Alignment.Center),
            )
        }
        }

        // 9–15. Modals & Drawers
        PlayerBoxSlot {
        // 9. Quality Selector Modal
        if (showQualityMenu && !sleepTimerTriggered) {
            PlayerQualityModal(
                qualityOptions = qualityOptions,
                availableStreamsCount = availableStreams.size,
                selectedStreamUrl = selectedStream?.url,
                selectedHlsTrackHeight = selectedHlsTrackHeight,
                activeVideoHeight = activeVideoHeight,
                qualityMenuFocus = focus.qualityMenu,
                onSelectOption = { option ->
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
                onClose = {
                    showQualityMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.QUALITY)
                },
            )
        }

        // 9b. Stream Source Selector Modal (Level 2: Server/Balancer for current dubbing)
        val alternativeStreamSources = remember(request.episodeGroups, activeGroupIndex, currentEpisode) {
            DubbingPickerLogic.findAlternativePlayersForActiveGroup(
                groups = request.episodeGroups,
                activeGroupIndex = activeGroupIndex,
                requiredEpisode = currentEpisode,
            )
        }
        if (showStreamSourceMenu && !sleepTimerTriggered && alternativeStreamSources.size > 1) {
            val activeGroup = request.episodeGroups.getOrNull(activeGroupIndex)
            PlayerStreamSourceModal(
                dubbingTitle = activeGroup?.translationName?.ifBlank { "Текущая озвучка" } ?: "Текущая озвучка",
                sources = alternativeStreamSources,
                streamSourceMenuFocus = focus.streamSourceMenu,
                onSelectSource = { option ->
                    val targetGroup = request.episodeGroups.getOrNull(option.groupIndex)
                    if (targetGroup == null || option.groupIndex == activeGroupIndex) {
                        showStreamSourceMenu = false
                        closeSubMenuToSettingsOrControls(SettingsRowTarget.STREAM_SOURCE)
                    } else {
                        val ep = currentEpisode
                        val matchedIndex = if (ep != null) {
                            PlayerLogic.findExactEpisodeIndex(targetGroup.episodes, ep)
                        } else {
                            0
                        }
                        if (matchedIndex < 0) {
                            showToast("Текущая серия недоступна на сервере ${option.playerLabel}")
                        } else {
                            val savedPos = if (useWebViewFallback) positionMs else exoPlayer.currentPosition.coerceAtLeast(0L)
                            persistProgressNow(pushCloud = true)
                            // Switching only the stream server keeps the same studio — don't inflate studio choice stats
                            repository.saveDubbingPreferenceAsync(
                                providerId = request.anime.providerId,
                                animeId = request.anime.id,
                                group = targetGroup,
                                recordChoiceStat = false,
                            )
                            pendingSeekMs = savedPos.takeIf { it > 0L }
                            failedGroupIndicesForEpisode.clear()
                            lastFailedEpisodeNumber = null
                            activeGroupIndex = option.groupIndex
                            currentIndex = matchedIndex
                            showStreamSourceMenu = false
                            returnToSettingsOnSubClose = false
                            resetSettingsDrawerScroll()
                            errorMessage = null
                            showToast("Источник: ${option.playerLabel}")
                            touchControls(ControlsFocusTarget.PLAY_PAUSE)
                        }
                    }
                },
                onClose = {
                    showStreamSourceMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.STREAM_SOURCE)
                },
            )
        }

        // 10. Quick In-Player Dubbing Switcher Drawer
        if (showDubbingDrawer && !sleepTimerTriggered) {
            InPlayerDubbingDrawer(
                groups = request.episodeGroups,
                activeGroupIndex = activeGroupIndex,
                savedFilter = settings.dubbingFilterState,
                currentEpisode = currentEpisode,
                affinityScores = dubbingAffinityScores,
                onSelectType = { type ->
                    scope.launch { repository.settingsStore.setDubbingTypeFilter(type) }
                },
                onSelectQuality = { quality ->
                    scope.launch { repository.settingsStore.setDubbingQualityFilter(quality) }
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
                        resetSettingsDrawerScroll()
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
                episodeDrawerFocus = focus.episodeDrawer,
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
            PlayerSubtitleModal(
                subtitleSizeSp = settings.subtitleSizeSp,
                subtitleBgOpacity = settings.subtitleBgOpacity,
                subtitleMenuFocus = focus.subtitleMenu,
                onSelectSize = { preset ->
                    scope.launch { repository.settingsStore.setSubtitleSizeSp(preset.sp) }
                    showToast("Субтитры: ${preset.labelRu}")
                },
                onSelectBg = { preset ->
                    scope.launch { repository.settingsStore.setSubtitleBgOpacity(preset.opacityPercent) }
                    showToast("Фон субтитров: ${preset.labelRu}")
                },
                onClose = {
                    showSubtitleMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.SUBTITLES)
                },
            )
        }

        // 12a. Live Translucent Image Enhancement Side Panel
        if (showVideoEnhanceMenu && !sleepTimerTriggered) {
            PlayerVideoEnhancePanel(
                currentVideoEnhanceMode = currentVideoEnhanceMode,
                currentVideoEnhanceIntensity = currentVideoEnhanceIntensity,
                currentVideoEnhanceMaxSource = currentVideoEnhanceMaxSource,
                compareOriginalActive = compareOriginalActive,
                runtimeEnhanceStatus = runtimeEnhanceStatus,
                videoEnhanceMenuFocus = focus.videoEnhanceMenu,
                onToggleMode = {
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
                onStepIntensity = { deltaSteps ->
                    val nextIntensity = VideoEnhanceMode.stepIntensity(
                        current = currentVideoEnhanceIntensity,
                        deltaSteps = deltaSteps,
                    )
                    if (nextIntensity != currentVideoEnhanceIntensity) {
                        compareOriginalActive = false
                        scope.launch { repository.settingsStore.setVideoEnhanceIntensity(nextIntensity) }
                    }
                },
                onCycleIntensity = {
                    val nextIntensity = if (currentVideoEnhanceIntensity >= VideoEnhanceMode.MAX_INTENSITY) {
                        VideoEnhanceMode.MIN_INTENSITY
                    } else {
                        VideoEnhanceMode.stepIntensity(currentVideoEnhanceIntensity, +1)
                    }
                    compareOriginalActive = false
                    scope.launch { repository.settingsStore.setVideoEnhanceIntensity(nextIntensity) }
                },
                onCycleMaxSource = {
                    val nextThreshold = currentVideoEnhanceMaxSource.next()
                    compareOriginalActive = false
                    scope.launch { repository.settingsStore.setVideoEnhanceMaxSource(nextThreshold) }
                    showToast("Обрабатывать видео: ${nextThreshold.shortLabel}")
                },
                onToggleCompare = { compareOriginalActive = !compareOriginalActive },
                onClose = {
                    compareOriginalActive = false
                    showVideoEnhanceMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.VIDEO_ENHANCE)
                },
            )
        }

        // 12b. Audio Boost (Night Mode) Selector Modal (#42)
        if (showAudioBoostMenu && !sleepTimerTriggered) {
            PlayerAudioBoostModal(
                currentAudioBoost = currentAudioBoost,
                audioBoostMenuFocus = focus.audioBoostMenu,
                onSelectPreset = { preset ->
                    scope.launch { repository.settingsStore.setAudioBoostDb(preset.gainDb) }
                    showToast("Усиление звука: ${preset.shortLabel}")
                    showAudioBoostMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.AUDIO_BOOST)
                },
                onClose = {
                    showAudioBoostMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.AUDIO_BOOST)
                },
            )
        }

        // 13. Sleep Timer Selector Modal
        if (showSleepMenu && !sleepTimerTriggered) {
            PlayerSleepTimerModal(
                sleepTimerMode = sleepTimerMode,
                sleepRemainingSecProvider = { sleepRemainingSec },
                sleepRemainingEpisodes = sleepRemainingEpisodes,
                sleepMenuFocus = focus.sleepMenu,
                onSelectMode = { mode ->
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
                onClose = {
                    showSleepMenu = false
                    closeSubMenuToSettingsOrControls(SettingsRowTarget.SLEEP)
                },
            )
        }

        // 14. Unified Player Settings Side Drawer
        if (showSettingsDrawer && !sleepTimerTriggered) {
            val activeGroup = request.episodeGroups.getOrNull(activeGroupIndex)
            val activeSourceOption = alternativeStreamSources.firstOrNull { it.isSelected }
            val streamSourceSummary = activeSourceOption?.let { active ->
                val qualityPart = active.qualityBadge?.let { " • $it" }.orEmpty()
                val othersCount = (alternativeStreamSources.size - 1).coerceAtLeast(0)
                if (othersCount > 0) "${active.playerLabel}$qualityPart (ещё $othersCount)" else "${active.playerLabel}$qualityPart"
            }
            PlayerSettingsDrawer(
                hasMultipleGroups = request.episodeGroups.size > 1,
                dubbingSubtitle = activeGroup?.translationName?.ifBlank { activeGroup.displayLabel }
                    ?: activeEp?.translationName
                    ?: "По умолчанию",
                useWebViewFallback = useWebViewFallback,
                hasFallbackIframe = fallbackIframeUrl != null,
                currentQualityBadge = currentQualityBadge,
                runtimeEnhanceStatus = runtimeEnhanceStatus,
                aspectMode = aspectMode,
                playbackSpeed = playbackSpeed,
                currentAudioBoost = currentAudioBoost,
                subtitleSizeSp = settings.subtitleSizeSp,
                subtitleBgOpacity = settings.subtitleBgOpacity,
                debugHudSettingEnabled = settings.debugHudEnabled,
                showDebugHud = showDebugHud,
                sleepTimerMode = sleepTimerMode,
                sleepRemainingSecProvider = { sleepRemainingSec },
                sleepRemainingEpisodes = sleepRemainingEpisodes,
                scrollState = settingsDrawerScrollState,
                settingsDrawerFocus = focus.settingsDrawer,
                settingsDubbingFocus = focus.settingsDubbing,
                settingsStreamSourceFocus = focus.settingsStreamSource,
                streamSourceSubtitle = streamSourceSummary,
                hasMultipleStreamSources = alternativeStreamSources.size > 1,
                onOpenStreamSource = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showStreamSourceMenu = true
                },
                settingsQualityFocus = focus.settingsQuality,
                settingsVideoEnhanceFocus = focus.settingsVideoEnhance,
                settingsAudioBoostFocus = focus.settingsAudioBoost,
                settingsSubtitlesFocus = focus.settingsSubtitles,
                settingsSleepFocus = focus.settingsSleep,
                onOpenDubbing = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showDubbingDrawer = true
                },
                onOpenQuality = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showQualityMenu = true
                },
                onOpenVideoEnhance = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showVideoEnhanceMenu = true
                },
                onCycleAspectMode = {
                    val nextMode = aspectMode.next()
                    scope.launch { repository.settingsStore.setAspectRatioMode(nextMode.storedValue) }
                    showToast("Формат кадра: ${nextMode.labelRu}")
                },
                onCycleSpeed = {
                    val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                    val nextIdx = (speeds.indexOf(playbackSpeed) + 1) % speeds.size
                    playbackSpeed = speeds[nextIdx]
                    exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
                    showToast("Скорость: ${playbackSpeed}x")
                },
                onOpenAudioBoost = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showAudioBoostMenu = true
                },
                onOpenSubtitles = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showSubtitleMenu = true
                },
                onToggleDebugHud = {
                    showDebugHud = !showDebugHud
                    showToast(if (showDebugHud) "Debug HUD: Вкл" else "Debug HUD: Выкл")
                },
                onOpenSleep = {
                    returnToSettingsOnSubClose = true
                    showSettingsDrawer = false
                    showSleepMenu = true
                },
                onTogglePlayerMode = {
                    if (!useWebViewFallback) {
                        exoPlayer.pause()
                        useWebViewFallback = true
                        showSettingsDrawer = false
                        returnToSettingsOnSubClose = false
                        resetSettingsDrawerScroll()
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
                            resetSettingsDrawerScroll()
                            showToast("Режим плеера: Media3 (нативный)")
                            touchControls()
                        } else {
                            showToast("Нативный поток недоступен для этой озвучки")
                        }
                    }
                },
                episodesCount = activeEpisodes.size,
                onOpenEpisodes = {
                    returnToSettingsOnSubClose = false
                    showSettingsDrawer = false
                    showEpisodeDrawer = true
                },
                onExitPlayer = {
                    showSettingsDrawer = false
                    returnToSettingsOnSubClose = false
                    resetSettingsDrawerScroll()
                    persistProgressNow(pushCloud = true)
                    onClose()
                },
                onClose = {
                    showSettingsDrawer = false
                    returnToSettingsOnSubClose = false
                    settingsRowFocusTarget = SettingsRowTarget.DEFAULT
                    resetSettingsDrawerScroll()
                    touchControls(ControlsFocusTarget.SETTINGS_BUTTON)
                },
            )
        }

        // 15. Sleep Timer Triggered Overlay
        if (sleepTimerTriggered) {
            PlayerSleepTriggeredOverlay(
                sleepTriggeredFocus = focus.sleepTriggered,
                onContinue = {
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
                onExit = {
                    persistProgressNow(pushCloud = true)
                    onClose()
                },
            )
        }
        }
    }
}

/**
 * Non-inline Compose slot boundary so ART JIT-compiles [AnimePlayerScreen] and its
 * overlay/modal subtrees independently (staying well under ART's 16,384-instruction JIT cap).
 */
@Composable
private fun BoxScope.PlayerBoxSlot(
    content: @Composable BoxScope.() -> Unit,
) {
    content()
}

internal fun pickPreferredStream(streams: List<VideoStream>, preferredQuality: Int): VideoStream? {
    if (streams.isEmpty()) return null
    if (preferredQuality <= 0) {
        return streams.maxByOrNull { it.qualityRank }
    }
    return streams.firstOrNull { it.qualityRank == preferredQuality }
        ?: streams.filter { it.qualityRank <= preferredQuality }.maxByOrNull { it.qualityRank }
        ?: streams.minByOrNull { it.qualityRank }
}
