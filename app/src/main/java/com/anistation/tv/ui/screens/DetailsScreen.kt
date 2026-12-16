package com.anistation.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.ViewModule
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.EpisodeTag
import com.anistation.tv.domain.model.RelatedAnimeItem
import com.anistation.tv.domain.model.TrailerUtils
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.player.DubbingFilterState
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.player.PlaybackRequest
import com.anistation.tv.player.PlayerLogic
import com.anistation.tv.ui.components.AnimeCoverImage
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.DubbingFilterBar
import com.anistation.tv.ui.components.DubbingPickerEmptyState
import com.anistation.tv.ui.components.DubbingPickerEntryRow
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.components.providerBadgeColor
import com.anistation.tv.ui.components.providerShortName
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private const val EPISODE_CHUNK_SIZE = 50
private const val RANGE_GRID_COLUMNS = 4

private enum class DetailsFocusTarget {
    DUB_BUTTON,
    RANGE_BUTTON,
    JUMP_BUTTON,
    RESET_BUTTON,
    LAST_EPISODE,
}

private fun pluralEpisodesRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "серий"
        mod10 == 1 -> "серию"
        mod10 in 2..4 -> "серии"
        else -> "серий"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(
    providerId: String,
    animeId: String,
    repository: AnimeRepository,
    onBack: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    savedState: DetailsScreenState = remember(providerId, animeId) { DetailsScreenState() },
    isTopLayer: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val watchState by repository.observeAnimeWatchState(providerId, animeId).collectAsState(initial = null)
    val dubbingPreference by repository.observeDubbingPreference(providerId, animeId).collectAsState(initial = null)
    val episodeProgressList by repository.observeEpisodeProgress(providerId, animeId).collectAsState(initial = emptyList())
    val libraryEntry by repository.observeLibraryEntry(providerId, animeId).collectAsState(initial = null)

    val progressByEp = remember(episodeProgressList) {
        episodeProgressList.associateBy { it.episodeNumber }
    }

    var isLoading by remember(providerId, animeId, savedState) { mutableStateOf(savedState.details == null) }
    var errorMsg by remember(providerId, animeId, savedState) { mutableStateOf<String?>(null) }
    var trailerFeedbackMsg by remember(providerId, animeId) { mutableStateOf<String?>(null) }
    var showListPicker by remember(providerId, animeId) { mutableStateOf(false) }
    var showQualityPicker by remember(providerId, animeId) { mutableStateOf(false) }
    var showDubbingDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showRangeDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showJumpDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showResetProgressDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var jumpInput by remember(providerId, animeId) { mutableStateOf("") }
    var alternativeSources by remember(providerId, animeId) {
        mutableStateOf<List<Pair<AnimeProvider, AnimeItem>>>(emptyList())
    }
    var currentEpisodeColumns by remember { mutableIntStateOf(5) }
    var focusRestoreCounter by remember(savedState) { mutableIntStateOf(0) }
    var pendingFocusTarget by remember(savedState) { mutableStateOf<Pair<DetailsFocusTarget, Int>?>(null) }

    val dubButtonFocusRequester = remember(savedState) { FocusRequester() }
    val rangeButtonFocusRequester = remember(savedState) { FocusRequester() }
    val jumpButtonFocusRequester = remember(savedState) { FocusRequester() }
    val resetButtonFocusRequester = remember(savedState) { FocusRequester() }
    val episodeFocusRequesters = remember(providerId, animeId, savedState) {
        mutableMapOf<String, FocusRequester>()
    }

    fun requestFocusLater(target: DetailsFocusTarget) {
        focusRestoreCounter += 1
        pendingFocusTarget = target to focusRestoreCounter
    }

    BackHandler(
        enabled = isTopLayer && !showJumpDialog && !showDubbingDialog && !showRangeDialog && !showResetProgressDialog,
        onBack = onBack,
    )

    fun loadDetails() {
        scope.launch {
            isLoading = true
            errorMsg = null
            runCatching { repository.getAnimeDetails(providerId, animeId) }
                .onSuccess { loaded ->
                    savedState.details = loaded
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "Не удалось загрузить данные аниме"
                }
            isLoading = false
        }
    }

    LaunchedEffect(providerId, animeId, savedState) {
        if (savedState.details != null) {
            isLoading = false
            errorMsg = null
        } else {
            loadDetails()
        }
    }

    LaunchedEffect(savedState.details?.item?.compositeKey) {
        val loadedItem = savedState.details?.item ?: return@LaunchedEffect
        alternativeSources = runCatching {
            repository.findAlternativeSources(loadedItem)
        }.getOrDefault(emptyList())
    }

    // Load shared Jikan API v4 metadata (episode titles + filler/recap tags + trailer URL) without blocking initial render (#43, #45)
    LaunchedEffect(savedState.details?.item?.compositeKey, savedState.details?.item?.shikimoriId) {
        val loaded = savedState.details ?: return@LaunchedEffect
        val shikiId = loaded.item.shikimoriId?.takeIf { it > 0 } ?: return@LaunchedEffect
        val needsTrailer = loaded.trailerUrl.isNullOrBlank()
        val fetched = runCatching {
            repository.loadJikanMetadata(
                malId = shikiId,
                includeTrailer = needsTrailer,
                includeEpisodes = true,
            )
        }.getOrNull()
        if (fetched != null) {
            savedState.jikanMetadata = fetched
        }
    }

    // Restore user's preferred translation/player group & episode chunk whenever persisted state arrives
    // or updates (e.g., after switching dubbing inside the player and returning to DetailsScreen).
    // For brand-new titles with no per-anime preference or watch history, honor persisted TV filter defaults.
    LaunchedEffect(savedState.details, dubbingPreference, watchState, settings.dubbingFilterState) {
        val loaded = savedState.details ?: return@LaunchedEffect
        val pref = dubbingPreference
        val state = watchState
        val savedFilter = settings.dubbingFilterState

        val preferredSignature = when {
            pref != null -> "pref:${pref.groupId}:${pref.translationName}:${pref.playerName}:${pref.updatedAtMs}"
            state != null && state.lastTranslationName.isNotBlank() ->
                "watch:${state.lastTranslationName}:${state.lastPlayerName}:${state.updatedAtMs}"
            savedFilter.hasActiveFilter && savedState.lastAppliedDubbingSignature == null ->
                "filter:${savedFilter.type.storedKey}:${savedFilter.quality.storedKey}:${savedFilter.playerKey}"
            else -> null
        }

        var resolvedGroupIndex = savedState.selectedGroupIndex
        if (preferredSignature != null && preferredSignature != savedState.lastAppliedDubbingSignature && loaded.episodeGroups.isNotEmpty()) {
            val idx = when {
                pref != null -> PlayerLogic.findPreferredEpisodeGroupIndex(
                    groups = loaded.episodeGroups,
                    preferredGroupId = pref.groupId,
                    preferredTranslation = pref.translationName,
                    preferredPlayer = pref.playerName,
                )
                state != null && state.lastTranslationName.isNotBlank() -> PlayerLogic.findPreferredEpisodeGroupIndex(
                    groups = loaded.episodeGroups,
                    preferredGroupId = null,
                    preferredTranslation = state.lastTranslationName,
                    preferredPlayer = state.lastPlayerName,
                )
                else -> DubbingPickerLogic.findDefaultGroupIndexForFilter(
                    groups = loaded.episodeGroups,
                    savedFilter = savedFilter,
                )
            }
            if (idx >= 0) {
                resolvedGroupIndex = idx
                savedState.selectedGroupIndex = idx
            }
            savedState.lastAppliedDubbingSignature = preferredSignature
        }

        if (!savedState.restoredFromWatchState && state != null) {
            val activeEpisodes = loaded.episodeGroups.getOrNull(resolvedGroupIndex)?.episodes.orEmpty()
            val lastEpNum = state.lastEpisodeNumber
            if (lastEpNum.isNotBlank() && activeEpisodes.isNotEmpty()) {
                val epIdx = activeEpisodes.indexOfFirst { it.numberLabel == lastEpNum }
                if (epIdx >= 0) {
                    savedState.selectedChunkIndex = epIdx / EPISODE_CHUNK_SIZE
                }
            }
            savedState.restoredFromWatchState = true
        }
    }

    // Restore focus cleanly when returning to this DetailsScreen from player or nested anime
    LaunchedEffect(isTopLayer, savedState.details != null) {
        if (!isTopLayer || savedState.details == null) return@LaunchedEffect
        if (showDubbingDialog || showRangeDialog || showJumpDialog || showResetProgressDialog) return@LaunchedEffect
        val targetKey = savedState.lastFocusedEpisodeKey ?: return@LaunchedEffect
        withFrameNanos {}
        val requester = episodeFocusRequesters[targetKey]
        val focused = requester != null && runCatching { requester.requestFocus() }.isSuccess
        if (!focused) {
            withFrameNanos {}
            runCatching { episodeFocusRequesters[targetKey]?.requestFocus() }
        }
    }

    // Restore focus cleanly after closing picker/jump/reset dialogs
    LaunchedEffect(pendingFocusTarget) {
        val (target, _) = pendingFocusTarget ?: return@LaunchedEffect
        withFrameNanos {}
        when (target) {
            DetailsFocusTarget.DUB_BUTTON -> runCatching { dubButtonFocusRequester.requestFocus() }
            DetailsFocusTarget.RANGE_BUTTON -> runCatching { rangeButtonFocusRequester.requestFocus() }
            DetailsFocusTarget.JUMP_BUTTON -> runCatching { jumpButtonFocusRequester.requestFocus() }
            DetailsFocusTarget.RESET_BUTTON -> {
                val focused = runCatching { resetButtonFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    runCatching { dubButtonFocusRequester.requestFocus() }
                }
            }
            DetailsFocusTarget.LAST_EPISODE -> {
                val targetKey = savedState.lastFocusedEpisodeKey
                if (targetKey != null) {
                    val requester = episodeFocusRequesters[targetKey]
                    val focused = requester != null && runCatching { requester.requestFocus() }.isSuccess
                    if (!focused) {
                        withFrameNanos {}
                        runCatching { episodeFocusRequesters[targetKey]?.requestFocus() }
                    }
                }
            }
        }
        pendingFocusTarget = null
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
    ) {
        if (isLoading && savedState.details == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = AniColors.AccentCoral)
                    Spacer(Modifier.height(14.dp))
                    Text("Загрузка серий и озвучек...", color = AniColors.TextSecondary)
                }
            }
            return@Box
        }

        val currentDetails = savedState.details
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
        val allOtherTitles = remember(item.originalTitle, currentDetails.otherTitles) {
            (listOfNotNull(item.originalTitle) + currentDetails.otherTitles).distinct()
        }
        val jikanMeta = savedState.jikanMetadata
        val groups = remember(currentDetails.episodeGroups, jikanMeta, item.title, allOtherTitles) {
            EpisodeMetadataEnricher.applyJikanMetadataToGroups(
                groups = currentDetails.episodeGroups,
                metadata = jikanMeta,
                animeTitle = item.title,
                otherTitles = allOtherTitles,
            )
        }
        val effectiveTrailerUrl = currentDetails.trailerUrl ?: jikanMeta?.trailerUrl
        val trailerLaunchIntent = remember(effectiveTrailerUrl, context) {
            effectiveTrailerUrl?.let { TrailerUtils.resolvePlayIntent(context, it) }
        }
        val hasTitleProgress = watchState != null || episodeProgressList.isNotEmpty()
        val safeGroupIndex = savedState.selectedGroupIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
        val activeGroup = groups.getOrNull(safeGroupIndex) ?: groups.firstOrNull()
        val episodes = activeGroup?.episodes.orEmpty()
        val chunks = remember(episodes) { episodes.chunked(EPISODE_CHUNK_SIZE) }
        val safeChunkIdx = savedState.selectedChunkIndex.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        val visibleEpisodes = chunks.getOrNull(safeChunkIdx).orEmpty()
        val activeChunk = chunks.getOrNull(safeChunkIdx)
        val activeFirstNum = activeChunk?.firstOrNull()?.numberLabel ?: "${safeChunkIdx * EPISODE_CHUNK_SIZE + 1}"
        val activeLastNum = activeChunk?.lastOrNull()?.numberLabel ?: "${(safeChunkIdx + 1) * EPISODE_CHUNK_SIZE}"
        val watchedCount = remember(episodes, progressByEp) {
            episodes.count { ep -> progressByEp[ep.numberLabel]?.isWatched == true }
        }

        val activeListStatus = libraryEntry?.listType?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
            ?: currentDetails.userListStatus
        val isFav = libraryEntry?.isFavorite ?: currentDetails.isFavorite

        // Compute smart primary CTA ("Continue Episode N" vs "Watch Episode 1"), respecting skipFillers (fillers + recaps)
        val resumeIndex = remember(episodes, watchState, settings.skipFillers, item.title, allOtherTitles) {
            val savedNum = watchState?.lastEpisodeNumber ?: return@remember 0
            val found = episodes.indexOfFirst { it.numberLabel == savedNum }
            when {
                found < 0 -> 0
                watchState?.isCompleted == true && found + 1 < episodes.size -> {
                    PlayerLogic.findNextPlayableEpisodeIndex(
                        episodes = episodes,
                        currentIndex = found,
                        skipFillers = settings.skipFillers,
                    ) { ep ->
                        EpisodeMetadataEnricher.resolveEpisodeTag(ep, item.title, allOtherTitles).shouldSkipWhenSkipFillersEnabled
                    } ?: (found + 1).coerceAtMost((episodes.size - 1).coerceAtLeast(0))
                }
                else -> found
            }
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
        val backdropUrl = item.backdropUrl ?: item.posterUrl
        if (backdropUrl.isNotBlank()) {
            AsyncImage(
                model = backdropUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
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

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val episodeColumns = calculateGridColumns(
                maxWidth = maxWidth - 72.dp,
                minCardWidth = 136.dp,
                spacing = 12.dp,
            )
            SideEffect {
                currentEpisodeColumns = episodeColumns
            }

            LazyColumn(
                state = savedState.listState,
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
                        AnimeCoverImage(
                            url = item.posterUrl,
                            title = item.title,
                            providerId = item.providerId,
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
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                TvActionButton(
                                    text = ctaLabel,
                                    icon = Icons.Rounded.PlayArrow,
                                    primary = true,
                                    onClick = {
                                        if (episodes.isNotEmpty()) {
                                            episodes.getOrNull(resumeIndex)?.let { ep ->
                                                savedState.lastFocusedEpisodeKey = "ep_${ep.numberLabel}"
                                            }
                                            onPlay(
                                                PlaybackRequest(
                                                    anime = item,
                                                    episodes = episodes,
                                                    startIndex = resumeIndex,
                                                    episodeGroups = groups,
                                                    initialGroupIndex = safeGroupIndex,
                                                    otherTitles = currentDetails.otherTitles,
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
                                val qualityButtonText = when {
                                    settings.preferredQuality <= 0 -> "Качество: Авто"
                                    settings.preferredQuality >= 2160 -> "Качество: Макс (4K)"
                                    settings.preferredQuality >= 1440 -> "Качество: 2K"
                                    else -> "Качество: ${settings.preferredQuality}p"
                                }
                                TvActionButton(
                                    text = qualityButtonText,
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
                                if (trailerLaunchIntent != null) {
                                    TvActionButton(
                                        text = "Трейлер",
                                        icon = Icons.Rounded.OndemandVideo,
                                        modifier = Modifier.testTag("details_trailer_button"),
                                        onClick = {
                                            trailerFeedbackMsg = null
                                            TrailerUtils.launchTrailer(context, trailerLaunchIntent)
                                                .onFailure {
                                                    trailerFeedbackMsg = "Не удалось открыть приложение для просмотра трейлера"
                                                }
                                        },
                                    )
                                }
                                if (groups.isEmpty() && hasTitleProgress) {
                                    TvActionButton(
                                        text = "Сбросить прогресс тайтла",
                                        icon = Icons.Rounded.DeleteSweep,
                                        modifier = Modifier
                                            .focusRequester(resetButtonFocusRequester)
                                            .testTag("details_reset_progress_button"),
                                        onClick = { showResetProgressDialog = true },
                                    )
                                }
                                val currentWatch = watchState
                                if (currentWatch != null && !currentWatch.isSeriesCompleted) {
                                    val isExcludedFromContinue = currentWatch.isDismissedFromContinueWatching ||
                                        activeListStatus == WatchListType.DROPPED
                                    if (!isExcludedFromContinue) {
                                        TvActionButton(
                                            text = "Убрать из продолжения",
                                            icon = Icons.Rounded.VisibilityOff,
                                            modifier = Modifier.testTag("details_dismiss_continue_button"),
                                            onClick = {
                                                scope.launch {
                                                    repository.setDismissedFromContinueWatching(item.providerId, item.id, true)
                                                }
                                            },
                                        )
                                    } else {
                                        TvActionButton(
                                            text = "Вернуть в продолжение",
                                            icon = Icons.Rounded.Restore,
                                            modifier = Modifier.testTag("details_restore_continue_button"),
                                            onClick = {
                                                scope.launch {
                                                    repository.restoreToContinueWatching(item)
                                                }
                                            },
                                        )
                                    }
                                }
                            }

                            // Cross-source switcher ("Также доступно в: ...")
                            if (trailerFeedbackMsg != null) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = trailerFeedbackMsg.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.AccentGold,
                                    modifier = Modifier.testTag("details_trailer_feedback"),
                                )
                            }
                            if (alternativeSources.isNotEmpty()) {
                                Spacer(Modifier.height(12.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = "Также доступно в:",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AniColors.TextSecondary,
                                    )
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(
                                            items = alternativeSources,
                                            key = { (provider, matched) -> "${provider.id}:${matched.id}" },
                                        ) { (provider, matchedItem) ->
                                            TvChip(
                                                text = "Открыть в ${provider.displayName}",
                                                selected = true,
                                                accentColor = Color(provider.accentColorHex),
                                                onClick = { onOpenAnime(provider.id, matchedItem.id) },
                                            )
                                        }
                                    }
                                }
                            }

                            // Inline Quality Selector before playback
                            if (showQualityPicker) {
                                Spacer(Modifier.height(12.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val presets = listOf(
                                        2160 to "Макс (4K)",
                                        1440 to "1440p (2K)",
                                        1080 to "1080p",
                                        720 to "720p",
                                        480 to "480p",
                                        0 to "Авто",
                                    )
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

                // Compact 3-button TV Control Panel directly above the episode grid (zero horizontal scrolling!)
                if (groups.isNotEmpty() && activeGroup != null) {
                    item(key = "episode_control_panel") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(AniColors.BgSurface.copy(alpha = 0.90f))
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(18.dp))
                                .padding(horizontal = 20.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = "Серии",
                                        style = MaterialTheme.typography.headlineSmall,
                                    )
                                    val summaryParts = buildList {
                                        add(activeGroup.displayLabel)
                                        if (chunks.size > 1) {
                                            add("Диапазон $activeFirstNum–$activeLastNum")
                                        }
                                    }
                                    Text(
                                        text = summaryParts.joinToString(" • "),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = AniColors.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                if (episodes.isNotEmpty()) {
                                    Spacer(Modifier.width(16.dp))
                                    val allWatched = watchedCount >= episodes.size
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                if (allWatched) AniColors.AccentEmerald.copy(alpha = 0.16f)
                                                else AniColors.BgCard,
                                            )
                                            .border(
                                                width = 1.dp,
                                                color = when {
                                                    allWatched -> AniColors.AccentEmerald.copy(alpha = 0.6f)
                                                    watchedCount > 0 -> AniColors.AccentCyan.copy(alpha = 0.45f)
                                                    else -> AniColors.BorderSubtle
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                            )
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (allWatched) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = AniColors.AccentEmerald,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Text(
                                            text = "Просмотрено: $watchedCount из ${episodes.size}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = when {
                                                allWatched -> AniColors.AccentEmerald
                                                watchedCount > 0 -> AniColors.AccentCyan
                                                else -> AniColors.TextSecondary
                                            },
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val smartDubbingCount = remember(groups) {
                                    DubbingPickerLogic.buildPickerEntries(groups).size
                                }
                                TvActionButton(
                                    text = "Озвучка: ${activeGroup.displayLabelWithQuality} ($smartDubbingCount)",
                                    icon = Icons.Rounded.RecordVoiceOver,
                                    selected = showDubbingDialog,
                                    modifier = Modifier
                                        .widthIn(max = 480.dp)
                                        .focusRequester(dubButtonFocusRequester),
                                    onClick = { showDubbingDialog = true },
                                )
                                if (chunks.size > 1) {
                                    TvActionButton(
                                        text = "Серии: $activeFirstNum–$activeLastNum (${chunks.size})",
                                        icon = Icons.Rounded.ViewModule,
                                        selected = showRangeDialog,
                                        modifier = Modifier.focusRequester(rangeButtonFocusRequester),
                                        onClick = { showRangeDialog = true },
                                    )
                                }
                                if (episodes.size > 1) {
                                    TvActionButton(
                                        text = "К серии №...",
                                        icon = Icons.Rounded.Dialpad,
                                        selected = showJumpDialog,
                                        modifier = Modifier
                                            .focusRequester(jumpButtonFocusRequester)
                                            .testTag("details_jump_episode_button"),
                                        onClick = {
                                            jumpInput = ""
                                            showJumpDialog = true
                                        },
                                    )
                                }
                                if (hasTitleProgress) {
                                    TvActionButton(
                                        text = "Сбросить прогресс тайтла",
                                        icon = Icons.Rounded.DeleteSweep,
                                        modifier = Modifier
                                            .focusRequester(resetButtonFocusRequester)
                                            .testTag("details_reset_progress_button"),
                                        onClick = { showResetProgressDialog = true },
                                    )
                                }
                            }
                        }
                    }
                }

                // Responsive Episode Grid
                if (visibleEpisodes.isNotEmpty()) {
                    val rows = visibleEpisodes.chunked(episodeColumns)
                    itemsIndexed(
                        items = rows,
                        key = { rIdx, _ -> "ep_row_${safeChunkIdx}_${episodeColumns}_$rIdx" },
                    ) { rowIndex, rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowItems.forEachIndexed { colIndex, ep ->
                                val absoluteIndex = safeChunkIdx * EPISODE_CHUNK_SIZE + rowIndex * episodeColumns + colIndex
                                val epTag = EpisodeMetadataEnricher.resolveEpisodeTag(ep, item.title, allOtherTitles)
                                val epKey = "ep_${ep.numberLabel}"
                                val epFocusRequester = remember(epKey, episodeFocusRequesters) {
                                    episodeFocusRequesters.getOrPut(epKey) { FocusRequester() }
                                }
                                EpisodeGridCard(
                                    episode = ep,
                                    progress = progressByEp[ep.numberLabel],
                                    isLastWatched = watchState?.lastEpisodeNumber == ep.numberLabel,
                                    episodeTag = epTag,
                                    focusRequester = epFocusRequester,
                                    onFocused = { savedState.lastFocusedEpisodeKey = epKey },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("details_ep_card_${ep.numberLabel}"),
                                    onClick = {
                                        savedState.lastFocusedEpisodeKey = epKey
                                        onPlay(
                                            PlaybackRequest(
                                                anime = item,
                                                episodes = episodes,
                                                startIndex = absoluteIndex,
                                                episodeGroups = groups,
                                                initialGroupIndex = safeGroupIndex,
                                                otherTitles = currentDetails.otherTitles,
                                            ),
                                        )
                                    },
                                )
                            }
                            // Fill remaining empty slots in last row
                            repeat(episodeColumns - rowItems.size) {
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

                // Viewing Order & Related Anime
                val relatedItems = currentDetails.relatedAnime.distinctBy { "${it.providerId}:${it.id}" }
                if (relatedItems.isNotEmpty()) {
                    item(key = "related_anime") {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "Порядок просмотра и связанные",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            LazyRow(
                                contentPadding = PaddingValues(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(
                                    items = relatedItems,
                                    key = { rel -> "${rel.providerId}:${rel.id}" },
                                ) { rel ->
                                    RelatedAnimeCard(
                                        item = rel,
                                        onClick = { onOpenAnime(rel.providerId, rel.id) },
                                    )
                                }
                            }
                        }
                    }
                }

                // Similar / Recommended Anime
                val recommendedItems = currentDetails.recommendations.distinctBy { it.compositeKey }
                if (recommendedItems.isNotEmpty()) {
                    item(key = "recommendations") {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(
                                text = "Похожие аниме",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            LazyRow(
                                contentPadding = PaddingValues(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(
                                    items = recommendedItems,
                                    key = { rec -> rec.compositeKey },
                                ) { rec ->
                                    AnimePosterCard(
                                        item = rec,
                                        onClick = { onOpenAnime(rec.providerId, rec.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showDubbingDialog && groups.isNotEmpty()) {
            DubbingPickerDialog(
                groups = groups,
                selectedIndex = safeGroupIndex,
                savedFilter = settings.dubbingFilterState,
                onSelectType = { type ->
                    scope.launch { repository.settingsStore.setDubbingTypeFilter(type) }
                },
                onSelectQuality = { quality ->
                    scope.launch { repository.settingsStore.setDubbingQualityFilter(quality) }
                },
                onSelectPlayer = { playerKey ->
                    scope.launch { repository.settingsStore.setDubbingPlayerFilter(playerKey) }
                },
                onResetFilters = {
                    scope.launch { repository.settingsStore.resetDubbingFilters() }
                },
                onSelect = { idx ->
                    savedState.selectedGroupIndex = idx
                    savedState.restoredFromWatchState = true
                    groups.getOrNull(idx)?.let { chosenGroup ->
                        savedState.lastAppliedDubbingSignature = "manual:${chosenGroup.id}:$idx"
                        repository.saveDubbingPreferenceAsync(providerId, animeId, chosenGroup)
                    }
                    val newEpisodes = groups.getOrNull(idx)?.episodes.orEmpty()
                    val newChunkCount = ((newEpisodes.size + EPISODE_CHUNK_SIZE - 1) / EPISODE_CHUNK_SIZE).coerceAtLeast(1)
                    val targetEpNum = watchState?.lastEpisodeNumber
                        ?: savedState.lastFocusedEpisodeKey?.removePrefix("ep_")
                    val matchedEpIdx = if (!targetEpNum.isNullOrBlank()) {
                        newEpisodes.indexOfFirst { it.numberLabel == targetEpNum }
                    } else {
                        -1
                    }
                    savedState.selectedChunkIndex = if (matchedEpIdx >= 0) {
                        matchedEpIdx / EPISODE_CHUNK_SIZE
                    } else {
                        savedState.selectedChunkIndex.coerceIn(0, newChunkCount - 1)
                    }
                    showDubbingDialog = false
                    requestFocusLater(DetailsFocusTarget.DUB_BUTTON)
                },
                onDismiss = {
                    showDubbingDialog = false
                    requestFocusLater(DetailsFocusTarget.DUB_BUTTON)
                },
            )
        }

        if (showRangeDialog && chunks.size > 1) {
            EpisodeRangePickerDialog(
                chunks = chunks,
                totalEpisodes = episodes.size,
                selectedChunkIndex = safeChunkIdx,
                progressByEp = progressByEp,
                lastWatchedEpisodeNumber = watchState?.lastEpisodeNumber,
                animeTitle = item.title,
                otherTitles = allOtherTitles,
                onSelectChunk = { cIdx ->
                    savedState.selectedChunkIndex = cIdx
                    savedState.restoredFromWatchState = true
                    showRangeDialog = false
                    requestFocusLater(DetailsFocusTarget.RANGE_BUTTON)
                },
                onDismiss = {
                    showRangeDialog = false
                    requestFocusLater(DetailsFocusTarget.RANGE_BUTTON)
                },
            )
        }

        if (showJumpDialog) {
            QuickJumpEpisodeOverlay(
                jumpInput = jumpInput,
                episodes = episodes,
                animeTitle = item.title,
                otherTitles = allOtherTitles,
                onInputChange = { jumpInput = it },
                onPlayEpisode = { matchedIndex ->
                    episodes.getOrNull(matchedIndex)?.let { ep ->
                        savedState.lastFocusedEpisodeKey = "ep_${ep.numberLabel}"
                    }
                    showJumpDialog = false
                    onPlay(
                        PlaybackRequest(
                            anime = item,
                            episodes = episodes,
                            startIndex = matchedIndex,
                            episodeGroups = groups,
                            initialGroupIndex = safeGroupIndex,
                            otherTitles = currentDetails.otherTitles,
                        ),
                    )
                },
                onShowInList = { matchedIndex ->
                    val targetChunk = matchedIndex / EPISODE_CHUNK_SIZE
                    val inChunkIdx = matchedIndex % EPISODE_CHUNK_SIZE
                    val targetRow = inChunkIdx / currentEpisodeColumns.coerceAtLeast(1)
                    savedState.selectedChunkIndex = targetChunk
                    savedState.restoredFromWatchState = true
                    episodes.getOrNull(matchedIndex)?.let { ep ->
                        savedState.lastFocusedEpisodeKey = "ep_${ep.numberLabel}"
                    }
                    showJumpDialog = false
                    scope.launch {
                        // Item indices: 0 = top_nav, 1 = header, 2 = episode_control_panel, 3+ = episode rows
                        savedState.listState.scrollToItem((3 + targetRow).coerceAtLeast(2))
                        requestFocusLater(DetailsFocusTarget.LAST_EPISODE)
                    }
                },
                onMarkWatchedBefore = { targetN ->
                    showJumpDialog = false
                    scope.launch {
                        repository.markEpisodesWatchedUpTo(
                            anime = item,
                            episodes = episodes,
                            upToNumberSort = targetN,
                        )
                        requestFocusLater(DetailsFocusTarget.JUMP_BUTTON)
                    }
                },
                onDismiss = {
                    showJumpDialog = false
                    requestFocusLater(DetailsFocusTarget.JUMP_BUTTON)
                },
            )
        }

        if (showResetProgressDialog) {
            ResetProgressConfirmDialog(
                animeTitle = item.title,
                onConfirm = {
                    showResetProgressDialog = false
                    savedState.lastFocusedEpisodeKey = null
                    scope.launch {
                        repository.resetAnimeProgress(item.providerId, item.id)
                        requestFocusLater(DetailsFocusTarget.DUB_BUTTON)
                    }
                },
                onDismiss = {
                    showResetProgressDialog = false
                    requestFocusLater(DetailsFocusTarget.RESET_BUTTON)
                },
            )
        }
    }
}

@Composable
private fun DubbingPickerDialog(
    groups: List<EpisodeGroup>,
    selectedIndex: Int,
    savedFilter: DubbingFilterState,
    onSelectType: (DubbingType) -> Unit,
    onSelectQuality: (DubbingQualityFilter) -> Unit,
    onSelectPlayer: (String) -> Unit,
    onResetFilters: () -> Unit,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val safeSelectedIndex = selectedIndex.coerceIn(0, (groups.size - 1).coerceAtLeast(0))
        val availableFilters = remember(groups) { DubbingPickerLogic.computeAvailableFilters(groups) }
        var hasLocalOverride by remember(groups) { mutableStateOf(false) }
        var filterState by remember(groups) {
            mutableStateOf(DubbingPickerLogic.resolveEffectiveFilter(groups, savedFilter))
        }
        LaunchedEffect(savedFilter, groups) {
            if (!hasLocalOverride) {
                filterState = DubbingPickerLogic.resolveEffectiveFilter(groups, savedFilter)
            }
        }

        val entries = remember(groups, filterState) {
            DubbingPickerLogic.buildPickerEntries(groups, filterState)
        }
        val selectedEntryIdx = remember(entries, safeSelectedIndex) {
            entries.indexOfFirst { it.containsGroupIndex(safeSelectedIndex) }
        }
        val listState = rememberLazyListState()
        val entryFocusRequesters = remember(entries) {
            entries.associate { it.id to FocusRequester() }
        }
        val emptyResetFocusRequester = remember { FocusRequester() }
        var focusRestoreSeq by remember { mutableIntStateOf(0) }

        // Focus selected row on initial dialog open (and after explicit Reset Filters),
        // without stealing focus from filter chips while the user toggles filters.
        LaunchedEffect(focusRestoreSeq) {
            if (entries.isEmpty()) {
                withFrameNanos {}
                runCatching { emptyResetFocusRequester.requestFocus() }
                return@LaunchedEffect
            }
            val targetIdx = if (selectedEntryIdx >= 0) selectedEntryIdx else 0
            val targetId = entries[targetIdx].id
            listState.scrollToItem((targetIdx - 1).coerceAtLeast(0))
            withFrameNanos {}
            val focused = runCatching {
                entryFocusRequesters[targetId]?.requestFocus()
            }.isSuccess
            if (!focused) {
                listState.scrollToItem(targetIdx)
                withFrameNanos {}
                runCatching { entryFocusRequesters[targetId]?.requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(700.dp)
                    .heightIn(max = 500.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.BgSurface)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = AniColors.AccentCoral,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = "Озвучка и плеер",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    val countLabel = if (filterState.isAutoPlayer && entries.size != groups.size) {
                        "Показано: ${entries.size} (ист.: ${groups.size})"
                    } else {
                        "Всего: ${entries.size}"
                    }
                    Text(
                        text = countLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                    )
                }

                DubbingFilterBar(
                    availableFilters = availableFilters,
                    filterState = filterState,
                    onSelectType = { type ->
                        hasLocalOverride = true
                        filterState = filterState.copy(type = type)
                        onSelectType(type)
                    },
                    onSelectQuality = { quality ->
                        hasLocalOverride = true
                        filterState = filterState.copy(quality = quality)
                        onSelectQuality(quality)
                    },
                    onSelectPlayer = { playerKey ->
                        hasLocalOverride = true
                        filterState = filterState.copy(playerKey = playerKey)
                        onSelectPlayer(playerKey)
                    },
                )

                if (entries.isEmpty()) {
                    DubbingPickerEmptyState(
                        resetFocusRequester = emptyResetFocusRequester,
                        onResetFilters = {
                            hasLocalOverride = true
                            filterState = DubbingFilterState()
                            onResetFilters()
                            focusRestoreSeq += 1
                        },
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(
                            items = entries,
                            key = { _, entry -> entry.id },
                        ) { _, entry ->
                            DubbingPickerEntryRow(
                                entry = entry,
                                isSelected = entry.containsGroupIndex(safeSelectedIndex),
                                focusRequester = entryFocusRequesters[entry.id],
                                onClick = { onSelect(entry.primaryGroupIndex) },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val footerHint = if (filterState.isAutoPlayer && availableFilters.showPlayerRow) {
                        "Автовыбор лучшего плеера с авто-фолбэком"
                    } else {
                        "Выберите озвучку или нажмите «Назад»"
                    }
                    Text(
                        text = footerHint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    TvActionButton(
                        text = "Закрыть",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeRangePickerDialog(
    chunks: List<List<EpisodeSource>>,
    totalEpisodes: Int,
    selectedChunkIndex: Int,
    progressByEp: Map<String, EpisodeProgressEntity>,
    lastWatchedEpisodeNumber: String?,
    animeTitle: String,
    otherTitles: List<String>,
    onSelectChunk: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val safeChunkIdx = selectedChunkIndex.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        val listState = rememberLazyListState()
        val chunkFocusRequesters = remember(chunks.size) { List(chunks.size) { FocusRequester() } }
        val chunkRows = remember(chunks) { chunks.chunked(RANGE_GRID_COLUMNS) }
        val targetRow = safeChunkIdx / RANGE_GRID_COLUMNS

        LaunchedEffect(chunks.size, safeChunkIdx) {
            if (chunks.isEmpty()) return@LaunchedEffect
            listState.scrollToItem((targetRow - 1).coerceAtLeast(0))
            withFrameNanos {}
            val focused = runCatching {
                chunkFocusRequesters[safeChunkIdx].requestFocus()
            }.isSuccess
            if (!focused) {
                listState.scrollToItem(targetRow)
                withFrameNanos {}
                runCatching { chunkFocusRequesters[safeChunkIdx].requestFocus() }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(720.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.BgSurface)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ViewModule,
                            contentDescription = null,
                            tint = AniColors.AccentCyan,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = "Диапазон серий",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    Text(
                        text = "${chunks.size} групп • $totalEpisodes сер.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = chunkRows,
                        key = { rIdx, _ -> "range_row_$rIdx" },
                    ) { rowIdx, rowChunks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowChunks.forEachIndexed { colIdx, chunk ->
                                val cIdx = rowIdx * RANGE_GRID_COLUMNS + colIdx
                                val firstNum = chunk.firstOrNull()?.numberLabel
                                    ?: "${cIdx * EPISODE_CHUNK_SIZE + 1}"
                                val lastNum = chunk.lastOrNull()?.numberLabel
                                    ?: "${(cIdx + 1) * EPISODE_CHUNK_SIZE}"
                                val watchedInChunk = remember(chunk, progressByEp) {
                                    chunk.count { ep -> progressByEp[ep.numberLabel]?.isWatched == true }
                                }
                                val containsLastWatched = remember(chunk, lastWatchedEpisodeNumber) {
                                    lastWatchedEpisodeNumber != null &&
                                        chunk.any { it.numberLabel == lastWatchedEpisodeNumber }
                                }
                                val fillerRecapCount = remember(chunk, animeTitle, otherTitles) {
                                    chunk.count { ep ->
                                        EpisodeMetadataEnricher.resolveEpisodeTag(ep, animeTitle, otherTitles) != EpisodeTag.NONE
                                    }
                                }
                                EpisodeRangeTile(
                                    label = "$firstNum–$lastNum",
                                    watchedCount = watchedInChunk,
                                    totalCount = chunk.size,
                                    fillerRecapCount = fillerRecapCount,
                                    isSelected = cIdx == safeChunkIdx,
                                    containsLastWatched = containsLastWatched,
                                    focusRequester = chunkFocusRequesters[cIdx],
                                    onClick = { onSelectChunk(cIdx) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(RANGE_GRID_COLUMNS - rowChunks.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Выберите диапазон или нажмите «Назад»",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                    )
                    TvActionButton(
                        text = "Закрыть",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeRangeTile(
    label: String,
    watchedCount: Int,
    totalCount: Int,
    fillerRecapCount: Int,
    isSelected: Boolean,
    containsLastWatched: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.035f else 1f, tween(120), label = "rangeTileScale")

    val isCompleted = totalCount > 0 && watchedCount >= totalCount
    val fraction = if (totalCount > 0) (watchedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f

    val bg = when {
        focused -> Color.White
        containsLastWatched -> AniColors.AccentCoralSoft
        isSelected -> AniColors.AccentCyan.copy(alpha = 0.20f)
        isCompleted -> Color(0xFF152328)
        else -> AniColors.BgCard
    }
    val borderColor = when {
        focused -> Color.White
        containsLastWatched -> AniColors.AccentCoral
        isSelected -> AniColors.AccentCyan
        isCompleted -> AniColors.AccentEmerald.copy(alpha = 0.55f)
        else -> AniColors.BorderSubtle
    }
    val titleColor = if (focused) AniColors.BgObsidian else Color.White
    val tagHint = if (fillerRecapCount > 0) " · ф/р: $fillerRecapCount" else ""
    val statusText = when {
        isCompleted -> "$watchedCount/$totalCount ✓$tagHint"
        containsLastWatched -> "$watchedCount/$totalCount • тек.$tagHint"
        else -> "$watchedCount/$totalCount$tagHint"
    }
    val statusColor = when {
        focused && isCompleted -> Color(0xFF15803D)
        focused && containsLastWatched -> Color(0xFFBE123C)
        focused -> Color(0xFF334155)
        isCompleted -> AniColors.AccentEmerald
        containsLastWatched -> AniColors.AccentCoral
        watchedCount > 0 -> AniColors.AccentCyan
        else -> AniColors.TextSecondary
    }

    Column(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .focusRequester(focusRequester)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(14.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = statusText,
            fontSize = 12.sp,
            fontWeight = if (isCompleted || containsLastWatched) FontWeight.Bold else FontWeight.Medium,
            color = statusColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color(0x26090B12) else Color(0x26FFFFFF)),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(3.dp)
                        .background(
                            when {
                                isCompleted -> AniColors.AccentEmerald
                                containsLastWatched -> AniColors.AccentCoral
                                else -> AniColors.AccentCyan
                            },
                        ),
                )
            }
        }
    }
}

@Composable
private fun QuickJumpEpisodeOverlay(
    jumpInput: String,
    episodes: List<EpisodeSource>,
    animeTitle: String,
    otherTitles: List<String>,
    onInputChange: (String) -> Unit,
    onPlayEpisode: (Int) -> Unit,
    onShowInList: (Int) -> Unit,
    onMarkWatchedBefore: (Double) -> Unit,
    onDismiss: () -> Unit,
) {
    var pendingBulkConfirm by remember { mutableStateOf<Pair<Double, Int>?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val firstKeyFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos {}
            runCatching { firstKeyFocusRequester.requestFocus() }
        }

        val targetNum = jumpInput.toIntOrNull()
        val matchResult = remember(jumpInput, episodes) {
            if (targetNum == null || episodes.isEmpty()) {
                null
            } else {
                val exactIdx = episodes.indexOfFirst {
                    it.numberLabel.trim() == jumpInput || it.numberSort == targetNum.toDouble()
                }
                if (exactIdx >= 0) {
                    exactIdx to true
                } else {
                    val nearestIdx = episodes.indices.minByOrNull { idx ->
                        abs(episodes[idx].numberSort - targetNum.toDouble())
                    } ?: -1
                    if (nearestIdx >= 0) nearestIdx to false else null
                }
            }
        }
        val matchedIndex = matchResult?.first ?: -1
        val isExactMatch = matchResult?.second == true
        val matchedEpisode = episodes.getOrNull(matchedIndex)
        val matchedTag = matchedEpisode?.let {
            EpisodeMetadataEnricher.resolveEpisodeTag(it, animeTitle, otherTitles)
        } ?: EpisodeTag.NONE
        val matchedTagLabel = EpisodeMetadataEnricher.formatBadgeLabel(matchedTag)

        val episodesBefore = remember(episodes, targetNum) {
            val n = targetNum?.takeIf { it > 0 }?.toDouble() ?: return@remember emptyList()
            episodes.filter { it.numberSort < n }
        }

        fun appendDigit(digit: String) {
            if (jumpInput == "0") {
                onInputChange(digit)
            } else if (jumpInput.length < 4) {
                onInputChange(jumpInput + digit)
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C))
                .testTag("jump_episode_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .heightIn(max = 516.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.BgSurface)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Dialpad,
                            contentDescription = null,
                            tint = AniColors.AccentCyan,
                            modifier = Modifier.size(22.dp),
                        )
                        Text("Переход к серии", style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(
                        text = "Всего: ${episodes.size}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                    )
                }

                // Large typed episode number readout + match preview
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(AniColors.BgObsidian)
                        .border(
                            width = 1.dp,
                            color = if (matchedEpisode != null) AniColors.AccentCyan.copy(alpha = 0.6f) else AniColors.BorderSubtle,
                            shape = RoundedCornerShape(16.dp),
                        )
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = jumpInput.ifEmpty { "—" },
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = if (jumpInput.isNotEmpty()) Color.White else AniColors.TextMuted,
                        maxLines = 1,
                        modifier = Modifier.testTag("jump_episode_readout"),
                    )
                    val previewText = when {
                        matchedEpisode != null -> {
                            val prefix = if (isExactMatch) "Найдена" else "Ближайшая"
                            val tagSuffix = matchedTagLabel?.let { " • $it" }.orEmpty()
                            "$prefix: Серия ${matchedEpisode.numberLabel}$tagSuffix"
                        }
                        else -> {
                            val firstLabel = episodes.firstOrNull()?.numberLabel ?: "1"
                            val lastLabel = episodes.lastOrNull()?.numberLabel ?: "${episodes.size}"
                            "Введите номер серии ($firstLabel–$lastLabel)"
                        }
                    }
                    val previewColor = when {
                        matchedEpisode == null -> AniColors.TextSecondary
                        matchedTag.isFiller -> AniColors.AccentGold
                        matchedTag.isRecap -> AniColors.AccentCyan
                        isExactMatch -> AniColors.AccentEmerald
                        else -> AniColors.AccentCyan
                    }
                    Text(
                        text = previewText,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = previewColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // 3x4 TV remote keypad grid
                val keypadRows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("⌫", "0", "C"),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    keypadRows.forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowKeys.forEach { key ->
                                val keyModifier = if (key == "1") {
                                    Modifier
                                        .weight(1f)
                                        .focusRequester(firstKeyFocusRequester)
                                } else {
                                    Modifier.weight(1f)
                                }.testTag("jump_key_$key")
                                TvActionButton(
                                    text = key,
                                    modifier = keyModifier,
                                    onClick = {
                                        when (key) {
                                            "⌫" -> if (jumpInput.isNotEmpty()) onInputChange(jumpInput.dropLast(1))
                                            "C" -> onInputChange("")
                                            else -> appendDigit(key)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }

                // Bottom action buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (matchedIndex >= 0 && matchedEpisode != null) {
                        TvActionButton(
                            text = "Открыть серию ${matchedEpisode.numberLabel}",
                            primary = true,
                            modifier = Modifier
                                .weight(1.15f)
                                .testTag("jump_open_episode_button"),
                            onClick = { onPlayEpisode(matchedIndex) },
                        )
                        TvActionButton(
                            text = "В списке",
                            selected = true,
                            modifier = Modifier
                                .weight(0.95f)
                                .testTag("jump_show_in_list_button"),
                            onClick = { onShowInList(matchedIndex) },
                        )
                    } else {
                        Text(
                            text = "Введите номер серии",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextMuted,
                            modifier = Modifier
                                .weight(2.1f)
                                .padding(horizontal = 4.dp),
                        )
                    }
                    TvActionButton(
                        text = "Закрыть",
                        modifier = Modifier.weight(0.8f),
                        onClick = onDismiss,
                    )
                }

                if (targetNum != null && targetNum > 1 && episodesBefore.isNotEmpty()) {
                    val rangeEnd = targetNum - 1
                    val firstLabel = episodesBefore.firstOrNull()?.numberLabel ?: "1"
                    val rangeLabel = if (firstLabel == "1" || rangeEnd >= 1) {
                        "1…$rangeEnd"
                    } else {
                        "$firstLabel…$rangeEnd"
                    }
                    TvActionButton(
                        text = "Отметить $rangeLabel просмотренными",
                        icon = Icons.Rounded.CheckCircle,
                        selected = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("jump_mark_watched_before_button"),
                        onClick = {
                            val targetDouble = targetNum.toDouble()
                            if (episodesBefore.size == 1) {
                                onMarkWatchedBefore(targetDouble)
                            } else {
                                pendingBulkConfirm = targetDouble to episodesBefore.size
                            }
                        },
                    )
                }
            }
        }
    }

    pendingBulkConfirm?.let { (targetN, count) ->
        val confirmFocus = remember(targetN) { FocusRequester() }
        LaunchedEffect(targetN) {
            withFrameNanos {}
            runCatching { confirmFocus.requestFocus() }
        }

        Dialog(
            onDismissRequest = { pendingBulkConfirm = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC04060C))
                    .testTag("bulk_mark_confirm_dialog"),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .width(460.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(AniColors.BgSurface)
                        .border(1.5.dp, AniColors.AccentCyan.copy(alpha = 0.6f), RoundedCornerShape(22.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = "Отметить $count ${pluralEpisodesRu(count)} просмотренными?",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    val targetInt = targetN.toInt()
                    Text(
                        text = "Все доступные серии текущей группы до №$targetInt будут отмечены просмотренными без изменения статуса серий №$targetInt и выше.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        TvActionButton(
                            text = "Отметить",
                            icon = Icons.Rounded.CheckCircle,
                            primary = true,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(confirmFocus)
                                .testTag("bulk_mark_confirm_button"),
                            onClick = {
                                pendingBulkConfirm = null
                                onMarkWatchedBefore(targetN)
                            },
                        )
                        TvActionButton(
                            text = "Отмена",
                            modifier = Modifier
                                .weight(1f)
                                .testTag("bulk_mark_cancel_button"),
                            onClick = { pendingBulkConfirm = null },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ResetProgressConfirmDialog(
    animeTitle: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { cancelFocus.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C))
                .testTag("reset_progress_confirm_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(480.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(AniColors.BgSurface)
                    .border(1.5.dp, AniColors.AccentCoral.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.DeleteSweep, null, tint = AniColors.AccentCoral)
                    Text("Сбросить прогресс тайтла?", style = MaterialTheme.typography.headlineSmall)
                }
                Text(
                    text = "Будут очищены все локальные отметки серий и позиция просмотра для «$animeTitle» в текущем профиле.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TvActionButton(
                        text = "Сбросить",
                        icon = Icons.Rounded.DeleteSweep,
                        primary = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("reset_progress_confirm_button"),
                        onClick = onConfirm,
                    )
                    TvActionButton(
                        text = "Отмена",
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(cancelFocus)
                            .testTag("reset_progress_cancel_button"),
                        onClick = onDismiss,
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
    episodeTag: EpisodeTag,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()

    LaunchedEffect(focused) {
        if (focused) {
            onFocused?.invoke()
        }
    }

    val isWatched = progress?.isWatched == true
    val badgeLabel = EpisodeMetadataEnricher.formatBadgeLabel(episodeTag)
    val badgeColor = if (episodeTag.isFiller) AniColors.AccentGold else AniColors.AccentCyan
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
        episodeTag.isFiller -> AniColors.AccentGold.copy(alpha = 0.5f)
        episodeTag.isRecap -> AniColors.AccentCyan.copy(alpha = 0.5f)
        else -> AniColors.BorderSubtle
    }
    val focusModifier = if (focusRequester != null) {
        Modifier.focusRequester(focusRequester)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(focusModifier)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(if (focused) 2.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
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
                modifier = Modifier.weight(1f, fill = false),
            )
            if (badgeLabel != null || isWatched) {
                Spacer(Modifier.width(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (badgeLabel != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(
                                    if (focused) badgeColor.copy(alpha = 0.28f)
                                    else badgeColor.copy(alpha = 0.16f),
                                )
                                .border(
                                    width = 1.dp,
                                    color = badgeColor.copy(alpha = 0.75f),
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badgeLabel,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    focused && episodeTag.isFiller -> Color(0xFF92400E)
                                    focused -> Color(0xFF0E7490)
                                    else -> badgeColor
                                },
                                maxLines = 1,
                            )
                        }
                    }
                    if (isWatched) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Просмотрено",
                            tint = AniColors.AccentEmerald,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        val subtitle = when {
            !episode.title.isNullOrBlank() && progress != null && progress.positionMs > 5_000L && !isWatched ->
                "${formatTimeMs(progress.positionMs)} · ${episode.title}"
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
            minLines = 1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )

        Spacer(Modifier.height(8.dp))
        val hasProgressBar = progress != null && progress.progressFraction > 0.02f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    when {
                        !hasProgressBar -> Color.Transparent
                        focused -> Color(0x33000000)
                        else -> Color(0x33FFFFFF)
                    },
                ),
        ) {
            if (hasProgressBar) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress!!.progressFraction)
                        .height(3.dp)
                        .background(if (isWatched) AniColors.AccentEmerald else AniColors.AccentCoral),
                )
            }
        }
    }
}

@Composable
private fun RelatedAnimeCard(
    item: RelatedAnimeItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.04f else 1f, tween(140), label = "relatedScale")

    Column(
        modifier = modifier
            .width(156.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
                .clip(RoundedCornerShape(14.dp))
                .background(AniColors.BgCard)
                .border(
                    width = if (focused) 2.5.dp else 1.dp,
                    color = if (focused) Color.White else AniColors.BorderSubtle,
                    shape = RoundedCornerShape(14.dp),
                ),
        ) {
            AnimeCoverImage(
                url = item.posterUrl,
                title = item.title,
                providerId = item.providerId,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC090B12)),
                        ),
                    ),
            )

            if (item.relationLabel.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(AniColors.AccentCyan.copy(alpha = 0.92f))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = item.relationLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = AniColors.BgObsidian,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val bottomMeta = listOfNotNull(
                item.year?.toString(),
                item.status?.takeIf { it.isNotBlank() },
            ).joinToString(" • ")
            if (bottomMeta.isNotBlank()) {
                Text(
                    text = bottomMeta,
                    fontSize = 10.sp,
                    color = Color(0xFFE2E8F0),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.labelLarge,
            color = if (focused) Color.White else AniColors.TextPrimary,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 17.sp,
        )
    }
}
