package com.anistation.tv.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.local.AnimeDubbingPreferenceEntity
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.EpisodeProgressEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.player.DubbingQualityFilter
import com.anistation.tv.player.DubbingType
import com.anistation.tv.testing.TestTvHarness
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class BackupManagerTest {

    private lateinit var harness: TestTvHarness

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        harness = TestTvHarness(context)
    }

    @After
    fun tearDown() {
        harness.close()
    }

    @Test
    fun exportBackupJson_includesDataAndSettings_andStrictlyExcludesYummyTokens() = runBlocking {
        // Seed secret YummyAnime credentials + user data
        harness.settingsStore.saveYummySession(
            userToken = "SECRET_USER_TOKEN_ABC",
            appToken = "SECRET_APP_TOKEN_XYZ",
            userId = 987654L,
            nickname = "SecretOtakuNick",
            avatarUrl = "https://yummyani.me/secret-avatar.jpg",
        )
        harness.settingsStore.setPreferredQuality(1080)
        harness.settingsStore.setDohProviderId("cloudflare")
        harness.settingsStore.setOngoingTrackerEnabled(false)
        harness.settingsStore.setOngoingTrackerIntervalHours(12)
        harness.settingsStore.setDubbingTypeFilter(DubbingType.SUBTITLES)
        harness.settingsStore.setDubbingQualityFilter(DubbingQualityFilter.HD_1080_PLUS)
        harness.settingsStore.addSearchHistory("Фрирен")
        val kids = harness.settingsStore.addProfile("Детский")

        harness.database.watchHistoryDao().upsertAnimeWatchState(
            AnimeWatchStateEntity(
                compositeKey = "${kids.id}::yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                title = "Фрирен",
                posterUrl = "https://img/frieren.jpg",
                lastEpisodeId = "ep5",
                lastEpisodeNumber = "5",
                lastEpisodeSort = 5.0,
                lastTranslationName = "AniLibria",
                lastPlayerName = "Kodik",
                lastRemoteVideoId = null,
                positionMs = 450_000L,
                durationMs = 1_440_000L,
                isCompleted = false,
                updatedAtMs = 10_000L,
                knownEpisodesCount = 28,
                newEpisodesCount = 1,
                profileId = kids.id,
            ),
        )
        harness.database.watchHistoryDao().upsertEpisodeProgress(
            EpisodeProgressEntity(
                compositeKey = "${kids.id}::yummy:frieren",
                episodeNumber = "4",
                episodeSort = 4.0,
                positionMs = 1_400_000L,
                durationMs = 1_440_000L,
                isWatched = true,
                updatedAtMs = 9_000L,
                profileId = kids.id,
            ),
        )
        harness.database.libraryDao().upsert(
            LibraryAnimeEntity(
                compositeKey = "${kids.id}::yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                title = "Фрирен",
                posterUrl = "https://img/frieren.jpg",
                year = 2023,
                rating = 9.1,
                listType = WatchListType.WATCHING.name,
                isFavorite = true,
                updatedAtMs = 10_000L,
                profileId = kids.id,
            ),
        )
        harness.database.watchHistoryDao().upsertDubbingPreference(
            AnimeDubbingPreferenceEntity(
                compositeKey = "${kids.id}::yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                groupId = "AniLibria::Kodik",
                translationName = "AniLibria",
                playerName = "Kodik",
                updatedAtMs = 10_000L,
                profileId = kids.id,
            ),
        )

        val json = harness.repository.exportBackupJson(appVersion = "1.9.0")

        // Strict token & credential exclusion
        assertFalse(json.contains("SECRET_USER_TOKEN_ABC"))
        assertFalse(json.contains("SECRET_APP_TOKEN_XYZ"))
        assertFalse(json.contains("SecretOtakuNick"))
        assertFalse(json.contains("987654"))
        assertFalse(json.contains("yummyAppToken"))
        assertFalse(json.contains("yummyUserToken"))

        val preview = harness.repository.previewBackupJson(json).getOrThrow()
        assertEquals(CURRENT_BACKUP_SCHEMA_VERSION, preview.schemaVersion)
        assertEquals("1.9.0", preview.appVersion)
        assertEquals(3, preview.profilesCount) // default, guest, Детский
        assertEquals(1, preview.watchStatesCount)
        assertEquals(1, preview.libraryCount)
        assertEquals(1, preview.episodeProgressCount)
        assertEquals(1, preview.dubbingPreferencesCount)
        assertEquals("Детский", preview.activeProfileName)

        val parsed = harness.repository.backupManager.parseAndValidate(json).getOrThrow()
        assertEquals(1080, parsed.settings.preferredQuality)
        assertEquals("cloudflare", parsed.settings.dohProviderId)
        assertFalse(parsed.settings.ongoingTrackerEnabled)
        assertEquals(12, parsed.settings.ongoingTrackerIntervalHours)
        assertEquals(listOf("Фрирен"), parsed.settings.searchHistory)
    }

    @Test
    fun previewAndValidate_rejectsEmptyMalformedMissingOrNewerSchema() {
        assertTrue(harness.repository.previewBackupJson("").isFailure)
        assertTrue(harness.repository.previewBackupJson("{broken json").isFailure)
        assertTrue(harness.repository.previewBackupJson("""{"profiles":[]}""").isFailure)
        val futureErr = harness.repository.previewBackupJson("""{"schemaVersion":99,"profiles":[]}""").exceptionOrNull()
        assertNotNull(futureErr)
        assertTrue(futureErr!!.message!!.contains("v99"))
    }

    @Test
    fun importMerge_resolvesConflictsByUpdatedAtMs_preservesWatchedOr_andKeepsLocalTokens() = runBlocking {
        // Local target device setup
        harness.settingsStore.saveYummySession(
            userToken = "LOCAL_KEEP_USER_TOKEN",
            appToken = "LOCAL_KEEP_APP_TOKEN",
            userId = 111L,
            nickname = "LocalViewer",
            avatarUrl = "",
        )
        harness.settingsStore.setPreferredQuality(720)
        harness.settingsStore.addSearchHistory("Блич")

        // Local frieren is NEWER (2000ms) than imported (1500ms) -> local wins
        harness.database.watchHistoryDao().upsertAnimeWatchState(
            AnimeWatchStateEntity(
                compositeKey = "yummy:frieren",
                providerId = "yummy",
                animeId = "frieren",
                title = "Фрирен",
                posterUrl = "",
                lastEpisodeId = "ep8",
                lastEpisodeNumber = "8",
                lastEpisodeSort = 8.0,
                lastTranslationName = "AniLibria",
                lastPlayerName = "Kodik",
                lastRemoteVideoId = null,
                positionMs = 800_000L,
                durationMs = 1_440_000L,
                isCompleted = false,
                updatedAtMs = 2_000L,
            ),
        )
        // Local jjk is OLDER (1000ms) than imported (5000ms) -> imported wins
        harness.database.watchHistoryDao().upsertAnimeWatchState(
            AnimeWatchStateEntity(
                compositeKey = "yummy:jjk",
                providerId = "yummy",
                animeId = "jjk",
                title = "Магическая битва",
                posterUrl = "",
                lastEpisodeId = "ep2",
                lastEpisodeNumber = "2",
                lastEpisodeSort = 2.0,
                lastTranslationName = "AniDUB",
                lastPlayerName = "Kodik",
                lastRemoteVideoId = null,
                positionMs = 100_000L,
                durationMs = 1_440_000L,
                isCompleted = false,
                updatedAtMs = 1_000L,
            ),
        )
        // Episode 1 locally watched (1000ms), imported unwatched (5000ms) -> isWatched MUST stay true
        harness.database.watchHistoryDao().upsertEpisodeProgress(
            EpisodeProgressEntity(
                compositeKey = "yummy:frieren",
                episodeNumber = "1",
                episodeSort = 1.0,
                positionMs = 1_400_000L,
                durationMs = 1_440_000L,
                isWatched = true,
                updatedAtMs = 1_000L,
            ),
        )
        // Episode 2 locally unwatched & newer (3000ms, pos=400_000), imported watched & older (1000ms) -> isWatched becomes true, fresher pos kept
        harness.database.watchHistoryDao().upsertEpisodeProgress(
            EpisodeProgressEntity(
                compositeKey = "yummy:frieren",
                episodeNumber = "2",
                episodeSort = 2.0,
                positionMs = 400_000L,
                durationMs = 1_440_000L,
                isWatched = false,
                updatedAtMs = 3_000L,
            ),
        )

        val backupJson = """
            {
              "schemaVersion": 1,
              "appVersion": "1.9.0",
              "exportedAtMs": 9999,
              "activeProfileId": "p_import",
              "profiles": [
                { "id": "default", "name": "Основной" },
                { "id": "p_import", "name": "Гостиная" }
              ],
              "settings": {
                "enabledProviders": ["yummy", "anilibria"],
                "preferredQuality": 2160,
                "dohProviderId": "adguard",
                "searchHistory": ["One Piece", "Блич"]
              },
              "watchStates": [
                {
                  "compositeKey": "yummy:frieren",
                  "providerId": "yummy",
                  "animeId": "frieren",
                  "title": "Фрирен",
                  "lastEpisodeId": "ep3",
                  "lastEpisodeNumber": "3",
                  "lastEpisodeSort": 3.0,
                  "positionMs": 300000,
                  "durationMs": 1440000,
                  "isCompleted": false,
                  "updatedAtMs": 1500
                },
                {
                  "compositeKey": "yummy:jjk",
                  "providerId": "yummy",
                  "animeId": "jjk",
                  "title": "Магическая битва",
                  "lastEpisodeId": "ep12",
                  "lastEpisodeNumber": "12",
                  "lastEpisodeSort": 12.0,
                  "lastTranslationName": "AniLibria",
                  "lastPlayerName": "CVH",
                  "positionMs": 950000,
                  "durationMs": 1440000,
                  "isCompleted": false,
                  "updatedAtMs": 5000
                },
                {
                  "compositeKey": "p_import::yummy:one-piece",
                  "providerId": "yummy",
                  "animeId": "one-piece",
                  "title": "Ван-Пис",
                  "lastEpisodeId": "ep100",
                  "lastEpisodeNumber": "100",
                  "lastEpisodeSort": 100.0,
                  "positionMs": 120000,
                  "durationMs": 1440000,
                  "isCompleted": false,
                  "updatedAtMs": 6000,
                  "profileId": "p_import"
                }
              ],
              "episodeProgress": [
                {
                  "compositeKey": "yummy:frieren",
                  "episodeNumber": "1",
                  "episodeSort": 1.0,
                  "positionMs": 200000,
                  "durationMs": 1440000,
                  "isWatched": false,
                  "updatedAtMs": 5000
                },
                {
                  "compositeKey": "yummy:frieren",
                  "episodeNumber": "2",
                  "episodeSort": 2.0,
                  "positionMs": 1400000,
                  "durationMs": 1440000,
                  "isWatched": true,
                  "updatedAtMs": 1000
                }
              ],
              "libraryEntries": [
                {
                  "compositeKey": "yummy:one-piece",
                  "providerId": "yummy",
                  "animeId": "one-piece",
                  "title": "Ван-Пис",
                  "listType": "WATCHING",
                  "isFavorite": true,
                  "updatedAtMs": 4000
                }
              ],
              "dubbingPreferences": [
                {
                  "compositeKey": "yummy:jjk",
                  "providerId": "yummy",
                  "animeId": "jjk",
                  "groupId": "AniLibria::CVH",
                  "translationName": "AniLibria",
                  "playerName": "CVH",
                  "updatedAtMs": 5000
                }
              ]
            }
        """.trimIndent()

        val summary = harness.repository.importBackupJson(backupJson, BackupImportMode.MERGE).getOrThrow()
        assertEquals("merge", summary.mode)
        assertEquals(3, summary.watchStatesCount)
        assertEquals(1, summary.libraryCount)
        assertEquals(2, summary.episodeProgressCount)

        // Conflict resolution by updatedAtMs
        val frieren = harness.database.watchHistoryDao().getAnimeWatchState("yummy:frieren")!!
        assertEquals("8", frieren.lastEpisodeNumber) // local (2000ms) kept over imported (1500ms)

        val jjk = harness.database.watchHistoryDao().getAnimeWatchState("yummy:jjk")!!
        assertEquals("12", jjk.lastEpisodeNumber) // imported (5000ms) won over local (1000ms)
        assertEquals("CVH", jjk.lastPlayerName)

        assertNotNull(harness.database.watchHistoryDao().getAnimeWatchState("p_import::yummy:one-piece"))

        // Episode isWatched = local || imported
        val ep1 = harness.database.watchHistoryDao().getEpisodeProgress("yummy:frieren", "1")!!
        assertTrue("ep1 watched status must survive OR merge", ep1.isWatched)
        assertEquals(200_000L, ep1.positionMs) // fresher position kept while isWatched=true preserved

        val ep2 = harness.database.watchHistoryDao().getEpisodeProgress("yummy:frieren", "2")!!
        assertTrue("ep2 watched status from backup must merge via OR", ep2.isWatched)
        assertEquals(400_000L, ep2.positionMs)

        // Profile merged, local active profile & local settings & Yummy tokens preserved
        val settings = harness.settingsStore.current()
        assertTrue(settings.profiles.any { it.id == "p_import" && it.name == "Гостиная" })
        assertEquals(AppSettings.DEFAULT_PROFILE_ID, settings.activeProfileId)
        assertEquals(720, settings.preferredQuality)
        assertTrue(settings.searchHistory.containsAll(listOf("Блич", "One Piece")))
        assertEquals("LOCAL_KEEP_USER_TOKEN", settings.yummyUserToken)
        assertEquals("LOCAL_KEEP_APP_TOKEN", settings.yummyAppToken)
    }

    @Test
    fun importReplace_wipesExistingLocalRecords_appliesSettings_andKeepsYummyTokens() = runBlocking {
        harness.settingsStore.saveYummySession(
            userToken = "KEEP_SECRET_TOKEN",
            appToken = "KEEP_APP_TOKEN",
            userId = 42L,
            nickname = "KeepUser",
            avatarUrl = "",
        )
        harness.settingsStore.setPreferredQuality(480)
        harness.settingsStore.setDohProviderId("off")
        harness.database.watchHistoryDao().upsertAnimeWatchState(
            AnimeWatchStateEntity(
                compositeKey = "yummy:old-local",
                providerId = "yummy",
                animeId = "old-local",
                title = "Старое локальное",
                posterUrl = "",
                lastEpisodeId = "ep1",
                lastEpisodeNumber = "1",
                lastEpisodeSort = 1.0,
                lastTranslationName = "",
                lastPlayerName = "",
                lastRemoteVideoId = null,
                positionMs = 100L,
                durationMs = 1000L,
                isCompleted = false,
                updatedAtMs = 9_999L,
            ),
        )
        harness.database.libraryDao().upsert(
            LibraryAnimeEntity(
                compositeKey = "yummy:old-local",
                providerId = "yummy",
                animeId = "old-local",
                title = "Старое локальное",
                posterUrl = "",
                year = 2010,
                rating = 7.0,
                listType = WatchListType.PLANNED.name,
                isFavorite = false,
                updatedAtMs = 9_999L,
            ),
        )

        val backupJson = """
            {
              "schemaVersion": 1,
              "appVersion": "1.9.0",
              "exportedAtMs": 12345,
              "activeProfileId": "p_tv2",
              "profiles": [
                { "id": "default", "name": "Главный" },
                { "id": "p_tv2", "name": "Спальня" }
              ],
              "settings": {
                "enabledProviders": ["anilibria"],
                "preferredQuality": 1440,
                "autoSkipOpening": true,
                "skipFillers": true,
                "audioBoostDb": 6,
                "videoEnhanceMode": "anime4k_fast",
                "videoEnhanceIntensity": 70,
                "videoEnhanceMaxSource": "1080p",
                "ongoingTrackerEnabled": false,
                "ongoingTrackerIntervalHours": 4,
                "dohProviderId": "google",
                "searchHistory": ["Наруто"]
              },
              "watchStates": [
                {
                  "compositeKey": "p_tv2::anilibria:solo",
                  "providerId": "anilibria",
                  "animeId": "solo",
                  "title": "Solo Leveling",
                  "lastEpisodeId": "ep3",
                  "lastEpisodeNumber": "3",
                  "lastEpisodeSort": 3.0,
                  "positionMs": 200000,
                  "durationMs": 1400000,
                  "isCompleted": false,
                  "updatedAtMs": 2000,
                  "profileId": "p_tv2"
                }
              ],
              "episodeProgress": [],
              "libraryEntries": [],
              "dubbingPreferences": []
            }
        """.trimIndent()

        val summary = harness.repository.importBackupJson(backupJson, BackupImportMode.REPLACE).getOrThrow()
        assertEquals("replace", summary.mode)
        assertEquals(1, summary.watchStatesCount)
        assertEquals(0, summary.libraryCount)

        // Old local entries are completely removed
        assertNull(harness.database.watchHistoryDao().getAnimeWatchState("yummy:old-local"))
        assertNull(harness.database.libraryDao().getEntry("yummy:old-local"))
        assertNotNull(harness.database.watchHistoryDao().getAnimeWatchState("p_tv2::anilibria:solo"))

        val settings = harness.settingsStore.current()
        assertEquals("p_tv2", settings.activeProfileId)
        assertEquals(setOf("anilibria"), settings.enabledProviders)
        assertEquals(1440, settings.preferredQuality)
        assertTrue(settings.autoSkipOpening)
        assertTrue(settings.skipFillers)
        assertEquals(6, settings.audioBoostDb)
        // Legacy multi-mode key ("anime4k_fast") migrates cleanly to simplified "on"
        assertEquals("on", settings.videoEnhanceMode)
        assertEquals(70, settings.videoEnhanceIntensity)
        assertEquals("1080p", settings.videoEnhanceMaxSource)
        assertFalse(settings.ongoingTrackerEnabled)
        assertEquals(4, settings.ongoingTrackerIntervalHours)
        assertEquals("google", settings.dohProviderId)
        assertEquals(listOf("Наруто"), settings.searchHistory)

        // Yummy tokens MUST remain intact across full replace
        assertEquals("KEEP_SECRET_TOKEN", settings.yummyUserToken)
        assertEquals("KEEP_APP_TOKEN", settings.yummyAppToken)
        assertEquals(42L, settings.yummyUserId)
        assertEquals("KeepUser", settings.yummyNickname)
    }
}
