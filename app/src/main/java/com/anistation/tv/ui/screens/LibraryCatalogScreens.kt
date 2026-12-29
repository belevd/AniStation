package com.anistation.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.CatalogType
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.ContinueWatchingCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.navigation.CatalogTabState
import com.anistation.tv.ui.navigation.LibrarySort
import com.anistation.tv.ui.navigation.LibraryTabSelection
import com.anistation.tv.ui.navigation.LibraryTabState
import com.anistation.tv.ui.navigation.YearFilterPreset
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LibraryScreen(
    repository: AnimeRepository,
    state: LibraryTabState,
    isTopLayer: Boolean = true,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val history by repository.watchHistoryFlow.collectAsState(initial = emptyList())
    val allWatchStates by repository.allWatchStatesFlow.collectAsState(initial = emptyList())
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())

    var syncStatus by remember { mutableStateOf<String?>(null) }
    var isSyncing by remember { mutableStateOf(false) }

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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right || direction == FocusDirection.Enter) {
                        tabRequesters[state.selectedTab] ?: FocusRequester.Default
                    } else {
                        FocusRequester.Default
                    }
                }
                exit = { direction ->
                    if (direction == FocusDirection.Down) {
                        FocusRequester.Cancel
                    } else {
                        FocusRequester.Default
                    }
                }
            }
            .focusGroup(),
    ) {
        val availableWidth = (maxWidth - 64.dp).coerceAtLeast(240.dp)
        val historyCols = calculateGridColumns(availableWidth, minCardWidth = 240.dp, spacing = 16.dp)
        val posterCols = calculateGridColumns(availableWidth, minCardWidth = 148.dp, spacing = 16.dp)

        LazyColumn(
            state = state.listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "lib_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Моя библиотека", style = MaterialTheme.typography.headlineMedium)
                        syncStatus?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = AniColors.AccentEmerald)
                        }
                    }
                    if (settings.yummyAccount.isLoggedIn) {
                        TvActionButton(
                            text = if (isSyncing) "Синхронизация..." else "Синхронизировать YummyAnime",
                            icon = Icons.Rounded.Sync,
                            primary = true,
                            onClick = {
                                if (!isSyncing) {
                                    scope.launch {
                                        isSyncing = true
                                        syncStatus = repository.syncYummyCloudData().fold(
                                            onSuccess = { it },
                                            onFailure = { "Ошибка синхронизации: ${it.message}" },
                                        )
                                        isSyncing = false
                                    }
                                }
                            },
                        )
                    }
                }
            }

            item(key = "lib_tabs") {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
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

            item(key = "lib_controls") {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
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
                    item(key = "lib_controls_gap") {
                        Spacer(Modifier.width(8.dp))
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

            if (state.selectedTab == LibraryTabSelection.HISTORY) {
                if (filteredHistory.isEmpty()) {
                    item(key = "empty_history") {
                        if (state.onlyWithNewEpisodes && history.isNotEmpty()) {
                            LibraryEmptyFilteredState(
                                tabLabel = state.selectedTab.label,
                                onResetFilter = { state.onlyWithNewEpisodes = false },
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
                    val rows = filteredHistory.chunked(historyCols)
                    itemsIndexed(
                        rows,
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
                                onResetFilter = { state.onlyWithNewEpisodes = false },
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
                    val rows = filteredLibrary.chunked(posterCols)
                    itemsIndexed(
                        rows,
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
                                AnimePosterCard(
                                    item = AnimeItem(
                                        providerId = entry.providerId,
                                        id = entry.animeId,
                                        title = entry.title,
                                        posterUrl = entry.posterUrl,
                                        year = entry.year,
                                        rating = entry.rating,
                                    ),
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
    val providers = remember(settings.enabledProviders) {
        repository.registry.activeProviders(settings.enabledProviders)
    }

    var loadJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }

    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    LaunchedEffect(providers) {
        if (providers.isNotEmpty() && providers.none { it.id == state.selectedProviderId }) {
            state.selectedProviderId = providers.first().id
        }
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
        append(state.selectedProviderId).append('|')
        append(state.sort.name).append('|')
        append(state.status.name).append('|')
        append(state.selectedType.name).append('|')
        append(state.selectedYearPreset.name).append('|')
        append(state.selectedGenre.orEmpty())
    }

    fun loadFirstPage(force: Boolean = false) {
        if (!force && state.lastFilterSignature == filterSignature) {
            return
        }
        loadJob?.cancel()
        val seq = ++requestSeq
        val providerSnapshot = state.selectedProviderId
        val filterSnapshot = buildFilter()
        val sigSnapshot = filterSignature

        if (state.lastFilterSignature != sigSnapshot) {
            state.items = emptyList()
        }
        state.isLoading = true
        state.errorMsg = null

        loadJob = scope.launch {
            try {
                val loaded = repository.loadCatalog(providerSnapshot, 0, filterSnapshot)
                if (seq != requestSeq) return@launch
                state.items = loaded.distinctBy { it.compositeKey }
                state.page = 0
                state.lastFilterSignature = sigSnapshot
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                state.items = emptyList()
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
        val nextPage = state.page + 1
        val providerSnapshot = state.selectedProviderId
        val filterSnapshot = buildFilter()
        loadJob?.cancel()
        val seq = ++requestSeq
        state.isLoading = true
        state.errorMsg = null

        loadJob = scope.launch {
            try {
                val loaded = repository.loadCatalog(providerSnapshot, nextPage, filterSnapshot)
                if (seq != requestSeq) return@launch
                if (state.selectedProviderId == providerSnapshot) {
                    state.items = (state.items + loaded).distinctBy { it.compositeKey }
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

    LaunchedEffect(state.selectedProviderId) {
        if (state.genresLoadedForProvider != state.selectedProviderId) {
            val providerId = state.selectedProviderId
            state.selectedGenre = null
            state.genres = emptyList()
            val loadedGenres = runCatching { repository.getGenres(providerId) }.getOrDefault(emptyList())
            if (state.selectedProviderId == providerId) {
                state.genres = loadedGenres
                state.genresLoadedForProvider = providerId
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

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
    ) {
        val availableWidth = (maxWidth - 64.dp).coerceAtLeast(240.dp)
        val posterCols = calculateGridColumns(availableWidth, minCardWidth = 148.dp, spacing = 16.dp)

        LazyColumn(
            state = state.listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item(key = "cat_header") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Каталоги и фильтры", style = MaterialTheme.typography.headlineMedium)

                    // Provider selector
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(providers, key = { it.id }) { provider ->
                            TvChip(
                                text = provider.displayName,
                                selected = provider.id == state.selectedProviderId,
                                accentColor = Color(provider.accentColorHex),
                                onClick = {
                                    if (state.selectedProviderId != provider.id) {
                                        loadJob?.cancel()
                                        state.selectedProviderId = provider.id
                                        state.selectedGenre = null
                                        state.genres = emptyList()
                                        state.genresLoadedForProvider = null
                                    }
                                },
                            )
                        }
                    }

                    // Sort & status filters
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CatalogSort.entries, key = { "sort_${it.name}" }) { s ->
                            TvChip(
                                text = s.labelRu,
                                selected = state.sort == s,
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

                    // Type filters
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Тип:", style = MaterialTheme.typography.bodyMedium, color = AniColors.TextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                    // Year presets
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Год:", style = MaterialTheme.typography.bodyMedium, color = AniColors.TextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

                    // Dynamic genres
                    if (state.genres.isNotEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Жанр:", style = MaterialTheme.typography.bodyMedium, color = AniColors.TextSecondary)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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

            if (state.isLoading && state.items.isEmpty()) {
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
                                text = "Повторить",
                                icon = Icons.Rounded.Refresh,
                                primary = true,
                                onClick = { loadFirstPage(force = true) },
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
                            onClick = {
                                state.sort = CatalogSort.POPULAR
                                state.status = CatalogStatus.ALL
                                state.selectedType = CatalogType.ALL
                                state.selectedYearPreset = YearFilterPreset.ALL
                                state.selectedGenre = null
                            },
                        )
                    }
                }
            } else {
                val rows = state.items.chunked(posterCols)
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
                                onClick = {
                                    state.lastFocusedKey = cardKey
                                    onOpenAnime(anime.providerId, anime.id)
                                },
                            )
                        }
                        repeat(posterCols - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }

                if (state.items.isNotEmpty()) {
                    item(key = "cat_more") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (state.isLoading) {
                                CircularProgressIndicator(color = AniColors.AccentCoral)
                            } else {
                                TvActionButton(
                                    text = "Загрузить ещё",
                                    primary = true,
                                    onClick = { loadNextPage() },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
