package com.anistation.tv.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val AMBIENT_SAMPLE_SIZE = 20
private const val HUE_BUCKETS = 24
private const val MIN_SATURATION = 0.28f
private const val MAX_SATURATION = 0.62f
private const val MIN_VALUE = 0.38f
private const val MAX_VALUE = 0.62f

private val ambientColorCache = LruCache<String, Int>(128)

/**
 * Pure JVM-safe dominant ambient color computation from raw ARGB pixels.
 * Ignores near-black, near-white, and desaturated grays, pools hue buckets with circular mean,
 * and clamps saturation (`0.28f..0.62f`) and value (`0.38f..0.62f`) so the resulting backdrop
 * glow always remains cinema-dark and preserves text contrast.
 */
internal fun computeAmbientColorFromPixels(
    pixels: IntArray,
    fallback: Color = AniColors.AccentCoral,
): Color {
    if (pixels.isEmpty()) return fallback

    val bucketWeight = FloatArray(HUE_BUCKETS)
    val bucketSin = DoubleArray(HUE_BUCKETS)
    val bucketCos = DoubleArray(HUE_BUCKETS)
    val bucketSat = FloatArray(HUE_BUCKETS)
    val bucketVal = FloatArray(HUE_BUCKETS)
    val hsv = FloatArray(3)

    for (argb in pixels) {
        val alpha = (argb ushr 24) and 0xFF
        if (alpha < 128) continue

        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        rgbToHsv(r, g, b, hsv)

        val h = hsv[0]
        val s = hsv[1]
        val v = hsv[2]

        // Ignore near-black, near-white, and near-gray pixels
        if (v < 0.14f) continue
        if (s < 0.15f) continue
        if (v > 0.94f && s < 0.22f) continue

        val weight = s * (0.4f + 0.6f * v)
        val bucket = ((h / (360f / HUE_BUCKETS)).toInt()).coerceIn(0, HUE_BUCKETS - 1)
        val rad = Math.toRadians(h.toDouble())
        bucketWeight[bucket] += weight
        bucketSin[bucket] += weight * sin(rad)
        bucketCos[bucket] += weight * cos(rad)
        bucketSat[bucket] += weight * s
        bucketVal[bucket] += weight * v
    }

    var bestBucket = -1
    var bestWeight = 0f
    for (i in 0 until HUE_BUCKETS) {
        if (bucketWeight[i] > bestWeight) {
            bestWeight = bucketWeight[i]
            bestBucket = i
        }
    }
    if (bestBucket < 0 || bestWeight <= 0f) return fallback

    // Pool dominant bucket with its immediate neighbors to avoid 15-degree boundary splitting
    var totalWeight = 0f
    var sumSin = 0.0
    var sumCos = 0.0
    var sumSat = 0f
    var sumVal = 0f
    for (offset in -1..1) {
        val idx = (bestBucket + offset + HUE_BUCKETS) % HUE_BUCKETS
        val w = bucketWeight[idx]
        if (w > 0f) {
            totalWeight += w
            sumSin += bucketSin[idx]
            sumCos += bucketCos[idx]
            sumSat += bucketSat[idx]
            sumVal += bucketVal[idx]
        }
    }
    if (totalWeight <= 0f) return fallback

    val avgHue = ((Math.toDegrees(atan2(sumSin, sumCos)).toFloat()) + 360f) % 360f
    val clampedSat = (sumSat / totalWeight).coerceIn(MIN_SATURATION, MAX_SATURATION)
    val clampedVal = (sumVal / totalWeight).coerceIn(MIN_VALUE, MAX_VALUE)

    return Color(hsvToArgb(avgHue, clampedSat, clampedVal))
}

private fun rgbToHsv(r: Int, g: Int, b: Int, out: FloatArray) {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val maxC = max(rf, max(gf, bf))
    val minC = min(rf, min(gf, bf))
    val delta = maxC - minC

    val hue = when {
        delta <= 1e-6f -> 0f
        maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
        maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
        else -> 60f * (((rf - gf) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    val sat = if (maxC <= 1e-6f) 0f else delta / maxC
    out[0] = hue
    out[1] = sat
    out[2] = maxC
}

private fun hsvToArgb(h: Float, s: Float, v: Float): Int {
    val normH = ((h % 360f) + 360f) % 360f
    val c = v * s
    val x = c * (1f - abs((normH / 60f) % 2f - 1f))
    val m = v - c

    val rf: Float
    val gf: Float
    val bf: Float
    when {
        normH < 60f -> {
            rf = c; gf = x; bf = 0f
        }
        normH < 120f -> {
            rf = x; gf = c; bf = 0f
        }
        normH < 180f -> {
            rf = 0f; gf = c; bf = x
        }
        normH < 240f -> {
            rf = 0f; gf = x; bf = c
        }
        normH < 300f -> {
            rf = x; gf = 0f; bf = c
        }
        else -> {
            rf = c; gf = 0f; bf = x
        }
    }

    val r = ((rf + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((gf + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((bf + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

private fun sampleBitmapPixels(bitmap: Bitmap): IntArray {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return IntArray(0)

    val needsCopy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        bitmap.config == Bitmap.Config.HARDWARE
    val readable = if (needsCopy) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return IntArray(0)
    } else {
        bitmap
    }

    return try {
        if (width <= 48 && height <= 48) {
            IntArray(width * height).also { readable.getPixels(it, 0, width, 0, 0, width, height) }
        } else {
            val out = IntArray(AMBIENT_SAMPLE_SIZE * AMBIENT_SAMPLE_SIZE)
            var idx = 0
            for (sy in 0 until AMBIENT_SAMPLE_SIZE) {
                val py = ((sy + 0.5f) * height / AMBIENT_SAMPLE_SIZE).toInt().coerceIn(0, height - 1)
                for (sx in 0 until AMBIENT_SAMPLE_SIZE) {
                    val px = ((sx + 0.5f) * width / AMBIENT_SAMPLE_SIZE).toInt().coerceIn(0, width - 1)
                    out[idx++] = readable.getPixel(px, py)
                }
            }
            out
        }
    } finally {
        if (needsCopy && readable !== bitmap) {
            readable.recycle()
        }
    }
}

suspend fun extractAmbientColor(
    context: Context,
    imageUrl: String?,
    fallback: Color = AniColors.AccentCoral,
): Color {
    val normalizedUrl = imageUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return fallback
    val cachedArgb = runCatching { ambientColorCache.get(normalizedUrl) }.getOrNull()
    if (cachedArgb != null) return Color(cachedArgb)

    return withContext(Dispatchers.Default) {
        runCatching {
            val request = ImageRequest.Builder(context)
                .data(normalizedUrl)
                .size(AMBIENT_SAMPLE_SIZE, AMBIENT_SAMPLE_SIZE)
                .precision(Precision.INEXACT)
                .allowHardware(false)
                .build()
            val result = SingletonImageLoader.get(context).execute(request)
            val bitmap = (result as? SuccessResult)?.image?.toBitmap() ?: return@runCatching fallback
            val pixels = sampleBitmapPixels(bitmap)
            val computed = computeAmbientColorFromPixels(pixels, fallback = fallback)
            runCatching { ambientColorCache.put(normalizedUrl, computed.toArgb()) }
            computed
        }.getOrDefault(fallback)
    }
}

@Composable
fun rememberAmbientColor(
    imageUrl: String?,
    debounceMs: Long = 340L,
    fallback: Color = AniColors.AccentCoral,
): State<Color> {
    val context = LocalContext.current
    val initialColor = remember(imageUrl, fallback) {
        val normalized = imageUrl?.trim()?.takeIf { it.isNotEmpty() }
        val cached = normalized?.let { runCatching { ambientColorCache.get(it) }.getOrNull() }
        if (cached != null) Color(cached) else fallback
    }
    val colorState = remember { mutableStateOf(initialColor) }

    LaunchedEffect(imageUrl, fallback) {
        val normalized = imageUrl?.trim()?.takeIf { it.isNotEmpty() }
        if (normalized == null) {
            colorState.value = fallback
            return@LaunchedEffect
        }
        val cached = runCatching { ambientColorCache.get(normalized) }.getOrNull()
        if (cached != null) {
            colorState.value = Color(cached)
            return@LaunchedEffect
        }
        if (debounceMs > 0L) {
            delay(debounceMs)
        }
        val extracted = runCatching {
            extractAmbientColor(context = context, imageUrl = normalized, fallback = fallback)
        }.getOrDefault(fallback)
        colorState.value = extracted
    }

    return colorState
}

private class CachedRadialGlowBrush {
    var lastArgb: Int = 0
    var lastWidth: Float = -1f
    var lastHeight: Float = -1f
    var brush: Brush? = null
}

/**
 * Self-contained ambient glow layer driven directly by an observable [imageUrlState].
 * Isolates URL reads, async color extraction, and color animation into this leaf composable so
 * changing focus on Home/Details NEVER recomposes the parent screen.
 */
@Composable
fun AmbientBackdropGlowForUrl(
    imageUrlState: State<String?>,
    modifier: Modifier = Modifier,
    alpha: Float = 0.22f,
    debounceMs: Long = 280L,
    fallback: Color = AniColors.AccentCoral,
) {
    val ambientColorState = rememberAmbientColor(
        imageUrl = imageUrlState.value,
        debounceMs = debounceMs,
        fallback = fallback,
    )
    AmbientBackdropGlow(
        ambientColor = ambientColorState.value,
        modifier = modifier,
        alpha = alpha,
    )
}

@Composable
fun AmbientBackdropGlow(
    ambientColor: Color,
    modifier: Modifier = Modifier,
    alpha: Float = 0.22f,
) {
    val animatedColorState = animateColorAsState(
        targetValue = ambientColor,
        animationSpec = tween(durationMillis = 380),
        label = "ambientBackdropGlow",
    )
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    val brushCache = remember { CachedRadialGlowBrush() }

    Box(
        modifier = modifier.drawBehind {
            // Restrict radial gradient overdraw to the top 72% where the cinema glow is actually
            // perceptible, saving ~28% GPU fragment fill-rate on 1080p/4K TV surfaces.
            val glowHeight = (size.height * 0.72f).coerceAtLeast(1f)
            val color = animatedColorState.value
            val argb = color.toArgb()
            val brush = if (
                brushCache.brush != null &&
                brushCache.lastArgb == argb &&
                brushCache.lastWidth == size.width &&
                brushCache.lastHeight == glowHeight
            ) {
                brushCache.brush!!
            } else {
                val radius = max(size.width, glowHeight).coerceAtLeast(1f) * 0.78f
                val center = Offset(size.width * 0.36f, size.height * 0.14f)
                Brush.radialGradient(
                    colors = listOf(
                        color.copy(alpha = clampedAlpha),
                        color.copy(alpha = clampedAlpha * 0.40f),
                        Color.Transparent,
                    ),
                    center = center,
                    radius = radius,
                ).also {
                    brushCache.lastArgb = argb
                    brushCache.lastWidth = size.width
                    brushCache.lastHeight = glowHeight
                    brushCache.brush = it
                }
            }
            drawRect(
                brush = brush,
                size = size.copy(height = glowHeight),
            )
        },
    )
}
