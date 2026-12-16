package com.anistation.tv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource

/**
 * Publishes active playback progress and new ongoing episodes to the Android TV "Watch Next" launcher channel.
 * Safely degrades to a no-op on devices/ROMs (e.g. YaOS or phones) without Android TV provider support.
 */
object WatchNextManager {

    internal fun resolveWatchNextType(isCompleted: Boolean, overrideType: Int? = null): Int =
        overrideType ?: if (isCompleted) {
            TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT
        } else {
            TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE
        }

    internal fun buildWatchNextTitle(animeTitle: String, episodeNumber: String): String =
        "$animeTitle — Серия $episodeNumber"

    @JvmOverloads
    @SuppressLint("RestrictedApi")
    fun updateWatchNext(
        context: Context,
        anime: AnimeItem,
        episode: EpisodeSource,
        positionMs: Long,
        durationMs: Long,
        isCompleted: Boolean,
        watchNextTypeOverride: Int? = null,
    ) {
        runCatching {
            val watchNextType = resolveWatchNextType(isCompleted, watchNextTypeOverride)
            val builder = WatchNextProgram.Builder()
                .setType(TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE)
                .setWatchNextType(watchNextType)
                .setLastEngagementTimeUtcMillis(System.currentTimeMillis())
                .setTitle(buildWatchNextTitle(anime.title, episode.numberLabel))
                .setDescription(episode.translationName.ifBlank { anime.description.take(120) })
                .setIntentUri(Uri.parse("anistation://anime/${anime.providerId}/${anime.id}"))
                .setInternalProviderId(anime.compositeKey)

            if (anime.posterUrl.isNotBlank()) {
                builder.setPosterArtUri(Uri.parse(anime.posterUrl))
            }
            if (durationMs > 0L) {
                builder.setDurationMillis(durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            if (positionMs > 0L && !isCompleted && watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE) {
                builder.setLastPlaybackPositionMillis(positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }

            val program = builder.build()
            val resolver = context.contentResolver
            val existingRowId = findWatchNextRowId(context, anime.compositeKey)

            val values = program.toContentValues()
            if (existingRowId != null) {
                resolver.update(
                    TvContractCompat.buildWatchNextProgramUri(existingRowId),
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

    @SuppressLint("RestrictedApi")
    fun removeWatchNext(context: Context, compositeKey: String) {
        runCatching {
            val rowId = findWatchNextRowId(context, compositeKey) ?: return@runCatching
            context.contentResolver.delete(
                TvContractCompat.buildWatchNextProgramUri(rowId),
                null,
                null,
            )
        }
    }

    @SuppressLint("RestrictedApi")
    private fun findWatchNextRowId(context: Context, compositeKey: String): Long? {
        val projection = arrayOf(
            TvContractCompat.WatchNextPrograms._ID,
            TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
        )
        context.contentResolver.query(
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
                    if (cursor.getString(providerIdIdx) == compositeKey) {
                        return cursor.getLong(idIdx)
                    }
                }
            }
        }
        return null
    }
}
