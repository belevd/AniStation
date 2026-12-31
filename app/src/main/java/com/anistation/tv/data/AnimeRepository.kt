package com.anistation.tv.data

import com.anistation.tv.data.local.AnimeDubbingPreferenceEntity
import com.anistation.tv.data.local.AnimeOpeningSeenEntity
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.recommendation.CfIndexHeader
import com.anistation.tv.data.recommendation.CfLocalMeta
import com.anistation.tv.data.recommendation.CfModelStore
import com.anistation.tv.data.recommendation.CfSyncResult
import com.anistation.tv.data.recommendation.RecommendationEngine
import com.anistation.tv.data.remote.AniLibriaProvider
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.data.remote.JikanAnimeMetadata
import com.anistation.tv.data.remote.JikanMetadataService
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.data.remote.ShikimoriProvider
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeMetadataEnricher
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.GenreOption
import com.anistation.tv.domain.model.RelatedAnimeItem
import com.anistation.tv.domain.model.ScheduleEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.UnifiedCatalogLogic
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.domain.provider.StreamSourceRegistry
import com.anistation.tv.player.DubbingPickerLogic
import com.anistation.tv.domain.recommendation.RecommendationItem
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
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
) {
    val backupManager: BackupManager = BackupManager(db = db, settingsStore = settingsStore)
    val identityStore: AnimeIdentityStore = AnimeIdentityStore(db = db)
    val cfModelStore: CfModelStore = CfModelStore(storageDir = cfModelStorageDir)
    val recommendationEngine: RecommendationEngine = RecommendationEngine(
        registry = registry,
        db = db,
        identityStore = identityStore,
        cfModelStore = cfModelStore,
    )
    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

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
        catalogUnifiedCache.clear()
        genresCache.clear()
        searchUnifiedCache.clear()
        scheduleCache.clear()
        rawDetailsCache.clear()
        aggregatedStreamsCache.clear()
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

    val settingsFlow: Flow<AppSettings> = settingsStore.settingsFlow

    val canonicalByProviderKeyFlow: Flow<Map<String, String>> = identityStore.canonicalByProviderKeyFlow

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
    }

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
    }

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
    }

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
    }

    val favoritesFlow: Flow<List<LibraryAnimeEntity>> = allLibraryFlow.map { entries ->
        entries.filter { it.isFavorite }
    }

    val recommendationsFlow: Flow<List<RecommendationItem>> = activeProfileIdFlow.flatMapLatest { profileId ->
        db.recommendationDao().observeCacheForProfile(profileId).map { rows ->
            rows.map(RecommendationItem::fromCacheEntity)
        }
    }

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
    suspend fun loadUnifiedHomeSections(forceRefresh: Boolean = false): List<CatalogSection> {
        val enabled = settingsStore.current().enabledProviders
        val cacheKey = enabled.sorted().joinToString(",")
        return homeUnifiedCache.getOrFetch(cacheKey, forceRefresh = forceRefresh) {
            val rawSections = loadHomeSections(providerFilterId = null)
            val canonicalMap = runCatching { identityStore.getCanonicalByProviderKeyMap() }.getOrDefault(emptyMap())
            UnifiedCatalogLogic.buildUnifiedHomeSections(
                rawSections = rawSections,
                canonicalByProviderKey = canonicalMap,
            )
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

        return details.copy(
            episodeGroups = finalGroups,
            trailerUrl = details.trailerUrl ?: cachedJikan?.trailerUrl,
            userListStatus = details.userListStatus
                ?: localEntry?.listType?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() },
            isFavorite = details.isFavorite || (localEntry?.isFavorite == true),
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

        // If the user actively resumed watching a title that was marked DROPPED on any linked source, restore it to WATCHING
        val droppedLinkedEntries = db.libraryDao().getEntriesByKeys(relatedKeys)
            .filter { it.listType == WatchListType.DROPPED.name }
        if (droppedLinkedEntries.isNotEmpty()) {
            db.libraryDao().upsertAll(
                droppedLinkedEntries.map { entry ->
                    entry.copy(
                        listType = WatchListType.WATCHING.name,
                        updatedAtMs = now,
                    )
                },
            )
            if (pushCloud) {
                val yummyId = identityStore.resolveYummyAnimeId(anime.providerId, anime.id)
                if (yummyId != null) {
                    registry.getAccountSyncProvider(YummyAnimeProvider.ID)?.let { sync ->
                        syncScope.launch { sync.setAnimeListStatus(yummyId, WatchListType.WATCHING) }
                    }
                }
            }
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

        if (pushCloud && anime.providerId == YummyAnimeProvider.ID && episode.remoteVideoId != null) {
            val syncProvider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
            if (syncProvider != null) {
                syncScope.launch {
                    syncProvider.pushEpisodeProgress(
                        remoteVideoId = episode.remoteVideoId,
                        positionSec = (positionMs / 1000L).toInt(),
                        durationSec = (safeDuration / 1000L).toInt(),
                    )
                }
            }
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
            val effectiveListType = (listType ?: WatchListType.FAVORITE).name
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

        val yummyId = identityStore.resolveYummyAnimeId(anime.providerId, anime.id)
        if (yummyId != null) {
            registry.getAccountSyncProvider(YummyAnimeProvider.ID)?.let { sync ->
                syncScope.launch {
                    if (listType == WatchListType.FAVORITE) {
                        sync.setFavorite(yummyId, true)
                    } else {
                        sync.setAnimeListStatus(yummyId, listType)
                    }
                }
            }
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
        val effectiveListType = existing?.listType ?: WatchListType.WATCHING.name

        val updatedExisting = existingEntries.map { entry ->
            entry.copy(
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

        val yummyId = identityStore.resolveYummyAnimeId(anime.providerId, anime.id)
        if (yummyId != null) {
            registry.getAccountSyncProvider(YummyAnimeProvider.ID)?.let { sync ->
                syncScope.launch { sync.setFavorite(yummyId, newFav) }
            }
        }
        if (newFav) {
            evictFromRecommendationCache(profileId, anime.providerId, anime.id)
        }
        scheduleRecommendationsRefresh(force = true)
        return newFav
    }

    // --- YummyAnime Account & Cloud Sync ---

    suspend fun loginYummy(login: String, password: String, appToken: String?): Result<YummyAccount> {
        val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
            ?: return Result.failure(IllegalStateException("YummyAnime provider unavailable"))
        val res = provider.login(login, password, appToken)
        if (res.isSuccess) {
            syncScope.launch { syncYummyCloudData() }
        }
        return res
    }

    suspend fun loginYummyWithToken(bearerToken: String, appToken: String?): Result<YummyAccount> {
        val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
            ?: return Result.failure(IllegalStateException("YummyAnime provider unavailable"))
        val res = provider.loginWithBearerToken(bearerToken, appToken)
        if (res.isSuccess) {
            syncScope.launch { syncYummyCloudData() }
        }
        return res
    }

    suspend fun logoutYummy() {
        settingsStore.clearYummySession()
    }

    suspend fun syncYummyCloudData(): Result<String> = runCatching {
        val provider = registry.getAccountSyncProvider(YummyAnimeProvider.ID)
            ?: error("YummyAnime provider unavailable")
        val account = provider.fetchProfile().getOrThrow()
        if (!account.isLoggedIn) {
            return@runCatching "Аккаунт не подключён"
        }

        val profileId = settingsStore.current().activeProfileId
        var syncedWatches = 0
        var syncedLists = 0

        provider.fetchWatchHistory(40).onSuccess { entries ->
            for (entry in entries) {
                val key = scopedKey(profileId, entry.providerId, entry.animeId)
                val existing = db.watchHistoryDao().getAnimeWatchState(key)
                if (existing == null || entry.updatedAtMs >= existing.updatedAtMs) {
                    val posMs = entry.positionSec * 1000L
                    val durMs = entry.durationSec * 1000L
                    val completed = durMs > 0L && posMs >= (durMs * 0.88).toLong()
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
                            lastTranslationName = entry.translationName,
                            lastPlayerName = entry.playerName,
                            lastRemoteVideoId = entry.remoteVideoId,
                            positionMs = posMs,
                            durationMs = durMs,
                            isCompleted = completed,
                            updatedAtMs = entry.updatedAtMs,
                            knownEpisodesCount = maxOf(existing?.knownEpisodesCount ?: 0, entry.episodeSort.toInt()),
                            newEpisodesCount = if (entry.episodeSort.toInt() > (existing?.knownEpisodesCount ?: 0)) {
                                0
                            } else {
                                existing?.newEpisodesCount ?: 0
                            },
                            profileId = profileId,
                            isSeriesCompleted = completed &&
                                (existing?.knownEpisodesCount ?: 0) > 0 &&
                                entry.episodeSort >= (existing?.knownEpisodesCount ?: 0) &&
                                (existing?.isSeriesCompleted == true),
                            isDismissedFromContinueWatching = existing?.isDismissedFromContinueWatching ?: false,
                        ),
                    )
                    db.watchHistoryDao().upsertEpisodeProgress(
                        EpisodeProgressEntity(
                            compositeKey = key,
                            episodeNumber = entry.episodeNumber,
                            episodeSort = entry.episodeSort,
                            positionMs = posMs,
                            durationMs = durMs,
                            isWatched = completed,
                            updatedAtMs = entry.updatedAtMs,
                            profileId = profileId,
                        ),
                    )
                    syncedWatches++
                }
            }
        }

        val listTypes = listOf(
            WatchListType.WATCHING,
            WatchListType.PLANNED,
            WatchListType.COMPLETED,
            WatchListType.ON_HOLD,
            WatchListType.DROPPED,
            WatchListType.FAVORITE,
        )
        for (listType in listTypes) {
            provider.fetchUserList(account.userId, listType).onSuccess { items ->
                runCatching { identityStore.registerInformativeItems(items) }
                val entities = items.map { item ->
                    LibraryAnimeEntity(
                        compositeKey = scopedKey(profileId, item.providerId, item.id),
                        providerId = item.providerId,
                        animeId = item.id,
                        title = item.title,
                        posterUrl = item.posterUrl,
                        year = item.year,
                        rating = item.rating,
                        listType = listType.name,
                        isFavorite = listType == WatchListType.FAVORITE,
                        updatedAtMs = System.currentTimeMillis(),
                        profileId = profileId,
                    )
                }
                if (entities.isNotEmpty()) {
                    db.libraryDao().upsertAll(entities)
                    syncedLists += entities.size
                }
            }
        }

        if (syncedWatches > 0 || syncedLists > 0) {
            scheduleRecommendationsRefresh(force = true, debounceMs = 200L)
        }

        "Синхронизировано: $syncedWatches в истории, $syncedLists в списках"
    }

    companion object {
        private const val EPISODE_CHECK_COOLDOWN_MS = 15L * 60L * 1000L
        private const val EXTRA_SOURCE_TIMEOUT_MS = 5_000L
    }
}
