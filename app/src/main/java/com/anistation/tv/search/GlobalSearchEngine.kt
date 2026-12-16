package com.anistation.tv.search

import android.app.SearchManager
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.provider.BaseColumns
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.data.local.LibraryAnimeEntity
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.WatchListType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class GlobalSearchResultItem(
    val item: AnimeItem,
    val subtitle: String,
    val isLocal: Boolean,
)

/**
 * Hybrid search engine for Android TV global search (#48):
 * 1. Instant local lookup in Room (watch history + library for active profile).
 * 2. Parallel online search across active providers with a strict timeout (~1.8s)
 *    so slow/offline providers never block local matches or fast providers.
 * 3. Deduplication across local + online providers and Android TV MatrixCursor formatting.
 */
class GlobalSearchEngine(
    private val repository: AnimeRepository,
    private val onlineTimeoutMs: Long = DEFAULT_ONLINE_TIMEOUT_MS,
) {

    suspend fun search(rawQuery: String, limit: Int = DEFAULT_LIMIT): List<GlobalSearchResultItem> {
        val query = rawQuery.trim()
        if (query.isEmpty()) return emptyList()
        val cap = limit.coerceIn(1, MAX_LIMIT)

        val enabledIds = repository.settingsStore.current().enabledProviders
        val activeProviders = repository.registry.activeProviders(enabledIds)

        return supervisorScope {
            val localDeferred = async(Dispatchers.IO) {
                runCatching { repository.getLocalSearchSnapshot() }
                    .getOrDefault(emptyList<AnimeWatchStateEntity>() to emptyList<LibraryAnimeEntity>())
            }

            val onlineByProvider = ConcurrentHashMap<String, List<AnimeItem>>()
            val onlineJobs = activeProviders.map { provider ->
                async(Dispatchers.IO) {
                    val items = runCatching { provider.search(query) }
                        .onFailure { err ->
                            if (err is CancellationException) throw err
                        }
                        .getOrDefault(emptyList())
                    onlineByProvider[provider.id] = items
                }
            }

            withTimeoutOrNull(onlineTimeoutMs) {
                onlineJobs.awaitAll()
            }
            onlineJobs.forEach { job ->
                if (job.isActive) job.cancel()
            }

            val (watchStates, libraryEntries) = localDeferred.await()

            val onlineByCompositeKey = LinkedHashMap<String, AnimeItem>()
            activeProviders.forEach { provider ->
                onlineByProvider[provider.id].orEmpty().forEach { item ->
                    onlineByCompositeKey.putIfAbsent(item.compositeKey, item)
                }
            }

            val results = ArrayList<GlobalSearchResultItem>(cap)
            val seenCompositeKeys = HashSet<String>()
            val seenNormalizedTitles = HashSet<String>()
            val seenShikimoriIds = HashSet<Int>()

            fun tryAddResult(candidate: GlobalSearchResultItem): Boolean {
                if (results.size >= cap) return false
                val item = candidate.item
                if (!seenCompositeKeys.add(item.compositeKey)) return false

                val normTitle = normalizeTitle(item.title)
                if (normTitle.isNotEmpty() && normTitle in seenNormalizedTitles) {
                    return false
                }
                val shikiId = item.shikimoriId?.takeIf { it > 0 }
                if (shikiId != null && shikiId in seenShikimoriIds) {
                    return false
                }

                if (normTitle.isNotEmpty()) seenNormalizedTitles.add(normTitle)
                if (shikiId != null) seenShikimoriIds.add(shikiId)
                results.add(candidate)
                return true
            }

            val libraryByKey = libraryEntries.associateBy { it.compositeKey }
            val needle = query.lowercase()
            val normNeedle = normalizeTitle(query)

            fun matchesQuery(title: String): Boolean {
                if (title.lowercase().contains(needle)) return true
                if (normNeedle.isNotEmpty() && normalizeTitle(title).contains(normNeedle)) return true
                return false
            }

            // 1. Local watch history matches first (prioritize active Continue Watching / Watching)
            val sortedWatchMatches = watchStates
                .filter { matchesQuery(it.title) }
                .sortedWith(
                    compareBy<AnimeWatchStateEntity>(
                        { it.isSeriesCompleted || it.isDismissedFromContinueWatching },
                        { -(it.updatedAtMs) },
                    ),
                )

            for (ws in sortedWatchMatches) {
                if (results.size >= cap) break
                val online = onlineByCompositeKey[ws.compositeKey]
                val lib = libraryByKey[ws.compositeKey]
                val item = AnimeItem(
                    providerId = ws.providerId,
                    id = ws.animeId,
                    title = ws.title,
                    originalTitle = online?.originalTitle,
                    posterUrl = ws.posterUrl.ifBlank { online?.posterUrl.orEmpty() },
                    year = lib?.year ?: online?.year,
                    rating = lib?.rating ?: online?.rating,
                    shikimoriId = online?.shikimoriId,
                )
                val providerLabel = repository.registry.get(ws.providerId)?.displayName ?: ws.providerId
                val subtitle = buildLocalWatchSubtitle(ws, providerLabel)
                tryAddResult(GlobalSearchResultItem(item = item, subtitle = subtitle, isLocal = true))
            }

            // 2. Local library bookmarks not already added via watch history
            for (lib in libraryEntries) {
                if (results.size >= cap) break
                if (!matchesQuery(lib.title)) continue
                val online = onlineByCompositeKey[lib.compositeKey]
                val item = AnimeItem(
                    providerId = lib.providerId,
                    id = lib.animeId,
                    title = lib.title,
                    originalTitle = online?.originalTitle,
                    posterUrl = lib.posterUrl.ifBlank { online?.posterUrl.orEmpty() },
                    year = lib.year ?: online?.year,
                    rating = lib.rating ?: online?.rating,
                    shikimoriId = online?.shikimoriId,
                )
                val providerLabel = repository.registry.get(lib.providerId)?.displayName ?: lib.providerId
                val subtitle = buildLocalLibrarySubtitle(lib, providerLabel)
                tryAddResult(GlobalSearchResultItem(item = item, subtitle = subtitle, isLocal = true))
            }

            // 3. Online search results across enabled providers
            for (provider in activeProviders) {
                if (results.size >= cap) break
                val providerItems = onlineByProvider[provider.id].orEmpty()
                for (item in providerItems) {
                    if (results.size >= cap) break
                    val subtitle = buildOnlineSubtitle(item, provider.displayName)
                    tryAddResult(GlobalSearchResultItem(item = item, subtitle = subtitle, isLocal = false))
                }
            }

            results
        }
    }

    companion object {
        const val DEFAULT_ONLINE_TIMEOUT_MS = 1_800L
        const val DEFAULT_LIMIT = 20
        const val MAX_LIMIT = 50

        val SUGGEST_CURSOR_COLUMNS = arrayOf(
            BaseColumns._ID,
            SearchManager.SUGGEST_COLUMN_TEXT_1,
            SearchManager.SUGGEST_COLUMN_TEXT_2,
            SearchManager.SUGGEST_COLUMN_RESULT_CARD_IMAGE,
            SearchManager.SUGGEST_COLUMN_INTENT_DATA,
            SearchManager.SUGGEST_COLUMN_INTENT_ACTION,
        )

        fun buildDeepLinkUri(providerId: String, animeId: String): String =
            "anistation://anime/${Uri.encode(providerId)}/${Uri.encode(animeId)}"

        fun buildSuggestCursor(results: List<GlobalSearchResultItem>): MatrixCursor {
            val cursor = MatrixCursor(SUGGEST_CURSOR_COLUMNS, results.size)
            results.forEachIndexed { index, entry ->
                val item = entry.item
                cursor.addRow(
                    arrayOf<Any?>(
                        index.toLong() + 1L,
                        item.title,
                        entry.subtitle,
                        item.posterUrl.takeIf { it.isNotBlank() },
                        buildDeepLinkUri(item.providerId, item.id),
                        Intent.ACTION_VIEW,
                    ),
                )
            }
            return cursor
        }

        internal fun normalizeTitle(raw: String): String =
            raw.lowercase()
                .replace('ё', 'е')
                .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
                .trim()

        internal fun buildLocalWatchSubtitle(
            ws: AnimeWatchStateEntity,
            providerLabel: String,
        ): String = buildList {
            if (ws.newEpisodesCount > 0) {
                add("+${ws.newEpisodesCount} нов.")
            } else if (!ws.isSeriesCompleted && !ws.isDismissedFromContinueWatching) {
                add("Продолжить")
            } else {
                add("История")
            }
            if (ws.lastEpisodeNumber.isNotBlank()) {
                add("Серия ${ws.lastEpisodeNumber}")
            }
            add(providerLabel)
        }.joinToString(" • ")

        internal fun buildLocalLibrarySubtitle(
            lib: LibraryAnimeEntity,
            providerLabel: String,
        ): String {
            val listLabel = runCatching { WatchListType.valueOf(lib.listType).labelRu }.getOrNull()
                ?: "Библиотека"
            return buildList {
                add(listLabel)
                lib.year?.let { add(it.toString()) }
                add(providerLabel)
            }.joinToString(" • ")
        }

        internal fun buildOnlineSubtitle(
            item: AnimeItem,
            providerLabel: String,
        ): String = buildList {
            item.year?.let { add(it.toString()) }
            item.rating?.takeIf { it > 0.0 }?.let { add("★ ${String.format(Locale.US, "%.1f", it)}") }
            item.status?.takeIf { it.isNotBlank() }?.let { add(it) }
            add(providerLabel)
        }.joinToString(" • ")
    }
}
