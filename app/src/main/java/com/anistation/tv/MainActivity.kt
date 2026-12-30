package com.anistation.tv

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.player.AnimePlayerScreen
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.ui.navigation.NavigationStateStore
import com.anistation.tv.ui.navigation.SettingsTabSelection
import com.anistation.tv.ui.screens.AccountSettingsScreen
import com.anistation.tv.ui.screens.CatalogScreen
import com.anistation.tv.ui.screens.DetailsScreen
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.screens.LibraryScreen
import com.anistation.tv.ui.screens.ScheduleScreen
import com.anistation.tv.ui.screens.SearchScreen
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private enum class NavSection(val label: String, val icon: ImageVector) {
    HOME("Главная", Icons.Rounded.Home),
    SEARCH("Поиск", Icons.Rounded.Search),
    LIBRARY("Моё", Icons.Rounded.Bookmark),
    CATALOG("Каталог", Icons.Rounded.Explore),
    SCHEDULE("Расписание", Icons.Rounded.CalendarMonth),
    SETTINGS("Настройки", Icons.Rounded.Settings),
}

internal data class AnimeRoute(val providerId: String, val animeId: String)

class MainActivity : ComponentActivity() {
    private val pendingDeepLink = MutableStateFlow<AnimeRoute?>(null)
    private val pendingSearchQuery = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }
        val repository = (application as AniStationApp).repository
        setContent {
            AniStationTheme {
                AniStationRoot(
                    repository = repository,
                    deepLinkFlow = pendingDeepLink.asStateFlow(),
                    onConsumeDeepLink = { pendingDeepLink.value = null },
                    searchQueryFlow = pendingSearchQuery.asStateFlow(),
                    onConsumeSearchQuery = { pendingSearchQuery.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val deepLinkUri = intent?.data
            ?.takeIf { it.scheme == "anistation" && it.host == "anime" }
        if (deepLinkUri != null) {
            val segments = deepLinkUri.pathSegments
            if (segments.size >= 2) {
                val providerId = segments[0].trim()
                val animeId = segments[1].trim()
                if (providerId.isNotEmpty() && animeId.isNotEmpty()) {
                    pendingDeepLink.value = AnimeRoute(providerId = providerId, animeId = animeId)
                    return
                }
            }
        }

        if (intent?.action == Intent.ACTION_SEARCH) {
            val query = intent.getStringExtra(SearchManager.QUERY)?.trim()?.takeIf { it.isNotEmpty() }
            if (query != null) {
                pendingSearchQuery.value = query
            }
        }
    }
}

@Composable
internal fun AniStationRoot(
    repository: AnimeRepository,
    deepLinkFlow: StateFlow<AnimeRoute?>,
    onConsumeDeepLink: () -> Unit,
    searchQueryFlow: StateFlow<String?> = remember { MutableStateFlow(null) },
    onConsumeSearchQuery: () -> Unit = {},
) {
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val pendingDeepLink by deepLinkFlow.collectAsState()
    val pendingSearchQuery by searchQueryFlow.collectAsState()
    var externalSearchQuery by remember { mutableStateOf("") }
    val availableUpdate = remember(settings.cachedUpdateJson) {
        settings.cachedAvailableUpdate(BuildConfig.VERSION_NAME)
    }
    val hasUpdateBadge = availableUpdate != null

    val lifecycleOwner = LocalLifecycleOwner.current
    val updateCheckScope = rememberCoroutineScope()

    LaunchedEffect(settings.autoCheckUpdates) {
        if (!settings.autoCheckUpdates) return@LaunchedEffect
        repository.checkAppUpdateIfDue(BuildConfig.VERSION_NAME)
        while (isActive) {
            delay(GitHubUpdateChecker.AUTO_CHECK_INTERVAL_MS)
            repository.checkAppUpdateIfDue(BuildConfig.VERSION_NAME)
        }
    }

    DisposableEffect(lifecycleOwner, settings.autoCheckUpdates) {
        if (!settings.autoCheckUpdates) {
            return@DisposableEffect onDispose {}
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                updateCheckScope.launch {
                    repository.checkAppUpdateIfDue(BuildConfig.VERSION_NAME)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val navState = remember { NavigationStateStore() }
    var activeNav by remember { mutableStateOf(NavSection.HOME) }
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

    LaunchedEffect(pendingDeepLink) {
        val route = pendingDeepLink ?: return@LaunchedEffect
        activePlayback = null
        openAnime(route.providerId, route.animeId)
        onConsumeDeepLink()
    }

    LaunchedEffect(pendingSearchQuery) {
        val query = pendingSearchQuery?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        activePlayback = null
        animeBackStack.clear()
        externalSearchQuery = query
        activeNav = NavSection.SEARCH
        onConsumeSearchQuery()
    }

    val playback = activePlayback
    val animeRoute = animeBackStack.lastOrNull()

    BackHandler(enabled = playback == null && animeRoute == null && activeNav != NavSection.HOME) {
        activeNav = NavSection.HOME
    }

    // Render only the active top layer so TV D-pad focus can NEVER leak into obscured layers
    // and ExoPlayer gets full GPU resources, while NavigationStateStore preserves 100% of
    // tab filters, loaded lists, scroll offsets, and focus keys across Back navigation.
    when {
        playback != null -> {
            AnimePlayerScreen(
                request = playback,
                repository = repository,
                onClose = { activePlayback = null },
            )
        }

        animeRoute != null -> {
            key(animeRoute) {
                DetailsScreen(
                    providerId = animeRoute.providerId,
                    animeId = animeRoute.animeId,
                    repository = repository,
                    onBack = ::popAnime,
                    onPlay = { req -> activePlayback = req },
                    onOpenAnime = ::openAnime,
                    savedState = navState.detailsStateFor(animeRoute.providerId, animeRoute.animeId),
                    isTopLayer = true,
                )
            }
        }

        else -> {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AniColors.BgObsidian),
            ) {
                TvNavigationRail(
                    selected = activeNav,
                    profileName = settings.activeProfile.name,
                    isLoggedIn = settings.yummyAccount.isLoggedIn,
                    nickname = settings.yummyAccount.nickname,
                    hasUpdateBadge = hasUpdateBadge,
                    onSelect = { target ->
                        if (target == NavSection.SETTINGS && hasUpdateBadge && activeNav != NavSection.SETTINGS) {
                            navState.settings.selectedTab = SettingsTabSelection.UPDATES
                            navState.settings.focusDownloadUpdateOnEnter = true
                        }
                        activeNav = target
                    },
                    onOpenProfileSettings = {
                        navState.settings.selectedTab = SettingsTabSelection.ACCOUNT
                        activeNav = NavSection.SETTINGS
                    },
                )

                fun openNetworkSettings() {
                    navState.settings.selectedTab = SettingsTabSelection.NETWORK
                    activeNav = NavSection.SETTINGS
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    when (activeNav) {
                        NavSection.HOME -> HomeScreen(
                            repository = repository,
                            state = navState.home,
                            isTopLayer = true,
                            onOpenAnime = ::openAnime,
                            onPlay = { req -> activePlayback = req },
                            onOpenSearch = { activeNav = NavSection.SEARCH },
                            onOpenSettings = ::openNetworkSettings,
                        )

                        NavSection.SEARCH -> SearchScreen(
                            repository = repository,
                            state = navState.search,
                            isTopLayer = true,
                            initialQuery = externalSearchQuery,
                            onOpenAnime = ::openAnime,
                            onOpenSettings = ::openNetworkSettings,
                        )

                        NavSection.LIBRARY -> LibraryScreen(
                            repository = repository,
                            state = navState.library,
                            isTopLayer = true,
                            onOpenAnime = ::openAnime,
                        )

                        NavSection.CATALOG -> CatalogScreen(
                            repository = repository,
                            state = navState.catalog,
                            isTopLayer = true,
                            onOpenAnime = ::openAnime,
                            onOpenSettings = ::openNetworkSettings,
                        )

                        NavSection.SCHEDULE -> ScheduleScreen(
                            repository = repository,
                            state = navState.schedule,
                            isTopLayer = true,
                            onOpenAnime = ::openAnime,
                        )

                        NavSection.SETTINGS -> AccountSettingsScreen(
                            repository = repository,
                            state = navState.settings,
                            initialAvailableUpdate = availableUpdate,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TvNavigationRail(
    selected: NavSection,
    profileName: String,
    isLoggedIn: Boolean,
    nickname: String,
    hasUpdateBadge: Boolean,
    onSelect: (NavSection) -> Unit,
    onOpenProfileSettings: () -> Unit,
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
                    showBadge = item == NavSection.SETTINGS && hasUpdateBadge,
                    onClick = { onSelect(item) },
                )
            }
        }

        // Bottom active profile & YummyAnime sync status pill (clickable -> Account tab)
        RailProfilePill(
            profileName = profileName,
            isLoggedIn = isLoggedIn,
            nickname = nickname,
            selected = false,
            onClick = onOpenProfileSettings,
        )
    }
}

@Composable
private fun RailProfilePill(
    profileName: String,
    isLoggedIn: Boolean,
    nickname: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.035f else 1f, tween(120), label = "profilePillScale")

    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val titleColor = Color.White
    val subColor = when {
        focused -> Color.White.copy(alpha = 0.88f)
        isLoggedIn -> AniColors.AccentEmerald
        else -> AniColors.TextSecondary
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    Column(
        modifier = Modifier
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
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = if (focused) Color.White else AniColors.FocusCoralEnd,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = profileName,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(
                        when {
                            focused -> Color.White
                            isLoggedIn -> AniColors.AccentEmerald
                            else -> AniColors.TextMuted
                        },
                    ),
            )
            Text(
                text = if (isLoggedIn) "Yummy: $nickname" else "Yummy: гость",
                fontSize = 10.sp,
                fontWeight = if (isLoggedIn || focused) FontWeight.SemiBold else FontWeight.Normal,
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun NavRailItem(
    section: NavSection,
    selected: Boolean,
    showBadge: Boolean = false,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.035f else 1f, tween(120), label = "navScale")

    val idleBg = if (selected) AniColors.GlassSurface else Color.Transparent
    val iconColor = when {
        focused -> Color.White
        selected -> AniColors.FocusCoralEnd
        else -> AniColors.TextSecondary
    }
    val textColor = when {
        focused -> Color.White
        selected -> Color.White
        else -> AniColors.TextSecondary
    }

    Row(
        modifier = Modifier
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
            .border(
                width = 1.5.dp,
                color = if (focused) Color.White.copy(alpha = 0.25f) else Color.Transparent,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = section.icon,
            contentDescription = section.label,
            tint = iconColor,
            modifier = Modifier.size(21.dp),
        )
        Text(
            text = section.label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showBadge) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .testTag("nav_settings_update_badge")
                    .clip(CircleShape)
                    .background(if (focused) Color.White else AniColors.AccentEmerald),
            )
        }
    }
}
