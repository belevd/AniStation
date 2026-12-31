package com.anistation.tv.ui.components

import android.view.KeyEvent as AndroidKeyEvent
import android.view.ViewConfiguration
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Precision
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

fun providerBadgeColor(providerId: String): Color = when (providerId) {
    "unified" -> AniColors.AccentCoral
    "yummy" -> AniColors.AccentCoral
    "anilibria" -> AniColors.AccentEmerald
    "shikimori" -> Color(0xFF8B5CF6)
    else -> AniColors.AccentCyan
}

fun providerShortName(providerId: String): String = when (providerId) {
    "yummy" -> "YUMMY"
    "anilibria" -> "LIBRIA"
    "shikimori" -> "SHIKI"
    else -> providerId.uppercase()
}

fun formatTimeMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private val ButtonShape = RoundedCornerShape(999.dp)
private val ChipShape = RoundedCornerShape(999.dp)
private val PosterShape = RoundedCornerShape(14.dp)
private val BadgeShape = RoundedCornerShape(6.dp)
private val CwCardShape = RoundedCornerShape(16.dp)
private val ProgressPillShape = RoundedCornerShape(999.dp)
private val QuickActionsDialogShape = RoundedCornerShape(22.dp)
private val QuickActionsThumbShape = RoundedCornerShape(10.dp)

private val CoverFallbackGradient = Brush.linearGradient(
    colors = listOf(AniColors.BgCard, AniColors.BgSurface),
)
private val PosterMetaRevealGradient = Brush.verticalGradient(
    colors = listOf(Color.Transparent, Color(0xD9090B12)),
)
private val CwOverlayGradient = Brush.verticalGradient(
    colors = listOf(Color(0x55090B12), Color(0xDD090B12)),
)
private val RankedNumeralIdleBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.28f),
        Color.White.copy(alpha = 0.06f),
    ),
)
private val RankedNumeralFocusedBrush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = 0.96f),
        AniColors.FocusCoralStart.copy(alpha = 0.72f),
    ),
)

/**
 * TV-friendly edge-buffered BringIntoViewSpec: keeps the row/column completely stationary
 * while focus moves between already-visible items (no 30%-pivot jumping on D-pad left/right),
 * and smoothly scrolls only when the focused item nears the leading or trailing margin.
 */
@OptIn(ExperimentalFoundationApi::class)
class TvEdgeBringIntoViewSpec(
    private val leadingMarginPx: Float,
    private val trailingMarginPx: Float,
) : BringIntoViewSpec {
    override fun calculateScrollDistance(
        offset: Float,
        size: Float,
        containerSize: Float,
    ): Float {
        if (containerSize <= 0f) return offset
        if (size >= containerSize) {
            return if (offset <= 0f && offset + size >= containerSize) 0f else offset
        }
        val trailingEdge = offset + size
        val maxMargin = ((containerSize - size) / 2f).coerceAtLeast(0f)
        val safeStart = leadingMarginPx.coerceAtMost(maxMargin)
        val safeEnd = (containerSize - trailingMarginPx.coerceAtMost(maxMargin)).coerceAtLeast(safeStart + size)
        return when {
            offset < safeStart -> offset - safeStart
            trailingEdge > safeEnd -> trailingEdge - safeEnd
            else -> 0f
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun rememberTvEdgeBringIntoViewSpec(
    leadingMargin: Dp = 32.dp,
    trailingMargin: Dp = 48.dp,
): BringIntoViewSpec {
    val density = LocalDensity.current
    val leadPx = with(density) { leadingMargin.toPx() }
    val trailPx = with(density) { trailingMargin.toPx() }
    return remember(leadPx, trailPx) {
        TvEdgeBringIntoViewSpec(leadingMarginPx = leadPx, trailingMarginPx = trailPx)
    }
}

fun calculateGridColumns(maxWidth: Dp, minCardWidth: Dp, spacing: Dp): Int =
    ((maxWidth + spacing) / (minCardWidth + spacing)).toInt().coerceAtLeast(1)

@Composable
fun AnimeCoverImage(
    url: String,
    title: String,
    providerId: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetWidth: Dp = 180.dp,
    targetHeight: Dp = 260.dp,
    showFallbackTitle: Boolean = true,
) {
    val accent = providerBadgeColor(providerId)
    val placeholderGradient = remember(accent) {
        Brush.verticalGradient(
            colors = listOf(
                accent.copy(alpha = 0.28f),
                AniColors.BgCard,
                AniColors.BgSurface,
            ),
        )
    }
    val context = LocalContext.current
    val density = LocalDensity.current
    val widthPx = remember(density, targetWidth) { with(density) { targetWidth.roundToPx() }.coerceAtLeast(64) }
    val heightPx = remember(density, targetHeight) { with(density) { targetHeight.roundToPx() }.coerceAtLeast(64) }
    val imageRequest = remember(context, url, widthPx, heightPx) {
        if (url.isBlank()) null
        else ImageRequest.Builder(context)
            .data(url)
            .size(widthPx, heightPx)
            .precision(Precision.INEXACT)
            .build()
    }

    // Track only error state so Empty -> Loading -> Success transitions never trigger extra recompositions during TV scrolling.
    var isError by remember(url) { mutableStateOf(false) }
    val showPlaceholder = url.isBlank() || isError

    Box(
        modifier = modifier.background(CoverFallbackGradient),
        contentAlignment = Alignment.Center,
    ) {
        if (imageRequest != null) {
            AsyncImage(
                model = imageRequest,
                contentDescription = title,
                contentScale = contentScale,
                onState = { state ->
                    val failed = state is AsyncImagePainter.State.Error
                    if (isError != failed) isError = failed
                },
                modifier = Modifier.fillMaxSize(),
            )
        }

        if (showPlaceholder) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(placeholderGradient),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Movie,
                        contentDescription = null,
                        tint = accent.copy(alpha = 0.78f),
                        modifier = Modifier.size(30.dp),
                    )
                    if (showFallbackTitle && title.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelLarge,
                            color = AniColors.TextPrimary.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun TvActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = false,
    selected: Boolean = false,
    muted: Boolean = false,
    onFocused: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.055f else 1f,
        animationSpec = tween(130),
        label = "btnScale",
    )

    val latestOnFocused by rememberUpdatedState(onFocused)
    val wasFocusedRef = remember { BooleanArray(1) }

    val idleBg = when {
        muted -> AniColors.GlassSurfaceMuted
        primary -> AniColors.GlassSurfacePrimary
        selected -> AniColors.GlassSurfaceSelected
        else -> AniColors.GlassSurface
    }
    val contentColor = when {
        focused -> Color.White
        muted -> AniColors.TextMuted
        primary || selected -> Color.White
        else -> Color(0xFFD8E0EE)
    }
    val iconColor = when {
        focused -> Color.White
        muted -> AniColors.TextMuted
        primary -> AniColors.FocusCoralEnd
        selected -> AniColors.FocusCoralEnd
        else -> Color(0xFFCBD5E1)
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        muted -> AniColors.GlassBorder.copy(alpha = 0.5f)
        else -> AniColors.GlassBorder
    }

    // Single focus target (.clickable only) placed before graphicsLayer so BringIntoView bounds stay invariant.
    // Observe focus synchronously via onFocusChanged so parent action captions update in the same frame without flickering.
    Box(
        modifier = modifier
            .then(
                if (onFocused != null) {
                    Modifier.onFocusChanged { state ->
                        val isNowFocused = state.isFocused
                        if (isNowFocused && !wasFocusedRef[0]) {
                            latestOnFocused?.invoke()
                        }
                        wasFocusedRef[0] = isNowFocused
                    }
                } else {
                    Modifier
                },
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(ButtonShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, ButtonShape)
                } else {
                    Modifier.background(idleBg, ButtonShape)
                },
            )
            .border(1.5.dp, borderColor, ButtonShape)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused || primary) FontWeight.Bold else FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (selected && !text.startsWith("✓")) {
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = if (focused) Color.White else AniColors.AccentEmerald,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
fun TvIconActionButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    muted: Boolean = false,
    size: Dp = 46.dp,
    iconSize: Dp = 20.dp,
    onFocused: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.12f else 1f,
        animationSpec = tween(130),
        label = "iconBtnScale",
    )

    val latestOnFocused by rememberUpdatedState(onFocused)
    val wasFocusedRef = remember { BooleanArray(1) }

    val idleBg = when {
        muted -> AniColors.GlassSurfaceMuted
        selected -> AniColors.GlassSurfaceSelected
        else -> AniColors.GlassSurface
    }
    val iconColor = when {
        focused -> Color.White
        muted -> AniColors.TextMuted
        selected -> AniColors.FocusCoralEnd
        else -> Color(0xFFD8E0EE)
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    Box(
        modifier = modifier
            .size(size)
            .then(
                if (onFocused != null) {
                    Modifier.onFocusChanged { state ->
                        val isNowFocused = state.isFocused
                        if (isNowFocused && !wasFocusedRef[0]) {
                            latestOnFocused?.invoke()
                        }
                        wasFocusedRef[0] = isNowFocused
                    }
                } else {
                    Modifier
                },
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, CircleShape)
                } else {
                    Modifier.background(idleBg, CircleShape)
                },
            )
            .border(1.5.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconColor,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun TvChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = AniColors.AccentCoral,
    leadingDotColor: Color? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.055f else 1f,
        animationSpec = tween(120),
        label = "chipScale",
    )

    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val textColor = when {
        focused -> Color.White
        selected -> Color.White
        else -> Color(0xFFD8E0EE)
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    Box(
        modifier = modifier
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(ChipShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, ChipShape)
                } else {
                    Modifier.background(idleBg, ChipShape)
                },
            )
            .border(1.5.dp, borderColor, ChipShape)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (leadingDotColor != null) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (focused) Color.White else leadingDotColor),
                )
            } else if (selected && !text.startsWith("✓")) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (focused) Color.White else accentColor),
                )
            }
            Text(
                text = text,
                color = textColor,
                fontSize = 13.sp,
                fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (leadingDotColor != null && selected && !text.startsWith("✓")) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = if (focused) Color.White else accentColor,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
fun AnimePosterCard(
    item: AnimeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 156.dp,
    newEpisodesCount: Int = 0,
    showProviderBadge: Boolean = false,
    reasonCaption: String? = null,
    reserveReasonCaptionSpace: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onFocused: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.045f else 1f, tween(110), label = "posterScale")
    val metaAlphaState = animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "posterMetaAlpha")
    val latestOnFocused by rememberUpdatedState(onFocused)
    val ratingText = remember(item.rating) {
        item.rating?.takeIf { it > 0.0 }?.let { String.format(Locale.US, "%.1f", it) }
    }
    val bottomMeta = remember(item.year, item.status, item.episodesAired, item.episodesTotal) {
        val normalizedStatus = item.status
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.ROOT) else ch.toString()
            }
        val episodesText = when {
            item.episodesAired != null && item.episodesTotal != null && item.episodesTotal > 0 ->
                "${item.episodesAired}/${item.episodesTotal} сер."
            item.episodesTotal != null && item.episodesTotal > 0 ->
                "${item.episodesTotal} сер."
            item.episodesAired != null && item.episodesAired > 0 ->
                "${item.episodesAired} сер."
            else -> null
        }
        listOfNotNull(
            item.year?.toString(),
            normalizedStatus,
            episodesText,
        ).joinToString(" • ")
    }

    if (onFocused != null) {
        LaunchedEffect(focused) {
            if (focused) {
                delay(320)
                latestOnFocused?.invoke()
            }
        }
    }

    // Focusable / clickable stays BEFORE graphicsLayer so the BringIntoView focus bounds
    // remain 100% invariant while the card visually scales (prevents horizontal card bounce).
    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(
                if (onLongClick != null) {
                    Modifier.tvLongClickable(
                        interactionSource = interactionSource,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
                },
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
                .clip(PosterShape)
                .background(AniColors.BgCard)
                .then(
                    if (focused) {
                        Modifier.border(
                            width = 2.5.dp,
                            brush = AniColors.FocusCoralBrush,
                            shape = PosterShape,
                        )
                    } else {
                        Modifier.border(
                            width = 2.5.dp,
                            color = AniColors.BorderSubtle,
                            shape = PosterShape,
                        )
                    },
                ),
        ) {
            AnimeCoverImage(
                url = item.posterUrl,
                title = item.title,
                providerId = item.providerId,
                contentScale = ContentScale.Crop,
                targetWidth = cardWidth ?: 180.dp,
                targetHeight = (cardWidth ?: 180.dp) / 0.70f,
                modifier = Modifier.fillMaxSize(),
            )

            // Compact rating pill top-left (always visible for clean cinema artwork)
            if (ratingText != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(BadgeShape)
                        .background(Color(0xCC090B12))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Star,
                        contentDescription = null,
                        tint = AniColors.AccentGold,
                        modifier = Modifier.size(11.dp),
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        text = ratingText,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }

            // Source badge top-right (hidden in unified catalog mode for clean cinema look)
            if (showProviderBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .clip(BadgeShape)
                        .background(providerBadgeColor(item.providerId).copy(alpha = 0.9f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = providerShortName(item.providerId),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White,
                    )
                }
            }

            // Secondary bottom metadata strip + subtle dark gradient boost revealed smoothly on focus
            if (bottomMeta.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .graphicsLayer { alpha = metaAlphaState.value }
                        .background(PosterMetaRevealGradient)
                        .padding(
                            start = 8.dp,
                            end = if (newEpisodesCount > 0) 76.dp else 8.dp,
                            top = 26.dp,
                            bottom = 7.dp,
                        ),
                ) {
                    Text(
                        text = bottomMeta,
                        fontSize = 10.5.sp,
                        color = Color(0xFFE2E8F0),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // New episodes emerald badge bottom-right (always visible when > 0)
            if (newEpisodesCount > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .clip(BadgeShape)
                        .background(AniColors.AccentEmerald)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = "+$newEpisodesCount нов.",
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AniColors.BgObsidian,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelLarge,
            color = if (focused) Color.White else AniColors.TextPrimary,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 17.sp,
        )
        if (reserveReasonCaptionSpace || !reasonCaption.isNullOrBlank()) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = reasonCaption.orEmpty(),
                fontSize = 11.sp,
                color = if (focused) AniColors.FocusCoralEnd else AniColors.TextMuted,
                minLines = 1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 14.sp,
            )
        }
    }
}

private val DefaultLongPressTimeoutMs: Long by lazy(LazyThreadSafetyMode.NONE) {
    runCatching { ViewConfiguration.getLongPressTimeout().toLong().coerceAtLeast(100L) }
        .getOrDefault(400L)
}

internal fun isTvMenuKeyCode(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_MENU ||
        keyCode == AndroidKeyEvent.KEYCODE_TV_CONTENTS_MENU ||
        keyCode == AndroidKeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU

private fun isTvSelectKeyCode(keyCode: Int): Boolean =
    keyCode == AndroidKeyEvent.KEYCODE_DPAD_CENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_ENTER ||
        keyCode == AndroidKeyEvent.KEYCODE_NUMPAD_ENTER

private class TvLongPressKeyNode(
    var onClick: () -> Unit,
    var onLongClick: () -> Unit,
) : Modifier.Node(), KeyInputModifierNode, FocusEventModifierNode {

    private var longPressJob: Job? = null
    private var activeSelectKeyCode: Int? = null
    private var suppressNextKeyUpForKeyCode: Int? = null

    private fun cancelPendingLongPress(clearSuppress: Boolean = false) {
        longPressJob?.cancel()
        longPressJob = null
        activeSelectKeyCode = null
        if (clearSuppress) {
            suppressNextKeyUpForKeyCode = null
        }
    }

    override fun onDetach() {
        cancelPendingLongPress(clearSuppress = true)
    }

    override fun onFocusEvent(focusState: FocusState) {
        if (!focusState.isFocused) {
            cancelPendingLongPress(clearSuppress = true)
        }
    }

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean = false

    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean {
        val native = event.nativeKeyEvent
        val code = native.keyCode

        if (isTvMenuKeyCode(code)) {
            return when (event.type) {
                KeyEventType.KeyDown -> {
                    if (native.repeatCount == 0) {
                        suppressNextKeyUpForKeyCode = code
                        onLongClick()
                    }
                    true
                }

                KeyEventType.KeyUp -> {
                    if (suppressNextKeyUpForKeyCode == code) {
                        suppressNextKeyUpForKeyCode = null
                        true
                    } else {
                        false
                    }
                }

                else -> false
            }
        }

        if (!isTvSelectKeyCode(code)) {
            return false
        }

        return when (event.type) {
            KeyEventType.KeyDown -> {
                if (native.isLongPress || native.repeatCount > 0) {
                    if (suppressNextKeyUpForKeyCode != code) {
                        longPressJob?.cancel()
                        longPressJob = null
                        activeSelectKeyCode = null
                        suppressNextKeyUpForKeyCode = code
                        onLongClick()
                    }
                    return true
                }

                cancelPendingLongPress(clearSuppress = true)
                activeSelectKeyCode = code
                longPressJob = coroutineScope.launch {
                    delay(DefaultLongPressTimeoutMs)
                    if (activeSelectKeyCode == code && suppressNextKeyUpForKeyCode != code) {
                        suppressNextKeyUpForKeyCode = code
                        activeSelectKeyCode = null
                        longPressJob = null
                        onLongClick()
                    }
                }
                true
            }

            KeyEventType.KeyUp -> {
                longPressJob?.cancel()
                longPressJob = null
                when {
                    suppressNextKeyUpForKeyCode == code -> {
                        suppressNextKeyUpForKeyCode = null
                        activeSelectKeyCode = null
                        true
                    }
                    activeSelectKeyCode == code -> {
                        activeSelectKeyCode = null
                        onClick()
                        true
                    }
                    else -> false
                }
            }

            else -> false
        }
    }
}

private data class TvLongPressKeyElement(
    val onClick: () -> Unit,
    val onLongClick: () -> Unit,
) : ModifierNodeElement<TvLongPressKeyNode>() {
    override fun create(): TvLongPressKeyNode = TvLongPressKeyNode(onClick, onLongClick)

    override fun update(node: TvLongPressKeyNode) {
        node.onClick = onClick
        node.onLongClick = onLongClick
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvLongPressKey"
    }
}

private class ConsumeStaleSelectKeyNode : Modifier.Node(), KeyInputModifierNode {
    private var hasSeenFreshSelectDown = false

    override fun onDetach() {
        hasSeenFreshSelectDown = false
    }

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean = false

    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean {
        val native = event.nativeKeyEvent
        if (!isTvSelectKeyCode(native.keyCode)) {
            return false
        }
        return when (event.type) {
            KeyEventType.KeyDown -> {
                if (!native.isLongPress && native.repeatCount == 0) {
                    hasSeenFreshSelectDown = true
                    false
                } else if (!hasSeenFreshSelectDown) {
                    true
                } else {
                    false
                }
            }

            KeyEventType.KeyUp -> {
                if (!hasSeenFreshSelectDown) {
                    true
                } else {
                    hasSeenFreshSelectDown = false
                    false
                }
            }

            else -> false
        }
    }
}

private data object ConsumeStaleSelectKeyElement : ModifierNodeElement<ConsumeStaleSelectKeyNode>() {
    override fun create(): ConsumeStaleSelectKeyNode = ConsumeStaleSelectKeyNode()
    override fun update(node: ConsumeStaleSelectKeyNode) = Unit
    override fun InspectorInfo.inspectableProperties() {
        name = "consumeStaleSelectKeyEvents"
    }
}

/**
 * Reusable TV remote click + long-press modifier backed by a zero-recomposition [Modifier.Node].
 *
 * Compose Foundation's [combinedClickable] only detects long-press for pointer/touch events and
 * ignores sustained holds of hardware D-pad `OK` / `Enter` keys (#50). This modifier handles both
 * hardware key hold (`isLongPress` / `repeatCount > 0` and [ViewConfiguration.getLongPressTimeout])
 * and standard touch/pointer long-press while suppressing the trailing `KeyUp` after long-press
 * so short [onClick] never fires alongside [onLongClick].
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.tvLongClickable(
    interactionSource: MutableInteractionSource? = null,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
): Modifier {
    val resolvedInteractionSource = interactionSource ?: MutableInteractionSource()
    if (onLongClick == null) {
        return this.clickable(
            interactionSource = resolvedInteractionSource,
            indication = null,
            onClick = onClick,
        )
    }
    return this
        .then(TvLongPressKeyElement(onClick = onClick, onLongClick = onLongClick))
        .combinedClickable(
            interactionSource = resolvedInteractionSource,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick,
        )
}

/**
 * Guards a newly opened dialog/overlay (for example, opened via hardware D-pad long-press) against
 * stale `KeyDown (repeatCount > 0)` and orphan `KeyUp` events delivered when the user releases the
 * held select key (#51). Until a fresh `KeyDown (repeatCount == 0)` for `DPAD_CENTER` / `ENTER` /
 * `NUMPAD_ENTER` arrives inside this dialog, repeated `KeyDown` and orphan `KeyUp` events are consumed.
 */
fun Modifier.consumeStaleSelectKeyEvents(): Modifier = this.then(ConsumeStaleSelectKeyElement)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueWatchingCard(
    entry: AnimeWatchStateEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cardWidth: Dp? = 284.dp,
    showProviderBadge: Boolean = false,
    focusRequester: FocusRequester? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.03f else 1f, tween(110), label = "cwScale")
    val remainingMinutes = remember(entry.positionMs, entry.durationMs, entry.isCompleted) {
        if (!entry.isCompleted && entry.durationMs > 0L && entry.positionMs in 1L until entry.durationMs) {
            val remainingMs = (entry.durationMs - entry.positionMs).coerceAtLeast(1L)
            ((remainingMs + 30_000L) / 60_000L).coerceAtLeast(1L)
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier)
            .height(168.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .then(
                if (onLongClick != null) {
                    Modifier.tvLongClickable(
                        interactionSource = interactionSource,
                        onClick = onClick,
                        onLongClick = onLongClick,
                    )
                } else {
                    Modifier.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
                },
            )
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(CwCardShape)
            .background(AniColors.BgCard)
            .border(
                width = 2.dp,
                color = if (focused) AniColors.FocusCoralStart else AniColors.BorderSubtle,
                shape = CwCardShape,
            ),
    ) {
        AnimeCoverImage(
            url = entry.posterUrl,
            title = entry.title,
            providerId = entry.providerId,
            contentScale = ContentScale.Crop,
            targetWidth = cardWidth ?: 284.dp,
            targetHeight = 168.dp,
            showFallbackTitle = false,
            modifier = Modifier.fillMaxSize(),
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CwOverlayGradient),
        )

        Column(modifier = Modifier.fillMaxSize()) {
            // Top badges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showProviderBadge) {
                    Box(
                        modifier = Modifier
                            .clip(BadgeShape)
                            .background(providerBadgeColor(entry.providerId))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = providerShortName(entry.providerId),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }

                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (entry.newEpisodesCount > 0) {
                        Box(
                            modifier = Modifier
                                .clip(BadgeShape)
                                .background(AniColors.AccentEmerald)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "+${entry.newEpisodesCount} нов.",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = AniColors.BgObsidian,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(BadgeShape)
                            .background(Color(0xCC090B12))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    ) {
                        val label = if (entry.isCompleted) {
                            "Серия ${entry.lastEpisodeNumber} • Досмотрено"
                        } else {
                            "Серия ${entry.lastEpisodeNumber} • ${formatTimeMs(entry.positionMs)}"
                        }
                        Text(
                            text = label,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = AniColors.AccentGold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Middle slot for play indicator when focused (never overlaps top badges or bottom title)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                if (focused) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(AniColors.FocusCoralBrush),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Продолжить",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            // Bottom info + remaining minutes + progress bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.lastTranslationName.isNotBlank() || remainingMinutes != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (entry.lastTranslationName.isNotBlank()) {
                            Text(
                                text = entry.lastTranslationName,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (remainingMinutes != null) {
                            Text(
                                text = "Осталось $remainingMinutes мин",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFFE2E8F0),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(ProgressPillShape)
                        .background(Color.White.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(entry.progressFraction.coerceAtLeast(0.03f))
                            .height(4.dp)
                            .clip(ProgressPillShape)
                            .background(AniColors.AccentCoral),
                    )
                }
            }
        }
    }
}

@Composable
fun RankedAnimePosterCard(
    rank: Int,
    item: AnimeItem,
    modifier: Modifier = Modifier,
    newEpisodesCount: Int = 0,
    onFocused: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    var isPosterFocused by remember { mutableStateOf(false) }
    val numeralScaleState = animateFloatAsState(
        targetValue = if (isPosterFocused) 1.06f else 1f,
        animationSpec = tween(140),
        label = "rankedNumeralScale",
    )

    Row(
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .width(if (rank >= 10) 64.dp else 46.dp)
                .padding(bottom = 42.dp, end = 2.dp)
                .graphicsLayer {
                    val s = numeralScaleState.value
                    scaleX = s
                    scaleY = s
                },
            contentAlignment = Alignment.BottomEnd,
        ) {
            Text(
                text = rank.toString(),
                style = TextStyle(
                    fontSize = if (rank >= 10) 58.sp else 72.sp,
                    lineHeight = if (rank >= 10) 60.sp else 74.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-3).sp,
                    brush = if (isPosterFocused) RankedNumeralFocusedBrush else RankedNumeralIdleBrush,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }

        AnimePosterCard(
            item = item,
            cardWidth = 148.dp,
            newEpisodesCount = newEpisodesCount,
            onFocused = onFocused,
            onLongClick = onLongClick,
            onClick = onClick,
            modifier = modifier.onFocusChanged { isPosterFocused = it.hasFocus },
        )
    }
}

@Composable
fun AnimeQuickActionsDialog(
    anime: AnimeItem,
    isFavorite: Boolean,
    currentListType: WatchListType?,
    showNotInterested: Boolean = false,
    primaryActionLabel: String = "Открыть карточку",
    onPrimaryAction: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSetListType: (WatchListType?) -> Unit,
    onNotInterested: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val primaryFocusRequester = remember { FocusRequester() }
    val subtitleText = remember(anime.year, anime.rating, anime.status) {
        listOfNotNull(
            anime.year?.toString(),
            anime.rating?.takeIf { it > 0.0 }?.let { "★ ${String.format(Locale.US, "%.1f", it)}" },
            anime.status?.trim()?.takeIf { it.isNotEmpty() },
        ).joinToString(" • ")
    }
    val quickListStatuses = remember {
        listOf(
            WatchListType.PLANNED,
            WatchListType.WATCHING,
            WatchListType.COMPLETED,
        )
    }

    LaunchedEffect(Unit) {
        runCatching { primaryFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .consumeStaleSelectKeyEvents()
                .widthIn(max = 460.dp)
                .heightIn(max = 460.dp)
                .clip(QuickActionsDialogShape)
                .background(AniColors.ModalFrostedBg)
                .border(1.5.dp, AniColors.GlassBorderSelected, QuickActionsDialogShape)
                .testTag("anime_quick_actions_dialog")
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnimeCoverImage(
                    url = anime.posterUrl,
                    title = anime.title,
                    providerId = anime.providerId,
                    targetWidth = 52.dp,
                    targetHeight = 74.dp,
                    showFallbackTitle = false,
                    modifier = Modifier
                        .width(52.dp)
                        .height(74.dp)
                        .clip(QuickActionsThumbShape),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = anime.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitleText.isNotBlank()) {
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodySmall,
                            color = AniColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            TvActionButton(
                text = primaryActionLabel,
                icon = Icons.Rounded.PlayArrow,
                primary = true,
                onClick = onPrimaryAction,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(primaryFocusRequester)
                    .testTag("quick_action_open"),
            )

            TvActionButton(
                text = if (isFavorite) "Убрать из избранного" else "Добавить в избранное",
                icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                selected = isFavorite,
                onClick = onToggleFavorite,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_action_favorite"),
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Список",
                    style = MaterialTheme.typography.labelMedium,
                    color = AniColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickListStatuses.forEach { listType ->
                        val isSelected = currentListType == listType
                        TvChip(
                            text = listType.labelRu,
                            selected = isSelected,
                            onClick = {
                                onSetListType(if (isSelected) null else listType)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("quick_action_list_${listType.name.lowercase(Locale.ROOT)}"),
                        )
                    }
                }
            }

            if (showNotInterested && onNotInterested != null) {
                TvActionButton(
                    text = "Не интересует",
                    icon = Icons.Rounded.VisibilityOff,
                    onClick = onNotInterested,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("quick_action_not_interested"),
                )
            }

            TvActionButton(
                text = "Закрыть",
                onClick = onDismiss,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quick_action_close"),
            )
        }
    }
}

@Composable
fun TvScreenHeader(
    title: String,
    subtitle: String? = null,
    subtitleColor: Color = AniColors.TextSecondary,
    modifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = AniColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = subtitleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = trailing,
            )
        }
    }
}
