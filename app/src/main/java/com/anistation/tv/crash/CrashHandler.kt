package com.anistation.tv.crash

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import com.anistation.tv.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

/**
 * Global uncaught exception handler that captures device + stacktrace diagnostics,
 * persists a crash report file, and opens [CrashActivity] in the isolated `:crash` process.
 *
 * Includes a crash-loop guard so repeated crashes within [CRASH_LOOP_WINDOW_MS] fall back
 * to the system default handler rather than endlessly relaunching the crash screen.
 */
object CrashHandler {

    const val CRASH_PROCESS_SUFFIX = ":crash"
    const val EXTRA_REPORT_PATH = "com.anistation.tv.crash.EXTRA_REPORT_PATH"
    const val EXTRA_SUMMARY = "com.anistation.tv.crash.EXTRA_SUMMARY"
    const val EXTRA_TIMESTAMP = "com.anistation.tv.crash.EXTRA_TIMESTAMP"

    internal const val CRASH_LOOP_WINDOW_MS = 5_000L
    internal const val MAX_REPORT_CHARS = 64_000
    internal const val MAX_STORED_REPORTS = 5
    private const val CRASH_LOGS_DIR = "crash_logs"
    private const val LAST_CRASH_STAMP_FILE = "last_crash_timestamp_ms"

    private val installed = AtomicBoolean(false)

    fun isCrashProcess(context: Context): Boolean {
        val processName = currentProcessName(context)
        return processName.endsWith(CRASH_PROCESS_SUFFIX)
    }

    internal fun currentProcessName(context: Context): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { Application.getProcessName() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { return it }
        }
        return runCatching {
            File("/proc/self/cmdline")
                .readText()
                .trim('\u0000', ' ', '\n', '\r')
        }.getOrDefault(context.packageName)
    }

    fun install(application: Application) {
        if ("robolectric".equals(Build.FINGERPRINT, ignoreCase = true)) return
        if (!installed.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            handleUncaughtException(
                context = application,
                thread = thread,
                throwable = throwable,
                previousHandler = previous,
            )
        }
    }

    internal fun handleUncaughtException(
        context: Context,
        thread: Thread,
        throwable: Throwable,
        previousHandler: Thread.UncaughtExceptionHandler?,
        nowMs: Long = System.currentTimeMillis(),
        launchActivity: ((Intent) -> Unit)? = null,
        terminateProcess: (() -> Unit)? = null,
    ) {
        val stampFile = File(context.noBackupFilesDir, LAST_CRASH_STAMP_FILE)
        if (isCrashLoop(stampFile, nowMs)) {
            previousHandler?.uncaughtException(thread, throwable)
            return
        }
        recordCrashTimestamp(stampFile, nowMs)

        val summary = extractSummary(throwable)
        val timestampLabel = formatFileTimestamp(nowMs)
        val report = buildCrashReport(
            throwable = throwable,
            threadName = thread.name,
            appVersionName = BuildConfig.VERSION_NAME,
            appVersionCode = BuildConfig.VERSION_CODE,
            applicationId = BuildConfig.APPLICATION_ID,
            timestampMs = nowMs,
        )
        val savedFile = runCatching {
            saveCrashReport(
                crashDir = File(context.filesDir, CRASH_LOGS_DIR),
                reportText = report,
                timestampLabel = timestampLabel,
            )
        }.getOrNull()

        val intent = Intent(context, CrashActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            putExtra(EXTRA_REPORT_PATH, savedFile?.absolutePath.orEmpty())
            putExtra(EXTRA_SUMMARY, summary)
            putExtra(EXTRA_TIMESTAMP, timestampLabel)
        }

        val launched = runCatching {
            if (launchActivity != null) {
                launchActivity(intent)
            } else {
                context.startActivity(intent)
            }
            true
        }.getOrDefault(false)

        if (!launched) {
            previousHandler?.uncaughtException(thread, throwable)
            return
        }

        if (terminateProcess != null) {
            terminateProcess()
        } else {
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }

    internal fun isCrashLoop(stampFile: File, nowMs: Long): Boolean {
        val lastMs = runCatching {
            if (stampFile.exists()) stampFile.readText().trim().toLongOrNull() else null
        }.getOrNull() ?: return false
        return nowMs >= lastMs && (nowMs - lastMs) < CRASH_LOOP_WINDOW_MS
    }

    internal fun recordCrashTimestamp(stampFile: File, nowMs: Long) {
        runCatching {
            stampFile.parentFile?.mkdirs()
            stampFile.writeText(nowMs.toString())
        }
    }

    internal fun extractSummary(throwable: Throwable): String {
        var root: Throwable = throwable
        val visited = mutableSetOf<Throwable>()
        while (root.cause != null && visited.add(root)) {
            root = root.cause!!
        }
        val cls = root::class.java.simpleName.ifBlank { root::class.java.name }
        val msg = root.message?.trim().orEmpty()
        return if (msg.isNotEmpty()) {
            "$cls: ${msg.take(220)}"
        } else {
            cls
        }
    }

    internal fun buildCrashReport(
        throwable: Throwable,
        threadName: String,
        appVersionName: String,
        appVersionCode: Int,
        applicationId: String,
        timestampMs: Long = System.currentTimeMillis(),
        deviceInfo: String = collectDeviceInfo(),
    ): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        val stacktrace = sw.toString()

        val utcFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val header = buildString {
            appendLine("=== AniStation TV Crash Report ===")
            appendLine("Time: ${utcFormat.format(Date(timestampMs))}")
            appendLine("App: $applicationId v$appVersionName (versionCode=$appVersionCode)")
            appendLine("Thread: $threadName")
            appendLine("Summary: ${extractSummary(throwable)}")
            appendLine("Device: $deviceInfo")
            appendLine()
            appendLine("--- Stacktrace ---")
        }
        val combined = header + stacktrace
        return if (combined.length > MAX_REPORT_CHARS) {
            combined.take(MAX_REPORT_CHARS) + "\n... [truncated]"
        } else {
            combined
        }
    }

    internal fun saveCrashReport(
        crashDir: File,
        reportText: String,
        timestampLabel: String,
    ): File {
        crashDir.mkdirs()
        val safeStamp = timestampLabel.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val target = File(crashDir, "crash_$safeStamp.txt")
        target.writeText(reportText, Charsets.UTF_8)

        val existing = crashDir.listFiles { file ->
            file.isFile && file.name.startsWith("crash_") && file.name.endsWith(".txt")
        }?.sortedByDescending { it.lastModified() }.orEmpty()

        if (existing.size > MAX_STORED_REPORTS) {
            existing.drop(MAX_STORED_REPORTS).forEach { stale ->
                runCatching { stale.delete() }
            }
        }
        return target
    }

    internal fun formatFileTimestamp(timestampMs: Long): String {
        val fmt = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(timestampMs))
    }

    private fun collectDeviceInfo(): String {
        val abis = runCatching { Build.SUPPORTED_ABIS?.joinToString(",") }.getOrNull().orEmpty()
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val device = Build.DEVICE.orEmpty()
        val release = Build.VERSION.RELEASE.orEmpty()
        val sdk = Build.VERSION.SDK_INT
        return "$manufacturer $model ($device), Android $release (API $sdk), ABIs=[$abis]"
    }
}
