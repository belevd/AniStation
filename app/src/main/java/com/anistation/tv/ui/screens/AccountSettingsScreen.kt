package com.anistation.tv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.anistation.tv.BuildConfig
import com.anistation.tv.auth.CompanionAuthServer
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.data.remote.DohProvider
import com.anistation.tv.data.remote.EndpointDiagnostic
import com.anistation.tv.data.remote.GitHubUpdateChecker
import com.anistation.tv.data.remote.NetworkDiagnostics
import com.anistation.tv.data.remote.NetworkHelper
import com.anistation.tv.data.remote.ReleaseUpdateInfo
import com.anistation.tv.player.SubtitleBgPreset
import com.anistation.tv.player.SubtitleSizePreset
import com.anistation.tv.player.VideoAspectMode
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountSettingsScreen(
    repository: AnimeRepository,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val account = settings.yummyAccount

    var manualLogin by remember { mutableStateOf("") }
    var manualPassword by remember { mutableStateOf("") }
    var manualBearer by remember { mutableStateOf("") }
    var manualAppToken by remember(settings.yummyAppToken) { mutableStateOf(settings.yummyAppToken) }
    var useTokenMode by remember { mutableStateOf(false) }
    var authStatus by remember { mutableStateOf<String?>(null) }
    var authError by remember { mutableStateOf<String?>(null) }
    var isBusy by remember { mutableStateOf(false) }

    // Wi-Fi APK updater & GitHub release OTA state
    var showWifiUpdaterQr by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadProgressLabel by remember { mutableStateOf("") }
    var updateInfo by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }

    // Local viewer profiles state
    var newProfileName by remember { mutableStateOf("") }
    var profileStatus by remember { mutableStateOf<String?>(null) }

    // Network diagnostics state
    var isRunningDiagnostics by remember { mutableStateOf(false) }
    var diagnosticsResults by remember { mutableStateOf<List<EndpointDiagnostic>>(emptyList()) }

    val companionServer = remember(context) {
        CompanionAuthServer(
            onCredentialsLogin = { l, p, appTok -> repository.loginYummy(l, p, appTok) },
            onTokenLogin = { bearer, appTok -> repository.loginYummyWithToken(bearer, appTok) },
            onAuthSuccess = { acc ->
                scope.launch {
                    authStatus = "Аккаунт ${acc.nickname} подключён и синхронизирован!"
                    authError = null
                }
            },
            apkCacheDir = context.cacheDir,
            onApkUploaded = { file ->
                scope.launch {
                    updateError = null
                    updateStatus = "APK получен по Wi-Fi, запускаем системный установщик..."
                    CompanionAuthServer.launchApkInstaller(context, file)
                        .onFailure { err ->
                            updateStatus = null
                            updateError = "Не удалось открыть установщик: ${err.message}"
                        }
                }
            },
        )
    }
    val serverState by companionServer.state.collectAsState()

    // Start local Wi-Fi QR companion server when user is logged out OR explicitly opens the Wi-Fi APK updater
    val shouldRunCompanionServer = !account.isLoggedIn || showWifiUpdaterQr
    DisposableEffect(companionServer, shouldRunCompanionServer) {
        if (shouldRunCompanionServer) {
            companionServer.start()
        } else {
            companionServer.stop()
        }
        onDispose { companionServer.stop() }
    }

    val qrBitmap = remember(serverState.url) {
        if (serverState.url.isNotBlank()) CompanionAuthServer.generateQrBitmap(serverState.url, 380) else null
    }
    val updaterUrl = remember(serverState.url) {
        if (serverState.url.isNotBlank()) "${serverState.url}/#update" else ""
    }
    val updaterQrBitmap = remember(updaterUrl) {
        if (updaterUrl.isNotBlank()) CompanionAuthServer.generateQrBitmap(updaterUrl, 380) else null
    }

    val tvFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = AniColors.AccentCoral,
        unfocusedBorderColor = AniColors.BorderSubtle,
        focusedContainerColor = AniColors.BgObsidian,
        unfocusedContainerColor = AniColors.BgObsidian,
        focusedTextColor = Color.White,
        unfocusedTextColor = Color.White,
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item(key = "title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Аккаунт и настройки", style = MaterialTheme.typography.headlineMedium)
                Text(
                    text = "AniStation v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AniColors.TextMuted,
                )
            }
        }

        // 1. YummyAnime Account Section
        item(key = "yummy_account") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Person, null, tint = AniColors.AccentCoral)
                    Text("Аккаунт YummyAnime (yummyani.me)", style = MaterialTheme.typography.headlineSmall)
                }

                if (account.isLoggedIn) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (account.avatarUrl.isNotBlank()) {
                                AsyncImage(
                                    model = account.avatarUrl,
                                    contentDescription = account.nickname,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .border(2.dp, AniColors.AccentCoral, CircleShape),
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(AniColors.AccentCoralSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Person, null, tint = AniColors.AccentCoral, modifier = Modifier.size(34.dp))
                                }
                            }
                            Column {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(account.nickname, style = MaterialTheme.typography.headlineSmall)
                                    Icon(Icons.Rounded.CheckCircle, null, tint = AniColors.AccentEmerald, modifier = Modifier.size(20.dp))
                                }
                                Text("ID: ${account.userId} • Облачная синхронизация серий и списков активна", style = MaterialTheme.typography.bodyMedium)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvActionButton(
                                text = if (isBusy) "Синхронизация..." else "Синхронизировать",
                                icon = Icons.Rounded.Sync,
                                primary = true,
                                onClick = {
                                    scope.launch {
                                        isBusy = true
                                        authError = null
                                        repository.syncYummyCloudData()
                                            .onSuccess { authStatus = it }
                                            .onFailure { authError = it.message }
                                        isBusy = false
                                    }
                                },
                            )
                            TvActionButton(
                                text = "Выйти",
                                icon = Icons.AutoMirrored.Rounded.Logout,
                                onClick = {
                                    scope.launch {
                                        repository.logoutYummy()
                                        authStatus = "Вы вышли из аккаунта"
                                    }
                                },
                            )
                        }
                    }
                } else {
                    // Dual-mode TV login: QR Code Companion (left) + Remote Fallback (right)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        // Left: QR Companion Card
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(AniColors.BgCard)
                                .border(1.dp, AniColors.AccentCoral.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Rounded.QrCode2, null, tint = AniColors.AccentCoral)
                                Text("Быстрый вход с телефона", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "Наведите камеру телефона на QR-код (в той же Wi-Fi сети) и введите логин или токен с телефона.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (qrBitmap != null) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.White)
                                        .padding(10.dp),
                                ) {
                                    Image(
                                        bitmap = qrBitmap.asImageBitmap(),
                                        contentDescription = "QR код входа",
                                        modifier = Modifier.size(185.dp),
                                    )
                                }
                                Text(
                                    text = serverState.url,
                                    color = AniColors.AccentCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                )
                            } else {
                                Text(
                                    text = serverState.error ?: "Запуск локального сервера входа...",
                                    color = AniColors.TextSecondary,
                                    fontSize = 13.sp,
                                )
                            }
                            if (serverState.statusMessage.isNotBlank()) {
                                Text(serverState.statusMessage, fontSize = 12.sp, color = AniColors.AccentGold)
                            }
                        }

                        // Right: Direct Remote Input Fallback
                        Column(
                            modifier = Modifier
                                .weight(1.15f)
                                .clip(RoundedCornerShape(16.dp))
                                .background(AniColors.BgCard)
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(16.dp))
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("Вход с пульта ТВ", style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TvChip("Логин и пароль", selected = !useTokenMode, onClick = { useTokenMode = false })
                                TvChip("Bearer токен", selected = useTokenMode, onClick = { useTokenMode = true })
                            }

                            if (!useTokenMode) {
                                OutlinedTextField(
                                    value = manualLogin,
                                    onValueChange = { manualLogin = it },
                                    label = { Text("Логин или Email") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = tvFieldColors,
                                )
                                OutlinedTextField(
                                    value = manualPassword,
                                    onValueChange = { manualPassword = it },
                                    label = { Text("Пароль") },
                                    singleLine = true,
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = tvFieldColors,
                                )
                            } else {
                                OutlinedTextField(
                                    value = manualBearer,
                                    onValueChange = { manualBearer = it },
                                    label = { Text("Bearer токен пользователя") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = tvFieldColors,
                                )
                            }

                            OutlinedTextField(
                                value = manualAppToken,
                                onValueChange = { manualAppToken = it },
                                label = { Text("X-Application токен (опционально)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                colors = tvFieldColors,
                            )

                            TvActionButton(
                                text = if (isBusy) "Подключение..." else "Войти в YummyAnime",
                                icon = Icons.AutoMirrored.Rounded.Login,
                                primary = true,
                                onClick = {
                                    if (!isBusy) {
                                        scope.launch {
                                            isBusy = true
                                            authError = null
                                            authStatus = null
                                            val res = if (useTokenMode) {
                                                repository.loginYummyWithToken(manualBearer, manualAppToken.ifBlank { null })
                                            } else {
                                                repository.loginYummy(manualLogin, manualPassword, manualAppToken.ifBlank { null })
                                            }
                                            res.onSuccess { acc ->
                                                authStatus = "Добро пожаловать, ${acc.nickname}!"
                                            }.onFailure { err ->
                                                authError = err.message ?: "Ошибка входа"
                                            }
                                            isBusy = false
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                authStatus?.let { Text(it, color = AniColors.AccentEmerald, fontWeight = FontWeight.SemiBold) }
                authError?.let { Text(it, color = AniColors.AccentCoral, fontWeight = FontWeight.SemiBold) }
            }
        }

        // 2. Multi-Source Catalog Providers Section
        item(key = "providers_settings") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("Источники каталогов (модульная система)", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Включайте нужные каталоги — они объединяются в Главной, Поиске и Истории просмотров.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                repository.registry.allProviders.forEach { provider ->
                    val enabled = provider.id in settings.enabledProviders
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(AniColors.BgCard)
                            .border(1.dp, if (enabled) Color(provider.accentColorHex).copy(alpha = 0.6f) else AniColors.BorderSubtle, RoundedCornerShape(14.dp))
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(Color(provider.accentColorHex)),
                                )
                                Text(provider.displayName, style = MaterialTheme.typography.titleMedium)
                                if (provider.supportsAccountSync) {
                                    Text("• Синхронизация аккаунта", fontSize = 12.sp, color = AniColors.AccentGold)
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(provider.description, style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.width(16.dp))
                        TvActionButton(
                            text = if (enabled) "Включён" else "Выключен",
                            selected = enabled,
                            primary = enabled,
                            onClick = {
                                scope.launch {
                                    repository.settingsStore.toggleProvider(provider.id, !enabled)
                                }
                            },
                        )
                    }
                }
            }
        }

        // 3. Player Preferences Section
        item(key = "player_settings") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Настройки видеоплеера", style = MaterialTheme.typography.headlineSmall)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Качество видео по умолчанию", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0 to "Авто", 1080 to "1080p", 720 to "720p", 480 to "480p", 360 to "360p").forEach { (q, label) ->
                            TvChip(
                                text = label,
                                selected = settings.preferredQuality == q,
                                onClick = { scope.launch { repository.settingsStore.setPreferredQuality(q) } },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("Автопропуск опенингов", style = MaterialTheme.typography.titleMedium)
                        Text("Если отключено — в плеере появляется кнопка «Пропустить опенинг»", style = MaterialTheme.typography.bodyMedium)
                    }
                    TvActionButton(
                        text = if (settings.autoSkipOpening) "Включён" else "По кнопке",
                        selected = settings.autoSkipOpening,
                        onClick = { scope.launch { repository.settingsStore.setAutoSkipOpening(!settings.autoSkipOpening) } },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Автопереход на следующую серию", style = MaterialTheme.typography.titleMedium)
                        Text("5-секундный таймер в конце серии", style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.width(16.dp))
                    TvActionButton(
                        text = if (settings.autoPlayNextEpisode) "Включён" else "Выключен",
                        selected = settings.autoPlayNextEpisode,
                        onClick = { scope.launch { repository.settingsStore.setAutoPlayNext(!settings.autoPlayNextEpisode) } },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Формат кадра по умолчанию", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val currentAspect = VideoAspectMode.fromStored(settings.aspectRatioMode)
                        VideoAspectMode.entries.forEach { mode ->
                            TvChip(
                                text = mode.shortLabel,
                                selected = currentAspect == mode,
                                onClick = { scope.launch { repository.settingsStore.setAspectRatioMode(mode.storedValue) } },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Пропуск филлеров", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Автоматически перепрыгивать филлерные серии в One Piece, Наруто, Блич",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Spacer(Modifier.width(16.dp))
                    TvActionButton(
                        text = if (settings.skipFillers) "Включён" else "Выключен",
                        selected = settings.skipFillers,
                        onClick = { scope.launch { repository.settingsStore.setSkipFillers(!settings.skipFillers) } },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Размер субтитров", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val currentSubSize = SubtitleSizePreset.fromSp(settings.subtitleSizeSp)
                        SubtitleSizePreset.entries.forEach { preset ->
                            TvChip(
                                text = preset.labelRu,
                                selected = currentSubSize == preset,
                                onClick = { scope.launch { repository.settingsStore.setSubtitleSizeSp(preset.sp) } },
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Фон субтитров", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val currentSubBg = SubtitleBgPreset.fromOpacity(settings.subtitleBgOpacity)
                        SubtitleBgPreset.entries.forEach { preset ->
                            TvChip(
                                text = preset.labelRu,
                                selected = currentSubBg == preset,
                                onClick = { scope.launch { repository.settingsStore.setSubtitleBgOpacity(preset.opacityPercent) } },
                            )
                        }
                    }
                }
            }
        }

        // 4. Local Viewer Profiles Section (#15)
        item(key = "profiles_settings") {
            val activeProfile = settings.activeProfile
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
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
                        Icon(Icons.Rounded.Group, null, tint = AniColors.AccentCoral)
                        Text("Профили зрителей", style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(
                        text = "Активен: ${activeProfile.name}",
                        style = MaterialTheme.typography.labelLarge,
                        color = AniColors.AccentCyan,
                    )
                }

                Text(
                    text = "Для каждого профиля хранится своя история просмотров, отметки серий и личная библиотека.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    settings.profiles.forEach { profile ->
                        TvChip(
                            text = profile.name,
                            selected = profile.id == activeProfile.id,
                            onClick = {
                                scope.launch {
                                    repository.settingsStore.setActiveProfileId(profile.id)
                                    profileStatus = "Активный профиль: ${profile.name}"
                                }
                            },
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvActionButton(
                        text = "+ Детский",
                        icon = Icons.Rounded.PersonAdd,
                        onClick = {
                            scope.launch {
                                val created = repository.settingsStore.addProfile("Детский")
                                profileStatus = "Создан и активирован профиль «${created.name}»"
                            }
                        },
                    )
                    TvActionButton(
                        text = "+ Второй зритель",
                        icon = Icons.Rounded.PersonAdd,
                        onClick = {
                            scope.launch {
                                val created = repository.settingsStore.addProfile("Второй зритель")
                                profileStatus = "Создан и активирован профиль «${created.name}»"
                            }
                        },
                    )
                    if (activeProfile.id != AppSettings.DEFAULT_PROFILE_ID) {
                        TvActionButton(
                            text = "Удалить текущий",
                            icon = Icons.Rounded.DeleteOutline,
                            onClick = {
                                scope.launch {
                                    val removedName = activeProfile.name
                                    repository.deleteLocalProfile(activeProfile.id)
                                    profileStatus = "Профиль «$removedName» удалён"
                                }
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = newProfileName,
                        onValueChange = { newProfileName = it },
                        label = { Text("Своё имя профиля") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        colors = tvFieldColors,
                    )
                    TvActionButton(
                        text = "+ Создать",
                        primary = true,
                        onClick = {
                            val trimmed = newProfileName.trim()
                            if (trimmed.isNotBlank()) {
                                scope.launch {
                                    val created = repository.settingsStore.addProfile(trimmed)
                                    newProfileName = ""
                                    profileStatus = "Создан и активирован профиль «${created.name}»"
                                }
                            }
                        },
                    )
                }

                profileStatus?.let { status ->
                    Text(status, color = AniColors.AccentEmerald, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 5. Wi-Fi APK Updater & GitHub Release Check Section (#13)
        item(key = "updates_settings") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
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
                        Icon(Icons.Rounded.SystemUpdate, null, tint = AniColors.AccentCoral)
                        Text("Обновление приложения", style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(
                        text = "v${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.labelLarge,
                        color = AniColors.TextSecondary,
                    )
                }

                Text(
                    text = "Отправляйте новый APK прямо с телефона или Mac в локальной Wi-Fi сети без флешек и ADB, либо проверяйте релизы на GitHub.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TvActionButton(
                        text = if (showWifiUpdaterQr) "Скрыть QR загрузки APK" else "Загрузить APK по Wi-Fi (QR)",
                        icon = Icons.Rounded.QrCode2,
                        primary = !showWifiUpdaterQr,
                        selected = showWifiUpdaterQr,
                        onClick = { showWifiUpdaterQr = !showWifiUpdaterQr },
                    )
                    TvActionButton(
                        text = if (isCheckingUpdate) "Проверка GitHub..." else "Проверить обновления на GitHub",
                        icon = Icons.Rounded.CloudDownload,
                        onClick = {
                            if (!isCheckingUpdate && !isDownloadingUpdate) {
                                scope.launch {
                                    isCheckingUpdate = true
                                    updateError = null
                                    updateStatus = null
                                    updateInfo = null
                                    GitHubUpdateChecker.checkLatestRelease(BuildConfig.VERSION_NAME)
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

                if (showWifiUpdaterQr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(AniColors.BgCard)
                            .border(1.dp, AniColors.AccentCoral.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (updaterQrBitmap != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.White)
                                    .padding(10.dp),
                            ) {
                                Image(
                                    bitmap = updaterQrBitmap.asImageBitmap(),
                                    contentDescription = "QR код загрузки APK по Wi-Fi",
                                    modifier = Modifier.size(168.dp),
                                )
                            }
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("Загрузка APK с телефона или компьютера", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Отсканируйте QR-код или откройте адрес ниже в браузере в той же Wi-Fi сети и выберите .apk файл — установщик на ТВ откроется автоматически.",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            if (updaterUrl.isNotBlank()) {
                                Text(
                                    text = updaterUrl,
                                    color = AniColors.AccentCyan,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                )
                            } else {
                                Text(
                                    text = serverState.error ?: "Запуск локального Wi-Fi сервера...",
                                    color = AniColors.TextSecondary,
                                    fontSize = 13.sp,
                                )
                            }
                            if (serverState.statusMessage.isNotBlank()) {
                                Text(
                                    text = serverState.statusMessage,
                                    color = AniColors.AccentGold,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                            serverState.error?.let { err ->
                                Text(
                                    text = err,
                                    color = AniColors.AccentCoral,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                updateInfo?.takeIf { it.hasUpdate }?.let { info ->
                    val sizeMb = info.apkSizeBytes?.takeIf { it > 0L }?.let { bytes ->
                        String.format(Locale.US, "%.1f МБ", bytes / (1024.0 * 1024.0))
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(AniColors.BgCard)
                            .border(1.dp, AniColors.AccentEmerald.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = buildString {
                                append("Новый релиз: ${info.latestTag}")
                                if (sizeMb != null) append(" • $sizeMb")
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = AniColors.AccentEmerald,
                        )
                        if (info.notes.isNotBlank()) {
                            Text(
                                text = info.notes.take(280),
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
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
                            TvActionButton(
                                text = "Скачать и установить ${info.latestTag}",
                                icon = Icons.Rounded.SystemUpdate,
                                primary = true,
                                onClick = {
                                    if (!isDownloadingUpdate) {
                                        scope.launch {
                                            isDownloadingUpdate = true
                                            downloadProgress = 0f
                                            downloadProgressLabel = "Подключение к GitHub..."
                                            updateError = null
                                            updateStatus = null

                                            val downloadResult = GitHubUpdateChecker.downloadApk(
                                                downloadUrl = info.apkDownloadUrl,
                                                cacheDir = context.cacheDir,
                                                fileName = info.apkFileName ?: "AniStation-${info.latestTag}.apk",
                                                expectedSizeBytes = info.apkSizeBytes,
                                                onProgress = { downloaded, total ->
                                                    val dlMb = downloaded / (1024.0 * 1024.0)
                                                    val label = if (total > 0L) {
                                                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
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
                                },
                            )
                        } else {
                            Text(
                                text = "APK-файл ещё собирается в GitHub Actions — попробуйте проверить через пару минут или установите по Wi-Fi.",
                                color = AniColors.TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }

                updateStatus?.let { status ->
                    Text(status, color = AniColors.AccentEmerald, fontWeight = FontWeight.SemiBold)
                }
                updateError?.let { err ->
                    Text(err, color = AniColors.AccentGold, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // 6. Network, DNS-over-HTTPS & Diagnostics Section (#14)
        item(key = "network_diagnostics") {
            val currentDoh = DohProvider.fromId(settings.dohProviderId)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AniColors.BgSurface)
                    .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.Dns, null, tint = AniColors.AccentCoral)
                    Text("Сеть, DNS-over-HTTPS и диагностика", style = MaterialTheme.typography.headlineSmall)
                }

                Text(
                    text = "Если провайдер ограничивает или замедляет DNS-запросы, переключитесь на шифрованный DNS-over-HTTPS — настройка применяется мгновенно.",
                    style = MaterialTheme.typography.bodyMedium,
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("DNS-over-HTTPS (DoH)", style = MaterialTheme.typography.titleMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DohProvider.entries.forEach { provider ->
                            TvChip(
                                text = provider.labelRu,
                                selected = currentDoh == provider,
                                onClick = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            NetworkHelper.configureDoh(provider)
                                        }
                                        repository.settingsStore.setDohProviderId(provider.id)
                                    }
                                },
                            )
                        }
                    }
                }

                TvActionButton(
                    text = if (isRunningDiagnostics) "Проверка серверов..." else "Проверить доступность серверов",
                    icon = Icons.Rounded.NetworkCheck,
                    primary = diagnosticsResults.isEmpty(),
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

                if (diagnosticsResults.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        diagnosticsResults.forEach { diag ->
                            val statusColor = if (diag.reachable) AniColors.AccentEmerald else AniColors.AccentCoral
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(AniColors.BgCard)
                                    .border(1.dp, statusColor.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                    .focusable()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(statusColor),
                                    )
                                    Column {
                                        Text(diag.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            text = if (diag.reachable) {
                                                diag.host
                                            } else {
                                                "${diag.host} • ${diag.error ?: "недоступен"}"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (diag.reachable) AniColors.TextSecondary else AniColors.AccentCoral,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(statusColor.copy(alpha = 0.16f))
                                            .padding(horizontal = 10.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            text = diag.httpCode?.let { "HTTP $it" } ?: "Ошибка",
                                            color = statusColor,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        text = "${diag.latencyMs} мс",
                                        color = AniColors.TextPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
