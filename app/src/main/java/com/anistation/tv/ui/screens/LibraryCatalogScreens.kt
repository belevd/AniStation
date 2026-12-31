package com.anistation.tv.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.YummySyncLogic
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.CatalogType
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.AnimeQuickActionsDialog
import com.anistation.tv.ui.components.ContinueWatchingCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.TvScreenHeader
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.CatalogTabState
import com.anistation.tv.ui.navigation.LibrarySort
import com.anistation.tv.ui.navigation.LibraryTabSelection
import com.anistation.tv.ui.navigation.LibraryTabState
import com.anistation.tv.ui.navigation.YearFilterPreset
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(
    repository: AnimeRepository,
    state: LibraryTabState,
    isTopLayer: Boolean = true,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settingsLoaded by repository.settingsFlow.collectAsState(initial = null)
    val settings = settingsLoaded ?: AppSettings()
    val historyEmitted by repository.watchHistoryFlow.collectAsState(initial = null)
    val allWatchStatesEmitted by repository.allWatchStatesFlow.collectAsState(initial = null)
    val allLibraryEmitted by repository.allLibraryFlow.collectAsState(initial = null)
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())

    val loadedSettings = settingsLoaded
    val profileMismatch = loadedSettings != null &&
        state.cachedProfileId != null &&
        loadedSettings.activeProfileId != state.cachedProfileId

    LaunchedEffect(settingsLoaded?.activeProfileId) {
        val activeId = settingsLoaded?.activeProfileId ?: return@LaunchedEffect
        if (state.cachedProfileId != null && state.cachedProfileId != activeId) {
            state.cachedHistory = emptyList()
            state.cachedWatchStates = emptyList()
            state.cachedLibrary = emptyList()
        }
        state.cachedProfileId = activeId
    }

    LaunchedEffect(historyEmitted) {
        historyEmitted?.let { state.cachedHistory = it }
    }

    LaunchedEffect(allWatchStatesEmitted) {
        allWatchStatesEmitted?.let { state.cachedWatchStates = it }
    }

    LaunchedEffect(allLibraryEmitted) {
        allLibraryEmitted?.let { state.cachedLibrary = it }
    }

    val history = historyEmitted ?: if (profileMismatch) emptyList() else state.cachedHistory
    val allWatchStates = allWatchStatesEmitted ?: if (profileMismatch) emptyList() else state.cachedWatchStates
    val allLibrary = allLibraryEmitted ?: if (profileMismatch) emptyList() else state.cachedLibrary

    val isRepoSyncing by repository.isYummySyncingFlow.collectAsState()
    val pendingYummySyncCount by repository.pendingYummySyncCountFlow.collectAsState(initial = 0)
    var syncStatus by remember { mutableStateOf<String?>(null) }
    var syncIsError by remember { mutableStateOf(false) }
    var isSyncing by remember { mutableStateOf(false) }
    val effectiveSyncing = isSyncing || isRepoSyncing
    var historyActionEntry by remember { mutableStateOf<AnimeWatchStateEntity?>(null) }
    var quickActionTarget by remember { mutableStateOf<Pair<AnimeItem, String>?>(null) }
    var pendingFocusKeyAfterDialog by remember { mutableStateOf<String?>(null) }

    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }
    val tabRequesters = remember {
        LibraryTabSelection.entries.associateWith { FocusRequester() }
    }

    val watchStateByKey = remember(allWatchStates, canonicalMap) {
        LibraryLogic.indexWatchStatesByCanonicalOrKey(allWatchStates, canonicalMap)
    }
    val libraryByKey = remember(allLibrary, canonicalMap) {
        LibraryLogic.indexLibraryByCanonicalOrKey(allLibrary, canonicalMap)
    }
    val tabCounts = remember(history, allLibrary) {
        LibraryLogic.computeTabCounts(history, allLibrary)
    }
    val newEpisodesCountInTab = remember(state.selectedTab, history, allLibrary, watchStateByKey, canonicalMap) {
        LibraryLogic.countWithNewEpisodes(state.selectedTab, history, allLibrary, watchStateByKey, canonicalMap)
    }
    val filteredHistory = remember(history, libraryByKey, state.sort, state.onlyWithNewEpisodes, canonicalMap) {
        LibraryLogic.filterAndSortHistory(
            history = history,
            libraryByKey = libraryByKey,
            sort = state.sort,
            onlyWithNewEpisodes = state.onlyWithNewEpisodes,
            canonicalByProviderKey = canonicalMap,
        )
    }
    val filteredLibrary = remember(state.selectedTab, allLibrary, watchStateByKey, state.sort, state.onlyWithNewEpisodes, canonicalMap) {
        LibraryLogic.filterAndSortLibrary(
            tab = state.selectedTab,
            allLibrary = allLibrary,
            watchStateByKey = watchStateByKey,
            sort = state.sort,
            onlyWithNewEpisodes = state.onlyWithNewEpisodes,
            canonicalByProviderKey = canonicalMap,
        )
    }

    LaunchedEffect(isTopLayer, state.selectedTab, filteredHistory.size, filteredLibrary.size) {
        if (!isTopLayer) return@LaunchedEffect
        val targetKey = state.lastFocusedKey ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (focusRequesters.containsKey(targetKey)) {
            val ok = runCatching { focusRequesters[targetKey]?.requestFocus() }.isSuccess
            if (ok) {
                state.lastFocusedKey = null
            }
        }
    }

    LaunchedEffect(pendingFocusKeyAfterDialog, historyActionEntry, quickActionTarget) {
        val targetKey = pendingFocusKeyAfterDialog ?: return@LaunchedEffect
        if (historyActionEntry != null || quickActionTarget != null) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        val focused = runCatching { focusRequesters[targetKey]?.requestFocus() }.isSuccess
        if (!focused) {
            runCatching { tabRequesters[state.selectedTab]?.requestFocus() }
        }
        pendingFocusKeyAfterDialog = null
    }

    val verticalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 32.dp,
        trailingMargin = 48.dp,
    )
    val horizontalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 24.dp,
        trailingMargin = 40.dp,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right) {
                        tabRequesters[state.selectedTab] ?: FocusRequester.Default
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
        val availableWidth = (maxWidth - AniSpacing.ScreenHorizontal * 2).coerceAtLeast(240.dp)
        val historyCols = calculateGridColumns(availableWidth, minCardWidth = 240.dp, spacing = 16.dp)
        val posterCols = calculateGridColumns(availableWidth, minCardWidth = 148.dp, spacing = 16.dp)
        val historyRows = remember(filteredHistory, historyCols) { filteredHistory.chunked(historyCols) }
        val libraryRows = remember(filteredLibrary, posterCols) { filteredLibrary.chunked(posterCols) }

        Column(modifier = Modifier.fillMaxSize()) {
            // Pinned Header + Tabs so returning Up never leaves the screen title scrolled off-screen
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = AniSpacing.ScreenHorizontal,
                        end = AniSpacing.ScreenHorizontal,
                        top = AniSpacing.ScreenTop,
                        bottom = 8.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val effectiveSubtitle = syncStatus ?: if (settings.yummyAccount.isLoggedIn) {
                    when {
                        effectiveSyncing -> "Синхронизация с YummyAnime..."
                        settings.yummyLastSyncError.isNotBlank() -> "Ошибка YummyAnime: ${settings.yummyLastSyncError}"
                        pendingYummySyncCount > 0 -> "В очереди на отправку в YummyAnime: $pendingYummySyncCount"
                        settings.yummyLastSyncAtMs > 0L ->
                            "YummyAnime: ${YummySyncLogic.formatRelativeSyncTime(settings.yummyLastSyncAtMs)}"
                        else -> null
                    }
                } else {
                    null
                }
                val effectiveSubtitleError = syncIsError ||
                    (syncStatus == null && settings.yummyAccount.isLoggedIn && settings.yummyLastSyncError.isNotBlank())

                TvScreenHeader(
                    title = "Моя библиотека",
                    subtitle = effectiveSubtitle,
                    subtitleColor = if (effectiveSubtitleError) AniColors.AccentCoral else AniColors.AccentEmerald,
                    trailing = if (settings.yummyAccount.isLoggedIn) {
                        {
                            TvActionButton(
                                text = if (effectiveSyncing) "Синхронизация..." else "Синхронизировать YummyAnime",
                                icon = Icons.Rounded.Sync,
                                primary = true,
                                onClick = {
                                    if (!effectiveSyncing) {
                                        scope.launch {
                                            isSyncing = true
                                            repository.syncYummyCloudData().fold(
                                                onSuccess = {
                                                    syncIsError = false
                                                    syncStatus = it
                                                },
                                                onFailure = {
                                                    syncIsError = true
                                                    syncStatus = "Ошибка синхронизации: ${it.message}"
                                                },
                                            )
                                            isSyncing = false
                                        }
                                    }
                                },
                            )
                        }
                    } else {
                        null
                    },
                )

                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.hasFocus &&
                                    (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0)
                                ) {
                                    scope.launch { state.listState.animateScrollToItem(0, 0) }
                                }
                            }
                            .focusProperties {
                                enter = { direction ->
                                    if (direction == FocusDirection.Up || direction == FocusDirection.Down) {
                                        tabRequesters[state.selectedTab] ?: FocusRequester.Default
                                    } else {
                                        FocusRequester.Default
                                    }
                                }
                            }
                            .focusGroup(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(LibraryTabSelection.entries, key = { it.name }) { tab ->
                            val count = tabCounts[tab] ?: 0
                            TvChip(
                                text = "${tab.label} ($count)",
                                selected = tab == state.selectedTab,
                                modifier = Modifier
                                    .testTag("lib_tab_${tab.name.lowercase()}")
                                    .focusRequester(tabRequesters.getValue(tab)),
                                onClick = { state.selectedTab = tab },
                            )
                        }
                    }
                }
            }

            CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
                LazyColumn(
                    state = state.listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = AniSpacing.ScreenHorizontal,
                        end = AniSpacing.ScreenHorizontal,
                        top = 6.dp,
                        bottom = 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {

                item(key = "lib_controls") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                        LazyRow(
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            items(LibrarySort.entries, key = { "lib_sort_${it.name}" }) { sortOption ->
                                TvChip(
                                    text = sortOption.labelRu,
                                    selected = state.sort == sortOption,
                                    accentColor = AniColors.AccentCyan,
                                    modifier = Modifier.testTag("lib_sort_${sortOption.name.lowercase()}"),
                                    onClick = { state.sort = sortOption },
                                )
                            }
                            item(key = "lib_controls_divider") {
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 4.dp)
                                        .width(1.dp)
                                        .height(20.dp)
                                        .background(AniColors.BorderSubtle),
                                )
                            }
                            item(key = "lib_filter_new_episodes") {
                                val chipText = if (newEpisodesCountInTab > 0) {
                                    "Есть новые серии ($newEpisodesCountInTab)"
                                } else {
                                    "Есть новые серии"
                                }
                                TvChip(
                                    text = chipText,
                                    selected = state.onlyWithNewEpisodes,
                                    accentColor = AniColors.AccentEmerald,
                                    modifier = Modifier.testTag("lib_filter_new_episodes"),
                                    onClick = { state.onlyWithNewEpisodes = !state.onlyWithNewEpisodes },
                                )
                            }
                        }
                    }
                }

                if (state.selectedTab == LibraryTabSelection.HISTORY) {
                    if (filteredHistory.isEmpty()) {
                        item(key = "empty_history") {
                            if (state.onlyWithNewEpisodes && history.isNotEmpty()) {
                                LibraryEmptyFilteredState(
                                    tabLabel = state.selectedTab.label,
                                    onResetFilter = {
                                        state.onlyWithNewEpisodes = false
                                        scope.launch {
                                            withFrameNanos {}
                                            runCatching { tabRequesters[state.selectedTab]?.requestFocus() }
                                        }
                                    },
                                )
                            } else {
                                Text(
                                    text = "История просмотров пока пуста. Включите любую серию — AniStation автоматически запомнит точное время остановки.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = AniColors.TextSecondary,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            historyRows,
                            key = { idx, _ -> "hist_row_${state.sort.name}_${state.onlyWithNewEpisodes}_${historyCols}_$idx" },
                        ) { _, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                rowItems.forEach { entry ->
                                    val cardKey = "hist:${entry.compositeKey}"
                                    ContinueWatchingCard(
                                        entry = entry,
                                        cardWidth = null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("lib_card_${entry.compositeKey}"),
                                        focusRequester = requesterFor(cardKey),
                                        onClick = {
                                            state.lastFocusedKey = cardKey
                                            onOpenAnime(entry.providerId, entry.animeId)
                                        },
                                        onLongClick = {
                                            historyActionEntry = entry
                                        },
                                    )
                                }
                                repeat(historyCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    val totalInTab = tabCounts[state.selectedTab] ?: 0
                    if (filteredLibrary.isEmpty()) {
                        item(key = "empty_list") {
                            if (state.onlyWithNewEpisodes && totalInTab > 0) {
                                LibraryEmptyFilteredState(
                                    tabLabel = state.selectedTab.label,
                                    onResetFilter = {
                                        state.onlyWithNewEpisodes = false
                                        scope.launch {
                                            withFrameNanos {}
                                            runCatching { tabRequesters[state.selectedTab]?.requestFocus() }
                                        }
                                    },
                                )
                            } else {
                                Text(
                                    text = "В списке «${state.selectedTab.label}» пока нет аниме. Добавьте тайтл со страницы аниме или синхронизируйте аккаунт YummyAnime.",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = AniColors.TextSecondary,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            libraryRows,
                            key = { idx, _ ->
                                "lib_row_${state.selectedTab.name}_${state.sort.name}_${state.onlyWithNewEpisodes}_${posterCols}_$idx"
                            },
                        ) { _, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                rowItems.forEach { entry ->
                                    val cardKey = "lib:${state.selectedTab.name}:${entry.compositeKey}"
                                    val newEps = LibraryLogic.findWatchState(
                                        entry = entry,
                                        watchStateIndex = watchStateByKey,
                                        canonicalByProviderKey = canonicalMap,
                                    )?.newEpisodesCount ?: 0
                                    val animeItem = remember(
                                        entry.providerId,
                                        entry.animeId,
                                        entry.title,
                                        entry.posterUrl,
                                        entry.year,
                                        entry.rating,
                                    ) {
                                        AnimeItem(
                                            providerId = entry.providerId,
                                            id = entry.animeId,
                                            title = entry.title,
                                            posterUrl = entry.posterUrl,
                                            year = entry.year,
                                            rating = entry.rating,
                                        )
                                    }
                                    AnimePosterCard(
                                        item = animeItem,
                                        cardWidth = null,
                                        newEpisodesCount = newEps,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("lib_card_${entry.compositeKey}"),
                                        focusRequester = requesterFor(cardKey),
                                        onClick = {
                                            state.lastFocusedKey = cardKey
                                            onOpenAnime(entry.providerId, entry.animeId)
                                        },
                                        onLongClick = {
                                            quickActionTarget = animeItem to cardKey
                                        },
                                    )
                                }
                                repeat(posterCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }

    historyActionEntry?.let { entry ->
        val cardKey = "hist:${entry.compositeKey}"
        ContinueWatchingActionDialog(
            entry = entry,
            onOpen = {
                historyActionEntry = null
                state.lastFocusedKey = cardKey
                onOpenAnime(entry.providerId, entry.animeId)
            },
            onDismissFromRow = {
                historyActionEntry = null
                pendingFocusKeyAfterDialog = cardKey
                scope.launch { repository.removeFromContinueWatching(entry.compositeKey) }
            },
            onMarkDropped = {
                historyActionEntry = null
                pendingFocusKeyAfterDialog = cardKey
                scope.launch { repository.markDroppedFromContinueWatching(entry) }
            },
            onCancel = {
                historyActionEntry = null
                pendingFocusKeyAfterDialog = cardKey
            },
        )
    }

    quickActionTarget?.let { (anime, cardKey) ->
        val canonicalId = AnimeIdentityLogic.lookupCanonicalId(
            providerId = anime.providerId,
            animeId = anime.id,
            canonicalByProviderKey = canonicalMap,
            fallbackKey = anime.compositeKey,
        )
        val libEntry = libraryByKey[anime.compositeKey] ?: libraryByKey[canonicalId]
        val isFav = libEntry?.isFavorite == true || libEntry?.listType == WatchListType.FAVORITE.name
        val currentList = libEntry?.listType
            ?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
            ?.takeIf { it != WatchListType.FAVORITE }

        AnimeQuickActionsDialog(
            anime = anime,
            isFavorite = isFav,
            currentListType = currentList,
            onPrimaryAction = {
                quickActionTarget = null
                state.lastFocusedKey = cardKey
                onOpenAnime(anime.providerId, anime.id)
            },
            onToggleFavorite = {
                scope.launch { repository.toggleFavorite(anime) }
            },
            onSetListType = { newList ->
                scope.launch { repository.setAnimeListStatus(anime, newList) }
            },
            onDismiss = {
                quickActionTarget = null
                pendingFocusKeyAfterDialog = cardKey
            },
        )
    }
}

@Composable
private fun LibraryEmptyFilteredState(
    tabLabel: String,
    onResetFilter: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = "В списке «$tabLabel» нет тайтлов с новыми сериями.",
            style = MaterialTheme.typography.bodyLarge,
            color = AniColors.TextSecondary,
        )
        TvActionButton(
            text = "Показать все",
            primary = true,
            modifier = Modifier.testTag("lib_reset_new_episodes_filter"),
            onClick = onResetFilter,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun CatalogScreen(
    repository: AnimeRepository,
    state: CatalogTabState,
    isTopLayer: Boolean = true,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())
    val libraryByKey = remember(allLibrary, canonicalMap) {
        LibraryLogic.indexLibraryByCanonicalOrKey(allLibrary, canonicalMap)
    }
    val enabledSignature = remember(settings.enabledProviders) {
        settings.enabledProviders.sorted().joinToString(",")
    }

    var loadJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }
    var loadMoreHasFocus by remember { mutableStateOf(false) }
    var quickActionTarget by remember { mutableStateOf<Pair<AnimeItem, String>?>(null) }
    var pendingFocusKeyAfterDialog by remember { mutableStateOf<String?>(null) }

    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }
    val sortRequesters = remember {
        CatalogSort.entries.associateWith { FocusRequester() }
    }

    fun buildFilter(): CatalogFilter {
        val yearRange = state.selectedYearPreset.range
        return CatalogFilter(
            sort = state.sort,
            status = state.status,
            genre = state.selectedGenre,
            type = state.selectedType,
            yearFrom = yearRange.first,
            yearTo = yearRange.second,
        )
    }

    val filterSignature = buildString {
        append(enabledSignature).append('|')
        append(state.sort.name).append('|')
        append(state.status.name).append('|')
        append(state.selectedType.name).append('|')
        append(state.selectedYearPreset.name).append('|')
        append(state.selectedGenre.orEmpty())
    }

    val hasCustomFilters = state.sort != CatalogSort.POPULAR ||
        state.status != CatalogStatus.ALL ||
        state.selectedType != CatalogType.ALL ||
        state.selectedYearPreset != YearFilterPreset.ALL ||
        state.selectedGenre != null

    fun resetFiltersAndFocusTop() {
        state.sort = CatalogSort.POPULAR
        state.status = CatalogStatus.ALL
        state.selectedType = CatalogType.ALL
        state.selectedYearPreset = YearFilterPreset.ALL
        state.selectedGenre = null
        scope.launch {
            withFrameNanos {}
            runCatching { sortRequesters[CatalogSort.POPULAR]?.requestFocus() }
        }
    }

    fun loadFirstPage(force: Boolean = false) {
        if (!force && state.lastFilterSignature == filterSignature) {
            return
        }
        loadJob?.cancel()
        val seq = ++requestSeq
        val filterSnapshot = buildFilter()
        val sigSnapshot = filterSignature

        val filterChanged = state.lastFilterSignature != sigSnapshot
        if (filterChanged) {
            state.items = emptyList()
            state.errorMsg = null
        }
        state.hasMore = true
        state.isLoading = true

        loadJob = scope.launch {
            try {
                val pageResult = repository.loadUnifiedCatalog(
                    page = 0,
                    filter = filterSnapshot,
                )
                if (seq != requestSeq) return@launch
                val uniqueItems = pageResult.items.distinctBy { it.compositeKey }
                state.selectedProviderId = pageResult.sourceProviderId
                state.usedFallback = pageResult.usedFallback
                state.items = uniqueItems
                state.hasMore = uniqueItems.isNotEmpty()
                state.page = 0
                state.errorMsg = null
                state.lastFilterSignature = sigSnapshot
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                state.items = emptyList()
                state.hasMore = false
                state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка загрузки каталога"
                state.lastFilterSignature = sigSnapshot
            } finally {
                if (seq == requestSeq) {
                    state.isLoading = false
                }
            }
        }
    }

    fun loadNextPage() {
        if (state.isLoading || (!state.hasMore && state.errorMsg == null)) return
        val nextPage = state.page + 1
        val providerSnapshot = state.selectedProviderId
        val filterSnapshot = buildFilter()
        loadJob?.cancel()
        val seq = ++requestSeq
        state.isLoading = true

        loadJob = scope.launch {
            try {
                val pageResult = repository.loadUnifiedCatalog(
                    page = nextPage,
                    filter = filterSnapshot,
                    preferredProviderId = providerSnapshot,
                )
                if (seq != requestSeq) return@launch
                state.selectedProviderId = pageResult.sourceProviderId
                state.usedFallback = pageResult.usedFallback
                val prevCount = state.items.size
                val merged = (state.items + pageResult.items).distinctBy { it.compositeKey }
                state.items = merged
                state.errorMsg = null
                if (merged.size == prevCount || pageResult.items.isEmpty()) {
                    state.hasMore = false
                } else {
                    state.page = nextPage
                }
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка загрузки каталога"
            } finally {
                if (seq == requestSeq) {
                    state.isLoading = false
                }
            }
        }
    }

    LaunchedEffect(state.hasMore) {
        if (!state.hasMore && state.errorMsg == null && loadMoreHasFocus) {
            withFrameNanos {}
            val lastKey = state.items.lastOrNull()?.let { "cat:${it.compositeKey}" }
            val focusedLast = lastKey != null && runCatching { focusRequesters[lastKey]?.requestFocus() }.isSuccess
            if (!focusedLast) {
                runCatching { sortRequesters[state.sort]?.requestFocus() }
            }
            loadMoreHasFocus = false
        }
    }

    LaunchedEffect(enabledSignature, state.selectedProviderId) {
        val genresKey = "$enabledSignature|${state.selectedProviderId}"
        if (state.genresLoadedForProvider != genresKey) {
            val (genreProviderId, loadedGenres) = runCatching {
                repository.getUnifiedGenres(preferredProviderId = state.selectedProviderId)
            }.getOrDefault(state.selectedProviderId to emptyList())
            if (loadedGenres.isNotEmpty() || state.genres.isEmpty()) {
                if (state.selectedGenre != null && loadedGenres.none { it.id == state.selectedGenre }) {
                    state.selectedGenre = null
                }
                state.genres = loadedGenres
                state.genresLoadedForProvider = "$enabledSignature|$genreProviderId"
            }
        }
    }

    LaunchedEffect(filterSignature) {
        loadFirstPage(force = false)
    }

    LaunchedEffect(isTopLayer) {
        if (!isTopLayer) return@LaunchedEffect
        val targetKey = state.lastFocusedKey ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (focusRequesters.containsKey(targetKey)) {
            runCatching { focusRequesters[targetKey]?.requestFocus() }
            state.lastFocusedKey = null
        }
    }

    LaunchedEffect(pendingFocusKeyAfterDialog, quickActionTarget) {
        val targetKey = pendingFocusKeyAfterDialog ?: return@LaunchedEffect
        if (quickActionTarget != null) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        val focused = runCatching { focusRequesters[targetKey]?.requestFocus() }.isSuccess
        if (!focused) {
            runCatching { sortRequesters[state.sort]?.requestFocus() }
        }
        pendingFocusKeyAfterDialog = null
    }

    val verticalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 32.dp,
        trailingMargin = 48.dp,
    )
    val horizontalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 24.dp,
        trailingMargin = 40.dp,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right) {
                        val headerVisible = state.listState.layoutInfo.visibleItemsInfo.any { it.key == "cat_header" }
                        if (headerVisible && state.listState.firstVisibleItemIndex == 0) {
                            sortRequesters[state.sort] ?: FocusRequester.Default
                        } else {
                            FocusRequester.Default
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
        val availableWidth = (maxWidth - AniSpacing.ScreenHorizontal * 2).coerceAtLeast(240.dp)
        val posterCols = calculateGridColumns(availableWidth, minCardWidth = 148.dp, spacing = 16.dp)
        val rows = remember(state.items, posterCols) { state.items.chunked(posterCols) }

        Column(modifier = Modifier.fillMaxSize()) {
            // Pinned screen title so scrolling back Up to filters never leaves "Каталог аниме" clipped off-screen
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = AniSpacing.ScreenHorizontal,
                        end = AniSpacing.ScreenHorizontal,
                        top = AniSpacing.ScreenTop,
                        bottom = 8.dp,
                    ),
            ) {
                TvScreenHeader(
                    title = "Каталог аниме",
                    trailing = if (hasCustomFilters) {
                        {
                            TvChip(
                                text = "Сбросить",
                                selected = false,
                                accentColor = AniColors.AccentCoral,
                                modifier = Modifier.testTag("cat_quick_reset"),
                                onClick = { resetFiltersAndFocusTop() },
                            )
                        }
                    } else {
                        null
                    },
                )
            }

            CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
                LazyColumn(
                    state = state.listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(
                        start = AniSpacing.ScreenHorizontal,
                        end = AniSpacing.ScreenHorizontal,
                        top = 4.dp,
                        bottom = 28.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    item(key = "cat_header") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // Sort & status filters
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    modifier = Modifier.onFocusChanged { focusState ->
                                        if (focusState.hasFocus &&
                                            (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0)
                                        ) {
                                            scope.launch { state.listState.animateScrollToItem(0, 0) }
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                items(CatalogSort.entries, key = { "sort_${it.name}" }) { s ->
                                    TvChip(
                                        text = s.labelRu,
                                        selected = state.sort == s,
                                        modifier = Modifier.focusRequester(sortRequesters.getValue(s)),
                                        onClick = { state.sort = s },
                                    )
                                }
                                item(key = "sort_status_gap") { Spacer(Modifier.width(10.dp)) }
                                items(CatalogStatus.entries, key = { "status_${it.name}" }) { st ->
                                    TvChip(
                                        text = st.labelRu,
                                        selected = state.status == st,
                                        accentColor = AniColors.AccentCyan,
                                        onClick = { state.status = st },
                                    )
                                }
                            }
                        }

                        // Type filters
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Тип:",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                modifier = Modifier.width(56.dp),
                                maxLines = 1,
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(CatalogType.entries, key = { it.name }) { type ->
                                        TvChip(
                                            text = type.labelRu,
                                            selected = state.selectedType == type,
                                            accentColor = AniColors.AccentGold,
                                            onClick = { state.selectedType = type },
                                        )
                                    }
                                }
                            }
                        }

                        // Year presets
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Год:",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                modifier = Modifier.width(56.dp),
                                maxLines = 1,
                            )
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(YearFilterPreset.entries, key = { it.name }) { preset ->
                                        TvChip(
                                            text = preset.label,
                                            selected = state.selectedYearPreset == preset,
                                            accentColor = AniColors.AccentEmerald,
                                            onClick = { state.selectedYearPreset = preset },
                                        )
                                    }
                                }
                            }
                        }

                        // Dynamic genres
                        if (state.genres.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "Жанр:",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.TextSecondary,
                                    modifier = Modifier.width(56.dp),
                                    maxLines = 1,
                                )
                                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        item(key = "genre_all") {
                                            TvChip(
                                                text = "Все жанры",
                                                selected = state.selectedGenre == null,
                                                accentColor = Color(0xFF8B5CF6),
                                                onClick = { state.selectedGenre = null },
                                            )
                                        }
                                        items(state.genres.distinctBy { it.id }, key = { it.id }) { genre ->
                                            TvChip(
                                                text = genre.name,
                                                selected = state.selectedGenre == genre.id,
                                                accentColor = Color(0xFF8B5CF6),
                                                onClick = {
                                                    state.selectedGenre = if (state.selectedGenre == genre.id) null else genre.id
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.isLoading && state.items.isEmpty() && state.errorMsg == null) {
                    item(key = "cat_loading") {
                        Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = AniColors.AccentCoral)
                        }
                    }
                } else if (state.errorMsg != null && state.items.isEmpty()) {
                    item(key = "cat_err") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(AniColors.BgSurface)
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(18.dp))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = state.errorMsg.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = AniColors.AccentCoral,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Если источник заблокирован провайдером, включите DNS (DoH) в настройках.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvActionButton(
                                    text = if (state.isLoading) "Загрузка..." else "Повторить",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    onClick = {
                                        if (!state.isLoading) {
                                            loadFirstPage(force = true)
                                        }
                                    },
                                )
                                TvActionButton(
                                    text = "Настройки DNS",
                                    icon = Icons.Rounded.Settings,
                                    onClick = onOpenSettings,
                                )
                            }
                        }
                    }
                } else if (state.items.isEmpty()) {
                    item(key = "cat_empty") {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = "По выбранным фильтрам ничего не найдено.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = AniColors.TextSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            TvActionButton(
                                text = "Сбросить фильтры",
                                primary = true,
                                onClick = { resetFiltersAndFocusTop() },
                            )
                        }
                    }
                } else {
                    itemsIndexed(rows, key = { idx, _ -> "cat_row_${posterCols}_$idx" }) { _, rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            rowItems.forEach { anime ->
                                val cardKey = "cat:${anime.compositeKey}"
                                AnimePosterCard(
                                    item = anime,
                                    cardWidth = null,
                                    modifier = Modifier.weight(1f),
                                    focusRequester = requesterFor(cardKey),
                                    onFocused = {
                                        repository.prefetchAnimeDetails(anime.providerId, anime.id)
                                    },
                                    onClick = {
                                        state.lastFocusedKey = cardKey
                                        onOpenAnime(anime.providerId, anime.id)
                                    },
                                    onLongClick = {
                                        quickActionTarget = anime to cardKey
                                    },
                                )
                            }
                            repeat(posterCols - rowItems.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    if (state.items.isNotEmpty() && (state.hasMore || state.errorMsg != null)) {
                        item(key = "cat_more") {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (state.errorMsg != null) {
                                    Text(
                                        text = state.errorMsg.orEmpty(),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AniColors.AccentCoral,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                                TvActionButton(
                                    text = when {
                                        state.isLoading -> "Загрузка..."
                                        state.errorMsg != null -> "Повторить загрузку"
                                        else -> "Загрузить ещё"
                                    },
                                    icon = if (state.errorMsg != null) Icons.Rounded.Refresh else null,
                                    primary = true,
                                    modifier = Modifier.onFocusChanged { loadMoreHasFocus = it.hasFocus },
                                    onClick = {
                                        if (!state.isLoading) {
                                            loadNextPage()
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            }
        }
    }

    quickActionTarget?.let { (anime, cardKey) ->
        val canonicalId = AnimeIdentityLogic.lookupCanonicalId(
            providerId = anime.providerId,
            animeId = anime.id,
            canonicalByProviderKey = canonicalMap,
            fallbackKey = anime.compositeKey,
        )
        val libEntry = libraryByKey[anime.compositeKey] ?: libraryByKey[canonicalId]
        val isFav = libEntry?.isFavorite == true || libEntry?.listType == WatchListType.FAVORITE.name
        val currentList = libEntry?.listType
            ?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
            ?.takeIf { it != WatchListType.FAVORITE }

        AnimeQuickActionsDialog(
            anime = anime,
            isFavorite = isFav,
            currentListType = currentList,
            onPrimaryAction = {
                quickActionTarget = null
                state.lastFocusedKey = cardKey
                onOpenAnime(anime.providerId, anime.id)
            },
            onToggleFavorite = {
                scope.launch { repository.toggleFavorite(anime) }
            },
            onSetListType = { newList ->
                scope.launch { repository.setAnimeListStatus(anime, newList) }
            },
            onDismiss = {
                quickActionTarget = null
                pendingFocusKeyAfterDialog = cardKey
            },
        )
    }
}
