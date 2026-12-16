package com.anistation.tv.search

import android.app.SearchManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.UriMatcher
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.anistation.tv.AniStationApp
import com.anistation.tv.data.AnimeRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/**
 * Android TV Global Search ContentProvider (#48).
 * Responds to [SearchManager.SUGGEST_URI_PATH_QUERY] queries with a [MatrixCursor]
 * backed by [GlobalSearchEngine] (instant Room match + bounded-timeout online search)
 * and deep-links each suggestion to `anistation://anime/{providerId}/{animeId}`.
 */
class AnimeSearchSuggestProvider : ContentProvider() {

    private var authority: String = DEFAULT_AUTHORITY
    private var uriMatcher: UriMatcher = buildMatcher(DEFAULT_AUTHORITY)

    override fun attachInfo(context: Context?, info: ProviderInfo?) {
        val resolvedAuthority = info?.authority?.takeIf { it.isNotBlank() }
            ?: context?.let { "${it.packageName}.search" }
            ?: DEFAULT_AUTHORITY
        authority = resolvedAuthority
        uriMatcher = buildMatcher(resolvedAuthority)
        super.attachInfo(context, info)
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val isSuggestUri = uriMatcher.match(uri) == URI_MATCH_SUGGEST ||
            uri.pathSegments.firstOrNull() == SearchManager.SUGGEST_URI_PATH_QUERY
        if (!isSuggestUri) {
            return MatrixCursor(GlobalSearchEngine.SUGGEST_CURSOR_COLUMNS, 0)
        }

        val query = extractSearchQuery(uri, selectionArgs)
        if (query.isBlank()) {
            return MatrixCursor(GlobalSearchEngine.SUGGEST_CURSOR_COLUMNS, 0)
        }

        val limit = uri.getQueryParameter("limit")
            ?.toIntOrNull()
            ?.coerceIn(1, GlobalSearchEngine.MAX_LIMIT)
            ?: GlobalSearchEngine.DEFAULT_LIMIT

        val repository = testRepositoryOverride
            ?: (context?.applicationContext as? AniStationApp)?.repository
            ?: return MatrixCursor(GlobalSearchEngine.SUGGEST_CURSOR_COLUMNS, 0)

        val timeoutMs = testOnlineTimeoutMsOverride ?: GlobalSearchEngine.DEFAULT_ONLINE_TIMEOUT_MS
        val engine = GlobalSearchEngine(
            repository = repository,
            onlineTimeoutMs = timeoutMs,
        )

        val results = runBlocking(Dispatchers.IO) {
            engine.search(rawQuery = query, limit = limit)
        }
        return GlobalSearchEngine.buildSuggestCursor(results)
    }

    override fun getType(uri: Uri): String? = SearchManager.SUGGEST_MIME_TYPE

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    companion object {
        private const val DEFAULT_AUTHORITY = "com.anistation.tv.search"
        private const val URI_MATCH_SUGGEST = 1

        @Volatile
        internal var testRepositoryOverride: AnimeRepository? = null

        @Volatile
        internal var testOnlineTimeoutMsOverride: Long? = null

        private fun buildMatcher(authority: String): UriMatcher = UriMatcher(UriMatcher.NO_MATCH).apply {
            addURI(authority, SearchManager.SUGGEST_URI_PATH_QUERY, URI_MATCH_SUGGEST)
            addURI(authority, "${SearchManager.SUGGEST_URI_PATH_QUERY}/*", URI_MATCH_SUGGEST)
        }

        internal fun extractSearchQuery(uri: Uri, selectionArgs: Array<out String>?): String {
            val fromArgs = selectionArgs?.firstOrNull()?.trim()
            if (!fromArgs.isNullOrEmpty()) return fromArgs

            val segments = uri.pathSegments
            val suggestIdx = segments.indexOf(SearchManager.SUGGEST_URI_PATH_QUERY)
            if (suggestIdx >= 0 && suggestIdx + 1 < segments.size) {
                val fromSegment = segments[suggestIdx + 1].trim()
                if (fromSegment.isNotEmpty()) return fromSegment
            }

            return uri.getQueryParameter("q")?.trim().orEmpty()
        }
    }
}
