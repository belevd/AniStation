package com.anistation.tv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource

/**
 * Publishes active playback progress to the Android TV "Watch Next" launcher channel.
 * Safely degrades to a no-op on devices/ROMs (e.g. YaOS or phones) without Android TV provider support.
 */
object WatchNextManager {

    @SuppressLint("RestrictedApi")
    fun updateWatchNext(
        context: Context,
        anime: AnimeItem,
        episode: EpisodeSource,
        positionMs: Long,
        durationMs: Long,
        isCompleted: Boolean,
    ) {
        runCatching {
            val builder = WatchNextProgram.Builder()
                .setType(TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE)
                .setWatchNextType(
                    if (isCompleted) {
                        TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
                    } else {
                        TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
                    },
                )
                .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                .setTitle("${anime.title} — Серия ${episode.numberLabel}")
                .setDescription(episode.translationName.ifBlank { anime.description.take(120) })
                .setIntentUri(Uri.parse("anistation://anime/${anime.providerId}/${anime.id}"))
                .setInternalProviderId(anime.compositeKey)

            if (anime.posterUrl.isNotBlank()) {
                builder.setPosterArtUri(Uri.parse(anime.posterUrl))
            }
            if (durationMs > 0L) {
                builder.setDurationMillis(durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            if (positionMs > 0L && !isCompleted) {
                builder.setLastPlaybackPositionMillis(positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }

            val program = builder.build()
            val resolver = context.contentResolver
            val projection = arrayOf(
                TvContractCompat.WatchNextPrograms._ID,
                TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            )

            var existingRowId: Long? = null
            resolver.query(
                TvContractCompat.WatchNextPrograms.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndex(TvContractCompat.WatchNextPrograms._ID)
                val providerIdIdx = cursor.getColumnIndex(
                    TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                )
                if (idIdx >= 0 && providerIdIdx >= 0) {
                    while (cursor.moveToNext()) {
                        if (cursor.getString(providerIdIdx) == anime.compositeKey) {
                            existingRowId = cursor.getLong(idIdx)
                            break
                        }
                    }
                }
            }

            val values = program.toContentValues()
            val rowId = existingRowId
            if (rowId != null) {
                resolver.update(
                    TvContractCompat.buildWatchNextProgramUri(rowId),
                    values,
                    null,
                    null,
                )
            } else {
                resolver.insert(
                    TvContractCompat.WatchNextPrograms.CONTENT_URI,
                    values,
                )
            }
        }
    }
}
