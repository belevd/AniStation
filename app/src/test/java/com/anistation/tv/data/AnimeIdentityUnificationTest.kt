package com.anistation.tv.data

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppDatabase
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.CatalogSection
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.ui.screens.HomeHeroLogic
import com.anistation.tv.ui.screens.LibraryLogic
import com.anistation.tv.ui.navigation.LibraryTabSelection
import kotlinx.coroutines.flow.first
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class AnimeIdentityUnificationTest {

    @Test
    fun migration6To7CreatesIdentityTableAndBackfillsShikimoriRecords() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbName = "migration_test_v6_to_v7.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(6) {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `anime_watch_state` (
                                    `compositeKey` TEXT NOT NULL,
                                    `providerId` TEXT NOT NULL,
                                    `animeId` TEXT NOT NULL,
                                    `title` TEXT NOT NULL,
                                    `posterUrl` TEXT NOT NULL,
                                    `lastEpisodeId` TEXT NOT NULL,
                                    `lastEpisodeNumber` TEXT NOT NULL,
                                    `lastEpisodeSort` REAL NOT NULL,
                                    `lastTranslationName` TEXT NOT NULL,
                                    `lastPlayerName` TEXT NOT NULL,
                                    `lastRemoteVideoId` INTEGER,
                                    `positionMs` INTEGER NOT NULL,
                                    `durationMs` INTEGER NOT NULL,
                                    `isCompleted` INTEGER NOT NULL,
                                    `updatedAtMs` INTEGER NOT NULL,
                                    `knownEpisodesCount` INTEGER NOT NULL DEFAULT 0,
                                    `newEpisodesCount` INTEGER NOT NULL DEFAULT 0,
                                    `profileId` TEXT NOT NULL DEFAULT 'default',
                                    `isSeriesCompleted` INTEGER NOT NULL DEFAULT 0,
                                    `isDismissedFromContinueWatching` INTEGER NOT NULL DEFAULT 0,
                                    PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_watch_state_updatedAtMs` ON `anime_watch_state` (`updatedAtMs`)")
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `episode_progress` (
                                    `compositeKey` TEXT NOT NULL,
                                    `episodeNumber` TEXT NOT NULL,
                                    `episodeSort` REAL NOT NULL,
                                    `positionMs` INTEGER NOT NULL,
                                    `durationMs` INTEGER NOT NULL,
                                    `isWatched` INTEGER NOT NULL,
                                    `updatedAtMs` INTEGER NOT NULL,
                                    `profileId` TEXT NOT NULL DEFAULT 'default',
                                    PRIMARY KEY(`compositeKey`, `episodeNumber`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `library_anime` (
                                    `compositeKey` TEXT NOT NULL,
                                    `providerId` TEXT NOT NULL,
                                    `animeId` TEXT NOT NULL,
                                    `title` TEXT NOT NULL,
                                    `posterUrl` TEXT NOT NULL,
                                    `year` INTEGER,
                                    `rating` REAL,
                                    `listType` TEXT NOT NULL,
                                    `isFavorite` INTEGER NOT NULL,
                                    `updatedAtMs` INTEGER NOT NULL,
                                    `profileId` TEXT NOT NULL DEFAULT 'default',
                                    PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_anime_listType` ON `library_anime` (`listType`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_anime_updatedAtMs` ON `library_anime` (`updatedAtMs`)")
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `anime_dubbing_preference` (
                                    `compositeKey` TEXT NOT NULL,
                                    `providerId` TEXT NOT NULL,
                                    `animeId` TEXT NOT NULL,
                                    `groupId` TEXT NOT NULL,
                                    `translationName` TEXT NOT NULL,
                                    `playerName` TEXT NOT NULL,
                                    `updatedAtMs` INTEGER NOT NULL,
                                    `profileId` TEXT NOT NULL DEFAULT 'default',
                                    PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_anime_dubbing_preference_profileId` ON `anime_dubbing_preference` (`profileId`)")
                            db.execSQL(
                                """
                                CREATE TABLE IF NOT EXISTS `jikan_anime_cache` (
                                    `malId` INTEGER NOT NULL,
                                    `trailerYoutubeId` TEXT,
                                    `trailerUrl` TEXT,
                                    `episodesJson` TEXT NOT NULL,
                                    `hasAnimeInfo` INTEGER NOT NULL,
                                    `hasEpisodesData` INTEGER NOT NULL,
                                    `fetchedAtMs` INTEGER NOT NULL,
                                    PRIMARY KEY(`malId`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `anime_watch_state` VALUES (
                                    'shikimori:52991', 'shikimori', '52991', 'Фрирен', '',
                                    'ep4', '4', 4.0, 'AniLibria', 'HLS', NULL,
                                    500000, 1440000, 0, 1700000005000, 28, 0, 'default', 0, 0
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `library_anime` VALUES (
                                    'shikimori:21', 'shikimori', '21', 'Ван-Пис', '',
                                    1999, 8.9, 'WATCHING', 1, 1700000006000, 'default'
                                )
                                """.trimIndent(),
                            )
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
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8,
                AppDatabase.MIGRATION_8_9,
                AppDatabase.MIGRATION_9_10,
                AppDatabase.MIGRATION_10_11,
            )
            .allowMainThreadQueries()
            .build()

        try {
            val shikiWatchLink = migratedDb.animeIdentityDao().getLink("shikimori", "52991")
            assertNotNull("Shikimori watch state should be backfilled into anime_identity_link", shikiWatchLink)
            assertEquals("shiki:52991", shikiWatchLink!!.canonicalId)
            assertEquals(52991, shikiWatchLink.shikimoriId)

            val shikiLibLink = migratedDb.animeIdentityDao().getLink("shikimori", "21")
            assertNotNull("Shikimori library entry should be backfilled into anime_identity_link", shikiLibLink)
            assertEquals("shiki:21", shikiLibLink!!.canonicalId)
            assertEquals(21, shikiLibLink.shikimoriId)
            assertEquals(1999, shikiLibLink.year)
        } finally {
            migratedDb.close()
            SQLiteDatabase.deleteDatabase(dbFile)
        }
    }

    @Test
    fun transitiveRelinkUnifiesYummyAniLibriaAndShikimoriProgressAndLibrary() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        TestTvHarness(context).use { harness ->
            val repo = harness.repository

            // 1. User watches ep 1 on AniLibria (no shikimoriId known yet, only anilibriaAlias!)
            val libriaFrieren = AnimeItem(
                providerId = "anilibria",
                id = "9001",
                title = "Провожающая в последний путь Фрирен",
                anilibriaAlias = "sousou-no-frieren",
                episodesAired = 28,
            )
            val ep1 = EpisodeSource(id = "lib_ep1", numberSort = 1.0, numberLabel = "1", translationName = "AniLibria", playerName = "Прямой HLS")
            repo.saveWatchProgress(
                anime = libriaFrieren,
                episode = ep1,
                positionMs = 1_400_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
            )
            assertEquals("libria:sousou-no-frieren", harness.database.animeIdentityDao().getLink("anilibria", "9001")!!.canonicalId)

            // 2. Later, user watches ep 2 on YummyAnime (which carries BOTH shikimoriId and anilibriaAlias!)
            val yummyFrieren = AnimeItem(
                providerId = "yummy",
                id = "4242",
                title = "Провожающая в последний путь Фрирен",
                shikimoriId = 52991,
                anilibriaAlias = "sousou-no-frieren",
                episodesAired = 28,
            )
            val ep2 = EpisodeSource(id = "yum_ep2", numberSort = 2.0, numberLabel = "2", translationName = "Студийная Банда", playerName = "Kodik")
            Thread.sleep(5)
            repo.saveWatchProgress(
                anime = yummyFrieren,
                episode = ep2,
                positionMs = 700_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
            )

            // AniLibria link MUST be transitively relinked to shiki:52991!
            assertEquals("shiki:52991", harness.database.animeIdentityDao().getLink("anilibria", "9001")!!.canonicalId)
            assertEquals("shiki:52991", harness.database.animeIdentityDao().getLink("yummy", "4242")!!.canonicalId)

            // 3. Continue Watching and Watch History MUST deduplicate to ONE entry (the fresher YummyAnime ep 2)
            val cw = repo.continueWatchingFlow.first()
            assertEquals("Continue watching must not duplicate linked providers", 1, cw.size)
            assertEquals("yummy", cw.first().providerId)
            assertEquals("2", cw.first().lastEpisodeNumber)

            val history = repo.watchHistoryFlow.first()
            assertEquals("History must not duplicate linked providers", 1, history.size)

            // 4. Opening the anime via AniLibria OR Shikimori shows BOTH ep 1 (watched) and ep 2 (in progress)!
            val libriaEpProgress = repo.observeEpisodeProgress("anilibria", "9001").first()
            assertEquals(listOf("1", "2"), libriaEpProgress.map { it.episodeNumber })
            assertTrue(libriaEpProgress.first { it.episodeNumber == "1" }.isWatched)
            assertFalse(libriaEpProgress.first { it.episodeNumber == "2" }.isWatched)

            val shikiEpProgress = repo.observeEpisodeProgress("shikimori", "52991").first()
            assertEquals(listOf("1", "2"), shikiEpProgress.map { it.episodeNumber })

            val shikiWatchState = repo.observeAnimeWatchState("shikimori", "52991").first()
            assertNotNull(shikiWatchState)
            assertEquals("2", shikiWatchState!!.lastEpisodeNumber)

            // 5. Setting DROPPED via AniLibria hides YummyAnime's watch state from Continue Watching and syncs status
            repo.setAnimeListStatus(libriaFrieren, WatchListType.DROPPED)
            assertTrue(
                "DROPPED on AniLibria must hide linked YummyAnime title from Continue Watching",
                repo.continueWatchingFlow.first().isEmpty(),
            )
            assertEquals(
                WatchListType.DROPPED.name,
                repo.observeLibraryEntry("yummy", "4242").first()?.listType,
            )
            assertEquals(
                "Library must not duplicate linked providers",
                1,
                repo.allLibraryFlow.first().size,
            )

            // 6. Toggle favorite from Shikimori -> visible on Yummy and AniLibria
            val shikiFrieren = AnimeItem(
                providerId = "shikimori",
                id = "52991",
                title = "Фрирен",
                shikimoriId = 52991,
            )
            assertTrue(repo.toggleFavorite(shikiFrieren))
            assertTrue(repo.observeLibraryEntry("yummy", "4242").first()?.isFavorite == true)
            assertTrue(repo.observeLibraryEntry("anilibria", "9001").first()?.isFavorite == true)
            assertEquals(1, repo.favoritesFlow.first().size)

            // 7. Resetting progress from AniLibria clears both AniLibria and YummyAnime progress cleanly
            repo.resetAnimeProgress("anilibria", "9001")
            assertTrue(repo.observeEpisodeProgress("yummy", "4242").first().isEmpty())
            assertNull(repo.observeAnimeWatchState("yummy", "4242").first())
            assertTrue(repo.watchHistoryFlow.first().isEmpty())
        }
    }

    @Test
    fun heroBannerAndLibraryLogicUseCanonicalIdentityAcrossDifferentTitleSpellings() {
        val canonicalMap = mapOf(
            "yummy:4242" to "shiki:52991",
            "anilibria:9001" to "shiki:52991",
        )
        val watchedYummy = AnimeWatchStateEntity(
            compositeKey = "yummy:4242",
            providerId = "yummy",
            animeId = "4242",
            title = "Фрирен",
            posterUrl = "",
            lastEpisodeId = "ep5",
            lastEpisodeNumber = "5",
            lastEpisodeSort = 5.0,
            lastTranslationName = "AniLibria",
            lastPlayerName = "Kodik",
            lastRemoteVideoId = null,
            positionMs = 600_000L,
            durationMs = 1_440_000L,
            isCompleted = false,
            updatedAtMs = 1_000L,
            knownEpisodesCount = 5,
            newEpisodesCount = 2,
        )
        val libLibria = LibraryAnimeEntity(
            compositeKey = "anilibria:9001",
            providerId = "anilibria",
            animeId = "9001",
            title = "Sousou no Frieren",
            posterUrl = "",
            year = 2023,
            rating = 9.3,
            listType = WatchListType.WATCHING.name,
            isFavorite = false,
            updatedAtMs = 2_000L,
        )

        // LibraryLogic matches new episodes across yummy watchState & anilibria library entry!
        val wsIndex = LibraryLogic.indexWatchStatesByCanonicalOrKey(listOf(watchedYummy), canonicalMap)
        assertEquals(
            1,
            LibraryLogic.countWithNewEpisodes(
                tab = LibraryTabSelection.WATCHING,
                history = listOf(watchedYummy),
                allLibrary = listOf(libLibria),
                watchStateByKey = wsIndex,
                canonicalByProviderKey = canonicalMap,
            ),
        )

        // HomeHeroLogic excludes AniLibria card with completely different spelling because canonicalId matches!
        val section = CatalogSection(
            id = "libria_popular",
            title = "Популярное",
            providerId = "anilibria",
            items = listOf(
                AnimeItem(
                    providerId = "anilibria",
                    id = "9001",
                    title = "Completely Different Localized Name",
                    shikimoriId = 52991,
                ),
                AnimeItem(
                    providerId = "anilibria",
                    id = "9002",
                    title = "Другое аниме",
                    shikimoriId = 99999,
                ),
            ),
        )
        val slides = HomeHeroLogic.buildHeroSlides(
            selectedProviderFilter = null,
            continueWatching = emptyList(),
            allWatchStates = listOf(watchedYummy.copy(newEpisodesCount = 0)),
            allLibrary = listOf(libLibria),
            sections = listOf(section),
            canonicalByProviderKey = canonicalMap,
        )
        assertEquals(listOf("anilibria:9002"), slides.map { it.item.compositeKey })
    }

    @Test
    fun backupRoundTripPreservesIdentityLinksAndSupportsLegacyV1Json() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        TestTvHarness(context).use { harness ->
            val repo = harness.repository
            val yummy = AnimeItem(
                providerId = "yummy",
                id = "4242",
                title = "Фрирен",
                shikimoriId = 52991,
                anilibriaAlias = "sousou-no-frieren",
            )
            repo.identityStore.registerItem(yummy, nowMs = 1_000L)

            val exportedJson = repo.exportBackupJson("1.12.0")
            assertTrue(exportedJson.contains("shiki:52991"))
            assertTrue(exportedJson.contains("sousou-no-frieren"))

            // Wipe & restore with REPLACE
            harness.database.animeIdentityDao().deleteAll()
            assertTrue(harness.database.animeIdentityDao().getAllLinks().isEmpty())

            val restoreRes = repo.importBackupJson(exportedJson, BackupImportMode.REPLACE)
            assertTrue(restoreRes.isSuccess)
            val restored = harness.database.animeIdentityDao().getLink("yummy", "4242")
            assertNotNull(restored)
            assertEquals("shiki:52991", restored!!.canonicalId)
            assertEquals("sousou-no-frieren", restored.anilibriaAlias)

            // Legacy v1 JSON without `identityLinks` field must still import cleanly
            val legacyJson = """
                {
                  "schemaVersion": 1,
                  "appVersion": "1.11.3",
                  "exportedAtMs": 1700000000000,
                  "activeProfileId": "default",
                  "profiles": [{"id": "default", "name": "Основной"}],
                  "settings": {},
                  "watchStates": [],
                  "episodeProgress": [],
                  "libraryEntries": [],
                  "dubbingPreferences": []
                }
            """.trimIndent()
            assertTrue(repo.importBackupJson(legacyJson, BackupImportMode.MERGE).isSuccess)
            // MERGE must keep local identity links intact when legacy backup has none
            assertEquals("shiki:52991", harness.database.animeIdentityDao().getLink("yummy", "4242")?.canonicalId)
        }
    }

    @Test
    fun canonicalHierarchyPrefersShikimoriOverAnilibriaOverRaw() {
        assertEquals("shiki:21", AnimeIdentityLogic.preferredCanonicalId("raw:yummy:1", "shiki:21"))
        assertEquals("shiki:21", AnimeIdentityLogic.preferredCanonicalId("libria:one-piece", "shiki:21"))
        assertEquals("libria:one-piece", AnimeIdentityLogic.preferredCanonicalId("raw:anilibria:9", "libria:one-piece"))
    }
}
