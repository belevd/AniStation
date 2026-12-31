package com.anistation.tv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.EpisodeTag
import com.anistation.tv.domain.model.RelatedAnimeItem
import com.anistation.tv.domain.model.TrailerUtils
import com.anistation.tv.domain.model.UnifiedCatalogLogic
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
import com.anistation.tv.ui.components.AnimeQuickActionsDialog
import com.anistation.tv.ui.components.DubbingFilterBar
import com.anistation.tv.ui.components.DubbingPickerEmptyState
import com.anistation.tv.ui.components.DubbingPickerEntryRow
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.TvIconActionButton
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.formatTimeMs
import com.anistation.tv.ui.components.providerBadgeColor
import com.anistation.tv.ui.components.providerShortName
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.DetailsScreenState
import com.anistation.tv.ui.theme.AmbientBackdropGlow
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniSpacing
import com.anistation.tv.ui.theme.rememberAmbientColor
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

private const val EPISODE_CHUNK_SIZE = 50
private const val RANGE_GRID_COLUMNS = 4

private enum class DetailsFocusTarget {
    PRIMARY_CTA,
    LIST_BUTTON,
    MORE_BUTTON,
    DUB_BUTTON,
    RANGE_BUTTON,
    JUMP_BUTTON,
    LAST_EPISODE,
    LAST_RECOMMENDATION,
}

private enum class DetailsHeroAction {
    PRIMARY_CTA,
    LIST,
    FAVORITE,
    MORE,
}

private enum class DetailsEpisodeControl {
    DUBBING,
    RANGE,
    JUMP,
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

private fun pluralDubbingsRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "озвучек"
        mod10 == 1 -> "озвучка"
        mod10 in 2..4 -> "озвучки"
        else -> "озвучек"
    }
}

private fun pluralGroupsRu(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> "групп"
        mod10 == 1 -> "группа"
        mod10 in 2..4 -> "группы"
        else -> "групп"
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
    val dubbingAffinityScores by remember {
        repository.observeDubbingAffinityScores()
    }.collectAsState(initial = emptyMap())
    val episodeProgressList by repository.observeEpisodeProgress(providerId, animeId).collectAsState(initial = emptyList())
    val libraryEntry by repository.observeLibraryEntry(providerId, animeId).collectAsState(initial = null)
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())

    val progressByEp = remember(episodeProgressList) {
        episodeProgressList.associateBy { it.episodeNumber }
    }
    val libraryByCanonical = remember(allLibrary, canonicalMap) {
        allLibrary.associateBy { entry ->
            AnimeIdentityLogic.lookupCanonicalId(
                providerId = entry.providerId,
                animeId = entry.animeId,
                canonicalByProviderKey = canonicalMap,
                fallbackKey = entry.compositeKey,
            )
        }
    }

    var isLoading by remember(providerId, animeId, savedState) { mutableStateOf(savedState.details == null) }
    var errorMsg by remember(providerId, animeId, savedState) { mutableStateOf<String?>(null) }
    var trailerFeedbackMsg by remember(providerId, animeId) { mutableStateOf<String?>(null) }
    var showListPicker by remember(providerId, animeId) { mutableStateOf(false) }
    var showMoreDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showQualityPicker by remember(providerId, animeId) { mutableStateOf(false) }
    var showDubbingDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showRangeDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showJumpDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showResetProgressDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var showDescriptionDialog by remember(providerId, animeId) { mutableStateOf(false) }
    var quickActionRec by remember(providerId, animeId) { mutableStateOf<AnimeItem?>(null) }
    var lastQuickActionRecKey by remember(providerId, animeId) { mutableStateOf<String?>(null) }
    var jumpInput by remember(providerId, animeId) { mutableStateOf("") }
    var currentEpisodeColumns by remember { mutableIntStateOf(5) }
    var focusRestoreCounter by remember(savedState) { mutableIntStateOf(0) }
    var pendingFocusTarget by remember(savedState) { mutableStateOf<Pair<DetailsFocusTarget, Int>?>(null) }
    var focusedHeroAction by remember(providerId, animeId) { mutableStateOf<DetailsHeroAction?>(null) }
    var isActionRowFocused by remember(providerId, animeId) { mutableStateOf(false) }
    var focusedEpisodeControl by remember(providerId, animeId) { mutableStateOf<DetailsEpisodeControl?>(null) }
    var isEpisodeControlBarFocused by remember(providerId, animeId) { mutableStateOf(false) }

    val retryFocusRequester = remember(savedState) { FocusRequester() }
    val primaryCtaFocusRequester = remember(savedState) { FocusRequester() }
    val listButtonFocusRequester = remember(savedState) { FocusRequester() }
    val moreButtonFocusRequester = remember(savedState) { FocusRequester() }
    val dubButtonFocusRequester = remember(savedState) { FocusRequester() }
    val rangeButtonFocusRequester = remember(savedState) { FocusRequester() }
    val jumpButtonFocusRequester = remember(savedState) { FocusRequester() }
    val episodeFocusRequesters = remember(providerId, animeId, savedState) {
        mutableMapOf<String, FocusRequester>()
    }
    val recFocusRequesters = remember(providerId, animeId, savedState) {
        mutableMapOf<String, FocusRequester>()
    }

    fun requestFocusLater(target: DetailsFocusTarget) {
        focusRestoreCounter += 1
        pendingFocusTarget = target to focusRestoreCounter
    }

    BackHandler(
        enabled = isTopLayer &&
            !showListPicker &&
            !showMoreDialog &&
            !showQualityPicker &&
            !showJumpDialog &&
            !showDubbingDialog &&
            !showRangeDialog &&
            !showResetProgressDialog &&
            !showDescriptionDialog &&
            quickActionRec == null,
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

    LaunchedEffect(savedState.details?.item?.compositeKey, settings.enabledProviders, settings.enabledStreamSources) {
        val loaded = savedState.details ?: return@LaunchedEffect
        val aggKey = "${loaded.item.compositeKey}|${settings.enabledProviders.sorted().joinToString(",")}|${settings.enabledStreamSources.sorted().joinToString(",")}"
        if (savedState.aggregatedForKey == aggKey) return@LaunchedEffect

        val prevMerged = UnifiedCatalogLogic.mergeEpisodeGroups(
            primaryGroups = loaded.episodeGroups,
            extraGroups = savedState.aggregatedEnrichment?.extraGroups.orEmpty(),
        )
        val prevSelectedGroupId = prevMerged.getOrNull(savedState.selectedGroupIndex)?.id

        savedState.isLoadingExtraSources = true
        try {
            val enrichment = runCatching {
                repository.loadAggregatedStreams(loaded)
            }.getOrNull()
            if (enrichment != null) {
                savedState.aggregatedEnrichment = enrichment
                savedState.aggregatedForKey = aggKey
                if (enrichment.extraGroups.isNotEmpty()) {
                    val newMerged = UnifiedCatalogLogic.mergeEpisodeGroups(
                        primaryGroups = loaded.episodeGroups,
                        extraGroups = enrichment.extraGroups,
                    )
                    if (prevSelectedGroupId != null) {
                        val preservedIdx = newMerged.indexOfFirst { it.id == prevSelectedGroupId }
                        if (preservedIdx >= 0) {
                            savedState.selectedGroupIndex = preservedIdx
                        }
                    }
                    // Allow preference restoration to re-match if a preferred dubbing just arrived from another source
                    savedState.lastAppliedDubbingSignature = null
                }
            } else {
                savedState.aggregatedForKey = aggKey
            }
        } finally {
            savedState.isLoadingExtraSources = false
        }
    }

    // Load shared Jikan API v4 metadata (episode titles + filler/recap tags + trailer URL) without blocking initial render (#43, #45)
    val effectiveShikiIdForJikan = savedState.aggregatedEnrichment?.enrichedItem?.shikimoriId
        ?: savedState.details?.item?.shikimoriId
    LaunchedEffect(savedState.details?.item?.compositeKey, effectiveShikiIdForJikan) {
        val loaded = savedState.details ?: return@LaunchedEffect
        val shikiId = effectiveShikiIdForJikan?.takeIf { it > 0 } ?: return@LaunchedEffect
        val needsTrailer = loaded.trailerUrl.isNullOrBlank() && savedState.aggregatedEnrichment?.trailerUrl.isNullOrBlank()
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
    LaunchedEffect(
        savedState.details,
        savedState.aggregatedEnrichment,
        dubbingPreference,
        watchState,
        settings.dubbingFilterState,
        dubbingAffinityScores,
    ) {
        val loaded = savedState.details ?: return@LaunchedEffect
        val mergedGroups = UnifiedCatalogLogic.mergeEpisodeGroups(
            primaryGroups = loaded.episodeGroups,
            extraGroups = savedState.aggregatedEnrichment?.extraGroups.orEmpty(),
        )
        val pref = dubbingPreference
        val state = watchState
        val savedFilter = settings.dubbingFilterState
        val topAffinityKey = dubbingAffinityScores.entries.maxByOrNull { it.value }?.let { "${it.key}:${it.value}" }.orEmpty()

        val preferredSignature = when {
            pref != null -> "pref:${pref.groupId}:${pref.translationName}:${pref.playerName}:${pref.updatedAtMs}:${mergedGroups.size}"
            state != null && state.lastTranslationName.isNotBlank() ->
                "watch:${state.lastTranslationName}:${state.lastPlayerName}:${state.updatedAtMs}:${mergedGroups.size}"
            (savedFilter.hasActiveFilter || topAffinityKey.isNotEmpty()) && savedState.lastAppliedDubbingSignature == null ->
                "auto:${savedFilter.type.storedKey}:${savedFilter.quality.storedKey}:$topAffinityKey:${mergedGroups.size}"
            else -> null
        }

        var resolvedGroupIndex = savedState.selectedGroupIndex
        if (preferredSignature != null && preferredSignature != savedState.lastAppliedDubbingSignature && mergedGroups.isNotEmpty()) {
            val idx = when {
                pref != null -> PlayerLogic.findPreferredEpisodeGroupIndex(
                    groups = mergedGroups,
                    preferredGroupId = pref.groupId,
                    preferredTranslation = pref.translationName,
                    preferredPlayer = pref.playerName,
                )
                state != null && state.lastTranslationName.isNotBlank() -> PlayerLogic.findPreferredEpisodeGroupIndex(
                    groups = mergedGroups,
                    preferredGroupId = null,
                    preferredTranslation = state.lastTranslationName,
                    preferredPlayer = state.lastPlayerName,
                )
                else -> DubbingPickerLogic.findDefaultGroupIndexForFilter(
                    groups = mergedGroups,
                    savedFilter = savedFilter,
                    affinityScores = dubbingAffinityScores,
                )
            }
            if (idx >= 0) {
                resolvedGroupIndex = idx
                savedState.selectedGroupIndex = idx
            }
            savedState.lastAppliedDubbingSignature = preferredSignature
        }

        if (!savedState.restoredFromWatchState && state != null) {
            val activeEpisodes = mergedGroups.getOrNull(resolvedGroupIndex)?.episodes.orEmpty()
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

    // Restore focus cleanly when returning to this DetailsScreen from player or nested anime,
    // and auto-focus the primary Watch CTA immediately on fresh entry so D-pad never stalls.
    LaunchedEffect(isTopLayer, savedState.details != null) {
        if (!isTopLayer || savedState.details == null) return@LaunchedEffect
        if (showListPicker || showQualityPicker || showDubbingDialog || showRangeDialog || showJumpDialog || showResetProgressDialog || showDescriptionDialog || quickActionRec != null) {
            return@LaunchedEffect
        }
        val targetKey = savedState.lastFocusedEpisodeKey
        if (targetKey != null) {
            withFrameNanos {}
            var focused = episodeFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
            if (!focused) {
                withFrameNanos {}
                focused = episodeFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
            }
            if (!focused) {
                withFrameNanos {}
                runCatching { primaryCtaFocusRequester.requestFocus() }
            }
        } else {
            withFrameNanos {}
            val focused = runCatching { primaryCtaFocusRequester.requestFocus() }.isSuccess
            if (!focused) {
                withFrameNanos {}
                runCatching { primaryCtaFocusRequester.requestFocus() }
            }
        }
    }

    // Auto-focus Retry button whenever DetailsScreen shows its error/not-found state.
    LaunchedEffect(isTopLayer, errorMsg, savedState.details == null, isLoading) {
        if (!isTopLayer || isLoading) return@LaunchedEffect
        if (savedState.details == null || errorMsg != null) {
            withFrameNanos {}
            val focused = runCatching { retryFocusRequester.requestFocus() }.isSuccess
            if (!focused) {
                withFrameNanos {}
                runCatching { retryFocusRequester.requestFocus() }
            }
        }
    }

    // When focus enters the hero action row, ensure the top poster & title are never clipped.
    LaunchedEffect(isActionRowFocused) {
        if (isActionRowFocused && (savedState.listState.firstVisibleItemIndex > 0 || savedState.listState.firstVisibleItemScrollOffset > 0)) {
            withFrameNanos {}
            savedState.listState.animateScrollToItem(0, 0)
        }
    }

    // Restore focus cleanly after closing picker/jump/reset/description dialogs
    LaunchedEffect(pendingFocusTarget) {
        val (target, _) = pendingFocusTarget ?: return@LaunchedEffect
        withFrameNanos {}
        when (target) {
            DetailsFocusTarget.PRIMARY_CTA -> runCatching { primaryCtaFocusRequester.requestFocus() }
            DetailsFocusTarget.LIST_BUTTON -> runCatching { listButtonFocusRequester.requestFocus() }
            DetailsFocusTarget.MORE_BUTTON -> {
                val focused = runCatching { moreButtonFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    runCatching { primaryCtaFocusRequester.requestFocus() }
                }
            }
            DetailsFocusTarget.DUB_BUTTON -> {
                val focused = runCatching { dubButtonFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    runCatching { primaryCtaFocusRequester.requestFocus() }
                }
            }
            DetailsFocusTarget.RANGE_BUTTON -> {
                val focused = runCatching { rangeButtonFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    val dubFocused = runCatching { dubButtonFocusRequester.requestFocus() }.isSuccess
                    if (!dubFocused) runCatching { primaryCtaFocusRequester.requestFocus() }
                }
            }
            DetailsFocusTarget.JUMP_BUTTON -> {
                val focused = runCatching { jumpButtonFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    val dubFocused = runCatching { dubButtonFocusRequester.requestFocus() }.isSuccess
                    if (!dubFocused) runCatching { primaryCtaFocusRequester.requestFocus() }
                }
            }
            DetailsFocusTarget.LAST_EPISODE -> {
                val targetKey = savedState.lastFocusedEpisodeKey
                var focused = false
                if (targetKey != null) {
                    focused = episodeFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
                    if (!focused) {
                        withFrameNanos {}
                        focused = episodeFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
                    }
                }
                if (!focused) {
                    withFrameNanos {}
                    runCatching { primaryCtaFocusRequester.requestFocus() }
                }
            }
            DetailsFocusTarget.LAST_RECOMMENDATION -> {
                val targetKey = lastQuickActionRecKey
                var focused = false
                if (targetKey != null) {
                    focused = recFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
                    if (!focused) {
                        withFrameNanos {}
                        focused = recFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
                    }
                }
                if (!focused) {
                    withFrameNanos {}
                    runCatching { primaryCtaFocusRequester.requestFocus() }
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
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = AniSpacing.ScreenHorizontal),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = errorMsg ?: "Аниме не найдено",
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 640.dp),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvActionButton(
                        text = "Повторить",
                        icon = Icons.Rounded.Refresh,
                        primary = true,
                        modifier = Modifier.focusRequester(retryFocusRequester),
                        onClick = { loadDetails() },
                    )
                    TvActionButton("Назад", icon = Icons.AutoMirrored.Rounded.ArrowBack, onClick = onBack)
                }
            }
            return@Box
        }

        val enrichment = savedState.aggregatedEnrichment
        val item = enrichment?.enrichedItem ?: currentDetails.item
        val allOtherTitles = remember(item.originalTitle, currentDetails.otherTitles) {
            (listOfNotNull(item.originalTitle) + currentDetails.otherTitles).distinct()
        }
        val jikanMeta = savedState.jikanMetadata
        val mergedRawGroups = remember(currentDetails.episodeGroups, enrichment) {
            UnifiedCatalogLogic.mergeEpisodeGroups(
                primaryGroups = currentDetails.episodeGroups,
                extraGroups = enrichment?.extraGroups.orEmpty(),
            )
        }
        val groups = remember(mergedRawGroups, jikanMeta, item.title, allOtherTitles) {
            EpisodeMetadataEnricher.applyJikanMetadataToGroups(
                groups = mergedRawGroups,
                metadata = jikanMeta,
                animeTitle = item.title,
                otherTitles = allOtherTitles,
            )
        }
        val effectiveTrailerUrl = currentDetails.trailerUrl ?: enrichment?.trailerUrl ?: jikanMeta?.trailerUrl
        val connectedSourceLabels = remember(enrichment, currentDetails.item.providerId, groups) {
            val ids = linkedSetOf<String>()
            ids.addAll(enrichment?.connectedProviderIds.orEmpty())
            groups.mapNotNullTo(ids) { it.sourceProviderId }
            if (ids.isEmpty()) ids.add(currentDetails.item.providerId)
            ids.map { id ->
                repository.registry.get(id)?.displayName
                    ?: repository.streamSourceRegistry.get(id)?.displayName
                    ?: providerShortName(id)
            }.distinct()
        }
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
        val savedEpIndex = remember(episodes, watchState) {
            val savedNum = watchState?.lastEpisodeNumber ?: return@remember -1
            episodes.indexOfFirst { it.numberLabel == savedNum }
        }
        val resumeIndex = remember(episodes, watchState, savedEpIndex, settings.skipFillers, item.title, allOtherTitles) {
            when {
                watchState == null || savedEpIndex < 0 -> 0
                watchState!!.isCompleted && savedEpIndex + 1 < episodes.size -> {
                    PlayerLogic.findNextPlayableEpisodeIndex(
                        episodes = episodes,
                        currentIndex = savedEpIndex,
                        skipFillers = settings.skipFillers,
                    ) { ep ->
                        EpisodeMetadataEnricher.resolveEpisodeTag(ep, item.title, allOtherTitles).shouldSkipWhenSkipFillersEnabled
                    } ?: (savedEpIndex + 1).coerceAtMost((episodes.size - 1).coerceAtLeast(0))
                }
                watchState!!.isCompleted && savedEpIndex == episodes.lastIndex -> 0
                else -> savedEpIndex
            }
        }
        val ctaLabel = remember(episodes, watchState, resumeIndex, savedEpIndex, savedState.isLoadingExtraSources) {
            val ep = episodes.getOrNull(resumeIndex)
            when {
                ep == null -> if (savedState.isLoadingExtraSources) "Ищем серии..." else "Нет доступных серий"
                watchState == null || savedEpIndex < 0 -> "Смотреть • Серия ${ep.numberLabel}"
                watchState!!.isCompleted && savedEpIndex == episodes.lastIndex ->
                    "Смотреть заново • Серия ${episodes.first().numberLabel}"
                watchState!!.isCompleted && ep.numberLabel != watchState!!.lastEpisodeNumber ->
                    "Следующая • Серия ${ep.numberLabel}"
                else -> "Продолжить • Серия ${ep.numberLabel} (${formatTimeMs(watchState!!.positionMs)})"
            }
        }

        // Background full-bleed artwork (downsampled to 720p to keep TV memory & decode fast)
        val backdropUrl = item.backdropUrl ?: item.posterUrl
        val ambientColor by rememberAmbientColor(imageUrl = backdropUrl)
        val backdropRequest = remember(context, backdropUrl) {
            if (backdropUrl.isBlank()) {
                null
            } else {
                ImageRequest.Builder(context)
                    .data(backdropUrl)
                    .size(1280, 720)
                    .precision(Precision.INEXACT)
                    .build()
            }
        }
        if (backdropRequest != null) {
            AsyncImage(
                model = backdropRequest,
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
                            0.0f to Color(0xCC090B12),
                            0.45f to Color(0xE8090B12),
                            0.85f to Color(0xFF090B12),
                        ),
                    ),
                ),
        )
        AmbientBackdropGlow(
            ambientColor = ambientColor,
            alpha = 0.24f,
            modifier = Modifier.fillMaxSize(),
        )

        @OptIn(ExperimentalFoundationApi::class)
        val verticalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
            leadingMargin = 28.dp,
            trailingMargin = 48.dp,
        )

        @OptIn(ExperimentalFoundationApi::class)
        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val episodeColumns = calculateGridColumns(
                maxWidth = maxWidth - (AniSpacing.ScreenHorizontal * 2),
                minCardWidth = 172.dp,
                spacing = 12.dp,
            )
            SideEffect {
                currentEpisodeColumns = episodeColumns
            }

            val relatedItems = remember(currentDetails.relatedAnime, enrichment?.relatedAnime) {
                currentDetails.relatedAnime
                    .ifEmpty { enrichment?.relatedAnime.orEmpty() }
                    .distinctBy { "${it.providerId}:${it.id}" }
            }
            val recommendedItems = remember(currentDetails.recommendations, enrichment?.recommendations) {
                currentDetails.recommendations
                    .ifEmpty { enrichment?.recommendations.orEmpty() }
                    .distinctBy { it.compositeKey }
            }

            LazyColumn(
                state = savedState.listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = AniSpacing.ScreenHorizontal, vertical = AniSpacing.ScreenTop),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Compact non-focusable top metadata strip (hardware Back button returns cleanly without stealing initial focus)
                item(key = "top_nav") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Назад на пульте — вернуться",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AniColors.TextSecondary,
                        )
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
                                Text(
                                    text = alt,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.height(10.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                item.rating?.takeIf { it > 0.0 }?.let { r ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                    ) {
                                        Icon(Icons.Rounded.Star, null, tint = AniColors.AccentGold, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(String.format(Locale.US, "%.2f", r), color = AniColors.AccentGold, fontWeight = FontWeight.Bold)
                                    }
                                }
                                item.year?.let {
                                    Text("$it г.", color = AniColors.TextPrimary, modifier = Modifier.align(Alignment.CenterVertically))
                                }
                                item.status?.takeIf { it.isNotBlank() }?.let { rawStatus ->
                                    val normalizedStatus = rawStatus.trim().replaceFirstChar { it.titlecase() }
                                    Text("• $normalizedStatus", color = AniColors.TextSecondary, modifier = Modifier.align(Alignment.CenterVertically))
                                }
                                if (episodes.isNotEmpty()) {
                                    Text(
                                        "• ${episodes.size} сер.",
                                        color = AniColors.AccentCyan,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                    )
                                }
                                currentDetails.ageRating?.let {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterVertically)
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
                                    color = Color(0xFFCBD5E1),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            val hasLongDescription = item.description.trim().length > 180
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
                            val qualityButtonText = when {
                                settings.preferredQuality <= 0 -> "Качество: Авто"
                                settings.preferredQuality >= 2160 -> "Качество: Макс (4K)"
                                settings.preferredQuality >= 1440 -> "Качество: 2K"
                                else -> "Качество: ${settings.preferredQuality}p"
                            }
                            val listActionCaption = activeListStatus?.let { "В списке: ${it.labelRu}" } ?: "Добавить в список"
                            val favActionCaption = if (isFav) "В избранном" else "Добавить в избранное"
                            val currentWatch = watchState
                            val isExcludedFromContinue = currentWatch != null && (
                                currentWatch.isDismissedFromContinueWatching ||
                                    activeListStatus == WatchListType.DROPPED
                                )

                            Row(
                                modifier = Modifier.onFocusChanged { state ->
                                    isActionRowFocused = state.hasFocus
                                },
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TvActionButton(
                                    text = ctaLabel,
                                    icon = if (episodes.isEmpty()) null else Icons.Rounded.PlayArrow,
                                    primary = true,
                                    muted = episodes.isEmpty(),
                                    modifier = Modifier
                                        .focusRequester(primaryCtaFocusRequester)
                                        .testTag("details_primary_cta"),
                                    onFocused = { focusedHeroAction = DetailsHeroAction.PRIMARY_CTA },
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
                                TvIconActionButton(
                                    icon = if (activeListStatus != null) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                    contentDescription = listActionCaption,
                                    selected = activeListStatus != null,
                                    modifier = Modifier
                                        .focusRequester(listButtonFocusRequester)
                                        .testTag("details_list_button"),
                                    onFocused = { focusedHeroAction = DetailsHeroAction.LIST },
                                    onClick = {
                                        showMoreDialog = false
                                        showQualityPicker = false
                                        showListPicker = true
                                    },
                                )
                                TvIconActionButton(
                                    icon = if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = favActionCaption,
                                    selected = isFav,
                                    modifier = Modifier.testTag("details_favorite_button"),
                                    onFocused = { focusedHeroAction = DetailsHeroAction.FAVORITE },
                                    onClick = {
                                        scope.launch { repository.toggleFavorite(item) }
                                    },
                                )
                                TvIconActionButton(
                                    icon = Icons.Rounded.MoreHoriz,
                                    contentDescription = "Ещё действия",
                                    modifier = Modifier
                                        .focusRequester(moreButtonFocusRequester)
                                        .testTag("details_more_button"),
                                    onFocused = { focusedHeroAction = DetailsHeroAction.MORE },
                                    onClick = {
                                        showListPicker = false
                                        showQualityPicker = false
                                        showMoreDialog = true
                                    },
                                )
                            }

                            // Reactive live caption for icon-only actions (updates immediately on toggle like Favorite)
                            Spacer(Modifier.height(8.dp))
                            val idleStatusSummary = buildList {
                                activeGroup?.displayLabelWithQuality?.takeIf { it.isNotBlank() }?.let { add(it) }
                                activeListStatus?.let { add(it.labelRu) }
                                if (isFav) add("В избранном")
                                add(qualityButtonText)
                            }.joinToString(" • ")
                            val isIconActionFocused = isActionRowFocused &&
                                focusedHeroAction != null &&
                                focusedHeroAction != DetailsHeroAction.PRIMARY_CTA
                            val captionText = when (if (isActionRowFocused) focusedHeroAction else null) {
                                DetailsHeroAction.LIST -> listActionCaption
                                DetailsHeroAction.FAVORITE -> if (isFav) "В избранном • нажмите OK, чтобы убрать" else "Добавить в избранное"
                                DetailsHeroAction.MORE -> "Ещё: качество, описание, трейлер и прогресс"
                                DetailsHeroAction.PRIMARY_CTA, null -> idleStatusSummary
                            }
                            Text(
                                text = captionText,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isIconActionFocused) AniColors.FocusCoralEnd else AniColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("details_action_caption"),
                            )

                            // Aggregated stream sources status (ADR-0011: all dubbings merged into one card)
                            if (trailerFeedbackMsg != null) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = trailerFeedbackMsg.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = AniColors.AccentGold,
                                    modifier = Modifier.testTag("details_trailer_feedback"),
                                )
                            }
                            if (savedState.isLoadingExtraSources || connectedSourceLabels.size > 1) {
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.testTag("details_connected_sources"),
                                ) {
                                    if (savedState.isLoadingExtraSources) {
                                        CircularProgressIndicator(
                                            color = AniColors.AccentCyan,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = "Подгружаем озвучки из других источников...",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = AniColors.TextSecondary,
                                        )
                                    } else {
                                        Text(
                                            text = "Источники озвучек: ${connectedSourceLabels.joinToString(" • ")}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = AniColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Frameless cinematic episodes header + glass control bar directly above the episode grid
                if (groups.isNotEmpty() && activeGroup != null) {
                    item(key = "episode_control_panel") {
                        val smartDubbingCount = remember(groups) {
                            DubbingPickerLogic.buildPickerEntries(groups).size
                        }
                        val dubbingDisplayTitle = remember(activeGroup) {
                            activeGroup.translationName.trim().ifBlank { activeGroup.displayLabel }
                        }
                        val qualityBadge = activeGroup.maxQualityHint?.trim()?.takeIf { it.isNotEmpty() }
                        val isQualityFullHd = qualityBadge?.let {
                            it.contains("1080") || it.contains("1440") || it.contains("2160") || it.contains("4K", ignoreCase = true)
                        } == true
                        val watchedFraction = if (episodes.isNotEmpty()) {
                            (watchedCount.toFloat() / episodes.size.toFloat()).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        val allWatched = episodes.isNotEmpty() && watchedCount >= episodes.size

                        val idleMetaSummary = remember(activeGroup, smartDubbingCount, chunks.size, safeChunkIdx) {
                            buildList {
                                activeGroup.playerName
                                    .trim()
                                    .takeIf { it.isNotEmpty() && !dubbingDisplayTitle.contains(it, ignoreCase = true) }
                                    ?.let { add("Плеер: $it") }
                                if (smartDubbingCount > 1) {
                                    add("$smartDubbingCount ${pluralDubbingsRu(smartDubbingCount)}")
                                }
                                if (chunks.size > 1) {
                                    add("группа ${safeChunkIdx + 1} из ${chunks.size}")
                                }
                            }.joinToString(" • ")
                        }
                        val episodeCaptionText = when (if (isEpisodeControlBarFocused) focusedEpisodeControl else null) {
                            DetailsEpisodeControl.DUBBING -> {
                                val countSuffix = if (smartDubbingCount > 1) {
                                    " • доступно $smartDubbingCount ${pluralDubbingsRu(smartDubbingCount)}"
                                } else {
                                    ""
                                }
                                "Выбрать озвучку • ${activeGroup.displayLabelWithQuality}$countSuffix"
                            }
                            DetailsEpisodeControl.RANGE ->
                                "Диапазон серий • $activeFirstNum–$activeLastNum (${safeChunkIdx + 1} из ${chunks.size})"
                            DetailsEpisodeControl.JUMP ->
                                "Перейти к серии по номеру или отметить просмотренными"
                            null -> idleMetaSummary.ifBlank { "Выберите серию для просмотра" }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp, bottom = 2.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(
                                        Brush.horizontalGradient(
                                            colorStops = arrayOf(
                                                0.0f to Color.White.copy(alpha = 0.14f),
                                                0.55f to Color.White.copy(alpha = 0.06f),
                                                1.0f to Color.Transparent,
                                            ),
                                        ),
                                    ),
                            )

                            Spacer(Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Left: Section title + quiet inline progress indicator
                                Row(
                                    modifier = Modifier.weight(1f, fill = false),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        text = "Серии",
                                        style = MaterialTheme.typography.headlineSmall,
                                        maxLines = 1,
                                    )
                                    if (episodes.isNotEmpty()) {
                                        when {
                                            allWatched -> {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.CheckCircle,
                                                        contentDescription = null,
                                                        tint = AniColors.AccentEmerald,
                                                        modifier = Modifier.size(15.dp),
                                                    )
                                                    Text(
                                                        text = "Все ${episodes.size}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = AniColors.AccentEmerald,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                }
                                            }
                                            watchedCount > 0 -> {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        text = "$watchedCount из ${episodes.size}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = AniColors.TextSecondary,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                    )
                                                    Box(
                                                        modifier = Modifier
                                                            .width(52.dp)
                                                            .height(3.dp)
                                                            .clip(RoundedCornerShape(999.dp))
                                                            .background(Color(0x28FFFFFF)),
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth(watchedFraction)
                                                                .height(3.dp)
                                                                .background(AniColors.AccentCoral),
                                                        )
                                                    }
                                                }
                                            }
                                            else -> {
                                                Text(
                                                    text = "${episodes.size} сер.",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = AniColors.TextMuted,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.width(16.dp))

                                // Right: Glass selector pills + icon-only Quick Jump trigger
                                Row(
                                    modifier = Modifier.onFocusChanged { state ->
                                        isEpisodeControlBarFocused = state.hasFocus
                                    },
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    DetailsControlPill(
                                        text = dubbingDisplayTitle,
                                        icon = Icons.Rounded.RecordVoiceOver,
                                        badge = qualityBadge,
                                        badgeHighlight = isQualityFullHd,
                                        showDropdownArrow = smartDubbingCount > 1 || groups.size > 1,
                                        selected = showDubbingDialog,
                                        onFocused = { focusedEpisodeControl = DetailsEpisodeControl.DUBBING },
                                        modifier = Modifier
                                            .widthIn(max = 320.dp)
                                            .focusRequester(dubButtonFocusRequester)
                                            .testTag("details_dubbing_button"),
                                        onClick = { showDubbingDialog = true },
                                    )
                                    if (chunks.size > 1) {
                                        DetailsControlPill(
                                            text = "$activeFirstNum–$activeLastNum",
                                            icon = Icons.Rounded.ViewModule,
                                            showDropdownArrow = true,
                                            selected = showRangeDialog,
                                            onFocused = { focusedEpisodeControl = DetailsEpisodeControl.RANGE },
                                            modifier = Modifier
                                                .focusRequester(rangeButtonFocusRequester)
                                                .testTag("details_range_button"),
                                            onClick = { showRangeDialog = true },
                                        )
                                    }
                                    if (episodes.size > 1) {
                                        TvIconActionButton(
                                            icon = Icons.Rounded.Dialpad,
                                            contentDescription = "Перейти к серии",
                                            selected = showJumpDialog,
                                            size = 40.dp,
                                            iconSize = 18.dp,
                                            onFocused = { focusedEpisodeControl = DetailsEpisodeControl.JUMP },
                                            modifier = Modifier
                                                .focusRequester(jumpButtonFocusRequester)
                                                .testTag("details_jump_episode_button"),
                                            onClick = {
                                                jumpInput = ""
                                                showJumpDialog = true
                                            },
                                        )
                                    }
                                }
                            }

                            Text(
                                text = episodeCaptionText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isEpisodeControlBarFocused) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isEpisodeControlBarFocused) AniColors.FocusCoralEnd else AniColors.TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("details_episode_controls_caption"),
                            )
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
                                val epTag = remember(ep, item.title, allOtherTitles) {
                                    EpisodeMetadataEnricher.resolveEpisodeTag(ep, item.title, allOtherTitles)
                                }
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
                            text = if (savedState.isLoadingExtraSources) {
                                "Ищем серии в подключённых источниках..."
                            } else {
                                "Видео для этого аниме пока не найдены в подключённых источниках."
                            },
                            style = MaterialTheme.typography.bodyLarge,
                            color = AniColors.TextSecondary,
                        )
                    }
                }

                // Viewing Order & Related Anime
                if (relatedItems.isNotEmpty()) {
                    item(key = "related_anime") {
                        Column(
                            modifier = Modifier.padding(top = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = "Порядок просмотра и связанные",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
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
                if (recommendedItems.isNotEmpty()) {
                    item(key = "recommendations") {
                        Column(
                            modifier = Modifier.padding(top = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(
                                text = "Похожие аниме",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(
                                    items = recommendedItems,
                                    key = { rec -> rec.compositeKey },
                                ) { rec ->
                                    val recFocusRequester = remember(rec.compositeKey, recFocusRequesters) {
                                        recFocusRequesters.getOrPut(rec.compositeKey) { FocusRequester() }
                                    }
                                    AnimePosterCard(
                                        item = rec,
                                        focusRequester = recFocusRequester,
                                        onClick = { onOpenAnime(rec.providerId, rec.id) },
                                        onLongClick = {
                                            lastQuickActionRecKey = rec.compositeKey
                                            quickActionRec = rec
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

        if (showListPicker) {
            WatchListPickerDialog(
                activeStatus = activeListStatus,
                onSelectStatus = { status ->
                    showListPicker = false
                    scope.launch {
                        repository.setAnimeListStatus(
                            item,
                            if (activeListStatus == status) null else status,
                        )
                    }
                    requestFocusLater(DetailsFocusTarget.LIST_BUTTON)
                },
                onDismiss = {
                    showListPicker = false
                    requestFocusLater(DetailsFocusTarget.LIST_BUTTON)
                },
            )
        }

        if (showQualityPicker) {
            QualityPickerDialog(
                preferredQuality = settings.preferredQuality,
                onSelectQuality = { rank ->
                    showQualityPicker = false
                    scope.launch {
                        repository.settingsStore.setPreferredQuality(rank)
                    }
                    requestFocusLater(DetailsFocusTarget.MORE_BUTTON)
                },
                onDismiss = {
                    showQualityPicker = false
                    requestFocusLater(DetailsFocusTarget.MORE_BUTTON)
                },
            )
        }

        if (showDubbingDialog && groups.isNotEmpty()) {
            DubbingPickerDialog(
                groups = groups,
                selectedIndex = safeGroupIndex,
                savedFilter = settings.dubbingFilterState,
                affinityScores = dubbingAffinityScores,
                onSelectType = { type ->
                    scope.launch { repository.settingsStore.setDubbingTypeFilter(type) }
                },
                onSelectQuality = { quality ->
                    scope.launch { repository.settingsStore.setDubbingQualityFilter(quality) }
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
                        requestFocusLater(DetailsFocusTarget.PRIMARY_CTA)
                    }
                },
                onDismiss = {
                    showResetProgressDialog = false
                    requestFocusLater(DetailsFocusTarget.MORE_BUTTON)
                },
            )
        }

        if (showMoreDialog) {
            val qualityLabel = when {
                settings.preferredQuality <= 0 -> "Качество: Авто"
                settings.preferredQuality >= 2160 -> "Качество: Макс (4K)"
                settings.preferredQuality >= 1440 -> "Качество: 2K"
                else -> "Качество: ${settings.preferredQuality}p"
            }
            val currentWatch = watchState
            val isExcludedFromContinue = currentWatch != null && (
                currentWatch.isDismissedFromContinueWatching ||
                    activeListStatus == WatchListType.DROPPED
                )
            DetailsMoreActionsDialog(
                title = item.title,
                qualityLabel = qualityLabel,
                hasLongDescription = item.description.trim().length > 180,
                hasTrailer = trailerLaunchIntent != null,
                canToggleContinueWatching = currentWatch != null && !currentWatch.isSeriesCompleted,
                isExcludedFromContinue = isExcludedFromContinue,
                hasTitleProgress = hasTitleProgress,
                onSelectQuality = {
                    showMoreDialog = false
                    showQualityPicker = true
                },
                onOpenDescription = {
                    showMoreDialog = false
                    showDescriptionDialog = true
                },
                onOpenTrailer = {
                    showMoreDialog = false
                    trailerFeedbackMsg = null
                    trailerLaunchIntent?.let { intent ->
                        TrailerUtils.launchTrailer(context, intent)
                            .onFailure {
                                trailerFeedbackMsg = "Не удалось открыть приложение для просмотра трейлера"
                            }
                    }
                    requestFocusLater(DetailsFocusTarget.MORE_BUTTON)
                },
                onToggleContinueWatching = {
                    scope.launch {
                        if (isExcludedFromContinue) {
                            repository.restoreToContinueWatching(item)
                        } else {
                            repository.setDismissedFromContinueWatching(item.providerId, item.id, true)
                        }
                    }
                },
                onResetProgress = {
                    showMoreDialog = false
                    showResetProgressDialog = true
                },
                onDismiss = {
                    showMoreDialog = false
                    requestFocusLater(DetailsFocusTarget.MORE_BUTTON)
                },
            )
        }

        if (showDescriptionDialog && item.description.isNotBlank()) {
            FullDescriptionDialog(
                title = item.title,
                description = item.description,
                onDismiss = {
                    showDescriptionDialog = false
                    requestFocusLater(DetailsFocusTarget.MORE_BUTTON)
                },
            )
        }

        quickActionRec?.let { rec ->
            val recLibraryEntry = remember(rec, libraryByCanonical, canonicalMap, allLibrary) {
                libraryByCanonical[
                    AnimeIdentityLogic.lookupCanonicalId(
                        providerId = rec.providerId,
                        animeId = rec.id,
                        canonicalByProviderKey = canonicalMap,
                        fallbackKey = rec.compositeKey,
                    ),
                ] ?: libraryByCanonical[AnimeIdentityLogic.canonicalIdFor(rec)]
                    ?: allLibrary.firstOrNull { it.providerId == rec.providerId && it.animeId == rec.id }
            }
            val recIsFavorite = recLibraryEntry?.isFavorite == true
            val recListType = recLibraryEntry?.listType?.let { raw ->
                runCatching { WatchListType.valueOf(raw) }.getOrNull()
            }
            AnimeQuickActionsDialog(
                anime = rec,
                isFavorite = recIsFavorite,
                currentListType = recListType,
                showNotInterested = false,
                onPrimaryAction = {
                    quickActionRec = null
                    onOpenAnime(rec.providerId, rec.id)
                },
                onToggleFavorite = {
                    scope.launch { repository.toggleFavorite(rec) }
                },
                onSetListType = { newListType ->
                    scope.launch { repository.setAnimeListStatus(rec, newListType) }
                },
                onDismiss = {
                    quickActionRec = null
                    requestFocusLater(DetailsFocusTarget.LAST_RECOMMENDATION)
                },
            )
        }
    }
}

@Composable
private fun WatchListPickerDialog(
    activeStatus: WatchListType?,
    onSelectStatus: (WatchListType) -> Unit,
    onDismiss: () -> Unit,
) {
    val statuses = listOf(
        WatchListType.WATCHING,
        WatchListType.PLANNED,
        WatchListType.COMPLETED,
        WatchListType.ON_HOLD,
        WatchListType.DROPPED,
    )
    val initialIdx = statuses.indexOf(activeStatus).coerceAtLeast(0)
    val firstFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { firstFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C))
                .testTag("details_list_picker_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bookmark,
                        contentDescription = null,
                        tint = AniColors.AccentCoral,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "Добавить в список",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
                Text(
                    text = if (activeStatus != null) {
                        "Сейчас: ${activeStatus.labelRu} • повторное нажатие уберёт из списка"
                    } else {
                        "Выберите статус просмотра"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextSecondary,
                )
                Spacer(Modifier.height(2.dp))
                statuses.forEachIndexed { idx, status ->
                    TvActionButton(
                        text = status.labelRu,
                        selected = activeStatus == status,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == initialIdx) Modifier.focusRequester(firstFocusRequester) else Modifier),
                        onClick = { onSelectStatus(status) },
                    )
                }
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun QualityPickerDialog(
    preferredQuality: Int,
    onSelectQuality: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val presets = listOf(
        2160 to "Макс (4K)",
        1440 to "1440p (2K)",
        1080 to "1080p",
        720 to "720p",
        480 to "480p",
        0 to "Авто",
    )
    val initialIdx = presets.indexOfFirst { it.first == preferredQuality }.coerceAtLeast(0)
    val firstFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { firstFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C))
                .testTag("details_quality_picker_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(400.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HighQuality,
                        contentDescription = null,
                        tint = AniColors.AccentCyan,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "Предпочитаемое качество",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                }
                Spacer(Modifier.height(2.dp))
                presets.forEachIndexed { idx, (rank, label) ->
                    TvActionButton(
                        text = label,
                        selected = preferredQuality == rank,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == initialIdx) Modifier.focusRequester(firstFocusRequester) else Modifier),
                        onClick = { onSelectQuality(rank) },
                    )
                }
                Spacer(Modifier.height(4.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss,
                )
            }
        }
    }
}

@Composable
private fun DubbingPickerDialog(
    groups: List<EpisodeGroup>,
    selectedIndex: Int,
    savedFilter: DubbingFilterState,
    affinityScores: Map<String, Int> = emptyMap(),
    onSelectType: (DubbingType) -> Unit,
    onSelectQuality: (DubbingQualityFilter) -> Unit,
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
        val normalizedSaved = remember(savedFilter) {
            savedFilter.copy(playerKey = DubbingPickerLogic.PLAYER_AUTO)
        }
        var filterState by remember(groups) {
            mutableStateOf(DubbingPickerLogic.resolveEffectiveFilter(groups, normalizedSaved))
        }
        LaunchedEffect(normalizedSaved, groups) {
            if (!hasLocalOverride) {
                filterState = DubbingPickerLogic.resolveEffectiveFilter(groups, normalizedSaved)
            }
        }

        val entries = remember(groups, filterState, affinityScores) {
            DubbingPickerLogic.buildPickerEntries(
                groups = groups,
                filter = filterState,
                affinityScores = affinityScores,
            )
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
                    .background(AniColors.ModalFrostedBg)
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
                            text = "Озвучка",
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    }
                    val countLabel = if (entries.size != groups.size) {
                        "Озвучек: ${entries.size} (источн.: ${groups.size})"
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
                    showPlayerFilter = false,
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
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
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
                    val footerHint = "Лучший HD-плеер выбирается автоматически; сменить сервер можно в настройках плеера"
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
                    .background(AniColors.ModalFrostedBg)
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
                        text = "${chunks.size} ${pluralGroupsRu(chunks.size)} • $totalEpisodes сер.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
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
    val scaleState = animateFloatAsState(if (focused) 1.045f else 1f, tween(120), label = "rangeTileScale")

    val isCompleted = totalCount > 0 && watchedCount >= totalCount
    val fraction = if (totalCount > 0) (watchedCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else 0f

    val idleBg = when {
        isSelected || containsLastWatched -> AniColors.GlassSurfaceSelected
        isCompleted -> AniColors.GlassSurfaceMuted
        else -> AniColors.GlassSurface
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        isSelected || containsLastWatched -> AniColors.GlassBorderSelected
        isCompleted -> Color(0x12FFFFFF)
        else -> AniColors.GlassBorder
    }
    val titleColor = when {
        focused -> Color.White
        isCompleted -> Color.White.copy(alpha = 0.72f)
        else -> Color.White
    }
    val baseStatus = when {
        isCompleted -> "Просмотрено"
        containsLastWatched -> "$watchedCount/$totalCount · сейчас"
        else -> "$watchedCount/$totalCount"
    }
    val statusColor = when {
        focused -> Color.White.copy(alpha = 0.90f)
        isCompleted -> AniColors.AccentEmerald
        containsLastWatched -> AniColors.FocusCoralEnd
        watchedCount > 0 -> AniColors.TextSecondary
        else -> AniColors.TextMuted
    }

    Column(
        modifier = modifier
            .focusRequester(focusRequester)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(14.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(14.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (isCompleted) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Просмотрено",
                    tint = if (focused) Color.White else AniColors.AccentEmerald,
                    modifier = Modifier.size(15.dp),
                )
            } else if (containsLastWatched) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Текущий диапазон",
                    tint = if (focused) Color.White else AniColors.FocusCoralEnd,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = baseStatus,
                fontSize = 11.sp,
                fontWeight = if (isCompleted || containsLastWatched || focused) FontWeight.Bold else FontWeight.Medium,
                color = statusColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (fillerRecapCount > 0) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "ф/р $fillerRecapCount",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) Color.White.copy(alpha = 0.85f) else AniColors.AccentGold,
                    maxLines = 1,
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (focused) Color(0x40FFFFFF) else Color(0x22FFFFFF)),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(3.dp)
                        .background(
                            when {
                                focused -> Color.White
                                isCompleted -> AniColors.AccentEmerald.copy(alpha = 0.65f)
                                else -> AniColors.AccentCoral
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
    var hadBulkConfirm by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val firstKeyFocusRequester = remember { FocusRequester() }
        val markWatchedBeforeFocusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            withFrameNanos {}
            runCatching { firstKeyFocusRequester.requestFocus() }
        }
        LaunchedEffect(pendingBulkConfirm) {
            if (pendingBulkConfirm != null) {
                hadBulkConfirm = true
            } else if (hadBulkConfirm) {
                hadBulkConfirm = false
                withFrameNanos {}
                val focused = runCatching { markWatchedBeforeFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    runCatching { firstKeyFocusRequester.requestFocus() }
                }
            }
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
        val matchedTag = remember(matchedEpisode, animeTitle, otherTitles) {
            matchedEpisode?.let {
                EpisodeMetadataEnricher.resolveEpisodeTag(it, animeTitle, otherTitles)
            } ?: EpisodeTag.NONE
        }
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
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || pendingBulkConfirm != null) {
                        return@onPreviewKeyEvent false
                    }
                    when (event.key) {
                        Key.Zero, Key.NumPad0 -> { appendDigit("0"); true }
                        Key.One, Key.NumPad1 -> { appendDigit("1"); true }
                        Key.Two, Key.NumPad2 -> { appendDigit("2"); true }
                        Key.Three, Key.NumPad3 -> { appendDigit("3"); true }
                        Key.Four, Key.NumPad4 -> { appendDigit("4"); true }
                        Key.Five, Key.NumPad5 -> { appendDigit("5"); true }
                        Key.Six, Key.NumPad6 -> { appendDigit("6"); true }
                        Key.Seven, Key.NumPad7 -> { appendDigit("7"); true }
                        Key.Eight, Key.NumPad8 -> { appendDigit("8"); true }
                        Key.Nine, Key.NumPad9 -> { appendDigit("9"); true }
                        Key.Backspace, Key.Delete -> {
                            if (jumpInput.isNotEmpty()) onInputChange(jumpInput.dropLast(1))
                            true
                        }
                        else -> false
                    }
                }
                .testTag("jump_episode_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        .background(AniColors.GlassSurfaceMuted)
                        .border(
                            width = 1.dp,
                            color = if (matchedEpisode != null) AniColors.GlassBorderSelected else AniColors.GlassBorder,
                            shape = RoundedCornerShape(16.dp),
                        )
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = jumpInput.ifEmpty { "—" },
                        fontSize = 26.sp,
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
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    keypadRows.forEach { rowKeys ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowKeys.forEach { key ->
                                val keyModifier = if (key == "1") {
                                    Modifier
                                        .weight(1f)
                                        .focusRequester(firstKeyFocusRequester)
                                } else {
                                    Modifier.weight(1f)
                                }.testTag("jump_key_$key")
                                JumpKeypadKey(
                                    label = key,
                                    isAction = key == "⌫" || key == "C",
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
                            text = "Серия ${matchedEpisode.numberLabel}",
                            icon = Icons.Rounded.PlayArrow,
                            primary = true,
                            modifier = Modifier
                                .weight(1.15f)
                                .testTag("jump_open_episode_button"),
                            onClick = { onPlayEpisode(matchedIndex) },
                        )
                        TvActionButton(
                            text = "В списке",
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
                    val firstLabel = episodesBefore.first().numberLabel
                    val lastLabel = episodesBefore.last().numberLabel
                    val rangeLabel = if (episodesBefore.size == 1) {
                        "серию $firstLabel"
                    } else {
                        "$firstLabel…$lastLabel"
                    }
                    val bulkButtonText = if (episodesBefore.size == 1) {
                        "Отметить $rangeLabel просмотренной"
                    } else {
                        "Отметить $rangeLabel просмотренными"
                    }
                    TvActionButton(
                        text = bulkButtonText,
                        icon = Icons.Rounded.CheckCircle,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(markWatchedBeforeFocusRequester)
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
                        .background(AniColors.ModalFrostedBg)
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
                    .background(AniColors.ModalFrostedBg)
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
private fun FullDescriptionDialog(
    title: String,
    description: String,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val scrollState = rememberScrollState()
        val scope = rememberCoroutineScope()
        val closeFocusRequester = remember { FocusRequester() }
        val scrollStepPx = with(LocalDensity.current) { 88.dp.toPx() }
        var scrollJob by remember { mutableStateOf<Job?>(null) }

        LaunchedEffect(Unit) {
            withFrameNanos {}
            runCatching { closeFocusRequester.requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C))
                .testTag("details_description_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(680.dp)
                    .heightIn(max = 460.dp)
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (keyEvent.key) {
                            Key.DirectionDown -> {
                                if (scrollState.canScrollForward) {
                                    scrollJob?.cancel()
                                    scrollJob = scope.launch { scrollState.animateScrollBy(scrollStepPx) }
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.DirectionUp -> {
                                if (scrollState.canScrollBackward) {
                                    scrollJob?.cancel()
                                    scrollJob = scope.launch { scrollState.animateScrollBy(-scrollStepPx) }
                                    true
                                } else {
                                    false
                                }
                            }
                            else -> false
                        }
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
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
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = AniColors.AccentCyan,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (scrollState.canScrollForward || scrollState.canScrollBackward) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "▲ / ▼ прокрутка",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AniColors.TextMuted,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AniColors.BgCard)
                        .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(14.dp))
                        .verticalScroll(scrollState)
                        .padding(16.dp),
                ) {
                    Text(
                        text = description.trim(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color(0xFFE2E8F0),
                        lineHeight = 24.sp,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TvActionButton(
                        text = "Закрыть",
                        primary = true,
                        modifier = Modifier
                            .focusRequester(closeFocusRequester)
                            .testTag("details_description_dialog_close"),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailsControlPill(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    badgeHighlight: Boolean = false,
    showDropdownArrow: Boolean = true,
    selected: Boolean = false,
    onFocused: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(130),
        label = "detailsPillScale",
    )

    val latestOnFocused by rememberUpdatedState(onFocused)
    val wasFocusedRef = remember { BooleanArray(1) }

    val pillShape = RoundedCornerShape(999.dp)
    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }

    Box(
        modifier = modifier
            .height(40.dp)
            .then(
                if (onFocused != null) {
                    Modifier.onFocusChanged { state ->
                        val isNowFocused = state.isFocused
                        if (isNowFocused && !wasFocusedRef[0]) {
                            latestOnFocused?.invoke()
                        }
                        wasFocusedRef[0] = isNowFocused
                    }
                } else {
                    Modifier
                },
            )
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(pillShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, pillShape)
                } else {
                    Modifier.background(idleBg, pillShape)
                },
            )
            .border(1.5.dp, borderColor, pillShape)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) Color.White else Color(0xFFCBD5E1),
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                color = if (focused) Color.White else AniColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (!badge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                focused -> Color(0x3D090B12)
                                badgeHighlight -> AniColors.AccentEmerald.copy(alpha = 0.16f)
                                else -> Color(0x22FFFFFF)
                            },
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = badge,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            focused -> Color.White
                            badgeHighlight -> AniColors.AccentEmerald
                            else -> AniColors.TextSecondary
                        },
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            if (showDropdownArrow) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = null,
                    tint = if (focused) Color.White else AniColors.TextSecondary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

@Composable
private fun JumpKeypadKey(
    label: String,
    isAction: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.05f else 1f,
        animationSpec = tween(110),
        label = "jumpKeyScale",
    )
    val keyShape = RoundedCornerShape(12.dp)
    val idleBg = if (isAction) AniColors.GlassSurfaceMuted else AniColors.GlassSurface
    val borderColor = if (focused) Color.White.copy(alpha = 0.30f) else AniColors.GlassBorder

    Box(
        modifier = modifier
            .height(42.dp)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(keyShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, keyShape)
                } else {
                    Modifier.background(idleBg, keyShape)
                },
            )
            .border(1.dp, borderColor, keyShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = if (isAction) 15.sp else 17.sp,
            fontWeight = FontWeight.Bold,
            color = if (focused) Color.White else if (isAction) AniColors.TextSecondary else Color.White,
            maxLines = 1,
        )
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
    val scaleState = animateFloatAsState(if (focused) 1.045f else 1f, tween(120), label = "epCardScale")

    LaunchedEffect(focused) {
        if (focused) {
            onFocused?.invoke()
        }
    }

    val isWatched = progress?.isWatched == true
    val isInProgress = progress != null && progress.positionMs > 5_000L && !isWatched
    val isCurrentActive = isLastWatched && !isWatched
    val badgeLabel = EpisodeMetadataEnricher.formatBadgeLabel(episodeTag)
    val badgeColor = if (episodeTag.isFiller) AniColors.AccentGold else AniColors.AccentCyan
    val cardShape = RoundedCornerShape(14.dp)

    val idleBg = when {
        isCurrentActive -> AniColors.GlassSurfaceSelected
        isWatched -> AniColors.GlassSurfaceMuted
        else -> AniColors.GlassSurface
    }
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.30f)
        isCurrentActive -> AniColors.GlassBorderSelected
        isWatched -> Color(0x12FFFFFF)
        else -> AniColors.GlassBorder
    }
    val primaryTextColor = when {
        focused -> Color.White
        isWatched -> Color.White.copy(alpha = 0.58f)
        else -> Color.White
    }
    val focusModifier = if (focusRequester != null) {
        Modifier.focusRequester(focusRequester)
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(focusModifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(cardShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, cardShape)
                } else {
                    Modifier.background(idleBg, cardShape)
                },
            )
            .border(1.5.dp, borderColor, cardShape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val isNumericLabel = episode.numberLabel.length <= 5 && episode.numberLabel.any { it.isDigit() }
            if (isNumericLabel) {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = episode.numberLabel,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 20.sp,
                        lineHeight = 22.sp,
                        letterSpacing = (-0.5).sp,
                        color = primaryTextColor,
                        maxLines = 1,
                    )
                    Text(
                        text = "серия",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = when {
                            focused -> Color.White.copy(alpha = 0.82f)
                            isWatched -> AniColors.TextMuted.copy(alpha = 0.72f)
                            else -> AniColors.TextSecondary
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(bottom = 2.dp),
                    )
                }
            } else {
                Text(
                    text = episode.numberLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = primaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }

            Spacer(Modifier.width(6.dp))
            when {
                isCurrentActive -> {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (focused) Color(0x38FFFFFF) else AniColors.AccentCoralSoft)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Текущая серия",
                            tint = if (focused) Color.White else AniColors.FocusCoralEnd,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = "Сейчас",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (focused) Color.White else AniColors.FocusCoralEnd,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                isWatched -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Просмотрено",
                        tint = if (focused) Color.White else AniColors.AccentEmerald,
                        modifier = Modifier.size(16.dp),
                    )
                }
                focused -> {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        val subtitle = when {
            !episode.title.isNullOrBlank() && isInProgress ->
                "${formatTimeMs(progress!!.positionMs)} · ${episode.title}"
            !episode.title.isNullOrBlank() -> episode.title
            isInProgress -> "Пауза · ${formatTimeMs(progress!!.positionMs)}"
            episode.durationSec != null && episode.durationSec > 0 -> "${(episode.durationSec / 60).coerceAtLeast(1)} мин"
            isWatched -> "Просмотрено"
            else -> ""
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 17.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                color = when {
                    focused -> Color.White.copy(alpha = 0.88f)
                    isWatched -> AniColors.TextMuted.copy(alpha = 0.78f)
                    else -> AniColors.TextSecondary
                },
                minLines = 1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (badgeLabel != null) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            if (focused) Color(0x30FFFFFF)
                            else badgeColor.copy(alpha = 0.16f),
                        )
                        .border(
                            width = 1.dp,
                            color = if (focused) Color(0x66FFFFFF) else badgeColor.copy(alpha = 0.50f),
                            shape = RoundedCornerShape(6.dp),
                        )
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = badgeLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (focused) Color.White else badgeColor,
                        maxLines = 1,
                    )
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        val progressFraction = when {
            isWatched -> 1f
            progress != null && progress.progressFraction > 0.02f -> progress.progressFraction.coerceIn(0.04f, 1f)
            else -> 0f
        }
        val hasProgressBar = progressFraction > 0f
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(
                    when {
                        !hasProgressBar -> Color.Transparent
                        focused -> Color(0x40FFFFFF)
                        else -> Color(0x22FFFFFF)
                    },
                ),
        ) {
            if (hasProgressBar) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progressFraction)
                        .height(3.dp)
                        .background(
                            when {
                                focused -> Color.White.copy(alpha = if (isWatched) 0.85f else 1f)
                                isWatched -> AniColors.AccentEmerald.copy(alpha = 0.55f)
                                else -> AniColors.AccentCoral
                            },
                        ),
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
    val scaleState = animateFloatAsState(if (focused) 1.045f else 1f, tween(120), label = "relatedScale")

    Column(
        modifier = modifier
            .width(156.dp)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.70f)
                .clip(RoundedCornerShape(14.dp))
                .background(AniColors.BgCard)
                .border(
                    width = 2.dp,
                    color = if (focused) AniColors.FocusCoralStart else AniColors.BorderSubtle,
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

@Composable
private fun DetailsMoreActionsDialog(
    title: String,
    qualityLabel: String,
    hasLongDescription: Boolean,
    hasTrailer: Boolean,
    canToggleContinueWatching: Boolean,
    isExcludedFromContinue: Boolean,
    hasTitleProgress: Boolean,
    onSelectQuality: () -> Unit,
    onOpenDescription: () -> Unit,
    onOpenTrailer: () -> Unit,
    onToggleContinueWatching: () -> Unit,
    onResetProgress: () -> Unit,
    onDismiss: () -> Unit,
) {
    val firstFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { firstFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x9904060C))
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(min = 380.dp, max = 460.dp)
                    .heightIn(max = 460.dp)
                    .testTag("details_more_actions_dialog")
                    .clip(RoundedCornerShape(18.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(18.dp))
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Ещё действия",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = AniColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))

                TvActionButton(
                    text = qualityLabel,
                    icon = Icons.Rounded.HighQuality,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(firstFocusRequester)
                        .testTag("details_quality_button"),
                    onClick = onSelectQuality,
                )

                if (hasLongDescription) {
                    TvActionButton(
                        text = "Полное описание",
                        icon = Icons.Rounded.Description,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("details_description_button"),
                        onClick = onOpenDescription,
                    )
                }

                if (hasTrailer) {
                    TvActionButton(
                        text = "Смотреть трейлер",
                        icon = Icons.Rounded.OndemandVideo,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("details_trailer_button"),
                        onClick = onOpenTrailer,
                    )
                }

                if (canToggleContinueWatching) {
                    TvActionButton(
                        text = if (isExcludedFromContinue) {
                            "Вернуть в «Продолжить просмотр»"
                        } else {
                            "Убрать из «Продолжить просмотр»"
                        },
                        icon = if (isExcludedFromContinue) Icons.Rounded.Restore else Icons.Rounded.VisibilityOff,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag(
                                if (isExcludedFromContinue) {
                                    "details_restore_continue_button"
                                } else {
                                    "details_dismiss_continue_button"
                                },
                            ),
                        onClick = onToggleContinueWatching,
                    )
                }

                if (hasTitleProgress) {
                    TvActionButton(
                        text = "Сбросить прогресс тайтла",
                        icon = Icons.Rounded.DeleteSweep,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("details_reset_progress_button"),
                        onClick = onResetProgress,
                    )
                }

                Spacer(Modifier.height(2.dp))
                TvActionButton(
                    text = "Закрыть",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onDismiss,
                )
            }
        }
    }
}
