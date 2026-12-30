package com.anistation.tv.tv

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.TvContractCompat.PreviewProgramColumns
import androidx.tvprovider.media.tv.WatchNextProgram
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource
import java.util.Locale

internal data class WatchNextEntry(
    val rowId: Long,
    val isBrowsable: Boolean,
)

/**
 * Publishes active playback progress and new ongoing episodes to the Android TV / Google TV
 * "Watch Next" launcher channel.
 *
 * Handles:
 * - Browsable-flag lifecycle: if the user previously dismissed a card on the launcher
 *   (`COLUMN_BROWSABLE == 0`), the stale hidden row is deleted and freshly inserted so the title
 *   reappears instead of staying invisibly updated.
 * - Both 2:3 vertical posters (classic Android TV) and 16:9 wide thumbnails (Google TV) plus rich
 *   metadata (genre, release year, star rating, episode number/title).
 * - Safe degradation to a no-op on devices/ROMs (e.g. YaOS or phones) without TV provider support.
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

    internal fun formatStarRating(ratingOutOfTen: Double?): String? {
        val raw = ratingOutOfTen?.takeIf { it > 0.0 } ?: return null
        val stars = (raw / 2.0).coerceIn(0.5, 5.0)
        return String.format(Locale.US, "%.1f", stars)
    }

    internal fun parseCompositeKey(compositeKey: String?): Pair<String, String>? {
        val trimmed = compositeKey?.trim().orEmpty()
        val idx = trimmed.indexOf(':')
        if (idx <= 0 || idx >= trimmed.lastIndex) return null
        val providerId = trimmed.substring(0, idx).trim()
        val animeId = trimmed.substring(idx + 1).trim()
        if (providerId.isEmpty() || animeId.isEmpty()) return null
        return providerId to animeId
    }

    @SuppressLint("RestrictedApi")
    internal fun buildProgram(
        anime: AnimeItem,
        episode: EpisodeSource,
        positionMs: Long,
        durationMs: Long,
        isCompleted: Boolean,
        watchNextTypeOverride: Int? = null,
        engagementTimeMs: Long = System.currentTimeMillis(),
    ): WatchNextProgram {
        val watchNextType = resolveWatchNextType(isCompleted, watchNextTypeOverride)
        val builder = WatchNextProgram.Builder()
            .setType(TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE)
            .setWatchNextType(watchNextType)
            .setLastEngagementTimeUtcMillis(engagementTimeMs)
            .setTitle(buildWatchNextTitle(anime.title, episode.numberLabel))
            .setDescription(episode.translationName.ifBlank { anime.description.take(120) })
            .setIntentUri(Uri.parse("anistation://anime/${anime.providerId}/${anime.id}"))
            .setInternalProviderId(anime.compositeKey)
            .setSearchable(true)
            .setLive(false)

        if (anime.posterUrl.isNotBlank()) {
            builder
                .setPosterArtUri(Uri.parse(anime.posterUrl))
                .setPosterArtAspectRatio(PreviewProgramColumns.ASPECT_RATIO_2_3)
        }
        val backdrop = anime.backdropUrl?.trim().orEmpty()
        if (backdrop.isNotBlank()) {
            builder
                .setThumbnailUri(Uri.parse(backdrop))
                .setThumbnailAspectRatio(PreviewProgramColumns.ASPECT_RATIO_16_9)
        }
        anime.year?.takeIf { it > 1900 }?.let { year ->
            builder.setReleaseDate(year.toString())
        }
        val genreText = anime.genres.map { it.trim() }.filter { it.isNotEmpty() }.take(3).joinToString(", ")
        if (genreText.isNotEmpty()) {
            builder.setGenre(genreText)
        }
        formatStarRating(anime.rating)?.let { stars ->
            builder
                .setReviewRatingStyle(TvContractCompat.WatchNextPrograms.REVIEW_RATING_STYLE_STARS)
                .setReviewRating(stars)
        }
        val episodeNum = episode.numberSort.toInt()
        if (episodeNum > 0) {
            builder.setEpisodeNumber(episodeNum)
        }
        episode.title?.trim()?.takeIf { it.isNotEmpty() }?.let { epTitle ->
            builder.setEpisodeTitle(epTitle)
        }
        if (durationMs > 0L) {
            builder.setDurationMillis(durationMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
        if (positionMs > 0L && !isCompleted && watchNextType == TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE) {
            builder.setLastPlaybackPositionMillis(positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
        }
        return builder.build()
    }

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
            val program = buildProgram(
                anime = anime,
                episode = episode,
                positionMs = positionMs,
                durationMs = durationMs,
                isCompleted = isCompleted,
                watchNextTypeOverride = watchNextTypeOverride,
            )
            val resolver = context.contentResolver
            val existing = findWatchNextEntry(context, anime.compositeKey)
            val values = program.toContentValues()

            when {
                existing != null && !existing.isBrowsable -> {
                    // Launcher hid this card (browsable == 0); delete and re-insert so it becomes visible again.
                    resolver.delete(
                        TvContractCompat.buildWatchNextProgramUri(existing.rowId),
                        null,
                        null,
                    )
                    resolver.insert(
                        TvContractCompat.WatchNextPrograms.CONTENT_URI,
                        values,
                    )
                }

                existing != null -> {
                    resolver.update(
                        TvContractCompat.buildWatchNextProgramUri(existing.rowId),
                        values,
                        null,
                        null,
                    )
                }

                else -> {
                    resolver.insert(
                        TvContractCompat.WatchNextPrograms.CONTENT_URI,
                        values,
                    )
                }
            }
        }
    }

    @SuppressLint("RestrictedApi")
    fun removeWatchNext(context: Context, compositeKey: String) {
        runCatching {
            val existing = findWatchNextEntry(context, compositeKey) ?: return@runCatching
            deleteByRowId(context, existing.rowId)
        }
    }

    @SuppressLint("RestrictedApi")
    internal fun deleteByRowId(context: Context, rowId: Long): Boolean = runCatching {
        context.contentResolver.delete(
            TvContractCompat.buildWatchNextProgramUri(rowId),
            null,
            null,
        ) > 0
    }.getOrDefault(false)

    @SuppressLint("RestrictedApi")
    internal fun findCompositeKeyByRowId(context: Context, rowId: Long): String? = runCatching {
        val projection = arrayOf(
            TvContractCompat.WatchNextPrograms._ID,
            TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
        )
        context.contentResolver.query(
            TvContractCompat.buildWatchNextProgramUri(rowId),
            projection,
            null,
            null,
            null,
        )?.use { cursor ->
            val providerIdIdx = cursor.getColumnIndex(
                TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            )
            if (providerIdIdx >= 0 && cursor.moveToFirst()) {
                return@runCatching cursor.getString(providerIdIdx)?.takeIf { it.isNotBlank() }
            }
        }
        null
    }.getOrNull()

    @SuppressLint("RestrictedApi")
    internal fun findWatchNextEntry(context: Context, compositeKey: String): WatchNextEntry? {
        val projection = arrayOf(
            TvContractCompat.WatchNextPrograms._ID,
            TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
            TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE,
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
            val browsableIdx = cursor.getColumnIndex(
                TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE,
            )
            if (idIdx >= 0 && providerIdIdx >= 0) {
                while (cursor.moveToNext()) {
                    if (cursor.getString(providerIdIdx) == compositeKey) {
                        val isBrowsable = if (browsableIdx >= 0) cursor.getInt(browsableIdx) != 0 else true
                        return WatchNextEntry(
                            rowId = cursor.getLong(idIdx),
                            isBrowsable = isBrowsable,
                        )
                    }
                }
            }
        }
        return null
    }
}
