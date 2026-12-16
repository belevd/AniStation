package com.anistation.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import com.anistation.tv.ui.components.AnimeCoverImage
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.ContinueWatchingCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.providerBadgeColor
import com.anistation.tv.ui.components.providerShortName
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

private val HeroCardShape = RoundedCornerShape(22.dp)
private val HeroHorizontalGradient = Brush.horizontalGradient(
    colorStops = arrayOf(
        0.0f to Color(0xF5090B12),
        0.52f to Color(0xD8090B12),
        0.82f to Color(0x55090B12),
        1.0f to Color(0x22090B12),
    ),
)
private val HeroVerticalGradient = Brush.verticalGradient(
    colors = listOf(Color.Transparent, Color(0xCC090B12)),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    repository: AnimeRepository,
    state: HomeTabState,
    isTopLayer: Boolean = true,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onOpenSearch: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val continueWatching by repository.continueWatchingFlow.collectAsState(initial = emptyList())
    val activeProviders = remember(settings.enabledProviders) {
        repository.registry.activeProviders(settings.enabledProviders)
    }

    val visibleContinue = remember(continueWatching, state.selectedProviderFilter) {
        val filter = state.selectedProviderFilter
        if (filter == null) continueWatching else continueWatching.filter { it.providerId == filter }
    }

    var reloadJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }
    var heroHasFocus by remember { mutableStateOf(false) }
    var cwActionEntry by remember { mutableStateOf<AnimeWatchStateEntity?>(null) }
    var pendingFocusKeyAfterDialog by remember { mutableStateOf<String?>(null) }
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    LaunchedEffect(pendingFocusKeyAfterDialog, cwActionEntry) {
        val targetKey = pendingFocusKeyAfterDialog ?: return@LaunchedEffect
        if (cwActionEntry != null) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        val focused = runCatching { focusRequesters[targetKey]?.requestFocus() }.isSuccess
        if (!focused) {
            runCatching { focusRequesters["filter_all"]?.requestFocus() }
        }
        pendingFocusKeyAfterDialog = null
    }

    // #33: Whenever D-pad focus enters the HeroBanner from below, scroll the LazyColumn all the way
    // back to (0, 0) so the entire banner (artwork, title, metadata, and buttons) is visible at once.
    LaunchedEffect(heroHasFocus) {
        if (heroHasFocus) {
            withFrameNanos {}
            if (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0) {
                state.listState.animateScrollToItem(index = 0, scrollOffset = 0)
            }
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
            if (state.heroItem?.providerId != filterSnapshot) {
                state.heroItem = null
            }
        }

        state.isLoading = true
        state.errorMsg = null

        reloadJob = scope.launch {
            try {
                val rawLoaded = repository.loadHomeSections(filterSnapshot)
                if (seq != requestSeq) return@launch
                val loaded = if (filterSnapshot != null) {
                    rawLoaded.filter { it.providerId == filterSnapshot }
                } else {
                    rawLoaded
                }
                Snapshot.withMutableSnapshot {
                    state.sections = loaded
                    state.hasLoadedOnce = true
                    state.lastLoadedSignature = signature
                    if (state.heroItem == null || loaded.none { s -> s.items.any { it.compositeKey == state.heroItem?.compositeKey } }) {
                        state.heroItem = loaded.firstOrNull()?.items?.firstOrNull()
                    }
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

    LaunchedEffect(Unit) {
        runCatching { repository.checkForNewEpisodes() }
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

    CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
    LazyColumn(
        state = state.listState,
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
        contentPadding = PaddingValues(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        // 1. Cinematic Hero Banner (fixed height -> zero vertical jump on D-pad navigation)
        item(key = "hero", contentType = "hero") {
            HeroBanner(
                itemProvider = { state.heroItem },
                watchFocusRequester = requesterFor("hero:watch"),
                detailsFocusRequester = requesterFor("hero:details"),
                onFocusAreaChanged = { hasFocus -> heroHasFocus = hasFocus },
                onOpen = { item, key ->
                    state.lastFocusedKey = key
                    onOpenAnime(item.providerId, item.id)
                },
                onOpenSearch = onOpenSearch,
            )
        }

        // 2. Source Filter Bar (always mounted as LazyRow so chips never clip or drop focus)
        item(key = "source_filter", contentType = "source_filter") {
            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item(key = "filter_all") {
                    TvChip(
                        text = "Все источники",
                        selected = state.selectedProviderFilter == null,
                        modifier = Modifier.focusRequester(requesterFor("filter_all")),
                        onClick = {
                            if (state.selectedProviderFilter != null) {
                                state.selectedProviderFilter = null
                            }
                        },
                    )
                }
                items(activeProviders, key = { "filter_${it.id}" }) { provider ->
                    TvChip(
                        text = provider.displayName,
                        selected = state.selectedProviderFilter == provider.id,
                        accentColor = Color(provider.accentColorHex),
                        onClick = {
                            if (state.selectedProviderFilter != provider.id) {
                                state.selectedProviderFilter = provider.id
                            }
                        },
                    )
                }
                item(key = "filter_refresh") {
                    TvChip(
                        text = if (isLoading) "Обновление..." else "Обновить",
                        selected = false,
                        onClick = { reload(force = true) },
                    )
                }
            }
            }
        }

        // Inline refresh indicator when reloading over existing content
        if (isLoading && sections.isNotEmpty()) {
            item(key = "refreshing_inline") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        color = AniColors.AccentCoral,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Обновление каталога...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                    )
                }
            }
        }

        // 3. Continue Watching Row (filtered by selected provider when active)
        if (visibleContinue.isNotEmpty()) {
            item(key = "continue_watching", contentType = "continue_watching") {
                Column {
                    Row(
                        modifier = Modifier.padding(horizontal = 32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Продолжить просмотр", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${visibleContinue.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = AniColors.AccentCoral,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = "• Удерживайте OK для действий",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextMuted,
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

        // 4. Loading / Error / Empty States
        if (isLoading && sections.isEmpty()) {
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
                            text = "Повторить",
                            icon = Icons.Rounded.Refresh,
                            primary = true,
                            onClick = { reload(force = true) },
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
                            text = "Повторить",
                            icon = Icons.Rounded.Refresh,
                            primary = true,
                            onClick = { reload(force = true) },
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

        // 5. Provider Catalog Sections
        items(sections, key = { it.id }, contentType = { "section_row" }) { section ->
            Column {
                Row(
                    modifier = Modifier.padding(horizontal = 32.dp),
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
                    Text(section.title, style = MaterialTheme.typography.headlineSmall)
                    section.subtitle?.let { sub ->
                        Spacer(Modifier.width(12.dp))
                        Text(sub, style = MaterialTheme.typography.bodyMedium, color = AniColors.TextMuted)
                    }
                }
                Spacer(Modifier.height(6.dp))
                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                LazyRow(
                    state = state.rowStateFor(section.id),
                    contentPadding = PaddingValues(horizontal = 32.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(section.items, key = { it.compositeKey }, contentType = { "poster_card" }) { anime ->
                        val cardKey = "sec:${section.id}:${anime.compositeKey}"
                        AnimePosterCard(
                            item = anime,
                            focusRequester = requesterFor(cardKey),
                            onClick = {
                                state.lastFocusedKey = cardKey
                                onOpenAnime(anime.providerId, anime.id)
                            },
                            onFocused = {
                                val heroVisible = state.listState.firstVisibleItemIndex == 0 &&
                                    state.listState.firstVisibleItemScrollOffset < 180
                                if (heroVisible && state.heroItem?.compositeKey != anime.compositeKey) {
                                    state.heroItem = anime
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

    cwActionEntry?.let { entry ->
        val nextFocusKeyAfterRemoval = remember(entry.compositeKey, visibleContinue) {
            val idx = visibleContinue.indexOfFirst { it.compositeKey == entry.compositeKey }
            val neighbor = visibleContinue.getOrNull(idx + 1) ?: visibleContinue.getOrNull(idx - 1)
            neighbor?.let { "cw:${it.compositeKey}" } ?: "filter_all"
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
}

@Composable
private fun ContinueWatchingActionDialog(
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
    itemProvider: () -> AnimeItem?,
    watchFocusRequester: FocusRequester,
    detailsFocusRequester: FocusRequester,
    onFocusAreaChanged: (Boolean) -> Unit,
    onOpen: (AnimeItem, String) -> Unit,
    onOpenSearch: () -> Unit,
) {
    val item = itemProvider()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(256.dp)
            .padding(horizontal = 32.dp, vertical = 10.dp)
            .testTag("home_hero_banner")
            .onFocusChanged { onFocusAreaChanged(it.hasFocus) }
            .clip(HeroCardShape)
            .background(AniColors.BgSurface)
            .border(1.dp, AniColors.BorderSubtle, HeroCardShape),
    ) {
        if (item != null) {
            AnimeCoverImage(
                url = item.backdropUrl ?: item.posterUrl,
                title = item.title,
                providerId = item.providerId,
                contentScale = ContentScale.Crop,
                targetWidth = 640.dp,
                targetHeight = 256.dp,
                modifier = Modifier.fillMaxSize(),
            )
            // Cinema gradient overlay (left dark for typography, right artwork visible)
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
                    .fillMaxWidth(0.68f)
                    .align(Alignment.CenterStart)
                    .padding(horizontal = 28.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(providerBadgeColor(item.providerId))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = providerShortName(item.providerId),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            maxLines = 1,
                        )
                    }
                    item.rating?.takeIf { it > 0.0 }?.let { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = AniColors.AccentGold,
                                modifier = Modifier.size(14.dp),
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
                    item.status?.takeIf { it.isNotBlank() }?.let {
                        Text(
                            text = "• $it",
                            color = AniColors.TextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                if (item.genres.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.genres.take(4).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.AccentCoral,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.description.replace("\n", " "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Смотреть",
                        icon = Icons.Rounded.PlayArrow,
                        primary = true,
                        modifier = Modifier
                            .focusRequester(watchFocusRequester)
                            .testTag("home_hero_watch_button"),
                        onClick = { onOpen(item, "hero:watch") },
                    )
                    TvActionButton(
                        text = "Подробнее",
                        icon = Icons.Rounded.Info,
                        modifier = Modifier.focusRequester(detailsFocusRequester),
                        onClick = { onOpen(item, "hero:details") },
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(28.dp),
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
                    onClick = onOpenSearch,
                )
            }
        }
    }
}
