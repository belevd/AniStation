package com.anistation.tv.tv

import android.annotation.SuppressLint
import android.app.Application
import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.TvContractCompat.PreviewProgramColumns
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.EpisodeSource
import com.anistation.tv.ui.components.isTvMenuKeyCode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class WatchNextManagerTest {

    private lateinit var provider: FakeTvWatchNextProvider
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        provider = Robolectric.setupContentProvider(
            FakeTvWatchNextProvider::class.java,
            TvContractCompat.AUTHORITY,
        )
    }

    @Test
    @SuppressLint("RestrictedApi")
    fun buildProgram_populates16x9ThumbnailPosterAndRichMetadata() {
        val anime = sampleAnime()
        val episode = sampleEpisode()

        val program = WatchNextManager.buildProgram(
            anime = anime,
            episode = episode,
            positionMs = 120_000L,
            durationMs = 1_440_000L,
            isCompleted = false,
            engagementTimeMs = 1_700_000_000_000L,
        )
        val cv = program.toContentValues()

        assertEquals("Фрирен — Серия 5", cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_TITLE))
        assertEquals(anime.posterUrl, cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_POSTER_ART_URI))
        assertEquals(
            PreviewProgramColumns.ASPECT_RATIO_2_3,
            cv.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO),
        )
        assertEquals(anime.backdropUrl, cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_THUMBNAIL_URI))
        assertEquals(
            PreviewProgramColumns.ASPECT_RATIO_16_9,
            cv.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO),
        )
        assertEquals("2023", cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_RELEASE_DATE))
        assertEquals("Фэнтези, Приключения, Драма", cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_GENRE))
        assertEquals("4.6", cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_REVIEW_RATING))
        assertEquals("5", cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER))
        assertEquals("Призраки мёртвых", cv.getAsString(TvContractCompat.WatchNextPrograms.COLUMN_EPISODE_TITLE))
        assertEquals(120_000, cv.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS))
    }

    @Test
    fun updateWatchNext_updatesInPlaceWhenBrowsable() {
        val anime = sampleAnime()
        WatchNextManager.updateWatchNext(context, anime, sampleEpisode(), 60_000L, 1_440_000L, false)
        assertEquals(1, provider.rows.size)
        val firstRowId = provider.rows.keys.single()

        WatchNextManager.updateWatchNext(context, anime, sampleEpisode(number = 6), 90_000L, 1_440_000L, false)
        assertEquals(1, provider.rows.size)
        assertEquals(firstRowId, provider.rows.keys.single())
        assertEquals(1, provider.updateCount)
        assertEquals(0, provider.deleteCount)
    }

    @Test
    @SuppressLint("RestrictedApi")
    fun updateWatchNext_deletesAndReinsertsWhenLauncherMarkedNotBrowsable() {
        val anime = sampleAnime()
        WatchNextManager.updateWatchNext(context, anime, sampleEpisode(), 60_000L, 1_440_000L, false)
        val hiddenRowId = provider.rows.keys.single()

        // Simulate Android TV / Google TV launcher hiding the dismissed card (browsable = 0)
        provider.rows[hiddenRowId]!!.put(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE, 0)

        WatchNextManager.updateWatchNext(context, anime, sampleEpisode(number = 6), 10_000L, 1_440_000L, false)

        assertEquals(1, provider.deleteCount)
        assertEquals(0, provider.updateCount)
        assertEquals(1, provider.rows.size)
        val newRowId = provider.rows.keys.single()
        assertTrue("Re-inserted row must receive a fresh ID", newRowId != hiddenRowId)
        assertEquals(1, provider.rows[newRowId]!!.getAsInteger(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE))
    }

    @Test
    fun dismissReceiver_deletesProviderRowAndNotifiesRepository() = runBlocking {
        val anime = sampleAnime()
        WatchNextManager.updateWatchNext(context, anime, sampleEpisode(), 45_000L, 1_440_000L, false)
        val rowId = provider.rows.keys.single()

        var dismissedPair: Pair<String, String>? = null
        val handled = WatchNextDismissReceiver.handleDismiss(
            context = context,
            programId = rowId,
            onDismissAnime = { providerId, animeId ->
                dismissedPair = providerId to animeId
            },
        )

        assertTrue(handled)
        assertEquals("yummy" to "frieren-1", dismissedPair)
        assertTrue(provider.rows.isEmpty())
    }

    @Test
    fun parseCompositeKey_andMenuKeyCodes_behaveAccurately() {
        assertEquals("yummy" to "123", WatchNextManager.parseCompositeKey("yummy:123"))
        assertEquals("anilibria" to "foo:bar", WatchNextManager.parseCompositeKey("anilibria:foo:bar"))
        assertNull(WatchNextManager.parseCompositeKey("invalid"))
        assertNull(WatchNextManager.parseCompositeKey(":missing"))
        assertNull(WatchNextManager.parseCompositeKey("missing:"))

        assertTrue(isTvMenuKeyCode(KeyEvent.KEYCODE_MENU))
        assertTrue(isTvMenuKeyCode(KeyEvent.KEYCODE_TV_CONTENTS_MENU))
        assertTrue(isTvMenuKeyCode(KeyEvent.KEYCODE_TV_MEDIA_CONTEXT_MENU))
        assertFalse(isTvMenuKeyCode(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(isTvMenuKeyCode(KeyEvent.KEYCODE_BACK))
        assertNotNull(WatchNextManager.formatStarRating(9.2))
        assertNull(WatchNextManager.formatStarRating(null))
    }

    private fun sampleAnime(): AnimeItem = AnimeItem(
        providerId = "yummy",
        id = "frieren-1",
        title = "Фрирен",
        posterUrl = "https://example.com/poster.jpg",
        backdropUrl = "https://example.com/backdrop.jpg",
        year = 2023,
        rating = 9.2,
        genres = listOf("Фэнтези", "Приключения", "Драма", "Повседневность"),
        description = "Путешествие эльфийки после победы над королём демонов.",
    )

    private fun sampleEpisode(number: Int = 5): EpisodeSource = EpisodeSource(
        id = "ep-$number",
        numberSort = number.toDouble(),
        numberLabel = number.toString(),
        title = "Призраки мёртвых",
        translationName = "AniLibria",
        playerName = "AniLibria HLS",
    )

    @SuppressLint("RestrictedApi")
    class FakeTvWatchNextProvider : ContentProvider() {
        val rows = linkedMapOf<Long, ContentValues>()
        private var nextId = 100L
        var updateCount = 0
        var deleteCount = 0

        override fun onCreate(): Boolean = true

        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor {
            val cols = projection ?: arrayOf(
                TvContractCompat.WatchNextPrograms._ID,
                TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE,
            )
            val cursor = MatrixCursor(cols)
            val singleId = runCatching { ContentUris.parseId(uri) }.getOrNull()
            val matching = if (singleId != null && singleId >= 0L) {
                rows[singleId]?.let { mapOf(singleId to it) }.orEmpty()
            } else {
                rows
            }
            for ((id, values) in matching) {
                val row = cols.map { col ->
                    when (col) {
                        TvContractCompat.WatchNextPrograms._ID -> id
                        TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE ->
                            values.getAsInteger(col) ?: 1
                        else -> values.get(col)
                    }
                }.toTypedArray()
                cursor.addRow(row)
            }
            return cursor
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            val id = nextId++
            val copy = ContentValues(values ?: ContentValues())
            if (!copy.containsKey(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE)) {
                copy.put(TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE, 1)
            }
            rows[id] = copy
            return ContentUris.withAppendedId(TvContractCompat.WatchNextPrograms.CONTENT_URI, id)
        }

        override fun update(
            uri: Uri,
            values: ContentValues?,
            selection: String?,
            selectionArgs: Array<out String>?,
        ): Int {
            val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return 0
            val existing = rows[id] ?: return 0
            if (values != null) {
                existing.putAll(values)
            }
            updateCount++
            return 1
        }

        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            val id = runCatching { ContentUris.parseId(uri) }.getOrNull() ?: return 0
            val removed = rows.remove(id)
            if (removed != null) {
                deleteCount++
                return 1
            }
            return 0
        }

        override fun getType(uri: Uri): String? = null
    }
}
