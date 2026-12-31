package com.anistation.tv.data

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.SettingsStore
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.data.remote.YummyAuthExpiredException
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogFilter
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.RemoteWatchEntry
import com.anistation.tv.domain.model.StreamResolution
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.model.YummyAccount
import com.anistation.tv.domain.provider.AccountSyncProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.testing.FakeAnimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class YummyBidirectionalSyncTest {

    private class FakeYummyAccountProvider(
        private val settingsStore: SettingsStore,
    ) : AccountSyncProvider {
        override val id: String = YummyAnimeProvider.ID
        override val displayName: String = "YummyAnime (Sync Test)"
        override val shortBadge: String = "YUMMY"
        override val description: String = "Fake account sync provider"
        override val accentColorHex: Long = 0xFFFF4D6D
        override val supportsAccountSync: Boolean = true

        val cloudLists = mutableMapOf<WatchListType, MutableList<AnimeItem>>().apply {
            WatchListType.entries.forEach { put(it, mutableListOf()) }
        }
        val cloudWatchHistory = mutableListOf<RemoteWatchEntry>()
        val pushedEpisodes = mutableListOf<Triple<Long, Int, Int>>() // (videoId, posSec, durSec)
        val resolvedVideoIds = mutableMapOf<Pair<String, String>, Long>() // (animeId, epNumber) -> videoId
        val externalLookupMatches = mutableMapOf<Int, AnimeItem>() // shikimoriId -> yummy AnimeItem

        @Volatile
        var failAllPushesWith: Throwable? = null

        @Volatile
        var failListFetchFor: WatchListType? = null

        @Volatile
        var failProfileWith: Throwable? = null

        override suspend fun getHomeSections(): List<CatalogSection> = emptyList()
        override suspend fun getCatalog(page: Int, filter: CatalogFilter): List<AnimeItem> = emptyList()
        override suspend fun search(query: String, page: Int): List<AnimeItem> = emptyList()
        override suspend fun getAnimeDetails(animeId: String): AnimeDetails =
            AnimeDetails(item = AnimeItem(providerId = id, id = animeId, title = "Anime #$animeId"))

        override suspend fun resolveStream(episode: EpisodeSource): StreamResolution =
            StreamResolution.Error("unused")

        override suspend fun findByExternalIds(
            shikimoriId: Int?,
            anilibriaAlias: String?,
            title: String,
        ): AnimeItem? = shikimoriId?.let { externalLookupMatches[it] }

        override suspend fun login(login: String, password: String, appToken: String?): Result<YummyAccount> =
            Result.success(settingsStore.current().yummyAccount)

        override suspend fun loginWithBearerToken(bearerToken: String, appToken: String?): Result<YummyAccount> =
            Result.success(settingsStore.current().yummyAccount)

        override suspend fun fetchProfile(): Result<YummyAccount> {
            failProfileWith?.let { return Result.failure(it) }
            return Result.success(settingsStore.current().yummyAccount)
        }

        override suspend fun refreshSessionToken(): Result<String> = Result.success("refreshed-token")

        override suspend fun fetchWatchHistory(limit: Int): Result<List<RemoteWatchEntry>> =
            Result.success(cloudWatchHistory.take(limit))

        override suspend fun pushEpisodeProgress(
            remoteVideoId: Long,
            positionSec: Int,
            durationSec: Int,
        ): Result<Unit> {
            failAllPushesWith?.let { return Result.failure(it) }
            pushedEpisodes.add(Triple(remoteVideoId, positionSec, durationSec))
            return Result.success(Unit)
        }

        override suspend fun resolveRemoteVideoId(
            animeId: String,
            episodeNumber: String,
            translationName: String?,
            playerName: String?,
        ): Long? = resolvedVideoIds[animeId to episodeNumber]

        override suspend fun fetchUserList(userId: Long, listType: WatchListType): Result<List<AnimeItem>> {
            if (failListFetchFor == listType) {
                return Result.failure(IOException("Transient fetch failure for $listType"))
            }
            return Result.success(cloudLists[listType].orEmpty().toList())
        }

        override suspend fun setAnimeListStatus(animeId: String, listType: WatchListType?): Result<Unit> {
            failAllPushesWith?.let { return Result.failure(it) }
            for (mainType in YummySyncLogic.MAIN_LIST_TYPES) {
                cloudLists[mainType]?.removeAll { it.id == animeId }
            }
            if (listType != null && listType != WatchListType.FAVORITE) {
                cloudLists.getOrPut(listType) { mutableListOf() }.add(
                    AnimeItem(providerId = id, id = animeId, title = "Anime #$animeId"),
                )
            }
            return Result.success(Unit)
        }

        override suspend fun setFavorite(animeId: String, favorite: Boolean): Result<Unit> {
            failAllPushesWith?.let { return Result.failure(it) }
            val favs = cloudLists.getOrPut(WatchListType.FAVORITE) { mutableListOf() }
            favs.removeAll { it.id == animeId }
            if (favorite) {
                favs.add(AnimeItem(providerId = id, id = animeId, title = "Anime #$animeId"))
            }
            return Result.success(Unit)
        }
    }

    private suspend fun withSyncEnv(
        loggedIn: Boolean = true,
        block: suspend (AnimeRepository, AppDatabase, SettingsStore, FakeYummyAccountProvider) -> Unit,
    ) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val tempDir = Files.createTempDirectory("anistation-sync-test").toFile()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val dataStore = PreferenceDataStoreFactory.create(
            scope = scope,
            produceFile = { tempDir.resolve("settings.preferences_pb") },
        )
        val settingsStore = SettingsStore(dataStore)
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val fakeYummy = FakeYummyAccountProvider(settingsStore)
        val fakeLibria = FakeAnimeProvider(id = "anilibria", displayName = "AniLibria")
        val repo = AnimeRepository(
            registry = ProviderRegistry(listOf(fakeYummy, fakeLibria)),
            db = db,
            settingsStore = settingsStore,
        )
        try {
            if (loggedIn) {
                settingsStore.saveYummySession(
                    userToken = "token-123",
                    userId = 42L,
                    nickname = "TestUser",
                    avatarUrl = "",
                )
            }
            block(repo, db, settingsStore, fakeYummy)
        } finally {
            db.close()
            scope.cancel()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun watchingPlannedAnimeAutomaticallyPromotesToWatchingAndSyncsToYummy() = runBlocking {
        withSyncEnv { repo, db, _, fakeYummy ->
            val anime = AnimeItem(providerId = "yummy", id = "1001", title = "Фрирен")
            val ep1 = EpisodeSource(
                id = "ep1",
                numberSort = 1.0,
                numberLabel = "1",
                durationSec = 1440,
                remoteVideoId = 5001L,
                translationName = "AniLibria",
                playerName = "Kodik",
            )

            // User adds anime to PLANNED
            repo.setAnimeListStatus(anime, WatchListType.PLANNED)
            repo.flushPendingYummySync()
            assertEquals(WatchListType.PLANNED.name, db.libraryDao().getEntry("yummy:1001")?.listType)
            assertTrue(fakeYummy.cloudLists[WatchListType.PLANNED]!!.any { it.id == "1001" })

            // Playback starts and triggers a local tick (even with pushCloud = false!)
            repo.saveWatchProgress(
                anime = anime,
                episode = ep1,
                positionMs = 15_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
            )

            // Local status must immediately become WATCHING
            assertEquals(
                WatchListType.WATCHING.name,
                db.libraryDao().getEntry("yummy:1001")?.listType,
            )

            // And the pending outbox flush must move it to WATCHING on YummyAnime too!
            repo.flushPendingYummySync()
            assertFalse(fakeYummy.cloudLists[WatchListType.PLANNED]!!.any { it.id == "1001" })
            assertTrue(fakeYummy.cloudLists[WatchListType.WATCHING]!!.any { it.id == "1001" })
        }
    }

    @Test
    fun watchingCompletedAnimeDoesNotRevertStatusToWatching() = runBlocking {
        withSyncEnv { repo, db, _, _ ->
            val anime = AnimeItem(providerId = "yummy", id = "1002", title = "Код Гиас")
            val ep1 = EpisodeSource(id = "ep1", numberSort = 1.0, numberLabel = "1", durationSec = 1440)
            repo.setAnimeListStatus(anime, WatchListType.COMPLETED)

            repo.saveWatchProgress(
                anime = anime,
                episode = ep1,
                positionMs = 60_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
            )

            assertEquals(
                WatchListType.COMPLETED.name,
                db.libraryDao().getEntry("yummy:1002")?.listType,
            )
        }
    }

    @Test
    fun markEpisodesWatchedUpToPromotesPlannedToWatchingAndPushesEpisodesToYummy() = runBlocking {
        withSyncEnv { repo, db, _, fakeYummy ->
            val anime = AnimeItem(providerId = "yummy", id = "1003", title = "Блич")
            val episodes = (1..5).map { n ->
                EpisodeSource(
                    id = "ep$n",
                    numberSort = n.toDouble(),
                    numberLabel = n.toString(),
                    durationSec = 1440,
                    remoteVideoId = 9000L + n,
                    translationName = "AniDUB",
                    playerName = "Kodik",
                )
            }
            repo.setAnimeListStatus(anime, WatchListType.PLANNED)
            repo.flushPendingYummySync()

            repo.markEpisodesWatchedUpTo(anime, episodes, upToNumberSort = 4.0)
            repo.flushPendingYummySync()

            assertEquals(WatchListType.WATCHING.name, db.libraryDao().getEntry("yummy:1003")?.listType)
            assertTrue(fakeYummy.cloudLists[WatchListType.WATCHING]!!.any { it.id == "1003" })
            val pushedVideoIds = fakeYummy.pushedEpisodes.map { it.first }.toSet()
            assertEquals(setOf(9001L, 9002L, 9003L), pushedVideoIds)
        }
    }

    @Test
    fun bidirectionalSyncPreservesBothMainListAndFavoriteAndPushesLocalOnlyEntries() = runBlocking {
        withSyncEnv(loggedIn = false) { repo, db, settingsStore, fakeYummy ->
            // Before logging in, user added a local-only anime to PLANNED + FAVORITE and watched ep 2
            val localOnly = AnimeItem(providerId = "yummy", id = "2001", title = "Локальный тайтл")
            repo.setAnimeListStatus(localOnly, WatchListType.PLANNED)
            repo.toggleFavorite(localOnly)
            repo.saveWatchProgress(
                anime = localOnly,
                episode = EpisodeSource(
                    id = "v2",
                    numberSort = 2.0,
                    numberLabel = "2",
                    durationSec = 1440,
                    remoteVideoId = 20012L,
                ),
                positionMs = 400_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
            )
            // Note: watching localOnly promoted it from PLANNED -> WATCHING!
            assertEquals(WatchListType.WATCHING.name, db.libraryDao().getEntry("yummy:2001")?.listType)

            // Cloud has another anime that is BOTH in COMPLETED and in FAVORITE
            val cloudBoth = AnimeItem(providerId = "yummy", id = "3001", title = "Облачный шедевр")
            val cloudFavOnly = AnimeItem(providerId = "yummy", id = "3002", title = "Только избранное")
            fakeYummy.cloudLists[WatchListType.COMPLETED]!!.add(cloudBoth)
            fakeYummy.cloudLists[WatchListType.FAVORITE]!!.add(cloudBoth)
            fakeYummy.cloudLists[WatchListType.FAVORITE]!!.add(cloudFavOnly)

            // User connects Yummy account and syncs
            settingsStore.saveYummySession(
                userToken = "token-new",
                userId = 77L,
                nickname = "SyncedUser",
                avatarUrl = "",
            )
            val syncRes = repo.syncYummyCloudData(nowMs = 1_700_000_000_000L)
            assertTrue(syncRes.isSuccess)

            // 1. Cloud anime in COMPLETED + FAVORITE must keep BOTH (not be overwritten to FAVORITE!)
            val pulledBoth = db.libraryDao().getEntry("yummy:3001")
            assertNotNull(pulledBoth)
            assertEquals(WatchListType.COMPLETED.name, pulledBoth!!.listType)
            assertTrue(pulledBoth.isFavorite)

            // 2. Cloud anime ONLY in FAVORITE has listType = FAVORITE and isFavorite = true
            val pulledFavOnly = db.libraryDao().getEntry("yummy:3002")
            assertNotNull(pulledFavOnly)
            assertEquals(WatchListType.FAVORITE.name, pulledFavOnly!!.listType)
            assertTrue(pulledFavOnly.isFavorite)

            // 3. Local-only anime was PUSHED up to Yummy (list, favorite, AND watch progress!)
            assertTrue(fakeYummy.cloudLists[WatchListType.WATCHING]!!.any { it.id == "2001" })
            assertTrue(fakeYummy.cloudLists[WatchListType.FAVORITE]!!.any { it.id == "2001" })
            assertTrue(fakeYummy.pushedEpisodes.any { it.first == 20012L && it.second == 400 })
        }
    }

    @Test
    fun remoteDeletionsPropagateLocallyViaSnapshotWhilePartialFetchErrorsAreSafe() = runBlocking {
        withSyncEnv { repo, db, _, fakeYummy ->
            val animeBoth = AnimeItem(providerId = "yummy", id = "4001", title = "В списке и избранном")
            val animeRemoveAll = AnimeItem(providerId = "yummy", id = "4002", title = "Будет удалён на сайте")
            val animePlanned = AnimeItem(providerId = "yummy", id = "4003", title = "Защищён при ошибке сети")
            fakeYummy.cloudLists[WatchListType.WATCHING]!!.add(animeBoth)
            fakeYummy.cloudLists[WatchListType.FAVORITE]!!.add(animeBoth)
            fakeYummy.cloudLists[WatchListType.DROPPED]!!.add(animeRemoveAll)
            fakeYummy.cloudLists[WatchListType.PLANNED]!!.add(animePlanned)

            // Sync #1 establishes snapshot
            assertTrue(repo.syncYummyCloudData(nowMs = 1_700_000_000_000L).isSuccess)
            assertNotNull(db.libraryDao().getEntry("yummy:4001"))
            assertNotNull(db.libraryDao().getEntry("yummy:4002"))
            assertNotNull(db.libraryDao().getEntry("yummy:4003"))

            // On the Yummy website:
            // - 4001 is unfavorited (stays in WATCHING)
            // - 4002 is removed completely from DROPPED
            fakeYummy.cloudLists[WatchListType.FAVORITE]!!.removeAll { it.id == "4001" }
            fakeYummy.cloudLists[WatchListType.DROPPED]!!.removeAll { it.id == "4002" }
            // Simulate transient fetch failure for PLANNED list during Sync #2
            fakeYummy.failListFetchFor = WatchListType.PLANNED

            assertTrue(repo.syncYummyCloudData(nowMs = 1_700_000_060_000L).isSuccess)

            // 4001: favorite cleared, WATCHING preserved
            val afterPartial4001 = db.libraryDao().getEntry("yummy:4001")
            assertEquals(WatchListType.WATCHING.name, afterPartial4001?.listType)
            assertFalse(afterPartial4001!!.isFavorite)
            // 4002 & 4003: because main list fetch was incomplete (PLANNED failed), main-list deletions are deferred safely!
            assertNotNull(db.libraryDao().getEntry("yummy:4002"))
            assertNotNull(db.libraryDao().getEntry("yummy:4003"))

            // Now network recovers -> Sync #3 fetches all lists cleanly
            fakeYummy.failListFetchFor = null
            assertTrue(repo.syncYummyCloudData(nowMs = 1_700_000_120_000L).isSuccess)

            // 4002 is now deleted locally, while 4003 remains intact
            assertNull(db.libraryDao().getEntry("yummy:4002"))
            assertNotNull(db.libraryDao().getEntry("yummy:4003"))
        }
    }

    @Test
    fun offlineLocalEditsStayProtectedFromStaleCloudPullAndFlushWhenNetworkReturns() = runBlocking {
        withSyncEnv { repo, db, _, fakeYummy ->
            val anime = AnimeItem(providerId = "yummy", id = "5001", title = "Ван-Пис")
            fakeYummy.cloudLists[WatchListType.WATCHING]!!.add(anime)
            assertTrue(repo.syncYummyCloudData(nowMs = 1_700_000_000_000L).isSuccess)

            // Simulate offline network while user changes status locally to COMPLETED
            fakeYummy.failAllPushesWith = IOException("No internet")
            repo.setAnimeListStatus(anime, WatchListType.COMPLETED)
            repo.flushPendingYummySync()

            // Pending op must remain in outbox
            assertEquals(1, db.yummySyncDao().getPendingCountForProfile("default"))

            // Sync while pushes still fail must NOT overwrite local COMPLETED with stale cloud WATCHING
            assertTrue(repo.syncYummyCloudData(nowMs = 1_700_000_060_000L).isSuccess)
            assertEquals(WatchListType.COMPLETED.name, db.libraryDao().getEntry("yummy:5001")?.listType)

            // Network returns -> next sync flushes outbox and updates cloud to COMPLETED
            fakeYummy.failAllPushesWith = null
            assertTrue(repo.syncYummyCloudData(nowMs = 1_700_000_120_000L).isSuccess)
            assertEquals(0, db.yummySyncDao().getPendingCountForProfile("default"))
            assertTrue(fakeYummy.cloudLists[WatchListType.COMPLETED]!!.any { it.id == "5001" })
            assertFalse(fakeYummy.cloudLists[WatchListType.WATCHING]!!.any { it.id == "5001" })
        }
    }

    @Test
    fun nonYummyPlayerEpisodeProgressResolvesYummyVideoIdAndPushesToCloud() = runBlocking {
        withSyncEnv { repo, _, _, fakeYummy ->
            val libriaAnime = AnimeItem(
                providerId = "anilibria",
                id = "frieren",
                title = "Фрирен",
                shikimoriId = 52991,
            )
            fakeYummy.externalLookupMatches[52991] = AnimeItem(
                providerId = "yummy",
                id = "7777",
                title = "Фрирен",
                shikimoriId = 52991,
            )
            fakeYummy.resolvedVideoIds["7777" to "4"] = 88884L

            val libriaEp = EpisodeSource(
                id = "libria_4",
                numberSort = 4.0,
                numberLabel = "4",
                durationSec = 1440,
                remoteVideoId = null, // Direct AniLibria HLS has no Yummy remoteVideoId
                translationName = "AniLibria",
                playerName = "AniLibria HLS",
            )

            repo.saveWatchProgress(
                anime = libriaAnime,
                episode = libriaEp,
                positionMs = 600_000L,
                durationMs = 1_440_000L,
                pushCloud = true,
            )
            repo.flushPendingYummySync()

            assertTrue(
                "Cross-provider episode progress must resolve Yummy video_id and push to cloud",
                fakeYummy.pushedEpisodes.any { it.first == 88884L && it.second == 600 && it.third == 1440 },
            )
        }
    }

    @Test
    fun authExpiryPreservesPendingOutboxAndRecordsErrorMessage() = runBlocking {
        withSyncEnv { repo, db, settingsStore, fakeYummy ->
            val anime = AnimeItem(providerId = "yummy", id = "6001", title = "Наруто")
            fakeYummy.failAllPushesWith = YummyAuthExpiredException("Сессия YummyAnime истекла — войдите снова")

            repo.setAnimeListStatus(anime, WatchListType.WATCHING)
            repo.flushPendingYummySync()

            assertEquals(1, db.yummySyncDao().getPendingCountForProfile("default"))
            assertTrue(settingsStore.current().yummyLastSyncError.contains("истекла", ignoreCase = true))

            val syncRes = repo.syncYummyCloudData(nowMs = 1_700_000_000_000L)
            assertTrue(syncRes.isFailure)
            assertEquals(1, db.yummySyncDao().getPendingCountForProfile("default"))
        }
    }

    @Test
    fun toggleFavoriteOnUnlistedAnimeUsesFavoriteListAndDeletesCleanlyWhenUnfavorited() = runBlocking {
        withSyncEnv(loggedIn = false) { repo, db, _, _ ->
            val anime = AnimeItem(providerId = "yummy", id = "7001", title = "Атака титанов")
            val added = repo.toggleFavorite(anime)
            assertTrue(added)

            val entry = db.libraryDao().getEntry("yummy:7001")
            assertNotNull(entry)
            assertEquals(WatchListType.FAVORITE.name, entry!!.listType)
            assertTrue(entry.isFavorite)

            val removed = repo.toggleFavorite(anime)
            assertFalse(removed)
            assertNull(db.libraryDao().getEntry("yummy:7001"))
        }
    }

    @Test
    fun autoSyncSchedulingRespectsStartupCooldownAndToggle() = runBlocking {
        withSyncEnv { repo, _, settingsStore, _ ->
            val t0 = 1_700_000_000_000L
            // Startup sync runs immediately
            val first = repo.syncYummyIfDue(nowMs = t0)
            assertNotNull(first)
            assertTrue(first!!.isSuccess)

            // 1 minute later with no pending ops -> skipped by throttle
            assertNull(repo.syncYummyIfDue(nowMs = t0 + 60_000L))

            // 11 minutes later -> runs again
            val second = repo.syncYummyIfDue(nowMs = t0 + 11L * 60L * 1000L)
            assertNotNull(second)

            // When disabled -> skipped even after an hour
            settingsStore.setYummyAutoSyncEnabled(false)
            assertNull(repo.syncYummyIfDue(nowMs = t0 + 2L * 3600L * 1000L))
        }
    }

    @Test
    fun parseWatchHistoryReadsYummyEpTitleEndTimeAndNeverFabricatesEpisodeOne() = runBlocking {
        withSyncEnv(loggedIn = false) { _, _, settingsStore, _ ->
            val provider = YummyAnimeProvider(settingsStore = settingsStore)
            val rawJson = """
                [
                  {
                    "anime_id": 555,
                    "title": "Ван-Пис",
                    "video_id": 999164,
                    "ep_title": "164 серия",
                    "end_time": 1120,
                    "duration": 1440,
                    "date": 1735640000
                  },
                  {
                    "anime_id": 777,
                    "title": "Тайтл со скриншотом",
                    "video_id": 777012,
                    "end_time": 1400,
                    "duration": 1440,
                    "date": 1735640100,
                    "screenshot": { "episode": "12" }
                  },
                  {
                    "anime_id": 888,
                    "title": "Битая запись без серии",
                    "video_id": 888001,
                    "duration": 1440
                  }
                ]
            """.trimIndent()
            val parsed = provider.parseWatchHistoryArray(
                com.anistation.tv.data.remote.NetworkHelper.json.parseToJsonElement(rawJson),
            )
            assertEquals(2, parsed.size)
            assertEquals("555", parsed[0].animeId)
            assertEquals("164", parsed[0].episodeNumber)
            assertEquals(164.0, parsed[0].episodeSort, 0.001)
            assertEquals(1120, parsed[0].positionSec)
            assertEquals(1_735_640_000_000L, parsed[0].updatedAtMs)

            assertEquals("777", parsed[1].animeId)
            assertEquals("12", parsed[1].episodeNumber)
            assertEquals(1400, parsed[1].positionSec)
        }
    }

    @Test
    fun cloudPullNeverRegressesHigherEpisodeOrCompletedSeriesAndRepairRestoresCorruptedStates() = runBlocking {
        withSyncEnv { repo, db, _, fakeYummy ->
            // 1. User has One Piece on ep 164 (in progress) and Kaiju No. 8 completed (12/12)
            val onePiece = AnimeItem(providerId = "yummy", id = "op1", title = "Ван-Пис", episodesAired = 1100)
            val kaiju = AnimeItem(providerId = "yummy", id = "kaiju8", title = "Кайдзю №8", episodesAired = 12)
            repo.saveWatchProgress(
                anime = onePiece,
                episode = EpisodeSource(id = "op164", numberSort = 164.0, numberLabel = "164", durationSec = 1440),
                positionMs = 700_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
                totalEpisodesHint = 1100,
                hasNextEpisodeHint = true,
            )
            repo.saveWatchProgress(
                anime = kaiju,
                episode = EpisodeSource(id = "k12", numberSort = 12.0, numberLabel = "12", durationSec = 1440),
                positionMs = 1_400_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
                totalEpisodesHint = 12,
                hasNextEpisodeHint = false,
            )

            // 2. Cloud returns a stale/lower episode 1 with a newer timestamp -> MUST NOT regress either title!
            val futureTs = System.currentTimeMillis() + 60_000L
            fakeYummy.cloudWatchHistory.add(
                RemoteWatchEntry(
                    providerId = "yummy",
                    animeId = "op1",
                    animeTitle = "Ван-Пис",
                    posterUrl = "",
                    episodeNumber = "1",
                    episodeSort = 1.0,
                    remoteVideoId = 1L,
                    translationName = "",
                    playerName = "",
                    positionSec = 0,
                    durationSec = 1440,
                    updatedAtMs = futureTs,
                ),
            )
            fakeYummy.cloudWatchHistory.add(
                RemoteWatchEntry(
                    providerId = "yummy",
                    animeId = "kaiju8",
                    animeTitle = "Кайдзю №8",
                    posterUrl = "",
                    episodeNumber = "1",
                    episodeSort = 1.0,
                    remoteVideoId = 2L,
                    translationName = "",
                    playerName = "",
                    positionSec = 0,
                    durationSec = 1440,
                    updatedAtMs = futureTs,
                ),
            )
            assertTrue(repo.syncYummyCloudData().isSuccess)

            val opAfterPull = db.watchHistoryDao().getAnimeWatchState("yummy:op1")!!
            assertEquals("164", opAfterPull.lastEpisodeNumber)
            assertEquals(700_000L, opAfterPull.positionMs)

            val kaijuAfterPull = db.watchHistoryDao().getAnimeWatchState("yummy:kaiju8")!!
            assertEquals("12", kaijuAfterPull.lastEpisodeNumber)
            assertTrue(kaijuAfterPull.isSeriesCompleted)

            // 3. Simulate DB already corrupted by v1.15.0 (anime_watch_state overwritten to ep 1 / 0:00, episode_progress intact)
            db.watchHistoryDao().upsertAnimeWatchState(
                opAfterPull.copy(
                    lastEpisodeId = "1",
                    lastEpisodeNumber = "1",
                    lastEpisodeSort = 1.0,
                    positionMs = 0L,
                    isCompleted = false,
                    isSeriesCompleted = false,
                ),
            )
            db.watchHistoryDao().upsertAnimeWatchState(
                kaijuAfterPull.copy(
                    lastEpisodeId = "1",
                    lastEpisodeNumber = "1",
                    lastEpisodeSort = 1.0,
                    positionMs = 0L,
                    isCompleted = false,
                    isSeriesCompleted = false,
                ),
            )

            // Self-healing repair must restore BOTH One Piece (ep 164 @ 700s) and Kaiju No. 8 (completed ep 12)!
            val repaired = repo.repairRegressedWatchStates()
            assertEquals(2, repaired)

            val opRestored = db.watchHistoryDao().getAnimeWatchState("yummy:op1")!!
            assertEquals("164", opRestored.lastEpisodeNumber)
            assertEquals(700_000L, opRestored.positionMs)
            assertFalse(opRestored.isSeriesCompleted)

            val kaijuRestored = db.watchHistoryDao().getAnimeWatchState("yummy:kaiju8")!!
            assertEquals("12", kaijuRestored.lastEpisodeNumber)
            assertTrue(kaijuRestored.isCompleted)
            assertTrue(kaijuRestored.isSeriesCompleted)
        }
    }

    @Test
    fun watchListTypeYummyIdsMatchLiveApiMapping() {
        assertEquals(0, WatchListType.WATCHING.yummyListId)
        assertEquals(1, WatchListType.PLANNED.yummyListId)
        assertEquals(2, WatchListType.COMPLETED.yummyListId)
        assertEquals(3, WatchListType.DROPPED.yummyListId)
        assertEquals(4, WatchListType.FAVORITE.yummyListId)
        assertEquals(5, WatchListType.ON_HOLD.yummyListId)
    }
}
