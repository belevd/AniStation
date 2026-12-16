package com.anistation.tv.background

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.anistation.tv.AniStationApp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Periodic WorkManager worker that checks active "Continue Watching" / "Watching" titles
 * for newly aired episodes, updates Room [newEpisodesCount], restores finished series when new
 * episodes arrive, and updates Android TV Watch Next (#47).
 */
class OngoingEpisodeTrackerWorker @JvmOverloads constructor(
    appContext: Context,
    workerParams: WorkerParameters,
    private val repositoryOverride: AnimeRepository? = null,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repository = repositoryOverride
            ?: (applicationContext as? AniStationApp)?.repository
            ?: return Result.success()

        val settings = runCatching { repository.settingsStore.current() }.getOrNull()
            ?: return Result.success()
        if (!settings.ongoingTrackerEnabled) {
            return Result.success()
        }

        val checkResult = runCatching {
            repository.checkForNewEpisodes(force = true)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            return if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.failure()
        }

        return if (
            checkResult.checkedCount > 0 &&
            checkResult.failedCount == checkResult.checkedCount &&
            runAttemptCount < MAX_RETRY_ATTEMPTS
        ) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 2
    }
}

object OngoingEpisodeTrackerScheduler {

    const val WORK_NAME = "anistation_ongoing_episode_tracker"
    const val WORK_TAG = "ongoing_episode_tracker"

    fun buildConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun buildPeriodicRequest(intervalHours: Int): PeriodicWorkRequest {
        val sanitizedHours = AppSettings.sanitizeOngoingTrackerIntervalHours(intervalHours)
        return PeriodicWorkRequestBuilder<OngoingEpisodeTrackerWorker>(
            sanitizedHours.toLong(),
            TimeUnit.HOURS,
        )
            .setConstraints(buildConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(WORK_TAG)
            .build()
    }

    fun syncSchedule(
        context: Context,
        enabled: Boolean,
        intervalHours: Int,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
    ) {
        val workManager = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull()
            ?: return
        if (!enabled) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = buildPeriodicRequest(intervalHours)
        workManager.enqueueUniquePeriodicWork(WORK_NAME, policy, request)
    }
}
