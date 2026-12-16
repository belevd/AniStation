package com.anistation.tv.background

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.work.Configuration
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.anistation.tv.domain.model.AnimeDetails
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeGroup
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.testing.TestTvHarness
import com.anistation.tv.tv.WatchNextManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class OngoingEpisodeTrackerTest {

    private lateinit var context: Application
    private lateinit var harness: TestTvHarness

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder().build(),
        )
        harness = TestTvHarness(context)
    }

    @After
    fun tearDown() {
        runCatching { WorkManager.getInstance(context).cancelAllWork().result.get() }
        harness.close()
    }

    @Test
    fun scheduler_enqueuesWithConnectedNetworkConstraint_updatesInterval_andCancelsWhenDisabled() {
        OngoingEpisodeTrackerScheduler.syncSchedule(
            context = context,
            enabled = true,
            intervalHours = 4,
            policy = ExistingPeriodicWorkPolicy.UPDATE,
        )

        val wm = WorkManager.getInstance(context)
        val workInfos = wm.getWorkInfosForUniqueWork(OngoingEpisodeTrackerScheduler.WORK_NAME).get()
        assertEquals(1, workInfos.size)
        val info = workInfos.first()
        assertEquals(WorkInfo.State.ENQUEUED, info.state)
        assertEquals(NetworkType.CONNECTED, info.constraints.requiredNetworkType)
        assertEquals(4L * 3_600_000L, info.periodicityInfo?.repeatIntervalMillis)
        assertTrue(info.tags.contains(OngoingEpisodeTrackerScheduler.WORK_TAG))

        // Disable cancels unique work
        OngoingEpisodeTrackerScheduler.syncSchedule(
            context = context,
            enabled = false,
            intervalHours = 4,
        )
        val afterDisable = wm.getWorkInfosForUniqueWork(OngoingEpisodeTrackerScheduler.WORK_NAME).get()
        assertTrue(afterDisable.isEmpty() || afterDisable.all { it.state == WorkInfo.State.CANCELLED })
    }

    @Test
    fun worker_updatesRoomNewEpisodes_restoresCompletedSeries_andNotifiesWatchNext() = runBlocking {
        val anime = AnimeItem(
            providerId = "yummy",
            id = "jjk",
            title = "Магическая битва",
            posterUrl = "https://img/jjk.jpg",
            episodesAired = 24,
            episodesTotal = 24,
        )
        val ep24 = EpisodeSource(
            id = "jjk_24",
            numberSort = 24.0,
            numberLabel = "24",
            translationName = "AniLibria",
            playerName = "Kodik",
        )

        val watchNextEvents = mutableListOf<Triple<String, String, Boolean>>()
        val removedWatchNextKeys = mutableListOf<String>()
        harness.onWatchNextUpdate = { a, ep, _, _, completed ->
            watchNextEvents.add(Triple(a.compositeKey, ep.numberLabel, completed))
        }
        harness.onWatchNextRemove = { key ->
            removedWatchNextKeys.add(key)
        }

        // Complete episode 24 -> series is completed and removed from Continue Watching + Watch Next
        harness.repository.saveWatchProgress(
            anime = anime,
            episode = ep24,
            positionMs = 1_400_000L,
            durationMs = 1_440_000L,
            pushCloud = false,
            totalEpisodesHint = 24,
            hasNextEpisodeHint = false,
            remainingEpisodeNumbers = emptyList(),
        )
        assertTrue(harness.repository.continueWatchingFlow.first().isEmpty())
        assertEquals(listOf("yummy:jjk"), removedWatchNextKeys)

        // Episode 25 airs on provider
        val updatedItem = anime.copy(episodesAired = 25, episodesTotal = 25)
        harness.primaryProvider.detailsById = harness.primaryProvider.detailsById + (
            "jjk" to AnimeDetails(
                item = updatedItem,
                episodeGroups = listOf(
                    EpisodeGroup(
                        id = "jjk-libria",
                        translationName = "AniLibria",
                        playerName = "Kodik",
                        episodes = (1..25).map { n ->
                            EpisodeSource(
                                id = "jjk_$n",
                                numberSort = n.toDouble(),
                                numberLabel = n.toString(),
                                durationSec = 1440,
                                translationName = "AniLibria",
                                playerName = "Kodik",
                            )
                        },
                    ),
                ),
            )
        )

        val worker = buildWorker()
        val result = worker.doWork()
        assertEquals(ListenableWorker.Result.success(), result)

        // Restored into Continue Watching with +1 badge & Watch Next updated for ep 25
        val cw = harness.repository.continueWatchingFlow.first()
        assertEquals(1, cw.size)
        assertEquals(1, cw.first().newEpisodesCount)
        assertFalse(cw.first().isSeriesCompleted)

        assertEquals(1, watchNextEvents.size)
        assertEquals("yummy:jjk", watchNextEvents.first().first)
        assertEquals("25", watchNextEvents.first().second)
        assertTrue(watchNextEvents.first().third)
    }

    @Test
    fun worker_retriesWhenAllProvidersFail_andSkipsWhenDisabled() = runBlocking {
        val anime = AnimeItem(providerId = "yummy", id = "missing-title", title = "Тест")
        val ep1 = EpisodeSource(id = "ep1", numberSort = 1.0, numberLabel = "1")
        harness.repository.saveWatchProgress(
            anime = anime,
            episode = ep1,
            positionMs = 100_000L,
            durationMs = 1_440_000L,
            pushCloud = false,
        )

        // Missing in FakeAnimeProvider -> throws IOException during checkForNewEpisodes
        val retryResult = buildWorker().doWork()
        assertEquals(ListenableWorker.Result.retry(), retryResult)

        // When disabled in settings -> exits cleanly without retrying
        harness.settingsStore.setOngoingTrackerEnabled(false)
        val disabledResult = buildWorker().doWork()
        assertEquals(ListenableWorker.Result.success(), disabledResult)
    }

    @Test
    fun watchNextManager_insertsUpdatesAndRemovesRowsSafely() {
        val fakeTvProvider = FakeTvWatchNextContentProvider()
        ShadowContentResolver.registerProviderInternal(TvContractCompat.AUTHORITY, fakeTvProvider)

        val anime = AnimeItem(
            providerId = "yummy",
            id = "frieren",
            title = "Фрирен",
            posterUrl = "https://img/frieren.jpg",
        )
        val ep5 = EpisodeSource(
            id = "ep5",
            numberSort = 5.0,
            numberLabel = "5",
            translationName = "AniLibria",
        )

        WatchNextManager.updateWatchNext(context, anime, ep5, 250_000L, 1_440_000L, isCompleted = false)
        assertEquals(1, fakeTvProvider.rows.size)
        val inserted = fakeTvProvider.rows.values.first()
        assertEquals("Фрирен — Серия 5", inserted.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_TITLE))
        assertEquals(
            "anistation://anime/yummy/frieren",
            inserted.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_INTENT_URI),
        )
        assertEquals(
            TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE,
            inserted.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE),
        )

        val ep6 = ep5.copy(id = "ep6", numberSort = 6.0, numberLabel = "6", translationName = "AniLibria • +1 нов.")
        WatchNextManager.updateWatchNext(context, anime, ep6, 0L, 1_440_000L, isCompleted = true)
        assertEquals(1, fakeTvProvider.rows.size)
        val updated = fakeTvProvider.rows.values.first()
        assertEquals("Фрирен — Серия 6", updated.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_TITLE))
        assertEquals(
            TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT,
            updated.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE),
        )

        WatchNextManager.removeWatchNext(context, "yummy:frieren")
        assertTrue(fakeTvProvider.rows.isEmpty())
    }

    private fun buildWorker(): OngoingEpisodeTrackerWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(
                appContext: Context,
                workerClassName: String,
                workerParameters: WorkerParameters,
            ): ListenableWorker = OngoingEpisodeTrackerWorker(
                appContext = appContext,
                workerParams = workerParameters,
                repositoryOverride = harness.repository,
            )
        }
        return TestListenableWorkerBuilder<OngoingEpisodeTrackerWorker>(context)
            .setWorkerFactory(factory)
            .build()
    }

    private class FakeTvWatchNextContentProvider : ContentProvider() {
        val rows = linkedMapOf<Long, ContentValues>()
        private var nextId = 1L

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val cols = arrayOf(
                TvContractCompat.WatchNextPrograms._ID,
                TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            )
            return MatrixCursor(cols).apply {
                rows.forEach { (id, values) ->
                    addRow(
                        arrayOf<Any?>(
                            id,
                            values.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID),
                        ),
                    )
                }
            }
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = nextId++
            if (values != null) {
                rows[id] = ContentValues(values)
            }
            return TvContractCompat.buildWatchNextProgramUri(id)
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            val id = uri.lastPathSegment?.toLongOrNull() ?: return 0
            if (!rows.containsKey(id) || values == null) return 0
            rows[id] = ContentValues(values)
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = uri.lastPathSegment?.toLongOrNull() ?: return 0
            return if (rows.remove(id) != null) 1 else 0
        }

        override fun getType(uri: Uri): String? = null
    }
}
