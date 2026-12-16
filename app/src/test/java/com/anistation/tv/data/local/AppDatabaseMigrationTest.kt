package com.anistation.tv.data.local

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.testing.TestTvHarness
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
class AppDatabaseMigrationTest {

    @Test
    fun migration1To3PreservesWatchHistoryAndSetsDefaultProfile() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val dbName = "migration_test_v1_to_v3.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // Create a realistic v1 database manually before Room opens it.
        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(
                    object : SupportSQLiteOpenHelper.Callback(1) {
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
                                    PRIMARY KEY(`compositeKey`)
                                )
                                """.trimIndent(),
                            )
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_anime_listType` ON `library_anime` (`listType`)")
                            db.execSQL("CREATE INDEX IF NOT EXISTS `index_library_anime_updatedAtMs` ON `library_anime` (`updatedAtMs`)")

                            db.execSQL(
                                """
                                INSERT INTO `anime_watch_state` VALUES (
                                    'yummy:frieren', 'yummy', 'frieren', 'Фрирен', '',
                                    'ep5', '5', 5.0, 'AniLibria', 'Kodik', NULL,
                                    320000, 1440000, 0, 1700000000000
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `episode_progress` VALUES (
                                    'yummy:frieren', '5', 5.0, 320000, 1440000, 0, 1700000000000
                                )
                                """.trimIndent(),
                            )
                            db.execSQL(
                                """
                                INSERT INTO `library_anime` VALUES (
                                    'yummy:frieren', 'yummy', 'frieren', 'Фрирен', '',
                                    2023, 9.1, 'WATCHING', 1, 1700000000000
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

        // Open with Room v4 + explicit migrations ONLY (no destructive fallback!).
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3, AppDatabase.MIGRATION_3_4)
            .allowMainThreadQueries()
            .build()

        try {
            val watchState = migratedDb.watchHistoryDao().getAnimeWatchState("yummy:frieren")
            assertNotNull("Watch state must survive v1 -> v4 migration", watchState)
            assertEquals("Фрирен", watchState!!.title)
            assertEquals("5", watchState.lastEpisodeNumber)
            assertEquals(320_000L, watchState.positionMs)
            assertEquals(0, watchState.knownEpisodesCount)
            assertEquals(0, watchState.newEpisodesCount)
            assertEquals("default", watchState.profileId)

            val epProgress = migratedDb.watchHistoryDao().getEpisodeProgress("yummy:frieren", "5")
            assertNotNull("Episode progress must survive v1 -> v4 migration", epProgress)
            assertEquals("default", epProgress!!.profileId)

            val libEntry = migratedDb.libraryDao().getEntry("yummy:frieren")
            assertNotNull("Library entry must survive v1 -> v4 migration", libEntry)
            assertEquals("default", libEntry!!.profileId)
            assertTrue(libEntry.isFavorite)

            // Verify new v4 anime_dubbing_preference table is operational
            migratedDb.watchHistoryDao().upsertDubbingPreference(
                AnimeDubbingPreferenceEntity(
                    compositeKey = "yummy:frieren",
                    providerId = "yummy",
                    animeId = "frieren",
                    groupId = "Субтитры Манипулятор::Kodik",
                    translationName = "Субтитры Манипулятор",
                    playerName = "Kodik",
                    updatedAtMs = 1_700_000_001_000L,
                    profileId = "default",
                ),
            )
            val savedPref = migratedDb.watchHistoryDao().getDubbingPreference("yummy:frieren")
            assertNotNull("Dubbing preference table must work after v1 -> v4 migration", savedPref)
            assertEquals("Субтитры Манипулятор", savedPref!!.translationName)
            assertEquals("Kodik", savedPref.playerName)
        } finally {
            migratedDb.close()
            SQLiteDatabase.deleteDatabase(dbFile)
        }
    }

    @Test
    fun localProfilesIsolateWatchHistoryAndLibraryAndDeleteCleanly() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        TestTvHarness(context).use { harness ->
            val repo = harness.repository
            val animeDefault = AnimeItem(providerId = "yummy", id = "frieren", title = "Фрирен")
            val animeKids = AnimeItem(providerId = "yummy", id = "one-piece", title = "Ван-Пис")
            val ep1 = EpisodeSource(id = "ep1", numberSort = 1.0, numberLabel = "1", translationName = "AniLibria")

            // Default profile saves watch progress & bookmark
            repo.saveWatchProgress(
                anime = animeDefault,
                episode = ep1,
                positionMs = 120_000L,
                durationMs = 1_440_000L,
                pushCloud = false,
            )
            repo.setAnimeListStatus(animeDefault, WatchListType.WATCHING)

            // Create and switch to a second local profile
            val customProfile = harness.settingsStore.addProfile("Кинозал")
            assertEquals(customProfile.id, harness.settingsStore.current().activeProfileId)

            // Custom profile must NOT see default profile's watch history or library
            assertTrue(repo.continueWatchingFlow.first().isEmpty())
            assertTrue(repo.allLibraryFlow.first().isEmpty())

            // Save data in custom profile
            repo.saveWatchProgress(
                anime = animeKids,
                episode = ep1,
                positionMs = 60_000L,
                durationMs = 1_400_000L,
                pushCloud = false,
            )
            repo.setAnimeListStatus(animeKids, WatchListType.PLANNED)
            assertEquals(1, repo.continueWatchingFlow.first().size)
            assertEquals("one-piece", repo.continueWatchingFlow.first().first().animeId)

            // Delete custom profile -> active profile reverts to default & default data remains intact
            repo.deleteLocalProfile(customProfile.id)
            assertEquals(AppSettings.DEFAULT_PROFILE_ID, harness.settingsStore.current().activeProfileId)
            val defaultHistory = repo.continueWatchingFlow.first()
            assertEquals(1, defaultHistory.size)
            assertEquals("frieren", defaultHistory.first().animeId)

            val deletedScopedKey = "${customProfile.id}::yummy:one-piece"
            assertNull(harness.database.watchHistoryDao().getAnimeWatchState(deletedScopedKey))
            assertNull(harness.database.libraryDao().getEntry(deletedScopedKey))
        }
    }

    @Test
    fun dubbingPreferencesPersistPerAnimeAndDoNotOverwriteEachOther() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        TestTvHarness(context).use { harness ->
            val repo = harness.repository
            repo.saveDubbingPreference(
                providerId = "yummy",
                animeId = "bleach",
                groupId = "Субтитры Манипулятор::Kodik",
                translationName = "Субтитры Манипулятор",
                playerName = "Kodik",
            )
            repo.saveDubbingPreference(
                providerId = "yummy",
                animeId = "one-piece",
                groupId = "SHIZA Project::Kodik",
                translationName = "SHIZA Project",
                playerName = "Kodik",
            )

            val bleachPref = repo.getDubbingPreference("yummy", "bleach")
            val onePiecePref = repo.getDubbingPreference("yummy", "one-piece")
            assertNotNull(bleachPref)
            assertNotNull(onePiecePref)
            assertEquals("Субтитры Манипулятор", bleachPref!!.translationName)
            assertEquals("Kodik", bleachPref.playerName)
            assertEquals("SHIZA Project", onePiecePref!!.translationName)
        }
    }
}
