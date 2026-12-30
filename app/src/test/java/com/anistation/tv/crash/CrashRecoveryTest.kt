package com.anistation.tv.crash

import android.app.Application
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
@Config(
    application = Application::class,
    sdk = [34],
    qualifiers = "w960dp-h540dp-television-xhdpi",
)
class CrashRecoveryTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun crashHandler_extractsRootCauseAndFormatsTruncatedReport() {
        val root = IllegalStateException("Decoder surface lost")
        val wrapped = RuntimeException("Playback crashed", root)

        assertEquals("IllegalStateException: Decoder surface lost", CrashHandler.extractSummary(wrapped))

        val report = CrashHandler.buildCrashReport(
            throwable = wrapped,
            threadName = "main",
            appVersionName = "1.14.3",
            appVersionCode = 37,
            applicationId = "com.anistation.tv",
            timestampMs = 1_700_000_000_000L,
            deviceInfo = "Yandex TV Station, Android 11 (API 30)",
        )
        assertTrue(report.contains("=== AniStation TV Crash Report ==="))
        assertTrue(report.contains("v1.14.3 (versionCode=37)"))
        assertTrue(report.contains("Thread: main"))
        assertTrue(report.contains("IllegalStateException: Decoder surface lost"))
        assertTrue(report.contains("Yandex TV Station"))
    }

    @Test
    fun crashHandler_savesAndPrunesOldReports() {
        val context: Application = ApplicationProvider.getApplicationContext()
        val crashDir = File(context.cacheDir, "test_crash_prune_${System.nanoTime()}")
        try {
            repeat(7) { idx ->
                val f = CrashHandler.saveCrashReport(
                    crashDir = crashDir,
                    reportText = "report #$idx",
                    timestampLabel = "20261230_10000$idx",
                )
                f.setLastModified(1_700_000_000_000L + idx * 1_000L)
            }
            val remaining = crashDir.listFiles()?.map { it.name }.orEmpty()
            assertEquals(CrashHandler.MAX_STORED_REPORTS, remaining.size)
            assertTrue(remaining.contains("crash_20261230_100006.txt"))
            assertFalse(remaining.contains("crash_20261230_100000.txt"))
        } finally {
            crashDir.deleteRecursively()
        }
    }

    @Test
    fun crashHandler_launchesCrashActivityAndPreventsCrashLoops() {
        val context: Application = ApplicationProvider.getApplicationContext()
        // Clear any leftover stamp
        File(context.noBackupFilesDir, "last_crash_timestamp_ms").delete()

        var launchedIntent: Intent? = null
        var terminated = false
        var delegatedToPrevious = false
        val previous = Thread.UncaughtExceptionHandler { _, _ -> delegatedToPrevious = true }

        val t0 = 1_700_000_100_000L
        CrashHandler.handleUncaughtException(
            context = context,
            thread = Thread.currentThread(),
            throwable = IllegalArgumentException("Boom"),
            previousHandler = previous,
            nowMs = t0,
            launchActivity = { launchedIntent = it },
            terminateProcess = { terminated = true },
        )

        assertNotNull(launchedIntent)
        assertTrue(terminated)
        assertFalse(delegatedToPrevious)
        val savedPath = launchedIntent!!.getStringExtra(CrashHandler.EXTRA_REPORT_PATH).orEmpty()
        assertTrue(File(savedPath).exists())
        assertEquals("IllegalArgumentException: Boom", launchedIntent!!.getStringExtra(CrashHandler.EXTRA_SUMMARY))

        // Immediate second crash within 5s window must delegate to previous handler instead of looping
        launchedIntent = null
        terminated = false
        CrashHandler.handleUncaughtException(
            context = context,
            thread = Thread.currentThread(),
            throwable = IllegalArgumentException("Boom loop"),
            previousHandler = previous,
            nowMs = t0 + 1_500L,
            launchActivity = { launchedIntent = it },
            terminateProcess = { terminated = true },
        )
        assertTrue(delegatedToPrevious)
        assertEquals(null, launchedIntent)
        assertFalse(terminated)
    }

    @Test
    fun crashLogServer_servesHtmlAndDownloadableTextFile() = runBlocking {
        val server = CrashLogServer(
            reportText = "Line1\nIllegalStateException: <boom>",
            summary = "IllegalStateException: <boom>",
            fileName = "anistation-test.txt",
            bindHostOverride = "127.0.0.1",
            portOverride = 0,
        )
        server.start()
        try {
            var waited = 0
            while (!server.state.value.isRunning && waited < 2000) {
                delay(25)
                waited += 25
            }
            assertTrue("Server should start", server.state.value.isRunning)
            val baseUrl = server.state.value.url

            val htmlConn = (URL(baseUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
            }
            assertEquals(200, htmlConn.responseCode)
            val htmlBody = htmlConn.inputStream.bufferedReader().readText()
            assertTrue(htmlBody.contains("AniStation TV"))
            assertTrue("HTML must escape angle brackets", htmlBody.contains("&lt;boom&gt;"))
            htmlConn.disconnect()

            val txtConn = (URL("${baseUrl}crash.txt").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
            }
            assertEquals(200, txtConn.responseCode)
            assertTrue(txtConn.getHeaderField("Content-Disposition").orEmpty().contains("anistation-test.txt"))
            val txtBody = txtConn.inputStream.bufferedReader().readText()
            assertEquals("Line1\nIllegalStateException: <boom>", txtBody)
            txtConn.disconnect()

            val notFoundConn = (URL("${baseUrl}missing").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2000
            }
            assertEquals(404, notFoundConn.responseCode)
            notFoundConn.disconnect()
        } finally {
            server.stop()
        }
        assertFalse(server.state.value.isRunning)
    }

    @Test
    fun crashScreenContent_autoFocusesRestartAndOpensLogViewerWithFocusRestore() {
        var restarted = false
        var exited = false

        composeRule.setContent {
            AniStationTheme {
                CrashScreenContent(
                    summary = "IllegalStateException: Test failure",
                    reportText = "Full stacktrace line 1\nFull stacktrace line 2",
                    versionLabel = "v1.14.3",
                    fileName = "anistation-test.txt",
                    onRestart = { restarted = true },
                    onExit = { exited = true },
                )
            }
        }
        composeRule.waitForIdle()

        // Primary CTA auto-focused on entry
        composeRule.onNodeWithTag("crash_restart_button").assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithTag("crash_summary").assertIsDisplayed()

        // Open log viewer dialog
        composeRule.onNodeWithTag("crash_log_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crash_log_text").assertIsDisplayed()
        composeRule.onNodeWithText("Журнал ошибки").assertIsDisplayed()

        // Close log viewer and verify focus returns to «Показать лог»
        composeRule.onNodeWithTag("crash_log_close_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("crash_log_button").assertIsFocused()

        // Trigger restart & exit callbacks
        composeRule.onNodeWithTag("crash_restart_button").performClick()
        composeRule.onNodeWithTag("crash_exit_button").performClick()
        assertTrue(restarted)
        assertTrue(exited)
    }
}
