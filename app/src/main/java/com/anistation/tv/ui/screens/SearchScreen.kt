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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.anistation.tv.domain.model.AnimeIdentityLogic
import com.anistation.tv.domain.model.AnimeItem
import com.anistation.tv.domain.model.WatchListType
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.AnimeQuickActionsDialog
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.components.TvScreenHeader
import com.anistation.tv.ui.components.calculateGridColumns
import com.anistation.tv.ui.components.rememberTvEdgeBringIntoViewSpec
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.theme.AniColors
import com.anistation.tv.ui.theme.AniSpacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val SearchBarRowHeight = 56.dp

internal enum class VoiceSearchBackend {
    RECOGNIZER_INTENT,
    SPEECH_RECOGNIZER,
    UNAVAILABLE,
}

@Volatile
private var cachedVoiceBackend: VoiceSearchBackend? = null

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
    val allLibrary by repository.allLibraryFlow.collectAsState(initial = emptyList())
    val canonicalMap by repository.canonicalByProviderKeyFlow.collectAsState(initial = emptyMap())
    val libraryByKey = remember(allLibrary) {
        LibraryLogic.indexLibraryByCanonicalOrKey(allLibrary)
    }
    val searchHistory = settings.searchHistory
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }
    var keyboardTypedSeq by remember { mutableIntStateOf(0) }
    var quickActionAnime by remember { mutableStateOf<AnimeItem?>(null) }
    var quickActionTriggerKey by remember { mutableStateOf<String?>(null) }

    val voiceBackend by produceState(
        initialValue = cachedVoiceBackend ?: VoiceSearchBackend.UNAVAILABLE,
        key1 = context,
    ) {
        if (cachedVoiceBackend == null) {
            val detected = withContext(Dispatchers.IO) { detectVoiceSearchBackend(context) }
            cachedVoiceBackend = detected
            value = detected
        } else {
            value = cachedVoiceBackend!!
        }
    }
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

    fun executeSearch(q: String, saveToHistory: Boolean = true) {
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
                if (saveToHistory) {
                    launch { runCatching { repository.settingsStore.addSearchHistory(trimmed) } }
                }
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

    // Live debounced search when typing via the built-in TV keyboard (YouTube TV / Netflix pattern)
    LaunchedEffect(keyboardTypedSeq) {
        if (keyboardTypedSeq == 0) return@LaunchedEffect
        val trimmed = state.query.trim()
        if (trimmed.length < 2) {
            if (trimmed.isEmpty()) {
                searchJob?.cancel()
                state.isSearching = false
                state.errorMsg = null
                state.hasSearched = false
                state.unifiedResults = emptyList()
                state.resultsByProvider = emptyMap()
            }
            return@LaunchedEffect
        }
        delay(350L)
        executeSearch(trimmed, saveToHistory = false)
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

    val keyboardFirstKeyFocus = remember { FocusRequester() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian)
            .focusProperties {
                enter = { direction ->
                    if (direction == FocusDirection.Right) {
                        // Enter directly onto the built-in TV keyboard ("А") instead of the TextField
                        // so Android TV's system Gboard IME does not auto-popup over our keyboard.
                        keyboardFirstKeyFocus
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
        val focusManager = LocalFocusManager.current
        val submitButtonFocus = remember { FocusRequester() }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = AniSpacing.ScreenHorizontal, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TvScreenHeader(
                title = "Поиск аниме",
                trailing = {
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
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                                    runCatching { keyboardFirstKeyFocus.requestFocus() }.isSuccess ||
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

            // Two-column YouTube TV / Netflix Search body: TV keyboard on left, live results on right
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                TvSearchKeyboard(
                    firstKeyFocusRequester = keyboardFirstKeyFocus,
                    onAppend = { ch ->
                        state.query += ch
                        if (voiceFeedbackMessage != null) voiceFeedbackMessage = null
                        keyboardTypedSeq += 1
                    },
                    onBackspace = {
                        if (state.query.isNotEmpty()) {
                            state.query = state.query.dropLast(1)
                            keyboardTypedSeq += 1
                        }
                    },
                    onClear = {
                        if (state.query.isNotEmpty() || state.hasSearched) {
                            state.query = ""
                            keyboardTypedSeq += 1
                        }
                    },
                    modifier = Modifier
                        .width(276.dp)
                        .fillMaxHeight(),
                )

                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    val posterCols = calculateGridColumns(
                        maxWidth = maxWidth.coerceAtLeast(240.dp),
                        minCardWidth = 148.dp,
                        spacing = 14.dp,
                    )
                    val resultRows = remember(resultsList, posterCols) { resultsList.chunked(posterCols) }

                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (searchHistory.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("search_history_section"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.History,
                                    contentDescription = null,
                                    tint = AniColors.AccentCyan,
                                    modifier = Modifier.size(16.dp),
                                )
                                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontalBringIntoViewSpec) {
                                    LazyRow(
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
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
                        }

                        CompositionLocalProvider(LocalBringIntoViewSpec provides verticalBringIntoViewSpec) {
                            LazyColumn(
                                state = state.listState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(top = 2.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {

                            if (filteredQuickQueries.isNotEmpty() && (!state.hasSearched || resultsList.isEmpty())) {
                                item(key = "quick_queries") {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            text = "Популярные запросы",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = AniColors.TextSecondary,
                                        )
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

                                    itemsIndexed(resultRows, key = { idx, _ -> "search_row_${posterCols}_$idx" }) { rowIdx, rowItems ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(14.dp),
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
                                                    onFocused = {
                                                        repository.prefetchAnimeDetails(anime.providerId, anime.id)
                                                        if (rowIdx == 0 &&
                                                            (state.listState.firstVisibleItemIndex > 0 || state.listState.firstVisibleItemScrollOffset > 0)
                                                        ) {
                                                            scope.launch { state.listState.animateScrollToItem(0, 0) }
                                                        }
                                                    },
                                                    onLongClick = {
                                                        quickActionTriggerKey = cardKey
                                                        quickActionAnime = anime
                                                    },
                                                    onClick = {
                                                        val trimmed = state.query.trim()
                                                        if (trimmed.length >= 2) {
                                                            scope.launch {
                                                                runCatching { repository.settingsStore.addSearchHistory(trimmed) }
                                                            }
                                                        }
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
                    }
                }
            }
        }

        quickActionAnime?.let { target ->
            val cid = AnimeIdentityLogic.lookupCanonicalId(
                providerId = target.providerId,
                animeId = target.id,
                canonicalByProviderKey = canonicalMap,
                fallbackKey = target.compositeKey,
            )
            val libEntry = libraryByKey[target.compositeKey] ?: libraryByKey[cid]
            AnimeQuickActionsDialog(
                anime = target,
                isFavorite = libEntry?.isFavorite == true,
                currentListType = libEntry?.listType?.let { runCatching { WatchListType.valueOf(it) }.getOrNull() },
                onPrimaryAction = {
                    val key = quickActionTriggerKey
                    quickActionAnime = null
                    quickActionTriggerKey = null
                    if (key != null) state.lastFocusedKey = key
                    onOpenAnime(target.providerId, target.id)
                },
                onToggleFavorite = {
                    scope.launch {
                        repository.toggleFavorite(target)
                    }
                },
                onSetListType = { newType ->
                    scope.launch {
                        repository.setAnimeListStatus(target, newType)
                    }
                },
                onDismiss = {
                    val restoreKey = quickActionTriggerKey
                    quickActionAnime = null
                    quickActionTriggerKey = null
                    if (restoreKey != null) {
                        scope.launch {
                            withFrameNanos {}
                            runCatching { focusRequesters[restoreKey]?.requestFocus() }
                        }
                    }
                },
            )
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

private enum class TvKeyboardMode(val label: String, val keys: List<String>) {
    RU(
        label = "АБВ",
        keys = listOf(
            "а", "б", "в", "г", "д", "е",
            "ж", "з", "и", "й", "к", "л",
            "м", "н", "о", "п", "р", "с",
            "т", "у", "ф", "х", "ц", "ч",
            "ш", "щ", "ъ", "ы", "ь", "э",
            "ю", "я", "ё", "-", ":", "!",
        ),
    ),
    EN(
        label = "ABC",
        keys = listOf(
            "a", "b", "c", "d", "e", "f",
            "g", "h", "i", "j", "k", "l",
            "m", "n", "o", "p", "q", "r",
            "s", "t", "u", "v", "w", "x",
            "y", "z", "-", ":", "'", "!",
        ),
    ),
    NUM(
        label = "123",
        keys = listOf(
            "1", "2", "3", "4", "5", "6",
            "7", "8", "9", "0", "-", ":",
            ".", ",", "!", "?", "/", "+",
        ),
    ),
}

private val KeyboardPanelShape = RoundedCornerShape(16.dp)
private val KeyboardKeyShape = RoundedCornerShape(8.dp)

@Composable
private fun TvSearchKeyboard(
    firstKeyFocusRequester: FocusRequester,
    onAppend: (String) -> Unit,
    onBackspace: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var mode by remember { mutableStateOf(TvKeyboardMode.RU) }
    val rows = remember(mode) { mode.keys.chunked(6) }

    Column(
        modifier = modifier
            .testTag("search_tv_keyboard")
            .clip(KeyboardPanelShape)
            .background(AniColors.BgSurface.copy(alpha = 0.86f))
            .border(1.dp, AniColors.BorderSubtle, KeyboardPanelShape)
            .padding(12.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Mode switcher row: АБВ / ABC / 123
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvKeyboardMode.entries.forEach { targetMode ->
                TvKeyboardKey(
                    label = targetMode.label,
                    selected = mode == targetMode,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("search_kb_mode_${targetMode.name.lowercase()}"),
                    onClick = { mode = targetMode },
                )
            }
        }

        // Character grid (6 columns)
        rows.forEachIndexed { rowIdx, rowKeys ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowKeys.forEachIndexed { colIdx, keyChar ->
                    val keyModifier = if (rowIdx == 0 && colIdx == 0) {
                        Modifier
                            .weight(1f)
                            .focusRequester(firstKeyFocusRequester)
                    } else {
                        Modifier.weight(1f)
                    }
                    TvKeyboardKey(
                        label = keyChar.uppercase(),
                        modifier = keyModifier.testTag("search_kb_key_$keyChar"),
                        onClick = { onAppend(keyChar) },
                    )
                }
                repeat(6 - rowKeys.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        // Utility row: Space / Backspace / Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TvKeyboardKey(
                label = "Пробел",
                modifier = Modifier
                    .weight(1.4f)
                    .testTag("search_kb_space"),
                onClick = { onAppend(" ") },
            )
            TvKeyboardKey(
                label = "⌫",
                modifier = Modifier
                    .weight(0.9f)
                    .testTag("search_kb_backspace"),
                onClick = onBackspace,
            )
            TvKeyboardKey(
                label = "Сброс",
                modifier = Modifier
                    .weight(1.1f)
                    .testTag("search_kb_clear"),
                onClick = onClear,
            )
        }
    }
}

@Composable
private fun TvKeyboardKey(
    label: String,
    selected: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val scaleState = animateFloatAsState(
        targetValue = if (focused) 1.06f else 1f,
        animationSpec = tween(110),
        label = "kbKeyScale",
    )

    val idleBg = if (selected) AniColors.GlassSurfaceSelected else AniColors.GlassSurface
    val borderColor = when {
        focused -> Color.White.copy(alpha = 0.35f)
        selected -> AniColors.GlassBorderSelected
        else -> AniColors.GlassBorder
    }
    val textColor = when {
        focused -> Color.White
        selected -> AniColors.FocusCoralEnd
        else -> AniColors.TextPrimary
    }

    Box(
        modifier = modifier
            .height(34.dp)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .clip(KeyboardKeyShape)
            .then(
                if (focused) {
                    Modifier.background(AniColors.FocusCoralBrush, KeyboardKeyShape)
                } else {
                    Modifier.background(idleBg, KeyboardKeyShape)
                },
            )
            .border(1.dp, borderColor, KeyboardKeyShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.SemiBold,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
