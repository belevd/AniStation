package com.anistation.tv.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.recommendation.RecommendationItem
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.player.PlayerLogic
import com.anistation.tv.ui.components.AnimeCoverImage
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.ContinueWatchingCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.consumeStaleSelectKeyEvents
import com.anistation.tv.ui.components.providerBadgeColor
import com.anistation.tv.ui.components.providerShortName
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val HeroCardShape = RoundedCornerShape(22.dp)
private val HeroHorizontalGradient = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xF5090B12),
        0.55f to Color(0xD8090B12),
        0.84f to Color(0x55090B12),
        1.0f to Color(0x22090B12),
    ),
)
private val HeroVerticalGradient = Brush.verticalGradient(
    colors = listOf(Color.Transparent, Color(0xCC090B12)),
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun HomeScreen(
    repository: AnimeRepository,
    state: HomeTabState,
    isTopLayer: Boolean = true,
    autoFocusHeroOnFirstLoad: Boolean = false,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onPlay: (PlaybackRequest) -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val inputModeManager = LocalInputModeManager.current
    val settingsLoaded by repository.settingsFlow.collectAsState(initial = null)
    val settings = settingsLoaded ?: AppSettings()
    val continueWatchingEmitted by repository.continueWatchingFlow.collectAsState(initial = null)
    val allWatchStates by repository.allWatchStatesFlow.collectAsState(initial = emptyList())
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())
    val recommendationsEmitted by repository.recommendationsFlow.collectAsState(initial = null)

    val loadedSettings = settingsLoaded
    val profileMismatch = loadedSettings != null &&
        state.cachedProfileId != null &&
        loadedSettings.activeProfileId != state.cachedProfileId

    LaunchedEffect(settingsLoaded?.activeProfileId) {
        val activeId = settingsLoaded?.activeProfileId ?: return@LaunchedEffect
        if (state.cachedProfileId != null && state.cachedProfileId != activeId) {
            state.cachedContinueWatching = emptyList()
            state.cachedRecommendations = emptyList()
        }
        state.cachedProfileId = activeId
    }

    LaunchedEffect(continueWatchingEmitted) {
        continueWatchingEmitted?.let { state.cachedContinueWatching = it }
    }

    LaunchedEffect(recommendationsEmitted) {
        recommendationsEmitted?.let { state.cachedRecommendations = it }
    }

    val continueWatching = continueWatchingEmitted ?: if (profileMismatch) emptyList() else state.cachedContinueWatching
    val recommendations = recommendationsEmitted ?: if (profileMismatch) emptyList() else state.cachedRecommendations

    val libraryByKey = remember(allLibrary, canonicalMap) {
        LibraryLogic.indexLibraryByCanonicalOrKey(allLibrary, canonicalMap)
    }

    val visibleContinue = remember(continueWatching, state.selectedProviderFilter) {
        val filter = state.selectedProviderFilter
        val filtered = if (filter == null) continueWatching else continueWatching.filter { it.providerId == filter }
        filtered.distinctBy { it.compositeKey }
    }

    val uniqueRecommendations = remember(recommendations) {
        recommendations.distinctBy { it.canonicalId }
    }

    val computedSlides = remember(
        state.selectedProviderFilter,
        continueWatching,
        allWatchStates,
        allLibrary,
        state.sections,
        canonicalMap,
        uniqueRecommendations,
    ) {
        HomeHeroLogic.buildHeroSlides(
            selectedProviderFilter = state.selectedProviderFilter,
            continueWatching = continueWatching,
            allWatchStates = allWatchStates,
            allLibrary = allLibrary,
            sections = state.sections,
            canonicalByProviderKey = canonicalMap,
            personalRecommendations = uniqueRecommendations.map { it.item },
        )
    }

    LaunchedEffect(state.selectedProviderFilter, settings.enabledProviders) {
        state.heroSlideIndex = 0
    }

    LaunchedEffect(computedSlides) {
        if (state.heroSlides != computedSlides) {
            state.heroSlides = computedSlides
        }
        if (computedSlides.isEmpty()) {
            if (state.heroSlideIndex != 0) state.heroSlideIndex = 0
            if (state.heroItem != null) state.heroItem = null
        } else {
            val safeIdx = state.heroSlideIndex.coerceIn(0, computedSlides.lastIndex)
            if (safeIdx != state.heroSlideIndex) {
                state.heroSlideIndex = safeIdx
            }
            val targetItem = computedSlides[safeIdx].item
            if (state.heroItem != targetItem) {
                state.heroItem = targetItem
            }
        }
    }

    var reloadJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }
    var heroHasFocus by remember { mutableStateOf(false) }
    var hasAutoFocusedHero by remember { mutableStateOf(false) }
    var isLaunchingHeroEpisode by remember { mutableStateOf(false) }
    var cwActionEntry by remember { mutableStateOf<AnimeWatchStateEntity?>(null) }
    var recActionItem by remember { mutableStateOf<RecommendationItem?>(null) }
    var pendingFocusKeyAfterDialog by remember { mutableStateOf<String?>(null) }
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    fun isFocusKeyAttached(key: String): Boolean {
        val visibleRows = state.listState.layoutInfo.visibleItemsInfo
        return when {
            key == "hero:watch" -> visibleRows.any { it.key == "hero" } && (computedSlides.isNotEmpty() || !state.isLoading)
            key.startsWith("cw:") -> {
                val itemKey = key.removePrefix("cw:")
                visibleRows.any { it.key == "continue_watching" } &&
                    state.rowStateFor("continue_watching").layoutInfo.visibleItemsInfo.any { it.key == itemKey }
            }
            key.startsWith("rec:") -> {
                visibleRows.any { it.key == "personal_recommendations" } &&
                    state.rowStateFor("personal_recommendations").layoutInfo.visibleItemsInfo.any { it.key == key }
            }
            key.startsWith("sec:") -> {
                val rest = key.removePrefix("sec:")
                val sepIdx = rest.indexOf(':')
                if (sepIdx <= 0) false else {
                    val sectionId = rest.substring(0, sepIdx)
                    val itemKey = rest.substring(sepIdx + 1)
                    visibleRows.any { it.key == sectionId } &&
                        state.rowStateFor(sectionId).layoutInfo.visibleItemsInfo.any { it.key == itemKey }
                }
            }
            else -> false
        }
    }

    LaunchedEffect(pendingFocusKeyAfterDialog, cwActionEntry, recActionItem) {
        val targetKey = pendingFocusKeyAfterDialog ?: return@LaunchedEffect
        if (cwActionEntry != null || recActionItem != null) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        if (targetKey == "hero:watch" &&
            (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0)
        ) {
            state.listState.animateScrollToItem(index = 0, scrollOffset = 0)
            withFrameNanos {}
        }
        val focused = runCatching { focusRequesters[targetKey]?.requestFocus() }.isSuccess
        if (!focused) {
            if (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0) {
                state.listState.animateScrollToItem(index = 0, scrollOffset = 0)
                withFrameNanos {}
            }
            runCatching { focusRequesters["hero:watch"]?.requestFocus() }
        }
        pendingFocusKeyAfterDialog = null
    }

    // #34: Whenever D-pad focus enters HeroBanner from below, scroll smoothly to (0, 0)
    // so the full banner is visible immediately on the first Up press.
    LaunchedEffect(heroHasFocus) {
        if (heroHasFocus) {
            withFrameNanos {}
            if (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0) {
                state.listState.animateScrollToItem(index = 0, scrollOffset = 0)
            }
        }
    }

    val isBannerVisible by remember {
        derivedStateOf {
            val layout = state.listState.layoutInfo
            if (layout.visibleItemsInfo.isEmpty()) {
                state.listState.firstVisibleItemIndex <= 1
            } else {
                layout.visibleItemsInfo.any { it.key == "hero" }
            }
        }
    }

    val shouldAutoRotate = HomeHeroLogic.shouldAutoRotateHero(
        slideCount = computedSlides.size,
        heroHasFocus = heroHasFocus,
        isTopLayer = isTopLayer,
        isBannerVisible = isBannerVisible,
        hasOpenDialog = cwActionEntry != null || recActionItem != null,
    )

    LaunchedEffect(shouldAutoRotate, computedSlides) {
        if (!shouldAutoRotate) return@LaunchedEffect
        while (true) {
            delay(HomeHeroLogic.AUTO_ROTATE_INTERVAL_MS)
            val nextIdx = HomeHeroLogic.nextSlideIndex(state.heroSlideIndex, computedSlides.size)
            state.heroSlideIndex = nextIdx
            state.heroItem = computedSlides.getOrNull(nextIdx)?.item
        }
    }

    fun reload(force: Boolean = false) {
        val signature = "${state.selectedProviderFilter}|${settings.enabledProviders.sorted().joinToString(",")}"
        if (!force && state.hasLoadedOnce && state.lastLoadedSignature == signature && state.sections.isNotEmpty()) {
            return
        }

        reloadJob?.cancel()
        val seq = ++requestSeq
        val filterSnapshot = state.selectedProviderFilter

        if (filterSnapshot != null && (state.lastLoadedSignature != signature || state.sections.any { it.providerId != filterSnapshot })) {
            state.sections = emptyList()
            state.heroSlideIndex = 0
        }

        state.isLoading = true
        if (state.sections.isNotEmpty()) {
            state.errorMsg = null
        }

        reloadJob = scope.launch {
            try {
                val loaded = if (filterSnapshot != null) {
                    repository.loadHomeSections(filterSnapshot).filter { it.providerId == filterSnapshot }
                } else {
                    repository.loadUnifiedHomeSections()
                }
                if (seq != requestSeq) return@launch
                Snapshot.withMutableSnapshot {
                    state.sections = loaded
                    state.errorMsg = null
                    state.hasLoadedOnce = true
                    state.lastLoadedSignature = signature
                    state.isLoading = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                Snapshot.withMutableSnapshot {
                    if (state.lastLoadedSignature != signature) {
                        state.sections = emptyList()
                    }
                    state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка загрузки источника"
                    state.hasLoadedOnce = true
                    state.lastLoadedSignature = signature
                    state.isLoading = false
                }
            } finally {
                if (seq == requestSeq && state.isLoading) {
                    state.isLoading = false
                }
            }
        }
    }

    fun launchHeroNewEpisode(slide: HeroSlide.NewEpisode) {
        if (isLaunchingHeroEpisode) return
        val item = slide.item
        state.lastFocusedKey = "hero:watch"
        isLaunchingHeroEpisode = true
        scope.launch {
            try {
                val details = runCatching {
                    repository.getAnimeDetails(item.providerId, item.id)
                }.getOrNull()
                if (details == null || details.episodeGroups.isEmpty()) {
                    onOpenAnime(item.providerId, item.id)
                    return@launch
                }

                val pref = runCatching {
                    repository.getDubbingPreference(item.providerId, item.id)
                }.getOrNull()

                val groups = details.episodeGroups
                val preferredIdx = when {
                    pref != null -> PlayerLogic.findPreferredEpisodeGroupIndex(
                        groups = groups,
                        preferredGroupId = pref.groupId,
                        preferredTranslation = pref.translationName,
                        preferredPlayer = pref.playerName,
                    )
                    slide.watchState.lastTranslationName.isNotBlank() -> PlayerLogic.findPreferredEpisodeGroupIndex(
                        groups = groups,
                        preferredGroupId = null,
                        preferredTranslation = slide.watchState.lastTranslationName,
                        preferredPlayer = slide.watchState.lastPlayerName,
                    )
                    else -> DubbingPickerLogic.findDefaultGroupIndexForFilter(
                        groups = groups,
                        savedFilter = settings.dubbingFilterState,
                    )
                }.let { idx -> if (idx >= 0) idx else 0 }

                val targetGroup = groups.getOrNull(preferredIdx)
                val targetEpIdx = targetGroup?.episodes?.indexOfFirst { ep ->
                    ep.numberLabel.trim() == slide.nextEpisodeNumber.toString() ||
                        ep.numberSort == slide.nextEpisodeNumber.toDouble()
                } ?: -1

                if (targetGroup != null && targetEpIdx >= 0) {
                    onPlay(
                        PlaybackRequest(
                            anime = details.item,
                            episodes = targetGroup.episodes,
                            startIndex = targetEpIdx,
                            episodeGroups = groups,
                            initialGroupIndex = preferredIdx,
                            otherTitles = details.otherTitles,
                        ),
                    )
                } else {
                    onOpenAnime(item.providerId, item.id)
                }
            } finally {
                isLaunchingHeroEpisode = false
            }
        }
    }

    LaunchedEffect(Unit) {
        runCatching { repository.checkForNewEpisodes() }
    }

    val recommendationTasteSignature = remember(
        settings.activeProfileId,
        allWatchStates,
        allLibrary,
        settings.enabledProviders,
    ) {
        buildString {
            append(settings.activeProfileId).append('|')
            append(settings.enabledProviders.sorted().joinToString(",")).append('|')
            append(allWatchStates.size).append(':')
            append(allWatchStates.maxOfOrNull { it.updatedAtMs } ?: 0L).append('|')
            append(allLibrary.size).append(':')
            append(allLibrary.maxOfOrNull { it.updatedAtMs } ?: 0L)
        }
    }

    LaunchedEffect(recommendationTasteSignature) {
        if (allWatchStates.isNotEmpty() || allLibrary.isNotEmpty()) {
            runCatching { repository.refreshRecommendations(force = false) }
        }
    }

    LaunchedEffect(state.selectedProviderFilter, settings.enabledProviders) {
        reload(force = false)
    }

    LaunchedEffect(isTopLayer, state.hasLoadedOnce) {
        if (!isTopLayer) return@LaunchedEffect
        val targetKey = state.lastFocusedKey ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (focusRequesters.containsKey(targetKey)) {
            runCatching { focusRequesters[targetKey]?.requestFocus() }
            state.lastFocusedKey = null
        }
    }

    LaunchedEffect(autoFocusHeroOnFirstLoad, isTopLayer, state.hasLoadedOnce, computedSlides.isNotEmpty()) {
        if (!autoFocusHeroOnFirstLoad || !isTopLayer || hasAutoFocusedHero) return@LaunchedEffect
        if (!state.hasLoadedOnce || state.lastFocusedKey != null || computedSlides.isEmpty()) return@LaunchedEffect
        if (inputModeManager.inputMode != InputMode.Keyboard) return@LaunchedEffect
        if (state.listState.firstVisibleItemIndex != 0 || state.listState.firstVisibleItemScrollOffset != 0) {
            return@LaunchedEffect
        }
        hasAutoFocusedHero = true
        withFrameNanos { }
        withFrameNanos { }
        if (!heroHasFocus && state.lastFocusedKey == null) {
            runCatching { focusRequesters["hero:watch"]?.requestFocus() }
        }
    }

    val verticalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 36.dp,
        trailingMargin = 48.dp,
    )
    val horizontalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 32.dp,
        trailingMargin = 48.dp,
    )

    val isLoading = state.isLoading
    val errorMsg = state.errorMsg
    val hasLoadedOnce = state.hasLoadedOnce
    val sections = state.sections

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right) {
                        val savedKey = state.lastFocusedKey
                        when {
                            savedKey != null && isFocusKeyAttached(savedKey) ->
                                focusRequesters[savedKey] ?: FocusRequester.Default
                            state.listState.firstVisibleItemIndex == 0 &&
                                state.listState.firstVisibleItemScrollOffset < 120 &&
                                isFocusKeyAttached("hero:watch") ->
                                requesterFor("hero:watch")
                            else -> FocusRequester.Default
                        }
                    } else {
                        FocusRequester.Default
                    }
                }
                exit = { direction ->
                    if (direction == FocusDirection.Down ||
                        direction == FocusDirection.Up ||
                        direction == FocusDirection.Right
                    ) {
                        FocusRequester.Cancel
                    } else {
                        FocusRequester.Default
                    }
                }
            }
            .focusGroup(),
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
            LazyColumn(
                state = state.listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 18.dp, bottom = 48.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // 1. Cinematic Hero Banner Carousel (unified catalog — no provider switcher clutter)
                item(key = "hero", contentType = "hero") {
                    HeroBanner(
                        slides = computedSlides,
                        slideIndexProvider = { state.heroSlideIndex },
                        isLoading = isLoading && computedSlides.isEmpty(),
                        isPlannedForItem = { item ->
                            val cid = com.anistation.tv.domain.model.AnimeIdentityLogic.lookupCanonicalId(
                                providerId = item.providerId,
                                animeId = item.id,
                                canonicalByProviderKey = canonicalMap,
                                fallbackKey = item.compositeKey,
                            )
                            (libraryByKey[item.compositeKey] ?: libraryByKey[cid])?.listType == WatchListType.PLANNED.name
                        },
                        isLaunchingEpisode = isLaunchingHeroEpisode,
                        primaryFocusRequester = requesterFor("hero:watch"),
                        onFocusAreaChanged = { hasFocus -> heroHasFocus = hasFocus },
                        onWatchNewEpisode = { newSlide -> launchHeroNewEpisode(newSlide) },
                        onOpenDetails = { item ->
                            state.lastFocusedKey = "hero:watch"
                            onOpenAnime(item.providerId, item.id)
                        },
                        onTogglePlanned = { item, currentlyPlanned ->
                            scope.launch {
                                repository.setAnimeListStatus(
                                    anime = item,
                                    listType = if (currentlyPlanned) null else WatchListType.PLANNED,
                                )
                            }
                        },
                        onPrevSlide = {
                            val nextIdx = HomeHeroLogic.prevSlideIndex(state.heroSlideIndex, computedSlides.size)
                            state.heroSlideIndex = nextIdx
                            state.heroItem = computedSlides.getOrNull(nextIdx)?.item
                        },
                        onNextSlide = {
                            val nextIdx = HomeHeroLogic.nextSlideIndex(state.heroSlideIndex, computedSlides.size)
                            state.heroSlideIndex = nextIdx
                            state.heroItem = computedSlides.getOrNull(nextIdx)?.item
                        },
                        onOpenSearch = onOpenSearch,
                    )
                }

                // 2. Continue Watching Row (filtered by selected provider when active)
                if (visibleContinue.isNotEmpty()) {
                    item(key = "continue_watching", contentType = "continue_watching") {
                        Column {
                            Row(
                                modifier = Modifier.padding(horizontal = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Продолжить просмотр",
                                    style = MaterialTheme.typography.headlineSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "${visibleContinue.size}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AniColors.AccentCoral,
                                    maxLines = 1,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "• Удерживайте OK для действий",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    state = state.rowStateFor("continue_watching"),
                                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    items(visibleContinue, key = { it.compositeKey }, contentType = { "cw_card" }) { entry ->
                                        val cardKey = "cw:${entry.compositeKey}"
                                        ContinueWatchingCard(
                                            entry = entry,
                                            modifier = Modifier.testTag("cw_card_${entry.compositeKey}"),
                                            focusRequester = requesterFor(cardKey),
                                            onClick = {
                                                state.lastFocusedKey = cardKey
                                                onOpenAnime(entry.providerId, entry.animeId)
                                            },
                                            onLongClick = {
                                                cwActionEntry = entry
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Personal Recommendations Row (ADR-0012 — hidden on cold-start empty profile)
                if (uniqueRecommendations.isNotEmpty() && state.selectedProviderFilter == null) {
                    item(key = "personal_recommendations", contentType = "recommendations_row") {
                        Column(modifier = Modifier.testTag("home_recommendations_section")) {
                            Row(
                                modifier = Modifier.padding(horizontal = 32.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AniColors.AccentCyan),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Рекомендуем вам",
                                    style = MaterialTheme.typography.headlineSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = "• Удерживайте OK — «Не интересует»",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    state = state.rowStateFor("personal_recommendations"),
                                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                ) {
                                    items(
                                        items = uniqueRecommendations,
                                        key = { "rec:${it.canonicalId}" },
                                        contentType = { "rec_poster_card" },
                                    ) { rec ->
                                        val cardKey = "rec:${rec.canonicalId}"
                                        AnimePosterCard(
                                            item = rec.item,
                                            reasonCaption = rec.reason.labelRu(),
                                            reserveReasonCaptionSpace = true,
                                            focusRequester = requesterFor(cardKey),
                                            modifier = Modifier.testTag("home_rec_${rec.canonicalId}"),
                                            onClick = {
                                                state.lastFocusedKey = cardKey
                                                onOpenAnime(rec.item.providerId, rec.item.id)
                                            },
                                            onLongClick = {
                                                recActionItem = rec
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Loading / Error / Empty States
                if (isLoading && sections.isEmpty() && errorMsg == null && !hasLoadedOnce) {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = AniColors.AccentCoral)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    text = "Загрузка каталогов...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = AniColors.TextSecondary,
                                )
                            }
                        }
                    }
                } else if (errorMsg != null && sections.isEmpty()) {
                    item(key = "error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 20.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(AniColors.BgSurface)
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(18.dp))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = errorMsg,
                                style = MaterialTheme.typography.titleMedium,
                                color = AniColors.AccentCoral,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Проверьте подключение к интернету или включите DNS (DoH) в настройках.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvActionButton(
                                    text = if (isLoading) "Загрузка..." else "Повторить",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    onClick = {
                                        if (!isLoading) reload(force = true)
                                    },
                                )
                                TvActionButton(
                                    text = "Настройки DNS (DoH)",
                                    icon = Icons.Rounded.Settings,
                                    onClick = onOpenSettings,
                                )
                            }
                        }
                    }
                } else if (hasLoadedOnce && sections.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp, vertical = 20.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(AniColors.BgSurface)
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(18.dp))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = "Источник не вернул разделы каталога",
                                style = MaterialTheme.typography.titleMedium,
                                color = AniColors.TextPrimary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Возможно, сервер временно недоступен или требуется настройка DNS (DoH).",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvActionButton(
                                    text = if (isLoading) "Загрузка..." else "Повторить",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    onClick = {
                                        if (!isLoading) reload(force = true)
                                    },
                                )
                                TvActionButton(
                                    text = "Настройки DNS (DoH)",
                                    icon = Icons.Rounded.Settings,
                                    onClick = onOpenSettings,
                                )
                            }
                        }
                    }
                }

                // 5. Provider Catalog Sections (no longer overwrites HeroBanner on focus!)
                items(sections, key = { it.id }, contentType = { "section_row" }) { section ->
                    val uniqueItems = remember(section.items) { section.items.distinctBy { it.compositeKey } }
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(22.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(providerBadgeColor(section.providerId)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = section.title,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            section.subtitle?.let { sub ->
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = sub,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                            LazyRow(
                                state = state.rowStateFor(section.id),
                                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(uniqueItems, key = { it.compositeKey }, contentType = { "poster_card" }) { anime ->
                                    val cardKey = "sec:${section.id}:${anime.compositeKey}"
                                    AnimePosterCard(
                                        item = anime,
                                        focusRequester = requesterFor(cardKey),
                                        modifier = Modifier.testTag("home_poster_${anime.compositeKey}"),
                                        onClick = {
                                            state.lastFocusedKey = cardKey
                                            onOpenAnime(anime.providerId, anime.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Non-shifting subtle overlay indicator when reloading over existing content
        if (isLoading && sections.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 26.dp, end = 44.dp)
                    .clip(CircleShape)
                    .background(Color(0xD9090B12))
                    .border(1.dp, AniColors.BorderSubtle, CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(
                    color = AniColors.AccentCoral,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Обновление каталога...",
                    style = MaterialTheme.typography.bodySmall,
                    color = AniColors.TextSecondary,
                    maxLines = 1,
                )
            }
        }
    }

    cwActionEntry?.let { entry ->
        val nextFocusKeyAfterRemoval = remember(entry.compositeKey, visibleContinue) {
            val idx = visibleContinue.indexOfFirst { it.compositeKey == entry.compositeKey }
            val neighbor = visibleContinue.getOrNull(idx + 1) ?: visibleContinue.getOrNull(idx - 1)
            neighbor?.let { "cw:${it.compositeKey}" } ?: "hero:watch"
        }
        ContinueWatchingActionDialog(
            entry = entry,
            onOpen = {
                cwActionEntry = null
                state.lastFocusedKey = "cw:${entry.compositeKey}"
                onOpenAnime(entry.providerId, entry.animeId)
            },
            onDismissFromRow = {
                cwActionEntry = null
                pendingFocusKeyAfterDialog = nextFocusKeyAfterRemoval
                scope.launch { repository.removeFromContinueWatching(entry.compositeKey) }
            },
            onMarkDropped = {
                cwActionEntry = null
                pendingFocusKeyAfterDialog = nextFocusKeyAfterRemoval
                scope.launch { repository.markDroppedFromContinueWatching(entry) }
            },
            onCancel = {
                cwActionEntry = null
                pendingFocusKeyAfterDialog = "cw:${entry.compositeKey}"
            },
        )
    }

    recActionItem?.let { rec ->
        val nextRecFocusKey = remember(rec.canonicalId, uniqueRecommendations) {
            val idx = uniqueRecommendations.indexOfFirst { it.canonicalId == rec.canonicalId }
            val neighbor = uniqueRecommendations.getOrNull(idx + 1) ?: uniqueRecommendations.getOrNull(idx - 1)
            neighbor?.let { "rec:${it.canonicalId}" } ?: "hero:watch"
        }
        RecommendationActionDialog(
            recommendation = rec,
            onOpen = {
                recActionItem = null
                state.lastFocusedKey = "rec:${rec.canonicalId}"
                onOpenAnime(rec.item.providerId, rec.item.id)
            },
            onAddToPlanned = {
                recActionItem = null
                pendingFocusKeyAfterDialog = nextRecFocusKey
                scope.launch {
                    repository.setAnimeListStatus(rec.item, WatchListType.PLANNED)
                    repository.refreshRecommendations(force = true)
                }
            },
            onDismissNotInterested = {
                recActionItem = null
                pendingFocusKeyAfterDialog = nextRecFocusKey
                scope.launch {
                    repository.dismissRecommendation(rec)
                }
            },
            onCancel = {
                recActionItem = null
                pendingFocusKeyAfterDialog = "rec:${rec.canonicalId}"
            },
        )
    }
}

@Composable
internal fun RecommendationActionDialog(
    recommendation: RecommendationItem,
    onOpen: () -> Unit,
    onAddToPlanned: () -> Unit,
    onDismissNotInterested: () -> Unit,
    onCancel: () -> Unit,
) {
    val primaryFocus = remember(recommendation.canonicalId) { FocusRequester() }
    LaunchedEffect(recommendation.canonicalId) {
        withFrameNanos {}
        runCatching { primaryFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .width(460.dp)
                .consumeStaleSelectKeyEvents()
                .testTag("rec_action_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = recommendation.item.title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = recommendation.reason.labelRu(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Открыть страницу аниме",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(primaryFocus)
                        .testTag("rec_action_open"),
                    onClick = onOpen,
                )
                TvActionButton(
                    text = "Добавить в «В планах»",
                    icon = Icons.Rounded.Bookmark,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rec_action_planned"),
                    onClick = onAddToPlanned,
                )
                TvActionButton(
                    text = "Не интересует",
                    icon = Icons.Rounded.VisibilityOff,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rec_action_dismiss"),
                    onClick = onDismissNotInterested,
                )
                TvActionButton(
                    text = "Отмена",
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rec_action_cancel"),
                    onClick = onCancel,
                )
            }
        }
    }
}

@Composable
internal fun ContinueWatchingActionDialog(
    entry: AnimeWatchStateEntity,
    onOpen: () -> Unit,
    onDismissFromRow: () -> Unit,
    onMarkDropped: () -> Unit,
    onCancel: () -> Unit,
) {
    val primaryFocus = remember(entry.compositeKey) { FocusRequester() }
    LaunchedEffect(entry.compositeKey) {
        withFrameNanos {}
        runCatching { primaryFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .width(460.dp)
                .consumeStaleSelectKeyEvents()
                .testTag("cw_action_dialog"),
            shape = RoundedCornerShape(20.dp),
            color = AniColors.BgSurface,
            border = BorderStroke(1.5.dp, AniColors.BorderSubtle),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    add("Серия ${entry.lastEpisodeNumber}")
                    if (entry.lastTranslationName.isNotBlank()) add(entry.lastTranslationName)
                }.joinToString(" • ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Открыть страницу аниме",
                    icon = Icons.Rounded.PlayArrow,
                    primary = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(primaryFocus)
                        .testTag("cw_action_open"),
                    onClick = onOpen,
                )
                TvActionButton(
                    text = "Убрать из «Продолжить просмотр»",
                    icon = Icons.Rounded.VisibilityOff,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cw_action_dismiss"),
                    onClick = onDismissFromRow,
                )
                TvActionButton(
                    text = "Отметить как «Брошено»",
                    icon = Icons.Rounded.Block,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cw_action_drop"),
                    onClick = onMarkDropped,
                )
                TvActionButton(
                    text = "Отмена",
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("cw_action_cancel"),
                    onClick = onCancel,
                )
            }
        }
    }
}

@Composable
private fun HeroBanner(
    slides: List<HeroSlide>,
    slideIndexProvider: () -> Int,
    isLoading: Boolean,
    isPlannedForItem: (AnimeItem) -> Boolean,
    isLaunchingEpisode: Boolean,
    primaryFocusRequester: FocusRequester,
    onFocusAreaChanged: (Boolean) -> Unit,
    onWatchNewEpisode: (HeroSlide.NewEpisode) -> Unit,
    onOpenDetails: (AnimeItem) -> Unit,
    onTogglePlanned: (AnimeItem, Boolean) -> Unit,
    onPrevSlide: () -> Unit,
    onNextSlide: () -> Unit,
    onOpenSearch: () -> Unit,
) {
    val slideCount = slides.size
    val activeIndex = if (slides.isEmpty()) 0 else slideIndexProvider().coerceIn(0, slides.lastIndex)
    val slide = slides.getOrNull(activeIndex)
    val isPlanned = slide?.let { isPlannedForItem(it.item) } ?: false
    val fontScale = LocalDensity.current.fontScale
    var focusedPagerCaption by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp)
            .height(HomeHeroLogic.HERO_HEIGHT_DP.dp)
            .testTag("home_hero_banner")
            .onFocusChanged { onFocusAreaChanged(it.hasFocus) }
            .clip(HeroCardShape)
            .background(AniColors.BgSurface)
            .border(1.dp, AniColors.BorderSubtle, HeroCardShape),
    ) {
        when {
            slide != null -> {
                Crossfade(
                    targetState = slide,
                    animationSpec = tween(420),
                    label = "heroSlideCrossfade",
                    modifier = Modifier.fillMaxSize(),
                ) { currentSlide ->
                    val item = currentSlide.item
                    Box(modifier = Modifier.fillMaxSize()) {
                        AnimeCoverImage(
                            url = item.backdropUrl ?: item.posterUrl,
                            title = item.title,
                            providerId = item.providerId,
                            contentScale = ContentScale.Crop,
                            targetWidth = 640.dp,
                            targetHeight = HomeHeroLogic.HERO_HEIGHT_DP.dp,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(HeroHorizontalGradient),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(HeroVerticalGradient),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth(0.70f)
                                .align(Alignment.BottomStart)
                                .padding(start = 26.dp, end = 20.dp, top = 14.dp, bottom = 70.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (currentSlide is HeroSlide.NewEpisode) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(AniColors.AccentEmerald)
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                            .testTag("home_hero_new_episode_badge"),
                                    ) {
                                        Text(
                                            text = "+${currentSlide.newEpisodesCount} нов. · Вышла серия ${currentSlide.nextEpisodeNumber}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = AniColors.BgObsidian,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            softWrap = false,
                                        )
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(AniColors.AccentCoralSoft)
                                            .border(1.dp, AniColors.AccentCoral.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = "Рекомендация",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = AniColors.AccentCoral,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                                item.rating?.takeIf { it > 0.0 }?.let { r ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = Icons.Rounded.Star,
                                            contentDescription = null,
                                            tint = AniColors.AccentGold,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        Spacer(Modifier.width(3.dp))
                                        Text(
                                            text = String.format(Locale.US, "%.1f", r),
                                            fontWeight = FontWeight.Bold,
                                            color = AniColors.AccentGold,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                item.year?.let {
                                    Text("$it", color = AniColors.TextSecondary, fontSize = 12.sp, maxLines = 1)
                                }
                                item.status?.takeIf { it.isNotBlank() }?.let { rawStatus ->
                                    val normalizedStatus = rawStatus.trim().replaceFirstChar { it.titlecase() }
                                    Text(
                                        text = "• $normalizedStatus",
                                        color = AniColors.TextSecondary,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.headlineMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("home_hero_title"),
                            )

                            val subtitleLine = when (currentSlide) {
                                is HeroSlide.NewEpisode -> {
                                    val prevEp = currentSlide.watchState.lastEpisodeNumber
                                    val dub = currentSlide.watchState.lastTranslationName.takeIf { it.isNotBlank() }
                                    listOfNotNull(
                                        "Продолжение после серии $prevEp",
                                        dub,
                                    ).joinToString(" • ")
                                }
                                is HeroSlide.Recommendation -> {
                                    if (item.genres.isNotEmpty()) item.genres.take(4).joinToString(" • ") else ""
                                }
                            }
                            if (subtitleLine.isNotBlank()) {
                                Text(
                                    text = subtitleLine,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (currentSlide is HeroSlide.NewEpisode) AniColors.AccentCyan else AniColors.AccentCoral,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (item.description.isNotBlank()) {
                                val descMaxLines = if (fontScale > 1.15f && subtitleLine.isNotBlank()) 1 else 2
                                Text(
                                    text = item.description.replace("\n", " "),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFCBD5E1),
                                    maxLines = descMaxLines,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 18.sp,
                                )
                            }
                        }
                    }
                }

                // Bottom action row kept outside Crossfade so D-pad focus stays completely stable
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 26.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when (slide) {
                            is HeroSlide.NewEpisode -> {
                                TvActionButton(
                                    text = if (isLaunchingEpisode) {
                                        "Открытие серии..."
                                    } else {
                                        "Смотреть серию ${slide.nextEpisodeNumber}"
                                    },
                                    icon = Icons.Rounded.PlayArrow,
                                    primary = true,
                                    modifier = Modifier
                                        .focusRequester(primaryFocusRequester)
                                        .testTag("home_hero_watch_button"),
                                    onClick = { onWatchNewEpisode(slide) },
                                )
                                TvActionButton(
                                    text = "Подробнее",
                                    icon = Icons.Rounded.Info,
                                    modifier = Modifier.testTag("home_hero_secondary_button"),
                                    onClick = { onOpenDetails(slide.item) },
                                )
                            }
                            is HeroSlide.Recommendation -> {
                                TvActionButton(
                                    text = "Подробнее",
                                    icon = Icons.Rounded.Info,
                                    primary = true,
                                    modifier = Modifier
                                        .focusRequester(primaryFocusRequester)
                                        .testTag("home_hero_watch_button"),
                                    onClick = { onOpenDetails(slide.item) },
                                )
                                TvActionButton(
                                    text = if (isPlanned) "✓ В планах" else "В планы",
                                    icon = if (isPlanned) Icons.Rounded.BookmarkAdded else Icons.Rounded.Bookmark,
                                    selected = isPlanned,
                                    modifier = Modifier.testTag("home_hero_secondary_button"),
                                    onClick = { onTogglePlanned(slide.item, isPlanned) },
                                )
                            }
                        }
                    }

                    if (slideCount > 1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            focusedPagerCaption?.let { caption ->
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(Color(0x99090B12))
                                        .border(1.dp, AniColors.BorderSubtle, CircleShape)
                                        .padding(horizontal = 10.dp, vertical = 4.dp)
                                        .testTag("home_hero_pager_caption"),
                                ) {
                                    Text(
                                        text = "$caption • ${activeIndex + 1}/$slideCount",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        maxLines = 1,
                                    )
                                }
                            }
                            HeroPagerButton(
                                icon = Icons.Rounded.ChevronLeft,
                                contentDescription = "Предыдущий слайд",
                                modifier = Modifier.testTag("home_hero_prev_button"),
                                onFocusChanged = { focused ->
                                    if (focused) {
                                        focusedPagerCaption = "Предыдущий слайд"
                                    } else if (focusedPagerCaption == "Предыдущий слайд") {
                                        focusedPagerCaption = null
                                    }
                                },
                                onClick = onPrevSlide,
                            )
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color(0x66090B12))
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                                    .testTag("home_hero_dots"),
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                repeat(slideCount) { idx ->
                                    val isActive = idx == activeIndex
                                    Box(
                                        modifier = Modifier
                                            .height(6.dp)
                                            .width(if (isActive) 18.dp else 6.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isActive) AniColors.AccentCoral else Color.White.copy(alpha = 0.45f),
                                            ),
                                    )
                                }
                            }
                            HeroPagerButton(
                                icon = Icons.Rounded.ChevronRight,
                                contentDescription = "Следующий слайд",
                                modifier = Modifier.testTag("home_hero_next_button"),
                                onFocusChanged = { focused ->
                                    if (focused) {
                                        focusedPagerCaption = "Следующий слайд"
                                    } else if (focusedPagerCaption == "Следующий слайд") {
                                        focusedPagerCaption = null
                                    }
                                },
                                onClick = onNextSlide,
                            )
                        }
                    }
                }
            }

            isLoading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 26.dp, vertical = 22.dp)
                        .testTag("home_hero_loading"),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .width(136.dp)
                                .height(20.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(AniColors.BgCard),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.55f)
                                .height(28.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(AniColors.BgCard),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.42f)
                                .height(16.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(AniColors.BgCard.copy(alpha = 0.7f)),
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = AniColors.AccentCoral,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Подбираем рекомендации и обновления...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextSecondary,
                        )
                    }
                }
            }

            else -> {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(26.dp)
                        .testTag("home_hero_empty"),
                ) {
                    Text(
                        text = "AniStation TV",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AniColors.AccentCoral,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Аниме на Яндекс ТВ Станции — YummyAnime, AniLibria и синхронизация прогресса",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AniColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(14.dp))
                    TvActionButton(
                        text = "Открыть поиск",
                        icon = Icons.Rounded.Search,
                        primary = true,
                        modifier = Modifier
                            .focusRequester(primaryFocusRequester)
                            .testTag("home_hero_watch_button"),
                        onClick = onOpenSearch,
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroPagerButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.14f else 1f, tween(120), label = "heroPagerScale")

    LaunchedEffect(focused) {
        onFocusChanged(focused)
    }

    Box(
        modifier = modifier
            .size(36.dp)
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
                    Modifier.background(AniColors.GlassSurface, CircleShape)
                },
            )
            .border(
                width = 1.5.dp,
                color = if (focused) Color.White.copy(alpha = 0.28f) else AniColors.GlassBorder,
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}
