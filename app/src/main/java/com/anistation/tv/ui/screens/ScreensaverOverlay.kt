package com.anistation.tv.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.rememberAmbientColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val ScreensaverBadgeShape = RoundedCornerShape(999.dp)
private val ScreensaverTitleColor = Color(0xE8F1F5F9)
private val ScreensaverMetaColor = Color(0xB8CBD5E1)
private val ScreensaverClockColor = Color(0xD0F8FAFC)
private val ScreensaverDateColor = Color(0x96CBD5E1)
private val ScreensaverHintColor = Color(0x88E2E8F0)
private val ScreensaverBrandColor = Color(0x52F8FAFC)

private val FullBleedBottomVignette = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color(0x45090B12),
        0.22f to Color(0x00090B12),
        0.56f to Color(0x28090B12),
        0.80f to Color(0xC2090B12),
        1.0f to Color(0xF6090B12),
    ),
)

private val FullBleedLeftCornerScrim = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xCC090B12),
        0.34f to Color(0x66090B12),
        0.65f to Color(0x00090B12),
        1.0f to Color(0x00090B12),
    ),
)

private val FullBleedRightCornerScrim = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0x00090B12),
        0.35f to Color(0x00090B12),
        0.66f to Color(0x66090B12),
        1.0f to Color(0xCC090B12),
    ),
)

private val SplitFadeFromLeft = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xFF090B12),
        0.10f to Color(0xF5090B12),
        0.28f to Color(0xB8090B12),
        0.52f to Color(0x45090B12),
        0.78f to Color(0x14090B12),
        1.0f to Color(0x00090B12),
    ),
)

private val SplitFadeFromRight = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0x00090B12),
        0.22f to Color(0x14090B12),
        0.48f to Color(0x45090B12),
        0.72f to Color(0xB8090B12),
        0.90f to Color(0xF5090B12),
        1.0f to Color(0xFF090B12),
    ),
)

private val SplitVerticalEdgeVignette = Brush.verticalGradient(
    colorStops = arrayOf(
        0.0f to Color(0x78090B12),
        0.18f to Color(0x14090B12),
        0.72f to Color(0x28090B12),
        0.90f to Color(0xB8090B12),
        1.0f to Color(0xF5090B12),
    ),
)

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private fun isPassthroughSystemKey(keyCode: Int): Boolean = when (keyCode) {
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
    KeyEvent.KEYCODE_VOLUME_MUTE,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_SLEEP,
    KeyEvent.KEYCODE_WAKEUP,
    KeyEvent.KEYCODE_TV_POWER,
    -> true
    else -> false
}

/**
 * Full-screen Minimalist Ambient Screensaver (Variant B + Editorial Split fallback for vertical 2:3 posters).
 *
 * Key TV guarantees:
 * - Owns focus via a single focusable root container (no nested focusables).
 * - Consumes both KeyDown and KeyUp so dismissing never leaks a press into the screen underneath.
 * - Holds FLAG_KEEP_SCREEN_ON for at most [keepScreenOnLimitMs] (default 10 min) so the TV can still sleep.
 */
@Composable
fun ScreensaverOverlay(
    slides: List<ScreensaverSlide>,
    showClock: Boolean = true,
    slideDurationMs: Long = ScreensaverLogic.SLIDE_DURATION_MS,
    keepScreenOnLimitMs: Long = ScreensaverLogic.MAX_KEEP_SCREEN_ON_MS,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val rootFocusRequester = remember { FocusRequester() }

    var currentIndex by remember(slides) { mutableIntStateOf(0) }
    var manualStepSeq by remember { mutableIntStateOf(0) }
    var holdResetSeq by remember { mutableIntStateOf(0) }
    var consumedKeyDownCode by remember { mutableIntStateOf(KeyEvent.KEYCODE_UNKNOWN) }
    val slideProgress = remember { Animatable(0f) }

    val safeIndex = if (slides.isEmpty()) 0 else currentIndex.coerceIn(0, slides.lastIndex)
    val activeSlide = slides.getOrNull(safeIndex)

    // Acquire TV focus immediately so every remote key lands cleanly here
    LaunchedEffect(Unit) {
        runCatching { rootFocusRequester.requestFocus() }
    }

    // Limit screen wake hold to 10 minutes (refreshed on manual ◀/▶ browsing), then let Android TV / YaOS sleep
    DisposableEffect(activity) {
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(activity, holdResetSeq, keepScreenOnLimitMs) {
        val window = activity?.window ?: return@LaunchedEffect
        if (keepScreenOnLimitMs <= 0L) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            return@LaunchedEffect
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        delay(keepScreenOnLimitMs)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    // Auto-advance slides with smooth bottom progress hairline
    LaunchedEffect(safeIndex, manualStepSeq, slides.size, slideDurationMs) {
        slideProgress.snapTo(0f)
        if (slides.isEmpty()) return@LaunchedEffect
        val duration = slideDurationMs.coerceAtLeast(1_000L).toInt()
        slideProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = duration, easing = LinearEasing),
        )
        if (slides.size > 1) {
            currentIndex = (safeIndex + 1) % slides.size
        }
    }

    // Preload the next slide's primary image into Coil cache for instant crossfade
    LaunchedEffect(safeIndex, slides) {
        if (slides.size <= 1) return@LaunchedEffect
        val nextSlide = slides[(safeIndex + 1) % slides.size]
        val nextUrl = nextSlide.primaryImageUrl
        if (nextUrl.isNotBlank()) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(nextUrl)
                    .build()
                SingletonImageLoader.get(context).enqueue(request)
            }
        }
    }

    // Live clock aligned to minute boundary
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(showClock) {
        if (!showClock) return@LaunchedEffect
        while (isActive) {
            val now = System.currentTimeMillis()
            nowEpochMs = now
            val msUntilNextMinute = (60_000L - (now % 60_000L)).coerceAtLeast(1_000L)
            delay(msUntilNextMinute)
        }
    }

    BackHandler(enabled = true) {
        onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .testTag("screensaver_overlay")
            .focusRequester(rootFocusRequester)
            .focusable()
            .pointerInput(Unit) {
                detectTapGestures { onDismiss() }
            }
            .onPreviewKeyEvent { keyEvent ->
                val native = keyEvent.nativeKeyEvent
                val code = native.keyCode
                if (isPassthroughSystemKey(code)) {
                    return@onPreviewKeyEvent false
                }

                when (keyEvent.type) {
                    KeyEventType.KeyDown -> {
                        if (native.repeatCount > 0 &&
                            code != KeyEvent.KEYCODE_DPAD_LEFT &&
                            code != KeyEvent.KEYCODE_DPAD_RIGHT
                        ) {
                            return@onPreviewKeyEvent true
                        }
                        consumedKeyDownCode = code
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_NUMPAD_ENTER,
                            -> {
                                val target = activeSlide
                                if (target != null) {
                                    onOpenAnime(target.item.providerId, target.item.id)
                                } else {
                                    onDismiss()
                                }
                            }

                            KeyEvent.KEYCODE_DPAD_RIGHT,
                            KeyEvent.KEYCODE_MEDIA_NEXT,
                            -> {
                                if (slides.size > 1) {
                                    currentIndex = (safeIndex + 1) % slides.size
                                    manualStepSeq += 1
                                    holdResetSeq += 1
                                }
                            }

                            KeyEvent.KEYCODE_DPAD_LEFT,
                            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                            -> {
                                if (slides.size > 1) {
                                    currentIndex = (safeIndex - 1 + slides.size) % slides.size
                                    manualStepSeq += 1
                                    holdResetSeq += 1
                                }
                            }

                            else -> onDismiss()
                        }
                        true
                    }

                    KeyEventType.KeyUp -> {
                        val wasConsumed = consumedKeyDownCode == code ||
                            code == KeyEvent.KEYCODE_DPAD_CENTER ||
                            code == KeyEvent.KEYCODE_ENTER ||
                            code == KeyEvent.KEYCODE_BACK
                        if (consumedKeyDownCode == code) {
                            consumedKeyDownCode = KeyEvent.KEYCODE_UNKNOWN
                        }
                        wasConsumed
                    }

                    else -> false
                }
            },
    ) {
        if (activeSlide == null) {
            // Minimal fallback clock-only screen if catalog isn't loaded yet
            ScreensaverClockBlock(
                nowEpochMs = nowEpochMs,
                alignEnd = false,
                modifier = Modifier.align(Alignment.Center),
            )
            Text(
                text = "Назад — закрыть",
                fontSize = 13.sp,
                color = ScreensaverHintColor,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp),
            )
        } else {
            Crossfade(
                targetState = activeSlide,
                animationSpec = tween(durationMillis = 900),
                label = "screensaverSlideCrossfade",
            ) { slide ->
                ScreensaverSlideCanvas(
                    slide = slide,
                    showClock = showClock,
                    nowEpochMs = nowEpochMs,
                    slideDurationMs = slideDurationMs,
                    canBrowseSlides = slides.size > 1,
                )
            }

            // Ultra-thin bottom progress hairline (drawn in drawBehind -> zero recomposition)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .drawBehind {
                        drawRect(color = Color(0x22FFFFFF))
                        val progress = slideProgress.value.coerceIn(0f, 1f)
                        if (progress > 0f) {
                            drawRect(
                                color = AniColors.AccentCoral.copy(alpha = 0.62f),
                                size = Size(width = size.width * progress, height = size.height),
                            )
                        }
                    },
            )
        }
    }
}

@Composable
private fun ScreensaverSlideCanvas(
    slide: ScreensaverSlide,
    showClock: Boolean,
    nowEpochMs: Long,
    slideDurationMs: Long,
    canBrowseSlides: Boolean,
) {
    val context = LocalContext.current
    val candidateUrls = remember(slide.key, slide.candidateBackdropUrls, slide.posterUrl) {
        buildList {
            slide.candidateBackdropUrls.forEach { url ->
                val trimmed = url.trim()
                if (trimmed.isNotEmpty() && trimmed !in this) add(trimmed)
            }
            val poster = slide.posterUrl.trim()
            if (poster.isNotEmpty() && poster !in this) add(poster)
        }
    }

    var urlIndex by remember(slide.key) { mutableIntStateOf(0) }
    val activeUrl = candidateUrls.getOrNull(urlIndex) ?: slide.posterUrl
    val isUsingBackdropCandidate = urlIndex < slide.candidateBackdropUrls.size

    var detectedLandscape by remember(slide.key, activeUrl) {
        mutableStateOf(slide.hasKnownLandscapeArt && isUsingBackdropCandidate)
    }

    val ambientColor by rememberAmbientColor(
        imageUrl = activeUrl,
        fallback = AniColors.AccentCoral,
        debounceMs = 120L,
    )

    // Smooth Ken Burns motion (read inside graphicsLayer -> zero recomposition)
    val kenBurnsProgress = remember(slide.key) { Animatable(0f) }
    LaunchedEffect(slide.key, slideDurationMs) {
        kenBurnsProgress.snapTo(0f)
        kenBurnsProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = slideDurationMs.coerceAtLeast(4_000L).toInt(),
                easing = LinearEasing,
            ),
        )
    }

    val isArtRight = slide.side == ScreensaverSide.ART_RIGHT
    val driftDirection = if (isArtRight) -1f else 1f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .clipToBounds()
            .testTag(if (detectedLandscape) "screensaver_mode_landscape" else "screensaver_mode_editorial_split"),
    ) {
        if (detectedLandscape) {
            // Mode 1: Full-bleed 16:9 Minimalist Ambient (Variant B)
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(activeUrl)
                    .crossfade(500)
                    .build(),
                contentDescription = slide.item.title,
                contentScale = ContentScale.Crop,
                onSuccess = { state ->
                    val size = state.painter.intrinsicSize
                    if (size.width > 0f && size.height > 0f) {
                        detectedLandscape = ScreensaverLogic.isLandscapeArtwork(size.width, size.height)
                    }
                },
                onError = {
                    if (urlIndex + 1 < candidateUrls.size) {
                        urlIndex += 1
                    } else {
                        detectedLandscape = false
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = kenBurnsProgress.value
                        val scale = 1.0f + 0.065f * p
                        scaleX = scale
                        scaleY = scale
                        translationX = driftDirection * 14f * (p - 0.5f)
                        translationY = -8f * p
                    },
            )

            // Cinema obsidian vignettes preserving ~75-80% open frame
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(FullBleedBottomVignette),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (isArtRight) FullBleedLeftCornerScrim else FullBleedRightCornerScrim),
            )
        } else {
            // Mode 2: Editorial Split Fallback ("Растворённый арт") with randomized Left/Right side
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawBehind {
                        val glowCenter = if (isArtRight) {
                            Offset(size.width * 0.42f, size.height * 0.50f)
                        } else {
                            Offset(size.width * 0.58f, size.height * 0.50f)
                        }
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    ambientColor.copy(alpha = 0.34f),
                                    ambientColor.copy(alpha = 0.14f),
                                    Color.Transparent,
                                ),
                                center = glowCenter,
                                radius = size.width * 0.62f,
                            ),
                        )
                    },
            )

            // Frameless vertical poster occupying 56% width x 100% height on either right or left
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.56f)
                    .fillMaxHeight()
                    .align(if (isArtRight) Alignment.CenterEnd else Alignment.CenterStart)
                    .clipToBounds()
                    .testTag(if (isArtRight) "screensaver_split_right" else "screensaver_split_left"),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(activeUrl)
                        .crossfade(500)
                        .build(),
                    contentDescription = slide.item.title,
                    contentScale = ContentScale.Crop,
                    onSuccess = { state ->
                        val size = state.painter.intrinsicSize
                        if (size.width > 0f && size.height > 0f) {
                            detectedLandscape = ScreensaverLogic.isLandscapeArtwork(size.width, size.height)
                        }
                    },
                    onError = {
                        if (urlIndex + 1 < candidateUrls.size) {
                            urlIndex += 1
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val p = kenBurnsProgress.value
                            val scale = 1.02f + 0.055f * p
                            scaleX = scale
                            scaleY = scale
                            translationY = -10f * p
                        },
                )

                // Seamless inner-edge dissolve into BgObsidian
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (isArtRight) SplitFadeFromLeft else SplitFadeFromRight),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(SplitVerticalEdgeVignette),
                )
            }
        }

        // Subtle brand watermark in the top corner opposite the clock
        Text(
            text = "AniStation",
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            color = ScreensaverBrandColor,
            modifier = Modifier
                .align(if (isArtRight) Alignment.TopStart else Alignment.TopEnd)
                .padding(horizontal = 52.dp, vertical = 40.dp),
        )

        // Minimalist dimmed clock + Russian date in the top corner
        if (showClock) {
            ScreensaverClockBlock(
                nowEpochMs = nowEpochMs,
                alignEnd = isArtRight,
                modifier = Modifier
                    .align(if (isArtRight) Alignment.TopEnd else Alignment.TopStart)
                    .padding(horizontal = 52.dp, vertical = 34.dp)
                    .testTag("screensaver_clock"),
            )
        }

        // Minimalist Variant B title block (always over the dark/open bottom corner)
        val metadataLine = remember(slide.item) { ScreensaverLogic.buildMetadataLine(slide.item) }
        Column(
            modifier = Modifier
                .align(if (isArtRight) Alignment.BottomStart else Alignment.BottomEnd)
                .padding(horizontal = 52.dp, vertical = 44.dp)
                .widthIn(max = 640.dp)
                .testTag("screensaver_title_block"),
            horizontalAlignment = if (isArtRight) Alignment.Start else Alignment.End,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Subtle frosted source badge
            Row(
                modifier = Modifier
                    .clip(ScreensaverBadgeShape)
                    .background(Color(0x52121624))
                    .border(1.dp, Color(0x28FFFFFF), ScreensaverBadgeShape)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(AniColors.AccentCoral.copy(alpha = 0.85f)),
                )
                Text(
                    text = slide.badgeLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xD8E2E8F0),
                    maxLines = 1,
                    modifier = Modifier.testTag("screensaver_badge"),
                )
            }

            Text(
                text = slide.item.title,
                fontSize = 32.sp,
                lineHeight = 38.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.4).sp,
                color = ScreensaverTitleColor,
                textAlign = if (isArtRight) TextAlign.Start else TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("screensaver_title"),
            )

            if (metadataLine.isNotEmpty()) {
                val styledMeta = remember(metadataLine) {
                    buildAnnotatedString {
                        if (metadataLine.startsWith("★")) {
                            withStyle(SpanStyle(color = AniColors.AccentGold.copy(alpha = 0.92f), fontWeight = FontWeight.SemiBold)) {
                                append("★")
                            }
                            append(metadataLine.removePrefix("★"))
                        } else {
                            append(metadataLine)
                        }
                    }
                }
                Text(
                    text = styledMeta,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = ScreensaverMetaColor,
                    textAlign = if (isArtRight) TextAlign.Start else TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("screensaver_metadata"),
                )
            }
        }

        // Quiet remote hint in the opposite bottom corner
        val hintText = if (canBrowseSlides) {
            "OK — открыть  ·  ◀ ▶ — листать  ·  Назад — закрыть"
        } else {
            "OK — открыть  ·  Назад — закрыть"
        }
        Text(
            text = hintText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = ScreensaverHintColor,
            maxLines = 1,
            modifier = Modifier
                .align(if (isArtRight) Alignment.BottomEnd else Alignment.BottomStart)
                .padding(horizontal = 52.dp, vertical = 46.dp)
                .testTag("screensaver_hint"),
        )
    }
}

@Composable
private fun ScreensaverClockBlock(
    nowEpochMs: Long,
    alignEnd: Boolean,
    modifier: Modifier = Modifier,
) {
    val timeText = remember(nowEpochMs / 60_000L) { ScreensaverLogic.formatClockTime(nowEpochMs) }
    val dateText = remember(nowEpochMs / 60_000L) { ScreensaverLogic.formatClockDateRu(nowEpochMs) }

    Column(
        modifier = modifier,
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = timeText,
            fontSize = 50.sp,
            lineHeight = 52.sp,
            fontWeight = FontWeight.ExtraLight,
            letterSpacing = (-1.2).sp,
            color = ScreensaverClockColor,
            maxLines = 1,
        )
        Text(
            text = dateText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = ScreensaverDateColor,
            maxLines = 1,
        )
    }
}
