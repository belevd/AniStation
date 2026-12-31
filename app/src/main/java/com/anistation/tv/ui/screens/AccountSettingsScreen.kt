package com.anistation.tv.ui.screens

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.anistation.tv.BuildConfig
import com.anistation.tv.auth.CompanionAuthServer
import com.anistation.tv.background.OngoingEpisodeTrackerScheduler
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.BackupImportMode
import com.anistation.tv.data.YummySyncLogic
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.local.LocalProfile
import com.anistation.tv.data.recommendation.CfLocalMeta
import com.anistation.tv.data.recommendation.CfSyncResult
import com.anistation.tv.data.remote.DohProvider
import com.anistation.tv.data.remote.EndpointDiagnostic
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.data.remote.NetworkDiagnostics
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.data.remote.ReleaseNoteItem
import com.anistation.tv.data.remote.ReleaseNoteSpanStyle
import com.anistation.tv.data.remote.ReleaseNotesDocument
import com.anistation.tv.data.remote.ReleaseNotesFormatter
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.domain.provider.AnimeProvider
import com.anistation.tv.domain.provider.StreamSourceProvider
import com.anistation.tv.player.AudioBoostPreset
import com.anistation.tv.player.SubtitleBgPreset
import com.anistation.tv.player.SubtitleSizePreset
import com.anistation.tv.player.VideoAspectMode
import com.anistation.tv.player.VideoEnhanceMaxSource
import com.anistation.tv.player.VideoEnhanceMode
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.TvScreenHeader
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.SettingsTabSelection
import com.anistation.tv.ui.navigation.SettingsTabState
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniSpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private data class PickerOption<T>(
    val value: T,
    val title: String,
    val subtitle: String? = null,
)

private enum class ActiveSettingsDialog {
    NONE,
    PROFILE_MANAGER,
    CREATE_PROFILE,
    QR_AUTH,
    REMOTE_LOGIN,
    QUALITY_PICKER,
    ASPECT_PICKER,
    SUBTITLE_SIZE_PICKER,
    SUBTITLE_BG_PICKER,
    AUDIO_BOOST_PICKER,
    VIDEO_ENHANCE_INTENSITY_PICKER,
    VIDEO_ENHANCE_MAX_SOURCE_PICKER,
    DOH_PICKER,
    WIFI_UPDATER_QR,
    BACKUP_QR,
    ONGOING_TRACKER_INTERVAL_PICKER,
    SCREENSAVER_TIMEOUT_PICKER,
    SCREENSAVER_SOURCE_PICKER,
    RELEASE_NOTES,
}

private val QUALITY_OPTIONS = listOf(
    PickerOption(2160, "Макс (до 4K)", "Максимальное доступное качество: 4K / 2K / 1080p"),
    PickerOption(1440, "1440p (2K)", "Quad HD / Full HD — высокая чёткость для ТВ"),
    PickerOption(1080, "1080p (Full HD)", "Оптимальное качество Full HD для телевизора"),
    PickerOption(720, "720p (HD)", "Стабильный поток при средней скорости"),
    PickerOption(480, "480p", "SD — быстрый старт и экономия трафика"),
    PickerOption(0, "Авто", "Адаптивный выбор качества под текущую сеть"),
)

private fun qualityLabel(quality: Int): String =
    QUALITY_OPTIONS.firstOrNull { it.value == quality }?.title ?: "${quality}p"

private fun SettingsTabSelection.icon(): ImageVector = when (this) {
    SettingsTabSelection.ACCOUNT -> Icons.Rounded.Person
    SettingsTabSelection.PLAYER -> Icons.Rounded.PlayCircleOutline
    SettingsTabSelection.SCREENSAVER -> Icons.Rounded.Bedtime
    SettingsTabSelection.PROVIDERS -> Icons.Rounded.Explore
    SettingsTabSelection.NETWORK -> Icons.Rounded.Dns
    SettingsTabSelection.UPDATES -> Icons.Rounded.SystemUpdate
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AccountSettingsScreen(
    repository: AnimeRepository,
    state: SettingsTabState = remember { SettingsTabState() },
    initialAvailableUpdate: ReleaseUpdateInfo? = null,
    onLaunchScreensaverPreview: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val isYummySyncing by repository.isYummySyncingFlow.collectAsState()
    val pendingYummySyncCount by repository.pendingYummySyncCountFlow.collectAsState(initial = 0)
    val account = settings.yummyAccount
    val activeProfile = settings.activeProfile

    var activeDialog by remember { mutableStateOf(ActiveSettingsDialog.NONE) }
    var lastDialogTriggerKey by remember { mutableStateOf<String?>(null) }
    var pendingRowFocusKey by remember { mutableStateOf<String?>(null) }
    var pendingRowFocusSeq by remember { mutableIntStateOf(0) }

    val rowFocusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun rowRequester(key: String): FocusRequester =
        rowFocusRequesters.getOrPut(key) { FocusRequester() }

    fun openDialog(dialog: ActiveSettingsDialog, triggerKey: String? = null) {
        if (triggerKey != null) {
            lastDialogTriggerKey = triggerKey
        }
        activeDialog = dialog
    }

    fun requestRowFocus(key: String) {
        pendingRowFocusKey = key
        pendingRowFocusSeq += 1
    }

    // Auth & profile transient feedback
    var authStatus by remember { mutableStateOf<String?>(null) }
    var authError by remember { mutableStateOf<String?>(null) }
    var isSyncBusy by remember { mutableStateOf(false) }
    var profileStatus by remember { mutableStateOf<String?>(null) }

    // GitHub OTA & Wi-Fi APK updater state
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadProgressLabel by remember { mutableStateOf("") }
    var updateInfo by remember { mutableStateOf<ReleaseUpdateInfo?>(initialAvailableUpdate) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var cfModelMeta by remember { mutableStateOf<CfLocalMeta?>(null) }
    var isSyncingCfModel by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        cfModelMeta = runCatching { repository.getCfModelMeta() }.getOrNull()
    }

    val cachedAvailableUpdate = remember(settings.cachedUpdateJson) {
        settings.cachedAvailableUpdate(BuildConfig.VERSION_NAME)
    }
    val effectiveUpdateInfo = updateInfo ?: cachedAvailableUpdate ?: initialAvailableUpdate
    val hasUpdateBadge = effectiveUpdateInfo?.hasUpdate == true

    // Network diagnostics state
    var isRunningDiagnostics by remember { mutableStateOf(false) }
    var diagnosticsResults by remember { mutableStateOf<List<EndpointDiagnostic>>(emptyList()) }

    // Backup & ongoing tracker feedback state (#47, #49)
    var backupStatus by remember { mutableStateOf<String?>(null) }
    var backupError by remember { mutableStateOf<String?>(null) }
    var isCheckingOngoingNow by remember { mutableStateOf(false) }
    var ongoingStatus by remember { mutableStateOf<String?>(null) }

    val companionServer = remember(context) {
        CompanionAuthServer(
            onCredentialsLogin = { l, p, appTok -> repository.loginYummy(l, p, appTok) },
            onTokenLogin = { bearer, appTok -> repository.loginYummyWithToken(bearer, appTok) },
            onAuthSuccess = { acc ->
                scope.launch {
                    authStatus = "Аккаунт ${acc.nickname} подключён и синхронизирован!"
                    authError = null
                    lastDialogTriggerKey = "yummy_sync_row"
                    if (activeDialog == ActiveSettingsDialog.QR_AUTH) {
                        activeDialog = ActiveSettingsDialog.NONE
                    }
                    requestRowFocus("yummy_sync_row")
                }
            },
            apkCacheDir = context.cacheDir,
            onApkUploaded = { file ->
                scope.launch {
                    if (activeDialog == ActiveSettingsDialog.WIFI_UPDATER_QR) {
                        activeDialog = ActiveSettingsDialog.NONE
                    }
                    updateError = null
                    updateStatus = "APK получен по Wi-Fi, запускаем системный установщик..."
                    CompanionAuthServer.launchApkInstaller(context, file)
                        .onFailure { err ->
                            updateStatus = null
                            updateError = "Не удалось открыть установщик: ${err.message}"
                        }
                }
            },
            onBackupExport = {
                runCatching { repository.exportBackupJson(BuildConfig.VERSION_NAME) }
            },
            onBackupPreview = { rawJson ->
                repository.previewBackupJson(rawJson)
            },
            onBackupImport = { rawJson, mode ->
                repository.importBackupJson(rawJson, mode)
            },
            onBackupImportSuccess = { summary ->
                scope.launch {
                    val updated = repository.settingsStore.current()
                    OngoingEpisodeTrackerScheduler.syncSchedule(
                        context = context,
                        enabled = updated.ongoingTrackerEnabled,
                        intervalHours = updated.ongoingTrackerIntervalHours,
                    )
                    val modeLabel = BackupImportMode.fromWire(summary.mode)?.labelRu ?: summary.mode
                    backupError = null
                    backupStatus = "Импорт завершён ($modeLabel): профилей ${summary.profilesCount}, в библиотеке ${summary.libraryCount}, серий ${summary.episodeProgressCount}"
                }
            },
        )
    }
    val serverState by companionServer.state.collectAsState()

    // Start local Wi-Fi companion server ONLY while a QR dialog is open
    val shouldRunCompanionServer =
        activeDialog == ActiveSettingsDialog.QR_AUTH ||
            activeDialog == ActiveSettingsDialog.WIFI_UPDATER_QR ||
            activeDialog == ActiveSettingsDialog.BACKUP_QR
    DisposableEffect(companionServer, shouldRunCompanionServer) {
        if (shouldRunCompanionServer) {
            companionServer.start()
        } else {
            companionServer.stop()
        }
        onDispose { companionServer.stop() }
    }

    val activeQrUrl = remember(activeDialog, serverState.url) {
        if (serverState.url.isBlank()) {
            ""
        } else {
            when (activeDialog) {
                ActiveSettingsDialog.QR_AUTH -> serverState.url
                ActiveSettingsDialog.WIFI_UPDATER_QR -> "${serverState.url}/#update"
                ActiveSettingsDialog.BACKUP_QR -> "${serverState.url}/#backup"
                else -> ""
            }
        }
    }
    val activeQrBitmap by produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = activeDialog,
        key2 = activeQrUrl,
    ) {
        value = if (activeQrUrl.isNotBlank()) {
            withContext(Dispatchers.Default) {
                CompanionAuthServer.generateQrBitmap(activeQrUrl, 400)
            }
        } else {
            null
        }
    }

    val tabRequesters = remember {
        SettingsTabSelection.entries.associateWith { FocusRequester() }
    }
    val downloadUpdateFocusRequester = remember { FocusRequester() }

    // Restore focus cleanly to the triggering row whenever any dialog closes
    var previousDialog by remember { mutableStateOf(ActiveSettingsDialog.NONE) }
    LaunchedEffect(activeDialog) {
        val wasOpen = previousDialog != ActiveSettingsDialog.NONE
        previousDialog = activeDialog
        if (wasOpen && activeDialog == ActiveSettingsDialog.NONE) {
            val targetKey = lastDialogTriggerKey
            withFrameNanos {}
            var focused = targetKey != null &&
                rowFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
            if (!focused && targetKey != null) {
                withFrameNanos {}
                focused = rowFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
            }
            if (!focused) {
                val waitingForAuthFlip = (targetKey == "yummy_sync_row" && !account.isLoggedIn) ||
                    (targetKey == "yummy_qr_login_row" && account.isLoggedIn)
                if (!waitingForAuthFlip) {
                    runCatching { tabRequesters[state.selectedTab]?.requestFocus() }
                }
            }
        }
    }

    // Restore focus after disappearing rows (login, logout, starting OTA download)
    LaunchedEffect(pendingRowFocusSeq, account.isLoggedIn, isDownloadingUpdate) {
        val targetKey = pendingRowFocusKey ?: return@LaunchedEffect
        if (activeDialog != ActiveSettingsDialog.NONE) return@LaunchedEffect
        val waitingForAuthFlip = (targetKey == "yummy_sync_row" && !account.isLoggedIn) ||
            (targetKey == "yummy_qr_login_row" && account.isLoggedIn)
        if (waitingForAuthFlip) return@LaunchedEffect
        withFrameNanos {}
        var focused = rowFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
        if (!focused) {
            withFrameNanos {}
            focused = rowFocusRequesters[targetKey]?.let { req -> runCatching { req.requestFocus() }.isSuccess } == true
        }
        if (!focused) {
            runCatching { tabRequesters[state.selectedTab]?.requestFocus() }
        }
        pendingRowFocusKey = null
    }

    fun startApkDownloadAndInstall(info: ReleaseUpdateInfo) {
        val downloadUrl = info.apkDownloadUrl?.takeIf { it.isNotBlank() } ?: return
        if (isDownloadingUpdate) return
        scope.launch {
            isDownloadingUpdate = true
            downloadProgress = 0f
            downloadProgressLabel = "Подключение к GitHub..."
            updateError = null
            updateStatus = null
            lastDialogTriggerKey = "updates_check_github"
            requestRowFocus("updates_check_github")

            var lastProgressPct = -1
            var lastProgressEmitMs = 0L

            val downloadResult = GitHubUpdateChecker.downloadApk(
                downloadUrl = downloadUrl,
                cacheDir = context.cacheDir,
                fileName = info.apkFileName ?: "AniStation-${info.latestTag}.apk",
                expectedSizeBytes = info.apkSizeBytes,
                onProgress = { downloaded, total ->
                    val nowMs = SystemClock.elapsedRealtime()
                    val pct = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else -1
                    val shouldEmit = (pct >= 0 && pct != lastProgressPct) ||
                        (nowMs - lastProgressEmitMs >= 150L) ||
                        (total > 0L && downloaded >= total)
                    if (shouldEmit) {
                        lastProgressPct = pct
                        lastProgressEmitMs = nowMs
                        val dlMb = downloaded / (1024.0 * 1024.0)
                        val label = if (total > 0L) {
                            val totMb = total / (1024.0 * 1024.0)
                            String.format(Locale.US, "Загрузка %d%% (%.1f / %.1f МБ)", pct, dlMb, totMb)
                        } else {
                            String.format(Locale.US, "Загружено %.1f МБ...", dlMb)
                        }
                        val frac = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.35f
                        scope.launch {
                            downloadProgress = frac
                            downloadProgressLabel = label
                        }
                    }
                },
            )

            isDownloadingUpdate = false
            downloadResult
                .onSuccess { apkFile ->
                    updateStatus = "APK ${info.latestTag} загружен, запускаем системный установщик..."
                    CompanionAuthServer.launchApkInstaller(context, apkFile)
                        .onFailure { err ->
                            updateStatus = null
                            updateError = "Не удалось открыть установщик: ${err.message}"
                        }
                }
                .onFailure { err ->
                    updateError = "Ошибка загрузки с GitHub: ${err.message}"
                }
        }
    }

    LaunchedEffect(state.selectedTab, state.focusDownloadUpdateOnEnter) {
        if (state.selectedTab == SettingsTabSelection.UPDATES && state.focusDownloadUpdateOnEnter) {
            val resolvedInfo = effectiveUpdateInfo
                ?: repository.settingsStore.current().cachedAvailableUpdate(BuildConfig.VERSION_NAME)?.also {
                    updateInfo = it
                }
            if (resolvedInfo?.hasUpdate == true && !resolvedInfo.apkDownloadUrl.isNullOrBlank() && !isDownloadingUpdate) {
                state.listStateFor(SettingsTabSelection.UPDATES).scrollToItem(0)
                withFrameNanos {}
                withFrameNanos {}
                val focused = runCatching { downloadUpdateFocusRequester.requestFocus() }.isSuccess
                if (!focused) {
                    withFrameNanos {}
                    runCatching { downloadUpdateFocusRequester.requestFocus() }
                }
            } else {
                withFrameNanos {}
                runCatching { tabRequesters[SettingsTabSelection.UPDATES]?.requestFocus() }
            }
            state.focusDownloadUpdateOnEnter = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right && !state.focusDownloadUpdateOnEnter) {
                        tabRequesters[state.selectedTab] ?: FocusRequester.Default
                    } else {
                        FocusRequester.Default
                    }
                }
                exit = { direction ->
                    if (
                        direction == FocusDirection.Down ||
                        direction == FocusDirection.Up ||
                        direction == FocusDirection.Right
                    ) {
                        FocusRequester.Cancel
                    } else {
                        FocusRequester.Default
                    }
                }
            }
            .focusGroup(),
    ) {
        val tabListState = state.listStateFor(state.selectedTab)

        // Pinned Minimalist Header + Horizontal Category Tabs
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = AniSpacing.ScreenHorizontal,
                    end = AniSpacing.ScreenHorizontal,
                    top = AniSpacing.ScreenTop,
                    bottom = 10.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TvScreenHeader(
                title = "Настройки",
                trailing = {
                    HeaderStatusBadge(
                        dotColor = if (account.isLoggedIn) AniColors.AccentEmerald else AniColors.TextMuted,
                        text = if (account.isLoggedIn) {
                            "${activeProfile.name} • ${account.nickname}"
                        } else {
                            activeProfile.name
                        },
                    )
                },
            )

            @OptIn(ExperimentalFoundationApi::class)
            val tabsBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
                leadingMargin = 16.dp,
                trailingMargin = 16.dp,
            )
            @OptIn(ExperimentalFoundationApi::class)
            CompositionLocalProvider(LocalBringIntoViewSpec provides tabsBringIntoViewSpec) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            // Returning Up onto the tab bar always scrolls the tab list back to top
                            // so non-focusable top items (version card, hints, banners) stay visible.
                            if (focusState.hasFocus &&
                                (tabListState.firstVisibleItemIndex > 0 || tabListState.firstVisibleItemScrollOffset > 0)
                            ) {
                                scope.launch { tabListState.animateScrollToItem(0, 0) }
                            }
                        }
                        .focusProperties {
                            enter = { direction ->
                                if (direction == FocusDirection.Up) {
                                    tabRequesters[state.selectedTab] ?: FocusRequester.Default
                                } else {
                                    FocusRequester.Default
                                }
                            }
                        }
                        .focusGroup(),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(
                        items = SettingsTabSelection.entries,
                        key = { it.name },
                    ) { tab ->
                        SettingsCategoryTab(
                            title = tab.label,
                            icon = tab.icon(),
                            selected = state.selectedTab == tab,
                            showBadge = tab == SettingsTabSelection.UPDATES && hasUpdateBadge,
                            badgeTag = if (tab == SettingsTabSelection.UPDATES) "settings_updates_tab_badge" else null,
                            modifier = Modifier.focusRequester(tabRequesters.getValue(tab)),
                            onClick = { state.selectedTab = tab },
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(AniColors.BorderSubtle.copy(alpha = 0.55f)),
        )

        // Active Tab Content (minimalist TV rows)

        LaunchedEffect(diagnosticsResults) {
            if (state.selectedTab == SettingsTabSelection.NETWORK && diagnosticsResults.isNotEmpty()) {
                withFrameNanos {}
                val lastIdx = tabListState.layoutInfo.totalItemsCount - 1
                if (lastIdx >= 0) {
                    tabListState.animateScrollToItem(lastIdx)
                }
            }
        }
        LaunchedEffect(ongoingStatus) {
            if (state.selectedTab == SettingsTabSelection.UPDATES && ongoingStatus != null) {
                withFrameNanos {}
                val lastIdx = tabListState.layoutInfo.totalItemsCount - 1
                if (lastIdx >= 0) {
                    tabListState.animateScrollToItem(lastIdx)
                }
            }
        }
        LaunchedEffect(backupStatus, backupError) {
            if (state.selectedTab == SettingsTabSelection.ACCOUNT && (backupStatus != null || backupError != null)) {
                withFrameNanos {}
                val lastIdx = tabListState.layoutInfo.totalItemsCount - 1
                if (lastIdx >= 0) {
                    tabListState.animateScrollToItem(lastIdx)
                }
            }
        }

        @OptIn(ExperimentalFoundationApi::class)
        val verticalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
            leadingMargin = 20.dp,
            trailingMargin = 36.dp,
        )
        @OptIn(ExperimentalFoundationApi::class)
        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
        LazyColumn(
            state = tabListState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(horizontal = AniSpacing.ScreenHorizontal, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            when (state.selectedTab) {
                SettingsTabSelection.ACCOUNT -> {
                    item(key = "section_profiles") {
                        SettingsSectionLabel("Профиль зрителя")
                    }
                    item(key = "active_profile_row") {
                        SettingsActionRow(
                            title = "Активный профиль",
                            subtitle = "Своя история просмотров, отметки серий и личная библиотека",
                            icon = Icons.Rounded.Group,
                            valueText = "${activeProfile.name} (${settings.profiles.size})",
                            modifier = Modifier.focusRequester(rowRequester("active_profile_row")),
                            onClick = { openDialog(ActiveSettingsDialog.PROFILE_MANAGER, "active_profile_row") },
                        )
                    }
                    profileStatus?.let { status ->
                        item(key = "profile_status") {
                            SettingsFeedbackBanner(text = status, color = AniColors.AccentEmerald)
                        }
                    }

                    item(key = "section_yummy") {
                        Spacer(Modifier.height(6.dp))
                        SettingsSectionLabel("Аккаунт YummyAnime (yummyani.me)")
                    }

                    if (account.isLoggedIn) {
                        item(key = "yummy_connected_banner") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(AniColors.BgSurface)
                                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                if (account.avatarUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = account.avatarUrl,
                                        contentDescription = account.nickname,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(CircleShape)
                                            .border(2.dp, AniColors.AccentCoral, CircleShape),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(CircleShape)
                                            .background(AniColors.AccentCoralSoft),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Person,
                                            contentDescription = null,
                                            tint = AniColors.AccentCoral,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = account.nickname,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = AniColors.AccentEmerald,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    val syncLine = buildString {
                                        append("ID: ${account.userId} • ")
                                        if (isSyncBusy || isYummySyncing) {
                                            append("Синхронизация...")
                                        } else {
                                            append("Синхр.: ${YummySyncLogic.formatRelativeSyncTime(settings.yummyLastSyncAtMs)}")
                                        }
                                        if (pendingYummySyncCount > 0) {
                                            append(" • В очереди: $pendingYummySyncCount")
                                        }
                                    }
                                    Text(
                                        text = syncLine,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        item(key = "yummy_auto_sync_row") {
                            SettingsToggleRow(
                                title = "Автосинхронизация с YummyAnime",
                                subtitle = "Двусторонний обмен списками, избранным и историей при запуске и возврате в приложение",
                                icon = Icons.Rounded.Sync,
                                enabled = settings.yummyAutoSyncEnabled,
                                onToggle = {
                                    val nextEnabled = !settings.yummyAutoSyncEnabled
                                    scope.launch {
                                        repository.settingsStore.setYummyAutoSyncEnabled(nextEnabled)
                                        if (nextEnabled) {
                                            repository.syncYummyIfDue(force = true)
                                        }
                                    }
                                },
                            )
                        }

                        item(key = "yummy_sync_row") {
                            val syncInProgress = isSyncBusy || isYummySyncing
                            SettingsActionRow(
                                title = "Синхронизировать с облаком",
                                subtitle = settings.yummyLastSyncSummary.ifBlank {
                                    "Двусторонний обмен списками, избранным и прогрессом серий с YummyAnime"
                                },
                                icon = Icons.Rounded.Sync,
                                valueText = if (syncInProgress) "Синхронизация..." else "Обновить",
                                valueAccent = true,
                                modifier = Modifier.focusRequester(rowRequester("yummy_sync_row")),
                                onClick = {
                                    if (!syncInProgress) {
                                        scope.launch {
                                            isSyncBusy = true
                                            authError = null
                                            repository.syncYummyCloudData()
                                                .onSuccess { authStatus = it }
                                                .onFailure { authError = it.message }
                                            isSyncBusy = false
                                        }
                                    }
                                },
                            )
                        }

                        item(key = "yummy_logout_row") {
                            SettingsActionRow(
                                title = "Выйти из аккаунта",
                                subtitle = "Отключить облачную синхронизацию на этом ТВ",
                                icon = Icons.AutoMirrored.Rounded.Logout,
                                valueText = "Выйти",
                                modifier = Modifier.focusRequester(rowRequester("yummy_logout_row")),
                                onClick = {
                                    scope.launch {
                                        repository.logoutYummy()
                                        authError = null
                                        authStatus = "Вы вышли из аккаунта YummyAnime"
                                        requestRowFocus("yummy_qr_login_row")
                                    }
                                },
                            )
                        }
                    } else {
                        item(key = "yummy_qr_login_row") {
                            SettingsActionRow(
                                title = "Войти по QR-коду с телефона",
                                subtitle = "Быстрый вход через браузер телефона в той же Wi-Fi сети",
                                icon = Icons.Rounded.QrCode2,
                                valueText = "Открыть QR",
                                valueAccent = true,
                                modifier = Modifier.focusRequester(rowRequester("yummy_qr_login_row")),
                                onClick = {
                                    authError = null
                                    openDialog(ActiveSettingsDialog.QR_AUTH, "yummy_qr_login_row")
                                },
                            )
                        }

                        item(key = "yummy_remote_login_row") {
                            SettingsActionRow(
                                title = "Войти с пульта (логин или токен)",
                                subtitle = "Ручной ввод логина и пароля, Bearer или X-Application токена",
                                icon = Icons.AutoMirrored.Rounded.Login,
                                valueText = "Открыть",
                                modifier = Modifier.focusRequester(rowRequester("yummy_remote_login_row")),
                                onClick = {
                                    authError = null
                                    openDialog(ActiveSettingsDialog.REMOTE_LOGIN, "yummy_remote_login_row")
                                },
                            )
                        }
                    }

                    authStatus?.let { status ->
                        item(key = "auth_status") {
                            SettingsFeedbackBanner(text = status, color = AniColors.AccentEmerald)
                        }
                    }
                    val effectiveAuthError = authError ?: settings.yummyLastSyncError.takeIf { account.isLoggedIn && it.isNotBlank() }
                    effectiveAuthError?.let { err ->
                        item(key = "auth_error") {
                            SettingsFeedbackBanner(text = err, color = AniColors.AccentCoral)
                        }
                    }

                    item(key = "section_backup") {
                        Spacer(Modifier.height(6.dp))
                        SettingsSectionLabel("Резервное копирование и перенос")
                    }
                    item(key = "account_backup_qr_row") {
                        SettingsActionRow(
                            title = "Экспорт и импорт данных (Wi-Fi QR)",
                            subtitle = "Перенос профилей, истории, прогресса серий, библиотеки и настроек в JSON (без токенов Yummy)",
                            icon = Icons.Rounded.QrCode2,
                            valueText = "Открыть QR",
                            valueAccent = true,
                            modifier = Modifier
                                .focusRequester(rowRequester("account_backup_qr_row"))
                                .testTag("settings_backup_qr_row"),
                            onClick = {
                                backupError = null
                                openDialog(ActiveSettingsDialog.BACKUP_QR, "account_backup_qr_row")
                            },
                        )
                    }
                    backupStatus?.let { status ->
                        item(key = "backup_status") {
                            SettingsFeedbackBanner(text = status, color = AniColors.AccentEmerald)
                        }
                    }
                    backupError?.let { err ->
                        item(key = "backup_error") {
                            SettingsFeedbackBanner(text = err, color = AniColors.AccentCoral)
                        }
                    }
                }

                SettingsTabSelection.PLAYER -> {
                    val currentAspect = VideoAspectMode.fromStored(settings.aspectRatioMode)
                    val currentSubSize = SubtitleSizePreset.fromSp(settings.subtitleSizeSp)
                    val currentSubBg = SubtitleBgPreset.fromOpacity(settings.subtitleBgOpacity)
                    val currentAudioBoost = AudioBoostPreset.fromGainDb(settings.audioBoostDb)
                    val currentEnhanceMode = VideoEnhanceMode.fromStored(settings.videoEnhanceMode)
                    val currentEnhanceIntensity = VideoEnhanceMode.sanitizeIntensity(settings.videoEnhanceIntensity)
                    val currentEnhanceMaxSource = VideoEnhanceMaxSource.fromStored(settings.videoEnhanceMaxSource)

                    item(key = "player_quality") {
                        SettingsActionRow(
                            title = "Качество видео по умолчанию",
                            subtitle = "Предпочитаемое разрешение при старте серии",
                            icon = Icons.Rounded.HighQuality,
                            valueText = qualityLabel(settings.preferredQuality),
                            modifier = Modifier.focusRequester(rowRequester("player_quality")),
                            onClick = { openDialog(ActiveSettingsDialog.QUALITY_PICKER, "player_quality") },
                        )
                    }

                    item(key = "player_video_enhance_mode") {
                        SettingsToggleRow(
                            title = "Улучшение изображения",
                            subtitle = "Мягкое повышение чёткости (видео в хорошем качестве пропускается автоматически)",
                            icon = Icons.Rounded.AutoAwesome,
                            enabled = currentEnhanceMode.isEnabled,
                            modifier = Modifier.testTag("settings_video_enhance_row"),
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setVideoEnhanceMode(currentEnhanceMode.toggle())
                                }
                            },
                        )
                    }

                    if (currentEnhanceMode.isEnabled) {
                        item(key = "player_video_enhance_intensity") {
                            SettingsActionRow(
                                title = "Интенсивность эффекта",
                                subtitle = "Сила улучшения (можно плавно регулировать прямо во время просмотра)",
                                icon = Icons.Rounded.Tune,
                                valueText = "$currentEnhanceIntensity%",
                                valueAccent = true,
                                modifier = Modifier
                                    .focusRequester(rowRequester("player_video_enhance_intensity"))
                                    .testTag("settings_video_enhance_intensity_row"),
                                onClick = {
                                    openDialog(
                                        ActiveSettingsDialog.VIDEO_ENHANCE_INTENSITY_PICKER,
                                        "player_video_enhance_intensity",
                                    )
                                },
                            )
                        }

                        item(key = "player_video_enhance_max_source") {
                            SettingsActionRow(
                                title = "Автопропуск высокого качества",
                                subtitle = currentEnhanceMaxSource.descriptionRu,
                                icon = Icons.Rounded.HighQuality,
                                valueText = currentEnhanceMaxSource.shortLabel,
                                valueAccent = true,
                                modifier = Modifier
                                    .focusRequester(rowRequester("player_video_enhance_max_source"))
                                    .testTag("settings_video_enhance_max_source_row"),
                                onClick = {
                                    openDialog(
                                        ActiveSettingsDialog.VIDEO_ENHANCE_MAX_SOURCE_PICKER,
                                        "player_video_enhance_max_source",
                                    )
                                },
                            )
                        }
                    }

                    item(key = "player_aspect") {
                        SettingsActionRow(
                            title = "Формат кадра",
                            subtitle = "Масштабирование видео (удобно для классических 4:3 серий)",
                            icon = Icons.Rounded.AspectRatio,
                            valueText = currentAspect.labelRu,
                            modifier = Modifier.focusRequester(rowRequester("player_aspect")),
                            onClick = { openDialog(ActiveSettingsDialog.ASPECT_PICKER, "player_aspect") },
                        )
                    }

                    item(key = "player_skip_opening") {
                        SettingsToggleRow(
                            title = "Автопропуск опенингов",
                            subtitle = "Первый показ опенинга не пропускается автоматически; кнопка видна первые 7 сек и в меню плеера",
                            icon = Icons.Rounded.FastForward,
                            enabled = settings.autoSkipOpening,
                            enabledLabel = "Авто",
                            disabledLabel = "По кнопке",
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setAutoSkipOpening(!settings.autoSkipOpening)
                                }
                            },
                        )
                    }

                    item(key = "player_auto_next") {
                        SettingsToggleRow(
                            title = "Автопереход на следующую серию",
                            subtitle = "5-секундный таймер в конце серии",
                            icon = Icons.Rounded.SkipNext,
                            enabled = settings.autoPlayNextEpisode,
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setAutoPlayNext(!settings.autoPlayNextEpisode)
                                }
                            },
                        )
                    }

                    item(key = "player_skip_fillers") {
                        SettingsToggleRow(
                            title = "Пропуск филлеров",
                            subtitle = "Автоматически перепрыгивать филлерные серии в One Piece, Наруто, Блич",
                            icon = Icons.Rounded.Tune,
                            enabled = settings.skipFillers,
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setSkipFillers(!settings.skipFillers)
                                }
                            },
                        )
                    }

                    item(key = "player_sub_size") {
                        SettingsActionRow(
                            title = "Размер субтитров",
                            icon = Icons.Rounded.Subtitles,
                            valueText = currentSubSize.labelRu,
                            modifier = Modifier.focusRequester(rowRequester("player_sub_size")),
                            onClick = { openDialog(ActiveSettingsDialog.SUBTITLE_SIZE_PICKER, "player_sub_size") },
                        )
                    }

                    item(key = "player_sub_bg") {
                        SettingsActionRow(
                            title = "Фон субтитров",
                            icon = Icons.Rounded.Subtitles,
                            valueText = currentSubBg.labelRu,
                            modifier = Modifier.focusRequester(rowRequester("player_sub_bg")),
                            onClick = { openDialog(ActiveSettingsDialog.SUBTITLE_BG_PICKER, "player_sub_bg") },
                        )
                    }

                    item(key = "player_audio_boost") {
                        SettingsActionRow(
                            title = "Усиление звука (Ночной режим)",
                            subtitle = "Повышение громкости тихой речи и озвучки поверх аудиопотока",
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            valueText = currentAudioBoost.labelRu,
                            valueAccent = currentAudioBoost != AudioBoostPreset.OFF,
                            modifier = Modifier
                                .focusRequester(rowRequester("player_audio_boost"))
                                .testTag("settings_audio_boost_row"),
                            onClick = { openDialog(ActiveSettingsDialog.AUDIO_BOOST_PICKER, "player_audio_boost") },
                        )
                    }

                    item(key = "player_debug_hud") {
                        SettingsToggleRow(
                            title = "Статистика воспроизведения (Debug HUD)",
                            subtitle = "Показывать кодеки, битрейт, FPS, буфер и CDN в углу плеера",
                            icon = Icons.Rounded.BugReport,
                            enabled = settings.debugHudEnabled,
                            modifier = Modifier.testTag("settings_debug_hud_toggle"),
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setDebugHudEnabled(!settings.debugHudEnabled)
                                }
                            },
                        )
                    }
                }

                SettingsTabSelection.SCREENSAVER -> {
                    val currentTimeoutMin = ScreensaverLogic.sanitizeTimeoutMinutes(settings.screensaverTimeoutMinutes)
                    val currentSourceMode = ScreensaverSourceMode.fromStored(settings.screensaverSourceMode)

                    item(key = "screensaver_hint") {
                        Text(
                            text = "Киношная заставка с кадрами 16:9 и часами запускается при простое на Главной, в каталогах и на странице аниме. Через 10 минут экран отпускается в сон по правилам телевизора.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }

                    item(key = "screensaver_timeout") {
                        SettingsActionRow(
                            title = "Запуск при бездействии",
                            subtitle = "Время простоя до включения заставки (по умолчанию — 2 мин)",
                            icon = Icons.Rounded.Schedule,
                            valueText = ScreensaverLogic.timeoutLabelRu(currentTimeoutMin),
                            valueAccent = currentTimeoutMin > 0,
                            modifier = Modifier
                                .focusRequester(rowRequester("screensaver_timeout"))
                                .testTag("settings_screensaver_timeout_row"),
                            onClick = {
                                openDialog(ActiveSettingsDialog.SCREENSAVER_TIMEOUT_PICKER, "screensaver_timeout")
                            },
                        )
                    }

                    item(key = "screensaver_source") {
                        SettingsActionRow(
                            title = "Подборка тайтлов",
                            subtitle = currentSourceMode.subtitleRu,
                            icon = Icons.Rounded.AutoAwesome,
                            valueText = currentSourceMode.labelRu,
                            modifier = Modifier
                                .focusRequester(rowRequester("screensaver_source"))
                                .testTag("settings_screensaver_source_row"),
                            onClick = {
                                openDialog(ActiveSettingsDialog.SCREENSAVER_SOURCE_PICKER, "screensaver_source")
                            },
                        )
                    }

                    item(key = "screensaver_clock") {
                        SettingsToggleRow(
                            title = "Показывать часы и дату",
                            subtitle = "Минималистичные неяркие часы в свободном углу экрана",
                            icon = Icons.Rounded.Bedtime,
                            enabled = settings.screensaverShowClock,
                            modifier = Modifier.testTag("settings_screensaver_clock_toggle"),
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setScreensaverShowClock(!settings.screensaverShowClock)
                                }
                            },
                        )
                    }

                    item(key = "screensaver_preview") {
                        SettingsActionRow(
                            title = "Показать заставку сейчас",
                            subtitle = "Предпросмотр: OK открывает тайтл, ◀ ▶ листают слайды, Назад закрывает",
                            icon = Icons.Rounded.PlayArrow,
                            valueText = "Запустить",
                            valueAccent = true,
                            modifier = Modifier
                                .focusRequester(rowRequester("screensaver_preview"))
                                .testTag("settings_screensaver_preview_row"),
                            onClick = onLaunchScreensaverPreview,
                        )
                    }
                }

                SettingsTabSelection.PROVIDERS -> {
                    item(key = "providers_hint") {
                        Text(
                            text = "Включённые источники автоматически объединяются в единый каталог, а все их озвучки и потоки собираются внутри карточки каждого аниме. Минимум один источник остаётся активным.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }

                    items(
                        items = repository.registry.allProviders,
                        key = { it.id },
                    ) { provider ->
                        val enabled = provider.id in settings.enabledProviders
                        val isLastEnabled = enabled && settings.enabledProviders.size <= 1
                        SettingsProviderRow(
                            provider = provider,
                            enabled = enabled,
                            isLastEnabled = isLastEnabled,
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.toggleProvider(provider.id, !enabled)
                                }
                            },
                        )
                    }

                    if (repository.streamSourceRegistry.allSources.isNotEmpty()) {
                        item(key = "stream_sources_section") {
                            Spacer(Modifier.height(8.dp))
                            SettingsSectionLabel("Дополнительные HD-источники видео")
                            Text(
                                text = "Подгружают дополнительные 1080p-озвучки в фоне внутри карточки аниме без изменения каталога.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                                modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                            )
                        }

                        items(
                            items = repository.streamSourceRegistry.allSources,
                            key = { "stream_${it.id}" },
                        ) { source ->
                            val enabled = source.id in settings.enabledStreamSources
                            SettingsStreamSourceRow(
                                source = source,
                                enabled = enabled,
                                onToggle = {
                                    scope.launch {
                                        repository.settingsStore.toggleStreamSource(source.id, !enabled)
                                    }
                                },
                            )
                        }
                    }
                }

                SettingsTabSelection.NETWORK -> {
                    val currentDoh = DohProvider.fromId(settings.dohProviderId)

                    item(key = "network_doh") {
                        SettingsActionRow(
                            title = "DNS-over-HTTPS (DoH)",
                            subtitle = "Шифрованный DNS применяется мгновенно, если провайдер ограничивает запросы",
                            icon = Icons.Rounded.Dns,
                            valueText = currentDoh.labelRu,
                            valueAccent = currentDoh != DohProvider.OFF,
                            modifier = Modifier.focusRequester(rowRequester("network_doh")),
                            onClick = { openDialog(ActiveSettingsDialog.DOH_PICKER, "network_doh") },
                        )
                    }

                    item(key = "network_diagnostics_run") {
                        SettingsActionRow(
                            title = "Проверить доступность серверов",
                            subtitle = "Диагностика API каталогов, Kodik, AnimeGO/Aniboom и SameBand",
                            icon = Icons.Rounded.NetworkCheck,
                            valueText = if (isRunningDiagnostics) "Проверка..." else "Запустить",
                            valueAccent = diagnosticsResults.isEmpty(),
                            onClick = {
                                if (!isRunningDiagnostics) {
                                    scope.launch {
                                        isRunningDiagnostics = true
                                        diagnosticsResults = NetworkDiagnostics.runDiagnostics()
                                        isRunningDiagnostics = false
                                    }
                                }
                            },
                        )
                    }

                    if (diagnosticsResults.isNotEmpty()) {
                        item(key = "network_diagnostics_label") {
                            Spacer(Modifier.height(4.dp))
                            SettingsSectionLabel("Результаты диагностики")
                        }

                        val rows = diagnosticsResults.chunked(2)
                        itemsIndexed(
                            items = rows,
                            key = { idx, _ -> "diag_row_$idx" },
                        ) { _, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                rowItems.forEach { diag ->
                                    DiagnosticResultCard(
                                        diag = diag,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }

                SettingsTabSelection.UPDATES -> {
                    item(key = "updates_version_card") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(AniColors.BgSurface)
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(16.dp))
                                .padding(horizontal = 18.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("AniStation TV", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "Установлена версия v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(AniColors.BgCard)
                                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = AniColors.AccentCyan,
                                )
                            }
                        }
                    }

                    effectiveUpdateInfo?.takeIf { it.hasUpdate }?.let { info ->
                        item(key = "updates_available_card") {
                            val sizeMb = info.apkSizeBytes?.takeIf { it > 0L }?.let { bytes ->
                                String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
                            }
                            val releaseNotesDoc = remember(info.notes) {
                                ReleaseNotesFormatter.parse(info.notes)
                            }
                            val previewItems = remember(releaseNotesDoc) {
                                releaseNotesDoc.sections
                                    .flatMap { section -> section.items.map { item -> section.title to item } }
                                    .take(3)
                            }
                            val remainingCount = (releaseNotesDoc.totalItemCount - previewItems.size).coerceAtLeast(0)
                            val hasTruncatedPreview = remainingCount > 0 ||
                                previewItems.any { (_, item) -> item.plainText.length > 130 }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(AniColors.BgCard)
                                    .border(1.5.dp, AniColors.AccentEmerald.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                                    .padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.SystemUpdate,
                                            contentDescription = null,
                                            tint = AniColors.AccentEmerald,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Text(
                                            text = "Доступно обновление ${info.latestTag}",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = AniColors.AccentEmerald,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(AniColors.BgSurface)
                                            .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(999.dp))
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = buildString {
                                                append("v${BuildConfig.VERSION_NAME} → ${info.latestTag}")
                                                if (sizeMb != null) append(" • $sizeMb")
                                            },
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = AniColors.TextSecondary,
                                            maxLines = 1,
                                        )
                                    }
                                }

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("updates_release_notes_preview")
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(AniColors.BgSurface.copy(alpha = 0.72f))
                                        .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Что нового",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = AniColors.TextMuted,
                                    )
                                    if (releaseNotesDoc.hasContent) {
                                        var lastRenderedSectionTitle: String? = null
                                        previewItems.forEach { (sectionTitle, item) ->
                                            if (sectionTitle != null && sectionTitle != lastRenderedSectionTitle) {
                                                lastRenderedSectionTitle = sectionTitle
                                                ReleaseNotesSectionTag(title = sectionTitle)
                                            }
                                            ReleaseNoteBulletRow(
                                                item = item,
                                                maxLines = 2,
                                            )
                                        }
                                        if (hasTruncatedPreview) {
                                            Text(
                                                text = if (remainingCount > 0) {
                                                    "Ещё изменений: +$remainingCount — нажмите «Что нового» для полного списка"
                                                } else {
                                                    "Нажмите «Что нового», чтобы прочитать описание целиком"
                                                },
                                                fontSize = 12.sp,
                                                color = AniColors.TextMuted,
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = "Исправления ошибок и улучшения стабильности приложения.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = AniColors.TextSecondary,
                                        )
                                    }
                                }

                                if (isDownloadingUpdate) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = downloadProgressLabel.ifBlank { "Загрузка APK с GitHub..." },
                                            color = AniColors.AccentCyan,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(999.dp))
                                                .background(AniColors.BgObsidian),
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth(downloadProgress.coerceIn(0.03f, 1f))
                                                    .height(6.dp)
                                                    .background(AniColors.AccentCoral),
                                            )
                                        }
                                    }
                                } else if (!info.apkDownloadUrl.isNullOrBlank()) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        TvActionButton(
                                            text = "Скачать и установить ${info.latestTag}",
                                            icon = Icons.Rounded.SystemUpdate,
                                            primary = true,
                                            modifier = Modifier
                                                .testTag("updates_download_install_button")
                                                .focusRequester(downloadUpdateFocusRequester),
                                            onClick = { startApkDownloadAndInstall(info) },
                                        )
                                        if (releaseNotesDoc.hasContent) {
                                            TvActionButton(
                                                text = "Что нового",
                                                icon = Icons.Rounded.Description,
                                                primary = false,
                                                modifier = Modifier
                                                    .testTag("updates_release_notes_button")
                                                    .focusRequester(rowRequester("updates_release_notes_button")),
                                                onClick = {
                                                    openDialog(
                                                        ActiveSettingsDialog.RELEASE_NOTES,
                                                        "updates_release_notes_button",
                                                    )
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = "APK-файл ещё собирается в GitHub Actions — попробуйте проверить через пару минут или установите по Wi-Fi.",
                                            color = AniColors.TextSecondary,
                                            fontSize = 12.sp,
                                        )
                                        if (releaseNotesDoc.hasContent) {
                                            TvActionButton(
                                                text = "Что нового",
                                                icon = Icons.Rounded.Description,
                                                primary = false,
                                                modifier = Modifier
                                                    .testTag("updates_release_notes_button")
                                                    .focusRequester(rowRequester("updates_release_notes_button")),
                                                onClick = {
                                                    openDialog(
                                                        ActiveSettingsDialog.RELEASE_NOTES,
                                                        "updates_release_notes_button",
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item(key = "updates_check_github") {
                        SettingsActionRow(
                            title = "Проверить обновления на GitHub",
                            subtitle = "Скачивание и установка нового релиза прямо на ТВ в один клик",
                            icon = Icons.Rounded.CloudDownload,
                            valueText = if (isCheckingUpdate) "Проверка..." else "Проверить",
                            valueAccent = true,
                            modifier = Modifier.focusRequester(rowRequester("updates_check_github")),
                            onClick = {
                                if (!isCheckingUpdate && !isDownloadingUpdate) {
                                    scope.launch {
                                        isCheckingUpdate = true
                                        updateError = null
                                        updateStatus = null
                                        updateInfo = null
                                        repository.checkLatestReleaseAndCache(BuildConfig.VERSION_NAME)
                                            .onSuccess { info ->
                                                updateInfo = info
                                                updateStatus = if (info.hasUpdate) {
                                                    "Доступно обновление ${info.latestTag} (текущая v${BuildConfig.VERSION_NAME})"
                                                } else {
                                                    "Установлена актуальная версия v${BuildConfig.VERSION_NAME} (последний релиз ${info.latestTag})"
                                                }
                                            }
                                            .onFailure { err ->
                                                updateError = err.message ?: "Не удалось проверить релизы на GitHub"
                                            }
                                        isCheckingUpdate = false
                                    }
                                }
                            },
                        )
                    }

                    item(key = "updates_auto_check") {
                        SettingsToggleRow(
                            title = "Автопроверка обновлений",
                            subtitle = "Тихая фоновая проверка при запуске и раз в час с индикатором в меню",
                            icon = Icons.Rounded.Sync,
                            enabled = settings.autoCheckUpdates,
                            modifier = Modifier.testTag("settings_auto_check_updates_toggle"),
                            onToggle = {
                                scope.launch {
                                    repository.settingsStore.setAutoCheckUpdates(!settings.autoCheckUpdates)
                                }
                            },
                        )
                    }

                    item(key = "updates_cf_model_sync") {
                        val cfSubtitle = cfModelMeta?.let { meta ->
                            "Версия ${meta.modelVersion} • ${meta.itemCount} тайтлов • обновляется автоматически без обновления APK"
                        } ?: "Не загружена (работает живой режим) • скачивается и обновляется отдельно от APK"
                        SettingsActionRow(
                            title = "База рекомендаций (CF)",
                            subtitle = cfSubtitle,
                            icon = Icons.Rounded.Sync,
                            valueText = if (isSyncingCfModel) "Обновление..." else "Обновить",
                            valueAccent = cfModelMeta == null,
                            modifier = Modifier.testTag("settings_cf_model_sync_row"),
                            onClick = {
                                if (!isSyncingCfModel) {
                                    scope.launch {
                                        isSyncingCfModel = true
                                        updateError = null
                                        updateStatus = null
                                        repository.syncCfModelIfNeeded(force = true)
                                            .onSuccess { syncRes ->
                                                when (syncRes) {
                                                    is CfSyncResult.Updated -> {
                                                        cfModelMeta = syncRes.meta
                                                        updateStatus = "База рекомендаций обновлена (${syncRes.meta.modelVersion} • ${syncRes.meta.itemCount} тайтлов)"
                                                    }
                                                    is CfSyncResult.UpToDate -> {
                                                        cfModelMeta = syncRes.meta ?: cfModelMeta
                                                        updateStatus = syncRes.meta?.let {
                                                            "База рекомендаций актуальна (${it.modelVersion})"
                                                        } ?: "База рекомендаций проверена"
                                                    }
                                                }
                                            }
                                            .onFailure { err ->
                                                updateError = "База рекомендаций: ${err.message ?: "не удалось загрузить (работает живой режим)"}"
                                            }
                                        isSyncingCfModel = false
                                    }
                                }
                            },
                        )
                    }

                    item(key = "updates_wifi_qr") {
                        SettingsActionRow(
                            title = "Загрузить APK по Wi-Fi (QR)",
                            subtitle = "Отправка APK с телефона или компьютера без флешек и ADB",
                            icon = Icons.Rounded.QrCode2,
                            valueText = "Открыть QR",
                            modifier = Modifier.focusRequester(rowRequester("updates_wifi_qr")),
                            onClick = { openDialog(ActiveSettingsDialog.WIFI_UPDATER_QR, "updates_wifi_qr") },
                        )
                    }

                    updateStatus?.let { status ->
                        item(key = "update_status") {
                            SettingsFeedbackBanner(text = status, color = AniColors.AccentEmerald)
                        }
                    }
                    updateError?.let { err ->
                        item(key = "update_error") {
                            SettingsFeedbackBanner(text = err, color = AniColors.AccentGold)
                        }
                    }

                    item(key = "updates_section_ongoing") {
                        Spacer(Modifier.height(6.dp))
                        SettingsSectionLabel("Фоновый трекер онгоингов")
                    }

                    item(key = "updates_ongoing_tracker_toggle") {
                        SettingsToggleRow(
                            title = "Фоновая проверка новых серий",
                            subtitle = "Обновление значков «+N нов.» и ленты Android TV Watch Next при наличии сети",
                            icon = Icons.Rounded.Sync,
                            enabled = settings.ongoingTrackerEnabled,
                            modifier = Modifier.testTag("settings_ongoing_tracker_toggle"),
                            onToggle = {
                                val nextEnabled = !settings.ongoingTrackerEnabled
                                scope.launch {
                                    repository.settingsStore.setOngoingTrackerEnabled(nextEnabled)
                                    OngoingEpisodeTrackerScheduler.syncSchedule(
                                        context = context,
                                        enabled = nextEnabled,
                                        intervalHours = settings.ongoingTrackerIntervalHours,
                                    )
                                }
                            },
                        )
                    }

                    item(key = "updates_ongoing_tracker_interval") {
                        SettingsActionRow(
                            title = "Интервал проверки онгоингов",
                            subtitle = if (settings.ongoingTrackerEnabled) {
                                "Периодическая проверка через WorkManager при подключении к сети"
                            } else {
                                "Включите фоновую проверку выше, чтобы запланировать расписание"
                            },
                            icon = Icons.Rounded.Tune,
                            valueText = if (settings.ongoingTrackerEnabled) {
                                "Раз в ${settings.ongoingTrackerIntervalHours} ч"
                            } else {
                                "Выкл (${settings.ongoingTrackerIntervalHours} ч)"
                            },
                            valueAccent = settings.ongoingTrackerEnabled,
                            modifier = Modifier
                                .focusRequester(rowRequester("updates_ongoing_tracker_interval"))
                                .testTag("settings_ongoing_tracker_interval"),
                            onClick = {
                                openDialog(
                                    ActiveSettingsDialog.ONGOING_TRACKER_INTERVAL_PICKER,
                                    "updates_ongoing_tracker_interval",
                                )
                            },
                        )
                    }

                    item(key = "updates_ongoing_check_now") {
                        SettingsActionRow(
                            title = "Проверить новые серии сейчас",
                            subtitle = "Проверить активные тайтлы из «Продолжить просмотр» и «Смотрю» вручную",
                            icon = Icons.Rounded.CloudDownload,
                            valueText = if (isCheckingOngoingNow) "Проверка..." else "Запустить",
                            modifier = Modifier.testTag("settings_ongoing_check_now"),
                            onClick = {
                                if (!isCheckingOngoingNow) {
                                    scope.launch {
                                        isCheckingOngoingNow = true
                                        ongoingStatus = null
                                        val res = runCatching { repository.checkForNewEpisodes(force = true) }.getOrNull()
                                        ongoingStatus = if (res != null) {
                                            "Проверено тайтлов: ${res.checkedCount} • Новые серии найдены: ${res.updatedTitlesCount}"
                                        } else {
                                            "Не удалось проверить новые серии"
                                        }
                                        isCheckingOngoingNow = false
                                    }
                                }
                            },
                        )
                    }

                    ongoingStatus?.let { status ->
                        item(key = "ongoing_status") {
                            SettingsFeedbackBanner(text = status, color = AniColors.AccentEmerald)
                        }
                    }
                }
            }
        }
        }
    }

    // Isolated Dialogs (Pickers, Profiles, QR Auth, Remote Login, Wi-Fi APK Upload)
    when (activeDialog) {
        ActiveSettingsDialog.NONE -> Unit

        ActiveSettingsDialog.QUALITY_PICKER -> {
            SettingsOptionPickerDialog(
                title = "Качество видео по умолчанию",
                icon = Icons.Rounded.HighQuality,
                options = QUALITY_OPTIONS,
                selectedValue = settings.preferredQuality,
                onSelect = { quality ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setPreferredQuality(quality) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.ASPECT_PICKER -> {
            val currentAspect = VideoAspectMode.fromStored(settings.aspectRatioMode)
            SettingsOptionPickerDialog(
                title = "Формат кадра по умолчанию",
                icon = Icons.Rounded.AspectRatio,
                options = VideoAspectMode.entries.map { mode ->
                    PickerOption(
                        value = mode,
                        title = mode.labelRu,
                        subtitle = when (mode) {
                            VideoAspectMode.FIT -> "Сохранять исходные пропорции без обрезки"
                            VideoAspectMode.ZOOM -> "Заполнить экран 16:9 с обрезкой краёв"
                            VideoAspectMode.FILL -> "Растянуть картинку на весь экран"
                        },
                    )
                },
                selectedValue = currentAspect,
                onSelect = { mode ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setAspectRatioMode(mode.storedValue) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.SUBTITLE_SIZE_PICKER -> {
            val currentSubSize = SubtitleSizePreset.fromSp(settings.subtitleSizeSp)
            SettingsOptionPickerDialog(
                title = "Размер субтитров",
                icon = Icons.Rounded.Subtitles,
                options = SubtitleSizePreset.entries.map { preset ->
                    PickerOption(value = preset, title = preset.labelRu)
                },
                selectedValue = currentSubSize,
                onSelect = { preset ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setSubtitleSizeSp(preset.sp) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.SUBTITLE_BG_PICKER -> {
            val currentSubBg = SubtitleBgPreset.fromOpacity(settings.subtitleBgOpacity)
            SettingsOptionPickerDialog(
                title = "Фон субтитров",
                icon = Icons.Rounded.Subtitles,
                options = SubtitleBgPreset.entries.map { preset ->
                    PickerOption(
                        value = preset,
                        title = preset.labelRu,
                        subtitle = "Непрозрачность подложки: ${preset.opacityPercent}%",
                    )
                },
                selectedValue = currentSubBg,
                onSelect = { preset ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setSubtitleBgOpacity(preset.opacityPercent) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.AUDIO_BOOST_PICKER -> {
            val currentBoost = AudioBoostPreset.fromGainDb(settings.audioBoostDb)
            SettingsOptionPickerDialog(
                title = "Усиление звука (Ночной режим)",
                icon = Icons.AutoMirrored.Rounded.VolumeUp,
                options = AudioBoostPreset.entries.map { preset ->
                    PickerOption(
                        value = preset,
                        title = preset.labelRu,
                        subtitle = when (preset) {
                            AudioBoostPreset.OFF -> "Стандартная громкость без усиления"
                            AudioBoostPreset.DB_3 -> "Мягкое усиление тихих диалогов (+3 дБ)"
                            AudioBoostPreset.DB_6 -> "Комфортная речь на низкой громкости (+6 дБ)"
                            AudioBoostPreset.DB_9 -> "Максимальное усиление тихих дорожек (+9 дБ)"
                        },
                    )
                },
                selectedValue = currentBoost,
                onSelect = { preset ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setAudioBoostDb(preset.gainDb) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.VIDEO_ENHANCE_INTENSITY_PICKER -> {
            val currentIntensity = VideoEnhanceMode.sanitizeIntensity(settings.videoEnhanceIntensity)
            val intensityValues = (VideoEnhanceMode.MIN_INTENSITY..VideoEnhanceMode.MAX_INTENSITY step VideoEnhanceMode.INTENSITY_STEP).toList()
            SettingsOptionPickerDialog(
                title = "Интенсивность эффекта",
                icon = Icons.Rounded.Tune,
                options = intensityValues.map { pct ->
                    PickerOption(
                        value = pct,
                        title = "$pct%",
                        subtitle = when {
                            pct <= 30 -> "Мягкая деликатная коррекция"
                            pct <= 60 -> "Сбалансированный уровень (рекомендуется)"
                            pct <= 80 -> "Выраженный эффект"
                            else -> "Максимальная интенсивность"
                        },
                    )
                },
                selectedValue = currentIntensity,
                onSelect = { pct ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setVideoEnhanceIntensity(pct) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.VIDEO_ENHANCE_MAX_SOURCE_PICKER -> {
            val currentMaxSource = VideoEnhanceMaxSource.fromStored(settings.videoEnhanceMaxSource)
            SettingsOptionPickerDialog(
                title = "Автопропуск высокого качества",
                icon = Icons.Rounded.HighQuality,
                options = VideoEnhanceMaxSource.entries.map { threshold ->
                    PickerOption(
                        value = threshold,
                        title = threshold.labelRu,
                        subtitle = threshold.descriptionRu,
                    )
                },
                selectedValue = currentMaxSource,
                onSelect = { threshold ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch { repository.settingsStore.setVideoEnhanceMaxSource(threshold) }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.DOH_PICKER -> {
            val currentDoh = DohProvider.fromId(settings.dohProviderId)
            SettingsOptionPickerDialog(
                title = "DNS-over-HTTPS (DoH)",
                icon = Icons.Rounded.Dns,
                options = DohProvider.entries.map { provider ->
                    PickerOption(
                        value = provider,
                        title = provider.labelRu,
                        subtitle = provider.dohUrl ?: "Использовать DNS вашего роутера/провайдера",
                    )
                },
                selectedValue = currentDoh,
                onSelect = { provider ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            NetworkHelper.configureDoh(provider)
                        }
                        repository.settingsStore.setDohProviderId(provider.id)
                    }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.PROFILE_MANAGER -> {
            ProfileManagerDialog(
                profiles = settings.profiles,
                activeProfileId = activeProfile.id,
                onSelectProfile = { profile ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch {
                        repository.settingsStore.setActiveProfileId(profile.id)
                        profileStatus = "Активный профиль: ${profile.name}"
                    }
                },
                onDeleteProfile = { profile ->
                    scope.launch {
                        repository.deleteLocalProfile(profile.id)
                        profileStatus = "Профиль «${profile.name}» удалён"
                    }
                },
                onOpenCreateProfile = { activeDialog = ActiveSettingsDialog.CREATE_PROFILE },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.CREATE_PROFILE -> {
            CreateProfileDialog(
                onCreate = { name ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch {
                        val created = repository.settingsStore.addProfile(name)
                        profileStatus = "Создан и активирован профиль «${created.name}»"
                    }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.PROFILE_MANAGER },
            )
        }

        ActiveSettingsDialog.QR_AUTH -> {
            QrCompanionDialog(
                title = "Быстрый вход с телефона",
                description = "Откройте страницу по QR-коду на телефоне и введите логин, пароль или Bearer токен YummyAnime.",
                qrBitmap = activeQrBitmap,
                url = activeQrUrl,
                statusMessage = serverState.statusMessage,
                errorMessage = serverState.error,
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.WIFI_UPDATER_QR -> {
            QrCompanionDialog(
                title = "Загрузка APK по Wi-Fi",
                description = "Откройте адрес по QR-коду или вручную в браузере и выберите .apk файл — установщик откроется автоматически.",
                qrBitmap = activeQrBitmap,
                url = activeQrUrl,
                statusMessage = serverState.statusMessage,
                errorMessage = serverState.error,
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.BACKUP_QR -> {
            QrCompanionDialog(
                title = "Резервная копия по Wi-Fi",
                description = "Откройте адрес по QR-коду, чтобы скачать JSON-бэкап или перенести профили, историю, прогресс, библиотеку и настройки с другого ТВ.",
                qrBitmap = activeQrBitmap,
                url = activeQrUrl,
                statusMessage = serverState.statusMessage,
                errorMessage = serverState.error,
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.ONGOING_TRACKER_INTERVAL_PICKER -> {
            val intervalOptions = AppSettings.ALLOWED_ONGOING_TRACKER_INTERVALS.map { hours ->
                PickerOption(
                    value = hours,
                    title = "Раз в $hours ч",
                    subtitle = when (hours) {
                        2 -> "Частое обновление для активных онгоингов"
                        4 -> "Оптимальный баланс для ежедневного просмотра"
                        6 -> "Рекомендуемый интервал по умолчанию (4 раза в сутки)"
                        12 -> "Дважды в день при наличии интернета"
                        else -> "Экономный режим: раз в сутки"
                    },
                )
            }
            SettingsOptionPickerDialog(
                title = "Интервал проверки онгоингов",
                icon = Icons.Rounded.Tune,
                options = intervalOptions,
                selectedValue = settings.ongoingTrackerIntervalHours,
                onSelect = { hours ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch {
                        repository.settingsStore.setOngoingTrackerIntervalHours(hours)
                        OngoingEpisodeTrackerScheduler.syncSchedule(
                            context = context,
                            enabled = settings.ongoingTrackerEnabled,
                            intervalHours = hours,
                        )
                    }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.SCREENSAVER_TIMEOUT_PICKER -> {
            val currentTimeout = ScreensaverLogic.sanitizeTimeoutMinutes(settings.screensaverTimeoutMinutes)
            SettingsOptionPickerDialog(
                title = "Запуск заставки при бездействии",
                icon = Icons.Rounded.Schedule,
                options = ScreensaverLogic.ALLOWED_TIMEOUT_MINUTES.map { minutes ->
                    PickerOption(
                        value = minutes,
                        title = ScreensaverLogic.timeoutLabelRu(minutes),
                        subtitle = when (minutes) {
                            0 -> "Заставка отключена — работает только системный сон ТВ"
                            1 -> "Быстрый запуск через 1 минуту простоя"
                            2 -> "Оптимально — запускается раньше системного сна ТВ (по умолчанию)"
                            3 -> "Комфортная пауза перед запуском заставки"
                            else -> "Запуск через 5 минут простоя"
                        },
                    )
                },
                selectedValue = currentTimeout,
                onSelect = { minutes ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch {
                        repository.settingsStore.setScreensaverTimeoutMinutes(minutes)
                    }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.SCREENSAVER_SOURCE_PICKER -> {
            val currentSource = ScreensaverSourceMode.fromStored(settings.screensaverSourceMode)
            SettingsOptionPickerDialog(
                title = "Подборка тайтлов для заставки",
                icon = Icons.Rounded.AutoAwesome,
                options = ScreensaverSourceMode.entries.map { mode ->
                    PickerOption(
                        value = mode,
                        title = mode.labelRu,
                        subtitle = mode.subtitleRu,
                    )
                },
                selectedValue = currentSource,
                onSelect = { mode ->
                    activeDialog = ActiveSettingsDialog.NONE
                    scope.launch {
                        repository.settingsStore.setScreensaverSourceMode(mode)
                    }
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.REMOTE_LOGIN -> {
            RemoteLoginDialog(
                initialAppToken = settings.yummyAppToken,
                onSubmit = { useTokenMode, login, password, bearer, appToken ->
                    val res = if (useTokenMode) {
                        repository.loginYummyWithToken(bearer, appToken.ifBlank { null })
                    } else {
                        repository.loginYummy(login, password, appToken.ifBlank { null })
                    }
                    res.onSuccess { acc ->
                        authError = null
                        authStatus = "Добро пожаловать, ${acc.nickname}!"
                        lastDialogTriggerKey = "yummy_sync_row"
                        activeDialog = ActiveSettingsDialog.NONE
                        requestRowFocus("yummy_sync_row")
                    }
                    res.exceptionOrNull()?.message
                },
                onDismiss = { activeDialog = ActiveSettingsDialog.NONE },
            )
        }

        ActiveSettingsDialog.RELEASE_NOTES -> {
            val info = effectiveUpdateInfo
            if (info == null) {
                LaunchedEffect(Unit) {
                    activeDialog = ActiveSettingsDialog.NONE
                }
            } else {
                val parsedDoc = remember(info.notes) { ReleaseNotesFormatter.parse(info.notes) }
                val sizeMb = info.apkSizeBytes?.takeIf { it > 0L }?.let { bytes ->
                    String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
                }
                ReleaseNotesDialog(
                    releaseTag = info.latestTag,
                    currentVersion = BuildConfig.VERSION_NAME,
                    sizeLabel = sizeMb,
                    document = parsedDoc,
                    canInstallNow = !info.apkDownloadUrl.isNullOrBlank() && !isDownloadingUpdate,
                    onInstallNow = {
                        lastDialogTriggerKey = "updates_check_github"
                        activeDialog = ActiveSettingsDialog.NONE
                        startApkDownloadAndInstall(info)
                    },
                    onDismiss = {
                        activeDialog = ActiveSettingsDialog.NONE
                    },
                )
            }
        }
    }
}

@Composable
private fun HeaderStatusBadge(
    dotColor: Color,
    text: String,
) {
    Row(
        modifier = Modifier
            .widthIn(max = 260.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(AniColors.BgSurface)
            .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(999.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = AniColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SettingsCategoryTab(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showBadge: Boolean = false,
    badgeTag: String? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.04f else 1f, tween(120), label = "tabScale")

    val idleBg = if (selected) Color(0x1EFFFFFF) else Color.Transparent
    val iconColor = when {
        focused -> Color.White
        selected -> AniColors.FocusCoralEnd
        else -> AniColors.TextMuted
    }
    val textColor = when {
        focused -> Color.White
        selected -> Color.White
        else -> AniColors.TextSecondary
    }
    val borderColor = if (focused) Color.White.copy(alpha = 0.28f) else Color.Transparent

    Row(
        modifier = modifier
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(10.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(10.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(10.dp))
                },
            )
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconColor,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        if (showBadge) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .then(if (badgeTag != null) Modifier.testTag(badgeTag) else Modifier)
                    .clip(CircleShape)
                    .background(if (focused) Color.White else AniColors.AccentEmerald),
            )
        }
    }
}

@Composable
private fun SettingsSectionLabel(text: String) {
    Text(
        text = text.uppercase(Locale.getDefault()),
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.8.sp,
        color = AniColors.TextMuted,
        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
    )
}

@Composable
private fun SettingsFeedbackBanner(
    text: String,
    color: Color,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    valueText: String? = null,
    valueAccent: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.015f else 1f, tween(110), label = "rowScale")

    val borderColor = if (focused) Color.White.copy(alpha = 0.26f) else Color.Transparent
    val titleColor = if (focused) Color.White else AniColors.TextPrimary
    val subtitleColor = if (focused) Color.White.copy(alpha = 0.85f) else AniColors.TextMuted
    val iconTint = if (focused) Color.White else AniColors.TextSecondary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(Color(0x0DFFFFFF), RoundedCornerShape(12.dp))
                },
            )
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 15.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.width(16.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!valueText.isNullOrBlank()) {
                Text(
                    text = valueText,
                    fontSize = 13.sp,
                    fontWeight = if (focused || valueAccent) FontWeight.SemiBold else FontWeight.Medium,
                    color = when {
                        focused -> Color.White
                        valueAccent -> AniColors.FocusCoralEnd
                        else -> AniColors.TextSecondary
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = if (focused) Color.White else AniColors.TextMuted.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabledLabel: String = "Вкл",
    disabledLabel: String = "Выкл",
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.015f else 1f, tween(110), label = "toggleRowScale")

    val borderColor = if (focused) Color.White.copy(alpha = 0.26f) else Color.Transparent
    val titleColor = if (focused) Color.White else AniColors.TextPrimary
    val subtitleColor = if (focused) Color.White.copy(alpha = 0.85f) else AniColors.TextMuted
    val iconTint = if (focused) Color.White else AniColors.TextSecondary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onToggle)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(Color(0x0DFFFFFF), RoundedCornerShape(12.dp))
                },
            )
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp),
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontSize = 15.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.width(16.dp))

        ToggleStatePill(
            enabled = enabled,
            focused = focused,
            enabledLabel = enabledLabel,
            disabledLabel = disabledLabel,
        )
    }
}

@Composable
private fun ToggleStatePill(
    enabled: Boolean,
    focused: Boolean,
    enabledLabel: String = "Вкл",
    disabledLabel: String = "Выкл",
    locked: Boolean = false,
) {
    val pillBg = when {
        focused -> Color(0x30FFFFFF)
        locked -> AniColors.BgCard
        enabled -> AniColors.AccentEmerald.copy(alpha = 0.16f)
        else -> AniColors.BgCard
    }
    val dotColor = when {
        enabled && focused -> Color.White
        locked -> AniColors.TextMuted
        enabled -> AniColors.AccentEmerald
        focused -> Color.White.copy(alpha = 0.55f)
        else -> AniColors.TextMuted
    }
    val textColor = when {
        focused -> Color.White
        locked -> AniColors.TextSecondary
        enabled -> AniColors.AccentEmerald
        else -> AniColors.TextSecondary
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(pillBg)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (locked) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = "Нельзя отключить последний источник",
                tint = dotColor,
                modifier = Modifier.size(13.dp),
            )
        } else {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Text(
            text = if (enabled) enabledLabel else disabledLabel,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
        )
    }
}

@Composable
private fun SettingsProviderRow(
    provider: AnimeProvider,
    enabled: Boolean,
    isLastEnabled: Boolean,
    onToggle: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.015f else 1f, tween(110), label = "provScale")
    val accent = Color(provider.accentColorHex)

    val borderColor = if (focused) Color.White.copy(alpha = 0.26f) else Color.Transparent
    val titleColor = if (focused) Color.White else AniColors.TextPrimary
    val subtitleColor = if (focused) Color.White.copy(alpha = 0.85f) else AniColors.TextMuted

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onToggle)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(12.dp))
                } else {
                    Modifier.background(Color(0x0DFFFFFF), RoundedCornerShape(12.dp))
                },
            )
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (focused) Color.White else accent),
                )
                Text(
                    text = provider.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = titleColor,
                )
                if (provider.supportsAccountSync) {
                    Text(
                        text = "• Синхронизация аккаунта",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (focused) Color.White.copy(alpha = 0.92f) else AniColors.AccentGold,
                    )
                }
            }
            Text(
                text = if (isLastEnabled) {
                    "${provider.description} (единственный активный источник)"
                } else {
                    provider.description
                },
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor,
            )
        }
        Spacer(Modifier.width(16.dp))
        ToggleStatePill(
            enabled = enabled,
            focused = focused,
            enabledLabel = "Включён",
            disabledLabel = "Выключен",
            locked = isLastEnabled,
        )
    }
}

@Composable
private fun SettingsStreamSourceRow(
    source: StreamSourceProvider,
    enabled: Boolean,
    onToggle: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.02f else 1f, tween(120), label = "streamSrcScale")
    val accent = Color(source.accentColorHex)

    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        enabled -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }
    val subtitleColor = if (focused) Color.White.copy(alpha = 0.88f) else AniColors.TextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interactionSource, indication = null, onClick = onToggle)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(16.dp))
                } else {
                    Modifier.background(AniColors.BgSurface, RoundedCornerShape(16.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(CircleShape)
                        .background(if (focused) Color.White else accent),
                )
                Text(
                    text = source.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                    color = Color.White,
                )
                Text(
                    text = "• ${source.maxQualityBadge}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) Color.White.copy(alpha = 0.92f) else accent,
                )
            }
            Text(
                text = source.description,
                style = MaterialTheme.typography.bodyMedium,
                color = subtitleColor,
            )
        }
        Spacer(Modifier.width(16.dp))
        ToggleStatePill(
            enabled = enabled,
            focused = focused,
            enabledLabel = "Включён",
            disabledLabel = "Выключен",
            locked = false,
        )
    }
}

@Composable
private fun DiagnosticResultCard(
    diag: EndpointDiagnostic,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val statusColor = if (diag.reachable) AniColors.AccentEmerald else AniColors.AccentCoral
    Column(
        modifier = modifier
            .clickable(interactionSource = interactionSource, indication = null, onClick = {})
            .clip(RoundedCornerShape(14.dp))
            .background(if (focused) AniColors.BgCard else AniColors.BgSurface)
            .border(
                width = 1.5.dp,
                color = if (focused) AniColors.FocusCoralStart else statusColor.copy(alpha = 0.45f),
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(statusColor),
                )
                Text(
                    text = diag.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${diag.latencyMs} мс",
                color = AniColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = if (diag.reachable) diag.host else "${diag.host} • ${diag.error ?: "недоступен"}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (diag.reachable) AniColors.TextSecondary else AniColors.AccentCoral,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(7.dp))
                    .background(statusColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                Text(
                    text = diag.httpCode?.let { "HTTP $it" } ?: "Ошибка",
                    color = statusColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun <T> SettingsOptionPickerDialog(
    title: String,
    icon: ImageVector,
    options: List<PickerOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val selectedIndex = options.indexOfFirst { it.value == selectedValue }.coerceAtLeast(0)
        val listState = rememberLazyListState()
        val itemRequesters = remember(options.size) { List(options.size) { FocusRequester() } }

        LaunchedEffect(options.size, selectedIndex) {
            if (options.isEmpty()) return@LaunchedEffect
            listState.scrollToItem((selectedIndex - 1).coerceAtLeast(0))
            withFrameNanos {}
            runCatching { itemRequesters[selectedIndex].requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = AniColors.AccentCoral,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(text = title, style = MaterialTheme.typography.headlineSmall)
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = options,
                        key = { idx, opt -> "${opt.title}_$idx" },
                    ) { idx, option ->
                        PickerOptionRow(
                            title = option.title,
                            subtitle = option.subtitle,
                            selected = option.value == selectedValue,
                            focusRequester = itemRequesters[idx],
                            onClick = { onSelect(option.value) },
                        )
                    }
                }

                Text(
                    text = "Назад — закрыть",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextMuted,
                )
            }
        }
    }
}

@Composable
private fun PickerOptionRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    focusRequester: FocusRequester,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(if (focused) 1.025f else 1f, tween(120), label = "pickerScale")

    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.28f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }
    val titleColor = Color.White
    val subColor = if (focused) Color.White.copy(alpha = 0.88f) else AniColors.TextSecondary

    Row(
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, RoundedCornerShape(14.dp))
                } else {
                    Modifier.background(idleBg, RoundedCornerShape(14.dp))
                },
            )
            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.SemiBold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = subColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Spacer(Modifier.width(12.dp))
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = if (focused) Color.White else AniColors.AccentEmerald,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ProfileManagerDialog(
    profiles: List<LocalProfile>,
    activeProfileId: String,
    onSelectProfile: (LocalProfile) -> Unit,
    onDeleteProfile: (LocalProfile) -> Unit,
    onOpenCreateProfile: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val selectedIndex = profiles.indexOfFirst { it.id == activeProfileId }.coerceAtLeast(0)
        val listState = rememberLazyListState()
        val itemRequesters = remember(profiles.size) { List(profiles.size) { FocusRequester() } }

        LaunchedEffect(profiles.size, selectedIndex) {
            if (profiles.isEmpty()) return@LaunchedEffect
            listState.scrollToItem((selectedIndex - 1).coerceAtLeast(0))
            withFrameNanos {}
            runCatching { itemRequesters[selectedIndex].requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(580.dp)
                    .heightIn(max = 470.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Group,
                            contentDescription = null,
                            tint = AniColors.AccentCoral,
                            modifier = Modifier.size(22.dp),
                        )
                        Text("Профили зрителей", style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(
                        text = "Всего: ${profiles.size}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = AniColors.TextMuted,
                    )
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(
                        items = profiles,
                        key = { _, p -> p.id },
                    ) { idx, profile ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PickerOptionRow(
                                title = profile.name,
                                subtitle = if (profile.id == AppSettings.DEFAULT_PROFILE_ID) "Базовый профиль" else null,
                                selected = profile.id == activeProfileId,
                                focusRequester = itemRequesters[idx],
                                onClick = { onSelectProfile(profile) },
                                modifier = Modifier.weight(1f),
                            )
                            if (profile.id != AppSettings.DEFAULT_PROFILE_ID) {
                                TvActionButton(
                                    text = "Удалить",
                                    icon = Icons.Rounded.DeleteOutline,
                                    onClick = { onDeleteProfile(profile) },
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvActionButton(
                        text = "Новый профиль",
                        icon = Icons.Rounded.PersonAdd,
                        primary = true,
                        onClick = onOpenCreateProfile,
                    )
                    TvActionButton(
                        text = "Закрыть",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun CreateProfileDialog(
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var customName by remember { mutableStateOf("") }
    val firstPresetRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { firstPresetRequester.requestFocus() }
    }

    val tvFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AniColors.AccentCoral,
        unfocusedBorderColor = AniColors.BorderSubtle,
        focusedContainerColor = AniColors.BgObsidian,
        unfocusedContainerColor = AniColors.BgObsidian,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.PersonAdd, null, tint = AniColors.AccentCoral)
                    Text("Новый профиль", style = MaterialTheme.typography.headlineSmall)
                }

                Text(
                    text = "Выберите быстрый шаблон или введите своё имя профиля:",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = "+ Детский",
                        icon = Icons.Rounded.PersonAdd,
                        modifier = Modifier.focusRequester(firstPresetRequester),
                        onClick = { onCreate("Детский") },
                    )
                    TvActionButton(
                        text = "+ Второй зритель",
                        icon = Icons.Rounded.PersonAdd,
                        onClick = { onCreate("Второй зритель") },
                    )
                }

                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it.take(24) },
                    label = { Text("Своё имя профиля") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = tvFieldColors,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = "Создать",
                        primary = true,
                        muted = customName.isBlank(),
                        onClick = {
                            val trimmed = customName.trim()
                            if (trimmed.isNotBlank()) {
                                onCreate(trimmed)
                            }
                        },
                    )
                    TvActionButton(
                        text = "Назад",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun QrCompanionDialog(
    title: String,
    description: String,
    qrBitmap: android.graphics.Bitmap?,
    url: String,
    statusMessage: String,
    errorMessage: String?,
    onDismiss: () -> Unit,
) {
    val closeRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { closeRequester.requestFocus() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(660.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.AccentCoral.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.QrCode2, null, tint = AniColors.AccentCoral)
                    Text(title, style = MaterialTheme.typography.headlineSmall)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (qrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp),
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = title,
                                modifier = Modifier.size(196.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(description, style = MaterialTheme.typography.bodyMedium)
                        if (url.isNotBlank()) {
                            Text(
                                text = url,
                                color = AniColors.AccentCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                            )
                        } else {
                            Text(
                                text = errorMessage ?: "Запуск локального Wi-Fi сервера...",
                                color = AniColors.TextSecondary,
                                fontSize = 13.sp,
                            )
                        }
                        if (statusMessage.isNotBlank()) {
                            Text(
                                text = statusMessage,
                                color = AniColors.AccentGold,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (!errorMessage.isNullOrBlank() && url.isNotBlank()) {
                            Text(
                                text = errorMessage,
                                color = AniColors.AccentCoral,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TvActionButton(
                        text = "Закрыть",
                        modifier = Modifier.focusRequester(closeRequester),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteLoginDialog(
    initialAppToken: String,
    onSubmit: suspend (
        useTokenMode: Boolean,
        login: String,
        password: String,
        bearer: String,
        appToken: String,
    ) -> String?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var useTokenMode by remember { mutableStateOf(false) }
    var login by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var bearer by remember { mutableStateOf("") }
    var appToken by remember(initialAppToken) { mutableStateOf(initialAppToken) }
    var isBusy by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    val initialFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { initialFocusRequester.requestFocus() }
    }

    val tvFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AniColors.AccentCoral,
        unfocusedBorderColor = AniColors.BorderSubtle,
        focusedContainerColor = AniColors.BgObsidian,
        unfocusedContainerColor = AniColors.BgObsidian,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(560.dp)
                    .heightIn(max = 460.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Login, null, tint = AniColors.AccentCoral)
                    Text("Вход в YummyAnime с пульта", style = MaterialTheme.typography.headlineSmall)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvChip(
                        text = "Логин и пароль",
                        selected = !useTokenMode,
                        modifier = Modifier.focusRequester(initialFocusRequester),
                        onClick = { useTokenMode = false },
                    )
                    TvChip("Bearer токен", selected = useTokenMode, onClick = { useTokenMode = true })
                }

                if (!useTokenMode) {
                    OutlinedTextField(
                        value = login,
                        onValueChange = { login = it },
                        label = { Text("Логин или Email") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        colors = tvFieldColors,
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Пароль") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        colors = tvFieldColors,
                    )
                } else {
                    OutlinedTextField(
                        value = bearer,
                        onValueChange = { bearer = it },
                        label = { Text("Bearer токен пользователя") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth(),
                        colors = tvFieldColors,
                    )
                }

                OutlinedTextField(
                    value = appToken,
                    onValueChange = { appToken = it },
                    label = { Text("X-Application токен (опционально)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    modifier = Modifier.fillMaxWidth(),
                    colors = tvFieldColors,
                )

                localError?.let { err ->
                    Text(err, color = AniColors.AccentCoral, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = if (isBusy) "Подключение..." else "Войти",
                        icon = Icons.AutoMirrored.Rounded.Login,
                        primary = true,
                        onClick = {
                            if (!isBusy) {
                                scope.launch {
                                    isBusy = true
                                    localError = null
                                    val err = onSubmit(useTokenMode, login, password, bearer, appToken)
                                    if (!err.isNullOrBlank()) {
                                        localError = err
                                    }
                                    isBusy = false
                                }
                            }
                        },
                    )
                    TvActionButton(
                        text = "Отмена",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}

private fun releaseNotesSectionAccent(title: String): Color = when (title.lowercase()) {
    "новое" -> AniColors.AccentEmerald
    "исправления" -> AniColors.AccentCyan
    "улучшения" -> AniColors.AccentGold
    "удалено", "безопасность" -> AniColors.AccentCoral
    else -> AniColors.AccentCoral
}

private fun ReleaseNoteItem.toAnnotatedString(): AnnotatedString = buildAnnotatedString {
    spans.forEach { span ->
        when (span.style) {
            ReleaseNoteSpanStyle.NORMAL -> append(span.text)
            ReleaseNoteSpanStyle.BOLD -> withStyle(
                SpanStyle(
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                ),
            ) {
                append(span.text)
            }
            ReleaseNoteSpanStyle.CODE -> withStyle(
                SpanStyle(
                    color = AniColors.AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                ),
            ) {
                append(span.text)
            }
        }
    }
}

@Composable
private fun ReleaseNotesSectionTag(title: String) {
    val accent = releaseNotesSectionAccent(title)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(accent),
        )
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = accent,
        )
    }
}

@Composable
private fun ReleaseNoteBulletRow(
    item: ReleaseNoteItem,
    maxLines: Int = Int.MAX_VALUE,
) {
    val annotated = remember(item) { item.toAnnotatedString() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (item.isSubItem) 16.dp else 0.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (item.isSubItem) "◦" else "•",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (item.isSubItem) AniColors.TextMuted else AniColors.AccentCoral,
        )
        Text(
            text = annotated,
            style = MaterialTheme.typography.bodyMedium,
            color = AniColors.TextSecondary,
            lineHeight = 20.sp,
            maxLines = maxLines,
            overflow = if (maxLines == Int.MAX_VALUE) TextOverflow.Clip else TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ReleaseNotesDialog(
    releaseTag: String,
    currentVersion: String,
    sizeLabel: String?,
    document: ReleaseNotesDocument,
    canInstallNow: Boolean,
    onInstallNow: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val closeFocusRequester = remember { FocusRequester() }
        val scrollStepPx = with(LocalDensity.current) { 88.dp.toPx() }
        var scrollJob by remember { mutableStateOf<Job?>(null) }

        LaunchedEffect(Unit) {
            withFrameNanos {}
            runCatching { closeFocusRequester.requestFocus() }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(720.dp)
                    .heightIn(max = 460.dp)
                    .testTag("release_notes_dialog")
                    .onPreviewKeyEvent { keyEvent ->
                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (keyEvent.key) {
                            Key.DirectionDown -> {
                                if (listState.canScrollForward) {
                                    scrollJob?.cancel()
                                    scrollJob = scope.launch { listState.animateScrollBy(scrollStepPx) }
                                    true
                                } else {
                                    false
                                }
                            }
                            Key.DirectionUp -> {
                                if (listState.canScrollBackward) {
                                    scrollJob?.cancel()
                                    scrollJob = scope.launch { listState.animateScrollBy(-scrollStepPx) }
                                    true
                                } else {
                                    false
                                }
                            }
                            else -> false
                        }
                    }
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.ModalFrostedBg)
                    .border(1.5.dp, AniColors.BorderSubtle, RoundedCornerShape(24.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = AniColors.AccentEmerald,
                            modifier = Modifier.size(22.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Что нового в $releaseTag",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                            Text(
                                text = buildString {
                                    append("v$currentVersion → $releaseTag")
                                    if (sizeLabel != null) append(" • $sizeLabel")
                                },
                                fontSize = 12.sp,
                                color = AniColors.TextSecondary,
                            )
                        }
                    }
                    if (listState.canScrollForward || listState.canScrollBackward) {
                        Text(
                            text = "▲ / ▼ прокрутка",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AniColors.TextMuted,
                        )
                    }
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(14.dp))
                        .background(AniColors.BgCard)
                        .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(14.dp)),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!document.hasContent) {
                        item(key = "notes_empty") {
                            Text(
                                text = "Исправления ошибок и улучшения стабильности приложения.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = AniColors.TextSecondary,
                            )
                        }
                    } else {
                        document.sections.forEachIndexed { sectionIndex, section ->
                            if (!section.title.isNullOrBlank()) {
                                item(key = "sec_header_$sectionIndex") {
                                    if (sectionIndex > 0) {
                                        Spacer(Modifier.height(4.dp))
                                    }
                                    ReleaseNotesSectionTag(title = section.title)
                                }
                            }
                            itemsIndexed(
                                items = section.items,
                                key = { itemIndex, _ -> "sec_${sectionIndex}_item_$itemIndex" },
                            ) { _, item ->
                                ReleaseNoteBulletRow(item = item)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (canInstallNow) {
                        TvActionButton(
                            text = "Скачать и установить $releaseTag",
                            icon = Icons.Rounded.SystemUpdate,
                            primary = true,
                            modifier = Modifier.testTag("release_notes_dialog_install"),
                            onClick = onInstallNow,
                        )
                    }
                    TvActionButton(
                        text = "Закрыть",
                        primary = !canInstallNow,
                        modifier = Modifier
                            .testTag("release_notes_dialog_close")
                            .focusRequester(closeFocusRequester),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
