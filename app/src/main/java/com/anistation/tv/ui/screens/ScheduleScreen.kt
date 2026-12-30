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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.AnimeQuickActionsDialog
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.TvScreenHeader
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.ScheduleTabState
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private data class ScheduleDayTab(
    val dayOfWeek: Int,
    val shortLabel: String,
    val fullLabel: String,
)

private val SCHEDULE_DAYS = listOf(
    ScheduleDayTab(1, "Пн", "Понедельник"),
    ScheduleDayTab(2, "Вт", "Вторник"),
    ScheduleDayTab(3, "Ср", "Среда"),
    ScheduleDayTab(4, "Чт", "Четверг"),
    ScheduleDayTab(5, "Пт", "Пятница"),
    ScheduleDayTab(6, "Сб", "Суббота"),
    ScheduleDayTab(7, "Вс", "Воскресенье"),
)

internal fun formatReleasesCount(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "релизов"
        mod10 == 1 -> "релиз"
        mod10 in 2..4 -> "релиза"
        else -> "релизов"
    }
    return "$count $word"
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun ScheduleScreen(
    repository: AnimeRepository,
    state: ScheduleTabState,
    isTopLayer: Boolean = true,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val today = remember { ScheduleTabState.todayIsoDayOfWeek() }
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())
    val libraryByKey = remember(allLibrary, canonicalMap) {
        LibraryLogic.indexLibraryByCanonicalOrKey(allLibrary, canonicalMap)
    }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }
    var quickActionTarget by remember { mutableStateOf<Pair<AnimeItem, String>?>(null) }
    var pendingFocusKeyAfterDialog by remember { mutableStateOf<String?>(null) }

    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }
    val dayTabRequesters = remember {
        SCHEDULE_DAYS.associate { it.dayOfWeek to FocusRequester() }
    }

    fun reload(force: Boolean = false) {
        if (!force && state.hasLoadedOnce) return
        loadJob?.cancel()
        val seq = ++requestSeq
        state.isLoading = true
        if (state.scheduleByDay.isNotEmpty()) {
            state.errorMsg = null
        }

        loadJob = scope.launch {
            try {
                val loaded = repository.loadSchedule(forceRefresh = force)
                if (seq != requestSeq) return@launch
                state.scheduleByDay = loaded
                state.errorMsg = null
                state.hasLoadedOnce = true
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Не удалось загрузить расписание релизов"
            } finally {
                if (seq == requestSeq) {
                    state.isLoading = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        reload(force = false)
    }

    LaunchedEffect(isTopLayer, state.hasLoadedOnce) {
        if (!isTopLayer || !state.hasLoadedOnce) return@LaunchedEffect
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
            runCatching { dayTabRequesters[state.selectedDay]?.requestFocus() }
        }
        pendingFocusKeyAfterDialog = null
    }

    val activeDayTab = SCHEDULE_DAYS.firstOrNull { it.dayOfWeek == state.selectedDay } ?: SCHEDULE_DAYS.first()
    val dayEntries = state.scheduleByDay[state.selectedDay].orEmpty()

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
                        dayTabRequesters[state.selectedDay] ?: FocusRequester.Default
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
        val rows = remember(dayEntries, posterCols) { dayEntries.chunked(posterCols) }

        Column(modifier = Modifier.fillMaxSize()) {
            // Pinned Header + Day Tabs so returning Up never leaves the header clipped off-screen
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = AniSpacing.ScreenHorizontal,
                        end = AniSpacing.ScreenHorizontal,
                        top = AniSpacing.ScreenTop,
                        bottom = 10.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val daySubtitle = buildString {
                    append(activeDayTab.fullLabel)
                    if (state.selectedDay == today) append(" • Сегодня")
                    if (!state.isLoading && state.errorMsg == null) {
                        append(" • ${formatReleasesCount(dayEntries.size)}")
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TvScreenHeader(
                        title = "Расписание онгоингов",
                        subtitle = daySubtitle,
                        trailing = {
                            if (state.isLoading && state.scheduleByDay.isNotEmpty()) {
                                CircularProgressIndicator(
                                    color = AniColors.AccentCoral,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            TvActionButton(
                                text = if (state.isLoading) "Обновление..." else "Обновить",
                                icon = Icons.Rounded.Refresh,
                                onClick = {
                                    if (!state.isLoading) {
                                        reload(force = true)
                                    }
                                },
                            )
                        },
                    )
                    if (state.errorMsg != null && state.scheduleByDay.isNotEmpty()) {
                        Text(
                            text = "Не удалось обновить: ${state.errorMsg}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AniColors.AccentCoral,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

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
                                        dayTabRequesters[state.selectedDay] ?: FocusRequester.Default
                                    } else {
                                        FocusRequester.Default
                                    }
                                }
                            }
                            .focusGroup(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(SCHEDULE_DAYS, key = { it.dayOfWeek }) { day ->
                            val count = state.scheduleByDay[day.dayOfWeek]?.size ?: 0
                            val label = if (count > 0) "${day.shortLabel} ($count)" else day.shortLabel
                            TvChip(
                                text = label,
                                selected = day.dayOfWeek == state.selectedDay,
                                accentColor = if (day.dayOfWeek == today) AniColors.AccentEmerald else AniColors.AccentCoral,
                                leadingDotColor = if (day.dayOfWeek == today) AniColors.AccentEmerald else null,
                                modifier = Modifier.focusRequester(dayTabRequesters.getValue(day.dayOfWeek)),
                                onClick = { state.selectedDay = day.dayOfWeek },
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
                    verticalArrangement = Arrangement.spacedBy(AniSpacing.SectionGap),
                ) {

                if (state.isLoading && state.scheduleByDay.isEmpty() && state.errorMsg == null) {
                    item(key = "schedule_loading") {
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
                                    text = "Загрузка расписания...",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = AniColors.TextSecondary,
                                )
                            }
                        }
                    }
                } else if (state.errorMsg != null && state.scheduleByDay.isEmpty()) {
                    item(key = "schedule_error") {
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
                                text = "Проверьте подключение к интернету или включите DNS (DoH) в настройках.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvActionButton(
                                    text = if (state.isLoading) "Загрузка..." else "Повторить",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    onClick = {
                                        if (!state.isLoading) {
                                            reload(force = true)
                                        }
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
                } else if (dayEntries.isEmpty()) {
                    item(key = "schedule_empty") {
                        Text(
                            text = "На ${activeDayTab.fullLabel.lowercase()} запланированных релизов не найдено.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = AniColors.TextSecondary,
                        )
                    }
                } else {
                    itemsIndexed(rows, key = { idx, _ -> "sched_row_${state.selectedDay}_${posterCols}_$idx" }) { _, rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            rowItems.forEach { entry ->
                                val displayItem = remember(entry) {
                                    val episodeMeta = when {
                                        entry.nextEpisodeNumber != null -> "Серия ${entry.nextEpisodeNumber}"
                                        entry.item.episodesAired != null && entry.item.episodesTotal != null ->
                                            "${entry.item.episodesAired}/${entry.item.episodesTotal} сер."
                                        entry.item.episodesAired != null -> "Серия ${entry.item.episodesAired}"
                                        else -> entry.item.status
                                    }
                                    if (!episodeMeta.isNullOrBlank()) {
                                        entry.item.copy(status = episodeMeta)
                                    } else {
                                        entry.item
                                    }
                                }
                                val cardKey = "sched:${state.selectedDay}:${entry.item.compositeKey}"
                                AnimePosterCard(
                                    item = displayItem,
                                    cardWidth = null,
                                    modifier = Modifier.weight(1f),
                                    focusRequester = requesterFor(cardKey),
                                    onFocused = {
                                        repository.prefetchAnimeDetails(entry.item.providerId, entry.item.id)
                                    },
                                    onClick = {
                                        state.lastFocusedKey = cardKey
                                        onOpenAnime(entry.item.providerId, entry.item.id)
                                    },
                                    onLongClick = {
                                        quickActionTarget = entry.item to cardKey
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
