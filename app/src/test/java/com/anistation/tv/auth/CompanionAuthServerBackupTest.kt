package com.anistation.tv.auth

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.data.BackupImportMode
import com.anistation.tv.data.local.AnimeWatchStateEntity
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.testing.TestTvHarness
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CompanionAuthServerBackupTest {

    private lateinit var harness: TestTvHarness

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        harness = TestTvHarness(context)
    }

    @After
    fun tearDown() {
        harness.close()
    }

    @Test
    fun backupEndpointsExportPreviewMergeAndRequireConfirmForReplace() = runBlocking {
        harness.settingsStore.saveYummySession(
            userToken = "HTTP_SECRET_TOKEN",
            appToken = "HTTP_APP_TOKEN",
            userId = 55L,
            nickname = "HttpUser",
            avatarUrl = "",
        )
        harness.repository.setAnimeListStatus(
            AnimeItem(providerId = "yummy", id = "frieren", title = "Фрирен"),
            WatchListType.WATCHING,
        )

        var importedCallbackCount = 0
        val server = CompanionAuthServer(
            onBackupExport = { runCatching { harness.repository.exportBackupJson("1.9.0") } },
            onBackupPreview = { raw -> harness.repository.previewBackupJson(raw) },
            onBackupImport = { raw, mode -> harness.repository.importBackupJson(raw, mode) },
            onBackupImportSuccess = { importedCallbackCount++ },
        )

        try {
            server.start()
            withTimeout(5_000L) {
                while (!server.state.value.isRunning || server.state.value.url.isBlank()) {
                    delay(20L)
                }
            }
            val baseUrl = server.state.value.url

            // 1. Landing page includes Backup tab and endpoints
            val pageConn = (URL("$baseUrl/").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            assertEquals(200, pageConn.responseCode)
            val html = pageConn.inputStream.bufferedReader().use { it.readText() }
            assertTrue(html.contains("Бэкап"))
            assertTrue(html.contains("/backup/export"))
            assertTrue(html.contains("/backup/preview"))
            assertTrue(html.contains("/backup/import"))

            // 2. GET /backup/export returns attachment JSON without secret tokens
            val exportConn = (URL("$baseUrl/backup/export").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            assertEquals(200, exportConn.responseCode)
            val disposition = exportConn.getHeaderField("Content-Disposition").orEmpty()
            assertTrue(disposition.contains("anistation-backup-"))
            assertTrue(disposition.endsWith(".json\""))
            val exportedJson = exportConn.inputStream.bufferedReader().use { it.readText() }
            assertFalse(exportedJson.contains("HTTP_SECRET_TOKEN"))
            assertFalse(exportedJson.contains("HTTP_APP_TOKEN"))

            // 3. POST /backup/preview validates and returns counts
            val previewConn = (URL("$baseUrl/backup/preview").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            previewConn.outputStream.use { it.write(exportedJson.toByteArray(Charsets.UTF_8)) }
            assertEquals(200, previewConn.responseCode)
            val previewResp = previewConn.inputStream.bufferedReader().use { it.readText() }
            assertTrue(previewResp.contains("\"ok\":true"))
            assertTrue(previewResp.contains("\"libraryCount\":1"))

            // Invalid JSON fails preview with 400
            val badPreviewConn = (URL("$baseUrl/backup/preview").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            badPreviewConn.outputStream.use { it.write("""{"hello":"world"}""".toByteArray(Charsets.UTF_8)) }
            assertEquals(400, badPreviewConn.responseCode)

            // 4. Add a local watch state so we can verify MERGE vs REPLACE behavior
            harness.database.watchHistoryDao().upsertAnimeWatchState(
                AnimeWatchStateEntity(
                    compositeKey = "yummy:local-stay",
                    providerId = "yummy",
                    animeId = "local-stay",
                    title = "Локальный",
                    posterUrl = "",
                    lastEpisodeId = "ep1",
                    lastEpisodeNumber = "1",
                    lastEpisodeSort = 1.0,
                    lastTranslationName = "",
                    lastPlayerName = "",
                    lastRemoteVideoId = null,
                    positionMs = 100L,
                    durationMs = 1000L,
                    isCompleted = false,
                    updatedAtMs = 5_000L,
                ),
            )

            // Replace WITHOUT confirm=true is rejected (400) and keeps local data untouched
            val unconfirmedReplace = (URL("$baseUrl/backup/import?mode=replace").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            unconfirmedReplace.outputStream.use { it.write(exportedJson.toByteArray(Charsets.UTF_8)) }
            assertEquals(400, unconfirmedReplace.responseCode)
            assertNotNull(harness.database.watchHistoryDao().getAnimeWatchState("yummy:local-stay"))

            // Default MERGE keeps local-stay and succeeds
            val mergeConn = (URL("$baseUrl/backup/import?mode=merge").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            mergeConn.outputStream.use { it.write(exportedJson.toByteArray(Charsets.UTF_8)) }
            assertEquals(200, mergeConn.responseCode)
            assertNotNull(harness.database.watchHistoryDao().getAnimeWatchState("yummy:local-stay"))
            assertEquals(1, importedCallbackCount)

            // Confirmed REPLACE overwrites local-stay
            val confirmedReplace = (URL("$baseUrl/backup/import?mode=replace&confirm=true").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connectTimeout = 3_000
                readTimeout = 3_000
            }
            confirmedReplace.outputStream.use { it.write(exportedJson.toByteArray(Charsets.UTF_8)) }
            assertEquals(200, confirmedReplace.responseCode)
            assertNull(harness.database.watchHistoryDao().getAnimeWatchState("yummy:local-stay"))
            assertEquals(2, importedCallbackCount)
        } finally {
            server.stop()
        }
    }
}
