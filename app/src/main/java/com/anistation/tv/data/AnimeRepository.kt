package com.anistation.tv.data

import androidx.room.withTransaction
import com.anistation.tv.data.local.AnimeDubbingPreferenceEntity
import com.anistation.tv.data.local.AnimeOpeningSeenEntity
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.local.PendingYummySyncEntity
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.local.YummySyncSnapshotEntity
import com.anistation.tv.data.recommendation.CfIndexHeader
import com.anistation.tv.data.recommendation.CfLocalMeta
import com.anistation.tv.data.recommendation.CfModelStore
import com.anistation.tv.data.recommendation.CfSyncResult
import com.anistation.tv.data.recommendation.RecommendationEngine
import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.AniSkipService
import com.anistation.tv.data.remote.AniboomStreamExtractor
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.data.remote.JikanAnimeMetadata
import com.anistation.tv.data.remote.JikanMetadataService
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.data.remote.YummyAuthExpiredException
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSkipTimingLogic
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.RelatedAnimeItem
import com.anistation.tv.domain.model.RemoteSkipTimingBundle
import com.anistation.tv.domain.model.ResolvedSkipTimings
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.UnifiedCatalogLogic
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.domain.provider.AccountSyncProvider
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.domain.provider.StreamSourceRegistry
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.domain.recommendation.RecommendationItem
import com.anistation.tv.ui.screens.ScreensaverLogic
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

data class EpisodeCheckResult(
    val checkedCount: Int,
    val updatedTitlesCount: Int,
    val failedCount: Int,
)

data class UnifiedCatalogPage(
    val items: List<AnimeItem>,
    val sourceProviderId: String,
    val usedFallback: Boolean = false,
)

data class UnifiedSearchResult(
    val unifiedItems: List<AnimeItem>,
    val resultsByProvider: Map<AnimeProvider, List<AnimeItem>>,
)

data class AggregatedDetailsEnrichment(
    val extraGroups: List<EpisodeGroup> = emptyList(),
    val connectedProviderIds: List<String> = emptyList(),
    val enrichedItem: AnimeItem? = null,
    val trailerUrl: String? = null,
    val relatedAnime: List<RelatedAnimeItem> = emptyList(),
    val recommendations: List<AnimeItem> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class AnimeRepository(
    val registry: ProviderRegistry,
    private val db: AppDatabase,
    val settingsStore: SettingsStore,
    private val onWatchNextUpdate: ((AnimeItem, EpisodeSource, Long, Long, Boolean) -> Unit)? = null,
    private val onWatchNextRemove: ((compositeKey: String) -> Unit)? = null,
    private val checkLatestRelease: suspend (String) -> Result<ReleaseUpdateInfo> = { currentVersion ->
        GitHubUpdateChecker.checkLatestRelease(currentVersion)
    },
    val jikanMetadataService: JikanMetadataService = JikanMetadataService(cacheDao = db.jikanCacheDao()),
    cfModelStorageDir: File? = null,
    val streamSourceRegistry: StreamSourceRegistry = StreamSourceRegistry(emptyList()),
    homeCacheDir: File? = null,
    val aniSkipService: AniSkipService = AniSkipService(),
    val aniboomExtractor: AniboomStreamExtractor = AniboomStreamExtractor(),
) {
    val backupManager: BackupManager = BackupManager(db = db, settingsStore = settingsStore)
    val identityStore: AnimeIdentityStore = AnimeIdentityStore(db = db)
    val cfModelStore: CfModelStore = CfModelStore(storageDir = cfModelStorageDir)
    private val homeDiskCache = HomeSectionsDiskCache(cacheDir = homeCacheDir)
    val recommendationEngine: RecommendationEngine = RecommendationEngine(
        registry = registry,
        db = db,
        identityStore = identityStore,
        cfModelStore = cfModelStore,
    )
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Unconfined scope for shareIn so STOP_AND_RESET_REPLAY_CACHE executes synchronously
    // on the instant the last collector detaches (Room/DataStore still run I/O on their own executors).
    private val shareScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val yummySyncMutex = Mutex()
    private val yummyPushMutex = Mutex()
    private val _isYummySyncingFlow = MutableStateFlow(false)
    val isYummySyncingFlow: StateFlow<Boolean> = _isYummySyncingFlow.asStateFlow()

    @Volatile
    private var startupYummySyncDoneThisSession: Boolean = false

    @Volatile
    private var lastYummyAutoSyncAttemptMs: Long = 0L

    // In-memory TTL + in-flight coalescing caches so browsing, filter switches,
    // search backspaces, and focus-prefetched anime details feel instantaneous on TV.
    private val homeUnifiedCache = ApiResponseCache<String, List<CatalogSection>>(
        maxEntries = 4,
        defaultTtlMs = 10L * 60L * 1000L,
    )
    private val catalogUnifiedCache = ApiResponseCache<String, UnifiedCatalogPage>(
        maxEntries = 24,
        defaultTtlMs = 5L * 60L * 1000L,
    )
    private val genresCache = ApiResponseCache<String, Pair<String, List<GenreOption>>>(
        maxEntries = 8,
        defaultTtlMs = 60L * 60L * 1000L,
    )
    private val searchUnifiedCache = ApiResponseCache<String, UnifiedSearchResult>(
        maxEntries = 32,
        defaultTtlMs = 5L * 60L * 1000L,
    )
    private val scheduleCache = ApiResponseCache<String, Map<Int, List<ScheduleEntry>>>(
        maxEntries = 4,
        defaultTtlMs = 15L * 60L * 1000L,
    )
    private val rawDetailsCache = ApiResponseCache<String, AnimeDetails>(
        maxEntries = 40,
        defaultTtlMs = 10L * 60L * 1000L,
    )
    private val aggregatedStreamsCache = ApiResponseCache<String, AggregatedDetailsEnrichment>(
        maxEntries = 30,
        defaultTtlMs = 10L * 60L * 1000L,
    )
    private val screensaverScreenshotsCache = ApiResponseCache<Int, List<String>>(
        maxEntries = 120,
        defaultTtlMs = 30L * 60L * 1000L,
    )

    @Volatile
    private var pendingPrefetchJob: Job? = null

    fun prefetchAnimeDetails(providerId: String, animeId: String) {
        if (providerId.isBlank() || animeId.isBlank()) return
        val cacheKey = "$providerId:$animeId"
        if (rawDetailsCache.isCachedOrInFlight(cacheKey)) return
        val provider = registry.get(providerId) ?: return
        pendingPrefetchJob?.cancel()
        pendingPrefetchJob = syncScope.launch {
            runCatching {
                rawDetailsCache.getOrFetch(cacheKey) {
                    provider.getAnimeDetails(animeId)
                }
            }
        }
    }

    fun clearNetworkCaches() {
        homeUnifiedCache.clear()
        homeDiskCache.clear()
        catalogUnifiedCache.clear()
        genresCache.clear()
        searchUnifiedCache.clear()
        scheduleCache.clear()
        rawDetailsCache.clear()
        aggregatedStreamsCache.clear()
        screensaverScreenshotsCache.clear()
    }

    /**
     * Batch-fetches and caches 16:9 anime screenshots from Shikimori GraphQL for the given
     * screensaver candidate items, keyed by each item's `compositeKey`.
     */
    suspend fun fetchScreensaverScreenshots(
        items: List<AnimeItem>,
        canonicalByProviderKey: Map<String, String> = emptyMap(),
    ): Map<String, List<String>> {
        if (items.isEmpty()) return emptyMap()
        val keyToShikiId = linkedMapOf<String, Int>()
        for (item in items) {
            val shikiId = ScreensaverLogic.resolveShikimoriId(item, canonicalByProviderKey)
            if (shikiId != null && shikiId > 0) {
                keyToShikiId[item.compositeKey] = shikiId
            }
        }
        if (keyToShikiId.isEmpty()) return emptyMap()

        val cachedByShikiId = mutableMapOf<Int, List<String>>()
        val missingIds = mutableListOf<Int>()
        for (shikiId in keyToShikiId.values.distinct()) {
            val cached = screensaverScreenshotsCache.getIfFresh(shikiId)
            if (cached != null) {
                cachedByShikiId[shikiId] = cached
            } else {
                missingIds.add(shikiId)
            }
        }

        if (missingIds.isNotEmpty()) {
            val shikiProvider = registry.get(ShikimoriProvider.ID) as? ShikimoriProvider
            if (shikiProvider != null) {
                val fetched = runCatching {
                    withTimeoutOrNull(6_000L) {
                        shikiProvider.fetchScreenshotsBatchGraphQl(missingIds.take(30))
                    }
                }.getOrNull().orEmpty()
                for (id in missingIds.take(30)) {
                    val shots = fetched[id].orEmpty()
                    screensaverScreenshotsCache.put(id, shots)
                    cachedByShikiId[id] = shots
                }
            }
        }

        val result = linkedMapOf<String, List<String>>()
        for ((compositeKey, shikiId) in keyToShikiId) {
            val shots = cachedByShikiId[shikiId].orEmpty()
            if (shots.isNotEmpty()) {
                result[compositeKey] = shots
            }
        }
        return result
    }

    @Volatile
    private var pendingRecommendationRefreshJob: Job? = null

    @Volatile
    private var lastEpisodeCheckMs: Long = 0L

    @Volatile
    private var lastEpisodeCheckProfileId: String? = null

    @Volatile
    private var startupUpdateCheckedThisSession: Boolean = false

    @Volatile
    private var lastSilentUpdateAttemptMs: Long = 0L

    private val updateCheckMutex = Mutex()

    // Share active Room/DataStore flows across simultaneous screen collectors (eliminates 4-6x
    // duplicate SQLite queries on Home/Details while immediately resetting upstream Room
    // subscriptions and replay cache when all collectors detach so fresh reads never see stale data).
    private val uiSharingStarted = SharingStarted.WhileSubscribed(
        stopTimeoutMillis = 0L,
        replayExpirationMillis = 0L,
    )

    val settingsFlow: Flow<AppSettings> = settingsStore.settingsFlow
        .distinctUntilChanged()
        .shareIn(shareScope, uiSharingStarted, replay = 1)

    val canonicalByProviderKeyFlow: Flow<Map<String, String>> = identityStore.canonicalByProviderKeyFlow
        .shareIn(shareScope, uiSharingStarted, replay = 1)

    private val activeProfileIdFlow: Flow<String> = settingsFlow
        .map { it.activeProfileId }
        .distinctUntilChanged()

    private fun scopedKey(profileId: String, providerId: String, animeId: String): String =
        if (profileId == AppSettings.DEFAULT_PROFILE_ID) "$providerId:$animeId" else "$profileId::$providerId:$animeId"

    private suspend fun resolveRelatedScopedKeys(
        profileId: String,
        providerId: String,
        animeId: String,
    ): List<String> = identityStore.resolveRelatedProviderRefs(providerId, animeId)
        .map { (p, id) -> scopedKey(profileId, p, id) }
        .distinct()

    val continueWatchingFlow: Flow<List<AnimeWatchStateEntity>> = activeProfileIdFlow.flatMapLatest { profileId ->
        combine(
            db.watchHistoryDao().observeContinueWatching(limit = 60, profileId = profileId),
            db.libraryDao().observeAll(profileId = profileId),
            canonicalByProviderKeyFlow,
        ) { rawWatchStates, rawLibrary, canonicalMap ->
            val droppedCanonicals = rawLibrary.asSequence()
                .filter { it.listType == WatchListType.DROPPED.name }
                .map {
                    AnimeIdentityLogic.lookupCanonicalId(
                        providerId = it.providerId,
                        animeId = it.animeId,
                        canonicalByProviderKey = canonicalMap,
                        fallbackKey = it.compositeKey,
                    )
                }
                .toSet()

            val nonDropped = if (droppedCanonicals.isEmpty()) {
                rawWatchStates
            } else {
                rawWatchStates.filter { ws ->
                    val cid = AnimeIdentityLogic.lookupCanonicalId(
                        providerId = ws.providerId,
                        animeId = ws.animeId,
                        canonicalByProviderKey = canonicalMap,
                        fallbackKey = ws.compositeKey,
                    )
                    cid !in droppedCanonicals
                }
            }
            AnimeIdentityLogic.deduplicateWatchStates(
                states = nonDropped,
                canonicalByProviderKey = canonicalMap,
                limit = 30,
            )
        }
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    val watchHistoryFlow: Flow<List<AnimeWatchStateEntity>> = activeProfileIdFlow.flatMapLatest { profileId ->
        combine(
            db.watchHistoryDao().observeWatchHistory(limit = 120, profileId = profileId),
            canonicalByProviderKeyFlow,
        ) { rawHistory, canonicalMap ->
            AnimeIdentityLogic.deduplicateWatchStates(
                states = rawHistory,
                canonicalByProviderKey = canonicalMap,
                limit = 60,
            )
        }
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    val allWatchStatesFlow: Flow<List<AnimeWatchStateEntity>> = activeProfileIdFlow.flatMapLatest { profileId ->
        combine(
            db.watchHistoryDao().observeAllWatchStates(profileId = profileId),
            canonicalByProviderKeyFlow,
        ) { rawStates, canonicalMap ->
            AnimeIdentityLogic.deduplicateWatchStates(
                states = rawStates,
                canonicalByProviderKey = canonicalMap,
            )
        }
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    val allLibraryFlow: Flow<List<LibraryAnimeEntity>> = activeProfileIdFlow.flatMapLatest { profileId ->
        combine(
            db.libraryDao().observeAll(profileId = profileId),
            canonicalByProviderKeyFlow,
        ) { rawLibrary, canonicalMap ->
            AnimeIdentityLogic.deduplicateLibraryEntries(
                entries = rawLibrary,
                canonicalByProviderKey = canonicalMap,
            )
        }
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    val favoritesFlow: Flow<List<LibraryAnimeEntity>> = allLibraryFlow.map { entries ->
        entries.filter { it.isFavorite }
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    val recommendationsFlow: Flow<List<RecommendationItem>> = activeProfileIdFlow.flatMapLatest { profileId ->
        db.recommendationDao().observeCacheForProfile(profileId).map { rows ->
            rows.map(RecommendationItem::fromCacheEntity)
        }
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    val pendingYummySyncCountFlow: Flow<Int> = activeProfileIdFlow.flatMapLatest { profileId ->
        db.yummySyncDao().observePendingCountForProfile(profileId)
    }.distinctUntilChanged().shareIn(shareScope, uiSharingStarted, replay = 1)

    suspend fun refreshRecommendations(force: Boolean = false): List<RecommendationItem> {
        val settings = settingsStore.current()
        // Opportunistic silent CF-index check (24h cooldown, non-blocking) so fresh models arrive without APK updates
        syncScope.launch {
            runCatching {
                val sync = cfModelStore.checkAndSyncIfNeeded(force = false).getOrNull()
                if (sync is CfSyncResult.Updated) {
                    recommendationEngine.refreshForProfile(
                        profileId = settings.activeProfileId,
                        enabledProviders = settings.enabledProviders,
                        force = true,
                    )
                }
            }
        }
        return recommendationEngine.refreshForProfile(
            profileId = settings.activeProfileId,
            enabledProviders = settings.enabledProviders,
            force = force,
        )
    }

    suspend fun getCfModelMeta(): CfLocalMeta? = cfModelStore.getLocalMeta()

    suspend fun syncCfModelIfNeeded(
        force: Boolean = false,
        manifestUrl: String = CfModelStore.DEFAULT_MANIFEST_URL,
    ): Result<CfSyncResult> {
        val result = cfModelStore.checkAndSyncIfNeeded(force = force, manifestUrl = manifestUrl)
        if (result.getOrNull() is CfSyncResult.Updated) {
            syncScope.launch {
                runCatching {
                    val settings = settingsStore.current()
                    recommendationEngine.refreshForProfile(
                        profileId = settings.activeProfileId,
                        enabledProviders = settings.enabledProviders,
                        force = true,
                    )
                }
            }
        }
        return result
    }

    suspend fun dismissRecommendation(item: RecommendationItem) {
        val settings = settingsStore.current()
        recommendationEngine.dismiss(
            profileId = settings.activeProfileId,
            item = item,
        )
        scheduleRecommendationsRefresh(force = true)
    }

    private fun scheduleRecommendationsRefresh(force: Boolean = true, debounceMs: Long = 600L) {
        pendingRecommendationRefreshJob?.cancel()
        pendingRecommendationRefreshJob = syncScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            runCatching {
                val settings = settingsStore.current()
                recommendationEngine.refreshForProfile(
                    profileId = settings.activeProfileId,
                    enabledProviders = settings.enabledProviders,
                    force = force,
                )
            }
        }
    }

    private suspend fun evictFromRecommendationCache(profileId: String, providerId: String, animeId: String) {
        val link = runCatching { db.animeIdentityDao().getLink(providerId, animeId) }.getOrNull()
        val cid = link?.canonicalId
            ?: AnimeIdentityLogic.canonicalId(providerId = providerId, animeId = animeId)
        runCatching { recommendationEngine.evictFromCache(profileId = profileId, canonicalId = cid) }
    }

    suspend fun updateCfModelFromRelease(url: String = CfModelStore.DEFAULT_MODEL_URL): Result<CfIndexHeader> {
        val result = cfModelStore.downloadAndInstall(url)
        if (result.isSuccess) {
            syncScope.launch {
                runCatching { refreshRecommendations(force = true) }
            }
        }
        return result
    }

    fun observeLibraryByList(listType: WatchListType): Flow<List<LibraryAnimeEntity>> =
        if (listType == WatchListType.FAVORITE) favoritesFlow
        else allLibraryFlow.map { entries ->
            entries.filter { it.listType == listType.name }
        }

    fun observeAnimeWatchState(providerId: String, animeId: String): Flow<AnimeWatchStateEntity?> =
        combine(
            activeProfileIdFlow,
            identityStore.observeRelatedProviderRefs(providerId, animeId),
        ) { profileId, refs ->
            refs.map { (p, id) -> scopedKey(profileId, p, id) }.distinct()
        }.distinctUntilChanged().flatMapLatest { keys ->
            db.watchHistoryDao().observeAnimeWatchStatesByKeys(keys)
                .map { AnimeIdentityLogic.mergeWatchStatesForTitle(it) }
        }

    fun observeEpisodeProgress(providerId: String, animeId: String): Flow<List<EpisodeProgressEntity>> =
        combine(
            activeProfileIdFlow,
            identityStore.observeRelatedProviderRefs(providerId, animeId),
        ) { profileId, refs ->
            refs.map { (p, id) -> scopedKey(profileId, p, id) }.distinct()
        }.distinctUntilChanged().flatMapLatest { keys ->
            db.watchHistoryDao().observeEpisodeProgressByKeys(keys)
                .map { AnimeIdentityLogic.mergeEpisodeProgress(it) }
        }

    fun observeLibraryEntry(providerId: String, animeId: String): Flow<LibraryAnimeEntity?> =
        combine(
            activeProfileIdFlow,
            identityStore.observeRelatedProviderRefs(providerId, animeId),
        ) { profileId, refs ->
            refs.map { (p, id) -> scopedKey(profileId, p, id) }.distinct()
        }.distinctUntilChanged().flatMapLatest { keys ->
            db.libraryDao().observeEntriesByKeys(keys)
                .map { AnimeIdentityLogic.mergeLibraryEntriesForTitle(it) }
        }

    fun observeDubbingPreference(providerId: String, animeId: String): Flow<AnimeDubbingPreferenceEntity?> =
        activeProfileIdFlow.flatMapLatest { profileId ->
            db.watchHistoryDao().observeDubbingPreference(scopedKey(profileId, providerId, animeId))
        }

    /**
     * Observes the active profile's personal dubbing affinity scores (`bucketKey -> score`)
     * derived from explicit dubbing selections, per-anime saved dubbing preferences, and watch history.
     */
    fun observeDubbingAffinityScores(): Flow<Map<String, Int>> =
        settingsStore.settingsFlow
            .map { it.activeProfileId to it.dubbingChoiceCountsForActiveProfile }
            .distinctUntilChanged()
            .flatMapLatest { (profileId, explicitCounts) ->
                combine(
                    db.watchHistoryDao().observeDubbingPreferencesForProfile(profileId),
                    db.watchHistoryDao().observeAllWatchStates(profileId),
                ) { prefs, states ->
                    DubbingPickerLogic.computeAffinityScores(
                        explicitChoiceCounts = explicitCounts,
                        savedPreferenceTranslations = prefs.map { "${it.providerId}:${it.animeId}" to it.translationName },
                        watchHistoryTranslations = states.map { "${it.providerId}:${it.animeId}" to it.lastTranslationName },
                    )
                }
            }
            .distinctUntilChanged()

    suspend fun getDubbingPreference(providerId: String, animeId: String): AnimeDubbingPreferenceEntity? {
        val profileId = settingsStore.current().activeProfileId
        return db.watchHistoryDao().getDubbingPreference(scopedKey(profileId, providerId, animeId))
    }

    suspend fun saveDubbingPreference(
        providerId: String,
        animeId: String,
        groupId: String,
        translationName: String,
        playerName: String,
        recordChoiceStat: Boolean = true,
    ) {
        val trimmedTrans = translationName.trim()
        val trimmedPlayer = playerName.trim()
        if (trimmedTrans.isBlank() && groupId.isBlank()) return
        val profileId = settingsStore.current().activeProfileId
        val key = scopedKey(profileId, providerId, animeId)
        db.watchHistoryDao().upsertDubbingPreference(
            AnimeDubbingPreferenceEntity(
                compositeKey = key,
                providerId = providerId,
                animeId = animeId,
                groupId = groupId.ifBlank { "$trimmedTrans::$trimmedPlayer" },
                translationName = trimmedTrans,
                playerName = trimmedPlayer,
                updatedAtMs = System.currentTimeMillis(),
                profileId = profileId,
            ),
        )
        if (recordChoiceStat && trimmedTrans.isNotBlank()) {
            val bucketKey = DubbingPickerLogic.bucketKeyFor(trimmedTrans)
            runCatching { settingsStore.recordDubbingChoice(profileId, bucketKey) }
        }
    }

    fun saveDubbingPreferenceAsync(
        providerId: String,
        animeId: String,
        group: EpisodeGroup,
        recordChoiceStat: Boolean = true,
    ) {
        syncScope.launch {
            saveDubbingPreference(
                providerId = providerId,
                animeId = animeId,
                groupId = group.id,
                translationName = group.translationName,
                playerName = group.playerName,
                recordChoiceStat = recordChoiceStat,
            )
        }
    }

    suspend fun getEpisodeProgress(providerId: String, animeId: String, episodeNumber: String): EpisodeProgressEntity? {
        val profileId = settingsStore.current().activeProfileId
        val relatedKeys = resolveRelatedScopedKeys(profileId, providerId, animeId)
        val merged = AnimeIdentityLogic.mergeEpisodeProgress(
            db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys),
        )
        val trimmed = episodeNumber.trim()
        val parsedSort = trimmed.toDoubleOrNull()
        return merged.firstOrNull { it.episodeNumber.trim().equals(trimmed, ignoreCase = true) }
            ?: parsedSort?.let { s -> merged.firstOrNull { it.episodeSort == s } }
    }

    suspend fun deleteLocalProfile(profileId: String) {
        if (profileId == AppSettings.DEFAULT_PROFILE_ID) return
        db.watchHistoryDao().deleteWatchStatesForProfile(profileId)
        db.watchHistoryDao().deleteEpisodeProgressForProfile(profileId)
        db.watchHistoryDao().deleteDubbingPreferencesForProfile(profileId)
        db.watchHistoryDao().deleteOpeningSeenForProfile(profileId)
        db.libraryDao().deleteLibraryForProfile(profileId)
        db.recommendationDao().deleteCacheForProfile(profileId)
        db.recommendationDao().deleteFeedbackForProfile(profileId)
        db.yummySyncDao().deletePendingForProfile(profileId)
        db.yummySyncDao().deleteSnapshotsForProfile(profileId)
        settingsStore.deleteProfile(profileId)
    }

    private suspend fun resolveOpeningCanonicalCandidates(anime: AnimeItem): Pair<String, List<String>> {
        val canonicalId = runCatching { identityStore.registerItem(anime) }.getOrElse {
            AnimeIdentityLogic.canonicalId(
                providerId = anime.providerId,
                animeId = anime.id,
                shikimoriId = anime.shikimoriId,
                anilibriaAlias = anime.anilibriaAlias,
            )
        }
        val relatedRefs = runCatching {
            identityStore.resolveRelatedProviderRefs(anime.providerId, anime.id)
        }.getOrDefault(listOf(anime.providerId to anime.id))
        val candidates = buildList {
            add(canonicalId)
            add(
                AnimeIdentityLogic.canonicalId(
                    providerId = anime.providerId,
                    animeId = anime.id,
                    shikimoriId = anime.shikimoriId,
                    anilibriaAlias = anime.anilibriaAlias,
                ),
            )
            relatedRefs.forEach { (p, id) -> add("raw:$p:$id") }
        }.distinct()
        return canonicalId to candidates
    }

    /**
     * Returns the normalized episode key where this anime's opening was first shown for the active
     * profile (across unified providers), or `null` if the opening has not been shown yet.
     */
    suspend fun getFirstSeenOpeningEpisodeKey(anime: AnimeItem): String? {
        val profileId = settingsStore.current().activeProfileId
        val (_, candidates) = resolveOpeningCanonicalCandidates(anime)
        return db.watchHistoryDao()
            .getOpeningSeenByCanonicalIds(profileId = profileId, canonicalIds = candidates)
            .firstOrNull()
            ?.firstEpisodeKey
    }

    /**
     * Records the first episode where this anime's opening was shown for the active profile.
     * No-op if a first-seen record already exists for this anime in the active profile.
     */
    suspend fun markOpeningSeenIfAbsent(anime: AnimeItem, episodeKey: String) {
        val cleanKey = episodeKey.trim()
        if (cleanKey.isEmpty()) return
        val profileId = settingsStore.current().activeProfileId
        val (canonicalId, candidates) = resolveOpeningCanonicalCandidates(anime)
        val existing = db.watchHistoryDao()
            .getOpeningSeenByCanonicalIds(profileId = profileId, canonicalIds = candidates)
            .firstOrNull()
        if (existing == null) {
            db.watchHistoryDao().insertOpeningSeenIfAbsent(
                AnimeOpeningSeenEntity(
                    profileId = profileId,
                    canonicalId = canonicalId,
                    firstEpisodeKey = cleanKey,
                    updatedAtMs = System.currentTimeMillis(),
                ),
            )
        }
    }

    fun markOpeningSeenIfAbsentAsync(anime: AnimeItem, episodeKey: String) {
        syncScope.launch {
            runCatching { markOpeningSeenIfAbsent(anime, episodeKey) }
        }
    }

    private fun registerCatalogItemsAsync(items: List<AnimeItem>) {
        if (items.isEmpty()) return
        syncScope.launch {
            runCatching { identityStore.registerInformativeItems(items) }
        }
    }

    suspend fun loadHomeSections(providerFilterId: String? = null): List<CatalogSection> {
        if (providerFilterId != null) {
            val provider = registry.get(providerFilterId) ?: return emptyList()
            val sections = provider.getHomeSections()
            registerCatalogItemsAsync(sections.flatMap { it.items })
            return sections
        }

        val enabled = settingsStore.current().enabledProviders
        val providers = registry.activeProviders(enabled)
        return coroutineScope {
            val results = providers.map { provider ->
                async {
                    provider to runCatching { provider.getHomeSections() }
                }
            }.awaitAll()

            val errors = mutableListOf<Pair<AnimeProvider, Throwable>>()
            val sections = mutableListOf<CatalogSection>()
            for ((provider, res) in results) {
                res.onSuccess { list ->
                    sections.addAll(list)
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    errors.add(provider to err)
                }
            }

            if (sections.isEmpty() && errors.isNotEmpty()) {
                val details = errors.joinToString("\n") { (provider, err) ->
                    val msg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
                    "${provider.displayName}: $msg"
                }
                throw IOException(
                    "Не удалось загрузить каталог ни из одного источника.\n$details",
                    errors.first().second,
                )
            }

            registerCatalogItemsAsync(sections.flatMap { it.items })
            sections
        }
    }

    /**
     * Loads home shelves across all enabled providers and merges them into seamless,
     * deduplicated unified shelves prioritized by YummyAnime -> AniLibria -> Shikimori (ADR-0011).
     */
    suspend fun loadUnifiedHomeSections(forceRefresh: Boolean = false): List<CatalogSection> =
        loadUnifiedHomeSectionsProgressive(forceRefresh = forceRefresh, onPartialSections = null)

    /**
     * Loads unified home shelves with stale-while-revalidate disk snapshot caching and progressive
     * partial updates as fast providers arrive, preventing slow/blocked secondary sources from
     * stalling cold start.
     */
    suspend fun loadUnifiedHomeSectionsProgressive(
        forceRefresh: Boolean = false,
        onPartialSections: (suspend (sections: List<CatalogSection>, isFromCache: Boolean) -> Unit)? = null,
    ): List<CatalogSection> {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = enabled.sorted().joinToString(",")
        if (!forceRefresh) {
            homeUnifiedCache.getIfFresh(cacheKey)?.let { cached ->
                return cached
            }
            homeDiskCache.read(cacheKey)?.let { diskSections ->
                onPartialSections?.invoke(diskSections, true)
            }
        }

        return homeUnifiedCache.getOrFetch(cacheKey, forceRefresh = forceRefresh) {
            val providers = registry.activeProviders(enabled)
            val canonicalMap = runCatching { identityStore.getCanonicalByProviderKeyMap() }.getOrDefault(emptyMap())
            val usePerProviderTimeout = providers.size > 1
            val collectedByProvider = linkedMapOf<String, List<CatalogSection>>()
            val errors = mutableListOf<Pair<AnimeProvider, Throwable>>()
            val lock = Any()
            val providerOrder = providers.map { it.id }

            coroutineScope {
                providers.map { provider ->
                    async {
                        val res = runCatching {
                            if (usePerProviderTimeout) {
                                withTimeoutOrNull(HOME_PROVIDER_TIMEOUT_MS) {
                                    provider.getHomeSections()
                                } ?: throw IOException("Таймаут загрузки ${provider.displayName}")
                            } else {
                                provider.getHomeSections()
                            }
                        }
                        res.onSuccess { list ->
                            val partialUnified = synchronized(lock) {
                                collectedByProvider[provider.id] = list
                                if (onPartialSections != null && collectedByProvider.size < providers.size) {
                                    val orderedRaw = providerOrder.flatMap { id -> collectedByProvider[id].orEmpty() }
                                    if (orderedRaw.isNotEmpty()) {
                                        UnifiedCatalogLogic.buildUnifiedHomeSections(
                                            rawSections = orderedRaw,
                                            canonicalByProviderKey = canonicalMap,
                                        )
                                    } else {
                                        null
                                    }
                                } else {
                                    null
                                }
                            }
                            if (!partialUnified.isNullOrEmpty()) {
                                onPartialSections?.invoke(partialUnified, false)
                            }
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            synchronized(lock) {
                                errors.add(provider to err)
                            }
                        }
                    }
                }.awaitAll()
            }

            val finalRaw = providerOrder.flatMap { id -> collectedByProvider[id].orEmpty() }
            if (finalRaw.isEmpty() && errors.isNotEmpty()) {
                val details = errors.joinToString("\n") { (provider, err) ->
                    val msg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
                    "${provider.displayName}: $msg"
                }
                throw IOException(
                    "Не удалось загрузить каталог ни из одного источника.\n$details",
                    errors.first().second,
                )
            }

            registerCatalogItemsAsync(finalRaw.flatMap { it.items })
            val unified = UnifiedCatalogLogic.buildUnifiedHomeSections(
                rawSections = finalRaw,
                canonicalByProviderKey = canonicalMap,
            )
            if (unified.isNotEmpty()) {
                syncScope.launch {
                    homeDiskCache.write(cacheKey = cacheKey, sections = unified)
                }
            }
            unified
        }
    }

    suspend fun loadCatalog(providerId: String, page: Int, filter: CatalogFilter): List<AnimeItem> {
        val provider = registry.get(providerId) ?: return emptyList()
        val items = provider.getCatalog(page, filter)
        registerCatalogItemsAsync(items)
        return items
    }

    /**
     * Loads a page of the unified catalog using the stable priority order (YummyAnime -> Shikimori -> AniLibria),
     * transparently falling back to the next enabled provider if the primary catalog is temporarily unreachable.
     */
    suspend fun loadUnifiedCatalog(
        page: Int,
        filter: CatalogFilter,
        preferredProviderId: String? = null,
        forceRefresh: Boolean = false,
    ): UnifiedCatalogPage {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = "${enabled.sorted().joinToString(",")}|$page|${preferredProviderId.orEmpty()}|$filter"
        return catalogUnifiedCache.getOrFetch(cacheKey, forceRefresh = forceRefresh) {
            val ordered = UnifiedCatalogLogic.catalogBrowseOrder(registry.activeProviders(enabled))
            val candidates = if (preferredProviderId != null && page > 0) {
                // Keep pagination consistent with the provider that served page 0
                listOfNotNull(ordered.firstOrNull { it.id == preferredProviderId }) +
                    ordered.filterNot { it.id == preferredProviderId }
            } else {
                ordered
            }
            if (candidates.isEmpty()) {
                return@getOrFetch UnifiedCatalogPage(items = emptyList(), sourceProviderId = YummyAnimeProvider.ID)
            }

            val errors = mutableListOf<Pair<AnimeProvider, Throwable>>()
            for ((index, provider) in candidates.withIndex()) {
                val res = runCatching { provider.getCatalog(page, filter) }
                val err = res.exceptionOrNull()
                if (err is CancellationException) throw err
                if (res.isSuccess) {
                    val items = res.getOrThrow()
                    registerCatalogItemsAsync(items)
                    return@getOrFetch UnifiedCatalogPage(
                        items = items,
                        sourceProviderId = provider.id,
                        usedFallback = index > 0,
                    )
                } else if (err != null) {
                    errors.add(provider to err)
                }
            }

            val details = errors.joinToString("\n") { (provider, err) ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: err.javaClass.simpleName
                "${provider.displayName}: $msg"
            }
            throw IOException(
                "Не удалось загрузить каталог ни из одного источника.\n$details",
                errors.firstOrNull()?.second,
            )
        }
    }

    suspend fun getUnifiedGenres(preferredProviderId: String? = null): Pair<String, List<GenreOption>> {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = "${enabled.sorted().joinToString(",")}|${preferredProviderId.orEmpty()}"
        return genresCache.getOrFetch(cacheKey) {
            val ordered = UnifiedCatalogLogic.catalogBrowseOrder(registry.activeProviders(enabled))
            val candidates = if (preferredProviderId != null) {
                listOfNotNull(ordered.firstOrNull { it.id == preferredProviderId }) +
                    ordered.filterNot { it.id == preferredProviderId }
            } else {
                ordered
            }
            for (provider in candidates) {
                val genres = runCatching { provider.getGenres() }.getOrDefault(emptyList())
                if (genres.isNotEmpty()) {
                    return@getOrFetch provider.id to genres
                }
            }
            (candidates.firstOrNull()?.id ?: YummyAnimeProvider.ID) to emptyList()
        }
    }

    suspend fun searchAll(query: String): Map<AnimeProvider, List<AnimeItem>> {
        val enabled = settingsStore.current().enabledProviders
        val results = registry.searchAcrossProviders(query, enabled)
        registerCatalogItemsAsync(results.values.flatten())
        return results
    }

    /**
     * Searches across all enabled providers and deduplicates matching titles into one seamless list.
     */
    suspend fun searchUnified(query: String, forceRefresh: Boolean = false): UnifiedSearchResult {
        val enabled = settingsStore.current().enabledProviders
        val normalizedQuery = query.trim().lowercase()
        val cacheKey = "${enabled.sorted().joinToString(",")}|$normalizedQuery"
        return searchUnifiedCache.getOrFetch(cacheKey, forceRefresh = forceRefresh) {
            val byProvider = searchAll(query)
            val canonicalMap = runCatching { identityStore.getCanonicalByProviderKeyMap() }.getOrDefault(emptyMap())
            val orderedItems = byProvider.entries
                .sortedBy { UnifiedCatalogLogic.catalogPresentationRank(it.key.id) }
                .flatMap { it.value }
            val unified = UnifiedCatalogLogic.deduplicateAnimeItems(
                items = orderedItems,
                canonicalByProviderKey = canonicalMap,
            )
            UnifiedSearchResult(
                unifiedItems = unified,
                resultsByProvider = byProvider,
            )
        }
    }

    suspend fun loadSchedule(forceRefresh: Boolean = false): Map<Int, List<ScheduleEntry>> {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = enabled.sorted().joinToString(",")
        return scheduleCache.getOrFetch(cacheKey, forceRefresh = forceRefresh) {
            val schedule = registry.loadMergedSchedule(enabled)
            registerCatalogItemsAsync(schedule.values.flatten().map { it.item })
            val canonicalMap = runCatching { identityStore.getCanonicalByProviderKeyMap() }.getOrDefault(emptyMap())
            schedule.mapValues { (_, dayEntries) ->
                UnifiedCatalogLogic.deduplicateScheduleEntries(
                    entries = dayEntries,
                    canonicalByProviderKey = canonicalMap,
                )
            }
        }
    }

    suspend fun getGenres(providerId: String): List<GenreOption> {
        return registry.get(providerId)?.getGenres() ?: emptyList()
    }

    suspend fun findAlternativeSources(item: AnimeItem): List<Pair<AnimeProvider, AnimeItem>> {
        val enabled = settingsStore.current().enabledProviders
        val matches = registry.findInOtherProviders(item, enabled)
        if (matches.isNotEmpty()) {
            runCatching {
                identityStore.linkItems(item, matches.map { it.second })
            }
        }
        return matches
    }

    /**
     * Aggregates playable episode groups and missing metadata (trailer, related, similar, external IDs)
     * from all other enabled catalog providers AND enabled HD stream-only sources in parallel
     * so the user sees all dubbings in a single card without delaying initial render.
     */
    suspend fun loadAggregatedStreams(details: AnimeDetails): AggregatedDetailsEnrichment {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = "${enabled.sorted().joinToString(",")}|${details.item.compositeKey}"
        return aggregatedStreamsCache.getOrFetch(cacheKey) {
            loadAggregatedStreamsUncached(details)
        }
    }

    private suspend fun loadAggregatedStreamsUncached(details: AnimeDetails): AggregatedDetailsEnrichment = coroutineScope {
        val primaryItem = details.item
        val enabledStreamSourceIds = settingsStore.current().enabledStreamSources
        val activeStreamSources = streamSourceRegistry.activeSources(enabledStreamSourceIds)

        val matchesDeferred = async(Dispatchers.IO) {
            runCatching { findAlternativeSources(primaryItem) }.getOrDefault(emptyList())
        }
        val streamSourceDeferreds = activeStreamSources.map { source ->
            async(Dispatchers.IO) {
                val loaded = withTimeoutOrNull(EXTRA_SOURCE_TIMEOUT_MS) {
                    runCatching { source.fetchEpisodeGroups(primaryItem, details.otherTitles) }.getOrDefault(emptyList())
                }.orEmpty()
                source to loaded
            }
        }

        val matches = matchesDeferred.await()

        // ShikimoriProvider internally delegates episodes to YummyAnime/AniLibria; only fetch Shikimori
        // details when we still need metadata (related / recommendations / trailer).
        val needsShikiMetadata = details.relatedAnime.isEmpty() ||
            details.recommendations.isEmpty() ||
            details.trailerUrl.isNullOrBlank() ||
            primaryItem.shikimoriId == null

        val fetchedDetails = matches.mapNotNull { (provider, matchedItem) ->
            val skipShikimori = provider.id == ShikimoriProvider.ID &&
                !needsShikiMetadata &&
                details.episodeGroups.isNotEmpty()
            if (skipShikimori) {
                null
            } else {
                async(Dispatchers.IO) {
                    val loaded = withTimeoutOrNull(EXTRA_SOURCE_TIMEOUT_MS) {
                        runCatching { provider.getAnimeDetails(matchedItem.id) }.getOrNull()
                    }
                    provider to loaded
                }
            }
        }.awaitAll()

        val fetchedStreamSources = streamSourceDeferreds.awaitAll()

        val extraGroups = mutableListOf<EpisodeGroup>()
        val connectedProviders = linkedSetOf(primaryItem.providerId)
        var mergedItem = primaryItem
        var bestTrailer = details.trailerUrl
        var bestRelated = details.relatedAnime
        var bestRecommendations = details.recommendations

        for ((provider, matchedItem) in matches) {
            mergedItem = UnifiedCatalogLogic.mergeAnimeItems(mergedItem, matchedItem)
            if (provider.id == AniLibriaProvider.ID || provider.id == YummyAnimeProvider.ID) {
                connectedProviders.add(provider.id)
            }
        }

        for ((provider, extraDetails) in fetchedDetails) {
            if (extraDetails == null) continue
            runCatching { identityStore.registerItem(extraDetails.item) }
            mergedItem = UnifiedCatalogLogic.mergeAnimeItems(mergedItem, extraDetails.item)
            if (bestTrailer.isNullOrBlank() && !extraDetails.trailerUrl.isNullOrBlank()) {
                bestTrailer = extraDetails.trailerUrl
            }
            if (bestRelated.isEmpty() && extraDetails.relatedAnime.isNotEmpty()) {
                bestRelated = extraDetails.relatedAnime
            }
            if (bestRecommendations.isEmpty() && extraDetails.recommendations.isNotEmpty()) {
                bestRecommendations = extraDetails.recommendations
            }
            if (extraDetails.episodeGroups.isNotEmpty()) {
                connectedProviders.add(provider.id)
                val tagged = UnifiedCatalogLogic.tagEpisodeGroupsWithSource(
                    groups = extraDetails.episodeGroups,
                    providerId = provider.id,
                )
                extraGroups.addAll(tagged)
            }
        }

        for ((source, sourceGroups) in fetchedStreamSources) {
            if (sourceGroups.isNotEmpty()) {
                connectedProviders.add(source.id)
                val tagged = UnifiedCatalogLogic.tagEpisodeGroupsWithSource(
                    groups = sourceGroups,
                    providerId = source.id,
                )
                extraGroups.addAll(tagged)
            }
        }

        val propagatedExtra = EpisodeMetadataEnricher.propagateProviderEpisodeTitles(extraGroups)
        AggregatedDetailsEnrichment(
            extraGroups = propagatedExtra,
            connectedProviderIds = connectedProviders.toList(),
            enrichedItem = mergedItem.takeIf { it != primaryItem },
            trailerUrl = bestTrailer,
            relatedAnime = bestRelated,
            recommendations = bestRecommendations,
        )
    }

    suspend fun getAnimeDetails(providerId: String, animeId: String, forceRefresh: Boolean = false): AnimeDetails {
        val provider = registry.get(providerId)
            ?: throw IllegalArgumentException("Unknown provider: $providerId")
        val details = rawDetailsCache.getOrFetch("$providerId:$animeId", forceRefresh = forceRefresh) {
            provider.getAnimeDetails(animeId)
        }
        runCatching { identityStore.registerItem(details.item) }
        val profileId = settingsStore.current().activeProfileId
        val relatedKeys = resolveRelatedScopedKeys(profileId, details.item.providerId, details.item.id)
        val localEntry = AnimeIdentityLogic.mergeLibraryEntriesForTitle(
            db.libraryDao().getEntriesByKeys(relatedKeys),
        )

        val maxEpisodes = maxOf(
            details.episodeGroups.maxOfOrNull { it.episodes.size } ?: 0,
            details.item.episodesAired ?: 0,
        )
        runCatching {
            val existing = AnimeIdentityLogic.mergeWatchStatesForTitle(
                db.watchHistoryDao().getAnimeWatchStatesByKeys(relatedKeys),
            )
            if (existing != null) {
                val safeLastEp = safeEpisodeInt(existing.lastEpisodeSort)
                val safeExistingKnown = existing.knownEpisodesCount.takeIf { it in 0..89_999 } ?: 0
                val updatedKnown = maxOf(safeExistingKnown, safeLastEp, maxEpisodes)

                val preferredGroup = details.episodeGroups.firstOrNull { g ->
                    g.translationName.equals(existing.lastTranslationName, ignoreCase = true) &&
                        g.playerName.equals(existing.lastPlayerName, ignoreCase = true) &&
                        g.episodes.isNotEmpty()
                } ?: details.episodeGroups.firstOrNull { g ->
                    g.translationName.equals(existing.lastTranslationName, ignoreCase = true) &&
                        g.episodes.isNotEmpty()
                } ?: details.episodeGroups.maxByOrNull { it.episodes.size }

                val reconciledCompleted = when {
                    !existing.isCompleted -> false
                    preferredGroup != null && preferredGroup.episodes.isNotEmpty() -> {
                        val watchedNumbers = AnimeIdentityLogic.mergeEpisodeProgress(
                            db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys),
                        )
                            .asSequence()
                            .filter { it.isWatched }
                            .map { it.episodeNumber.trim() }
                            .toSet()
                        val lastIdx = preferredGroup.episodes.indexOfFirst {
                            it.numberLabel.trim().equals(existing.lastEpisodeNumber.trim(), ignoreCase = true)
                        }.takeIf { it >= 0 } ?: preferredGroup.episodes.indexOfFirst {
                            it.numberSort == existing.lastEpisodeSort
                        }
                        val remaining = if (lastIdx >= 0) {
                            preferredGroup.episodes.drop(lastIdx + 1)
                        } else {
                            preferredGroup.episodes.filter { it.numberSort > existing.lastEpisodeSort }
                        }
                        remaining.none { it.numberLabel.trim() !in watchedNumbers }
                    }
                    maxEpisodes > safeExistingKnown -> false
                    maxEpisodes > 0 && safeLastEp >= maxEpisodes -> true
                    else -> existing.isSeriesCompleted
                }

                // Opening anime details acknowledges any "+N new" badge cleanly while keeping
                // isSeriesCompleted accurate if new unwatched episodes are available.
                if (
                    updatedKnown != existing.knownEpisodesCount ||
                    existing.newEpisodesCount != 0 ||
                    reconciledCompleted != existing.isSeriesCompleted
                ) {
                    db.watchHistoryDao().updateEpisodeCountsAndCompletion(
                        compositeKey = existing.compositeKey,
                        knownCount = updatedKnown,
                        newCount = 0,
                        isSeriesCompleted = reconciledCompleted,
                    )
                }
            }
        }

        val taggedGroups = UnifiedCatalogLogic.tagEpisodeGroupsWithSource(
            groups = details.episodeGroups,
            providerId = details.item.providerId,
        )
        val propagatedGroups = EpisodeMetadataEnricher.propagateProviderEpisodeTitles(taggedGroups)
        val cachedJikan = details.item.shikimoriId?.takeIf { it > 0 }?.let { malId ->
            runCatching { jikanMetadataService.getCachedIfFresh(malId, requireTrailer = false, requireEpisodes = true) }.getOrNull()
        }
        val otherTitlesAll = (listOfNotNull(details.item.originalTitle) + details.otherTitles).distinct()
        val finalGroups = if (cachedJikan != null) {
            EpisodeMetadataEnricher.applyJikanMetadataToGroups(
                groups = propagatedGroups,
                metadata = cachedJikan,
                animeTitle = details.item.title,
                otherTitles = otherTitlesAll,
            )
        } else {
            propagatedGroups
        }

        val pendingOps = db.yummySyncDao().getPendingForProfile(profileId)
        val yummyIdForDetails = identityStore.resolveYummyAnimeId(details.item.providerId, details.item.id)
        val hasPendingListForDetails = pendingOps.any { op ->
            op.operationType == YummySyncLogic.OP_LIST_STATUS && (
                (yummyIdForDetails != null && op.yummyAnimeId == yummyIdForDetails) ||
                    (op.providerId == details.item.providerId && op.animeId == details.item.id)
                )
        }
        val hasPendingFavForDetails = pendingOps.any { op ->
            op.operationType == YummySyncLogic.OP_FAVORITE && (
                (yummyIdForDetails != null && op.yummyAnimeId == yummyIdForDetails) ||
                    (op.providerId == details.item.providerId && op.animeId == details.item.id)
                )
        }
        val localListType = localEntry?.listType?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
        val resolvedListStatus = if (hasPendingListForDetails) {
            localListType?.takeIf { it != WatchListType.FAVORITE }
        } else {
            details.userListStatus ?: localListType?.takeIf { it != WatchListType.FAVORITE }
        }
        val resolvedIsFavorite = if (hasPendingFavForDetails) {
            localEntry?.isFavorite == true
        } else {
            details.isFavorite || (localEntry?.isFavorite == true)
        }

        return details.copy(
            episodeGroups = finalGroups,
            trailerUrl = details.trailerUrl ?: cachedJikan?.trailerUrl,
            userListStatus = resolvedListStatus,
            isFavorite = resolvedIsFavorite,
        )
    }

    suspend fun loadJikanMetadata(
        malId: Int?,
        includeTrailer: Boolean = true,
        includeEpisodes: Boolean = true,
    ): JikanAnimeMetadata? {
        val validId = malId?.takeIf { it > 0 } ?: return null
        return jikanMetadataService.getAnimeMetadata(
            malId = validId,
            includeTrailer = includeTrailer,
            includeEpisodes = includeEpisodes,
        )
    }

    suspend fun checkAppUpdateOnStartup(
        currentVersion: String,
        nowMs: Long = System.currentTimeMillis(),
    ): ReleaseUpdateInfo? = checkAppUpdateIfDue(currentVersion = currentVersion, nowMs = nowMs)

    suspend fun checkAppUpdateIfDue(
        currentVersion: String,
        nowMs: Long = System.currentTimeMillis(),
    ): ReleaseUpdateInfo? {
        if (!updateCheckMutex.tryLock()) return null
        try {
            val settings = settingsStore.current()
            val isAppStartup = !startupUpdateCheckedThisSession
            val effectiveLastCheckMs = maxOf(settings.lastUpdateCheckAtMs, lastSilentUpdateAttemptMs)
            if (!GitHubUpdateChecker.shouldRunSilentCheck(
                    autoCheckEnabled = settings.autoCheckUpdates,
                    lastCheckAtMs = effectiveLastCheckMs,
                    nowMs = nowMs,
                    isAppStartup = isAppStartup,
                )
            ) {
                return null
            }
            startupUpdateCheckedThisSession = true
            lastSilentUpdateAttemptMs = nowMs
            val result = runCatching { checkLatestRelease(currentVersion) }
                .getOrElse { return null }
            val info = result.getOrNull() ?: return null
            settingsStore.saveUpdateCheckResult(nowMs, info)
            return info.takeIf { it.hasUpdate }
        } finally {
            updateCheckMutex.unlock()
        }
    }

    suspend fun checkLatestReleaseAndCache(
        currentVersion: String,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<ReleaseUpdateInfo> {
        val result = checkLatestRelease(currentVersion)
        result.onSuccess { info ->
            startupUpdateCheckedThisSession = true
            lastSilentUpdateAttemptMs = nowMs
            settingsStore.saveUpdateCheckResult(nowMs, info)
        }
        return result
    }

    suspend fun checkForNewEpisodes(force: Boolean = false): EpisodeCheckResult {
        val now = System.currentTimeMillis()
        val profileId = settingsStore.current().activeProfileId
        if (!force && lastEpisodeCheckProfileId == profileId && now - lastEpisodeCheckMs < EPISODE_CHECK_COOLDOWN_MS) {
            return EpisodeCheckResult(checkedCount = 0, updatedTitlesCount = 0, failedCount = 0)
        }

        val rawEntries = db.watchHistoryDao().getRecentWatchStatesForEpisodeCheck(limit = 50, profileId = profileId)
        val canonicalMap = identityStore.getCanonicalByProviderKeyMap()
        val entries = AnimeIdentityLogic.deduplicateWatchStates(
            states = rawEntries,
            canonicalByProviderKey = canonicalMap,
            limit = 25,
        )
        if (entries.isEmpty()) {
            return EpisodeCheckResult(checkedCount = 0, updatedTitlesCount = 0, failedCount = 0)
        }
        lastEpisodeCheckMs = now
        lastEpisodeCheckProfileId = profileId

        val updatedTitles = AtomicInteger(0)
        val failedChecks = AtomicInteger(0)
        val semaphore = Semaphore(3)
        coroutineScope {
            entries.map { entry ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        val provider = registry.get(entry.providerId) ?: return@withPermit
                        val latestAired = runCatching {
                            provider.getLatestEpisodeCount(entry.animeId)
                                ?: provider.getAnimeDetails(entry.animeId).let { d ->
                                    maxOf(
                                        d.episodeGroups.maxOfOrNull { it.episodes.size } ?: 0,
                                        d.item.episodesAired ?: 0,
                                    )
                                }
                        }.onFailure { err ->
                            if (err is CancellationException) throw err
                            failedChecks.incrementAndGet()
                        }.getOrNull() ?: return@withPermit
                        if (latestAired <= 0) return@withPermit

                        val safeKnown = entry.knownEpisodesCount.takeIf { it in 0..89_999 } ?: 0
                        val safeLastEp = safeEpisodeInt(entry.lastEpisodeSort)
                        val baseline = maxOf(safeKnown, safeLastEp)
                        when {
                            baseline == 0 -> {
                                val completedSeries = entry.isCompleted && safeLastEp >= latestAired
                                db.watchHistoryDao().updateEpisodeCountsAndCompletion(
                                    compositeKey = entry.compositeKey,
                                    knownCount = latestAired,
                                    newCount = 0,
                                    isSeriesCompleted = completedSeries,
                                )
                            }
                            latestAired > baseline -> {
                                val newCount = (latestAired - baseline).coerceAtLeast(0)
                                if (entry.knownEpisodesCount != baseline || entry.newEpisodesCount != newCount || entry.isSeriesCompleted) {
                                    db.watchHistoryDao().updateEpisodeCountsAndCompletion(
                                        compositeKey = entry.compositeKey,
                                        knownCount = baseline,
                                        newCount = newCount,
                                        isSeriesCompleted = false,
                                    )
                                }
                                if (newCount > 0 && (newCount > entry.newEpisodesCount || entry.isSeriesCompleted)) {
                                    updatedTitles.incrementAndGet()
                                    val animeItem = AnimeItem(
                                        providerId = entry.providerId,
                                        id = entry.animeId,
                                        title = entry.title,
                                        posterUrl = entry.posterUrl,
                                        episodesAired = latestAired,
                                    )
                                    val nextNum = (safeLastEp + 1).coerceIn(1, latestAired)
                                    val transWithBadge = buildString {
                                        if (entry.lastTranslationName.isNotBlank()) {
                                            append(entry.lastTranslationName).append(" • ")
                                        }
                                        append("+$newCount нов.")
                                    }
                                    val watchNextEp = if (entry.isCompleted) {
                                        EpisodeSource(
                                            id = "${entry.animeId}_ep_$nextNum",
                                            numberSort = nextNum.toDouble(),
                                            numberLabel = nextNum.toString(),
                                            translationName = transWithBadge,
                                            playerName = entry.lastPlayerName,
                                        )
                                    } else {
                                        EpisodeSource(
                                            id = entry.lastEpisodeId,
                                            numberSort = entry.lastEpisodeSort,
                                            numberLabel = entry.lastEpisodeNumber,
                                            translationName = transWithBadge,
                                            playerName = entry.lastPlayerName,
                                        )
                                    }
                                    runCatching {
                                        onWatchNextUpdate?.invoke(
                                            animeItem,
                                            watchNextEp,
                                            if (entry.isCompleted) 0L else entry.positionMs,
                                            entry.durationMs,
                                            entry.isCompleted,
                                        )
                                    }
                                }
                            }
                            else -> {
                                val completedSeries = entry.isSeriesCompleted ||
                                    (entry.isCompleted && safeLastEp >= latestAired)
                                if (entry.newEpisodesCount != 0 || entry.isSeriesCompleted != completedSeries) {
                                    db.watchHistoryDao().updateEpisodeCountsAndCompletion(
                                        compositeKey = entry.compositeKey,
                                        knownCount = baseline,
                                        newCount = 0,
                                        isSeriesCompleted = completedSeries,
                                    )
                                }
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        return EpisodeCheckResult(
            checkedCount = entries.size,
            updatedTitlesCount = updatedTitles.get(),
            failedCount = failedChecks.get(),
        )
    }

    suspend fun getLocalSearchSnapshot(): Pair<List<AnimeWatchStateEntity>, List<LibraryAnimeEntity>> {
        val profileId = settingsStore.current().activeProfileId
        val canonicalMap = identityStore.getCanonicalByProviderKeyMap()
        val watchStates = AnimeIdentityLogic.deduplicateWatchStates(
            states = db.watchHistoryDao().getAllWatchStatesForProfile(profileId),
            canonicalByProviderKey = canonicalMap,
        )
        val library = AnimeIdentityLogic.deduplicateLibraryEntries(
            entries = db.libraryDao().getAllForProfile(profileId),
            canonicalByProviderKey = canonicalMap,
        )
        return watchStates to library
    }

    suspend fun exportBackupJson(appVersion: String): String =
        backupManager.exportJson(appVersion = appVersion)

    fun previewBackupJson(rawJson: String): Result<BackupPreview> =
        backupManager.preview(rawJson)

    suspend fun importBackupJson(rawJson: String, mode: BackupImportMode): Result<BackupImportSummary> =
        backupManager.importJson(rawJson, mode)

    suspend fun resolveStream(providerId: String, episode: EpisodeSource): StreamResolution {
        if (episode.directStreams.isNotEmpty()) {
            return StreamResolution.Direct(episode.directStreams, episode.iframeUrl)
        }
        val effectiveProviderId = episode.sourceProviderId?.takeIf { it.isNotBlank() } ?: providerId
        streamSourceRegistry.get(effectiveProviderId)?.let { streamSource ->
            return streamSource.resolveStream(episode)
        }
        val provider = registry.get(effectiveProviderId)
            ?: registry.get(providerId)
            ?: registry.get(YummyAnimeProvider.ID)
            ?: return StreamResolution.Error("Источник $effectiveProviderId не найден")
        return provider.resolveStream(episode)
    }

    /**
     * Fetches remote fallback opening/ending timings asynchronously when the active episode and
     * its currently loaded sibling groups don't already have complete OP + ED markers:
     * 1. Checks any warm cached `aggregatedStreamsCache` extra groups for this title (0 network).
     * 2. In parallel, queries a sibling Aniboom embed HTML (lightweight GET, no stream POST/VTT)
     *    and AniSkip API v2 by MAL/Shikimori ID with short timeouts so playback is never delayed.
     */
    suspend fun loadRemoteSkipTimings(
        anime: AnimeItem,
        currentEpisode: EpisodeSource,
        activeGroup: EpisodeGroup?,
        allGroups: List<EpisodeGroup>,
        streamDirectTimings: ResolvedSkipTimings = ResolvedSkipTimings.EMPTY,
        actualDurationSec: Int = 0,
    ): RemoteSkipTimingBundle = coroutineScope {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = "${enabled.sorted().joinToString(",")}|${anime.compositeKey}"
        val cachedExtraGroups = aggregatedStreamsCache.getIfFresh(cacheKey)?.extraGroups.orEmpty()

        val combinedGroups = if (cachedExtraGroups.isNotEmpty()) {
            val existingIds = allGroups.mapTo(HashSet()) { it.id }
            allGroups + cachedExtraGroups.filter { it.id !in existingIds }
        } else {
            allGroups
        }

        // If native + warm sibling groups already provide both opening and ending, avoid any network call.
        val localResolved = EpisodeSkipTimingLogic.resolveEffectiveTimings(
            activeGroup = activeGroup,
            currentEpisode = currentEpisode,
            allGroups = combinedGroups,
            streamDirect = streamDirectTimings,
            actualDurationSec = actualDurationSec,
        )
        if (localResolved.isComplete) {
            return@coroutineScope RemoteSkipTimingBundle(extraGroups = cachedExtraGroups)
        }

        val aniboomCandidate = EpisodeSkipTimingLogic.findAniboomFallbackEpisode(
            activeGroup = activeGroup,
            currentEpisode = currentEpisode,
            allGroups = combinedGroups,
            isAniboomUrl = { aniboomExtractor.canHandle(it) },
        )
        val aniboomDeferred = async(Dispatchers.IO) {
            val url = aniboomCandidate?.iframeUrl ?: return@async null
            withTimeoutOrNull(SKIP_TIMING_FETCH_TIMEOUT_MS) {
                runCatching { aniboomExtractor.extractSkipTimings(url) }.getOrNull()
            }
        }

        val aniSkipDeferred = async(Dispatchers.IO) {
            val epNum = EpisodeMetadataEnricher.integerEpisodeNumber(currentEpisode.numberSort)
                ?: return@async emptyList()
            val malId = runCatching {
                identityStore.resolveShikimoriId(
                    providerId = anime.providerId,
                    animeId = anime.id,
                    hintShikimoriId = anime.shikimoriId,
                )
            }.getOrNull() ?: return@async emptyList()
            withTimeoutOrNull(SKIP_TIMING_FETCH_TIMEOUT_MS) {
                runCatching { aniSkipService.getSkipSegments(malId, epNum) }.getOrDefault(emptyList())
            }.orEmpty()
        }

        RemoteSkipTimingBundle(
            extraGroups = cachedExtraGroups,
            aniboom = aniboomDeferred.await(),
            aniSkipSegments = aniSkipDeferred.await(),
        )
    }

    suspend fun saveWatchProgress(
        anime: AnimeItem,
        episode: EpisodeSource,
        positionMs: Long,
        durationMs: Long,
        pushCloud: Boolean = true,
        totalEpisodesHint: Int = anime.episodesAired ?: 0,
        hasNextEpisodeHint: Boolean? = null,
        remainingEpisodeNumbers: List<String>? = null,
    ) {
        val now = System.currentTimeMillis()
        runCatching { identityStore.registerItem(anime, nowMs = now) }
        val profileId = settingsStore.current().activeProfileId
        val key = scopedKey(profileId, anime.providerId, anime.id)
        val relatedKeys = resolveRelatedScopedKeys(profileId, anime.providerId, anime.id)
        val safeDuration = durationMs.takeIf { it > 0L } ?: ((episode.durationSec ?: 0) * 1000L)
        val isCompleted = safeDuration > 0L && positionMs >= (safeDuration * 0.88).toLong()
        val allExistingStates = db.watchHistoryDao().getAnimeWatchStatesByKeys(relatedKeys)
        val existing = AnimeIdentityLogic.mergeWatchStatesForTitle(allExistingStates)
        val allExistingEps = db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys)
        val wasEpisodeAlreadyWatched = allExistingEps.any { ep ->
            ep.isWatched && (
                ep.episodeNumber.trim().equals(episode.numberLabel.trim(), ignoreCase = true) ||
                    (episode.numberSort > 0.0 && ep.episodeSort == episode.numberSort)
                )
        }
        val effectiveEpisodeWatched = isCompleted || wasEpisodeAlreadyWatched
        val safeExistingKnown = existing?.knownEpisodesCount?.takeIf { it in 0..89_999 } ?: 0
        val knownTotalBeforeCurrent = maxOf(safeExistingKnown, totalEpisodesHint)
        val knownEpisodesCount = maxOf(
            knownTotalBeforeCurrent,
            safeEpisodeInt(episode.numberSort),
        )

        db.watchHistoryDao().upsertEpisodeProgress(
            EpisodeProgressEntity(
                compositeKey = key,
                episodeNumber = episode.numberLabel,
                episodeSort = episode.numberSort,
                positionMs = positionMs,
                durationMs = safeDuration,
                isWatched = effectiveEpisodeWatched,
                updatedAtMs = now,
                profileId = profileId,
            ),
        )

        val isRewatchingAlreadyWatchedEpisode = existing != null &&
            wasEpisodeAlreadyWatched &&
            (episode.numberSort < existing.lastEpisodeSort || existing.isSeriesCompleted)

        val isSeriesCompleted = if (isRewatchingAlreadyWatchedEpisode) {
            existing!!.isSeriesCompleted
        } else if (!isCompleted) {
            false
        } else if (remainingEpisodeNumbers != null) {
            if (remainingEpisodeNumbers.isEmpty()) {
                true
            } else {
                val watchedNumbers = AnimeIdentityLogic.mergeEpisodeProgress(
                    db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys),
                )
                    .asSequence()
                    .filter { it.isWatched }
                    .map { it.episodeNumber.trim() }
                    .toSet()
                remainingEpisodeNumbers.none { it.trim() !in watchedNumbers }
            }
        } else if (hasNextEpisodeHint != null) {
            !hasNextEpisodeHint
        } else {
            knownTotalBeforeCurrent > 0 && safeEpisodeInt(episode.numberSort) >= knownTotalBeforeCurrent
        }

        if (isRewatchingAlreadyWatchedEpisode) {
            db.watchHistoryDao().upsertAnimeWatchState(
                existing!!.copy(
                    knownEpisodesCount = knownEpisodesCount,
                ),
            )
        } else {
            if (relatedKeys.size > 1) {
                db.watchHistoryDao().setDismissedFromContinueWatchingByKeys(relatedKeys, false)
            }
            db.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = key,
                    providerId = anime.providerId,
                    animeId = anime.id,
                    title = anime.title,
                    posterUrl = anime.posterUrl,
                    lastEpisodeId = episode.id,
                    lastEpisodeNumber = episode.numberLabel,
                    lastEpisodeSort = episode.numberSort,
                    lastTranslationName = episode.translationName,
                    lastPlayerName = episode.playerName,
                    lastRemoteVideoId = episode.remoteVideoId,
                    positionMs = positionMs,
                    durationMs = safeDuration,
                    isCompleted = isCompleted,
                    updatedAtMs = now,
                    knownEpisodesCount = knownEpisodesCount,
                    newEpisodesCount = 0,
                    profileId = profileId,
                    isSeriesCompleted = isSeriesCompleted,
                    isDismissedFromContinueWatching = false,
                ),
            )
        }

        // If the user actively started or resumed watching a title marked PLANNED or DROPPED
        // on any linked source, automatically promote it to WATCHING and sync that change to YummyAnime.
        val autoPromoteEntries = db.libraryDao().getEntriesByKeys(relatedKeys)
            .filter { YummySyncLogic.shouldAutoPromoteToWatching(it.listType) }
        if (autoPromoteEntries.isNotEmpty()) {
            db.libraryDao().upsertAll(
                autoPromoteEntries.map { entry ->
                    entry.copy(
                        listType = WatchListType.WATCHING.name,
                        updatedAtMs = now,
                    )
                },
            )
            enqueueListStatusSyncIfLoggedIn(
                profileId = profileId,
                anime = anime,
                listType = WatchListType.WATCHING,
                nowMs = now,
                triggerImmediatePush = true,
            )
        }

        if (episode.translationName.isNotBlank()) {
            db.watchHistoryDao().upsertDubbingPreference(
                AnimeDubbingPreferenceEntity(
                    compositeKey = key,
                    providerId = anime.providerId,
                    animeId = anime.id,
                    groupId = "${episode.translationName}::${episode.playerName}",
                    translationName = episode.translationName,
                    playerName = episode.playerName,
                    updatedAtMs = now,
                    profileId = profileId,
                ),
            )
        }

        if (!isSeriesCompleted && !isRewatchingAlreadyWatchedEpisode) {
            runCatching {
                onWatchNextUpdate?.invoke(anime, episode, positionMs, safeDuration, isCompleted)
            }
        } else if (isSeriesCompleted && !isRewatchingAlreadyWatchedEpisode) {
            runCatching {
                onWatchNextRemove?.invoke(anime.compositeKey)
            }
        }

        if (pushCloud) {
            enqueueEpisodeProgressSyncIfLoggedIn(
                profileId = profileId,
                anime = anime,
                episode = episode,
                positionSec = (positionMs / 1000L).toInt(),
                durationSec = (safeDuration / 1000L).toInt(),
                nowMs = now,
                triggerImmediatePush = true,
            )
        }

        val isSignificantWatchChange = existing == null ||
            existing.lastEpisodeNumber != episode.numberLabel ||
            (isCompleted && !wasEpisodeAlreadyWatched)
        if (isSignificantWatchChange) {
            evictFromRecommendationCache(profileId, anime.providerId, anime.id)
            scheduleRecommendationsRefresh(force = true)
        }
    }

    /**
     * Fire-and-forget persistence bound to the repository's non-cancellable SupervisorJob scope,
     * safe to call right before leaving the player screen or inside DisposableEffect.onDispose.
     */
    fun saveWatchProgressAsync(
        anime: AnimeItem,
        episode: EpisodeSource,
        positionMs: Long,
        durationMs: Long,
        pushCloud: Boolean = true,
        totalEpisodesHint: Int = anime.episodesAired ?: 0,
        hasNextEpisodeHint: Boolean? = null,
        remainingEpisodeNumbers: List<String>? = null,
    ) {
        syncScope.launch {
            saveWatchProgress(
                anime = anime,
                episode = episode,
                positionMs = positionMs,
                durationMs = durationMs,
                pushCloud = pushCloud,
                totalEpisodesHint = totalEpisodesHint,
                hasNextEpisodeHint = hasNextEpisodeHint,
                remainingEpisodeNumbers = remainingEpisodeNumbers,
            )
        }
    }

    private fun safeEpisodeInt(sort: Double): Int =
        if (sort > 0.0 && sort < 90_000.0) sort.toInt() else 0

    /**
     * Marks all available episodes in the current group strictly before [upToNumberSort] (`numberSort < N`)
     * as watched without altering episodes `>= N` (#46).
     */
    suspend fun markEpisodesWatchedUpTo(
        anime: AnimeItem,
        episodes: List<EpisodeSource>,
        upToNumberSort: Double,
    ): Int {
        val toMark = episodes.filter { it.numberSort < upToNumberSort }
        if (toMark.isEmpty()) return 0

        val now = System.currentTimeMillis()
        runCatching { identityStore.registerItem(anime, nowMs = now) }
        val profileId = settingsStore.current().activeProfileId
        val key = scopedKey(profileId, anime.providerId, anime.id)
        val relatedKeys = resolveRelatedScopedKeys(profileId, anime.providerId, anime.id)
        val existingByNumber = AnimeIdentityLogic.mergeEpisodeProgress(
            db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys),
        ).associateBy { it.episodeNumber }

        val progressEntities = toMark.map { ep ->
            val existingEp = existingByNumber[ep.numberLabel]
            val durMs = existingEp?.durationMs?.takeIf { it > 0L }
                ?: ((ep.durationSec ?: 1440).coerceAtLeast(1) * 1000L)
            val posMs = if (existingEp != null && existingEp.positionMs >= (durMs * 0.88).toLong()) {
                existingEp.positionMs
            } else {
                durMs
            }
            EpisodeProgressEntity(
                compositeKey = key,
                episodeNumber = ep.numberLabel,
                episodeSort = ep.numberSort,
                positionMs = posMs,
                durationMs = durMs,
                isWatched = true,
                updatedAtMs = now,
                profileId = profileId,
            )
        }
        db.watchHistoryDao().upsertEpisodeProgressList(progressEntities)

        val lastMarked = toMark.maxByOrNull { it.numberSort }!!
        val existingState = AnimeIdentityLogic.mergeWatchStatesForTitle(
            db.watchHistoryDao().getAnimeWatchStatesByKeys(relatedKeys),
        )
        val totalKnown = maxOf(
            existingState?.knownEpisodesCount?.takeIf { it in 0..89_999 } ?: 0,
            episodes.size,
            anime.episodesAired ?: 0,
        )
        val watchedAfter = AnimeIdentityLogic.mergeEpisodeProgress(
            db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys),
        )
            .asSequence()
            .filter { it.isWatched }
            .map { it.episodeNumber.trim() }
            .toSet()
        val remainingUnwatched = episodes.any { it.numberLabel.trim() !in watchedAfter }
        val seriesCompleted = episodes.isNotEmpty() && !remainingUnwatched

        if (existingState == null || existingState.lastEpisodeSort < lastMarked.numberSort) {
            val durMs = ((lastMarked.durationSec ?: 1440).coerceAtLeast(1) * 1000L)
            db.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = key,
                    providerId = anime.providerId,
                    animeId = anime.id,
                    title = anime.title,
                    posterUrl = anime.posterUrl,
                    lastEpisodeId = lastMarked.id,
                    lastEpisodeNumber = lastMarked.numberLabel,
                    lastEpisodeSort = lastMarked.numberSort,
                    lastTranslationName = lastMarked.translationName,
                    lastPlayerName = lastMarked.playerName,
                    lastRemoteVideoId = lastMarked.remoteVideoId,
                    positionMs = durMs,
                    durationMs = durMs,
                    isCompleted = true,
                    updatedAtMs = now,
                    knownEpisodesCount = totalKnown,
                    newEpisodesCount = 0,
                    profileId = profileId,
                    isSeriesCompleted = seriesCompleted,
                    isDismissedFromContinueWatching = false,
                ),
            )
        } else if (existingState.isSeriesCompleted != seriesCompleted) {
            db.watchHistoryDao().upsertAnimeWatchState(
                existingState.copy(
                    knownEpisodesCount = totalKnown,
                    isSeriesCompleted = seriesCompleted,
                ),
            )
        }

        if (seriesCompleted) {
            runCatching { onWatchNextRemove?.invoke(anime.compositeKey) }
        }

        // Promote PLANNED / DROPPED titles to WATCHING when marking prior episodes as watched
        if (!seriesCompleted) {
            val autoPromoteEntries = db.libraryDao().getEntriesByKeys(relatedKeys)
                .filter { YummySyncLogic.shouldAutoPromoteToWatching(it.listType) }
            if (autoPromoteEntries.isNotEmpty()) {
                db.libraryDao().upsertAll(
                    autoPromoteEntries.map { entry ->
                        entry.copy(
                            listType = WatchListType.WATCHING.name,
                            updatedAtMs = now,
                        )
                    },
                )
                enqueueListStatusSyncIfLoggedIn(
                    profileId = profileId,
                    anime = anime,
                    listType = WatchListType.WATCHING,
                    nowMs = now,
                    triggerImmediatePush = false,
                )
            }
        }

        if (settingsStore.current().yummyAccount.isLoggedIn) {
            val toPush = toMark
                .sortedByDescending { it.numberSort }
                .take(YummySyncLogic.MAX_BULK_EPISODE_PUSH)
                .reversed()
            for (ep in toPush) {
                val durSec = (ep.durationSec ?: 1440).coerceAtLeast(1)
                enqueueEpisodeProgressSyncIfLoggedIn(
                    profileId = profileId,
                    anime = anime,
                    episode = ep,
                    positionSec = durSec,
                    durationSec = durSec,
                    nowMs = now,
                    triggerImmediatePush = false,
                )
            }
            triggerPendingYummyPushAsync(profileId)
        }

        evictFromRecommendationCache(profileId, anime.providerId, anime.id)
        scheduleRecommendationsRefresh(force = true)

        return toMark.size
    }

    /**
     * Clears local episode watch marks and the overall watch state for this anime (across all linked
     * providers of the same canonical title) in the active profile (#46, ADR-0011).
     */
    suspend fun resetAnimeProgress(providerId: String, animeId: String) {
        val profileId = settingsStore.current().activeProfileId
        val relatedRefs = identityStore.resolveRelatedProviderRefs(providerId, animeId)
        val relatedKeys = relatedRefs.map { (p, id) -> scopedKey(profileId, p, id) }.distinct()
        db.watchHistoryDao().deleteEpisodeProgressByKeys(relatedKeys)
        db.watchHistoryDao().deleteAnimeWatchStatesByKeys(relatedKeys)
        for ((p, id) in relatedRefs) {
            runCatching { onWatchNextRemove?.invoke("$p:$id") }
        }
        scheduleRecommendationsRefresh(force = true)
    }

    suspend fun removeFromContinueWatching(compositeKey: String) {
        val existing = db.watchHistoryDao().getAnimeWatchState(compositeKey)
        if (existing != null) {
            val relatedRefs = identityStore.resolveRelatedProviderRefs(existing.providerId, existing.animeId)
            val relatedKeys = (relatedRefs.map { (p, id) -> scopedKey(existing.profileId, p, id) } + compositeKey).distinct()
            db.watchHistoryDao().setDismissedFromContinueWatchingByKeys(relatedKeys, true)
            for ((p, id) in relatedRefs) {
                runCatching { onWatchNextRemove?.invoke("$p:$id") }
            }
        } else {
            db.watchHistoryDao().setDismissedFromContinueWatching(compositeKey, true)
            runCatching { onWatchNextRemove?.invoke(compositeKey.substringAfter("::")) }
        }
    }

    suspend fun setDismissedFromContinueWatching(providerId: String, animeId: String, dismissed: Boolean) {
        val profileId = settingsStore.current().activeProfileId
        val relatedKeys = resolveRelatedScopedKeys(profileId, providerId, animeId)
        db.watchHistoryDao().setDismissedFromContinueWatchingByKeys(relatedKeys, dismissed)
    }

    suspend fun restoreToContinueWatching(anime: AnimeItem) {
        runCatching { identityStore.registerItem(anime) }
        val profileId = settingsStore.current().activeProfileId
        val relatedKeys = resolveRelatedScopedKeys(profileId, anime.providerId, anime.id)
        db.watchHistoryDao().setDismissedFromContinueWatchingByKeys(relatedKeys, false)
        val existingLib = AnimeIdentityLogic.mergeLibraryEntriesForTitle(
            db.libraryDao().getEntriesByKeys(relatedKeys),
        )
        if (existingLib?.listType == WatchListType.DROPPED.name) {
            setAnimeListStatus(anime, WatchListType.WATCHING)
        }
    }

    suspend fun markDroppedFromContinueWatching(entry: AnimeWatchStateEntity) {
        setAnimeListStatus(
            anime = AnimeItem(
                providerId = entry.providerId,
                id = entry.animeId,
                title = entry.title,
                posterUrl = entry.posterUrl,
            ),
            listType = WatchListType.DROPPED,
        )
    }

    suspend fun setAnimeListStatus(anime: AnimeItem, listType: WatchListType?) {
        val now = System.currentTimeMillis()
        runCatching { identityStore.registerItem(anime, nowMs = now) }
        val profileId = settingsStore.current().activeProfileId
        val key = scopedKey(profileId, anime.providerId, anime.id)
        val relatedRefs = identityStore.resolveRelatedProviderRefs(anime.providerId, anime.id)
        val relatedKeys = relatedRefs.map { (p, id) -> scopedKey(profileId, p, id) }.distinct()
        val existingEntries = db.libraryDao().getEntriesByKeys(relatedKeys)
        val existing = AnimeIdentityLogic.mergeLibraryEntriesForTitle(existingEntries)
        val wasDropped = existingEntries.any { it.listType == WatchListType.DROPPED.name }

        if (listType == null && existing?.isFavorite != true) {
            db.libraryDao().deleteByKeys(relatedKeys)
        } else {
            val existingMainListType = existing?.listType?.takeUnless { it == WatchListType.FAVORITE.name }
            val effectiveListType = when (listType) {
                null -> WatchListType.FAVORITE.name
                WatchListType.FAVORITE -> existingMainListType ?: WatchListType.FAVORITE.name
                else -> listType.name
            }
            val effectiveFav = existing?.isFavorite == true || listType == WatchListType.FAVORITE
            val updatedExisting = existingEntries.map { entry ->
                entry.copy(
                    listType = effectiveListType,
                    isFavorite = effectiveFav,
                    updatedAtMs = now,
                )
            }
            val currentEntry = LibraryAnimeEntity(
                compositeKey = key,
                providerId = anime.providerId,
                animeId = anime.id,
                title = anime.title,
                posterUrl = anime.posterUrl,
                year = anime.year ?: existing?.year,
                rating = anime.rating ?: existing?.rating,
                listType = effectiveListType,
                isFavorite = effectiveFav,
                updatedAtMs = now,
                profileId = profileId,
            )
            db.libraryDao().upsertAll(
                (updatedExisting.filterNot { it.compositeKey == key } + currentEntry),
            )
        }

        // Changing status away from DROPPED (or explicitly setting WATCHING) restores Continue Watching visibility
        if ((wasDropped && listType != WatchListType.DROPPED) || listType == WatchListType.WATCHING) {
            db.watchHistoryDao().setDismissedFromContinueWatchingByKeys(relatedKeys, false)
        } else if (listType == WatchListType.DROPPED) {
            for ((p, id) in relatedRefs) {
                runCatching { onWatchNextRemove?.invoke("$p:$id") }
            }
        }

        if (listType == WatchListType.FAVORITE) {
            enqueueFavoriteSyncIfLoggedIn(
                profileId = profileId,
                anime = anime,
                favorite = true,
                nowMs = now,
                triggerImmediatePush = true,
            )
        } else {
            enqueueListStatusSyncIfLoggedIn(
                profileId = profileId,
                anime = anime,
                listType = listType,
                nowMs = now,
                triggerImmediatePush = true,
            )
        }

        if (listType != null) {
            evictFromRecommendationCache(profileId, anime.providerId, anime.id)
        }
        scheduleRecommendationsRefresh(force = true)
    }

    suspend fun toggleFavorite(anime: AnimeItem): Boolean {
        val now = System.currentTimeMillis()
        runCatching { identityStore.registerItem(anime, nowMs = now) }
        val profileId = settingsStore.current().activeProfileId
        val key = scopedKey(profileId, anime.providerId, anime.id)
        val relatedKeys = resolveRelatedScopedKeys(profileId, anime.providerId, anime.id)
        val existingEntries = db.libraryDao().getEntriesByKeys(relatedKeys)
        val existing = AnimeIdentityLogic.mergeLibraryEntriesForTitle(existingEntries)
        val newFav = !(existing?.isFavorite == true)
        val existingMainList = existing?.listType?.takeUnless { it == WatchListType.FAVORITE.name }

        if (!newFav && existingMainList == null) {
            db.libraryDao().deleteByKeys(relatedKeys)
        } else {
            val effectiveListType = existingMainList ?: WatchListType.FAVORITE.name
            val updatedExisting = existingEntries.map { entry ->
                entry.copy(
                    listType = effectiveListType,
                    isFavorite = newFav,
                    updatedAtMs = now,
                )
            }
            val currentEntry = LibraryAnimeEntity(
                compositeKey = key,
                providerId = anime.providerId,
                animeId = anime.id,
                title = anime.title,
                posterUrl = anime.posterUrl,
                year = anime.year ?: existing?.year,
                rating = anime.rating ?: existing?.rating,
                listType = effectiveListType,
                isFavorite = newFav,
                updatedAtMs = now,
                profileId = profileId,
            )
            db.libraryDao().upsertAll(
                (updatedExisting.filterNot { it.compositeKey == key } + currentEntry),
            )
        }

        enqueueFavoriteSyncIfLoggedIn(
            profileId = profileId,
            anime = anime,
            favorite = newFav,
            nowMs = now,
            triggerImmediatePush = true,
        )
        if (newFav) {
            evictFromRecommendationCache(profileId, anime.providerId, anime.id)
        }
        scheduleRecommendationsRefresh(force = true)
        return newFav
    }

    // --- YummyAnime Account & Bidirectional Cloud Sync ---

    private suspend fun buildSyncTargetKey(
        providerId: String,
        animeId: String,
        yummyAnimeId: String?,
    ): String = if (!yummyAnimeId.isNullOrBlank()) {
        "${YummyAnimeProvider.ID}:$yummyAnimeId"
    } else {
        "$providerId:$animeId"
    }

    private suspend fun enqueueListStatusSyncIfLoggedIn(
        profileId: String,
        anime: AnimeItem,
        listType: WatchListType?,
        nowMs: Long,
        triggerImmediatePush: Boolean,
    ) {
        if (!settingsStore.current().yummyAccount.isLoggedIn) return
        val yummyId = identityStore.resolveYummyAnimeId(anime.providerId, anime.id)
        val targetKey = buildSyncTargetKey(anime.providerId, anime.id, yummyId)
        db.yummySyncDao().upsertPending(
            PendingYummySyncEntity(
                operationKey = YummySyncLogic.listOperationKey(profileId, targetKey),
                profileId = profileId,
                operationType = YummySyncLogic.OP_LIST_STATUS,
                providerId = anime.providerId,
                animeId = anime.id,
                yummyAnimeId = yummyId,
                listType = listType?.name,
                updatedAtMs = nowMs,
            ),
        )
        if (triggerImmediatePush) {
            triggerPendingYummyPushAsync(profileId)
        }
    }

    private suspend fun enqueueFavoriteSyncIfLoggedIn(
        profileId: String,
        anime: AnimeItem,
        favorite: Boolean,
        nowMs: Long,
        triggerImmediatePush: Boolean,
    ) {
        if (!settingsStore.current().yummyAccount.isLoggedIn) return
        val yummyId = identityStore.resolveYummyAnimeId(anime.providerId, anime.id)
        val targetKey = buildSyncTargetKey(anime.providerId, anime.id, yummyId)
        db.yummySyncDao().upsertPending(
            PendingYummySyncEntity(
                operationKey = YummySyncLogic.favoriteOperationKey(profileId, targetKey),
                profileId = profileId,
                operationType = YummySyncLogic.OP_FAVORITE,
                providerId = anime.providerId,
                animeId = anime.id,
                yummyAnimeId = yummyId,
                isFavorite = favorite,
                updatedAtMs = nowMs,
            ),
        )
        if (triggerImmediatePush) {
            triggerPendingYummyPushAsync(profileId)
        }
    }

    private suspend fun enqueueEpisodeProgressSyncIfLoggedIn(
        profileId: String,
        anime: AnimeItem,
        episode: EpisodeSource,
        positionSec: Int,
        durationSec: Int,
        nowMs: Long,
        triggerImmediatePush: Boolean,
    ) {
        if (!settingsStore.current().yummyAccount.isLoggedIn) return
        val yummyId = identityStore.resolveYummyAnimeId(anime.providerId, anime.id)
        val targetKey = buildSyncTargetKey(anime.providerId, anime.id, yummyId)
        db.yummySyncDao().upsertPending(
            PendingYummySyncEntity(
                operationKey = YummySyncLogic.episodeOperationKey(profileId, targetKey, episode.numberLabel),
                profileId = profileId,
                operationType = YummySyncLogic.OP_EPISODE_PROGRESS,
                providerId = anime.providerId,
                animeId = anime.id,
                yummyAnimeId = yummyId,
                remoteVideoId = episode.remoteVideoId,
                episodeNumber = episode.numberLabel,
                translationName = episode.translationName.ifBlank { null },
                playerName = episode.playerName.ifBlank { null },
                positionSec = positionSec.coerceAtLeast(0),
                durationSec = durationSec.coerceAtLeast(0),
                updatedAtMs = nowMs,
            ),
        )
        if (triggerImmediatePush) {
            triggerPendingYummyPushAsync(profileId)
        }
    }

    private fun triggerPendingYummyPushAsync(profileId: String) {
        syncScope.launch {
            runCatching { flushPendingYummySync(profileId) }
        }
    }

    private suspend fun resolveOrLookupYummyAnimeId(
        provider: AccountSyncProvider,
        providerId: String,
        animeId: String,
        titleHint: String? = null,
    ): String? {
        identityStore.resolveYummyAnimeId(providerId, animeId)?.let { return it }
        val link = db.animeIdentityDao().getLink(providerId, animeId)
        val shikiId = link?.shikimoriId ?: AnimeIdentityLogic.effectiveShikimoriId(providerId, animeId, null)
        val libriaAlias = link?.anilibriaAlias
        val queryTitle = titleHint?.takeIf { it.isNotBlank() }
            ?: link?.normalizedTitle?.takeIf { it.isNotBlank() }
            ?: return null
        val matched = runCatching {
            provider.findByExternalIds(
                shikimoriId = shikiId,
                anilibriaAlias = libriaAlias,
                title = queryTitle,
            )
        }.getOrNull() ?: return null
        runCatching {
            identityStore.linkItems(
                primary = matched,
                alternatives = listOf(
                    AnimeItem(
                        providerId = providerId,
                        id = animeId,
                        title = titleHint.orEmpty().ifBlank { matched.title },
                        shikimoriId = shikiId,
                        anilibriaAlias = libriaAlias,
                    ),
                ),
            )
        }
        return matched.id
    }

    private suspend fun updateSnapshotAfterListPush(
        profileId: String,
        yummyAnimeId: String,
        pushedListType: WatchListType?,
        nowMs: Long,
    ) {
        val prev = db.yummySyncDao().getSnapshot(profileId, yummyAnimeId)
        val fav = prev?.lastSyncedFavorite ?: false
        if (pushedListType == null && !fav) {
            db.yummySyncDao().deleteSnapshot(profileId, yummyAnimeId)
        } else {
            db.yummySyncDao().upsertSnapshot(
                YummySyncSnapshotEntity(
                    profileId = profileId,
                    yummyAnimeId = yummyAnimeId,
                    lastSyncedListType = pushedListType?.name,
                    lastSyncedFavorite = fav,
                    syncedAtMs = nowMs,
                ),
            )
        }
    }

    private suspend fun updateSnapshotAfterFavoritePush(
        profileId: String,
        yummyAnimeId: String,
        pushedFavorite: Boolean,
        nowMs: Long,
    ) {
        val prev = db.yummySyncDao().getSnapshot(profileId, yummyAnimeId)
        val mainList = prev?.lastSyncedListType
        if (mainList == null && !pushedFavorite) {
            db.yummySyncDao().deleteSnapshot(profileId, yummyAnimeId)
        } else {
            db.yummySyncDao().upsertSnapshot(
                YummySyncSnapshotEntity(
                    profileId = profileId,
                    yummyAnimeId = yummyAnimeId,
                    lastSyncedListType = mainList,
                    lastSyncedFavorite = pushedFavorite,
                    syncedAtMs = nowMs,
                ),
            )
        }
    }

    private data class OutboxFlushStats(
        val pushedCount: Int = 0,
        val remainingCount: Int = 0,
        val authExpiredError: String? = null,
    )

    suspend fun flushPendingYummySync(profileId: String? = null): Int {
        val settings = settingsStore.current()
        if (!settings.yummyAccount.isLoggedIn) return 0
        val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID) ?: return 0
        val targetProfileId = profileId ?: settings.activeProfileId
        return flushPendingYummySyncInternal(provider, targetProfileId, System.currentTimeMillis()).pushedCount
    }

    private suspend fun flushPendingYummySyncInternal(
        provider: AccountSyncProvider,
        profileId: String,
        nowMs: Long,
    ): OutboxFlushStats = yummyPushMutex.withLock {
        val pending = db.yummySyncDao().getPendingForProfile(profileId)
        if (pending.isEmpty()) return@withLock OutboxFlushStats()

        var pushedCount = 0
        var remainingCount = 0

        for (op in pending) {
            val titleHint = db.libraryDao().getEntry(scopedKey(profileId, op.providerId, op.animeId))?.title
                ?: db.watchHistoryDao().getAnimeWatchState(scopedKey(profileId, op.providerId, op.animeId))?.title
            val resolvedYummyId = op.yummyAnimeId?.takeIf { it.isNotBlank() }
                ?: resolveOrLookupYummyAnimeId(provider, op.providerId, op.animeId, titleHint)

            val pushResult: Result<Unit> = when (op.operationType) {
                YummySyncLogic.OP_LIST_STATUS -> {
                    if (resolvedYummyId.isNullOrBlank()) {
                        Result.failure(IllegalStateException("YummyAnime ID не найден"))
                    } else {
                        val listType = op.listType?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() }
                        provider.setAnimeListStatus(resolvedYummyId, listType).onSuccess {
                            updateSnapshotAfterListPush(profileId, resolvedYummyId, listType, nowMs)
                        }
                    }
                }
                YummySyncLogic.OP_FAVORITE -> {
                    if (resolvedYummyId.isNullOrBlank()) {
                        Result.failure(IllegalStateException("YummyAnime ID не найден"))
                    } else {
                        val fav = op.isFavorite == true
                        provider.setFavorite(resolvedYummyId, fav).onSuccess {
                            updateSnapshotAfterFavoritePush(profileId, resolvedYummyId, fav, nowMs)
                        }
                    }
                }
                YummySyncLogic.OP_EPISODE_PROGRESS -> {
                    val videoId = op.remoteVideoId ?: resolvedYummyId?.let { yId ->
                        provider.resolveRemoteVideoId(
                            animeId = yId,
                            episodeNumber = op.episodeNumber.orEmpty(),
                            translationName = op.translationName,
                            playerName = op.playerName,
                        )
                    }
                    if (videoId == null) {
                        Result.failure(IllegalStateException("Не найден video_id YummyAnime для серии ${op.episodeNumber}"))
                    } else {
                        provider.pushEpisodeProgress(
                            remoteVideoId = videoId,
                            positionSec = op.positionSec,
                            durationSec = op.durationSec,
                        )
                    }
                }
                else -> Result.success(Unit)
            }

            if (pushResult.isSuccess) {
                val latestInDb = db.yummySyncDao().getPendingByKey(op.operationKey)
                if (latestInDb == null || latestInDb.updatedAtMs <= op.updatedAtMs) {
                    db.yummySyncDao().deletePendingByKey(op.operationKey)
                }
                pushedCount++
            } else {
                val err = pushResult.exceptionOrNull()
                if (err is YummyAuthExpiredException) {
                    val msg = err.message ?: "Сессия YummyAnime истекла — войдите снова"
                    settingsStore.saveYummySyncError(msg)
                    return@withLock OutboxFlushStats(
                        pushedCount = pushedCount,
                        remainingCount = db.yummySyncDao().getPendingCountForProfile(profileId),
                        authExpiredError = msg,
                    )
                }
                val latestInDb = db.yummySyncDao().getPendingByKey(op.operationKey)
                if (latestInDb != null && latestInDb.updatedAtMs > op.updatedAtMs) {
                    remainingCount++
                } else {
                    val isUnresolved = err is IllegalStateException
                    val nextAttempts = op.attemptCount + 1
                    val maxAttempts = if (isUnresolved) {
                        YummySyncLogic.MAX_UNRESOLVED_ATTEMPTS
                    } else {
                        YummySyncLogic.MAX_TRANSIENT_ATTEMPTS
                    }
                    if (nextAttempts >= maxAttempts) {
                        db.yummySyncDao().deletePendingByKey(op.operationKey)
                    } else {
                        db.yummySyncDao().upsertPending(
                            op.copy(
                                yummyAnimeId = resolvedYummyId ?: op.yummyAnimeId,
                                attemptCount = nextAttempts,
                                lastError = err?.message,
                            ),
                        )
                        remainingCount++
                    }
                }
            }
        }

        OutboxFlushStats(pushedCount = pushedCount, remainingCount = remainingCount)
    }

    suspend fun loginYummy(login: String, password: String, appToken: String?): Result<YummyAccount> {
        val prevOwner = settingsStore.current().yummySyncOwnerUserId
        val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
            ?: return Result.failure(IllegalStateException("YummyAnime provider unavailable"))
        val res = provider.login(login, password, appToken)
        if (res.isSuccess) {
            val newUserId = res.getOrNull()?.userId ?: 0L
            if (prevOwner > 0L && newUserId > 0L && prevOwner != newUserId) {
                db.yummySyncDao().deleteAllSnapshots()
                db.yummySyncDao().deleteAllPending()
            }
            syncScope.launch { syncYummyCloudData() }
        }
        return res
    }

    suspend fun loginYummyWithToken(bearerToken: String, appToken: String?): Result<YummyAccount> {
        val prevOwner = settingsStore.current().yummySyncOwnerUserId
        val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
            ?: return Result.failure(IllegalStateException("YummyAnime provider unavailable"))
        val res = provider.loginWithBearerToken(bearerToken, appToken)
        if (res.isSuccess) {
            val newUserId = res.getOrNull()?.userId ?: 0L
            if (prevOwner > 0L && newUserId > 0L && prevOwner != newUserId) {
                db.yummySyncDao().deleteAllSnapshots()
                db.yummySyncDao().deleteAllPending()
            }
            syncScope.launch { syncYummyCloudData() }
        }
        return res
    }

    suspend fun logoutYummy() {
        settingsStore.clearYummySession()
        db.yummySyncDao().deleteAllPending()
        db.yummySyncDao().deleteAllSnapshots()
        startupYummySyncDoneThisSession = false
        lastYummyAutoSyncAttemptMs = 0L
    }

    /**
     * Automatically runs bidirectional YummyAnime sync when due (on app startup, lifecycle resume,
     * periodic timer, or when pending offline mutations are queued). Never blocks or throws.
     */
    suspend fun syncYummyIfDue(
        force: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ): Result<String>? {
        val settings = settingsStore.current()
        if (!settings.yummyAccount.isLoggedIn) return null
        if (!force) {
            val pendingCount = db.yummySyncDao().getPendingCountForProfile(settings.activeProfileId)
            val isStartup = !startupYummySyncDoneThisSession
            if (
                !YummySyncLogic.shouldRunAutoSync(
                    isLoggedIn = true,
                    autoSyncEnabled = settings.yummyAutoSyncEnabled,
                    lastSyncAtMs = settings.yummyLastSyncAtMs,
                    lastAttemptAtMs = lastYummyAutoSyncAttemptMs,
                    pendingCount = pendingCount,
                    isAppStartup = isStartup,
                    nowMs = nowMs,
                )
            ) {
                return null
            }
        }
        startupYummySyncDoneThisSession = true
        lastYummyAutoSyncAttemptMs = nowMs
        return syncYummyCloudData(nowMs = nowMs)
    }

    /**
     * Automatically repairs any watch states regressed to episode 1 / 0:00 by the pre-v1.16.1
     * YummyAnime `fetchWatchHistory` fallback bug, restoring exact episode/position/completion
     * from the intact `episode_progress` table. Safe & idempotent.
     */
    suspend fun repairRegressedWatchStates(): Int {
        val allStates = db.watchHistoryDao().getAllWatchStates()
        if (allStates.isEmpty()) return 0
        var repairedCount = 0
        for (ws in allStates) {
            if (ws.lastEpisodeSort > 1.0 || ws.positionMs > 0L || ws.isCompleted || ws.isSeriesCompleted) {
                continue
            }
            val relatedKeys = resolveRelatedScopedKeys(ws.profileId, ws.providerId, ws.animeId)
            val episodes = db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys)
            val libEntry = AnimeIdentityLogic.mergeLibraryEntriesForTitle(
                db.libraryDao().getEntriesByKeys(relatedKeys),
            )
            val repaired = YummySyncLogic.repairWatchStateFromEpisodes(
                state = ws,
                episodes = episodes,
                libraryEntry = libEntry,
            )
            if (repaired != null) {
                db.watchHistoryDao().upsertAnimeWatchState(repaired)
                repairedCount++
            }
        }
        return repairedCount
    }

    suspend fun syncYummyCloudData(nowMs: Long = System.currentTimeMillis()): Result<String> {
        if (!yummySyncMutex.tryLock()) {
            return Result.success("Синхронизация уже выполняется")
        }
        _isYummySyncingFlow.value = true
        return try {
            val result = runCatching {
                // Heal any pre-v1.16.1 regressed watch states before reconciling with cloud
                runCatching { repairRegressedWatchStates() }

                val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
                    ?: error("YummyAnime provider unavailable")
                val account = provider.fetchProfile().getOrThrow()
                if (!account.isLoggedIn) {
                    return@runCatching "Аккаунт не подключён"
                }

                val settings = settingsStore.current()
                val profileId = settings.activeProfileId
                val isInitialAccountSync = settings.yummySyncOwnerUserId != account.userId ||
                    settings.yummyLastSyncAtMs <= 0L

                if (settings.yummySyncOwnerUserId > 0L && settings.yummySyncOwnerUserId != account.userId) {
                    db.yummySyncDao().deleteAllSnapshots()
                    db.yummySyncDao().deleteAllPending()
                }
                if (settings.yummyListSchemaVersion < YummySyncLogic.CURRENT_LIST_SCHEMA_VERSION) {
                    // Reset old snapshots created before the v1.16.1 YummyAnime list_id fix (1=PLANNED, 2=COMPLETED, 4=FAVORITE, 5=ON_HOLD)
                    db.yummySyncDao().deleteAllSnapshots()
                    settingsStore.setYummyListSchemaVersion(YummySyncLogic.CURRENT_LIST_SCHEMA_VERSION)
                }

                // Phase 1: Flush pending local mutations (list edits, favorites, episode progress) first
                val flushStats = flushPendingYummySyncInternal(provider, profileId, nowMs)
                if (flushStats.authExpiredError != null) {
                    throw YummyAuthExpiredException(flushStats.authExpiredError)
                }

                var pushedCount = flushStats.pushedCount
                var pulledWatches = 0
                var pulledLists = 0

                val remainingPending = db.yummySyncDao().getPendingForProfile(profileId)
                val pendingListYummyIds = remainingPending
                    .filter { it.operationType == YummySyncLogic.OP_LIST_STATUS }
                    .mapNotNull { it.yummyAnimeId?.takeIf { id -> id.isNotBlank() } }
                    .toSet()
                val pendingFavYummyIds = remainingPending
                    .filter { it.operationType == YummySyncLogic.OP_FAVORITE }
                    .mapNotNull { it.yummyAnimeId?.takeIf { id -> id.isNotBlank() } }
                    .toSet()
                val pendingEpisodeKeys = remainingPending
                    .filter { it.operationType == YummySyncLogic.OP_EPISODE_PROGRESS }
                    .mapNotNull { op ->
                        val yId = op.yummyAnimeId?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        val ep = op.episodeNumber?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                        "$yId::$ep"
                    }
                    .toSet()

                // Phase 2: Pull watch history (and backfill recent local history on first sync for this account)
                val remoteLatestByYummyId = mutableMapOf<String, Long>()
                val watchHistoryResult = provider.fetchWatchHistory(60)
                val watchHistoryError = watchHistoryResult.exceptionOrNull()
                if (watchHistoryError is YummyAuthExpiredException) {
                    throw watchHistoryError
                }
                watchHistoryResult.onSuccess { entries ->
                    if (entries.isNotEmpty()) {
                        // Batch all watch-history upserts in a single SQLite transaction so Room
                        // fires InvalidationTracker once instead of up to 120 times on startup sync.
                        db.withTransaction {
                            for (entry in entries) {
                                val prevRemoteTs = remoteLatestByYummyId[entry.animeId] ?: 0L
                                if (entry.updatedAtMs > prevRemoteTs) {
                                    remoteLatestByYummyId[entry.animeId] = entry.updatedAtMs
                                }

                                val epKey = "${entry.animeId}::${entry.episodeNumber.trim().lowercase()}"
                                if (epKey in pendingEpisodeKeys) continue

                                val key = scopedKey(profileId, entry.providerId, entry.animeId)
                                val relatedKeys = resolveRelatedScopedKeys(profileId, entry.providerId, entry.animeId)
                                val mergedExisting = AnimeIdentityLogic.mergeWatchStatesForTitle(
                                    db.watchHistoryDao().getAnimeWatchStatesByKeys(relatedKeys),
                                )
                                val existing = db.watchHistoryDao().getAnimeWatchState(key) ?: mergedExisting
                                val posMs = entry.positionSec * 1000L
                                val durMs = entry.durationSec * 1000L
                                val completed = durMs > 0L && posMs >= (durMs * 0.88).toLong()

                                val existingEp = AnimeIdentityLogic.mergeEpisodeProgress(
                                    db.watchHistoryDao().getEpisodeProgressListByKeys(relatedKeys),
                                ).firstOrNull {
                                    it.episodeNumber.trim().equals(entry.episodeNumber.trim(), ignoreCase = true) ||
                                        (entry.episodeSort > 0.0 && it.episodeSort == entry.episodeSort)
                                }
                                if (
                                    YummySyncLogic.shouldApplyRemoteEpisodeProgress(
                                        existingEp = existingEp,
                                        remotePositionMs = posMs,
                                        remoteCompleted = completed,
                                        remoteUpdatedAtMs = entry.updatedAtMs,
                                    )
                                ) {
                                    db.watchHistoryDao().upsertEpisodeProgress(
                                        EpisodeProgressEntity(
                                            compositeKey = key,
                                            episodeNumber = entry.episodeNumber,
                                            episodeSort = entry.episodeSort,
                                            positionMs = posMs,
                                            durationMs = durMs.takeIf { it > 0L } ?: (existingEp?.durationMs ?: 0L),
                                            isWatched = completed || (existingEp?.isWatched == true),
                                            updatedAtMs = entry.updatedAtMs,
                                            profileId = profileId,
                                        ),
                                    )
                                }

                                if (
                                    YummySyncLogic.shouldApplyRemoteWatchToState(
                                        existing = existing,
                                        remoteEpisodeSort = entry.episodeSort,
                                        remotePositionMs = posMs,
                                        remoteCompleted = completed,
                                        remoteUpdatedAtMs = entry.updatedAtMs,
                                    )
                                ) {
                                    val updatedKnown = maxOf(existing?.knownEpisodesCount ?: 0, entry.episodeSort.toInt())
                                    db.watchHistoryDao().upsertAnimeWatchState(
                                        AnimeWatchStateEntity(
                                            compositeKey = key,
                                            providerId = entry.providerId,
                                            animeId = entry.animeId,
                                            title = entry.animeTitle,
                                            posterUrl = entry.posterUrl,
                                            lastEpisodeId = entry.remoteVideoId?.toString() ?: entry.episodeNumber,
                                            lastEpisodeNumber = entry.episodeNumber,
                                            lastEpisodeSort = entry.episodeSort,
                                            lastTranslationName = entry.translationName.ifBlank { existing?.lastTranslationName.orEmpty() },
                                            lastPlayerName = entry.playerName.ifBlank { existing?.lastPlayerName.orEmpty() },
                                            lastRemoteVideoId = entry.remoteVideoId ?: existing?.lastRemoteVideoId,
                                            positionMs = posMs,
                                            durationMs = durMs.takeIf { it > 0L } ?: (existing?.durationMs ?: 0L),
                                            isCompleted = completed,
                                            updatedAtMs = entry.updatedAtMs,
                                            knownEpisodesCount = updatedKnown,
                                            newEpisodesCount = if (entry.episodeSort.toInt() > (existing?.knownEpisodesCount ?: 0)) {
                                                0
                                            } else {
                                                existing?.newEpisodesCount ?: 0
                                            },
                                            profileId = profileId,
                                            isSeriesCompleted = (existing?.isSeriesCompleted == true) ||
                                                (completed && (existing?.knownEpisodesCount ?: 0) > 0 && entry.episodeSort >= (existing?.knownEpisodesCount ?: 0)),
                                            isDismissedFromContinueWatching = existing?.isDismissedFromContinueWatching ?: false,
                                        ),
                                    )
                                    pulledWatches++
                                }
                            }
                        }
                    }
                }

                if (isInitialAccountSync && watchHistoryResult.isSuccess) {
                    val localWatchStates = db.watchHistoryDao()
                        .getAllWatchStatesForProfile(profileId)
                        .take(YummySyncLogic.INITIAL_HISTORY_BACKFILL_LIMIT)
                    for (localState in localWatchStates) {
                        val yId = resolveOrLookupYummyAnimeId(
                            provider = provider,
                            providerId = localState.providerId,
                            animeId = localState.animeId,
                            titleHint = localState.title,
                        ) ?: continue
                        val remoteTs = remoteLatestByYummyId[yId] ?: 0L
                        if (localState.updatedAtMs <= remoteTs) continue
                        val videoId = localState.lastRemoteVideoId ?: provider.resolveRemoteVideoId(
                            animeId = yId,
                            episodeNumber = localState.lastEpisodeNumber,
                            translationName = localState.lastTranslationName.ifBlank { null },
                            playerName = localState.lastPlayerName.ifBlank { null },
                        ) ?: continue
                        val pushRes = provider.pushEpisodeProgress(
                            remoteVideoId = videoId,
                            positionSec = (localState.positionMs / 1000L).toInt(),
                            durationSec = (localState.durationMs / 1000L).toInt(),
                        )
                        if (pushRes.exceptionOrNull() is YummyAuthExpiredException) {
                            throw pushRes.exceptionOrNull()!!
                        }
                        if (pushRes.isSuccess) {
                            pushedCount++
                        }
                    }
                }

                // Phase 3: Pull & 3-way reconcile all 6 YummyAnime lists + favorites
                val cloudItemsByList = linkedMapOf<WatchListType, List<AnimeItem>>()
                val fetchedListTypes = linkedSetOf<WatchListType>()
                val allFetchedCloudItems = mutableListOf<AnimeItem>()
                for (listType in YummySyncLogic.ALL_LIST_TYPES) {
                    val listRes = provider.fetchUserList(account.userId, listType)
                    val listErr = listRes.exceptionOrNull()
                    if (listErr is YummyAuthExpiredException) {
                        throw listErr
                    }
                    listRes.onSuccess { items ->
                        fetchedListTypes.add(listType)
                        cloudItemsByList[listType] = items
                        allFetchedCloudItems.addAll(items)
                    }
                }
                if (allFetchedCloudItems.isNotEmpty()) {
                    runCatching { identityStore.registerInformativeItems(allFetchedCloudItems) }
                }

                val localEntries = db.libraryDao().getAllForProfile(profileId)
                val localYummyIdByKey = mutableMapOf<String, String>()
                var extraLookups = 0
                for (entry in localEntries) {
                    val knownYummyId = identityStore.resolveYummyAnimeId(entry.providerId, entry.animeId)
                    val resolvedId = knownYummyId ?: if (extraLookups < 15) {
                        extraLookups++
                        resolveOrLookupYummyAnimeId(
                            provider = provider,
                            providerId = entry.providerId,
                            animeId = entry.animeId,
                            titleHint = entry.title,
                        )
                    } else {
                        null
                    }
                    if (!resolvedId.isNullOrBlank()) {
                        localYummyIdByKey[entry.compositeKey] = resolvedId
                    }
                }

                val snapshotsByYummyId = db.yummySyncDao()
                    .getSnapshotsForProfile(profileId)
                    .associateBy { it.yummyAnimeId }

                val plan = YummySyncLogic.reconcileLibrary(
                    profileId = profileId,
                    cloudItemsByList = cloudItemsByList,
                    fetchedListTypes = fetchedListTypes,
                    localEntries = localEntries,
                    localYummyIdByCompositeKey = localYummyIdByKey,
                    snapshotsByYummyId = snapshotsByYummyId,
                    pendingListYummyIds = pendingListYummyIds,
                    pendingFavYummyIds = pendingFavYummyIds,
                    nowMs = nowMs,
                    scopedKeyBuilder = ::scopedKey,
                )

                if (
                    plan.localUpserts.isNotEmpty() ||
                    plan.localDeleteKeys.isNotEmpty() ||
                    plan.snapshotUpserts.isNotEmpty() ||
                    plan.snapshotDeleteYummyIds.isNotEmpty()
                ) {
                    db.withTransaction {
                        if (plan.localUpserts.isNotEmpty()) {
                            db.libraryDao().upsertAll(plan.localUpserts)
                        }
                        if (plan.localDeleteKeys.isNotEmpty()) {
                            db.libraryDao().deleteByKeys(plan.localDeleteKeys)
                        }
                        if (plan.snapshotUpserts.isNotEmpty()) {
                            db.yummySyncDao().upsertSnapshots(plan.snapshotUpserts)
                        }
                        for (delYummyId in plan.snapshotDeleteYummyIds) {
                            db.yummySyncDao().deleteSnapshot(profileId, delYummyId)
                        }
                    }
                }
                pulledLists = plan.pulledCount

                // Push local-only library statuses & favorites discovered during 3-way reconciliation
                for ((yummyId, listType) in plan.remoteListPushes) {
                    val res = provider.setAnimeListStatus(yummyId, listType)
                    if (res.exceptionOrNull() is YummyAuthExpiredException) {
                        throw res.exceptionOrNull()!!
                    }
                    if (res.isSuccess) {
                        updateSnapshotAfterListPush(profileId, yummyId, listType, nowMs)
                        pushedCount++
                    }
                }
                for (yummyId in plan.remoteFavoritePushes) {
                    val res = provider.setFavorite(yummyId, true)
                    if (res.exceptionOrNull() is YummyAuthExpiredException) {
                        throw res.exceptionOrNull()!!
                    }
                    if (res.isSuccess) {
                        updateSnapshotAfterFavoritePush(profileId, yummyId, true, nowMs)
                        pushedCount++
                    }
                }

                if (pulledWatches > 0 || pulledLists > 0 || plan.localDeleteKeys.isNotEmpty()) {
                    scheduleRecommendationsRefresh(force = true, debounceMs = 200L)
                }

                val summary = buildString {
                    append("Синхронизировано: ")
                    val parts = mutableListOf<String>()
                    if (pushedCount > 0) parts.add("↑$pushedCount отправлено")
                    if (pulledWatches > 0) parts.add("↓$pulledWatches в истории")
                    if (pulledLists > 0) parts.add("↓$pulledLists в списках")
                    if (parts.isEmpty()) {
                        append("данные актуальны")
                    } else {
                        append(parts.joinToString(", "))
                    }
                }
                settingsStore.saveYummySyncResult(
                    syncedAtMs = nowMs,
                    summary = summary,
                    ownerUserId = account.userId,
                )
                summary
            }
            result.onFailure { err ->
                settingsStore.saveYummySyncError(err.message ?: "Ошибка синхронизации YummyAnime")
            }
            result
        } finally {
            _isYummySyncingFlow.value = false
            yummySyncMutex.unlock()
        }
    }

    companion object {
        private const val EPISODE_CHECK_COOLDOWN_MS = 15L * 60L * 1000L
        private const val EXTRA_SOURCE_TIMEOUT_MS = 5_000L
        private const val HOME_PROVIDER_TIMEOUT_MS = 8_000L
        private const val SKIP_TIMING_FETCH_TIMEOUT_MS = 4_000L
    }
}
