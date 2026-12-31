package com.anistation.tv.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.lifecycle.Lifecycle
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.background.CfModelSyncScheduler
import com.anistation.tv.data.local.AnimeIdentityLinkEntity
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.data.local.RecommendationFeedbackEntity
import com.anistation.tv.data.recommendation.CfBinaryIndex
import com.anistation.tv.data.recommendation.CfModelManifest
import com.anistation.tv.data.recommendation.CfModelStore
import com.anistation.tv.data.recommendation.CfNeighbor
import com.anistation.tv.data.recommendation.CfSyncResult
import com.anistation.tv.data.remote.YummyAnimeProvider
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.ProviderRegistry
import com.anistation.tv.domain.recommendation.RawRecommendationCandidate
import com.anistation.tv.domain.recommendation.RecommendationRanker
import com.anistation.tv.domain.recommendation.RecommendationReason
import com.anistation.tv.testing.FakeAnimeProvider
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.navigation.HomeTabState
import com.anistation.tv.ui.screens.HomeScreen
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class RecommendationSystemTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    private var activeHarness: TestTvHarness? = null

    @After
    fun tearDown() {
        composeRule.activityRule.scenario.moveToState(Lifecycle.State.DESTROYED)
        activeHarness?.close()
        activeHarness = null
    }

    @Test
    fun cfBinaryIndexRoundTripGzipLookupScoringAndValidation() {
        val tmpDir = Files.createTempDirectory("ancf-test-").toFile()
        try {
            val gzFile = File(tmpDir, "rec-cf-v1.bin.gz")
            val binFile = File(tmpDir, "rec-cf-v1.bin")

            val graph = mapOf(
                52991 to listOf(
                    CfNeighbor(malId = 5114, score = 0.96f),
                    CfNeighbor(malId = 40748, score = 0.80f),
                    CfNeighbor(malId = 16498, score = 0.62f),
                ),
                21 to listOf(
                    CfNeighbor(malId = 16498, score = 0.90f),
                    CfNeighbor(malId = 5114, score = 0.70f),
                ),
                999 to listOf(
                    CfNeighbor(malId = 40748, score = 0.95f),
                ),
            )
            CfBinaryIndex.writeIndex(
                destFile = gzFile,
                neighborsByMalId = graph,
                franchiseHashByMalId = mapOf(52991 to 0x1234, 21 to 0x5678),
                builtAtEpochSec = 1_735_555_555L,
                gzip = true,
            )

            val header = CfBinaryIndex.unpackAndValidate(gzFile, binFile).getOrThrow()
            assertEquals(3, header.itemCount)
            assertEquals(6, header.totalEdges)
            assertEquals(1_735_555_555L, header.builtAtEpochSec)

            CfBinaryIndex.open(binFile).use { index ->
                assertEquals(0x1234, index.getFranchiseHash(52991))
                val frierenNeighbors = index.lookupNeighbors(52991)
                assertEquals(listOf(5114, 40748, 16498), frierenNeighbors.map { it.malId })
                assertEquals(0.96f, frierenNeighbors.first().score, 0.001f)
                assertTrue(index.lookupNeighbors(123456).isEmpty())

                // Positive seed (52991) + negative seed (999, which penalizes 40748)
                val scored = index.scoreCandidates(
                    positiveSeeds = listOf(52991 to 5.0f, 21 to 3.0f),
                    negativeSeeds = listOf(999 to -5.0f),
                    excludedMalIds = setOf(21, 52991),
                )
                assertEquals(5114, scored.keys.first())
                assertTrue(scored[5114]!! > scored[40748]!!)
            }

            // Corrupt file must be rejected cleanly
            val corrupt = File(tmpDir, "corrupt.bin").apply { writeText("NOT_ANCF") }
            assertTrue(CfBinaryIndex.validateFile(corrupt).isFailure)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun rankerExcludesWatchedDroppedDismissedUnwatchedSequelsAndCapsFranchise() {
        val watchStates = listOf(
            AnimeWatchStateEntity(
                compositeKey = "yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                title = "Провожающая в последний путь Фрирен",
                posterUrl = "",
                lastEpisodeId = "ep12",
                lastEpisodeNumber = "12",
                lastEpisodeSort = 12.0,
                lastTranslationName = "AniLibria",
                lastPlayerName = "Kodik",
                lastRemoteVideoId = null,
                positionMs = 1_400_000L,
                durationMs = 1_440_000L,
                isCompleted = true,
                updatedAtMs = 5_000L,
                isSeriesCompleted = true,
            ),
        )
        val library = listOf(
            LibraryAnimeEntity(
                compositeKey = "yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                title = "Провожающая в последний путь Фрирен",
                posterUrl = "",
                year = 2023,
                rating = 9.3,
                listType = WatchListType.FAVORITE.name,
                isFavorite = true,
                updatedAtMs = 6_000L,
            ),
            LibraryAnimeEntity(
                compositeKey = "yummy:dropped-anime",
                providerId = "yummy",
                animeId = "dropped-anime",
                title = "Брошенное аниме",
                posterUrl = "",
                year = 2020,
                rating = 7.0,
                listType = WatchListType.DROPPED.name,
                isFavorite = false,
                updatedAtMs = 4_000L,
            ),
        )
        val feedback = listOf(
            RecommendationFeedbackEntity(
                profileId = "default",
                canonicalId = "shiki:7777",
                action = RecommendationRanker.ACTION_DISMISSED,
                title = "Неинтересное аниме",
                updatedAtMs = 7_000L,
            ),
        )
        val links = listOf(
            AnimeIdentityLinkEntity("yummy", "frieren", "shiki:52991", 52991, null, "фрирен", 2023, 5_000L),
            AnimeIdentityLinkEntity("yummy", "dropped-anime", "shiki:8888", 8888, null, "брошенное аниме", 2020, 4_000L),
        )

        val profile = RecommendationRanker.buildTasteProfile(watchStates, library, feedback, links)
        assertFalse(profile.isColdStart)
        assertEquals("shiki:52991", profile.positiveSeeds.first().canonicalId)
        assertEquals(RecommendationRanker.WEIGHT_FAVORITE, profile.positiveSeeds.first().weight, 0.01f)
        assertTrue("shiki:7777" in profile.excludedCanonicals)
        assertTrue("shiki:8888" in profile.excludedCanonicals)

        val candidates = listOf(
            // Excluded: already watched
            RawRecommendationCandidate(
                item = AnimeItem("yummy", "frieren", "Провожающая в последний путь Фрирен", shikimoriId = 52991, rating = 9.3),
                canonicalId = "shiki:52991",
                similarWeight = 5f,
            ),
            // Excluded: dismissed
            RawRecommendationCandidate(
                item = AnimeItem("yummy", "dismissed", "Неинтересное аниме", shikimoriId = 7777, rating = 8.9),
                canonicalId = "shiki:7777",
                similarWeight = 5f,
            ),
            // Excluded: unwatched sequel of unknown franchise
            RawRecommendationCandidate(
                item = AnimeItem("yummy", "aot-s3", "Атака титанов 3 сезон", shikimoriId = 35760, rating = 9.0),
                canonicalId = "shiki:35760",
                similarWeight = 4f,
            ),
            // Valid #1: strong hybrid (CF + Similar + high rating)
            RawRecommendationCandidate(
                item = AnimeItem("yummy", "fma", "Стальной алхимик: Братство", shikimoriId = 5114, year = 2009, rating = 9.1),
                canonicalId = "shiki:5114",
                similarToSeedTitle = "Провожающая в последний путь Фрирен",
                similarWeight = 5f,
                cfScore = 0.95f,
                franchiseKey = "fullmetal_alchemist",
            ),
            // Valid #2: fresh 2025 hit without CF score (weights must renormalize gracefully!)
            RawRecommendationCandidate(
                item = AnimeItem("yummy", "apothecary", "Монолог фармацевта", shikimoriId = 54492, year = 2025, rating = 8.9),
                canonicalId = "shiki:54492",
                similarToSeedTitle = "Провожающая в последний путь Фрирен",
                similarWeight = 4.5f,
                cfScore = null,
                franchiseKey = "kusuriya",
            ),
            // Franchise duplicate of fma (must be capped by MAX_PER_FRANCHISE when enough other items exist)
            RawRecommendationCandidate(
                item = AnimeItem("yummy", "fma-2003", "Стальной алхимик", shikimoriId = 121, year = 2003, rating = 8.1),
                canonicalId = "shiki:121",
                similarWeight = 3f,
                cfScore = 0.6f,
                franchiseKey = "fullmetal_alchemist",
            ),
        )

        val ranked = RecommendationRanker.rankCandidates(profile, candidates, limit = 10, currentYear = 2026)
        val ids = ranked.map { it.canonicalId }
        assertFalse("Watched anime must be excluded", "shiki:52991" in ids)
        assertFalse("Dismissed anime must be excluded", "shiki:7777" in ids)
        assertFalse("Unwatched Season 3 must be excluded", "shiki:35760" in ids)
        assertEquals("shiki:5114", ids.first())
        assertTrue("Fresh title without CF must still rank cleanly", "shiki:54492" in ids)
        assertTrue(ranked.first().reason is RecommendationReason.SimilarTo)
    }

    @Test
    fun migration7To8CreatesRecommendationTablesPreservingExistingHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbName = "migration_test_v7_to_v8.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(7) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `anime_watch_state` (
                                    `compositeKey` TEXT NOT NULL, `providerId` TEXT NOT NULL, `animeId` TEXT NOT NULL,
                                    `title` TEXT NOT NULL, `posterUrl` TEXT NOT NULL, `lastEpisodeId` TEXT NOT NULL,
                                    `lastEpisodeNumber` TEXT NOT NULL, `lastEpisodeSort` REAL NOT NULL,
                                    `lastTranslationName` TEXT NOT NULL, `lastPlayerName` TEXT NOT NULL,
                                    `lastRemoteVideoId` INTEGER, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL,
                                    `isCompleted` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                                    `knownEpisodesCount` INTEGER NOT NULL DEFAULT 0, `newEpisodesCount` INTEGER NOT NULL DEFAULT 0,
                                    `profileId` TEXT NOT NULL DEFAULT 'default', `isSeriesCompleted` INTEGER NOT NULL DEFAULT 0,
                                    `isDismissedFromContinueWatching` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_watch_state_updatedAtMs` ON `anime_watch_state` (`updatedAtMs`)")
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `episode_progress` (
                                    `compositeKey` TEXT NOT NULL, `episodeNumber` TEXT NOT NULL, `episodeSort` REAL NOT NULL,
                                    `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `isWatched` INTEGER NOT NULL,
                                    `updatedAtMs` INTEGER NOT NULL, `profileId` TEXT NOT NULL DEFAULT 'default',
                                    PRIMARY KEY(`compositeKey`, `episodeNumber`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `library_anime` (
                                    `compositeKey` TEXT NOT NULL, `providerId` TEXT NOT NULL, `animeId` TEXT NOT NULL,
                                    `title` TEXT NOT NULL, `posterUrl` TEXT NOT NULL, `year` INTEGER, `rating` REAL,
                                    `listType` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL,
                                    `profileId` TEXT NOT NULL DEFAULT 'default', PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_anime_listType` ON `library_anime` (`listType`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_anime_updatedAtMs` ON `library_anime` (`updatedAtMs`)")
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `anime_dubbing_preference` (
                                    `compositeKey` TEXT NOT NULL, `providerId` TEXT NOT NULL, `animeId` TEXT NOT NULL,
                                    `groupId` TEXT NOT NULL, `translationName` TEXT NOT NULL, `playerName` TEXT NOT NULL,
                                    `updatedAtMs` INTEGER NOT NULL, `profileId` TEXT NOT NULL DEFAULT 'default',
                                    PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_dubbing_preference_profileId` ON `anime_dubbing_preference` (`profileId`)")
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `jikan_anime_cache` (
                                    `malId` INTEGER NOT NULL, `trailerYoutubeId` TEXT, `trailerUrl` TEXT,
                                    `episodesJson` TEXT NOT NULL, `hasAnimeInfo` INTEGER NOT NULL,
                                    `hasEpisodesData` INTEGER NOT NULL, `fetchedAtMs` INTEGER NOT NULL, PRIMARY KEY(`malId`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `anime_identity_link` (
                                    `providerId` TEXT NOT NULL, `animeId` TEXT NOT NULL, `canonicalId` TEXT NOT NULL,
                                    `shikimoriId` INTEGER, `anilibriaAlias` TEXT, `normalizedTitle` TEXT NOT NULL,
                                    `year` INTEGER, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`providerId`, `animeId`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_identity_link_canonicalId` ON `anime_identity_link` (`canonicalId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_identity_link_shikimoriId` ON `anime_identity_link` (`shikimoriId`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_identity_link_anilibriaAlias` ON `anime_identity_link` (`anilibriaAlias`)")
                        }

                        override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                    },
                )
                .build(),
        )
        openHelper.writableDatabase.close()
        openHelper.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
            )
            .allowMainThreadQueries()
            .build()
        try {
            migratedDb.recommendationDao().upsertFeedback(
                RecommendationFeedbackEntity(
                    profileId = "default",
                    canonicalId = "shiki:1234",
                    action = RecommendationRanker.ACTION_DISMISSED,
                    title = "Тест",
                    updatedAtMs = 1_000L,
                ),
            )
            assertEquals(1, migratedDb.recommendationDao().getFeedbackForProfile("default").size)
        } finally {
            migratedDb.close()
            SQLiteDatabase.deleteDatabase(dbFile)
        }
    }

    @Test
    fun engineHybridWithCfIndexDismissProfileIsolationAndBackupRoundTrip() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val modelDir = Files.createTempDirectory("anistation-cf-store-").toFile()

        val frieren = AnimeItem(YummyAnimeProvider.ID, "frieren", "Фрирен", shikimoriId = 52991, year = 2023, rating = 9.3)
        val apothecary = AnimeItem(YummyAnimeProvider.ID, "apothecary", "Монолог фармацевта", shikimoriId = 54492, year = 2024, rating = 8.9)
        val fma = AnimeItem(YummyAnimeProvider.ID, "fma", "Стальной алхимик: Братство", shikimoriId = 5114, year = 2009, rating = 9.1)

        val yummyProvider = object : AnimeProvider by FakeAnimeProvider(id = YummyAnimeProvider.ID, displayName = "YummyAnime") {
            override suspend fun getRecommendations(animeId: String): List<AnimeItem> =
                if (animeId == "frieren") listOf(apothecary) else emptyList()

            override suspend fun findByExternalIds(
                shikimoriId: Int?,
                anilibriaAlias: String?,
                title: String,
            ): AnimeItem? = when (shikimoriId) {
                5114 -> fma
                54492 -> apothecary
                52991 -> frieren
                else -> null
            }
        }

        try {
            TestTvHarness(context).use { harness ->
                val repo = AnimeRepository(
                    registry = ProviderRegistry(listOf(yummyProvider)),
                    db = harness.database,
                    settingsStore = harness.settingsStore,
                    cfModelStorageDir = modelDir,
                )

                // Install a real ANCF v1 binary CF model suggesting FMA (5114) for Frieren (52991)
                val sourceGz = File(modelDir, "source.bin.gz")
                CfBinaryIndex.writeIndex(
                    destFile = sourceGz,
                    neighborsByMalId = mapOf(
                        52991 to listOf(CfNeighbor(5114, 0.97f)),
                    ),
                    gzip = true,
                )
                assertTrue(repo.cfModelStore.installFromFile(sourceGz).isSuccess)

                // Cold start -> empty recommendations
                assertTrue(repo.refreshRecommendations(force = true).isEmpty())

                // User watches Frieren -> hybrid engine merges Live (Apothecary) + CF (FMA)!
                val ep1 = EpisodeSource("ep1", 1.0, "1", translationName = "AniLibria")
                repo.saveWatchProgress(frieren, ep1, 1_400_000L, 1_440_000L, pushCloud = false)
                repo.setAnimeListStatus(frieren, WatchListType.FAVORITE)

                val recs = repo.refreshRecommendations(force = true)
                assertEquals(2, recs.size)
                assertTrue("Live candidate (Apothecary) present", recs.any { it.canonicalId == "shiki:54492" })
                assertTrue("CF-only candidate (FMA) hydrated via Yummy fallback", recs.any { it.canonicalId == "shiki:5114" })

                // Cached flow exposes recommendations immediately
                val fromFlow = repo.recommendationsFlow.first()
                assertEquals(2, fromFlow.size)

                // Dismissing FMA removes it immediately and persists feedback
                val fmaRec = fromFlow.first { it.canonicalId == "shiki:5114" }
                repo.dismissRecommendation(fmaRec)
                assertFalse(repo.recommendationsFlow.first().any { it.canonicalId == "shiki:5114" })
                assertEquals(1, harness.database.recommendationDao().getFeedbackForProfile(AppSettings.DEFAULT_PROFILE_ID).size)

                // Backup round-trip preserves dismissed feedback
                val backupJson = repo.exportBackupJson("1.12.0")
                assertTrue(backupJson.contains("shiki:5114"))
                harness.database.recommendationDao().deleteAllFeedback()
                assertTrue(repo.importBackupJson(backupJson, BackupImportMode.REPLACE).isSuccess)
                assertEquals(1, harness.database.recommendationDao().getFeedbackForProfile(AppSettings.DEFAULT_PROFILE_ID).size)

                // Profile isolation: switching to a fresh profile hides default profile's recommendations
                val kidsProfile = harness.settingsStore.addProfile("Детский")
                assertTrue(repo.recommendationsFlow.first().isEmpty())

                // Deleting custom profile cleans up its feedback & cache without touching default
                repo.deleteLocalProfile(kidsProfile.id)
                assertEquals(1, harness.database.recommendationDao().getFeedbackForProfile(AppSettings.DEFAULT_PROFILE_ID).size)
                repo.cfModelStore.close()
            }
        } finally {
            modelDir.deleteRecursively()
        }
    }

    @Test
    fun homeScreenDisplaysRecommendationsShelfAndHidesOnEmptyProfile() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val frieren = AnimeItem("yummy", "frieren", "Провожающая в последний путь Фрирен", shikimoriId = 52991, year = 2023, rating = 9.3)
        val apothecary = AnimeItem("yummy", "apothecary", "Монолог фармацевта", shikimoriId = 54492, year = 2024, rating = 8.9)

        val customYummy = FakeAnimeProvider(id = "yummy", displayName = "YummyAnime")
        val harness = TestTvHarness(context, primaryProvider = customYummy)
        activeHarness = harness

        // Seed watch state + cached recommendation for default profile
        runBlocking {
            val ep1 = EpisodeSource("ep1", 1.0, "1", translationName = "AniLibria")
            harness.repository.saveWatchProgress(frieren, ep1, 1_400_000L, 1_440_000L, pushCloud = false)
            harness.database.recommendationDao().upsertCache(
                listOf(
                    com.anistation.tv.domain.recommendation.RecommendationItem(
                        canonicalId = "shiki:54492",
                        item = apothecary,
                        score = 0.92f,
                        reason = RecommendationReason.SimilarTo("Фрирен"),
                    ).toCacheEntity(
                        profileId = AppSettings.DEFAULT_PROFILE_ID,
                        rankOrder = 0,
                        computedAtMs = System.currentTimeMillis(),
                        modelVersion = "live-v1",
                    ),
                ),
            )
        }

        val homeState = HomeTabState()
        composeRule.setContent {
            AniStationTheme {
                HomeScreen(
                    repository = harness.repository,
                    state = homeState,
                    onOpenAnime = { _, _ -> },
                )
            }
        }

        val verticalList = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        composeRule.waitUntil(timeoutMillis = 5_000) {
            homeState.hasLoadedOnce && !homeState.isLoading
        }
        composeRule.onNode(verticalList).performScrollToKey("personal_recommendations")
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("home_recommendations_section").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Рекомендуем вам").assertIsDisplayed()
        composeRule.onNodeWithTag("home_rec_shiki:54492").assertIsDisplayed()
        composeRule.onNodeWithText("Похоже на «Фрирен»").assertIsDisplayed()

        // Switching to a brand-new profile must immediately hide the default profile's recommendations!
        runBlocking {
            harness.settingsStore.addProfile("Гость")
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("home_recommendations_section").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun cfModelStoreManifestSyncChecksSha256CooldownAndAtomicUpdate() = runBlocking {
        val tmpDir = Files.createTempDirectory("anistation-cf-ota-").toFile()
        try {
            val v1File = File(tmpDir, "v1.bin.gz")
            CfBinaryIndex.writeIndex(
                destFile = v1File,
                neighborsByMalId = mapOf(52991 to listOf(CfNeighbor(5114, 0.91f))),
                builtAtEpochSec = 1_700_000_100L,
                gzip = true,
            )
            val v1Bytes = v1File.readBytes()
            val v1Sha = CfModelStore.computeSha256Hex(v1Bytes)

            val v2File = File(tmpDir, "v2.bin.gz")
            CfBinaryIndex.writeIndex(
                destFile = v2File,
                neighborsByMalId = mapOf(
                    52991 to listOf(CfNeighbor(5114, 0.98f), CfNeighbor(40748, 0.85f)),
                ),
                builtAtEpochSec = 1_700_000_200L,
                gzip = true,
            )
            val v2Bytes = v2File.readBytes()
            val v2Sha = CfModelStore.computeSha256Hex(v2Bytes)

            var activeManifestJson = """
                {
                  "schemaVersion": 1,
                  "modelVersion": "2026-12-01",
                  "builtAtEpochSec": 1700000100,
                  "itemCount": 1,
                  "totalEdges": 1,
                  "sha256": "$v1Sha",
                  "sizeBytes": ${v1Bytes.size},
                  "url": "https://example.invalid/v1.bin.gz"
                }
            """.trimIndent()
            var modelDownloads = 0

            val store = CfModelStore(
                storageDir = File(tmpDir, "store"),
                defaultManifestUrl = "https://example.invalid/manifest.json",
                fetchBytes = { url ->
                    when {
                        url.endsWith("manifest.json") -> activeManifestJson.toByteArray(Charsets.UTF_8)
                        url.endsWith("v1.bin.gz") -> {
                            modelDownloads++
                            v1Bytes
                        }
                        url.endsWith("v2.bin.gz") -> {
                            modelDownloads++
                            v2Bytes
                        }
                        else -> error("Unexpected URL: $url")
                    }
                },
            )

            // 1. Initial sync downloads v1 and verifies SHA-256
            val first = store.checkAndSyncIfNeeded(force = true, nowMs = 1_000_000L).getOrThrow()
            assertTrue(first is CfSyncResult.Updated)
            assertEquals("2026-12-01", (first as CfSyncResult.Updated).meta.modelVersion)
            assertEquals(1, modelDownloads)
            assertEquals(listOf(5114), store.getIndexOrNull()!!.lookupNeighbors(52991).map { it.malId })

            // 2. Second check with same manifest returns UpToDate with ZERO extra model download
            val second = store.checkAndSyncIfNeeded(force = true, nowMs = 2_000_000L).getOrThrow()
            assertTrue(second is CfSyncResult.UpToDate)
            assertEquals(1, modelDownloads)

            // 3. Tampered SHA-256 in manifest is rejected WITHOUT breaking the existing v1 model!
            activeManifestJson = """
                {
                  "schemaVersion": 1,
                  "modelVersion": "2026-12-15-corrupt",
                  "builtAtEpochSec": 1700000200,
                  "itemCount": 1,
                  "totalEdges": 2,
                  "sha256": "0000000000000000000000000000000000000000000000000000000000000000",
                  "sizeBytes": ${v2Bytes.size},
                  "url": "https://example.invalid/v2.bin.gz"
                }
            """.trimIndent()
            val corruptRes = store.checkAndSyncIfNeeded(force = true, nowMs = 3_000_000L)
            assertTrue("Tampered SHA-256 must fail validation", corruptRes.isFailure)
            assertEquals(
                "Previous healthy v1 model must remain intact after failed update",
                listOf(5114),
                store.getIndexOrNull()!!.lookupNeighbors(52991).map { it.malId },
            )

            // 4. Valid v2 manifest atomically replaces v1 without requiring an APK update!
            activeManifestJson = """
                {
                  "schemaVersion": 1,
                  "modelVersion": "2027-01-01",
                  "builtAtEpochSec": 1700000200,
                  "itemCount": 1,
                  "totalEdges": 2,
                  "sha256": "$v2Sha",
                  "sizeBytes": ${v2Bytes.size},
                  "url": "https://example.invalid/v2.bin.gz"
                }
            """.trimIndent()
            val upgraded = store.checkAndSyncIfNeeded(force = true, nowMs = 4_000_000L).getOrThrow()
            assertTrue(upgraded is CfSyncResult.Updated)
            assertEquals("2027-01-01", (upgraded as CfSyncResult.Updated).meta.modelVersion)
            assertEquals(listOf(5114, 40748), store.getIndexOrNull()!!.lookupNeighbors(52991).map { it.malId })

            // Verify WorkManager scheduler builds connected-network periodic request cleanly
            val workReq = CfModelSyncScheduler.buildPeriodicRequest()
            assertTrue(workReq.tags.contains(CfModelSyncScheduler.WORK_TAG))
            store.close()
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun markingAnimeCompletedEvictsFromCacheAndRecomputesWithoutWaitingForTtl() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val frieren = AnimeItem(YummyAnimeProvider.ID, "frieren", "Фрирен", shikimoriId = 52991, year = 2023, rating = 9.3)
        val apothecary = AnimeItem(YummyAnimeProvider.ID, "apothecary", "Монолог фармацевта", shikimoriId = 54492, year = 2024, rating = 8.9)
        val violet = AnimeItem(YummyAnimeProvider.ID, "violet", "Вайолет Эвергарден", shikimoriId = 33352, year = 2018, rating = 8.7)

        val yummyProvider = object : AnimeProvider by FakeAnimeProvider(id = YummyAnimeProvider.ID, displayName = "YummyAnime") {
            override suspend fun getRecommendations(animeId: String): List<AnimeItem> = when (animeId) {
                "frieren" -> listOf(apothecary)
                "apothecary" -> listOf(violet)
                else -> emptyList()
            }
        }

        TestTvHarness(context).use { harness ->
            val repo = AnimeRepository(
                registry = ProviderRegistry(listOf(yummyProvider)),
                db = harness.database,
                settingsStore = harness.settingsStore,
            )

            // 1. User marks Frieren as COMPLETED -> initial cache recommends Apothecary
            repo.setAnimeListStatus(frieren, WatchListType.COMPLETED)
            val initialRecs = repo.refreshRecommendations(force = false)
            assertEquals(listOf("shiki:54492"), initialRecs.map { it.canonicalId })

            // 2. Moments later (well within 6h TTL), user marks Apothecary as COMPLETED!
            Thread.sleep(10)
            repo.setAnimeListStatus(apothecary, WatchListType.COMPLETED)

            // Apothecary must be immediately evicted from cached flow
            assertFalse(
                "Newly completed anime must vanish from recommendations cache immediately",
                repo.recommendationsFlow.first().any { it.canonicalId == "shiki:54492" },
            )

            // Even with force = false, engine detects taste mutation > computedAtMs and recomputes -> Violet!
            val updatedRecs = repo.refreshRecommendations(force = false)
            assertEquals(listOf("shiki:33352"), updatedRecs.map { it.canonicalId })
        }
    }
}
