package com.anistation.tv.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.anistation.tv.auth.CompanionAuthServer
import com.anistation.tv.auth.CompanionServerState
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.data.local.AppSettings
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SearchBarRowHeight = 56.dp

internal enum class VoiceSearchBackend {
    RECOGNIZER_INTENT,
    SPEECH_RECOGNIZER,
    UNAVAILABLE,
}

internal fun detectVoiceSearchBackend(context: Context): VoiceSearchBackend {
    val intent = buildVoiceRecognitionIntent()
    val hasIntentActivity = runCatching {
        intent.resolveActivity(context.packageManager) != null
    }.getOrDefault(false)
    if (hasIntentActivity) return VoiceSearchBackend.RECOGNIZER_INTENT

    val hasService = runCatching {
        SpeechRecognizer.isRecognitionAvailable(context)
    }.getOrDefault(false)
    if (hasService) return VoiceSearchBackend.SPEECH_RECOGNIZER

    return VoiceSearchBackend.UNAVAILABLE
}

internal fun buildVoiceRecognitionIntent(): Intent =
    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PROMPT, "Назовите аниме")
    }

internal fun voiceErrorMessage(errorCode: Int): String = when (errorCode) {
    SpeechRecognizer.ERROR_AUDIO -> "Не удалось записать звук с микрофона"
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Нет разрешения на использование микрофона"
    SpeechRecognizer.ERROR_NETWORK,
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
    -> "Ошибка сети при распознавании речи"
    SpeechRecognizer.ERROR_NO_MATCH,
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
    -> "Речь не распознана. Попробуйте сказать название ещё раз"
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Служба распознавания занята. Попробуйте через секунду"
    else -> "Не удалось выполнить голосовой ввод (код $errorCode)"
}

private val QuickQueries = listOf(
    "One Piece",
    "Наруто",
    "Магическая битва",
    "Блич",
    "Атака титанов",
    "Клинок, рассекающий демонов",
    "Провожающая в последний путь Фрирен",
)

@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun SearchScreen(
    repository: AnimeRepository,
    state: SearchTabState,
    isTopLayer: Boolean = true,
    initialQuery: String = "",
    onConsumeInitialQuery: () -> Unit = {},
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by repository.settingsFlow.collectAsState(initial = AppSettings())
    val searchHistory = settings.searchHistory
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }

    val voiceBackend = remember(context) { detectVoiceSearchBackend(context) }
    val isVoiceAvailable = voiceBackend != VoiceSearchBackend.UNAVAILABLE

    var isVoiceListening by remember { mutableStateOf(false) }
    var voicePartialText by remember { mutableStateOf("") }
    var voiceFeedbackMessage by remember { mutableStateOf<String?>(null) }
    var voiceFeedbackIsError by remember { mutableStateOf(false) }
    var activeRecognizer by remember { mutableStateOf<SpeechRecognizer?>(null) }
    var showQrSearchDialog by remember { mutableStateOf(false) }

    val voiceButtonFocus = remember { FocusRequester() }
    val qrButtonFocus = remember { FocusRequester() }
    val searchInputFocus = remember { FocusRequester() }
    val voiceCancelFocus = remember { FocusRequester() }
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    fun restoreFocusToVoiceButton() {
        scope.launch {
            withFrameNanos {}
            runCatching { voiceButtonFocus.requestFocus() }
        }
    }

    fun stopInAppVoiceRecognition(feedback: String? = null, isError: Boolean = false) {
        runCatching {
            activeRecognizer?.cancel()
            activeRecognizer?.destroy()
        }
        activeRecognizer = null
        isVoiceListening = false
        voicePartialText = ""
        if (feedback != null) {
            voiceFeedbackMessage = feedback
            voiceFeedbackIsError = isError
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                activeRecognizer?.cancel()
                activeRecognizer?.destroy()
            }
            activeRecognizer = null
        }
    }

    fun executeSearch(q: String) {
        val trimmed = q.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        val seq = ++requestSeq
        val isRetrySameErrorQuery = state.errorMsg != null && state.query.trim().equals(trimmed, ignoreCase = true)
        voiceFeedbackMessage = null
        state.query = trimmed
        state.isSearching = true
        if (!isRetrySameErrorQuery) {
            state.errorMsg = null
        }
        state.hasSearched = true

        searchJob = scope.launch {
            try {
                launch { runCatching { repository.settingsStore.addSearchHistory(trimmed) } }
                val res = repository.searchUnified(trimmed)
                if (seq != requestSeq) return@launch
                state.unifiedResults = res.unifiedItems
                state.resultsByProvider = res.resultsByProvider
                state.errorMsg = null
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                state.unifiedResults = emptyList()
                state.resultsByProvider = emptyMap()
                state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка поиска"
            } finally {
                if (seq == requestSeq) {
                    state.isSearching = false
                }
            }
        }
    }

    suspend fun executeSearchFromCompanion(q: String): Result<Int> = withContext(Dispatchers.Main.immediate) {
        val trimmed = q.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Введите название аниме"))
        }
        searchJob?.cancel()
        val seq = ++requestSeq
        voiceFeedbackMessage = null
        state.query = trimmed
        state.isSearching = true
        state.errorMsg = null
        state.hasSearched = true

        val deferred = CompletableDeferred<Result<Int>>()
        searchJob = scope.launch {
            try {
                launch { runCatching { repository.settingsStore.addSearchHistory(trimmed) } }
                val res = repository.searchUnified(trimmed)
                if (seq != requestSeq) {
                    deferred.cancel()
                    return@launch
                }
                state.unifiedResults = res.unifiedItems
                state.resultsByProvider = res.resultsByProvider
                deferred.complete(Result.success(res.unifiedItems.size))
            } catch (e: CancellationException) {
                deferred.cancel(e)
                throw e
            } catch (err: Throwable) {
                if (seq == requestSeq) {
                    state.unifiedResults = emptyList()
                    state.resultsByProvider = emptyMap()
                    state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка поиска"
                }
                deferred.complete(Result.failure(err))
            } finally {
                if (seq == requestSeq) {
                    state.isSearching = false
                }
            }
        }
        deferred.await()
    }

    val companionServer = remember(repository) {
        CompanionAuthServer(
            onSearchQueryReceived = { query -> executeSearchFromCompanion(query) },
        )
    }
    val companionState by companionServer.state.collectAsState()

    // Start local Wi-Fi companion server ONLY while the QR search dialog is open (#41)
    val shouldRunCompanionServer = showQrSearchDialog && isTopLayer
    DisposableEffect(companionServer, shouldRunCompanionServer) {
        if (shouldRunCompanionServer) {
            companionServer.start()
        } else {
            companionServer.stop()
        }
        onDispose { companionServer.stop() }
    }

    fun startInAppSpeechRecognizer() {
        stopInAppVoiceRecognition()
        val recognizer = runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (recognizer == null) {
            voiceFeedbackMessage = "Голосовой ввод недоступен на этом устройстве"
            voiceFeedbackIsError = true
            restoreFocusToVoiceButton()
            return
        }

        activeRecognizer = recognizer
        isVoiceListening = true
        voicePartialText = ""
        voiceFeedbackMessage = null

        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    if (!partial.isNullOrBlank()) {
                        voicePartialText = partial
                    }
                }

                override fun onResults(results: Bundle?) {
                    val spoken = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                    stopInAppVoiceRecognition()
                    if (!spoken.isNullOrBlank()) {
                        executeSearch(spoken)
                    } else {
                        voiceFeedbackMessage = "Речь не распознана. Попробуйте ещё раз"
                        voiceFeedbackIsError = true
                    }
                    restoreFocusToVoiceButton()
                }

                override fun onError(error: Int) {
                    stopInAppVoiceRecognition(
                        feedback = voiceErrorMessage(error),
                        isError = true,
                    )
                    restoreFocusToVoiceButton()
                }
            },
        )

        runCatching {
            recognizer.startListening(buildVoiceRecognitionIntent())
        }.onFailure {
            stopInAppVoiceRecognition(
                feedback = "Не удалось запустить распознавание речи на этом ТВ",
                isError = true,
            )
            restoreFocusToVoiceButton()
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            startInAppSpeechRecognizer()
        } else {
            voiceFeedbackMessage = "Нет разрешения на микрофон для голосового поиска"
            voiceFeedbackIsError = true
            restoreFocusToVoiceButton()
        }
    }

    val voiceActivityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isVoiceListening = false
        when (result.resultCode) {
            Activity.RESULT_OK -> {
                val spoken = result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    ?.trim()
                if (!spoken.isNullOrBlank()) {
                    executeSearch(spoken)
                } else {
                    voiceFeedbackMessage = "Речь не распознана. Попробуйте ещё раз"
                    voiceFeedbackIsError = true
                }
            }
            Activity.RESULT_CANCELED -> {
                voiceFeedbackMessage = "Голосовой ввод отменён"
                voiceFeedbackIsError = false
            }
            else -> {
                voiceFeedbackMessage = "Ошибка системного голосового ввода"
                voiceFeedbackIsError = true
            }
        }
        restoreFocusToVoiceButton()
    }

    fun triggerVoiceSearch() {
        when (voiceBackend) {
            VoiceSearchBackend.UNAVAILABLE -> {
                voiceFeedbackMessage =
                    "Голосовой ввод не поддерживается системой на этом ТВ — используйте клавиатуру или быстрые запросы ниже"
                voiceFeedbackIsError = true
            }
            VoiceSearchBackend.RECOGNIZER_INTENT -> {
                voiceFeedbackMessage = null
                isVoiceListening = true
                runCatching {
                    voiceActivityLauncher.launch(buildVoiceRecognitionIntent())
                }.onFailure {
                    isVoiceListening = false
                    if (runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)) {
                        val hasPerm = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO,
                        ) == PackageManager.PERMISSION_GRANTED
                        if (hasPerm) startInAppSpeechRecognizer()
                        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    } else {
                        voiceFeedbackMessage = "Системный голосовой ввод недоступен на этом устройстве"
                        voiceFeedbackIsError = true
                        restoreFocusToVoiceButton()
                    }
                }
            }
            VoiceSearchBackend.SPEECH_RECOGNIZER -> {
                val hasPerm = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                if (hasPerm) {
                    startInAppSpeechRecognizer()
                } else {
                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }
        }
    }

    LaunchedEffect(isVoiceListening, activeRecognizer) {
        if (isVoiceListening && activeRecognizer != null) {
            withFrameNanos {}
            runCatching { voiceCancelFocus.requestFocus() }
        }
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            if (initialQuery != state.query || !state.hasSearched) {
                executeSearch(initialQuery)
            }
            onConsumeInitialQuery()
        }
    }

    LaunchedEffect(isTopLayer, state.resultsByProvider.size) {
        if (!isTopLayer) return@LaunchedEffect
        val targetKey = state.lastFocusedKey ?: return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        if (focusRequesters.containsKey(targetKey)) {
            runCatching { focusRequesters[targetKey]?.requestFocus() }
            state.lastFocusedKey = null
        }
    }

    val historyLowerSet = remember(searchHistory) {
        searchHistory.map { it.trim().lowercase() }.toSet()
    }
    val filteredQuickQueries = remember(historyLowerSet) {
        QuickQueries.filter { it.trim().lowercase() !in historyLowerSet }
    }

    val resultsList = remember(state.unifiedResults, state.resultsByProvider) {
        state.unifiedResults.ifEmpty {
            state.resultsByProvider.values.flatten().distinctBy { it.compositeKey }
        }
    }

    val verticalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 32.dp,
        trailingMargin = 48.dp,
    )
    val horizontalBringIntoViewSpec = rememberTvEdgeBringIntoViewSpec(
        leadingMargin = 24.dp,
        trailingMargin = 40.dp,
    )

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right) {
                        val isHeaderVisible = state.listState.layoutInfo.visibleItemsInfo.any { it.key == "search_header" }
                        if (isHeaderVisible && state.listState.firstVisibleItemIndex == 0) {
                            searchInputFocus
                        } else {
                            FocusRequester.Default
                        }
                    } else {
                        FocusRequester.Default
                    }
                }
                exit = { direction ->
                    if (direction == FocusDirection.Down ||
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
        val availableWidth = (maxWidth - 64.dp).coerceAtLeast(240.dp)
        val posterCols = calculateGridColumns(availableWidth, minCardWidth = 148.dp, spacing = 16.dp)
        val resultRows = remember(resultsList, posterCols) { resultsList.chunked(posterCols) }

        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
            LazyColumn(
                state = state.listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "search_header") {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Поиск аниме",
                                style = MaterialTheme.typography.headlineMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TvActionButton(
                                text = "С телефона (QR)",
                                icon = Icons.Rounded.QrCode2,
                                selected = showQrSearchDialog,
                                modifier = Modifier
                                    .heightIn(min = SearchBarRowHeight)
                                    .focusRequester(qrButtonFocus)
                                    .testTag("search_qr_button"),
                                onClick = {
                                    if (isVoiceListening && activeRecognizer != null) {
                                        stopInAppVoiceRecognition()
                                    }
                                    showQrSearchDialog = true
                                },
                            )
                        }
                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            val focusManager = LocalFocusManager.current
                            val submitButtonFocus = remember { FocusRequester() }
                            OutlinedTextField(
                                value = state.query,
                                onValueChange = {
                                    state.query = it
                                    if (voiceFeedbackMessage != null) voiceFeedbackMessage = null
                                },
                                placeholder = {
                                    Text(
                                        text = "Введите название аниме (например, One Piece)",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = SearchBarRowHeight)
                                    .focusRequester(searchInputFocus)
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                        when (keyEvent.key) {
                                            Key.DirectionDown -> {
                                                focusManager.moveFocus(FocusDirection.Down)
                                                true
                                            }
                                            Key.DirectionUp -> {
                                                runCatching { qrButtonFocus.requestFocus() }.isSuccess ||
                                                    focusManager.moveFocus(FocusDirection.Up)
                                                true
                                            }
                                            Key.DirectionRight -> {
                                                runCatching { submitButtonFocus.requestFocus() }.isSuccess ||
                                                    focusManager.moveFocus(FocusDirection.Right)
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                                    .testTag("search_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AniColors.AccentCoral,
                                    unfocusedBorderColor = AniColors.BorderSubtle,
                                    focusedContainerColor = AniColors.BgSurface,
                                    unfocusedContainerColor = AniColors.BgSurface,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { executeSearch(state.query) }),
                            )
                            TvActionButton(
                                text = "Найти",
                                icon = Icons.Rounded.Search,
                                primary = true,
                                modifier = Modifier
                                    .heightIn(min = SearchBarRowHeight)
                                    .focusRequester(submitButtonFocus)
                                    .testTag("search_submit_button"),
                                onClick = { executeSearch(state.query) },
                            )
                            TvActionButton(
                                text = if (isVoiceListening) "Слушаю..." else "Голос",
                                icon = if (isVoiceAvailable) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                                selected = isVoiceListening,
                                muted = !isVoiceAvailable,
                                modifier = Modifier
                                    .heightIn(min = SearchBarRowHeight)
                                    .focusRequester(voiceButtonFocus)
                                    .testTag("search_voice_button"),
                                onClick = {
                                    if (isVoiceListening && activeRecognizer != null) {
                                        stopInAppVoiceRecognition(feedback = "Голосовой ввод отменён", isError = false)
                                    } else {
                                        triggerVoiceSearch()
                                    }
                                },
                            )
                        }

                        if (voiceFeedbackMessage != null) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AniColors.BgSurface)
                                    .border(
                                        width = 1.dp,
                                        color = if (voiceFeedbackIsError) AniColors.AccentCoral.copy(alpha = 0.7f) else AniColors.BorderSubtle,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("search_voice_feedback"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = if (isVoiceAvailable) Icons.Rounded.Info else Icons.Rounded.MicOff,
                                    contentDescription = null,
                                    tint = if (voiceFeedbackIsError) AniColors.AccentCoral else AniColors.AccentCyan,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = voiceFeedbackMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (voiceFeedbackIsError) Color.White else AniColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        if (searchHistory.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_history_section"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = AniColors.AccentCyan,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Text(
                                        text = "Недавние запросы",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = AniColors.TextSecondary,
                                    )
                                }
                                TvChip(
                                    text = "Очистить",
                                    selected = false,
                                    accentColor = AniColors.AccentCoral,
                                    modifier = Modifier.testTag("search_history_clear"),
                                    onClick = {
                                        scope.launch {
                                            runCatching { searchInputFocus.requestFocus() }
                                            repository.settingsStore.clearSearchHistory()
                                            withFrameNanos {}
                                            runCatching { searchInputFocus.requestFocus() }
                                        }
                                    },
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(searchHistory, key = { "history_$it" }) { historyItem ->
                                        TvChip(
                                            text = historyItem,
                                            selected = state.query.equals(historyItem, ignoreCase = true),
                                            accentColor = AniColors.AccentCyan,
                                            modifier = Modifier.testTag("search_history_chip_$historyItem"),
                                            onClick = { executeSearch(historyItem) },
                                        )
                                    }
                                }
                            }
                        }

                        if (filteredQuickQueries.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    items(filteredQuickQueries, key = { it }) { preset ->
                                        TvChip(
                                            text = preset,
                                            selected = state.query.equals(preset, ignoreCase = true),
                                            onClick = { executeSearch(preset) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (state.isSearching && state.errorMsg == null) {
                    item(key = "searching") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = AniColors.AccentCoral)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = "Ищем «${state.query}» во всех источниках...",
                                    color = AniColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                } else if (state.errorMsg != null) {
                    item(key = "search_error") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(AniColors.BgSurface)
                                .border(1.dp, AniColors.BorderSubtle, RoundedCornerShape(18.dp))
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = state.errorMsg.orEmpty(),
                                style = MaterialTheme.typography.titleMedium,
                                color = AniColors.AccentCoral,
                                textAlign = TextAlign.Center,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TvActionButton(
                                    text = if (state.isSearching) "Поиск..." else "Повторить",
                                    icon = Icons.Rounded.Refresh,
                                    primary = true,
                                    onClick = {
                                        if (!state.isSearching) {
                                            executeSearch(state.query)
                                        }
                                    },
                                )
                                TvActionButton(
                                    text = "Настройки DNS (DoH)",
                                    icon = Icons.Rounded.Settings,
                                    onClick = onOpenSettings,
                                )
                            }
                        }
                    }
                } else if (state.hasSearched) {
                    if (resultsList.isEmpty()) {
                        item(key = "no_results") {
                            Text(
                                text = "По запросу «${state.query}» ничего не найдено. Попробуйте написать название на русском или английском.",
                                style = MaterialTheme.typography.titleMedium,
                                color = AniColors.TextSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        item(key = "results_count") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.testTag("search_unified_results_header"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(20.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(AniColors.AccentCoral),
                                )
                                Text(
                                    text = "Найдено (${resultsList.size})",
                                    style = MaterialTheme.typography.headlineSmall,
                                )
                            }
                        }

                        itemsIndexed(resultRows, key = { idx, _ -> "search_row_${posterCols}_$idx" }) { _, rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                rowItems.forEach { anime ->
                                    val cardKey = "search:${anime.compositeKey}"
                                    AnimePosterCard(
                                        item = anime,
                                        cardWidth = null,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("search_card_${anime.compositeKey}"),
                                        focusRequester = requesterFor(cardKey),
                                        onClick = {
                                            state.lastFocusedKey = cardKey
                                            onOpenAnime(anime.providerId, anime.id)
                                        },
                                    )
                                }
                                repeat(posterCols - rowItems.size) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        // In-app SpeechRecognizer listening dialog (isolated modal window so D-pad cannot leak behind scrim)
        if (isVoiceListening && activeRecognizer != null) {
            Dialog(
                onDismissRequest = {
                    stopInAppVoiceRecognition(feedback = "Голосовой ввод отменён", isError = false)
                    restoreFocusToVoiceButton()
                },
                properties = DialogProperties(usePlatformDefaultWidth = false),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xCC04060C)),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = AniColors.BgSurface,
                        border = BorderStroke(1.5.dp, AniColors.AccentCoral),
                    ) {
                        Column(
                            modifier = Modifier
                                .width(440.dp)
                                .padding(28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .background(AniColors.AccentCoral.copy(alpha = 0.2f))
                                    .border(2.dp, AniColors.AccentCoral, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = null,
                                    tint = AniColors.AccentCoral,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                            Text(
                                text = "Слушаю... Назовите аниме",
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White,
                            )
                            Text(
                                text = voicePartialText.ifBlank { "Говорите в микрофон пульта" },
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (voicePartialText.isNotBlank()) AniColors.AccentCyan else AniColors.TextSecondary,
                                fontWeight = if (voicePartialText.isNotBlank()) FontWeight.SemiBold else FontWeight.Normal,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            TvActionButton(
                                text = "Отмена",
                                icon = Icons.Rounded.Close,
                                modifier = Modifier.focusRequester(voiceCancelFocus),
                                onClick = {
                                    stopInAppVoiceRecognition(feedback = "Голосовой ввод отменён", isError = false)
                                    restoreFocusToVoiceButton()
                                },
                            )
                        }
                    }
                }
            }
        }

        if (showQrSearchDialog) {
            SearchQrCompanionDialog(
                serverState = companionState,
                isSearching = state.isSearching,
                hasResults = resultsList.isNotEmpty(),
                onShowResults = {
                    showQrSearchDialog = false
                    scope.launch {
                        withFrameNanos {}
                        withFrameNanos {}
                        val firstItem = state.unifiedResults.firstOrNull()
                            ?: state.resultsByProvider.values.flatten().distinctBy { it.compositeKey }.firstOrNull()
                        val firstCardKey = firstItem?.let { "search:${it.compositeKey}" }
                        val focusedResult = firstCardKey != null &&
                            runCatching { focusRequesters[firstCardKey]?.requestFocus() }.isSuccess
                        if (!focusedResult) {
                            runCatching { qrButtonFocus.requestFocus() }
                        }
                    }
                },
                onDismiss = {
                    showQrSearchDialog = false
                    scope.launch {
                        withFrameNanos {}
                        runCatching { qrButtonFocus.requestFocus() }
                    }
                },
            )
        }
    }
}

@Composable
private fun SearchQrCompanionDialog(
    serverState: CompanionServerState,
    isSearching: Boolean,
    hasResults: Boolean,
    onShowResults: () -> Unit,
    onDismiss: () -> Unit,
) {
    val searchUrl = remember(serverState.url) {
        if (serverState.url.isNotBlank()) "${serverState.url}/search" else ""
    }
    val qrBitmap by produceState<Bitmap?>(initialValue = null, key1 = searchUrl) {
        value = if (searchUrl.isNotBlank()) {
            withContext(Dispatchers.Default) {
                CompanionAuthServer.generateQrBitmap(searchUrl, 400)
            }
        } else {
            null
        }
    }
    val showResultsFocus = remember { FocusRequester() }
    val closeFocus = remember { FocusRequester() }
    val hasReceivedQuery = serverState.lastSearchQuery.isNotBlank()

    LaunchedEffect(Unit) {
        withFrameNanos {}
        runCatching { closeFocus.requestFocus() }
    }

    LaunchedEffect(hasReceivedQuery, isSearching) {
        if (hasReceivedQuery && !isSearching) {
            withFrameNanos {}
            runCatching { showResultsFocus.requestFocus() }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xCC04060C))
                .testTag("search_qr_dialog"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(680.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(AniColors.BgSurface)
                    .border(1.5.dp, AniColors.AccentCoral.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
                    .padding(26.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.QrCode2, null, tint = AniColors.AccentCoral)
                    Text("Поиск с телефона (QR)", style = MaterialTheme.typography.headlineSmall)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val currentQrBitmap = qrBitmap
                    if (currentQrBitmap != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(12.dp),
                        ) {
                            Image(
                                bitmap = currentQrBitmap.asImageBitmap(),
                                contentDescription = "QR для ввода поискового запроса с телефона",
                                modifier = Modifier.size(196.dp),
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Отсканируйте QR-код на телефоне (в той же Wi-Fi сети) и введите название аниме. Диалог остаётся открытым для исправления опечаток и повторных запросов.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (searchUrl.isNotBlank()) {
                            Text(
                                text = searchUrl,
                                color = AniColors.AccentCyan,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                modifier = Modifier.testTag("search_qr_url"),
                            )
                        } else {
                            Text(
                                text = serverState.error ?: "Запуск локального Wi-Fi сервера...",
                                color = AniColors.TextSecondary,
                                fontSize = 13.sp,
                            )
                        }

                        if (hasReceivedQuery) {
                            val resultText = when {
                                isSearching || serverState.lastSearchCount == null ->
                                    "Запрос «${serverState.lastSearchQuery}» • Идёт поиск..."
                                else ->
                                    "Запрос «${serverState.lastSearchQuery}» • Найдено результатов: ${serverState.lastSearchCount}"
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(AniColors.BgCard)
                                    .border(
                                        width = 1.dp,
                                        color = if (serverState.error != null) AniColors.AccentCoral else AniColors.AccentEmerald.copy(alpha = 0.6f),
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .testTag("search_qr_status"),
                            ) {
                                Text(
                                    text = serverState.error ?: resultText,
                                    color = if (serverState.error != null) AniColors.AccentCoral else AniColors.AccentEmerald,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else if (serverState.statusMessage.isNotBlank()) {
                            Text(
                                text = serverState.statusMessage,
                                color = AniColors.AccentGold,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    if (hasReceivedQuery || hasResults) {
                        TvActionButton(
                            text = "Показать результаты",
                            icon = Icons.Rounded.Visibility,
                            primary = true,
                            modifier = Modifier
                                .focusRequester(showResultsFocus)
                                .testTag("search_qr_show_results_button"),
                            onClick = onShowResults,
                        )
                    }
                    TvActionButton(
                        text = "Закрыть",
                        modifier = Modifier
                            .focusRequester(closeFocus)
                            .testTag("search_qr_close_button"),
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
