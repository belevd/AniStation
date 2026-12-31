package com.anistation.tv

import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.YummySyncLogic
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.perf.StartupPerformanceTracker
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
import com.anistation.tv.ui.screens.ScreensaverLogic
import com.anistation.tv.ui.screens.ScreensaverOverlay
import com.anistation.tv.ui.screens.ScreensaverSlide
import com.anistation.tv.ui.screens.ScreensaverSourceMode
import com.anistation.tv.ui.screens.SearchScreen
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

private val RailBrandShape = RoundedCornerShape(10.dp)
private val RailItemShape = RoundedCornerShape(12.dp)
private val RailCollapsedWidth = 72.dp
private val RailExpandedWidth = 224.dp
private val RailScrimBrush = Brush.horizontalGradient(
    colors = listOf(
        Color(0xD9090B12),
        Color(0x88090B12),
        Color.Transparent,
    ),
)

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
    private val userActivitySeq = MutableStateFlow(0L)
    private val hasActivityWindowFocus = MutableStateFlow(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        StartupPerformanceTracker.markActivityCreate()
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
                    onReportFullyDrawn = {
                        if (StartupPerformanceTracker.markFirstContentShown()) {
                            runCatching { reportFullyDrawn() }
                        }
                    },
                    userActivitySeqFlow = userActivitySeq.asStateFlow(),
                    onRecordUserActivity = { userActivitySeq.value += 1L },
                    hasWindowFocusFlow = hasActivityWindowFocus.asStateFlow(),
                )
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            userActivitySeq.value += 1L
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        userActivitySeq.value += 1L
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        hasActivityWindowFocus.value = hasFocus
        if (hasFocus) {
            userActivitySeq.value += 1L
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
    onReportFullyDrawn: () -> Unit = {},
    userActivitySeqFlow: StateFlow<Long> = remember { MutableStateFlow(0L) },
    onRecordUserActivity: () -> Unit = {},
    hasWindowFocusFlow: StateFlow<Boolean> = remember { MutableStateFlow(true) },
    screensaverIdleTimeoutOverrideMs: Long? = null,
) {
    val settingsLoaded by repository.settingsFlow.collectAsState(initial = null)
    val settings = settingsLoaded ?: AppSettings()
    val pendingDeepLink by deepLinkFlow.collectAsState()
    val pendingSearchQuery by searchQueryFlow.collectAsState()
    val hasWindowFocus by hasWindowFocusFlow.collectAsState()
    var externalSearchQuery by remember { mutableStateOf("") }
    var isAppResumed by remember { mutableStateOf(true) }
    var isScreensaverActive by remember { mutableStateOf(false) }
    var screensaverSlides by remember { mutableStateOf<List<ScreensaverSlide>>(emptyList()) }
    var isPreparingScreensaver by remember { mutableStateOf(false) }
    val availableUpdate = remember(settings.cachedUpdateJson) {
        settings.cachedAvailableUpdate(BuildConfig.VERSION_NAME)
    }
    val hasUpdateBadge = availableUpdate != null

    val lifecycleOwner = LocalLifecycleOwner.current
    val updateCheckScope = rememberCoroutineScope()

    val navState = remember { NavigationStateStore() }
    var activeNav by remember { mutableStateOf(NavSection.HOME) }
    val animeBackStack = remember { mutableStateListOf<AnimeRoute>() }
    var activePlayback by remember { mutableStateOf<PlaybackRequest?>(null) }
    val railRequesters = remember { NavSection.entries.associateWith { FocusRequester() } }
    val isRailFocusedState = remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isAppResumed = true
                    onRecordUserActivity()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    isAppResumed = false
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Defer silent update checks until Home finishes its first render (or 2.5s cap) so GitHub
    // requests never contend with cold-start Home catalog fetches or initial Compose frames.
    LaunchedEffect(settingsLoaded != null, settings.autoCheckUpdates) {
        if (settingsLoaded == null || !settings.autoCheckUpdates) return@LaunchedEffect
        withTimeoutOrNull(2_500L) {
            snapshotFlow { navState.home.hasLoadedOnce }.first { it }
        }
        delay(600L)
        repository.checkAppUpdateIfDue(BuildConfig.VERSION_NAME)
        while (isActive) {
            delay(GitHubUpdateChecker.AUTO_CHECK_INTERVAL_MS)
            repository.checkAppUpdateIfDue(BuildConfig.VERSION_NAME)
        }
    }

    DisposableEffect(lifecycleOwner, settingsLoaded != null, settings.autoCheckUpdates) {
        if (settingsLoaded == null || !settings.autoCheckUpdates) {
            return@DisposableEffect onDispose {}
        }
        var ignoreInitialStart = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                if (ignoreInitialStart) {
                    ignoreInitialStart = false
                    return@LifecycleEventObserver
                }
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

    // Defer bidirectional YummyAnime cloud sync until after initial Home content is visible
    // so multi-endpoint sync & Room writes never stall cold startup.
    LaunchedEffect(
        settingsLoaded != null,
        settings.yummyAccount.isLoggedIn,
        settings.yummyAutoSyncEnabled,
        settings.activeProfileId,
    ) {
        if (settingsLoaded == null || !settings.yummyAccount.isLoggedIn || !settings.yummyAutoSyncEnabled) {
            return@LaunchedEffect
        }
        withTimeoutOrNull(4_000L) {
            snapshotFlow { navState.home.hasLoadedOnce }.first { it }
        }
        delay(1_500L)
        repository.syncYummyIfDue()
        while (isActive) {
            delay(YummySyncLogic.AUTO_SYNC_INTERVAL_MS)
            repository.syncYummyIfDue()
        }
    }

    DisposableEffect(
        lifecycleOwner,
        settingsLoaded != null,
        settings.yummyAccount.isLoggedIn,
        settings.yummyAutoSyncEnabled,
        settings.activeProfileId,
    ) {
        if (settingsLoaded == null || !settings.yummyAccount.isLoggedIn || !settings.yummyAutoSyncEnabled) {
            return@DisposableEffect onDispose {}
        }
        var ignoreInitialStart = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                if (ignoreInitialStart) {
                    ignoreInitialStart = false
                    return@LifecycleEventObserver
                }
                updateCheckScope.launch {
                    repository.syncYummyIfDue()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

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
        isScreensaverActive = false
        activePlayback = null
        openAnime(route.providerId, route.animeId)
        onConsumeDeepLink()
    }

    LaunchedEffect(pendingSearchQuery) {
        val query = pendingSearchQuery?.trim()?.takeIf { it.isNotEmpty() } ?: return@LaunchedEffect
        isScreensaverActive = false
        activePlayback = null
        animeBackStack.clear()
        externalSearchQuery = query
        activeNav = NavSection.SEARCH
        onConsumeSearchQuery()
    }

    val playback = activePlayback
    val animeRoute = animeBackStack.lastOrNull()
    val isSettingsActive = animeRoute == null && activeNav == NavSection.SETTINGS

    suspend fun prepareAndShowScreensaver(forcePreview: Boolean) {
        if (isPreparingScreensaver) return
        val activitySnapshot = userActivitySeqFlow.value
        isPreparingScreensaver = true
        try {
            val sections = navState.home.sections.ifEmpty {
                runCatching { repository.loadUnifiedHomeSections() }.getOrDefault(emptyList())
            }
            val recommendations = navState.home.cachedRecommendations.ifEmpty {
                runCatching { repository.recommendationsFlow.first() }.getOrDefault(emptyList())
            }
            val continueWatching = navState.home.cachedContinueWatching.ifEmpty {
                runCatching { repository.continueWatchingFlow.first() }.getOrDefault(emptyList())
            }
            val allWatchStates = runCatching { repository.allWatchStatesFlow.first() }.getOrDefault(emptyList())
            val allLibrary = runCatching { repository.allLibraryFlow.first() }.getOrDefault(emptyList())
            val canonicalMap = runCatching { repository.canonicalByProviderKeyFlow.first() }.getOrDefault(emptyMap())
            val mode = ScreensaverSourceMode.fromStored(settings.screensaverSourceMode)

            // Build preliminary pool to know which items need 16:9 screenshot enrichment
            val preliminary = ScreensaverLogic.buildSlidePool(
                mode = mode,
                sections = sections,
                recommendations = recommendations,
                continueWatching = continueWatching,
                allWatchStates = allWatchStates,
                allLibrary = allLibrary,
                canonicalByProviderKey = canonicalMap,
                maxSlides = 30,
            )
            val extraScreenshots = runCatching {
                repository.fetchScreensaverScreenshots(
                    items = preliminary.map { it.item },
                    canonicalByProviderKey = canonicalMap,
                )
            }.getOrDefault(emptyMap())

            if (!forcePreview) {
                val stillEligible = userActivitySeqFlow.value == activitySnapshot &&
                    ScreensaverLogic.shouldRunIdleTimer(
                        timeoutMinutes = settings.screensaverTimeoutMinutes,
                        isAppResumed = isAppResumed,
                        hasWindowFocus = hasWindowFocusFlow.value,
                        isScreensaverActive = isScreensaverActive,
                        isPlayerActive = activePlayback != null,
                        isSettingsActive = animeBackStack.lastOrNull() == null && activeNav == NavSection.SETTINGS,
                    )
                if (!stillEligible) return
            }

            val enrichedSlides = ScreensaverLogic.buildSlidePool(
                mode = mode,
                sections = sections,
                recommendations = recommendations,
                continueWatching = continueWatching,
                allWatchStates = allWatchStates,
                allLibrary = allLibrary,
                canonicalByProviderKey = canonicalMap,
                extraScreenshotsByKey = extraScreenshots,
            )
            screensaverSlides = enrichedSlides
            isScreensaverActive = true
        } finally {
            isPreparingScreensaver = false
        }
    }

    // Observe userActivitySeqFlow via collectLatest instead of collectAsState so every D-pad
    // press resets the idle timer without recomposing AniStationRoot.
    LaunchedEffect(
        userActivitySeqFlow,
        settings.screensaverTimeoutMinutes,
        isAppResumed,
        hasWindowFocus,
        isScreensaverActive,
        playback != null,
        isSettingsActive,
        screensaverIdleTimeoutOverrideMs,
    ) {
        val eligible = ScreensaverLogic.shouldRunIdleTimer(
            timeoutMinutes = settings.screensaverTimeoutMinutes,
            isAppResumed = isAppResumed,
            hasWindowFocus = hasWindowFocus,
            isScreensaverActive = isScreensaverActive,
            isPlayerActive = playback != null,
            isSettingsActive = isSettingsActive,
        )
        if (!eligible) return@LaunchedEffect

        val delayMs = screensaverIdleTimeoutOverrideMs
            ?: (ScreensaverLogic.sanitizeTimeoutMinutes(settings.screensaverTimeoutMinutes) * 60_000L)
        userActivitySeqFlow.collectLatest {
            delay(delayMs.coerceAtLeast(100L))
            prepareAndShowScreensaver(forcePreview = false)
        }
    }

    BackHandler(enabled = !isScreensaverActive && playback == null && animeRoute == null && activeNav != NavSection.HOME) {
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
                onClose = {
                    activePlayback = null
                    onRecordUserActivity()
                },
            )
        }

        isScreensaverActive -> {
            ScreensaverOverlay(
                slides = screensaverSlides,
                showClock = settings.screensaverShowClock,
                onOpenAnime = { providerId, animeId ->
                    isScreensaverActive = false
                    onRecordUserActivity()
                    openAnime(providerId, animeId)
                },
                onDismiss = {
                    isScreensaverActive = false
                    onRecordUserActivity()
                },
            )
        }

        animeRoute != null -> {
            val protectedKeys = animeBackStack.map { "${it.providerId}:${it.animeId}" }.toSet()
            key(animeRoute) {
                DetailsScreen(
                    providerId = animeRoute.providerId,
                    animeId = animeRoute.animeId,
                    repository = repository,
                    onBack = ::popAnime,
                    onPlay = { req -> activePlayback = req },
                    onOpenAnime = ::openAnime,
                    savedState = navState.detailsStateFor(
                        providerId = animeRoute.providerId,
                        animeId = animeRoute.animeId,
                        protectedKeys = protectedKeys,
                    ),
                    isTopLayer = true,
                )
            }
        }

        else -> {
            fun openNetworkSettings() {
                navState.settings.selectedTab = SettingsTabSelection.NETWORK
                activeNav = NavSection.SETTINGS
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(AniColors.BgObsidian),
            ) {
                // Layer 1: Content with permanent collapsed-rail inset so content NEVER shifts on rail expansion.
                // Direct switch (no Crossfade double-rendering) eliminates two-screen alpha blending jank on TV.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(start = RailCollapsedWidth),
                ) {
                    when (activeNav) {
                        NavSection.HOME -> HomeScreen(
                            repository = repository,
                            state = navState.home,
                            isTopLayer = true,
                            autoFocusHeroOnFirstLoad = true,
                            onFirstContentReady = onReportFullyDrawn,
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
                            onConsumeInitialQuery = { externalSearchQuery = "" },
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
                            onOpenSettings = { activeNav = NavSection.SETTINGS },
                        )

                        NavSection.SETTINGS -> AccountSettingsScreen(
                            repository = repository,
                            state = navState.settings,
                            initialAvailableUpdate = availableUpdate,
                            onLaunchScreensaverPreview = {
                                updateCheckScope.launch {
                                    prepareAndShowScreensaver(forcePreview = true)
                                }
                            },
                        )
                    }
                }

                // Layers 2 & 3 isolated into their own composable scope so rail focus/expansion
                // never recomposes the main content screen.
                TvNavigationRailOverlay(
                    selected = activeNav,
                    isRailFocusedState = isRailFocusedState,
                    enableHomeBackToRail = !isScreensaverActive && activeNav == NavSection.HOME,
                    profileName = settings.activeProfile.name,
                    isLoggedIn = settings.yummyAccount.isLoggedIn,
                    nickname = settings.yummyAccount.nickname,
                    hasUpdateBadge = hasUpdateBadge,
                    isAccountSelected = activeNav == NavSection.SETTINGS &&
                        navState.settings.selectedTab == SettingsTabSelection.ACCOUNT,
                    railRequesters = railRequesters,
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
            }
        }
    }
}

@Composable
private fun TvNavigationRailOverlay(
    selected: NavSection,
    isRailFocusedState: androidx.compose.runtime.MutableState<Boolean>,
    enableHomeBackToRail: Boolean,
    profileName: String,
    isLoggedIn: Boolean,
    nickname: String,
    hasUpdateBadge: Boolean,
    isAccountSelected: Boolean,
    railRequesters: Map<NavSection, FocusRequester>,
    onSelect: (NavSection) -> Unit,
    onOpenProfileSettings: () -> Unit,
) {
    val isExpanded = isRailFocusedState.value
    BackHandler(enabled = enableHomeBackToRail && !isExpanded) {
        runCatching { railRequesters[NavSection.HOME]?.requestFocus() }
    }
    val railExpandProgressState = animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        animationSpec = tween(160),
        label = "railExpandProgress",
    )

    Box(modifier = Modifier.fillMaxSize()) {
        // Layer 2: Non-interactive cinema gradient scrim behind/beside the expanded floating rail
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .width(360.dp)
                .zIndex(1f)
                .graphicsLayer { alpha = railExpandProgressState.value }
                .background(RailScrimBrush),
        )

        // Layer 3: Floating glass overlay navigation rail
        TvNavigationRail(
            selected = selected,
            expandProgressState = railExpandProgressState,
            profileName = profileName,
            isLoggedIn = isLoggedIn,
            nickname = nickname,
            hasUpdateBadge = hasUpdateBadge,
            isAccountSelected = isAccountSelected,
            railRequesters = railRequesters,
            onRailFocusChanged = { isRailFocusedState.value = it },
            onSelect = onSelect,
            onOpenProfileSettings = onOpenProfileSettings,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .zIndex(2f),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TvNavigationRail(
    selected: NavSection,
    expandProgressState: State<Float>,
    profileName: String,
    isLoggedIn: Boolean,
    nickname: String,
    hasUpdateBadge: Boolean,
    isAccountSelected: Boolean,
    railRequesters: Map<NavSection, FocusRequester> = remember { NavSection.entries.associateWith { FocusRequester() } },
    onRailFocusChanged: (Boolean) -> Unit = {},
    onSelect: (NavSection) -> Unit,
    onOpenProfileSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(Unit) {
        onDispose { onRailFocusChanged(false) }
    }

    val density = LocalDensity.current
    val collapsedWidthPx = remember(density) { with(density) { RailCollapsedWidth.roundToPx() } }
    val expandedWidthPx = remember(density) { with(density) { RailExpandedWidth.roundToPx() } }

    Column(
        modifier = modifier
            .layout { measurable, constraints ->
                val currentWidthPx = (
                    collapsedWidthPx + ((expandedWidthPx - collapsedWidthPx) * expandProgressState.value)
                    ).roundToInt().coerceIn(collapsedWidthPx, expandedWidthPx)
                val placeable = measurable.measure(
                    constraints.copy(minWidth = currentWidthPx, maxWidth = currentWidthPx),
                )
                layout(currentWidthPx, placeable.height) {
                    placeable.placeRelative(0, 0)
                }
            }
            .fillMaxHeight()
            .background(AniColors.RailOverlayScrim)
            .drawBehind {
                val strokeWidth = 1.dp.toPx()
                val x = size.width - strokeWidth / 2f
                drawLine(
                    color = AniColors.GlassBorder,
                    start = Offset(x, 0f),
                    end = Offset(x, size.height),
                    strokeWidth = strokeWidth,
                )
            }
            .onFocusChanged { onRailFocusChanged(it.hasFocus) }
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Left) {
                        railRequesters[selected] ?: FocusRequester.Default
                    } else {
                        FocusRequester.Default
                    }
                }
            }
            .focusGroup()
            .padding(horizontal = 12.dp, vertical = 22.dp),
    ) {
        // App Brand Header — icon stays dead-center at 72.dp and never shifts when expanding
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 7.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RailBrandShape)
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
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clipToBounds()
                    .padding(start = 10.dp, end = 6.dp)
                    .graphicsLayer { alpha = expandProgressState.value },
            ) {
                Text(
                    text = "AniStation",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp,
                    color = Color.White,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "TV Edition",
                    fontSize = 10.sp,
                    color = AniColors.AccentCoral,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NavSection.entries.forEach { item ->
                NavRailItem(
                    section = item,
                    selected = item == selected,
                    showBadge = item == NavSection.SETTINGS && hasUpdateBadge,
                    labelAlphaState = expandProgressState,
                    focusRequester = railRequesters.getValue(item),
                    onClick = { onSelect(item) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Bottom active profile & YummyAnime sync status pill (clickable -> Account tab)
        RailProfilePill(
            profileName = profileName,
            isLoggedIn = isLoggedIn,
            nickname = nickname,
            selected = selected == NavSection.SETTINGS && isAccountSelected,
            labelAlphaState = expandProgressState,
            onClick = onOpenProfileSettings,
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RailProfilePill(
    profileName: String,
    isLoggedIn: Boolean,
    nickname: String,
    selected: Boolean,
    labelAlphaState: State<Float>,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.035f else 1f, tween(120), label = "profilePillScale")

    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val titleColor = Color.White
    val subColor = when {
        focused -> Color.White
        isLoggedIn -> AniColors.AccentEmerald
        else -> AniColors.TextSecondary
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }
    val personIconTint = when {
        focused -> Color.White
        selected -> AniColors.FocusCoralEnd
        else -> AniColors.TextSecondary
    }
    val statusDotColor = when {
        focused -> Color.White
        isLoggedIn -> AniColors.AccentEmerald
        else -> AniColors.TextMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusProperties { left = FocusRequester.Cancel }
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RailItemShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RailItemShape)
                } else {
                    Modifier.background(idleBg, RailItemShape)
                },
            )
            .border(1.5.dp, borderColor, RailItemShape)
            .padding(start = 9.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Compact avatar circle + sync dot (stays dead-center when collapsed at 72.dp)
        Box(modifier = Modifier.size(30.dp)) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .align(Alignment.Center)
                    .clip(CircleShape)
                    .background(if (focused) Color.White.copy(alpha = 0.22f) else AniColors.ElevatedGlass),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Person,
                    contentDescription = null,
                    tint = personIconTint,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(AniColors.BgSurface)
                    .padding(1.5.dp)
                    .clip(CircleShape)
                    .background(statusDotColor),
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .clipToBounds()
                .padding(start = 10.dp, end = 10.dp)
                .graphicsLayer { alpha = labelAlphaState.value },
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = profileName,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isLoggedIn) "Yummy: $nickname" else "Yummy: гость",
                fontSize = 10.sp,
                fontWeight = if (isLoggedIn || focused) FontWeight.SemiBold else FontWeight.Normal,
                color = subColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun NavRailItem(
    section: NavSection,
    selected: Boolean,
    showBadge: Boolean = false,
    labelAlphaState: State<Float>,
    focusRequester: FocusRequester,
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
            .focusRequester(focusRequester)
            .focusProperties { left = FocusRequester.Cancel }
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RailItemShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RailItemShape)
                } else {
                    Modifier.background(idleBg, RailItemShape)
                },
            )
            .border(
                width = 1.5.dp,
                color = if (focused) Color.White.copy(alpha = 0.25f) else Color.Transparent,
                shape = RailItemShape,
            )
            .padding(start = 12.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = section.icon,
                contentDescription = section.label,
                tint = iconColor,
                modifier = Modifier.size(21.dp),
            )
            if (showBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(8.dp)
                        .testTag("nav_settings_update_badge")
                        .clip(CircleShape)
                        .background(if (focused) Color.White else AniColors.AccentEmerald),
                )
            }
        }
        // Keep label always composed for test/accessibility lookup while smoothly fading in on expand
        Box(
            modifier = Modifier
                .weight(1f)
                .clipToBounds()
                .padding(start = 12.dp, end = 12.dp)
                .graphicsLayer { alpha = labelAlphaState.value },
        ) {
            Text(
                text = section.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                color = textColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
