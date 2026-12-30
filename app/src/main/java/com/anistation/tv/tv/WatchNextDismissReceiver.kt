package com.anistation.tv.tv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.tvprovider.media.tv.TvContractCompat
import com.anistation.tv.AniStationApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Listens for Android TV / Google TV launcher dismissals from the "Watch Next" row
 * (`ACTION_WATCH_NEXT_PROGRAM_BROWSABLE_DISABLED`).
 *
 * Deletes the stale non-browsable row from the TV provider and marks the title as dismissed
 * from AniStation's "Continue Watching" row so both surfaces stay in sync.
 */
class WatchNextDismissReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != TvContractCompat.ACTION_WATCH_NEXT_PROGRAM_BROWSABLE_DISABLED) return

        val programId = intent.getLongExtra(TvContractCompat.EXTRA_WATCH_NEXT_PROGRAM_ID, -1L)
        if (programId < 0L) return

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                handleDismiss(appContext, programId)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        internal suspend fun handleDismiss(
            context: Context,
            programId: Long,
            onDismissAnime: (suspend (providerId: String, animeId: String) -> Unit)? = null,
        ): Boolean {
            val compositeKey = WatchNextManager.findCompositeKeyByRowId(context, programId)
            WatchNextManager.deleteByRowId(context, programId)

            val parsed = WatchNextManager.parseCompositeKey(compositeKey) ?: return false
            val (providerId, animeId) = parsed
            runCatching {
                if (onDismissAnime != null) {
                    onDismissAnime(providerId, animeId)
                } else {
                    val app = context.applicationContext as? AniStationApp
                    app?.repository?.setDismissedFromContinueWatching(
                        providerId = providerId,
                        animeId = animeId,
                        dismissed = true,
                    )
                }
            }
            return true
        }
    }
}
