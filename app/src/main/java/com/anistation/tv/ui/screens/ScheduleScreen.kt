package com.anistation.tv.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.navigation.ScheduleTabState
import com.anistation.tv.ui.theme.AniColors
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

@Composable
fun ScheduleScreen(
    repository: AnimeRepository,
    state: ScheduleTabState,
    isTopLayer: Boolean = true,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val today = remember { ScheduleTabState.todayIsoDayOfWeek() }
    var loadJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }

    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    fun reload(force: Boolean = false) {
        if (!force && state.hasLoadedOnce) return
        loadJob?.cancel()
        val seq = ++requestSeq
        state.isLoading = true
        state.errorMsg = null

        loadJob = scope.launch {
            try {
                val loaded = repository.loadSchedule()
                if (seq != requestSeq) return@launch
                state.scheduleByDay = loaded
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
        val focused = focusRequesters.containsKey(targetKey) && runCatching { focusRequesters[targetKey]?.requestFocus() }.isSuccess
        if (!focused) {
            runCatching { focusRequesters.values.firstOrNull()?.requestFocus() }
        }
    }

    val activeDayTab = SCHEDULE_DAYS.firstOrNull { it.dayOfWeek == state.selectedDay } ?: SCHEDULE_DAYS.first()
    val dayEntries = state.scheduleByDay[state.selectedDay].orEmpty()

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
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item(key = "schedule_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Расписание онгоингов", style = MaterialTheme.typography.headlineMedium)
                        val subtitle = buildString {
                            append(activeDayTab.fullLabel)
                            if (state.selectedDay == today) append(" • Сегодня")
                            if (!state.isLoading && state.errorMsg == null) {
                                append(" • ${dayEntries.size} релизов")
                            }
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextSecondary,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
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
                            onClick = { reload(force = true) },
                        )
                    }
                }
            }

            item(key = "schedule_days") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(SCHEDULE_DAYS, key = { it.dayOfWeek }) { day ->
                        val count = state.scheduleByDay[day.dayOfWeek]?.size ?: 0
                        val label = buildString {
                            append(day.shortLabel)
                            if (day.dayOfWeek == today) append(" •")
                            if (count > 0) append(" ($count)")
                        }
                        TvChip(
                            text = label,
                            selected = day.dayOfWeek == state.selectedDay,
                            accentColor = if (day.dayOfWeek == today) AniColors.AccentEmerald else AniColors.AccentCoral,
                            onClick = { state.selectedDay = day.dayOfWeek },
                        )
                    }
                }
            }

            if (state.isLoading && state.scheduleByDay.isNotEmpty()) {
                item(key = "schedule_refreshing_inline") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(
                            color = AniColors.AccentCoral,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Обновление расписания...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextSecondary,
                        )
                    }
                }
            }

            if (state.isLoading && state.scheduleByDay.isEmpty()) {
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
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = state.errorMsg.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = AniColors.AccentCoral,
                        )
                        Spacer(Modifier.height(14.dp))
                        TvActionButton(
                            text = "Повторить",
                            icon = Icons.Rounded.Refresh,
                            primary = true,
                            onClick = { reload(force = true) },
                        )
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
                val rows = dayEntries.chunked(posterCols)
                itemsIndexed(rows, key = { idx, _ -> "sched_row_${state.selectedDay}_${posterCols}_$idx" }) { _, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        rowItems.forEach { entry ->
                            val episodeMeta = when {
                                entry.nextEpisodeNumber != null -> "Серия ${entry.nextEpisodeNumber}"
                                entry.item.episodesAired != null && entry.item.episodesTotal != null ->
                                    "${entry.item.episodesAired}/${entry.item.episodesTotal} сер."
                                entry.item.episodesAired != null -> "Серия ${entry.item.episodesAired}"
                                else -> entry.item.status
                            }
                            val displayItem = if (!episodeMeta.isNullOrBlank()) {
                                entry.item.copy(status = episodeMeta)
                            } else {
                                entry.item
                            }
                            val cardKey = "sched:${state.selectedDay}:${entry.item.compositeKey}"
                            AnimePosterCard(
                                item = displayItem,
                                cardWidth = null,
                                modifier = Modifier.weight(1f),
                                focusRequester = requesterFor(cardKey),
                                onClick = {
                                    state.lastFocusedKey = cardKey
                                    onOpenAnime(entry.item.providerId, entry.item.id)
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
