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
import com.anistation.tv.data.recommendation.CfSyncResult
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * Periodic background worker that checks the dedicated `cf-model-latest` data channel
 * and silently updates the local Collaborative Filtering binary index (`rec-cf-v1.bin`)
 * without requiring an app APK update (ADR-0012).
 */
class CfModelSyncWorker @JvmOverloads constructor(
    appContext: Context,
    workerParams: WorkerParameters,
    private val repositoryOverride: AnimeRepository? = null,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val repository = repositoryOverride
            ?: (applicationContext as? AniStationApp)?.repository
            ?: return Result.success()

        val syncRes = runCatching {
            repository.syncCfModelIfNeeded(force = false)
        }.getOrElse { err ->
            if (err is CancellationException) throw err
            return if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
        }

        return syncRes.fold(
            onSuccess = { outcome ->
                if (outcome is CfSyncResult.Updated) {
                    runCatching { repository.refreshRecommendations(force = true) }
                }
                Result.success()
            },
            onFailure = {
                // Non-fatal: app stays fully operational on Live Layer A even if GitHub is unreachable
                if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
            },
        )
    }

    companion object {
        private const val MAX_RETRY_ATTEMPTS = 2
    }
}

object CfModelSyncScheduler {

    const val WORK_NAME = "anistation_cf_model_sync"
    const val WORK_TAG = "cf_model_sync"
    const val DEFAULT_INTERVAL_DAYS = 7L

    fun buildConstraints(): Constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun buildPeriodicRequest(intervalDays: Long = DEFAULT_INTERVAL_DAYS): PeriodicWorkRequest =
        PeriodicWorkRequestBuilder<CfModelSyncWorker>(
            intervalDays.coerceAtLeast(1L),
            TimeUnit.DAYS,
        )
            .setConstraints(buildConstraints())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .addTag(WORK_TAG)
            .build()

    fun ensureScheduled(
        context: Context,
        policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.KEEP,
    ) {
        val workManager = runCatching { WorkManager.getInstance(context.applicationContext) }.getOrNull()
            ?: return
        workManager.enqueueUniquePeriodicWork(WORK_NAME, policy, buildPeriodicRequest())
    }
}
