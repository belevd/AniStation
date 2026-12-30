package com.anistation.tv.crash

import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.anistation.tv.BuildConfig
import com.anistation.tv.auth.CompanionAuthServer
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniStationTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.system.exitProcess

/**
 * Isolated TV-friendly crash recovery screen running in `:crash`.
 * Offers 1-click app restart, full stacktrace inspection with D-pad scrolling,
 * and Wi-Fi QR crashlog download to a phone without ADB.
 */
class CrashActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val reportPath = intent.getStringExtra(CrashHandler.EXTRA_REPORT_PATH).orEmpty()
        val summary = intent.getStringExtra(CrashHandler.EXTRA_SUMMARY)
            ?.takeIf { it.isNotBlank() }
            ?: "Непредвиденная ошибка приложения"
        val timestamp = intent.getStringExtra(CrashHandler.EXTRA_TIMESTAMP)
            ?.takeIf { it.isNotBlank() }
            ?: "crash"

        setContent {
            AniStationTheme {
                var reportText by remember { mutableStateOf(summary) }

                LaunchedEffect(reportPath) {
                    if (reportPath.isNotBlank()) {
                        val loaded = withContext(Dispatchers.IO) {
                            runCatching { File(reportPath).readText(Charsets.UTF_8) }.getOrNull()
                        }
                        if (!loaded.isNullOrBlank()) {
                            reportText = loaded
                        }
                    }
                }

                CrashScreenContent(
                    summary = summary,
                    reportText = reportText,
                    versionLabel = "v${BuildConfig.VERSION_NAME}",
                    fileName = "anistation-$timestamp.txt",
                    onRestart = { restartMainApp() },
                    onExit = { exitCrashProcess() },
                )
            }
        }
    }

    private fun restartMainApp() {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val component = launchIntent?.component
        val restartIntent = if (component != null) {
            Intent.makeRestartActivityTask(component)
        } else {
            launchIntent?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            }
        }
        if (restartIntent != null) {
            startActivity(restartIntent)
        }
        exitCrashProcess()
    }

    private fun exitCrashProcess() {
        finishAffinity()
        exitProcess(0)
    }
}

@Composable
internal fun CrashScreenContent(
    summary: String,
    reportText: String,
    versionLabel: String,
    fileName: String,
    onRestart: () -> Unit,
    onExit: () -> Unit,
) {
    val restartFocusRequester = remember { FocusRequester() }
    val qrButtonFocusRequester = remember { FocusRequester() }
    val logButtonFocusRequester = remember { FocusRequester() }

    var showQrDialog by remember { mutableStateOf(false) }
    var showLogDialog by remember { mutableStateOf(false) }
    var qrDialogEverOpened by remember { mutableStateOf(false) }
    var logDialogEverOpened by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { restartFocusRequester.requestFocus() }
    }

    LaunchedEffect(showQrDialog) {
        if (showQrDialog) {
            qrDialogEverOpened = true
        } else if (qrDialogEverOpened) {
            withFrameNanos {}
            runCatching { qrButtonFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(showLogDialog) {
        if (showLogDialog) {
            logDialogEverOpened = true
        } else if (logDialogEverOpened) {
            withFrameNanos {}
            runCatching { logButtonFocusRequester.requestFocus() }
        }
    }

    BackHandler(enabled = true) {
        when {
            showQrDialog -> showQrDialog = false
            showLogDialog -> showLogDialog = false
            else -> onExit()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .padding(horizontal = 48.dp, vertical = 36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(AniColors.BgSurface)
                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                .padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AniColors.AccentCoralSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BugReport,
                        contentDescription = null,
                        tint = AniColors.AccentCoral,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AniStation TV неожиданно закрылся",
                        style = MaterialTheme.typography.headlineMedium,
                        color = AniColors.TextPrimary,
                    )
                    Text(
                        text = "История просмотров и настройки сохранены · $versionLabel",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(AniColors.BgCard)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFFCA5A5),
                    ),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("crash_summary"),
                )
            }

            Text(
                text = "Вы можете сразу перезапустить приложение или скачать отчёт об ошибке на телефон по QR-коду, чтобы приложить его к баг-репорту.",
                style = MaterialTheme.typography.bodyMedium,
                color = AniColors.TextSecondary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CrashTvButton(
                    label = "Перезапустить",
                    icon = Icons.Rounded.Refresh,
                    onClick = onRestart,
                    modifier = Modifier
                        .focusRequester(restartFocusRequester)
                        .testTag("crash_restart_button"),
                )
                CrashTvButton(
                    label = "Скачать лог (QR)",
                    icon = Icons.Rounded.QrCode2,
                    onClick = { showQrDialog = true },
                    modifier = Modifier
                        .focusRequester(qrButtonFocusRequester)
                        .testTag("crash_qr_button"),
                )
                CrashTvButton(
                    label = "Показать лог",
                    icon = Icons.Rounded.Description,
                    onClick = { showLogDialog = true },
                    modifier = Modifier
                        .focusRequester(logButtonFocusRequester)
                        .testTag("crash_log_button"),
                )
                CrashTvButton(
                    label = "Выйти",
                    icon = Icons.Rounded.Close,
                    onClick = onExit,
                    modifier = Modifier.testTag("crash_exit_button"),
                )
            }
        }
    }

    if (showQrDialog) {
        CrashQrDialog(
            reportText = reportText,
            summary = summary,
            fileName = fileName,
            onDismiss = { showQrDialog = false },
        )
    }

    if (showLogDialog) {
        CrashLogViewerDialog(
            reportText = reportText,
            onDismiss = { showLogDialog = false },
        )
    }
}

@Composable
private fun CrashQrDialog(
    reportText: String,
    summary: String,
    fileName: String,
    onDismiss: () -> Unit,
) {
    val server = remember(reportText, summary, fileName) {
        CrashLogServer(
            reportText = reportText,
            summary = summary,
            fileName = fileName,
        )
    }
    val serverState by server.state.collectAsState()
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val closeFocusRequester = remember { FocusRequester() }

    DisposableEffect(server) {
        server.start()
        onDispose { server.stop() }
    }

    LaunchedEffect(serverState.url) {
        qrBitmap = if (serverState.url.isNotBlank()) {
            withContext(Dispatchers.Default) {
                CompanionAuthServer.generateQrBitmap(serverState.url, sizePx = 360)
            }
        } else {
            null
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { closeFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AniColors.ModalFrostedBg)
                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(22.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Скачать крашлог на телефон",
                style = MaterialTheme.typography.headlineSmall,
                color = AniColors.TextPrimary,
            )
            Text(
                text = "Отсканируйте QR-код телефоном в той же Wi-Fi сети, чтобы скачать .txt или скопировать стектрейс.",
                style = MaterialTheme.typography.bodyMedium,
                color = AniColors.TextSecondary,
            )

            when {
                serverState.error != null -> {
                    Text(
                        text = serverState.error.orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFFCA5A5),
                    )
                }

                qrBitmap != null -> {
                    Box(
                        modifier = Modifier
                            .size(210.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = qrBitmap!!.asImageBitmap(),
                            contentDescription = "QR-код для скачивания лога",
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Text(
                        text = serverState.url,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            color = AniColors.AccentCyan,
                        ),
                    )
                }

                else -> {
                    Text(
                        text = "Запуск локального сервера…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextSecondary,
                    )
                }
            }

            CrashTvButton(
                label = "Закрыть",
                icon = Icons.Rounded.Close,
                onClick = onDismiss,
                modifier = Modifier
                    .focusRequester(closeFocusRequester)
                    .testTag("crash_qr_close_button"),
            )
        }
    }
}

@Composable
private fun CrashLogViewerDialog(
    reportText: String,
    onDismiss: () -> Unit,
) {
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    val closeFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { closeFocusRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 920.dp)
                .fillMaxWidth(0.88f)
                .heightIn(max = 560.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(AniColors.ModalFrostedBg)
                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(22.dp))
                .padding(24.dp)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.nativeKeyEvent.keyCode) {
                        android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value + 160).coerceAtMost(scrollState.maxValue))
                            }
                            true
                        }

                        android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                            scope.launch {
                                scrollState.animateScrollTo((scrollState.value - 160).coerceAtLeast(0))
                            }
                            true
                        }

                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Журнал ошибки",
                        style = MaterialTheme.typography.headlineSmall,
                        color = AniColors.TextPrimary,
                    )
                    Text(
                        text = "Прокрутка: ▲ / ▼ · Закрыть: OK или Назад",
                        style = MaterialTheme.typography.bodySmall,
                        color = AniColors.TextSecondary,
                    )
                }
                CrashTvButton(
                    label = "Закрыть",
                    icon = Icons.Rounded.Close,
                    onClick = onDismiss,
                    modifier = Modifier
                        .focusRequester(closeFocusRequester)
                        .testTag("crash_log_close_button"),
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF0A0D16))
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(14.dp))
                    .padding(14.dp)
                    .verticalScroll(scrollState),
            ) {
                Text(
                    text = reportText,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = Color(0xFFCBD5E1),
                    ),
                    modifier = Modifier.testTag("crash_log_text"),
                )
            }
        }
    }
}

@Composable
private fun CrashTvButton(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "crash_btn_scale",
    )
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = modifier
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, shape)
                } else {
                    Modifier
                        .background(AniColors.GlassSurface, shape)
                        .border(1.dp, AniColors.GlassBorder, shape)
                },
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) Color.White else AniColors.TextPrimary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = if (focused) Color.White else AniColors.TextPrimary,
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
