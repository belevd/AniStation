package com.anistation.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSort
import com.anistation.tv.domain.model.CatalogStatus
import com.anistation.tv.domain.model.CatalogType
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.ContinueWatchingCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.launch

private enum class LibraryTab(val label: String) {
    HISTORY("История"),
    WATCHING("Смотрю"),
    PLANNED("В планах"),
    COMPLETED("Просмотрено"),
    FAVORITE("Избранное"),
}

@Composable
fun LibraryScreen(
    repository: AnimeRepository,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val history by repository.continueWatchingFlow.collectAsState(initial = emptyList())
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())

    var selectedTab by remember { mutableStateOf(LibraryTab.HISTORY) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    var isSyncing by remember { mutableStateOf(false) }

    val filteredLibrary = remember(selectedTab, allLibrary) {
        when (selectedTab) {
            LibraryTab.HISTORY -> emptyList()
            LibraryTab.WATCHING -> allLibrary.filter { it.listType == WatchListType.WATCHING.name }
            LibraryTab.PLANNED -> allLibrary.filter { it.listType == WatchListType.PLANNED.name }
            LibraryTab.COMPLETED -> allLibrary.filter { it.listType == WatchListType.COMPLETED.name }
            LibraryTab.FAVORITE -> allLibrary.filter { it.isFavorite || it.listType == WatchListType.FAVORITE.name }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(LibraryTab.entries) { tab ->
                    TvChip(
                        text = tab.label,
                        selected = tab == selectedTab,
                        onClick = { selectedTab = tab },
                    )
                }
            }
        }

        if (selectedTab == LibraryTab.HISTORY) {
            if (history.isEmpty()) {
                item(key = "empty_history") {
                    Text(
                        text = "История просмотров пока пуста. Включите любую серию — AniStation автоматически запомнит точное время остановки.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AniColors.TextSecondary,
                    )
                }
            } else {
                val rows = history.chunked(3)
                itemsIndexed(rows, key = { idx, _ -> "hist_row_$idx" }) { _, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        rowItems.forEach { entry ->
                            ContinueWatchingCard(
                                entry = entry,
                                onClick = { onOpenAnime(entry.providerId, entry.animeId) },
                            )
                        }
                    }
                }
            }
        } else {
            if (filteredLibrary.isEmpty()) {
                item(key = "empty_list") {
                    Text(
                        text = "В списке «${selectedTab.label}» пока нет аниме. Добавьте тайтл со страницы аниме или синхронизируйте аккаунт YummyAnime.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AniColors.TextSecondary,
                    )
                }
            } else {
                val rows = filteredLibrary.chunked(5)
                itemsIndexed(rows, key = { idx, _ -> "lib_row_${selectedTab.name}_$idx" }) { _, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        rowItems.forEach { entry ->
                            AnimePosterCard(
                                item = AnimeItem(
                                    providerId = entry.providerId,
                                    id = entry.animeId,
                                    title = entry.title,
                                    posterUrl = entry.posterUrl,
                                    year = entry.year,
                                    rating = entry.rating,
                                ),
                                onClick = { onOpenAnime(entry.providerId, entry.animeId) },
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class YearPreset(val label: String, val range: Pair<Int?, Int?>) {
    ALL("Все годы", null to null),
    Y2026("2026", 2026 to 2026),
    Y2025("2025", 2025 to 2025),
    Y2024("2024", 2024 to 2024),
    Y2020_2023("2020–2023", 2020 to 2023),
    BEFORE_2020("До 2020", null to 2019),
}

@Composable
fun CatalogScreen(
    repository: AnimeRepository,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val providers = remember(settings.enabledProviders) {
        repository.registry.activeProviders(settings.enabledProviders)
    }

    var selectedProviderId by remember(providers) { mutableStateOf(providers.firstOrNull()?.id ?: "yummy") }
    var sort by remember { mutableStateOf(CatalogSort.POPULAR) }
    var status by remember { mutableStateOf(CatalogStatus.ALL) }
    var selectedType by remember { mutableStateOf(CatalogType.ALL) }
    var selectedYearPreset by remember { mutableStateOf(YearPreset.ALL) }
    var genres by remember { mutableStateOf<List<GenreOption>>(emptyList()) }
    var selectedGenre by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var items by remember { mutableStateOf<List<AnimeItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }
    var loadMoreJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    fun buildFilter(): CatalogFilter {
        val yearRange = selectedYearPreset.range
        return CatalogFilter(
            sort = sort,
            status = status,
            genre = selectedGenre,
            type = selectedType,
            yearFrom = yearRange.first,
            yearTo = yearRange.second,
        )
    }

    fun loadNextPage() {
        val nextPage = page + 1
        val providerSnapshot = selectedProviderId
        val filterSnapshot = buildFilter()
        loadMoreJob?.cancel()
        loadMoreJob = scope.launch {
            isLoading = true
            errorMsg = null
            runCatching {
                repository.loadCatalog(providerSnapshot, nextPage, filterSnapshot)
            }.onSuccess { loaded ->
                if (selectedProviderId == providerSnapshot) {
                    items = (items + loaded).distinctBy { it.compositeKey }
                    page = nextPage
                }
            }.onFailure { err ->
                if (err !is kotlinx.coroutines.CancellationException) {
                    errorMsg = err.message ?: "Ошибка загрузки каталога"
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(selectedProviderId) {
        selectedGenre = null
        genres = emptyList()
        genres = runCatching { repository.getGenres(selectedProviderId) }.getOrDefault(emptyList())
    }

    LaunchedEffect(
        selectedProviderId,
        sort,
        status,
        selectedType,
        selectedYearPreset,
        selectedGenre,
        reloadTick,
    ) {
        loadMoreJob?.cancel()
        isLoading = true
        errorMsg = null
        runCatching {
            repository.loadCatalog(selectedProviderId, 0, buildFilter())
        }.onSuccess { loaded ->
            items = loaded.distinctBy { it.compositeKey }
            page = 0
        }.onFailure { err ->
            items = emptyList()
            errorMsg = err.message ?: "Ошибка загрузки каталога"
        }
        isLoading = false
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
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
                            selected = provider.id == selectedProviderId,
                            accentColor = Color(provider.accentColorHex),
                            onClick = {
                                if (selectedProviderId != provider.id) {
                                    loadMoreJob?.cancel()
                                    selectedProviderId = provider.id
                                    selectedGenre = null
                                    genres = emptyList()
                                }
                            },
                        )
                    }
                }

                // Sort & status filters
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(CatalogSort.entries) { s ->
                        TvChip(
                            text = s.labelRu,
                            selected = sort == s,
                            onClick = { sort = s },
                        )
                    }
                    item { Spacer(Modifier.width(10.dp)) }
                    items(CatalogStatus.entries) { st ->
                        TvChip(
                            text = st.labelRu,
                            selected = status == st,
                            accentColor = AniColors.AccentCyan,
                            onClick = { status = st },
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
                                selected = selectedType == type,
                                accentColor = AniColors.AccentGold,
                                onClick = { selectedType = type },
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
                        items(YearPreset.entries, key = { it.name }) { preset ->
                            TvChip(
                                text = preset.label,
                                selected = selectedYearPreset == preset,
                                accentColor = AniColors.AccentEmerald,
                                onClick = { selectedYearPreset = preset },
                            )
                        }
                    }
                }

                // Dynamic genres
                if (genres.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("Жанр:", style = MaterialTheme.typography.bodyMedium, color = AniColors.TextSecondary)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "genre_all") {
                                TvChip(
                                    text = "Все жанры",
                                    selected = selectedGenre == null,
                                    accentColor = Color(0xFF8B5CF6),
                                    onClick = { selectedGenre = null },
                                )
                            }
                            items(genres.distinctBy { it.id }, key = { it.id }) { genre ->
                                TvChip(
                                    text = genre.name,
                                    selected = selectedGenre == genre.id,
                                    accentColor = Color(0xFF8B5CF6),
                                    onClick = {
                                        selectedGenre = if (selectedGenre == genre.id) null else genre.id
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (isLoading && items.isEmpty()) {
            item(key = "cat_loading") {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AniColors.AccentCoral)
                }
            }
        } else if (errorMsg != null && items.isEmpty()) {
            item(key = "cat_err") {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(errorMsg.orEmpty(), color = AniColors.AccentCoral)
                    Spacer(Modifier.height(12.dp))
                    TvActionButton(
                        text = "Повторить",
                        icon = Icons.Rounded.Refresh,
                        primary = true,
                        onClick = { reloadTick++ },
                    )
                }
            }
        } else if (items.isEmpty()) {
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
                            sort = CatalogSort.POPULAR
                            status = CatalogStatus.ALL
                            selectedType = CatalogType.ALL
                            selectedYearPreset = YearPreset.ALL
                            selectedGenre = null
                        },
                    )
                }
            }
        } else {
            val rows = items.chunked(5)
            itemsIndexed(rows, key = { idx, _ -> "cat_row_$idx" }) { _, rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    rowItems.forEach { anime ->
                        AnimePosterCard(
                            item = anime,
                            onClick = { onOpenAnime(anime.providerId, anime.id) },
                        )
                    }
                }
            }

            if (items.isNotEmpty()) {
                item(key = "cat_more") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (isLoading) {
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
