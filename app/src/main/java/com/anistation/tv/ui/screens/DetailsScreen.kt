package com.anistation.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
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
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.components.providerBadgeColor
import com.anistation.tv.ui.components.providerShortName
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.launch
import java.util.Locale

private const val EPISODE_CHUNK_SIZE = 50

@Composable
fun DetailsScreen(
    providerId: String,
    animeId: String,
    repository: AnimeRepository,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
) {
    BackHandler(onBack = onBack)

    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val watchState by repository.observeAnimeWatchState(providerId, animeId).collectAsState(initial = null)
    val episodeProgressList by repository.observeEpisodeProgress(providerId, animeId).collectAsState(initial = emptyList())
    val libraryEntry by repository.observeLibraryEntry(providerId, animeId).collectAsState(initial = null)

    val progressByEp = remember(episodeProgressList) {
        episodeProgressList.associateBy { it.episodeNumber }
    }

    var details by remember { mutableStateOf<AnimeDetails?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedGroupIndex by remember { mutableIntStateOf(0) }
    var selectedChunkIndex by remember { mutableIntStateOf(0) }
    var showListPicker by remember { mutableStateOf(false) }
    var showQualityPicker by remember { mutableStateOf(false) }

    fun loadDetails() {
        scope.launch {
            isLoading = true
            errorMsg = null
            runCatching { repository.getAnimeDetails(providerId, animeId) }
                .onSuccess { loaded ->
                    details = loaded
                    // Restore user's last used translation/player group if available
                    val lastTrans = watchState?.lastTranslationName
                    val lastPlayer = watchState?.lastPlayerName
                    if (!lastTrans.isNullOrBlank() && loaded.episodeGroups.isNotEmpty()) {
                        val exactIdx = if (!lastPlayer.isNullOrBlank()) {
                            loaded.episodeGroups.indexOfFirst {
                                it.translationName.equals(lastTrans, ignoreCase = true) &&
                                    it.playerName.equals(lastPlayer, ignoreCase = true)
                            }
                        } else {
                            -1
                        }
                        val idx = if (exactIdx >= 0) {
                            exactIdx
                        } else {
                            loaded.episodeGroups.indexOfFirst {
                                it.translationName.equals(lastTrans, ignoreCase = true)
                            }
                        }
                        if (idx >= 0) selectedGroupIndex = idx
                    }
                    // Jump directly to the episode range tab containing the last watched episode!
                    val activeEpisodes = loaded.episodeGroups.getOrNull(selectedGroupIndex)?.episodes.orEmpty()
                    val lastEpNum = watchState?.lastEpisodeNumber
                    if (!lastEpNum.isNullOrBlank() && activeEpisodes.isNotEmpty()) {
                        val epIdx = activeEpisodes.indexOfFirst { it.numberLabel == lastEpNum }
                        if (epIdx >= 0) {
                            selectedChunkIndex = epIdx / EPISODE_CHUNK_SIZE
                        }
                    }
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "Не удалось загрузить данные аниме"
                }
            isLoading = false
        }
    }

    LaunchedEffect(providerId, animeId) {
        loadDetails()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
    ) {
        if (isLoading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AniColors.AccentCoral)
                    Spacer(Modifier.height(14.dp))
                    Text("Загрузка серий и озвучек...", color = AniColors.TextSecondary)
                }
            }
            return@Box
        }

        val currentDetails = details
        if (currentDetails == null || errorMsg != null) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(errorMsg ?: "Аниме не найдено", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton("Повторить", icon = Icons.Rounded.Refresh, primary = true, onClick = { loadDetails() })
                    TvActionButton("Назад", icon = Icons.AutoMirrored.Rounded.ArrowBack, onClick = onBack)
                }
            }
            return@Box
        }

        val item = currentDetails.item
        val groups = currentDetails.episodeGroups
        val activeGroup = groups.getOrNull(selectedGroupIndex) ?: groups.firstOrNull()
        val episodes = activeGroup?.episodes.orEmpty()
        val chunks = remember(episodes) { episodes.chunked(EPISODE_CHUNK_SIZE) }
        val safeChunkIdx = selectedChunkIndex.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        val visibleEpisodes = chunks.getOrNull(safeChunkIdx).orEmpty()

        val activeListStatus = libraryEntry?.listType?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
            ?: currentDetails.userListStatus
        val isFav = libraryEntry?.isFavorite ?: currentDetails.isFavorite

        // Compute smart primary CTA ("Continue Episode N" vs "Watch Episode 1")
        val resumeIndex = remember(episodes, watchState) {
            val savedNum = watchState?.lastEpisodeNumber ?: return@remember 0
            val found = episodes.indexOfFirst { it.numberLabel == savedNum }
            if (found < 0) 0
            else if (watchState?.isCompleted == true && found + 1 < episodes.size) found + 1
            else found
        }
        val ctaLabel = remember(episodes, watchState, resumeIndex) {
            val ep = episodes.getOrNull(resumeIndex)
            when {
                ep == null -> "Нет доступных серий"
                watchState == null -> "Смотреть • Серия ${ep.numberLabel}"
                watchState!!.isCompleted && ep.numberLabel != watchState!!.lastEpisodeNumber ->
                    "Следующая • Серия ${ep.numberLabel}"
                else -> "Продолжить • Серия ${ep.numberLabel} (${formatTimeMs(watchState!!.positionMs)})"
            }
        }

        // Background full-bleed artwork
        AsyncImage(
            model = item.backdropUrl ?: item.posterUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xBB090B12),
                            0.45f to Color(0xE8090B12),
                            0.85f to Color(0xFF090B12),
                        ),
                    ),
                ),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Top bar with Back button
            item(key = "top_nav") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TvActionButton(
                        text = "Назад",
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        onClick = onBack,
                    )
                    Spacer(Modifier.width(14.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(providerBadgeColor(item.providerId))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = providerShortName(item.providerId),
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 11.sp,
                            color = Color.White,
                        )
                    }
                }
            }

            // Hero Header: Poster + Rich Metadata + Actions
            item(key = "header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .width(196.dp)
                            .aspectRatio(0.70f)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(16.dp)),
                    )

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.displaySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        currentDetails.otherTitles.firstOrNull()?.let { alt ->
                            Spacer(Modifier.height(4.dp))
                            Text(alt, style = MaterialTheme.typography.bodyMedium, color = AniColors.TextMuted)
                        }

                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            item.rating?.takeIf { it > 0.0 }?.let { r ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Star, null, tint = AniColors.AccentGold, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(String.format(Locale.US, "%.2f", r), color = AniColors.AccentGold, fontWeight = FontWeight.Bold)
                                }
                            }
                            item.year?.let { Text("$it г.", color = AniColors.TextPrimary) }
                            item.status?.takeIf { it.isNotBlank() }?.let { Text("• $it", color = AniColors.TextSecondary) }
                            if (episodes.isNotEmpty()) {
                                Text("• ${episodes.size} сер.", color = AniColors.AccentCyan, fontWeight = FontWeight.SemiBold)
                            }
                            currentDetails.ageRating?.let {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(AniColors.BgCard)
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text(it, fontSize = 11.sp, color = AniColors.TextSecondary, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        if (item.genres.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = item.genres.joinToString(" • "),
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.AccentCoral,
                            )
                        }

                        if (item.description.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = item.description.replace("\n", " "),
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color(0xFFCBD5E1),
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvActionButton(
                                text = ctaLabel,
                                icon = Icons.Rounded.PlayArrow,
                                primary = true,
                                onClick = {
                                    if (episodes.isNotEmpty()) {
                                        onPlay(
                                            PlaybackRequest(
                                                anime = item,
                                                episodes = episodes,
                                                startIndex = resumeIndex,
                                                episodeGroups = groups,
                                                initialGroupIndex = selectedGroupIndex.coerceIn(
                                                    0,
                                                    (groups.size - 1).coerceAtLeast(0),
                                                ),
                                            ),
                                        )
                                    }
                                },
                            )
                            TvActionButton(
                                text = activeListStatus?.labelRu ?: "В список",
                                icon = Icons.Rounded.Bookmark,
                                selected = activeListStatus != null,
                                onClick = {
                                    showListPicker = !showListPicker
                                    if (showListPicker) showQualityPicker = false
                                },
                            )
                            TvActionButton(
                                text = if (settings.preferredQuality <= 0) "Качество: Авто" else "Качество: ${settings.preferredQuality}p",
                                icon = Icons.Rounded.HighQuality,
                                selected = showQualityPicker,
                                onClick = {
                                    showQualityPicker = !showQualityPicker
                                    if (showQualityPicker) showListPicker = false
                                },
                            )
                            TvActionButton(
                                text = if (isFav) "В избранном" else "Избранное",
                                icon = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                selected = isFav,
                                onClick = {
                                    scope.launch { repository.toggleFavorite(item) }
                                },
                            )
                        }

                        // Inline Quality Selector before playback
                        if (showQualityPicker) {
                            Spacer(Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val presets = listOf(0 to "Авто", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p")
                                items(presets) { (rank, label) ->
                                    TvChip(
                                        text = label,
                                        selected = settings.preferredQuality == rank,
                                        accentColor = AniColors.AccentCyan,
                                        onClick = {
                                            scope.launch {
                                                repository.settingsStore.setPreferredQuality(rank)
                                                showQualityPicker = false
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        // Inline List Status Picker
                        if (showListPicker) {
                            Spacer(Modifier.height(12.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val statuses = listOf(
                                    WatchListType.WATCHING,
                                    WatchListType.PLANNED,
                                    WatchListType.COMPLETED,
                                    WatchListType.ON_HOLD,
                                    WatchListType.DROPPED,
                                )
                                items(statuses) { status ->
                                    TvChip(
                                        text = status.labelRu,
                                        selected = activeListStatus == status,
                                        onClick = {
                                            scope.launch {
                                                repository.setAnimeListStatus(
                                                    item,
                                                    if (activeListStatus == status) null else status,
                                                )
                                                showListPicker = false
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Dubbing / Translation & Player Selector
            if (groups.isNotEmpty()) {
                item(key = "dub_selector") {
                    Column {
                        Text("Озвучка и плеер (${groups.size})", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(10.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            itemsIndexed(groups, key = { _, g -> g.id }) { idx, group ->
                                TvChip(
                                    text = "${group.displayLabel} (${group.episodes.size})",
                                    selected = idx == selectedGroupIndex,
                                    onClick = {
                                        selectedGroupIndex = idx
                                        selectedChunkIndex = 0
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Smart Episode Range Tabs (Essential for One Piece 1..1150+ on TV remote!)
            if (chunks.size > 1) {
                item(key = "episode_chunks") {
                    Column {
                        Text("Диапазон серий", style = MaterialTheme.typography.titleMedium, color = AniColors.TextSecondary)
                        Spacer(Modifier.height(8.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(chunks) { cIdx, chunk ->
                                val firstNum = chunk.firstOrNull()?.numberLabel ?: "${cIdx * EPISODE_CHUNK_SIZE + 1}"
                                val lastNum = chunk.lastOrNull()?.numberLabel ?: "${(cIdx + 1) * EPISODE_CHUNK_SIZE}"
                                TvChip(
                                    text = "$firstNum–$lastNum",
                                    selected = cIdx == safeChunkIdx,
                                    accentColor = AniColors.AccentCyan,
                                    onClick = { selectedChunkIndex = cIdx },
                                )
                            }
                        }
                    }
                }
            }

            // Episode Grid (5 columns per row for smooth TV D-pad navigation)
            if (visibleEpisodes.isNotEmpty()) {
                item(key = "episodes_header") {
                    Text(
                        text = "Серии (${activeGroup?.translationName.orEmpty()})",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }

                val rows = visibleEpisodes.chunked(5)
                itemsIndexed(rows, key = { rIdx, _ -> "ep_row_${safeChunkIdx}_$rIdx" }) { rowIndex, rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        rowItems.forEachIndexed { colIndex, ep ->
                            val absoluteIndex = safeChunkIdx * EPISODE_CHUNK_SIZE + rowIndex * 5 + colIndex
                            EpisodeGridCard(
                                episode = ep,
                                progress = progressByEp[ep.numberLabel],
                                isLastWatched = watchState?.lastEpisodeNumber == ep.numberLabel,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onPlay(
                                        PlaybackRequest(
                                            anime = item,
                                            episodes = episodes,
                                            startIndex = absoluteIndex,
                                            episodeGroups = groups,
                                            initialGroupIndex = selectedGroupIndex.coerceIn(
                                                0,
                                                (groups.size - 1).coerceAtLeast(0),
                                            ),
                                        ),
                                    )
                                },
                            )
                        }
                        // Fill remaining empty slots in last row
                        repeat(5 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            } else {
                item(key = "no_episodes") {
                    Text(
                        text = "Видео для этого аниме пока не добавлены в выбранном источнике.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = AniColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeGridCard(
    episode: EpisodeSource,
    progress: EpisodeProgressEntity?,
    isLastWatched: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    val isWatched = progress?.isWatched == true
    val bg = when {
        focused -> Color.White
        isLastWatched -> AniColors.AccentCoralSoft
        isWatched -> Color(0xFF152328)
        else -> AniColors.BgCard
    }
    val textColor = if (focused) AniColors.BgObsidian else Color.White
    val borderColor = when {
        focused -> Color.White
        isLastWatched -> AniColors.AccentCoral
        isWatched -> AniColors.AccentEmerald.copy(alpha = 0.5f)
        else -> AniColors.BorderSubtle
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .focusable(interactionSource = interactionSource)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Серия ${episode.numberLabel}",
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (isWatched) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Просмотрено",
                    tint = if (focused) AniColors.AccentEmerald else AniColors.AccentEmerald,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        val subtitle = when {
            !episode.title.isNullOrBlank() -> episode.title
            progress != null && progress.positionMs > 5_000L && !isWatched -> "Остановлено: ${formatTimeMs(progress.positionMs)}"
            episode.durationSec != null -> "${episode.durationSec / 60} мин"
            else -> episode.playerName
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            fontSize = 11.sp,
            color = if (focused) Color(0xFF334155) else AniColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        if (progress != null && progress.progressFraction > 0.02f) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (focused) Color(0x33000000) else Color(0x33FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.progressFraction)
                        .height(3.dp)
                        .background(if (isWatched) AniColors.AccentEmerald else AniColors.AccentCoral),
                )
            }
        }
    }
}
