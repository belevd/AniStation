package com.anistation.tv.player

import android.annotation.SuppressLint
import android.view.KeyEvent
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.EpisodeTag
import com.anistation.tv.domain.model.TimelinePreviewTiles
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.theme.AniColors
import kotlin.math.abs

@Composable
internal fun PlayerBufferingOverlay(
    isResolving: Boolean,
    resolveStatus: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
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

@Composable
internal fun PlayerResumeToast(
    message: String?,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xDD121624))
                .border(1.dp, AniColors.AccentCoral, RoundedCornerShape(999.dp))
                .padding(horizontal = 18.dp, vertical = 8.dp),
        ) {
            Text(
                text = message.orEmpty(),
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
internal fun PlayerDebugHudContainer(
    statsProvider: () -> PlayerDebugStats,
    showControls: Boolean,
    modifier: Modifier = Modifier,
) {
    PlayerDebugHudOverlay(
        stats = statsProvider(),
        modifier = modifier.padding(
            top = if (showControls) 92.dp else 20.dp,
            end = 24.dp,
        ),
    )
}

@Composable
internal fun PlayerQuickSeekHud(
    visible: Boolean,
    hudText: String?,
    targetMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    liftedAboveFloatingCta: Boolean,
    modifier: Modifier = Modifier,
    previewSpec: TimelinePreviewTiles? = null,
    previewLoader: TimelinePreviewLoader? = null,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
            .padding(bottom = if (liftedAboveFloatingCta) 104.dp else 44.dp)
            .testTag("player_quick_seek_hud"),
    ) {
        val targetMs = targetMsProvider()
        val durationMs = durationMsProvider()
        val hudProgress = if (durationMs > 0L) {
            (targetMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        val quickCoord = remember(previewSpec, targetMs) {
            if (previewSpec != null) {
                PlayerLogic.resolvePreviewTileCoordinate(previewSpec, targetMs)
            } else {
                null
            }
        }
        var quickPreviewFrame by remember(previewLoader) {
            mutableStateOf<TimelinePreviewFrame?>(null)
        }
        var isLoadingQuickPreview by remember(previewLoader) {
            mutableStateOf(false)
        }

        LaunchedEffect(quickCoord, previewLoader) {
            val coord = quickCoord
            if (coord == null || previewLoader == null) {
                quickPreviewFrame = null
                isLoadingQuickPreview = false
                return@LaunchedEffect
            }
            if (quickPreviewFrame?.frameIndex == coord.frameIndex && quickPreviewFrame?.bitmap?.isRecycled == false) {
                isLoadingQuickPreview = false
                return@LaunchedEffect
            }
            isLoadingQuickPreview = true
            val loaded = previewLoader.loadFrame(coord)
            if (loaded != null && loaded.frameIndex == coord.frameIndex && !loaded.bitmap.isRecycled) {
                quickPreviewFrame = loaded
            }
            isLoadingQuickPreview = false
        }

        val matchingBitmap = quickPreviewFrame?.takeIf {
            quickCoord != null && it.frameIndex == quickCoord.frameIndex && !it.bitmap.isRecycled
        }?.bitmap
        val matchingImageBitmap = remember(matchingBitmap) {
            matchingBitmap?.asImageBitmap()
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (previewSpec != null && previewLoader != null && durationMs > 0L) {
                Box(
                    modifier = Modifier
                        .size(width = 128.dp, height = 72.dp)
                        .testTag("player_quick_seek_preview")
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xEE090B12))
                        .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        matchingImageBitmap != null -> {
                            Image(
                                bitmap = matchingImageBitmap,
                                contentDescription = "Превью кадра ${formatTimeMs(targetMs)}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        isLoadingQuickPreview -> {
                            CircularProgressIndicator(
                                color = AniColors.AccentCoral,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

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
                        text = hudText.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                        ),
                        color = AniColors.AccentCoral,
                    )
                    Text(
                        text = "${formatTimeMs(targetMs)} / ${formatTimeMs(durationMs)}",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        ),
                        color = Color.White,
                    )
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(hudProgress)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(AniColors.FocusCoralBrush),
                        )
                    }
                    if (durationMs > 0L) {
                        val dotSize = 8.dp
                        val dotX = (maxWidth * hudProgress - dotSize / 2f)
                            .coerceIn(0.dp, (maxWidth - dotSize).coerceAtLeast(0.dp))
                        Box(
                            modifier = Modifier
                                .offset(x = dotX)
                                .size(dotSize)
                                .clip(CircleShape)
                                .background(Color.White),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlayerCinematicPauseOverlay(
    visible: Boolean,
    animeTitle: String,
    episodeNumber: String?,
    episodeTitle: String?,
    dubbingLabel: String?,
    qualityBadge: String,
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(320)),
        exit = fadeOut(animationSpec = tween(180)),
        modifier = modifier.fillMaxSize(),
    ) {
        val positionMs = positionMsProvider()
        val durationMs = durationMsProvider()
        val progress = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("player_cinematic_pause_overlay")
                .background(
                    Brush.horizontalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xD9090B12),
                            0.52f to Color(0x66090B12),
                            1.0f to Color(0x33090B12),
                        ),
                    ),
                )
                .padding(horizontal = 56.dp, vertical = 44.dp),
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .widthIn(max = 560.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "На паузе",
                    style = MaterialTheme.typography.labelLarge.copy(
                        letterSpacing = 0.8.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = AniColors.AccentCoral,
                )

                Text(
                    text = animeTitle,
                    style = MaterialTheme.typography.displaySmall,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                val epLine = buildList {
                    episodeNumber?.takeIf { it.isNotBlank() }?.let { add("Серия $it") }
                    episodeTitle?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                }.joinToString(" • ")
                if (epLine.isNotEmpty()) {
                    Text(
                        text = epLine,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFFE2E8F0),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val metaPillText = buildList {
                    dubbingLabel?.trim()?.takeIf { it.isNotBlank() }?.let { add(it) }
                    qualityBadge.takeIf { it.isNotBlank() }?.let { add(it) }
                }.joinToString(" • ")
                if (metaPillText.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xB3121624))
                            .border(1.dp, AniColors.GlassBorderSelected, RoundedCornerShape(999.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = metaPillText,
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFFE2E8F0),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Column(
                    modifier = Modifier.width(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.22f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp))
                                .background(AniColors.FocusCoralBrush),
                        )
                    }
                    Text(
                        text = "${formatTimeMs(positionMs)} / ${formatTimeMs(durationMs)}",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = Color(0xFFCBD5E1),
                    )
                }
            }

            Text(
                text = "Нажмите любую кнопку для управления",
                style = MaterialTheme.typography.bodySmall,
                color = AniColors.TextSecondary.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.BottomStart),
            )
        }
    }
}

@kotlin.OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerBottomEpisodeCarousel(
    episodes: List<EpisodeSource>,
    currentIndex: Int,
    dubbingLabel: String?,
    animeTitle: String,
    otherTitles: List<String>,
    episodeProgressByNumber: Map<String, EpisodeProgressEntity>,
    onSelectEpisode: (Int) -> Unit,
    onReturnToControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val initialIndex = (currentIndex - 1).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val targetFocusIndex = remember(currentIndex, episodes.size) {
        if (episodes.isEmpty()) 0 else (currentIndex + 1).coerceAtMost(episodes.lastIndex)
    }
    val targetFocusRequester = remember { FocusRequester() }
    val horizontalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 32.dp,
        trailingMargin = 48.dp,
    )

    LaunchedEffect(episodes.size, targetFocusIndex) {
        if (episodes.isEmpty()) return@LaunchedEffect
        listState.scrollToItem((targetFocusIndex - 1).coerceAtLeast(0))
        withFrameNanos {}
        val focused = runCatching { targetFocusRequester.requestFocus() }.isSuccess
        if (!focused) {
            listState.scrollToItem(targetFocusIndex)
            withFrameNanos {}
            runCatching { targetFocusRequester.requestFocus() }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("player_bottom_episode_carousel")
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Transparent,
                        0.22f to Color(0xBF090B12),
                        1.0f to Color(0xF5090B12),
                    ),
                ),
            )
            .padding(top = 18.dp, bottom = 14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Серии (${episodes.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                )
                if (!dubbingLabel.isNullOrBlank()) {
                    Text(
                        text = "•  $dubbingLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = "▲ или Назад — к управлению",
                style = MaterialTheme.typography.bodySmall,
                color = AniColors.TextSecondary,
                maxLines = 1,
            )
        }

        Spacer(Modifier.height(6.dp))

        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
            LazyRow(
                state = listState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(episodes, key = { idx, ep -> "${idx}_${ep.id}" }) { idx, ep ->
                    val isCurrent = idx == currentIndex
                    val tag = EpisodeMetadataEnricher.resolveEpisodeTag(ep, animeTitle, otherTitles)
                    val progress = episodeProgressByNumber[ep.numberLabel.trim()]
                    PlayerBottomEpisodeCard(
                        episode = ep,
                        episodeTag = tag,
                        isCurrent = isCurrent,
                        progress = progress,
                        modifier = Modifier
                            .testTag("player_bottom_episode_card_${ep.numberLabel}")
                            .then(if (idx == targetFocusIndex) Modifier.focusRequester(targetFocusRequester) else Modifier),
                        onMoveUp = onReturnToControls,
                        onClick = { onSelectEpisode(idx) },
                    )
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PlayerBottomEpisodeCard(
    episode: EpisodeSource,
    episodeTag: EpisodeTag,
    isCurrent: Boolean,
    progress: EpisodeProgressEntity?,
    onMoveUp: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(130),
        label = "bottomEpCardScale",
    )
    val badgeLabel = EpisodeMetadataEnricher.formatBadgeLabel(episodeTag)
    val badgeColor = if (episodeTag.isFiller) AniColors.AccentGold else AniColors.AccentCyan
    val hasProgress = progress != null && (progress.isWatched || progress.progressFraction > 0.01f)
    val progressFraction = when {
        progress == null -> 0f
        progress.isWatched -> 1f
        else -> progress.progressFraction.coerceIn(0.04f, 1f)
    }

    val idleBg = if (isCurrent) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.35f)
        isCurrent -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    Column(
        modifier = modifier
            .size(width = 216.dp, height = 98.dp)
            .focusProperties {
                up = FocusRequester.Cancel
                down = FocusRequester.Cancel
            }
            .onPreviewKeyEvent { event ->
                if (
                    event.type == KeyEventType.KeyDown &&
                    (event.key == Key.DirectionUp || event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_UP) &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    onMoveUp()
                    true
                } else {
                    false
                }
            }
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(14.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(14.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Серия ${episode.numberLabel}",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isCurrent || focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isCurrent || badgeLabel != null) {
                    Spacer(Modifier.width(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (isCurrent) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (focused) Color(0x38FFFFFF) else AniColors.AccentCoralSoft)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    tint = if (focused) Color.White else AniColors.FocusCoralEnd,
                                    modifier = Modifier.size(11.dp),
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
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = badgeLabel,
                                    fontSize = 9.5.sp,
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
                    color = if (focused) Color.White.copy(alpha = 0.90f) else AniColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (progress?.isWatched == true) {
                Text(
                    text = "Просмотрено",
                    fontSize = 11.sp,
                    color = if (focused) Color.White.copy(alpha = 0.85f) else AniColors.AccentEmerald,
                    maxLines = 1,
                )
            }
        }

        if (hasProgress) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (focused) Color.White.copy(alpha = 0.30f) else Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(
                            when {
                                focused -> Color.White
                                progress?.isWatched == true -> AniColors.AccentEmerald
                                else -> AniColors.AccentCoral
                            },
                        ),
                )
            }
        }
    }
}

@Composable
internal fun PlayerOsdOverlay(
    visible: Boolean,
    useWebViewFallback: Boolean,
    animeTitle: String,
    activeEpisodeNumber: String?,
    activeGroupLabel: String?,
    currentQualityBadge: String,
    playbackSpeed: Float,
    currentAudioBoost: AudioBoostPreset,
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
    isPlaying: Boolean,
    canSkipPrevious: Boolean,
    hasNextEpisode: Boolean,
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    scrubPositionMs: Long?,
    isTimelineFocused: Boolean,
    canFocusTimeline: Boolean,
    previewFrame: TimelinePreviewFrame?,
    expectedFrameIndex: Int?,
    isLoadingPreview: Boolean,
    hasPreviewTiles: Boolean,
    focusedControlLabel: String?,
    topBarBackFocus: FocusRequester,
    timelineFocus: FocusRequester,
    playPauseFocus: FocusRequester,
    episodesButtonFocus: FocusRequester,
    settingsButtonFocus: FocusRequester,
    onFocusedControlLabelChange: (String?) -> Unit,
    onTimelineFocusChanged: (Boolean) -> Unit,
    onScrubStep: (Int) -> Unit,
    onConfirmScrub: () -> Unit,
    onCancelScrub: () -> Unit,
    onTimelineMoveUp: () -> Unit,
    onSkipPrevious: () -> Unit,
    onRewind: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onFastForward: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenSettings: () -> Unit,
    onCloseWebView: () -> Unit,
    episodesCount: Int = 0,
    canOpenBottomCarousel: Boolean = false,
    onOpenBottomCarousel: () -> Unit = {},
    upFallbackFocus: FocusRequester? = null,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xD9090B12),
                            0.18f to Color(0x70090B12),
                            0.32f to Color.Transparent,
                            0.58f to Color.Transparent,
                            0.74f to Color(0x8C090B12),
                            1.0f to Color(0xF2090B12),
                        ),
                    ),
                ),
        ) {
            if (!useWebViewFallback) {
                PlayerNativeTopBar(
                    animeTitle = animeTitle,
                    activeEpisodeNumber = activeEpisodeNumber,
                    activeGroupLabel = activeGroupLabel,
                    currentQualityBadge = currentQualityBadge,
                    playbackSpeed = playbackSpeed,
                    currentAudioBoost = currentAudioBoost,
                    sleepTimerMode = sleepTimerMode,
                    sleepRemainingSecProvider = sleepRemainingSecProvider,
                    sleepRemainingEpisodes = sleepRemainingEpisodes,
                    modifier = Modifier.align(Alignment.TopStart),
                )

                PlayerBottomOsdControls(
                    positionMsProvider = positionMsProvider,
                    durationMsProvider = durationMsProvider,
                    scrubPositionMs = scrubPositionMs,
                    isTimelineFocused = isTimelineFocused,
                    canFocusTimeline = canFocusTimeline,
                    previewFrame = previewFrame,
                    expectedFrameIndex = expectedFrameIndex,
                    isLoadingPreview = isLoadingPreview,
                    hasPreviewTiles = hasPreviewTiles,
                    focusedControlLabel = focusedControlLabel,
                    isPlaying = isPlaying,
                    canSkipPrevious = canSkipPrevious,
                    hasNextEpisode = hasNextEpisode,
                    timelineFocus = timelineFocus,
                    playPauseFocus = playPauseFocus,
                    episodesButtonFocus = episodesButtonFocus,
                    settingsButtonFocus = settingsButtonFocus,
                    onFocusedControlLabelChange = onFocusedControlLabelChange,
                    onTimelineFocusChanged = onTimelineFocusChanged,
                    onScrubStep = onScrubStep,
                    onConfirmScrub = onConfirmScrub,
                    onCancelScrub = onCancelScrub,
                    onTimelineMoveUp = onTimelineMoveUp,
                    onSkipPrevious = onSkipPrevious,
                    onRewind = onRewind,
                    onTogglePlayPause = onTogglePlayPause,
                    onFastForward = onFastForward,
                    onSkipNext = onSkipNext,
                    onOpenEpisodes = onOpenEpisodes,
                    onOpenSettings = onOpenSettings,
                    episodesCount = episodesCount,
                    canOpenBottomCarousel = canOpenBottomCarousel,
                    onOpenBottomCarousel = onOpenBottomCarousel,
                    upFallbackFocus = upFallbackFocus,
                    modifier = Modifier.align(Alignment.BottomStart),
                )
            } else {
                PlayerWebViewTopBar(
                    animeTitle = animeTitle,
                    activeEpisodeNumber = activeEpisodeNumber,
                    activeGroupLabel = activeGroupLabel,
                    topBarBackFocus = topBarBackFocus,
                    onBack = onCloseWebView,
                    onOpenEpisodes = onOpenEpisodes,
                    onOpenSettings = onOpenSettings,
                    modifier = Modifier.align(Alignment.TopStart),
                )
            }
        }
    }
}

@Composable
private fun PlayerNativeTopBar(
    animeTitle: String,
    activeEpisodeNumber: String?,
    activeGroupLabel: String?,
    currentQualityBadge: String,
    playbackSpeed: Float,
    currentAudioBoost: AudioBoostPreset,
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = animeTitle,
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = buildList {
                activeEpisodeNumber?.let { add("Серия $it") }
                activeGroupLabel?.takeIf { it.isNotBlank() }?.let { add(it) }
                add(currentQualityBadge)
            }.joinToString(" • ")
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xFFCBD5E1),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        PlayerTopStatusPills(
            playbackSpeed = playbackSpeed,
            currentAudioBoost = currentAudioBoost,
            sleepTimerMode = sleepTimerMode,
            sleepRemainingSecProvider = sleepRemainingSecProvider,
            sleepRemainingEpisodes = sleepRemainingEpisodes,
        )
    }
}

@Composable
private fun PlayerTopStatusPills(
    playbackSpeed: Float,
    currentAudioBoost: AudioBoostPreset,
    sleepTimerMode: SleepTimerMode,
    sleepRemainingSecProvider: () -> Int,
    sleepRemainingEpisodes: Int,
) {
    val sleepRemainingSec = if (sleepTimerMode.durationMinutes != null) sleepRemainingSecProvider() else 0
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

@Composable
private fun PlayerWebViewTopBar(
    animeTitle: String,
    activeEpisodeNumber: String?,
    activeGroupLabel: String?,
    topBarBackFocus: FocusRequester,
    onBack: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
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
                onClick = onBack,
            )
            Spacer(Modifier.width(16.dp))
            Column {
                Text(
                    text = animeTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = buildList {
                    activeEpisodeNumber?.let { add("Серия $it") }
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
                onClick = onOpenEpisodes,
            )
            TvActionButton(
                text = "Настройки",
                icon = Icons.Rounded.Tune,
                onClick = onOpenSettings,
            )
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PlayerBottomOsdControls(
    positionMsProvider: () -> Long,
    durationMsProvider: () -> Long,
    scrubPositionMs: Long?,
    isTimelineFocused: Boolean,
    canFocusTimeline: Boolean,
    previewFrame: TimelinePreviewFrame?,
    expectedFrameIndex: Int?,
    isLoadingPreview: Boolean,
    hasPreviewTiles: Boolean,
    focusedControlLabel: String?,
    isPlaying: Boolean,
    canSkipPrevious: Boolean,
    hasNextEpisode: Boolean,
    timelineFocus: FocusRequester,
    playPauseFocus: FocusRequester,
    episodesButtonFocus: FocusRequester,
    settingsButtonFocus: FocusRequester,
    onFocusedControlLabelChange: (String?) -> Unit,
    onTimelineFocusChanged: (Boolean) -> Unit,
    onScrubStep: (Int) -> Unit,
    onConfirmScrub: () -> Unit,
    onCancelScrub: () -> Unit,
    onTimelineMoveUp: () -> Unit,
    onSkipPrevious: () -> Unit,
    onRewind: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onFastForward: () -> Unit,
    onSkipNext: () -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenSettings: () -> Unit,
    episodesCount: Int = 0,
    canOpenBottomCarousel: Boolean = false,
    onOpenBottomCarousel: () -> Unit = {},
    upFallbackFocus: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val positionMs = positionMsProvider()
    val durationMs = durationMsProvider()
    val timelineFocusable = canFocusTimeline && durationMs > 0L

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = 32.dp,
                end = 32.dp,
                top = 24.dp,
                bottom = if (canOpenBottomCarousel) 12.dp else 24.dp,
            ),
    ) {
        // Fixed-height action caption slot above the timeline to prevent vertical layout shift
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .padding(start = 6.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (!isTimelineFocused && !focusedControlLabel.isNullOrBlank()) {
                Text(
                    text = focusedControlLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFE2E8F0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("player_focused_control_caption"),
                )
            }
        }

        PlayerTimelineScrubBar(
            positionMs = positionMs,
            durationMs = durationMs,
            scrubPositionMs = scrubPositionMs,
            isFocused = isTimelineFocused,
            canFocus = timelineFocusable,
            previewFrame = previewFrame,
            expectedFrameIndex = expectedFrameIndex,
            isLoadingPreview = isLoadingPreview,
            hasPreviewTiles = hasPreviewTiles,
            focusRequester = timelineFocus,
            downFocusRequester = playPauseFocus,
            onFocusChanged = onTimelineFocusChanged,
            onScrubStep = onScrubStep,
            onConfirmScrub = onConfirmScrub,
            onCancelScrub = onCancelScrub,
            onMoveUp = onTimelineMoveUp,
        )

        Spacer(Modifier.height(14.dp))

        val upTarget = if (timelineFocusable) timelineFocus else (upFallbackFocus ?: FocusRequester.Cancel)
        val transportDownModifier = if (canOpenBottomCarousel) {
            Modifier
                .focusProperties {
                    up = upTarget
                    down = FocusRequester.Cancel
                }
                .onPreviewKeyEvent { event ->
                    if (
                        event.type == KeyEventType.KeyDown &&
                        (event.key == Key.DirectionDown || event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN) &&
                        event.nativeKeyEvent.repeatCount == 0
                    ) {
                        onOpenBottomCarousel()
                        true
                    } else {
                        false
                    }
                }
        } else {
            Modifier.focusProperties { up = upTarget }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusProperties { up = upTarget },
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
                    enabled = canSkipPrevious,
                    modifier = transportDownModifier,
                    onFocused = { onFocusedControlLabelChange("Предыдущая серия") },
                    onClick = onSkipPrevious,
                )
                PlayerIconButton(
                    icon = Icons.Rounded.FastRewind,
                    contentDescription = "Назад −10 сек",
                    modifier = transportDownModifier,
                    onFocused = { onFocusedControlLabelChange("Назад −10 сек") },
                    onClick = onRewind,
                )
                val playPauseLabel = if (isPlaying) "Пауза" else "Воспроизвести"
                PlayerIconButton(
                    icon = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = playPauseLabel,
                    primary = true,
                    modifier = Modifier
                        .testTag("player_play_pause_button")
                        .focusRequester(playPauseFocus)
                        .then(transportDownModifier),
                    onFocused = { onFocusedControlLabelChange(playPauseLabel) },
                    onClick = onTogglePlayPause,
                )
                PlayerIconButton(
                    icon = Icons.Rounded.FastForward,
                    contentDescription = "Вперёд +10 сек",
                    modifier = transportDownModifier,
                    onFocused = { onFocusedControlLabelChange("Вперёд +10 сек") },
                    onClick = onFastForward,
                )
                PlayerIconButton(
                    icon = Icons.Rounded.SkipNext,
                    contentDescription = "Следующая серия",
                    enabled = hasNextEpisode,
                    modifier = transportDownModifier,
                    onFocused = { onFocusedControlLabelChange("Следующая серия") },
                    onClick = onSkipNext,
                )
            }

            PlayerIconButton(
                icon = Icons.Rounded.Tune,
                contentDescription = "Настройки",
                modifier = Modifier
                    .testTag("player_settings_button")
                    .focusRequester(settingsButtonFocus)
                    .then(transportDownModifier),
                onFocused = { onFocusedControlLabelChange("Настройки плеера") },
                onClick = onOpenSettings,
            )
        }

        if (canOpenBottomCarousel) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (episodesCount > 0) "▼ Серии ($episodesCount)" else "▼ Серии",
                style = MaterialTheme.typography.labelSmall,
                color = AniColors.TextSecondary.copy(alpha = 0.72f),
                modifier = Modifier
                    .padding(start = 6.dp)
                    .testTag("player_bottom_carousel_hint"),
            )
        }
    }
}

private val SkipOpeningPillShape = RoundedCornerShape(999.dp)
private val SkipOpeningFloatingGlassBg = Color(0xCC121624)
private val SkipOpeningProgressFillColor = Color.White.copy(alpha = 0.24f)
private val SkipOpeningProgressEdgeColor = Color.White.copy(alpha = 0.36f)

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerFloatingSkipOpeningPill(
    visible: Boolean,
    showControls: Boolean,
    autoHideProgressProvider: () -> Float,
    showAutoHideProgress: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(300)),
        modifier = modifier.padding(end = 36.dp, bottom = if (showControls) 168.dp else 44.dp),
    ) {
        val interactionSource = remember { MutableInteractionSource() }
        val focused by interactionSource.collectIsFocusedAsState()
        val scaleState = animateFloatAsState(
            targetValue = if (focused) 1.055f else 1f,
            animationSpec = tween(130),
            label = "skipOpeningBtnScale",
        )
        val idleBg = if (showControls) AniColors.GlassSurfacePrimary else SkipOpeningFloatingGlassBg
        val borderColor = when {
            focused -> Color.White.copy(alpha = 0.28f)
            showControls -> AniColors.GlassBorder
            else -> Color.White.copy(alpha = 0.30f)
        }

        Box(
            modifier = Modifier
                .testTag("player_skip_opening_button")
                .focusRequester(focusRequester)
                .focusProperties {
                    canFocus = showControls
                    up = FocusRequester.Cancel
                    left = FocusRequester.Cancel
                    right = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                }
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .onPreviewKeyEvent { event ->
                    if (
                        event.type == KeyEventType.KeyDown &&
                        event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                        event.nativeKeyEvent.repeatCount == 0
                    ) {
                        onMoveDown()
                        true
                    } else {
                        false
                    }
                }
                .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
                .graphicsLayer {
                    val s = scaleState.value
                    scaleX = s
                    scaleY = s
                }
                .clip(SkipOpeningPillShape)
                .drawBehind {
                    if (focused) {
                        drawRect(brush = AniColors.FocusCoralBrush)
                    } else {
                        drawRect(color = idleBg)
                        if (showAutoHideProgress) {
                            val progress = autoHideProgressProvider().coerceIn(0f, 1f)
                            if (progress > 0f) {
                                val fillWidth = size.width * progress
                                drawRect(
                                    color = SkipOpeningProgressFillColor,
                                    topLeft = Offset.Zero,
                                    size = Size(width = fillWidth, height = size.height),
                                )
                                if (progress in 0.01f..0.99f) {
                                    val edgeWidth = 1.5.dp.toPx()
                                    drawRect(
                                        color = SkipOpeningProgressEdgeColor,
                                        topLeft = Offset(
                                            x = (fillWidth - edgeWidth).coerceAtLeast(0f),
                                            y = 0f,
                                        ),
                                        size = Size(width = edgeWidth, height = size.height),
                                    )
                                }
                            }
                        }
                    }
                }
                .border(1.5.dp, borderColor, SkipOpeningPillShape)
                .padding(horizontal = 18.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (showControls) "Пропустить опенинг →" else "OK • Пропустить опенинг →",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerFloatingManualNextPill(
    visible: Boolean,
    showControls: Boolean,
    nextEpisode: EpisodeSource?,
    animeTitle: String,
    otherTitles: List<String>,
    skipFillers: Boolean,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onMoveDown: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.padding(end = 36.dp, bottom = if (showControls) 168.dp else 44.dp),
    ) {
        val baseLabel = buildManualNextEpisodeButtonLabel(
            nextEpisode = nextEpisode,
            animeTitle = animeTitle,
            otherTitles = otherTitles,
            skipFillers = skipFillers,
        )
        TvActionButton(
            text = if (showControls) baseLabel else "OK • $baseLabel",
            primary = true,
            modifier = Modifier
                .testTag("player_manual_next_episode_button")
                .focusRequester(focusRequester)
                .focusProperties {
                    up = FocusRequester.Cancel
                    left = FocusRequester.Cancel
                    right = FocusRequester.Cancel
                    down = FocusRequester.Cancel
                }
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .onPreviewKeyEvent { event ->
                    if (
                        event.type == KeyEventType.KeyDown &&
                        event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DPAD_DOWN &&
                        event.nativeKeyEvent.repeatCount == 0
                    ) {
                        onMoveDown()
                        true
                    } else {
                        false
                    }
                },
            onClick = onClick,
        )
    }
}

@Composable
internal fun PlayerErrorOverlay(
    errorMessage: String,
    hasAlternativeGroups: Boolean,
    hasWebViewFallback: Boolean,
    primaryFocusRequester: FocusRequester,
    onSwitchDubbing: () -> Unit,
    onOpenWebView: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 32.dp)
            .widthIn(max = 680.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(AniColors.BgSurface)
            .border(1.dp, AniColors.AccentCoral, RoundedCornerShape(18.dp))
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Не удалось воспроизвести",
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyLarge,
            color = AniColors.TextSecondary,
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(20.dp))
        if (hasAlternativeGroups && hasWebViewFallback) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Другая озвучка / плеер",
                        icon = Icons.Rounded.RecordVoiceOver,
                        primary = true,
                        modifier = Modifier.focusRequester(primaryFocusRequester),
                        onClick = onSwitchDubbing,
                    )
                    TvActionButton(
                        text = "WebView плеер",
                        icon = Icons.Rounded.OpenInBrowser,
                        onClick = onOpenWebView,
                    )
                }
                TvActionButton(
                    text = "Назад",
                    onClick = onBack,
                )
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hasAlternativeGroups) {
                    TvActionButton(
                        text = "Другая озвучка / плеер",
                        icon = Icons.Rounded.RecordVoiceOver,
                        primary = true,
                        modifier = Modifier.focusRequester(primaryFocusRequester),
                        onClick = onSwitchDubbing,
                    )
                }
                if (hasWebViewFallback) {
                    TvActionButton(
                        text = "WebView плеер",
                        icon = Icons.Rounded.OpenInBrowser,
                        primary = !hasAlternativeGroups,
                        modifier = if (!hasAlternativeGroups) Modifier.focusRequester(primaryFocusRequester) else Modifier,
                        onClick = onOpenWebView,
                    )
                }
                TvActionButton(
                    text = "Назад",
                    modifier = if (!hasAlternativeGroups && !hasWebViewFallback) Modifier.focusRequester(primaryFocusRequester) else Modifier,
                    onClick = onBack,
                )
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
    autoFocusOnAppear: Boolean = true,
    onMoveDown: (() -> Unit)? = null,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
) {
    val cancelFocusRequester = remember { FocusRequester() }
    LaunchedEffect(autoFocusOnAppear) {
        if (!autoFocusOnAppear) return@LaunchedEffect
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
            .widthIn(max = 440.dp)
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (isSleepStopNext) {
                    "Остановка после текущей серии"
                } else {
                    "Серия ${nextEpisode?.numberLabel.orEmpty()}$warningSuffix"
                },
                style = MaterialTheme.typography.headlineSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
    onMoveUp: (() -> Unit)? = null,
) {
    val activePosMs = (if (isFocused && scrubPositionMs != null) scrubPositionMs else positionMs)
        .coerceIn(0L, durationMs.coerceAtLeast(0L))
    val activeFraction = if (durationMs > 0L) (activePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val playbackFraction = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    val effectiveCanFocus = canFocus && durationMs > 0L

    val density = LocalDensity.current
    var containerLeftPx by remember { mutableFloatStateOf(0f) }
    var trackLeftPx by remember { mutableFloatStateOf(0f) }
    var trackWidthPx by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                containerLeftPx = coords.positionInRoot().x
            },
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
            val matchingImageBitmap = remember(matchingBitmap) {
                matchingBitmap?.asImageBitmap()
            }
            // Keep preview box geometry stable when sprite tiles exist (calm placeholder on fetch failure)
            val showImageBox = hasPreviewTiles
            val cardWidth = if (showImageBox) 196.dp else 172.dp

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val targetCenterX = if (trackWidthPx > 0) {
                    val trackStartOffsetPx = (trackLeftPx - containerLeftPx).coerceAtLeast(0f)
                    with(density) { (trackStartOffsetPx + trackWidthPx * activeFraction).toDp() }
                } else {
                    val fallbackTrackWidth = (maxWidth - 116.dp).coerceAtLeast(cardWidth)
                    58.dp + fallbackTrackWidth * activeFraction
                }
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
                                when {
                                    matchingImageBitmap != null -> {
                                        Image(
                                            bitmap = matchingImageBitmap,
                                            contentDescription = "Превью кадра ${formatTimeMs(activePosMs)}",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    isLoadingPreview -> {
                                        CircularProgressIndicator(
                                            color = AniColors.AccentCoral,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                    else -> {
                                        Text(
                                            text = "Нет превью",
                                            fontSize = 11.sp,
                                            color = AniColors.TextMuted,
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatTimeMs(activePosMs),
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFeatureSettings = "tnum",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = Color.White,
                            )
                            if (deltaText != null) {
                                Text(
                                    text = deltaText,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFeatureSettings = "tnum",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = AniColors.AccentCyan,
                                )
                            }
                        }
                        Text(
                            text = "◀ ▶ выбор • OK переход",
                            fontSize = 10.sp,
                            color = AniColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                    this.canFocus = effectiveCanFocus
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
                                if (onMoveUp != null) {
                                    onMoveUp()
                                } else {
                                    onHideControls()
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                .then(
                    if (isFocused && durationMs <= 0L) {
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.5.dp, AniColors.FocusCoralStart, RoundedCornerShape(10.dp))
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatTimeMs(activePosMs),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (isFocused) AniColors.FocusCoralEnd else Color(0xFFE2E8F0),
            )
            Spacer(Modifier.width(14.dp))
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .height(22.dp)
                    .onGloballyPositioned { coords ->
                        trackLeftPx = coords.positionInRoot().x
                        trackWidthPx = coords.size.width
                    },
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
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = Color(0xFFCBD5E1),
            )
        }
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

    LaunchedEffect(focused, contentDescription) {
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
    // signature coral gradient circle + smooth scale only when focused.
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
internal fun EmbeddedWebViewPlayer(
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
