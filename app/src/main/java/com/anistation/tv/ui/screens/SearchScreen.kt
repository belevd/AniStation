package com.anistation.tv.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.anistation.tv.data.AnimeRepository
import com.anistation.tv.ui.components.AnimePosterCard
import com.anistation.tv.ui.components.TvActionButton
import com.anistation.tv.ui.components.TvChip
import com.anistation.tv.ui.navigation.SearchTabState
import com.anistation.tv.ui.theme.AniColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val QuickQueries = listOf(
    "One Piece",
    "Наруто",
    "Магическая битва",
    "Блич",
    "Атака титанов",
    "Клинок, рассекающий демонов",
    "Провожающая в последний путь Фрирен",
)

@Composable
fun SearchScreen(
    repository: AnimeRepository,
    state: SearchTabState,
    isTopLayer: Boolean = true,
    initialQuery: String = "",
    onOpenAnime: (providerId: String, animeId: String) -> Unit,
    onOpenSettings: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var requestSeq by remember { mutableIntStateOf(0) }

    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    fun requesterFor(key: String): FocusRequester = focusRequesters.getOrPut(key) { FocusRequester() }

    fun executeSearch(q: String) {
        val trimmed = q.trim()
        if (trimmed.isEmpty()) return
        searchJob?.cancel()
        val seq = ++requestSeq
        state.query = trimmed
        state.isSearching = true
        state.errorMsg = null
        state.hasSearched = true

        searchJob = scope.launch {
            try {
                val results = repository.searchAll(trimmed)
                if (seq != requestSeq) return@launch
                state.resultsByProvider = results
            } catch (e: CancellationException) {
                throw e
            } catch (err: Throwable) {
                if (seq != requestSeq) return@launch
                state.resultsByProvider = emptyMap()
                state.errorMsg = err.message?.takeIf { it.isNotBlank() } ?: "Ошибка поиска по источникам"
            } finally {
                if (seq == requestSeq) {
                    state.isSearching = false
                }
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                executeSearch(spoken)
            }
        }
    }

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank() && (initialQuery != state.query || !state.hasSearched)) {
            executeSearch(initialQuery)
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

    LazyColumn(
        state = state.listState,
        modifier = Modifier
            .fillMaxSize()
            .background(AniColors.BgObsidian),
        contentPadding = PaddingValues(horizontal = 32.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item(key = "search_header") {
            Column {
                Text("Поиск по всем каталогам", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = state.query,
                        onValueChange = { state.query = it },
                        placeholder = { Text("Введите название аниме (например, One Piece)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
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
                        onClick = { executeSearch(state.query) },
                    )
                    TvActionButton(
                        text = "Голос",
                        icon = Icons.Rounded.Mic,
                        onClick = {
                            runCatching {
                                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Назовите аниме")
                                }
                                voiceLauncher.launch(intent)
                            }
                        },
                    )
                }

                Spacer(Modifier.height(12.dp))
                LazyRow(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(QuickQueries, key = { it }) { preset ->
                        TvChip(
                            text = preset,
                            selected = state.query.equals(preset, ignoreCase = true),
                            onClick = { executeSearch(preset) },
                        )
                    }
                }
            }
        }

        if (state.isSearching) {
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
                        Text("Ищем «${state.query}» во всех источниках...", color = AniColors.TextSecondary)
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
                            text = "Повторить",
                            icon = Icons.Rounded.Refresh,
                            primary = true,
                            onClick = { executeSearch(state.query) },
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
            val nonEmpty = state.resultsByProvider.entries.filter { it.value.isNotEmpty() }
            if (nonEmpty.isEmpty()) {
                item(key = "no_results") {
                    Text(
                        text = "По запросу «${state.query}» ничего не найдено. Попробуйте написать название на русском или английском.",
                        style = MaterialTheme.typography.titleMedium,
                        color = AniColors.TextSecondary,
                    )
                }
            } else {
                items(nonEmpty, key = { it.key.id }) { (provider, list) ->
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .height(20.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color(provider.accentColorHex)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "${provider.displayName} (${list.size})",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        LazyRow(
                            state = state.rowStateFor(provider.id),
                            contentPadding = PaddingValues(vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(list, key = { it.compositeKey }) { anime ->
                                val cardKey = "search:${provider.id}:${anime.compositeKey}"
                                AnimePosterCard(
                                    item = anime,
                                    focusRequester = requesterFor(cardKey),
                                    onClick = {
                                        state.lastFocusedKey = cardKey
                                        onOpenAnime(anime.providerId, anime.id)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
