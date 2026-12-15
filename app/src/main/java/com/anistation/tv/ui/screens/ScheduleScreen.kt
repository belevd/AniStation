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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.theme.AniColors
import java.util.Calendar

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

private fun currentDayOfWeek(): Int = when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
    Calendar.MONDAY -> 1
    Calendar.TUESDAY -> 2
    Calendar.WEDNESDAY -> 3
    Calendar.THURSDAY -> 4
    Calendar.FRIDAY -> 5
    Calendar.SATURDAY -> 6
    Calendar.SUNDAY -> 7
    else -> 1
}

@Composable
fun ScheduleScreen(
    repository: AnimeRepository,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
) {
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val today = remember { currentDayOfWeek() }
    var selectedDay by remember { mutableIntStateOf(today) }
    var scheduleByDay by remember { mutableStateOf<Map<Int, List<ScheduleEntry>>>(emptyMap()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(settings.enabledProviders, reloadTick) {
        isLoading = true
        errorMsg = null
        runCatching { repository.loadSchedule() }
            .onSuccess { loaded ->
                scheduleByDay = loaded
            }
            .onFailure { err ->
                errorMsg = err.message ?: "Не удалось загрузить расписание релизов"
            }
        isLoading = false
    }

    val activeDayTab = SCHEDULE_DAYS.firstOrNull { it.dayOfWeek == selectedDay } ?: SCHEDULE_DAYS.first()
    val dayEntries = scheduleByDay[selectedDay].orEmpty()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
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
                        if (selectedDay == today) append(" • Сегодня")
                        if (!isLoading && errorMsg == null) {
                            append(" • ${dayEntries.size} релизов")
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                    )
                }
                TvActionButton(
                    text = "Обновить",
                    icon = Icons.Rounded.Refresh,
                    onClick = { reloadTick++ },
                )
            }
        }

        item(key = "schedule_days") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(SCHEDULE_DAYS, key = { it.dayOfWeek }) { day ->
                    val count = scheduleByDay[day.dayOfWeek]?.size ?: 0
                    val label = buildString {
                        append(day.shortLabel)
                        if (day.dayOfWeek == today) append(" •")
                        if (count > 0) append(" ($count)")
                    }
                    TvChip(
                        text = label,
                        selected = day.dayOfWeek == selectedDay,
                        accentColor = if (day.dayOfWeek == today) AniColors.AccentEmerald else AniColors.AccentCoral,
                        onClick = { selectedDay = day.dayOfWeek },
                    )
                }
            }
        }

        if (isLoading && scheduleByDay.isEmpty()) {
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
        } else if (errorMsg != null && scheduleByDay.isEmpty()) {
            item(key = "schedule_error") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = errorMsg.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        color = AniColors.AccentCoral,
                    )
                    Spacer(Modifier.height(14.dp))
                    TvActionButton(
                        text = "Повторить",
                        icon = Icons.Rounded.Refresh,
                        primary = true,
                        onClick = { reloadTick++ },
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
            val rows = dayEntries.chunked(5)
            itemsIndexed(rows, key = { idx, _ -> "sched_row_${selectedDay}_$idx" }) { _, rowItems ->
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
                        AnimePosterCard(
                            item = displayItem,
                            onClick = { onOpenAnime(entry.item.providerId, entry.item.id) },
                        )
                    }
                }
            }
        }
    }
}
