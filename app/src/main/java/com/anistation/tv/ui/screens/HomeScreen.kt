package com.anistation.tv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.ContinueWatchingCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.providerBadgeColor
import com.anistation.tv.ui.components.providerShortName
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.launch
import java.util.Locale

@Composable
fun HomeScreen(
    repository: AnimeRepository,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onQuickSearchOnePiece: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val continueWatching by repository.continueWatchingFlow.collectAsState(initial = emptyList())

    var selectedProviderFilter by remember { mutableStateOf<String?>(null) }
    var sections by remember { mutableStateOf<List<CatalogSection>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var heroItem by remember { mutableStateOf<AnimeItem?>(null) }

    fun reload() {
        scope.launch {
            isLoading = true
            errorMsg = null
            runCatching { repository.loadHomeSections(selectedProviderFilter) }
                .onSuccess { loaded ->
                    sections = loaded
                    if (heroItem == null || loaded.none { s -> s.items.any { it.compositeKey == heroItem?.compositeKey } }) {
                        heroItem = loaded.firstOrNull()?.items?.firstOrNull()
                    }
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "Ошибка загрузки каталога"
                }
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        runCatching { repository.checkForNewEpisodes() }
    }

    LaunchedEffect(selectedProviderFilter, settings.enabledProviders) {
        reload()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
        contentPadding = PaddingValues(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        // 1. Cinematic Hero Banner
        item(key = "hero") {
            HeroBanner(
                item = heroItem,
                onOpen = { item -> onOpenAnime(item.providerId, item.id) },
                onQuickOnePiece = onQuickSearchOnePiece,
            )
        }

        // 2. Source Filter Bar
        item(key = "source_filter") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TvChip(
                    text = "Все источники",
                    selected = selectedProviderFilter == null,
                    onClick = { selectedProviderFilter = null },
                )
                repository.registry.activeProviders(settings.enabledProviders).forEach { provider ->
                    TvChip(
                        text = provider.displayName,
                        selected = selectedProviderFilter == provider.id,
                        accentColor = Color(provider.accentColorHex),
                        onClick = { selectedProviderFilter = provider.id },
                    )
                }
                Spacer(Modifier.weight(1f))
                TvChip(
                    text = "One Piece",
                    selected = false,
                    accentColor = AniColors.AccentGold,
                    onClick = onQuickSearchOnePiece,
                )
                TvChip(
                    text = "Обновить",
                    selected = false,
                    onClick = { reload() },
                )
            }
        }

        // 3. Continue Watching Row (Local + YummyAnime Synced)
        if (continueWatching.isNotEmpty()) {
            item(key = "continue_watching") {
                Column {
                    Row(
                        modifier = Modifier.padding(horizontal = 32.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Продолжить просмотр", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "${continueWatching.size}",
                            style = MaterialTheme.typography.labelLarge,
                            color = AniColors.AccentCoral,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 32.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(continueWatching, key = { it.compositeKey }) { entry ->
                            ContinueWatchingCard(
                                entry = entry,
                                onClick = { onOpenAnime(entry.providerId, entry.animeId) },
                            )
                        }
                    }
                }
            }
        }

        // 4. Loading / Error States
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
                        Text("Загрузка каталогов...", style = MaterialTheme.typography.bodyLarge, color = AniColors.TextSecondary)
                    }
                }
            }
        } else if (errorMsg != null && sections.isEmpty()) {
            item(key = "error") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(errorMsg.orEmpty(), style = MaterialTheme.typography.titleMedium, color = AniColors.AccentCoral)
                    Spacer(Modifier.height(14.dp))
                    TvActionButton(text = "Повторить", icon = Icons.Rounded.Refresh, primary = true, onClick = { reload() })
                }
            }
        }

        // 5. Provider Catalog Sections
        items(sections, key = { it.id }) { section ->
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
                Spacer(Modifier.height(14.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 32.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(section.items, key = { it.compositeKey }) { anime ->
                        AnimePosterCard(
                            item = anime,
                            onClick = { onOpenAnime(anime.providerId, anime.id) },
                            onFocused = { heroItem = anime },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBanner(
    item: AnimeItem?,
    onOpen: (AnimeItem) -> Unit,
    onQuickOnePiece: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(310.dp)
            .padding(horizontal = 32.dp, vertical = 14.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(AniColors.BgSurface)
            .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(22.dp)),
    ) {
        if (item != null) {
            AsyncImage(
                model = item.backdropUrl ?: item.posterUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // Cinema gradient overlay (left dark for typography, right artwork visible)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            colorStops = arrayOf(
                                0.0f to Color(0xF5090B12),
                                0.52f to Color(0xD8090B12),
                                0.82f to Color(0x55090B12),
                                1.0f to Color(0x22090B12),
                            ),
                        ),
                    ),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC090B12)),
                        ),
                    ),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth(0.66f)
                    .align(Alignment.CenterStart)
                    .padding(horizontal = 32.dp, vertical = 22.dp),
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
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            text = providerShortName(item.providerId),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                        )
                    }
                    item.rating?.takeIf { it > 0.0 }?.let { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Star,
                                contentDescription = null,
                                tint = AniColors.AccentGold,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = String.format(Locale.US, "%.1f", r),
                                fontWeight = FontWeight.Bold,
                                color = AniColors.AccentGold,
                                fontSize = 13.sp,
                            )
                        }
                    }
                    item.year?.let {
                        Text("$it", color = AniColors.TextSecondary, fontSize = 13.sp)
                    }
                    item.status?.takeIf { it.isNotBlank() }?.let {
                        Text("• $it", color = AniColors.TextSecondary, fontSize = 13.sp)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.displaySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (item.genres.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = item.genres.take(4).joinToString(" • "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.AccentCoral,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (item.description.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.description.replace("\n", " "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Смотреть",
                        icon = Icons.Rounded.PlayArrow,
                        primary = true,
                        onClick = { onOpen(item) },
                    )
                    TvActionButton(
                        text = "Подробнее",
                        icon = Icons.Rounded.Info,
                        onClick = { onOpen(item) },
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(32.dp),
            ) {
                Text("AniStation TV", style = MaterialTheme.typography.displaySmall, color = AniColors.AccentCoral)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Аниме на Яндекс ТВ Станции — YummyAnime, AniLibria и синхронизация прогресса",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AniColors.TextSecondary,
                )
                Spacer(Modifier.height(16.dp))
                TvActionButton(
                    text = "Найти One Piece",
                    icon = Icons.Rounded.Search,
                    primary = true,
                    onClick = onQuickOnePiece,
                )
            }
        }
    }
}
