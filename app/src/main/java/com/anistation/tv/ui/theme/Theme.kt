package com.anistation.tv.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object AniColors {
    val BgObsidian = Color(0xFF090B12)
    val BgSurface = Color(0xFF121624)
    val BgCard = Color(0xFF181E30)
    val BgCardFocused = Color(0xFF222A42)
    val BorderSubtle = Color(0xFF252E47)
    val BorderFocused = Color(0xFFFF4D6D)

    // Unified 3-tier surface tokens (ADR-0013)
    val RailOverlayScrim = Color(0xE6090B12)
    val ModalFrostedBg = Color(0xF2121624)
    val ElevatedGlass = Color(0x20FFFFFF)

    // Single-Spotlight Focus (Kinopoisk TV style) tokens
    val FocusCoralStart = Color(0xFFFF4D6D)
    val FocusCoralEnd = Color(0xFFFF758F)
    val FocusCoralBrush = Brush.linearGradient(
        colors = listOf(FocusCoralStart, FocusCoralEnd),
    )
    val GlassSurface = Color(0x1CFFFFFF)
    val GlassSurfacePrimary = Color(0x28FFFFFF)
    val GlassSurfaceSelected = Color(0x24FFFFFF)
    val GlassSurfaceMuted = Color(0x10FFFFFF)
    val GlassBorder = Color(0x1FFFFFFF)
    val GlassBorderSelected = Color(0x38FFFFFF)

    val AccentCoral = Color(0xFFFF4D6D)
    val AccentCoralSoft = Color(0x33FF4D6D)
    val AccentGold = Color(0xFFFFB830)
    val AccentEmerald = Color(0xFF22C55E)
    val AccentCyan = Color(0xFF38BDF8)

    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF7D8DA6)
}

object AniSpacing {
    val ScreenHorizontal = 36.dp
    val ScreenTop = 24.dp
    val SectionGap = 20.dp
}

private val DarkScheme = darkColorScheme(
    primary = AniColors.AccentCoral,
    onPrimary = Color.White,
    secondary = AniColors.AccentCyan,
    onSecondary = Color.Black,
    error = Color(0xFFEF4444),
    onError = Color.White,
    background = AniColors.BgObsidian,
    onBackground = AniColors.TextPrimary,
    surface = AniColors.BgSurface,
    onSurface = AniColors.TextPrimary,
    surfaceVariant = AniColors.BgCard,
    onSurfaceVariant = AniColors.TextSecondary,
    surfaceContainerLow = AniColors.BgSurface,
    surfaceContainer = AniColors.BgCard,
    surfaceContainerHigh = AniColors.BgCardFocused,
    outline = AniColors.BorderSubtle,
)

private val AniTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 32.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = (-0.5).sp,
        color = AniColors.TextPrimary,
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold,
        color = AniColors.TextPrimary,
    ),
    headlineSmall = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.Bold,
        color = AniColors.TextPrimary,
    ),
    titleLarge = TextStyle(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Bold,
        color = AniColors.TextPrimary,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        color = AniColors.TextPrimary,
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold,
        color = AniColors.TextPrimary,
    ),
    bodyLarge = TextStyle(
        fontSize = 15.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
        color = AniColors.TextPrimary,
    ),
    bodyMedium = TextStyle(
        fontSize = 13.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Normal,
        color = AniColors.TextSecondary,
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal,
        color = AniColors.TextSecondary,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
        color = AniColors.TextPrimary,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = AniColors.TextPrimary,
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.5.sp,
        color = AniColors.TextSecondary,
    ),
)

@Composable
fun AniStationTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = AniTypography,
        content = content,
    )
}
