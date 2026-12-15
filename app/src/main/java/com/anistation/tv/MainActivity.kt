package com.anistation.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.player.AnimePlayerScreen
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.ui.screens.AccountSettingsScreen
import com.anistation.tv.ui.screens.CatalogScreen
import com.anistation.tv.ui.screens.DetailsScreen
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.screens.LibraryScreen
import com.anistation.tv.ui.screens.ScheduleScreen
import com.anistation.tv.ui.screens.SearchScreen
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniStationTheme

private enum class NavSection(val label: String, val icon: ImageVector) {
    HOME("Главная", Icons.Rounded.Home),
    SEARCH("Поиск", Icons.Rounded.Search),
    LIBRARY("Моё", Icons.Rounded.Bookmark),
    CATALOG("Каталог", Icons.Rounded.Explore),
    SCHEDULE("Расписание", Icons.Rounded.CalendarMonth),
    SETTINGS("Аккаунт", Icons.Rounded.Settings),
}

private data class AnimeRoute(val providerId: String, val animeId: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repository = (application as AniStationApp).repository
        setContent {
            AniStationTheme {
                AniStationRoot(repository = repository)
            }
        }
    }
}

@Composable
private fun AniStationRoot(repository: AnimeRepository) {
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())

    var activeNav by remember { mutableStateOf(NavSection.HOME) }
    var pendingSearchQuery by remember { mutableStateOf("") }
    val animeBackStack = remember { mutableStateListOf<AnimeRoute>() }
    var activePlayback by remember { mutableStateOf<PlaybackRequest?>(null) }

    fun openAnime(providerId: String, animeId: String) {
        val next = AnimeRoute(providerId, animeId)
        if (animeBackStack.lastOrNull() == next) return
        animeBackStack.remove(next)
        if (animeBackStack.size >= 20) {
            animeBackStack.removeAt(0)
        }
        animeBackStack.add(next)
    }

    fun popAnime() {
        if (animeBackStack.isNotEmpty()) {
            animeBackStack.removeAt(animeBackStack.lastIndex)
        }
    }

    // Layer 3: Fullscreen Cinema Video Player
    val playback = activePlayback
    if (playback != null) {
        AnimePlayerScreen(
            request = playback,
            repository = repository,
            onClose = { activePlayback = null },
        )
        return
    }

    // Layer 2: Fullscreen Anime Details & Episodes (with back-stack for related/similar/source switching)
    val animeRoute = animeBackStack.lastOrNull()
    if (animeRoute != null) {
        key(animeRoute) {
            DetailsScreen(
                providerId = animeRoute.providerId,
                animeId = animeRoute.animeId,
                repository = repository,
                onBack = ::popAnime,
                onPlay = { req -> activePlayback = req },
                onOpenAnime = ::openAnime,
            )
        }
        return
    }

    // Layer 1: Main TV Shell (Left Navigation Rail + Content Canvas)
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
    ) {
        TvNavigationRail(
            selected = activeNav,
            isLoggedIn = settings.yummyAccount.isLoggedIn,
            nickname = settings.yummyAccount.nickname,
            onSelect = { section ->
                if (section != NavSection.SEARCH) {
                    pendingSearchQuery = ""
                }
                activeNav = section
            },
        )

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            when (activeNav) {
                NavSection.HOME -> HomeScreen(
                    repository = repository,
                    onOpenAnime = ::openAnime,
                    onQuickSearchOnePiece = {
                        pendingSearchQuery = "One Piece"
                        activeNav = NavSection.SEARCH
                    },
                )

                NavSection.SEARCH -> SearchScreen(
                    repository = repository,
                    initialQuery = pendingSearchQuery,
                    onOpenAnime = ::openAnime,
                )

                NavSection.LIBRARY -> LibraryScreen(
                    repository = repository,
                    onOpenAnime = ::openAnime,
                )

                NavSection.CATALOG -> CatalogScreen(
                    repository = repository,
                    onOpenAnime = ::openAnime,
                )

                NavSection.SCHEDULE -> ScheduleScreen(
                    repository = repository,
                    onOpenAnime = ::openAnime,
                )

                NavSection.SETTINGS -> AccountSettingsScreen(repository = repository)
            }
        }
    }
}

@Composable
private fun TvNavigationRail(
    selected: NavSection,
    isLoggedIn: Boolean,
    nickname: String,
    onSelect: (NavSection) -> Unit,
) {
    Column(
        modifier = Modifier
            .width(184.dp)
            .fillMaxHeight()
            .background(AniColors.BgSurface)
            .border(1.dp, AniColors.BorderSubtle)
            .padding(horizontal = 14.dp, vertical = 22.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // App Brand Header
            Row(
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(AniColors.AccentCoral),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column {
                    Text("AniStation", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, color = Color.White)
                    Text("TV Edition", fontSize = 10.sp, color = AniColors.AccentCoral, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(14.dp))

            NavSection.entries.forEach { item ->
                NavRailItem(
                    section = item,
                    selected = item == selected,
                    onClick = { onSelect(item) },
                )
            }
        }

        // Bottom account status indicator
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(AniColors.BgCard)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(if (isLoggedIn) AniColors.AccentEmerald else AniColors.TextMuted),
            )
            Text(
                text = if (isLoggedIn) nickname else "Гость",
                fontSize = 12.sp,
                color = if (isLoggedIn) Color.White else AniColors.TextSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun NavRailItem(
    section: NavSection,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val bg by animateColorAsState(
        targetValue = when {
            focused -> Color.White
            selected -> AniColors.AccentCoralSoft
            else -> Color.Transparent
        },
        animationSpec = tween(120),
        label = "navBg",
    )
    val contentColor = when {
        focused -> AniColors.BgObsidian
        selected -> AniColors.AccentCoral
        else -> AniColors.TextSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(
                width = if (focused || selected) 1.5.dp else 0.dp,
                color = when {
                    focused -> Color.White
                    selected -> AniColors.AccentCoral
                    else -> Color.Transparent
                },
                shape = RoundedCornerShape(12.dp),
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = section.icon,
            contentDescription = section.label,
            tint = contentColor,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = section.label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
        )
    }
}
